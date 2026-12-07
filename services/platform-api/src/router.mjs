import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { Agent, IncomingMessage } from 'node:http';
import { isIP } from 'node:net';
import { Readable } from 'node:stream';
import express from 'express';
import httpProxy from 'http-proxy';
import {
  PLATFORM_SSO_HEADER,
  SERVICE_AUTH_HEADERS,
  isSafeHttpMethod,
  issueInternalIdentity,
} from './internal-auth.mjs';
import {
  createAssistantRateLimiter,
  normalizeChatMessages,
  normalizeContextText,
  readAiAssistantConfig,
  readJsonBody,
  runAssistantChat,
  writeJsonError,
} from './ai-assistant.mjs';
import {
  readDownloadConfig,
  resolveDownloadTarget,
} from './download-parse.mjs';
import { createFileTransferHub, FILE_TRANSFER_PAGE, FILE_TRANSFER_SOCKET } from './file-transfer.mjs';
import { writeError, writeRateLimited } from './http-errors.mjs';

const FILE_TRANSFER_ASSETS = new Map([
  [FILE_TRANSFER_PAGE, ['index.html', 'text/html']],
  [FILE_TRANSFER_PAGE + '/style.css', ['style.css', 'text/css']],
  [FILE_TRANSFER_PAGE + '/page.mjs', ['page.mjs', 'text/javascript']],
  [FILE_TRANSFER_PAGE + '/channel.mjs', ['channel.mjs', 'text/javascript']],
  [FILE_TRANSFER_PAGE + '/endpoint.mjs', ['endpoint.mjs', 'text/javascript']],
].map(([pathname, [file, type]]) => [
  pathname, { type, content: fs.readFileSync(new URL('./file-transfer-web/' + file, import.meta.url)) },
]));

const PROXY_CONTEXT = Symbol('platformProxyContext');
const PROXY_TIMEOUT_MIN_MS = 1_000;
const PROXY_TIMEOUT_MAX_MS = 120_000;
const DOWNLOAD_RATE_LIMIT_PER_MINUTE = 20;
const PLATFORM_SERVICE_NAME = 'platform-api';

// 长耗时端点：AI 题目解析会等上游模型，必须单独放宽代理超时。
// 之前这串路径直接写死在 proxyRequest 里，改路径就会静默退回默认 15 秒。
const LONG_RUNNING_PATHS = new Set(['/api/user/ai/question-analysis']);

// 同步查课要等上游登录一次学习通，实测经常 10~20 秒。默认 15 秒会在业务服务
// 拿到「密码错误」这类明确答复之前先把请求判成 504，用户看到的是"上游超时"而不是
// 真正的原因。登录与免登录查课共用上游，使用相同预算。
// 各端点同时匹配前缀重写后的路径和 core 独立域名路径。
const CORE_SLOW_PATH_TIMEOUT_MS = new Map([
  ['/api/course-order/query', 30_000],
  ['/api/core/course-order/query', 30_000],
  ['/api/course-order/public-query', 30_000],
  ['/api/core/course-order/public-query', 30_000],
]);

/**
 * 网关的服务分发表。
 *
 * 新增一个服务前缀只改这一处；`npm test` 里的路由表快照会把它固化下来，
 * 避免"文档里的路由"和"代码里的 if/else"再次漂移。
 *
 * 字段：
 * - prefix：匹配前缀，按最长前缀优先；
 * - service：core | exam | campus | iot；
 * - rewrite：交给 rewriteServicePrefix 的选项；
 * - transport：'app'（进程内 Express）| 'proxy'（反向代理）；
 * - longRunning：该条目的长耗时路径，命中后使用 AI 超时。
 */
export const SERVICE_ROUTE_TABLE = Object.freeze([
  { prefix: '/api/core', service: 'core', rewrite: { apiByDefault: true, preserve: ['/uploads', '/public'] } },
  { prefix: '/api/exam/client', service: 'exam', rewrite: {} },
  {
    prefix: '/api/exam',
    service: 'exam',
    rewrite: { apiByDefault: true },
    longRunning: ['/api/user/ai/question-analysis'],
  },
  { prefix: '/api/campus', service: 'campus', rewrite: { apiByDefault: true }, transport: 'proxy' },
  { prefix: '/api/iot', service: 'iot', rewrite: { apiByDefault: true, preserve: ['/api-docs'] }, transport: 'proxy' },
  { prefix: '/core', service: 'core', rewrite: { apiByDefault: true, preserve: ['/uploads', '/public'] } },
  { prefix: '/exam', service: 'exam', rewrite: { apiByDefault: true } },
  { prefix: '/campus', service: 'campus', rewrite: { apiByDefault: true }, transport: 'proxy' },
  { prefix: '/iot', service: 'iot', rewrite: { apiByDefault: true }, transport: 'proxy' },
]);

function matchesPrefix(pathname, prefix) {
  return pathname === prefix || pathname.startsWith(`${prefix}/`);
}

export function matchServiceRoute(pathname) {
  let matched = null;
  for (const entry of SERVICE_ROUTE_TABLE) {
    if (!matchesPrefix(pathname, entry.prefix)) continue;
    if (!matched || entry.prefix.length > matched.prefix.length) matched = entry;
  }
  return matched;
}

function writeJson(res, statusCode, body) {
  if (!res || res.destroyed) return;
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(JSON.stringify(body));
}


function replayDeviceBody(req) {
  if (!req.deviceRequestBody) return req;
  // Verification consumes the body before any side effect; embedded apps receive the same bytes.
  const replay = new IncomingMessage(req.socket);
  for (const field of ['method', 'url', 'headers', 'rawHeaders', 'httpVersion', 'httpVersionMajor', 'httpVersionMinor', 'trailers', 'rawTrailers']) {
    replay[field] = req[field];
  }
  replay.complete = true;
  replay.push(req.deviceRequestBody);
  replay.push(null);
  return replay;
}

function normalizeHost(value) {
  return String(value || '').trim().toLowerCase().replace(/:\d+$/, '');
}

function parseHosts(value) {
  return new Set(String(value || '').split(',').map(normalizeHost).filter(Boolean));
}

function pathWithQuery(pathname, search) {
  return `${pathname || '/'}${search || ''}`;
}

function stripExternalIdentityHeaders(req) {
  delete req.headers[PLATFORM_SSO_HEADER];
  for (const header of Object.values(SERVICE_AUTH_HEADERS)) delete req.headers[header];
}

// PLATFORM_TRUST_PROXY 与 express 的 trust proxy 取值一致（布尔、跳数、地址或网段列表）。
// 直接复用 express 的编译结果，网关解析出的客户端地址才会和门户的 req.ip 相同。
function compileTrustProxy(value) {
  const trust = express().set('trust proxy', value ?? false).get('trust proxy fn');
  return typeof trust === 'function' ? trust : () => false;
}

// 从对端地址开始，沿 X-Forwarded-For 由近到远找出第一个不受信任的地址，与 express 的 req.ip 同一算法。
// 结果不是合法 IP 时退回对端地址，避免把请求头里随手写的内容当成限流键交给下游。
function resolveClientAddress(req, trust) {
  const peerAddress = req.socket?.remoteAddress || '';
  const chain = [
    peerAddress,
    ...String(req.headers['x-forwarded-for'] || '').split(',').map((value) => value.trim()).filter(Boolean).reverse(),
  ];
  let index = 0;
  while (index < chain.length - 1 && trust(chain[index], index)) index += 1;
  return isIP(chain[index]) ? chain[index] : peerAddress;
}

function rewriteServicePrefix(req, prefix, { apiByDefault = false, preserve = [] } = {}) {
  const requestUrl = new URL(req.url || '/', 'http://platform.internal');
  let pathname = requestUrl.pathname.slice(prefix.length) || '/';

  if (apiByDefault) {
    const preserved = ['/api', '/health', '/healthz', '/livez', '/readyz', '/version', '/ws', '/favicon', ...preserve];
    if (!preserved.some((candidate) => pathname === candidate || pathname.startsWith(`${candidate}/`))) {
      pathname = `/api${pathname.startsWith('/') ? pathname : `/${pathname}`}`;
    }
  }

  req.url = pathWithQuery(pathname, requestUrl.search);
  return pathname;
}

function normalizeProxyError(error) {
  const code = String(error?.code || '').toUpperCase();
  if (['ETIMEDOUT', 'ESOCKETTIMEDOUT', 'ERR_HTTP_REQUEST_TIMEOUT'].includes(code)) return 'timeout';
  if (['ECONNREFUSED', 'ENOTFOUND', 'EAI_AGAIN'].includes(code)) return 'connect';
  if (['ECONNRESET', 'EPIPE', 'ABORT_ERR'].includes(code)) return 'aborted';
  return 'other';
}

function statusClass(statusCode) {
  const numeric = Number(statusCode);
  return Number.isFinite(numeric) && numeric >= 100 ? `${Math.floor(numeric / 100)}xx` : 'unknown';
}

function writeProxyError(res, error) {
  if (!res || res.destroyed) return;
  if (res.headersSent) {
    res.destroy(error);
    return;
  }
  if (typeof res.writeHead !== 'function') {
    res.destroy?.(error);
    return;
  }
  const timedOut = normalizeProxyError(error) === 'timeout';
  // 502/504 是线上最常见的响应之一，必须和业务服务同一份信封：
  // 带 ok/success/code/requestId，文案走注册表的中文兜底，不回传上游原文。
  writeError(res, {
    status: timedOut ? 504 : 502,
    code: timedOut ? 'UPSTREAM_TIMEOUT' : 'UPSTREAM_UNAVAILABLE',
  });
  console.error('Platform proxy error:', error.message);
}

function boundedProxyTimeout(value) {
  const parsed = Number.parseInt(value, 10);
  if (!Number.isFinite(parsed)) return 15_000;
  return Math.min(Math.max(parsed, PROXY_TIMEOUT_MIN_MS), PROXY_TIMEOUT_MAX_MS);
}

function isHashedStaticAsset(filePath) {
  return /[\\/](?:assets|website-assets)[\\/][^\\/]+-[A-Za-z0-9_-]{8,}\.[^\\/]+$/.test(String(filePath || ''));
}

function isDocumentRequest(req, pathname) {
  if (req.method !== 'GET' && req.method !== 'HEAD') return false;
  if (pathname.includes('.')) return false;
  return String(req.headers.accept || '').includes('text/html')
    || req.headers['sec-fetch-dest'] === 'document';
}

function rejectUnauthenticated(req, res, pathname) {
  if (isDocumentRequest(req, pathname)) {
    const returnTo = encodeURIComponent(pathWithQuery(pathname, new URL(req.url || '/', 'http://platform.internal').search));
    res.writeHead(302, { Location: `/console?returnTo=${returnTo}`, 'Cache-Control': 'no-store' });
    res.end();
    return;
  }
  writeError(res, { status: 401, code: 'PLATFORM_SESSION_REQUIRED' });
}
function requestOrigin(req) {
  const value = req.headers.origin || req.headers.referer || '';
  if (!value) return '';
  try { return new URL(String(value)).origin; } catch { return 'invalid'; }
}

function managedWriteAllowed(req, platformPublicOrigin) {
  if (isSafeHttpMethod(req.method)) return true;
  const fetchSite = String(req.headers['sec-fetch-site'] || '').toLowerCase();
  if (fetchSite && fetchSite !== 'same-origin') return false;
  return Boolean(platformPublicOrigin) && requestOrigin(req) === platformPublicOrigin;
}

function managedSocketAllowed(req, platformPublicOrigin) {
  const fetchSite = String(req.headers['sec-fetch-site'] || '').toLowerCase();
  if (fetchSite && fetchSite !== 'same-origin') return false;
  return Boolean(platformPublicOrigin) && requestOrigin(req) === platformPublicOrigin;
}

function rejectCrossSiteWrite(res) {
  writeError(res, { status: 403, code: 'PLATFORM_CSRF_REJECTED' });
}

function rejectReadOnlyWrite(res) {
  // 注意：code 沿用 PLATFORM_READ_ONLY（既有契约，测试与前端可能判它），
  // 但这里的实际语义是「只读角色」，所以文案单独给。
  writeError(res, {
    status: 403,
    code: 'PLATFORM_READ_ONLY',
    message: '只读管理员不能修改业务数据。',
  });
}

export function createCoreWebApp({ coreApp, staticPath }) {
  const app = express();
  app.disable('x-powered-by');
  app.use((req, res, next) => {
    res.setHeader(
      'Content-Security-Policy',
      "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; "
      + "font-src 'self' https://fonts.gstatic.com; img-src 'self' data: blob:; connect-src 'self'; "
      + "object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'",
    );
    next();
  });
  app.use((req, res, next) => {
    if (/^\/(api(?:\/|$)|uploads(?:\/|$)|public(?:\/|$)|health$)/.test(req.path)) {
      return coreApp(req, res);
    }
    return next();
  });

  if (staticPath && fs.existsSync(staticPath)) {
    app.use(express.static(staticPath, {
      index: false,
      dotfiles: 'deny',
      setHeaders(res, filePath) {
        res.setHeader('X-Content-Type-Options', 'nosniff');
        res.setHeader('X-Frame-Options', 'DENY');
        if (filePath.endsWith('.html') || filePath.endsWith('version.json')) {
          res.setHeader('Cache-Control', 'no-cache, no-store, must-revalidate');
        } else if (isHashedStaticAsset(filePath)) {
          res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
        } else {
          res.setHeader('Cache-Control', 'no-cache');
        }
      },
    }));
    app.get('*splat', (req, res, next) => {
      if (!req.accepts('html') || req.path.includes('.')) return next();
      res.setHeader('Cache-Control', 'no-cache, no-store, must-revalidate');
      return res.sendFile(path.join(staticPath, 'index.html'));
    });
  }

  app.use((req, res) => {
    writeError(res, { status: 404, code: 'NOT_FOUND' });
  });
  return app;
}

// 官网 index.html 里有一段必须在首帧前执行的内联主题脚本。CSP 不放开
// 'unsafe-inline'，而是对实际要下发的那份 HTML 里的内联脚本逐段算 sha256，
// 这样脚本内容改了哈希也会跟着变，不需要手工同步。
export function inlineScriptCspHashes(html) {
  const hashes = [];
  const pattern = /<script\b(?![^>]*\bsrc\s*=)[^>]*>([\s\S]*?)<\/script>/gi;
  for (const match of String(html || '').matchAll(pattern)) {
    // 浏览器在计算哈希前会把 CRLF 归一成 LF
    const content = match[1].replace(/\r\n?/g, '\n');
    if (!content.trim()) continue;
    hashes.push(`'sha256-${crypto.createHash('sha256').update(content, 'utf8').digest('base64')}'`);
  }
  return hashes;
}

export function createOfficialWebsiteApp({ staticPath }) {
  const app = express();
  app.disable('x-powered-by');

  const hasStatic = Boolean(staticPath) && fs.existsSync(staticPath);
  const distPath = hasStatic ? path.join(staticPath, 'dist') : '';
  const targetPath = hasStatic && fs.existsSync(distPath) ? distPath : staticPath;
  let scriptSources = "'self'";
  if (hasStatic) {
    try {
      const html = fs.readFileSync(path.join(targetPath, 'index.html'), 'utf8');
      scriptSources = ["'self'", ...inlineScriptCspHashes(html)].join(' ');
    } catch {
      // 没有 index.html 时保持最严格的策略
    }
  }

  app.use((req, res, next) => {
    res.setHeader(
      'Content-Security-Policy',
      `default-src 'self'; script-src ${scriptSources}; style-src 'self'; `
      + "font-src 'self'; img-src 'self' data: blob:; connect-src 'self'; "
      + "object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'",
    );
    next();
  });

  if (hasStatic) {
    app.use(express.static(targetPath, {
      index: false,
      // 关掉目录 301：`/course` 是正经入口，不该先跳一次 `/course/` 再出页面。
      redirect: false,
      dotfiles: 'deny',
      setHeaders(res, filePath) {
        res.setHeader('X-Content-Type-Options', 'nosniff');
        if (filePath.endsWith('.html')) {
          res.setHeader('Cache-Control', 'public, max-age=60, stale-while-revalidate=300');
        } else if (isHashedStaticAsset(filePath)) {
          res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
        } else {
          res.setHeader('Cache-Control', 'public, max-age=86400');
        }
      },
    }));

    app.get('/', (req, res) => {
      res.setHeader('Cache-Control', 'public, max-age=60, stale-while-revalidate=300');
      const distIndex = path.join(targetPath, 'index.html');
      return res.sendFile(distIndex);
    });

    // 网课卡密站是官网的第二个入口页。路由用 hash 分页，服务端只需把这一个文档吐出去；
    // 老构建没有 course/index.html 时回落到首页，避免部署顺序错位后整段 404。
    const courseIndex = path.join(targetPath, 'course', 'index.html');
    if (fs.existsSync(courseIndex)) {
      app.get(['/course', '/course/*splat'], (req, res) => {
        res.setHeader('Cache-Control', 'public, max-age=60, stale-while-revalidate=300');
        return res.sendFile(courseIndex);
      });
    }
  }

  return app;
}

export function createPlatformRouter({
  portalApp,
  websiteApp,
  coreApp,
  examApp,
  notifyApp,
  campusTarget,
  mqttTarget,
  coreTarget = '',
  examTarget = '',
  notifyTarget = '',
  coreHosts = '',
  examHosts = '',
  notifyHosts = '',
  campusHosts = '',
  mqttHosts = '',
  getPlatformSession = () => null,
  isPlatformSessionActive,
  internalAuthPrivateKey = '',
  platformPublicOrigin = '',
  trustProxy = false,
  proxyTimeoutMs = 15_000,
  recordProxyMetric = () => {},
  recordDownloadMetric = () => {},
  readinessCheck = async () => true,
  serviceVersion = '',
}) {
  const fileTransfer = createFileTransferHub({ isSessionActive: isPlatformSessionActive });
  const transferSocketOrigin = platformPublicOrigin.replace(/^http/, 'ws');
  const hostSets = {
    core: parseHosts(coreHosts),
    exam: parseHosts(examHosts),
    notify: parseHosts(notifyHosts),
    campus: parseHosts(campusHosts),
    mqtt: parseHosts(mqttHosts),
  };
  const upstreamTimeout = boundedProxyTimeout(proxyTimeoutMs);
  const serviceBindings = {
    core: { target: coreTarget, app: coreApp },
    exam: { target: examTarget, app: examApp },
    campus: { target: campusTarget, app: null },
    iot: { target: mqttTarget, app: null },
    notify: { target: notifyTarget, app: notifyApp },
  };
  const resolvedVersion = String(
    serviceVersion || process.env.PLATFORM_RELEASE_REVISION || process.env.GIT_SHA || 'unknown',
  ).slice(0, 64);
  const assistantConfig = readAiAssistantConfig();
  const examAiTimeout = Math.max(upstreamTimeout, assistantConfig.timeoutMs + 10_000);
  const assistantLimiter = createAssistantRateLimiter({ limit: assistantConfig.rateLimitPerMinute });
  const downloadConfig = readDownloadConfig();
  const downloadLimiter = createAssistantRateLimiter({ limit: DOWNLOAD_RATE_LIMIT_PER_MINUTE });
  // 上游全是本机/内网 HTTP。不带 agent 时 http-proxy 会给每个请求加
  // `Connection: close`，每个请求新建一次 TCP 连接，并发高时还会堆 TIME_WAIT。
  // 空闲上限必须明显小于上游的 keepAliveTimeout（campus 显式设为 5s，其余是
  // Node 默认的 5s），否则会复用到对端已经开始关闭的连接；单次请求的超时仍由
  // 各路由自己的 proxyTimeout 控制，不受这里的 timeout 影响。
  const upstreamAgent = new Agent({
    keepAlive: true,
    keepAliveMsecs: 1_000,
    maxSockets: 128,
    maxFreeSockets: 32,
    timeout: 3_000,
  });
  const proxy = httpProxy.createProxyServer({
    xfwd: true,
    ws: true,
    agent: upstreamAgent,
    proxyTimeout: upstreamTimeout + 250,
  });
  // 下游服务都只信任一跳代理（campus 取最后一项）。xfwd 会在 Nginx 写入的地址后面再追加网关看到的
  // 对端地址，下游拿到的就成了 Nginx 的地址，按 IP 的限流和审计全部落进同一个桶。这里用网关自己
  // 解析出的单个客户端地址覆盖 X-Forwarded-For；proto、port、host 仍由 xfwd 处理。
  const trustsProxy = compileTrustProxy(trustProxy);
  const forwardedHeaders = (req) => ({ 'x-forwarded-for': resolveClientAddress(req, trustsProxy) });

  function finishProxyMetric(req, res, error = null) {
    const context = req?.[PROXY_CONTEXT];
    if (!context || context.finished) return;
    context.finished = true;
    const upstreamFailure = !error && Number(res?.statusCode) >= 500;
    const metric = {
      service: context.service,
      outcome: error || upstreamFailure ? 'error' : 'success',
      statusClass: error ? '5xx' : statusClass(res?.statusCode),
      errorKind: error ? normalizeProxyError(error) : (upstreamFailure ? 'upstream' : 'none'),
      durationMs: Math.max(Math.round(performance.now() - context.startedAt), 0),
    };
    try { recordProxyMetric(metric); } catch (metricError) {
      console.error('Platform proxy metric callback failed:', metricError.message);
    }
  }

  proxy.on('proxyReq', (proxyReq, req, res) => {
    const context = req?.[PROXY_CONTEXT];
    if (!context) return;
    context.proxyReq = proxyReq;

    const timeout = setTimeout(() => {
      const error = new Error('Upstream request timed out');
      error.code = 'ETIMEDOUT';
      finishProxyMetric(req, res, error);
      writeProxyError(res, error);
      if (!context.proxyRes?.destroyed) context.proxyRes?.destroy(error);
      if (!proxyReq.destroyed) proxyReq.destroy(error);
    }, context.timeoutMs);
    timeout.unref?.();
    context.timeout = timeout;

    const abort = () => {
      const error = new Error('Client disconnected before upstream completed');
      error.code = 'ABORT_ERR';
      if (!context.proxyRes?.destroyed) context.proxyRes?.destroy(error);
      if (!proxyReq.destroyed) proxyReq.destroy(error);
    };
    const onResponseClose = () => {
      if (!res.writableEnded) abort();
      cleanup();
    };
    const cleanup = () => {
      clearTimeout(timeout);
      req.off('aborted', abort);
      res.off('finish', cleanup);
      res.off('close', onResponseClose);
    };
    context.cleanup = cleanup;

    req.once('aborted', abort);
    res.once('finish', cleanup);
    res.once('close', onResponseClose);
  });
  proxy.on('proxyRes', (proxyRes, req) => {
    const context = req?.[PROXY_CONTEXT];
    if (context) context.proxyRes = proxyRes;
  });
  proxy.on('error', (error, req, res) => {
    req?.[PROXY_CONTEXT]?.cleanup?.();
    finishProxyMetric(req, res, error);
    writeProxyError(res, error);
  });

  function resolveProxyTimeout({ service, method, pathname, route }) {
    if (route && route.longRunning && route.longRunning.includes(pathname) && method === 'POST') {
      return examAiTimeout;
    }
    if (!route && service === 'exam' && method === 'POST' && LONG_RUNNING_PATHS.has(pathname)) {
      return examAiTimeout;
    }
    const slowCoreTimeout = service === 'core' && method === 'POST'
      ? CORE_SLOW_PATH_TIMEOUT_MS.get(pathname)
      : null;
    if (slowCoreTimeout) {
      return Math.min(Math.max(slowCoreTimeout, PROXY_TIMEOUT_MIN_MS), PROXY_TIMEOUT_MAX_MS);
    }
    return upstreamTimeout;
  }

  function proxyRequest(req, res, target, service, route = null) {
    if (!target) {
      writeError(res, { status: 503, code: 'UPSTREAM_NOT_CONFIGURED' });
      return;
    }
    const pathname = new URL(req.url || '/', 'http://platform.internal').pathname;
    const timeoutMs = resolveProxyTimeout({
      service,
      method: req.method,
      pathname,
      route,
    });
    req[PROXY_CONTEXT] = {
      finished: false,
      service,
      timeoutMs,
      startedAt: performance.now(),
    };
    res.once('finish', () => finishProxyMetric(req, res));
    res.once('close', () => {
      if (!res.writableEnded) {
        const error = new Error('Client connection closed');
        error.code = 'ABORT_ERR';
        finishProxyMetric(req, res, error);
      }
    });
    proxy.web(req, res, {
      target,
      proxyTimeout: timeoutMs + 250,
      headers: forwardedHeaders(req),
      ...(req.deviceRequestBody ? { buffer: Readable.from([req.deviceRequestBody]) } : {}),
    });
  }

  function dispatchApp(req, res, app, target, service, route = null) {
    if (target) return proxyRequest(req, res, target, service, route);
    if (typeof app === 'function') return app(replayDeviceBody(req), res);
    return proxyRequest(req, res, '', service);
  }

  async function authorizeManagedApp(req, res, service, prefix) {
    const session = await getPlatformSession(req);
    if (!session) {
      rejectUnauthenticated(req, res, new URL(req.url || '/', 'http://platform.internal').pathname);
      return false;
    }
    if (!managedWriteAllowed(req, platformPublicOrigin)) {
      rejectCrossSiteWrite(res);
      return false;
    }
    if (session.role === 'viewer' && !isSafeHttpMethod(req.method)) {
      rejectReadOnlyWrite(res);
      return false;
    }
    // The managed IoT console authenticates with the signed platform identity.
    // Do not let a browser extension or stale API token override that identity.
    if (service === 'iot') delete req.headers.authorization;
    rewriteServicePrefix(req, prefix);
    const rewrittenUrl = new URL(req.url || '/', 'http://platform.internal');
    req.headers[PLATFORM_SSO_HEADER] = issueInternalIdentity({
      audience: service,
      session,
      privateKey: internalAuthPrivateKey,
      method: req.method,
      pathname: pathWithQuery(rewrittenUrl.pathname, rewrittenUrl.search),
    });
    return true;
  }

  async function handleAssistantChat(req, res) {
    if (req.method !== 'POST') {
      writeJsonError(res, 405, '仅支持 POST 请求。', 'METHOD_NOT_ALLOWED');
      return;
    }
    const session = await getPlatformSession(req);
    if (!session) {
      writeJsonError(res, 401, '登录会话已失效，请重新登录。', 'PLATFORM_SESSION_REQUIRED');
      return;
    }
    if (!managedWriteAllowed(req, platformPublicOrigin)) {
      rejectCrossSiteWrite(res);
      return;
    }
    if (session.role === 'viewer') {
      writeJsonError(res, 403, '当前账号为只读角色，无法使用 AI 助手。', 'READ_ONLY_ROLE');
      return;
    }
    const config = readAiAssistantConfig();
    if (!config.enabled) {
      writeJsonError(res, 503, 'AI 助手服务未配置，请联系管理员。', 'AI_NOT_CONFIGURED');
      return;
    }
    const subject = String(session.sub || session.username || session.nonce || 'anonymous');
    if (!assistantLimiter.allow(subject)) {
      writeRateLimited(res, {
        code: 'AI_RATE_LIMITED',
        retryAfter: Math.ceil(assistantLimiter.retryAfterMs(subject) / 1000),
        limit: assistantLimiter.limit,
      });
      return;
    }
    const body = await readJsonBody(replayDeviceBody(req));
    if (!body) {
      writeJsonError(res, 400, '请求体格式不正确。', 'INVALID_JSON');
      return;
    }
    const messages = normalizeChatMessages(body.messages);
    if (messages.length === 0) {
      writeJsonError(res, 400, '缺少对话内容。', 'MISSING_MESSAGES');
      return;
    }
    if (res.destroyed) return;
    const stream = body.stream === true;
    const disconnected = new AbortController();
    const onClose = () => disconnected.abort();
    res.once('close', onClose);
    const event = (type, value) => {
      if (res.destroyed) return;
      if (!res.headersSent) {
        res.writeHead(200, {
          'Content-Type': 'text/event-stream; charset=utf-8',
          'Cache-Control': 'no-store, no-transform',
          'X-Accel-Buffering': 'no',
        });
      }
      res.write(`event: ${type}\ndata: ${JSON.stringify(value)}\n\n`);
    };
    try {
      const result = await runAssistantChat({
        config,
        messages,
        context: normalizeContextText(body.context),
        signal: disconnected.signal,
        onDelta: stream ? (text) => event('delta', { text }) : undefined,
      });
      if (res.destroyed) return;
      if (stream) {
        event('result', result);
        res.end();
        return;
      }
      res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
      res.end(JSON.stringify(result));
    } catch (error) {
      if (res.destroyed) return;
      const status = Number.isInteger(error?.status) ? error.status : 502;
      const knownError = typeof error?.code === 'string' && error.code.startsWith('AI_');
      const code = knownError ? error.code : 'AI_UPSTREAM_ERROR';
      const message = knownError ? error.message : 'AI 助手暂时不可用，请稍后再试。';
      if (res.headersSent) {
        event('error', { status, code, message });
        res.end();
      } else {
        writeJsonError(res, status, message, code);
      }
    } finally {
      res.off('close', onClose);
    }
  }

  async function handleDownloadParse(req, res, requestUrl) {
    const startedAt = performance.now();
    const finishMetric = ({ outcome, errorKind = 'none', statusClass: klass = 'unknown', target = null }) => {
      try {
        recordDownloadMetric({
          platform: String(target?.platform || ''),
          kind: String(target?.kind || ''),
          qualityCount: Array.isArray(target?.qualities) ? target.qualities.length : 0,
          outcome,
          errorKind,
          statusClass: klass,
          durationMs: Math.max(Math.round(performance.now() - startedAt), 0),
        });
      } catch (metricError) {
        console.error('Platform download metric callback failed:', metricError.message);
      }
    };
    if (req.method !== 'GET') {
      finishMetric({ outcome: 'error', errorKind: 'method', statusClass: '4xx' });
      writeJsonError(res, 405, '仅支持 GET 请求。', 'METHOD_NOT_ALLOWED');
      return;
    }
    const session = await getPlatformSession(req);
    if (!session) {
      finishMetric({ outcome: 'error', errorKind: 'auth', statusClass: '4xx' });
      writeJsonError(res, 401, '登录会话已失效，请重新登录。', 'PLATFORM_SESSION_REQUIRED');
      return;
    }
    const subject = String(session.sub || session.username || session.nonce || 'anonymous');
    if (!downloadLimiter.allow(subject)) {
      finishMetric({ outcome: 'error', errorKind: 'rate-limit', statusClass: '4xx' });
      writeRateLimited(res, {
        code: 'DOWNLOAD_RATE_LIMITED',
        retryAfter: Math.ceil(downloadLimiter.retryAfterMs(subject) / 1000),
        limit: downloadLimiter.limit,
      });
      return;
    }
    try {
      const result = await resolveDownloadTarget({
        url: requestUrl.searchParams.get('url'),
        allowHls: requestUrl.searchParams.get('hls') === '1',
        config: downloadConfig,
      });
      finishMetric({ outcome: 'success', statusClass: '2xx', target: result });
      res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
      res.end(JSON.stringify(result));
    } catch (error) {
      const status = Number.isInteger(error?.status) ? error.status : 502;
      const code = typeof error?.code === 'string' ? error.code : 'PARSE_FAILED';
      finishMetric({ outcome: 'error', errorKind: code, statusClass: statusClass(status) });
      writeJsonError(res, status, error?.message || '解析失败，请稍后再试。', code);
    }
  }

  async function handler(req, res) {
    req.securityOriginalUrl = req.url;
    // 外部请求永远不能自行传入内部身份票据。
    stripExternalIdentityHeaders(req);
    const requestId = crypto.randomUUID();
    req.headers['x-request-id'] = requestId;
    res.setHeader('X-Request-Id', requestId);
    const host = normalizeHost(req.headers.host);
    const requestUrl = new URL(req.url || '/', 'http://platform.internal');

    if (hostSets.core.has(host)) return dispatchApp(req, res, coreApp, coreTarget, 'core');
    if (hostSets.exam.has(host)) return dispatchApp(req, res, examApp, examTarget, 'exam');
    if (hostSets.notify.has(host)) return dispatchApp(req, res, notifyApp, notifyTarget, 'notify');
    if (hostSets.campus.has(host)) return proxyRequest(req, res, campusTarget, 'campus');
    if (hostSets.mqtt.has(host)) return proxyRequest(req, res, mqttTarget, 'iot');

    // 网关自己的探针。之前这三个路径由门户应用代答（响应体 service 是 admin-console），
    // 编排层无法判断"网关进程活着但下游全挂"的状态。
    if (requestUrl.pathname === '/livez') {
      writeJson(res, 200, { status: 'ok', service: PLATFORM_SERVICE_NAME, version: resolvedVersion });
      return;
    }
    if (requestUrl.pathname === '/readyz' || requestUrl.pathname === '/healthz') {
      let ready = false;
      try {
        ready = Boolean(await readinessCheck());
      } catch {
        ready = false;
      }
      writeJson(res, ready ? 200 : 503, {
        status: ready ? 'ready' : 'not-ready',
        service: PLATFORM_SERVICE_NAME,
        version: resolvedVersion,
      });
      return;
    }
    if (requestUrl.pathname === '/version') {
      writeJson(res, 200, {
        status: 'ok',
        service: PLATFORM_SERVICE_NAME,
        version: resolvedVersion,
        node: process.version,
      });
      return;
    }

    if (['/apps/core', '/apps/exam', '/apps/campus', '/apps/iot'].includes(requestUrl.pathname)) {
      res.writeHead(308, {
        Location: `${requestUrl.pathname}/${requestUrl.search}`,
        'Cache-Control': 'no-store',
      });
      res.end();
      return;
    }

    if (requestUrl.pathname.startsWith('/apps/core/')) {
      if (!await authorizeManagedApp(req, res, 'core', '/apps/core')) return;
      return dispatchApp(req, res, coreApp, coreTarget, 'core');
    }
    if (requestUrl.pathname.startsWith('/apps/exam/')) {
      if (!await authorizeManagedApp(req, res, 'exam', '/apps/exam')) return;
      return dispatchApp(req, res, examApp, examTarget, 'exam');
    }
    if (requestUrl.pathname.startsWith('/apps/campus/')) {
      if (!await authorizeManagedApp(req, res, 'campus', '/apps/campus')) return;
      return proxyRequest(req, res, campusTarget, 'campus');
    }
    if (requestUrl.pathname.startsWith('/apps/iot/')) {
      if (!await authorizeManagedApp(req, res, 'iot', '/apps/iot')) return;
      return proxyRequest(req, res, mqttTarget, 'iot');
    }

    // 通知服务有历史包袱：/api/notify 精确命中要改写成 /notify，/api/app 需要一次额外授权，
    // 这两条保持手写；其余服务前缀走声明式分发。
    if (requestUrl.pathname === '/api/app' || requestUrl.pathname.startsWith('/api/app/')) {
      if (!await authorizeManagedApp(req, res, 'notify', '/api')) return;
      return dispatchApp(req, res, notifyApp, notifyTarget, 'notify');
    }
    if (requestUrl.pathname === '/api/notify' || requestUrl.pathname.startsWith('/api/notify/')) {
      if (requestUrl.pathname === '/api/notify' || requestUrl.pathname === '/api/notify/') {
        req.url = pathWithQuery('/notify', requestUrl.search);
      } else {
        rewriteServicePrefix(req, '/api/notify');
      }
      return dispatchApp(req, res, notifyApp, notifyTarget, 'notify');
    }
    if (requestUrl.pathname === '/notify-service' || requestUrl.pathname.startsWith('/notify-service/')) {
      rewriteServicePrefix(req, '/notify-service');
      return dispatchApp(req, res, notifyApp, notifyTarget, 'notify');
    }
    if (requestUrl.pathname === '/api/assistant/chat') {
      return handleAssistantChat(req, res);
    }
    if (requestUrl.pathname === '/api/download/parse') {
      return handleDownloadParse(req, res, requestUrl);
    }

    const asset = FILE_TRANSFER_ASSETS.get(requestUrl.pathname);
    if (asset && (req.method === 'GET' || req.method === 'HEAD')) {
      if (requestUrl.pathname === FILE_TRANSFER_PAGE && requestUrl.searchParams.get('client') !== 'android'
        && !await getPlatformSession(req)) {
        return rejectUnauthenticated(req, res, requestUrl.pathname);
      }
      res.writeHead(200, {
        'Content-Type': asset.type + '; charset=utf-8',
        'Content-Length': asset.content.length,
        'Cache-Control': 'no-store',
        'Content-Security-Policy': "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self' "
          + transferSocketOrigin + "; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
        'Referrer-Policy': 'no-referrer',
        'X-Content-Type-Options': 'nosniff',
      });
      return res.end(req.method === 'HEAD' ? undefined : asset.content);
    }

    const route = matchServiceRoute(requestUrl.pathname);
    if (route) {
      const binding = serviceBindings[route.service] || { target: '', app: null };
      rewriteServicePrefix(req, route.prefix, route.rewrite);
      if (route.transport === 'proxy') {
        return proxyRequest(req, res, binding.target, route.service, route);
      }
      return dispatchApp(req, res, binding.app, binding.target, route.service, route);
    }

    if (
      requestUrl.pathname === '/'
      || requestUrl.pathname === '/index.html'
      || requestUrl.pathname === '/index.css'
      || requestUrl.pathname === '/main.js'
      || requestUrl.pathname.startsWith('/website-assets/')
      // 网课卡密站（官网子路径）。少了这两条，/course 会被 fallback 到控制台门户。
      || requestUrl.pathname === '/course'
      || requestUrl.pathname.startsWith('/course/')
    ) {
      if (typeof websiteApp === 'function') {
        return websiteApp(req, res);
      }
    }

    if (requestUrl.pathname === '/console' || requestUrl.pathname.startsWith('/console/')) {
      rewriteServicePrefix(req, '/console');
      return portalApp(req, res);
    }

    return portalApp(req, res);
  }

  async function handleUpgrade(req, socket, head) {
    req.securityOriginalUrl = req.url;
    stripExternalIdentityHeaders(req);
    req.headers['x-request-id'] = crypto.randomUUID();
    const host = normalizeHost(req.headers.host);
    const requestUrl = new URL(req.url || '/', 'http://platform.internal');
    if (hostSets.mqtt.has(host)) {
      if (!mqttTarget) return socket.destroy();
      return proxy.ws(req, socket, head, { target: mqttTarget, proxyTimeout: upstreamTimeout, headers: forwardedHeaders(req) });
    }
    if (requestUrl.pathname === FILE_TRANSFER_SOCKET) {
      const origin = req.headers.origin;
      if (origin && !managedSocketAllowed(req, platformPublicOrigin)) return socket.destroy();
      let session;
      try {
        session = await getPlatformSession(req);
      } catch (error) {
        if (error.name !== 'DeviceSecurityError') throw error;
      }
      if (!session?.sub || (!origin && session.sessionKind !== 'native_app')) {
        return socket.end('HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
      }
      return fileTransfer.upgrade(req, socket, head, session);
    }
    if (requestUrl.pathname === '/apps/iot/ws' || requestUrl.pathname.startsWith('/apps/iot/ws/')) {
      const session = await getPlatformSession(req);
      if (
        !session
        || session.role === 'viewer'
        || !mqttTarget
        || !internalAuthPrivateKey
        || !managedSocketAllowed(req, platformPublicOrigin)
      ) return socket.destroy();
      rewriteServicePrefix(req, '/apps/iot');
      req.headers[PLATFORM_SSO_HEADER] = issueInternalIdentity({
        audience: 'iot',
        session,
        privateKey: internalAuthPrivateKey,
        method: req.method,
        pathname: pathWithQuery(
          new URL(req.url || '/', 'http://platform.internal').pathname,
          new URL(req.url || '/', 'http://platform.internal').search,
        ),
      });
      return proxy.ws(req, socket, head, { target: mqttTarget, proxyTimeout: upstreamTimeout, headers: forwardedHeaders(req) });
    }
    if (requestUrl.pathname === '/iot/ws' || requestUrl.pathname.startsWith('/iot/ws/')) {
      rewriteServicePrefix(req, '/iot');
      if (!mqttTarget) return socket.destroy();
      return proxy.ws(req, socket, head, { target: mqttTarget, proxyTimeout: upstreamTimeout, headers: forwardedHeaders(req) });
    }
    return socket.destroy();
  }

  return {
    handler: async (req, res) => {
      try { return await handler(req, res); } catch (error) {
        if (error.name !== 'DeviceSecurityError') throw error;
        return writeJsonError(res, error.status, error.message, error.code);
      }
    },
    handleUpgrade,
    close: () => {
      fileTransfer.close();
      proxy.close();
      upstreamAgent.destroy();
    },
  };
}

export {
  boundedProxyTimeout,
  isHashedStaticAsset,
  managedSocketAllowed,
  managedWriteAllowed,
  normalizeHost,
  normalizeProxyError,
  parseHosts,
  rewriteServicePrefix,
  stripExternalIdentityHeaders,
};
