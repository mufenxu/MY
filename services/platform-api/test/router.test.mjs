import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import express from 'express';
import { createApp } from '../../../apps/admin-console/src/app.js';
import { loadConfig } from '../../../apps/admin-console/src/config.js';
import { parseCookies } from '../../../apps/admin-console/src/auth.js';
import { createTestDevice } from '../../../apps/admin-console/test/helpers/native-device.js';
import { writeRateLimited } from '../src/http-errors.mjs';
import {
  SERVICE_ROUTE_TABLE,
  boundedProxyTimeout,
  createOfficialWebsiteApp,
  createPlatformRouter,
  isHashedStaticAsset,
  managedSocketAllowed,
  managedWriteAllowed,
  matchServiceRoute,
  normalizeProxyError,
} from '../src/router.mjs';

const { privateKey: testPrivateKey } = crypto.generateKeyPairSync('ed25519');
const TEST_PRIVATE_KEY = testPrivateKey.export({ format: 'der', type: 'pkcs8' }).toString('base64url');

test('device-bound gateway requests verify original URL and body before embedded or proxied side effects', async () => {
  for (const proxied of [false, true]) {
    const device = createTestDevice('https://admin.example.com');
    const config = { ...loadConfig({ NODE_ENV: 'development' }), authDisabled: false, requireMfa: false,
      publicOrigin: 'https://admin.example.com', sessionSecret: 'g'.repeat(32), adminUsername: 'operator', adminPasswordHash: 'unused-test-hash' };
    const portalApp = createApp({ config });
    const account = await portalApp.locals.authStore.findAccount('operator');
    const issued = portalApp.locals.sessionRegistry.issue({ username: 'operator', accountId: account.id, ttlHours: 24,
      sessionKind: 'native_app', nativeSecurity: { thumbprint: device.thumbprint, integrity: 'unverified', attestedAt: 0, versionCode: 0 } });
    const cookie = `my_platform_session=${issued.token}`;
    let calls = 0;
    const receiver = (req, res) => {
      let body = '';
      req.setEncoding('utf8');
      req.on('data', (chunk) => { body += chunk; });
      req.on('end', () => {
        calls += 1;
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ url: req.url, body }));
      });
    };
    const upstream = proxied ? http.createServer(receiver) : null;
    if (upstream) await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const router = createPlatformRouter({ portalApp, coreApp: receiver,
      coreTarget: upstream ? `http://127.0.0.1:${upstream.address().port}` : '',
      internalAuthPrivateKey: TEST_PRIVATE_KEY, platformPublicOrigin: config.publicOrigin,
      getPlatformSession: async (req) => {
        const token = parseCookies(req.headers.cookie).my_platform_session;
        return portalApp.locals.verifyConsoleRequest(req, await portalApp.locals.verifyConsoleSession(token), token);
      },
    });
    try {
      await withServer(router, async (port) => {
        const url = `http://127.0.0.1:${port}/apps/core/api/echo?id=1`;
        const raw = '{ "value": "安全请求" }';
        const headers = { 'Content-Type': 'application/json', 'X-Platform-Request': 'console', Origin: config.publicOrigin, Cookie: cookie,
          DPoP: device.sign('/apps/core/api/echo?id=1', { body: raw, cookie }) };
        const accepted = await fetch(url, { method: 'POST', headers, body: raw });
        const acceptedBody = await accepted.json();
        assert.equal(accepted.status, 200, acceptedBody.code);
        assert.deepEqual(acceptedBody, { url: '/api/echo?id=1', body: raw });
        const replayed = await fetch(url, { method: 'POST', headers, body: raw });
        assert.equal(replayed.status, 403);
        assert.equal((await replayed.json()).code, 'DEVICE_PROOF_REPLAYED');
        const tampered = await fetch(url, { method: 'POST', headers, body: raw.replace('安全', '篡改') });
        assert.equal(tampered.status, 403);
        assert.equal((await tampered.json()).code, 'DEVICE_PROOF_INVALID');
        const changedQuery = await fetch(url.replace('id=1', 'id=2'), { method: 'POST', headers, body: raw });
        assert.equal(changedQuery.status, 403);
        const missing = await fetch(url, { method: 'POST', headers: { ...headers, DPoP: '' }, body: raw });
        assert.equal(missing.status, 403);
        assert.equal(calls, 1);
      });
    } finally {
      if (upstream) {
        upstream.closeAllConnections();
        await new Promise((resolve) => upstream.close(resolve));
      }
    }
  }
});

function echoApp(name) {
  return (req, res) => {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ name, url: req.url }));
  };
}

async function withServer(router, callback) {
  const server = http.createServer(router.handler);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  try {
    await callback(server.address().port);
  } finally {
    await new Promise((resolve) => server.close(resolve));
    router.close();
  }
}

async function request(port, pathname, host = 'admin.example.com', headers = {}, method = 'GET') {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: '127.0.0.1', port, path: pathname, method, headers: { Host: host, ...headers } }, (res) => {
      let body = '';
      res.setEncoding('utf8');
      res.on('data', (chunk) => { body += chunk; });
      res.on('end', () => resolve({
        body: body ? JSON.parse(body) : null,
        headers: res.headers,
        status: res.statusCode,
      }));
    });
    req.on('error', reject);
    req.end();
  });
}

test('host routing preserves legacy application URLs', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
    coreHosts: 'xcx.example.com',
    examHosts: 'exam.example.com',
    notifyHosts: 'notify.example.com',
  });

  await withServer(router, async (port) => {
    assert.deepEqual((await request(port, '/api/users?limit=1', 'xcx.example.com')).body, {
      name: 'core',
      url: '/api/users?limit=1',
    });
    assert.equal((await request(port, '/', 'exam.example.com')).body.name, 'exam');
    assert.equal((await request(port, '/healthz', 'notify.example.com')).body.name, 'notify');
    assert.equal((await request(port, '/')).body.name, 'portal');
  });
});

test('app notification routes require a platform session and receive a notify identity', async () => {
  const notifyApp = (req, res) => {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({
      url: req.url,
      identity: req.headers['x-my-platform-sso'] || '',
    }));
  };
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    notifyApp,
    getPlatformSession: (req) => req.headers.cookie
      ? { sub: 'alice', role: 'operator', nonce: 'alice-session', exp: Math.floor(Date.now() / 1000) + 60 }
      : null,
    internalAuthPrivateKey: TEST_PRIVATE_KEY,
    platformPublicOrigin: 'https://admin.example.com',
  });

  await withServer(router, async (port) => {
    const rejected = await request(port, '/api/app/notifications?limit=20');
    assert.equal(rejected.status, 401);

    const accepted = await request(port, '/api/app/notifications?limit=20', 'admin.example.com', {
      Cookie: 'my_platform_session=test-session',
    });
    assert.equal(accepted.status, 200);
    assert.equal(accepted.body.url, '/app/notifications?limit=20');
    assert.ok(accepted.body.identity);
  });
});

test('official website owns the root and an isolated asset namespace', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    websiteApp: echoApp('website'),
  });

  await withServer(router, async (port) => {
    assert.equal((await request(port, '/')).body.name, 'website');
    assert.equal((await request(port, '/console')).body.name, 'portal');
    assert.deepEqual((await request(port, '/.well-known/openid-configuration')).body, {
      name: 'portal',
      url: '/.well-known/openid-configuration',
    });
    assert.equal((await request(port, '/website-assets/index-12345678.js')).body.name, 'website');
    assert.equal((await request(port, '/assets/console-12345678.js')).body.name, 'portal');
  });
});

test('course card site stays on the official website app instead of falling back to the portal', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    websiteApp: echoApp('website'),
  });

  await withServer(router, async (port) => {
    // 网关只按文档路径分流：`/course` 和任意子路径都必须交给官网 app，
    // 否则 hash 路由刷新会被 fallback 到控制台门户。
    assert.equal((await request(port, '/course')).body.name, 'website');
    assert.equal((await request(port, '/course/')).body.name, 'website');
    assert.equal((await request(port, '/course/orders')).body.name, 'website');
    assert.equal((await request(port, '/course?from=home')).body.name, 'website');
    // 前缀相近但不是 `/course` 的路径不能被误吞。
    assert.equal((await request(port, '/courseware')).body.name, 'portal');
    assert.equal((await request(port, '/courses')).body.name, 'portal');
  });
});

test('course card site serves its own document without an extra redirect', async () => {
  const staticPath = fs.mkdtempSync(path.join(os.tmpdir(), 'my-course-site-'));
  const distPath = path.join(staticPath, 'dist');
  const coursePath = path.join(distPath, 'course');
  fs.mkdirSync(coursePath, { recursive: true });
  fs.writeFileSync(path.join(distPath, 'index.html'), '<!doctype html><title>MY</title>');
  fs.writeFileSync(path.join(coursePath, 'index.html'), '<!doctype html><title>课程卡密</title>');

  const app = createOfficialWebsiteApp({ staticPath });
  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;

  try {
    for (const target of ['/course', '/course/', '/course/orders']) {
      const response = await fetch(`${origin}${target}`, { redirect: 'manual' });
      assert.equal(response.status, 200, `${target} must be served directly`);
      assert.match(await response.text(), /课程卡密/);
      assert.equal(response.headers.get('cache-control'), 'public, max-age=60, stale-while-revalidate=300');
    }

    const rootResponse = await fetch(`${origin}/`);
    assert.match(await rootResponse.text(), /<title>MY<\/title>/);
  } finally {
    await new Promise((resolve) => server.close(resolve));
    fs.rmSync(staticPath, { recursive: true, force: true });
  }
});

test('official website briefly caches documents and caches hashed assets immutably', async () => {
  const staticPath = fs.mkdtempSync(path.join(os.tmpdir(), 'my-official-website-'));
  const distPath = path.join(staticPath, 'dist');
  const assetsPath = path.join(distPath, 'website-assets');
  fs.mkdirSync(assetsPath, { recursive: true });
  fs.writeFileSync(path.join(distPath, 'index.html'), '<!doctype html><title>MY</title>');
  fs.writeFileSync(path.join(assetsPath, 'index-AbCd1234.js'), 'console.log("MY");');

  const app = createOfficialWebsiteApp({ staticPath });
  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;

  try {
    const documentResponse = await fetch(`${origin}/`);
    assert.equal(documentResponse.status, 200);
    assert.equal(documentResponse.headers.get('cache-control'), 'public, max-age=60, stale-while-revalidate=300');
    assert.ok(!documentResponse.headers.get('content-security-policy').includes('fonts.googleapis.com'));

    const assetResponse = await fetch(`${origin}/website-assets/index-AbCd1234.js`);
    assert.equal(assetResponse.status, 200);
    assert.equal(assetResponse.headers.get('cache-control'), 'public, max-age=31536000, immutable');
  } finally {
    await new Promise((resolve) => server.close(resolve));
    fs.rmSync(staticPath, { recursive: true, force: true });
  }
});

test('official website CSP allows exactly the inline scripts present in the served document', async () => {
  const staticPath = fs.mkdtempSync(path.join(os.tmpdir(), 'my-official-website-csp-'));
  const distPath = path.join(staticPath, 'dist');
  fs.mkdirSync(distPath, { recursive: true });
  const inline = "\r\n  document.documentElement.dataset.theme = 'dark';\r\n";
  fs.writeFileSync(
    path.join(distPath, 'index.html'),
    `<!doctype html><script>${inline}</script><script type="module" src="./website-assets/a.js"></script>`,
  );
  // 浏览器对 CRLF 归一成 LF 之后的内容算哈希
  const expected = crypto.createHash('sha256').update(inline.replace(/\r\n/g, '\n')).digest('base64');

  const app = createOfficialWebsiteApp({ staticPath });
  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));

  try {
    const response = await fetch(`http://127.0.0.1:${server.address().port}/`);
    const csp = response.headers.get('content-security-policy');
    assert.match(csp, /script-src 'self' 'sha256-[A-Za-z0-9+/=]+';/);
    assert.ok(csp.includes(`'sha256-${expected}'`));
    assert.ok(!csp.includes("'unsafe-inline'"));
    assert.equal(csp.match(/'sha256-/g).length, 1, 'external scripts must not get a hash');
  } finally {
    await new Promise((resolve) => server.close(resolve));
    fs.rmSync(staticPath, { recursive: true, force: true });
  }
});

test('campus and IoT legacy domains stay behind the platform gateway', async () => {
  const upstream = http.createServer(echoApp('internal-service'));
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const target = `http://127.0.0.1:${upstream.address().port}`;
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    campusTarget: target,
    mqttTarget: target,
    campusHosts: 'campus.example.com',
    mqttHosts: 'iot.example.com',
  });
  try {
    await withServer(router, async (port) => {
      assert.equal((await request(port, '/api/ready', 'campus.example.com')).body.name, 'internal-service');
      assert.equal((await request(port, '/api/devices', 'iot.example.com')).body.name, 'internal-service');
    });
  } finally {
    await new Promise((resolve) => upstream.close(resolve));
  }
});

test('gateway reuses upstream connections and drops them before the upstream idle limit', { timeout: 20_000 }, async () => {
  const upstream = http.createServer(echoApp('internal-service'));
  // 与真实上游一致：Node 默认与 campus-service 都是 5s
  upstream.keepAliveTimeout = 5_000;
  let connections = 0;
  upstream.on('connection', () => { connections += 1; });
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    campusTarget: `http://127.0.0.1:${upstream.address().port}`,
    campusHosts: 'campus.example.com',
  });
  try {
    await withServer(router, async (port) => {
      for (let index = 0; index < 4; index += 1) {
        const response = await request(port, '/api/ready', 'campus.example.com');
        assert.equal(response.status, 200);
        assert.equal(response.body.name, 'internal-service');
      }
      assert.equal(connections, 1, 'sequential requests must share one upstream connection');

      // 空闲超过网关的 3s 上限（仍小于上游的 5s）后，必须换新连接而不是撞上被关闭的旧连接
      await new Promise((resolve) => setTimeout(resolve, 3_600));
      const afterIdle = await request(port, '/api/ready', 'campus.example.com');
      assert.equal(afterIdle.status, 200);
      assert.equal(connections, 2, 'an idle upstream socket must be discarded before the upstream closes it');
    });
  } finally {
    router.close();
    upstream.closeAllConnections();
    await new Promise((resolve) => upstream.close(resolve));
  }
});

test('viewer sessions can inspect managed apps but cannot mutate them', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
    getPlatformSession: () => ({ sub: 'viewer', role: 'viewer', nonce: 'viewer-session' }),
    internalAuthPrivateKey: TEST_PRIVATE_KEY,
    platformPublicOrigin: 'https://admin.example.com',
  });

  await withServer(router, async (port) => {
    const read = await request(port, '/apps/core/api/users');
    assert.equal(read.status, 200);
    const write = await request(port, '/apps/core/api/users', 'admin.example.com', {
      Origin: 'https://admin.example.com',
      'Sec-Fetch-Site': 'same-origin',
    }, 'POST');
    assert.equal(write.status, 403);
    assert.equal(write.body.code, 'PLATFORM_READ_ONLY');
  });
});

test('unified paths map clean routes to each service API', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
  });

  await withServer(router, async (port) => {
    assert.deepEqual((await request(port, '/core/users?page=2')).body, { name: 'core', url: '/api/users?page=2' });
    assert.deepEqual((await request(port, '/core/health')).body, { name: 'core', url: '/health' });
    assert.deepEqual((await request(port, '/exam/public/categories')).body, { name: 'exam', url: '/api/public/categories' });
    assert.deepEqual((await request(port, '/exam/version')).body, { name: 'exam', url: '/version' });
    assert.deepEqual((await request(port, '/notify-service/healthz')).body, { name: 'notify', url: '/healthz' });
  });
});

test('managed app paths require the platform session and inject an internal identity', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: (req, res) => {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ name: 'core', url: req.url, sso: req.headers['x-my-platform-sso'] || '' }));
    },
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
    getPlatformSession: (req) => req.headers.cookie === 'session=valid'
      ? { sub: 'admin', role: 'super_admin', nonce: 'session-nonce' }
      : null,
    internalAuthPrivateKey: TEST_PRIVATE_KEY,
    platformPublicOrigin: 'https://admin.example.com',
  });

  await withServer(router, async (port) => {
    const canonical = await request(port, '/apps/core?tab=users');
    assert.equal(canonical.status, 308);
    assert.equal(canonical.headers.location, '/apps/core/?tab=users');

    const denied = await request(port, '/apps/core/api/users');
    assert.equal(denied.status, 401);
    assert.equal(denied.body.code, 'PLATFORM_SESSION_REQUIRED');

    const documentRedirect = await request(port, '/apps/core/dashboard?tab=users', 'admin.example.com', {
      Accept: 'text/html',
    });
    assert.equal(documentRedirect.status, 302);
    assert.equal(documentRedirect.headers.location, '/console?returnTo=%2Fapps%2Fcore%2Fdashboard%3Ftab%3Dusers');

    const allowed = await request(port, '/apps/core/api/users?limit=1', 'admin.example.com', {
      Cookie: 'session=valid',
      'X-My-Platform-Sso': 'forged',
    });
    assert.equal(allowed.status, 200);
    assert.equal(allowed.body.url, '/api/users?limit=1');
    assert.notEqual(allowed.body.sso, 'forged');
    assert.match(allowed.body.sso, /^[^.]+\.[^.]+$/);
  });
});

test('managed IoT paths discard browser bearer headers while public APIs preserve them', async () => {
  const upstream = http.createServer((req, res) => {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({
      authorization: req.headers.authorization || '',
      sso: req.headers['x-my-platform-sso'] || '',
      url: req.url,
    }));
  });
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    mqttTarget: `http://127.0.0.1:${upstream.address().port}`,
    getPlatformSession: (req) => req.headers.cookie === 'session=valid'
      ? { sub: 'admin', role: 'super_admin', nonce: 'session-nonce' }
      : null,
    internalAuthPrivateKey: TEST_PRIVATE_KEY,
    platformPublicOrigin: 'https://admin.example.com',
  });

  try {
    await withServer(router, async (port) => {
      const managed = await request(port, '/apps/iot/api/info', 'admin.example.com', {
        Authorization: 'Bearer stale-browser-key',
        Cookie: 'session=valid',
      });
      assert.equal(managed.status, 200);
      assert.equal(managed.body.authorization, '');
      assert.match(managed.body.sso, /^[^.]+\.[^.]+$/);
      assert.equal(managed.body.url, '/api/info');

      const publicApi = await request(port, '/api/iot/api/devices', 'admin.example.com', {
        Authorization: 'Bearer external-api-key',
      });
      assert.equal(publicApi.status, 200);
      assert.equal(publicApi.body.authorization, 'Bearer external-api-key');
      assert.equal(publicApi.body.sso, '');
      assert.equal(publicApi.body.url, '/api/devices');
    });
  } finally {
    await new Promise((resolve) => upstream.close(resolve));
  }
});

test('canonical single-domain API paths preserve existing service authentication', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
  });

  await withServer(router, async (port) => {
    assert.deepEqual((await request(port, '/api/core/auth/login')).body, { name: 'core', url: '/api/auth/login' });
    assert.deepEqual((await request(port, '/api/exam/api/public/runtime-config')).body, {
      name: 'exam',
      url: '/api/public/runtime-config',
    });
    assert.deepEqual((await request(port, '/api/exam/client/major-categories')).body, {
      name: 'exam',
      url: '/major-categories',
    });
    assert.deepEqual((await request(port, '/api/exam/client/api/user/login')).body, {
      name: 'exam',
      url: '/api/user/login',
    });
    assert.deepEqual((await request(port, '/api/notify/healthz')).body, { name: 'notify', url: '/healthz' });
    assert.deepEqual((await request(port, '/api/notify')).body, { name: 'notify', url: '/notify' });
  });
});

test('gateway strips externally supplied platform and service identity headers', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    notifyApp: (req, res) => {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({
        caller: req.headers['x-my-service-caller'] || '',
        signature: req.headers['x-my-service-signature'] || '',
        sso: req.headers['x-my-platform-sso'] || '',
      }));
    },
  });
  await withServer(router, async (port) => {
    const response = await request(port, '/api/notify', 'admin.example.com', {
      'X-My-Platform-Sso': 'forged',
      'X-My-Service-Caller': 'forged-service',
      'X-My-Service-Signature': 'forged-signature',
    });
    assert.deepEqual(response.body, { caller: '', signature: '', sso: '' });
  });
});

test('managed writes and sockets require the exact public origin', () => {
  const publicOrigin = 'https://admin.example.com';
  assert.equal(managedWriteAllowed({ method: 'GET', headers: {} }, publicOrigin), true);
  assert.equal(managedWriteAllowed({ method: 'POST', headers: { origin: publicOrigin, 'sec-fetch-site': 'same-origin' } }, publicOrigin), true);
  assert.equal(managedWriteAllowed({ method: 'POST', headers: { origin: 'https://evil.example.com', 'sec-fetch-site': 'cross-site' } }, publicOrigin), false);
  assert.equal(managedWriteAllowed({ method: 'POST', headers: {} }, publicOrigin), false);
  assert.equal(managedSocketAllowed({ headers: { origin: publicOrigin, 'sec-fetch-site': 'same-origin' } }, publicOrigin), true);
  assert.equal(managedSocketAllowed({ headers: { origin: 'https://other.example.com', 'sec-fetch-site': 'same-site' } }, publicOrigin), false);
});

test('optional service targets preserve routing and emit low-cardinality metrics', async () => {
  const upstream = http.createServer(echoApp('external-core'));
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const metrics = [];
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('in-process-core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
    coreTarget: `http://127.0.0.1:${upstream.address().port}`,
    recordProxyMetric: (metric) => metrics.push(metric),
  });

  try {
    await withServer(router, async (port) => {
      const response = await request(port, '/api/core/ping?value=1');
      assert.deepEqual(response.body, { name: 'external-core', url: '/api/ping?value=1' });
    });
  } finally {
    await new Promise((resolve) => upstream.close(resolve));
  }

  assert.equal(metrics.length, 1);
  assert.deepEqual(
    { service: metrics[0].service, outcome: metrics[0].outcome, statusClass: metrics[0].statusClass, errorKind: metrics[0].errorKind },
    { service: 'core', outcome: 'success', statusClass: '2xx', errorKind: 'none' },
  );
  assert.equal(Number.isFinite(metrics[0].durationMs), true);
});

test('proxy timeout and error classification are bounded and stable', () => {
  assert.equal(boundedProxyTimeout(1), 1_000);
  assert.equal(boundedProxyTimeout(999_999), 120_000);
  assert.equal(normalizeProxyError({ code: 'ETIMEDOUT' }), 'timeout');
  assert.equal(normalizeProxyError({ code: 'ECONNREFUSED' }), 'connect');
  assert.equal(normalizeProxyError({ code: 'EPIPE' }), 'aborted');
  assert.equal(normalizeProxyError({ code: 'UNEXPECTED' }), 'other');
  assert.equal(isHashedStaticAsset('C:\\dist\\assets\\index-AbCd1234.js'), true);
  assert.equal(isHashedStaticAsset('C:\\dist\\website-assets\\index-AbCd1234.js'), true);
  assert.equal(isHashedStaticAsset('C:\\dist\\assets\\index.js'), false);
  assert.equal(isHashedStaticAsset('C:\\dist\\favicon.png'), false);
});

test('proxy timeout aborts a stalled upstream and returns 504', async () => {
  const upstream = http.createServer(() => {});
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const metrics = [];
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('in-process-core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
    coreTarget: `http://127.0.0.1:${upstream.address().port}`,
    proxyTimeoutMs: 1_000,
    recordProxyMetric: (metric) => metrics.push(metric),
  });

  try {
    await withServer(router, async (port) => {
      const response = await request(port, '/api/core/stalled');
      assert.equal(response.status, 504);
      assert.equal(response.body.code, 'UPSTREAM_TIMEOUT');
      // 网关自己的 5xx 必须和业务服务同一份信封，否则前端拿不到 requestId 排障。
      assert.equal(response.body.ok, false);
      assert.equal(response.body.success, false);
      assert.equal(response.body.message, response.body.error);
      assert.match(response.body.message, /[\u4e00-\u9fa5]/);
      assert.equal(response.body.requestId, response.headers['x-request-id']);
    });
  } finally {
    upstream.closeAllConnections?.();
    await new Promise((resolve) => upstream.close(resolve));
  }

  assert.equal(metrics.length, 1);
  assert.equal(metrics[0].service, 'core');
  assert.equal(metrics[0].outcome, 'error');
  assert.equal(metrics[0].statusClass, '5xx');
  assert.equal(metrics[0].errorKind, 'timeout');
});

test('proxy timeout aborts a partial upstream response instead of hanging the client', async () => {
  const upstream = http.createServer((_req, res) => {
    res.writeHead(200, { 'Content-Type': 'text/plain' });
    res.write('partial');
  });
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const metrics = [];
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('in-process-core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
    coreTarget: `http://127.0.0.1:${upstream.address().port}`,
    proxyTimeoutMs: 1_000,
    recordProxyMetric: (metric) => metrics.push(metric),
  });

  try {
    await withServer(router, async (port) => {
      const outcome = await new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error('partial proxy response did not terminate')), 2_500);
        const req = http.get({ host: '127.0.0.1', port, path: '/api/core/partial' }, (res) => {
          const finish = (value) => {
            clearTimeout(timer);
            resolve(value);
          };
          res.resume();
          res.once('aborted', () => finish('aborted'));
          res.once('error', () => finish('error'));
          res.once('end', () => finish('end'));
        });
        req.once('error', (error) => {
          clearTimeout(timer);
          reject(error);
        });
      });
      assert.notEqual(outcome, 'end');
    });
  } finally {
    upstream.closeAllConnections?.();
    await new Promise((resolve) => upstream.close(resolve));
  }

  assert.equal(metrics.length, 1);
  assert.equal(metrics[0].outcome, 'error');
  assert.equal(metrics[0].errorKind, 'timeout');
});

test('proxy metrics classify upstream 5xx responses as errors', async () => {
  const upstream = http.createServer((_req, res) => {
    res.writeHead(503, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ error: 'unavailable' }));
  });
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const metrics = [];
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('core'),
    examApp: echoApp('exam'),
    notifyApp: echoApp('notify'),
    coreTarget: `http://127.0.0.1:${upstream.address().port}`,
    recordProxyMetric: (metric) => metrics.push(metric),
  });

  try {
    await withServer(router, async (port) => {
      assert.equal((await request(port, '/api/core/failure')).status, 503);
    });
  } finally {
    await new Promise((resolve) => upstream.close(resolve));
  }

  assert.equal(metrics.length, 1);
  assert.equal(metrics[0].outcome, 'error');
  assert.equal(metrics[0].statusClass, '5xx');
  assert.equal(metrics[0].errorKind, 'upstream');
});
test('download parsing requires a session and reports bounded metrics', async () => {
  const metrics = [];
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    recordDownloadMetric: (metric) => metrics.push(metric),
  });

  await withServer(router, async (port) => {
    const unauthorized = await request(port, '/api/download/parse?url=https%3A%2F%2Fv.douyin.com%2Fabc%2F');
    assert.equal(unauthorized.status, 401);
    assert.equal(unauthorized.body.code, 'PLATFORM_SESSION_REQUIRED');

    const wrongMethod = await request(port, '/api/download/parse', 'admin.example.com', {}, 'POST');
    assert.equal(wrongMethod.status, 405);
    assert.equal(wrongMethod.body.code, 'METHOD_NOT_ALLOWED');
  });

  assert.deepEqual(
    metrics.map((metric) => ({ outcome: metric.outcome, errorKind: metric.errorKind, statusClass: metric.statusClass })),
    [
      { outcome: 'error', errorKind: 'auth', statusClass: '4xx' },
      { outcome: 'error', errorKind: 'method', statusClass: '4xx' },
    ],
  );
  assert.equal(metrics.every((metric) => Number.isFinite(metric.durationMs)), true);
});

test('download parsing rejects internal targets after authentication', async () => {
  const metrics = [];
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    getPlatformSession: () => ({ sub: 'tester' }),
    recordDownloadMetric: (metric) => metrics.push(metric),
  });

  await withServer(router, async (port) => {
    const response = await request(port, '/api/download/parse?url=http%3A%2F%2F169.254.169.254%2Flatest%2Fmeta-data%2F');
    assert.equal(response.status, 400);
    assert.equal(response.body.code, 'BLOCKED_TARGET');
  });

  assert.equal(metrics.length, 1);
  assert.deepEqual(
    { outcome: metrics[0].outcome, errorKind: metrics[0].errorKind, statusClass: metrics[0].statusClass },
    { outcome: 'error', errorKind: 'BLOCKED_TARGET', statusClass: '4xx' },
  );
});
test('service route table is the single source of gateway prefixes', () => {
  assert.deepEqual(
    SERVICE_ROUTE_TABLE.map((entry) => entry.prefix),
    ['/api/core', '/api/exam/client', '/api/exam', '/api/campus', '/api/iot', '/core', '/exam', '/campus', '/iot'],
  );
  // 最长前缀优先：/api/exam/client 不能被 /api/exam 抢走
  assert.equal(matchServiceRoute('/api/exam/client/exams').prefix, '/api/exam/client');
  assert.equal(matchServiceRoute('/api/exam/client').prefix, '/api/exam/client');
  assert.equal(matchServiceRoute('/api/exam/users').prefix, '/api/exam');
  assert.equal(matchServiceRoute('/api/core').prefix, '/api/core');
  assert.equal(matchServiceRoute('/api/corefoo'), null);
  assert.equal(matchServiceRoute('/api/notify'), null);
  assert.deepEqual(
    SERVICE_ROUTE_TABLE.find((entry) => entry.prefix === '/api/exam').longRunning,
    ['/api/user/ai/question-analysis'],
  );
});

test('health probe paths are not rewritten into /api/...', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    coreApp: echoApp('core'),
    examApp: echoApp('exam'),
  });

  await withServer(router, async (port) => {
    const readyz = await request(port, '/api/core/readyz');
    assert.deepEqual(readyz.body, { name: 'core', url: '/readyz' });
    const livez = await request(port, '/api/exam/livez');
    assert.deepEqual(livez.body, { name: 'exam', url: '/livez' });
    const version = await request(port, '/api/core/version');
    assert.deepEqual(version.body, { name: 'core', url: '/version' });
  });
});

test('gateway exposes its own livez/readyz/version probes', async () => {
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    readinessCheck: async () => false,
    serviceVersion: 'test-revision',
  });

  await withServer(router, async (port) => {
    const live = await request(port, '/livez');
    assert.equal(live.status, 200);
    assert.deepEqual(live.body, { status: 'ok', service: 'platform-api', version: 'test-revision' });

    const notReady = await request(port, '/readyz');
    assert.equal(notReady.status, 503);
    assert.equal(notReady.body.status, 'not-ready');
    assert.equal(notReady.body.service, 'platform-api');

    const version = await request(port, '/version');
    assert.equal(version.status, 200);
    assert.equal(version.body.version, 'test-revision');

    const healthz = await request(port, '/healthz');
    assert.equal(healthz.status, 503);
  });
});

test('unconfigured upstream returns a unified 503 envelope', async () => {
  const router = createPlatformRouter({ portalApp: echoApp('portal') });

  await withServer(router, async (port) => {
    const response = await request(port, '/api/campus/courses');
    assert.equal(response.status, 503);
    assert.equal(response.body.ok, false);
    assert.equal(response.body.success, false);
    assert.equal(response.body.code, 'UPSTREAM_NOT_CONFIGURED');
    assert.equal(response.body.requestId, response.headers['x-request-id']);
  });
});

test('rate-limited responses carry Retry-After and RateLimit headers', () => {
  const headers = {};
  const res = {
    headersSent: false,
    destroyed: false,
    getHeader: (name) => headers[name.toLowerCase()],
    setHeader: (name, value) => { headers[name.toLowerCase()] = value; },
    writeHead(status, outgoing) { this.status = status; this.outgoing = outgoing; },
    end(body) { this.rawBody = body; },
  };
  res.setHeader('X-Request-Id', 'req-rate-1');

  writeRateLimited(res, { code: 'AI_RATE_LIMITED', retryAfter: 17, limit: 20 });

  assert.equal(res.status, 429);
  assert.equal(res.outgoing['Retry-After'], '17');
  assert.equal(res.outgoing['RateLimit-Limit'], '20');
  assert.equal(res.outgoing['RateLimit-Remaining'], '0');
  assert.equal(res.outgoing['RateLimit-Reset'], '17');

  const body = JSON.parse(res.rawBody);
  assert.equal(body.ok, false);
  assert.equal(body.code, 'AI_RATE_LIMITED');
  assert.equal(body.retryAfter, 17);
  assert.equal(body.requestId, 'req-rate-1');
  assert.match(body.message, /[\u4e00-\u9fa5]/);
});

test('proxied services receive one client address resolved by the gateway trust setting', async () => {
  // Every business service trusts exactly one proxy hop, as compose.yml configures them.
  const upstreamApp = express();
  upstreamApp.set('trust proxy', 1);
  upstreamApp.use((req, res) => res.json({ ip: req.ip, forwardedFor: req.headers['x-forwarded-for'] || '' }));
  const upstream = http.createServer(upstreamApp);
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const target = `http://127.0.0.1:${upstream.address().port}`;

  async function seenByUpstream(trustProxy, forwardedFor) {
    const router = createPlatformRouter({ portalApp: echoApp('portal'), coreTarget: target, trustProxy });
    let body;
    await withServer(router, async (port) => {
      const headers = forwardedFor === undefined ? {} : { 'X-Forwarded-For': forwardedFor };
      body = (await request(port, '/api/core/ping', 'admin.example.com', headers)).body;
    });
    return body;
  }

  const gatewayPeer = /^(?:::ffff:)?127\.0\.0\.1$/;
  try {
    // One trusted proxy in front (Nginx): two clients stay two addresses, each a single value.
    assert.deepEqual(await seenByUpstream(1, '203.0.113.10'), { ip: '203.0.113.10', forwardedFor: '203.0.113.10' });
    assert.deepEqual(await seenByUpstream(1, '198.51.100.20'), { ip: '198.51.100.20', forwardedFor: '198.51.100.20' });
    // Entries the client prepended are not trusted; only the one the proxy wrote last counts.
    assert.equal((await seenByUpstream(1, '192.0.2.99, 203.0.113.10')).ip, '203.0.113.10');
    // No trusted proxy, no header, or a value that is not an address: fall back to the gateway's peer.
    assert.match((await seenByUpstream(false, '203.0.113.10')).ip, gatewayPeer);
    assert.match((await seenByUpstream(1, undefined)).ip, gatewayPeer);
    assert.match((await seenByUpstream(1, 'not-an-address')).ip, gatewayPeer);
  } finally {
    upstream.closeAllConnections();
    await new Promise((resolve) => upstream.close(resolve));
  }
});

test('WebSocket upgrades carry the same resolved client address', { timeout: 10_000 }, async () => {
  let forwardedFor = null;
  const upstream = http.createServer();
  upstream.on('upgrade', (req, socket) => {
    forwardedFor = req.headers['x-forwarded-for'] || '';
    socket.end('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n');
  });
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const router = createPlatformRouter({
    portalApp: echoApp('portal'),
    mqttTarget: `http://127.0.0.1:${upstream.address().port}`,
    trustProxy: 1,
  });
  const gateway = http.createServer(router.handler);
  gateway.on('upgrade', (req, socket, head) => router.handleUpgrade(req, socket, head));
  await new Promise((resolve) => gateway.listen(0, '127.0.0.1', resolve));
  try {
    await new Promise((resolve, reject) => {
      const req = http.request({
        host: '127.0.0.1',
        port: gateway.address().port,
        path: '/iot/ws',
        headers: { Host: 'admin.example.com', Connection: 'Upgrade', Upgrade: 'websocket', 'X-Forwarded-For': '203.0.113.10' },
      });
      req.on('upgrade', (_res, socket) => { socket.destroy(); resolve(); });
      req.on('response', (res) => { res.resume(); reject(new Error(`Upgrade was answered with ${res.statusCode}`)); });
      req.on('error', reject);
      req.end();
    });
    assert.equal(forwardedFor, '203.0.113.10');
  } finally {
    router.close();
    gateway.closeAllConnections();
    upstream.closeAllConnections();
    await Promise.all([gateway, upstream].map((server) => new Promise((resolve) => server.close(resolve))));
  }
});
