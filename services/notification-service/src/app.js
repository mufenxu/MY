const crypto = require('crypto');
const express = require('express');
const rateLimit = require('express-rate-limit');
const helmet = require('helmet');
const morgan = require('morgan');
const { verifyPlatformSsoRequest, verifyServiceRequest } = require('@my-platform/platform-auth');
const { z } = require('zod');

const WeComClient = require('./wecom-client');
const { CmccClient } = require('./cmcc-client');
const { resolveCmccAutoReply } = require('./cmcc-commands');
const { notificationSchema, buildWeComPayload } = require('./notification-schema');
const { createNotificationOrchestrator } = require('./notification-orchestrator');
const { createMemoryNotificationStore } = require('./notification-store');
const { createAppPushDispatcher } = require('./app-push');
const { createFcmProvider } = require('./center-providers');
const { createNotificationCenter } = require('./notification-center');
const {
  appDeviceSchema,
  appNotificationSchema,
  appPreferenceSchema,
  toCmccText,

} = require('./app-notification-schema');
const {
  API_CLIENT_SCOPES,
  apiClientCreateSchema,
  apiClientIdSchema,
  apiClientRevokeSchema,
  apiClientRotateSchema,
  apiClientUpdateSchema,
  buildOpenApiDocument,
  hasScope,
  requiresBroadcastScope,
} = require('./api-access');

function safeEqual(left, right) {
  const a = Buffer.from(String(left || ''));
  const b = Buffer.from(String(right || ''));
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function createReplayGuard({ ttlMs = 60_000, maxEntries = 4_096 } = {}) {
  const seen = new Map();
  return ({ caller, nonce, timestamp }) => {
    const now = Date.now();
    for (const [key, expiresAt] of seen) {
      if (expiresAt <= now) seen.delete(key);
    }
    const key = `${caller}:${nonce}`;
    if (seen.has(key)) return false;
    seen.set(key, Math.max(now, timestamp) + ttlMs);
    while (seen.size > maxEntries) seen.delete(seen.keys().next().value);
    return true;
  };
}

function httpError(status, code, message) {
  const error = new Error(message);
  error.status = status;
  error.code = code;
  return error;
}

// AxiosError 的 config 里带着 corpsecret、access_token、消息正文和收件人，不能原样进日志。
function loggableError(error) {
  if (!error || !(error.isAxiosError || error.config)) return error;
  return {
    name: error.name,
    message: error.message,
    code: error.code,
    status: error.response?.status,
  };
}

function targetMetadata(body) {
  if (body.touser) {
    // touser 可能是数字等非字符串，先转成字符串再判断，避免 .includes 抛错
    const touser = String(body.touser);
    return {
      targetType: touser === '@all' ? 'all' : 'user',
      targetValue: touser.slice(0, 256),
      retryable: touser !== '@all' && !touser.includes('|'),
    };
  }
  if (body.toparty) return { targetType: 'party', targetValue: String(body.toparty).slice(0, 256), retryable: false };
  if (body.totag) return { targetType: 'tag', targetValue: String(body.totag).slice(0, 256), retryable: false };
  return { targetType: 'all', targetValue: '@all', retryable: false };
}

function deliveryFailure(error) {
  return {
    status: 'failed',
    errorCode: String(error.code || error.name || 'DELIVERY_FAILED').slice(0, 80),
    errorMessage: String(error.message || error).slice(0, 300),
    wecomCode: Number.isFinite(Number(error.wecomCode)) ? Number(error.wecomCode) : null,
  };
}

const testNotificationSchema = z.object({
  actor: z.string().trim().min(1).max(128),
  msgType: z.enum(['text', 'markdown']),
  touser: z.string().trim().min(1).max(64).refine((value) => value !== '@all' && !value.includes('|'), '测试通知只能发送给一个明确用户'),
  content: z.string().trim().min(1).max(4096),
});

const appTestNotificationSchema = z.object({
  actor: z.string().trim().min(1).max(128),
  userId: z.string().trim().min(1).max(128)
    .refine((value) => value !== '@all' && !value.includes('|'), 'App 测试通知只能发送给一个明确平台用户'),
  title: z.string().trim().min(1).max(120),
  summary: z.string().trim().min(1).max(500),
  priority: z.enum(['low', 'normal', 'high', 'critical']).default('high'),
});

const cmccTestNotificationSchema = z.object({
  actor: z.string().trim().min(1).max(128),
  title: z.string().trim().max(60).default('中国移动新消息测试'),
  content: z.string().trim().min(1).max(2048),
});

const CMCC_MEDIA_TYPES = ['IMAGE', 'TEXT', 'AUDIO', 'VIDEO', 'FILE'];
const CMCC_MAX_UPLOAD_BYTES = 6 * 1024 * 1024;

const httpsMediaUrl = z.string().trim().url().max(2048).refine((value) => value.startsWith('https://'), '富媒体地址必须使用 HTTPS');

const cmccMediaSchema = z.object({
  actor: z.string().trim().min(1).max(128),
  mediaType: z.enum(CMCC_MEDIA_TYPES),
  content: z.string().trim().max(1024).default(''),
  mediaUrl: httpsMediaUrl.optional(),
  fileBase64: z.string().trim().min(1).max(9_000_000).optional(),
  fileName: z.string().trim().max(180).optional(),
  mimeType: z.string().trim().max(120).optional(),
  thumbnailUrl: httpsMediaUrl.optional(),
}).refine((value) => Boolean(value.mediaUrl) !== Boolean(value.fileBase64), {
  message: '请二选一提供 mediaUrl 或上传文件',
});

const cmccCommandSchema = z.object({
  actor: z.string().trim().min(1).max(128),
  name: z.string().trim().min(1).max(80),
  description: z.string().trim().max(160).default(''),
  matchType: z.enum(['prefix', 'exact', 'contains', 'regex']).default('prefix'),
  pattern: z.string().trim().min(1).max(160),
  reply: z.string().trim().min(1).max(2048),
  enabled: z.boolean().default(true),
}).superRefine((value, ctx) => {
  if (value.matchType !== 'regex') return;
  try {
    new RegExp(value.pattern);
  } catch {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['pattern'], message: '正则表达式无法解析' });
  }
});

function createApp({
  config,
  wecomClient = null,
  notificationStore = null,
  appPushDispatcher = null,
  cmccClient = null,
  wxPusherClient = null,
} = {}) {
  if (!config) throw new Error('Notification service config is required.');
  const app = express();
  let wecom = config.wecom || {};
  let client;
  const store = notificationStore || createMemoryNotificationStore({
    encryptionKey: config.historyEncryptionKey,
    retentionDays: config.historyRetentionDays,
  });
  const fcm = createFcmProvider(store);
  const pushDispatcher = appPushDispatcher || createAppPushDispatcher({ providers: { fcm } });
  let cmcc;
  let mobile = config.cmcc || {};
  let activeVersion = -1;
  const disabledChannels = new Set(config.disabledChannels || []);

  function isChannelDisabled(channel) {
    return disabledChannels.has(channel);
  }

  async function channelStopped(channel) {
    const settings = await store.center.settings();
    applySettings(settings);
    return isChannelDisabled(channel) || settings.channels[channel]?.enabled === false ||
      (channel === 'wecom' && !(wecom.corpId && wecom.agentId && wecom.secret));
  }

  async function requireChannelEnabled(channel, label) {
    if (await channelStopped(channel)) {
      throw httpError(503, 'CHANNEL_DISABLED', `${label}渠道已停用。`);
    }
  }

  // 渠道状态：未请求 → not-requested；被全局停用 → disabled；否则用实际发送结果覆盖。
  function plannedChannelStatus(channels, channel, activeStatus) {
    if (!channels.includes(channel)) return 'not-requested';
    return isChannelDisabled(channel) ? 'disabled' : activeStatus;
  }

  const guardAgainstReplay = createReplayGuard();
  const apiRateWindows = new Map();

  function verifySignedRequest(req, allowedCallers, secret = config.apiKey) {
    return verifyServiceRequest({
      headers: req.headers,
      secret,
      allowedCallers,
      method: req.method,
      pathname: req.originalUrl || req.url,
      body: req.rawBody || '',
      replayGuard: guardAgainstReplay,
    });
  }

  const checkNotifyAccess = async (req, res, next) => {
    try {
      const apiKey = req.get('X-API-KEY');
      if (apiKey && safeEqual(apiKey, config.apiKey) && (await store.center.settings()).legacyKeyEnabled !== false) {
        req.serviceCaller = 'external-api';
        req.apiClient = { managed: false, legacy: true };
        return next();
      }
      if (apiKey) {
        const managedClient = await store.verifyApiToken(apiKey);
        if (managedClient) {
          req.serviceCaller = 'external-api';
          req.apiClient = managedClient;
          req.apiRequestStartedAt = Date.now();
          return next();
        }
      }
      const identity = verifySignedRequest(req, config.internalCallers || []);
      if (!identity) return res.status(401).json({ ok: false, success: false, errcode: 401, errmsg: '无效的通知服务凭据' });
      req.serviceCaller = identity.caller;
      req.apiClient = null;
      return next();
    } catch (error) {
      next(error);
      return undefined;
    }
  };

  const checkManagementAccess = (req, res, next) => {
    const identity = verifySignedRequest(
      req,
      config.managementCallers || ['admin-console'],
      config.managementApiKey || config.apiKey,
    );
    if (!identity) return res.status(401).json({ error: '管理请求签名无效。', code: 'MANAGEMENT_UNAUTHORIZED' });
    req.serviceCaller = identity.caller;
    return next();
  };

  const checkAppAccess = (req, res, next) => {
    const identity = verifyPlatformSsoRequest(req, { audience: 'notify' });
    if (!identity) {
      return res.status(401).json({ error: '统一登录会话已失效，请重新登录。', code: 'PLATFORM_SESSION_REQUIRED' });
    }
    req.appIdentity = identity;
    req.appUserId = String(identity.sub);
    res.setHeader('Cache-Control', 'no-store');
    return next();
  };

  async function recordManagedApiRequest(req, {
    endpoint,
    httpStatus,
    errorCode = '',
    deliveryId = null,
    body = null,
  }) {
    if (!req.apiClient?.managed) return;
    const targetSource = body?.target || body;
    const target = targetSource && (targetSource.touser || targetSource.toparty || targetSource.totag)
      ? targetMetadata(targetSource)
      : { targetType: '', targetValue: '' };
    try {
      await store.recordApiRequest({
        clientId: req.apiClient.clientId,
        clientName: req.apiClient.clientName,
        keyId: req.apiClient.keyId,
        endpoint,
        method: req.method,
        httpStatus,
        outcome: httpStatus >= 200 && httpStatus < 400 ? 'success' : 'failure',
        durationMs: Math.max(0, Date.now() - Number(req.apiRequestStartedAt || Date.now())),
        requestId: req.id,
        deliveryId,
        targetType: target.targetType || '',
        targetValue: String(target.targetValue || '').slice(0, 256),
        msgType: String(body?.msg_type || body?.msgType || '').slice(0, 32),
        errorCode: String(errorCode || '').slice(0, 80),
      });
    } catch (error) {
      console.error(`[${req.id}] notification api request audit failed`, error);
    }
  }

  function requireApiScope(scope, endpoint) {
    return async (req, res, next) => {
      if (hasScope(req.apiClient, scope)) return next();
      await recordManagedApiRequest(req, { endpoint, httpStatus: 403, errorCode: 'API_SCOPE_REQUIRED', body: req.body });
      return res.status(403).json({ ok: false, success: false, errcode: 403, errmsg: '当前 API Key 权限不足', code: 'API_SCOPE_REQUIRED', requestId: req.id });
    };
  }

  function enforceManagedTarget(endpoint, targetSelector) {
    return async (req, res, next) => {
      if (!req.apiClient?.managed) return next();
      const target = targetSelector(req.body || {});
      if (!target.touser && !target.toparty && !target.totag) {
        await recordManagedApiRequest(req, { endpoint, httpStatus: 400, errorCode: 'EXPLICIT_TARGET_REQUIRED', body: req.body });
        return res.status(400).json({ ok: false, success: false, errcode: 400, errmsg: '托管 API 客户端必须明确指定接收目标', code: 'EXPLICIT_TARGET_REQUIRED', requestId: req.id });
      }
      if (requiresBroadcastScope(target) && !hasScope(req.apiClient, 'notifications:broadcast')) {
        await recordManagedApiRequest(req, { endpoint, httpStatus: 403, errorCode: 'BROADCAST_SCOPE_REQUIRED', body: req.body });
        return res.status(403).json({ ok: false, success: false, errcode: 403, errmsg: '部门、标签、多用户或全员发送需要广播权限', code: 'BROADCAST_SCOPE_REQUIRED', requestId: req.id });
      }
      return next();
    };
  }

  const enforceClientRateLimit = (endpoint) => async (req, res, next) => {
    if (!req.apiClient?.managed) return next();
    const timestamp = Date.now();
    const current = apiRateWindows.get(req.apiClient.clientId);
    const window = !current || current.resetAt <= timestamp
      ? { count: 0, resetAt: timestamp + 60_000 }
      : current;
    const limit = Math.min(Math.max(Number(req.apiClient.rateLimitPerMinute) || 60, 1), 120);
    if (window.count >= limit) {
      res.setHeader('Retry-After', String(Math.max(1, Math.ceil((window.resetAt - timestamp) / 1000))));
      await recordManagedApiRequest(req, { endpoint, httpStatus: 429, errorCode: 'API_CLIENT_RATE_LIMITED', body: req.body });
      return res.status(429).json({ ok: false, success: false, errcode: 429, errmsg: '当前 API 客户端调用过于频繁', code: 'API_CLIENT_RATE_LIMITED', requestId: req.id });
    }
    window.count += 1;
    apiRateWindows.set(req.apiClient.clientId, window);
    while (apiRateWindows.size > 2048) apiRateWindows.delete(apiRateWindows.keys().next().value);
    return next();
  };

  async function safelyCreateDelivery(input) {
    try {
      return await store.createDelivery(input);
    } catch (error) {
      console.error(`[${input.requestId}] notification history create failed`, error);
      return null;
    }
  }

  async function safelyCompleteDelivery(id, update, requestId) {
    if (!id) return null;
    try {
      return await store.completeDelivery(id, update);
    } catch (error) {
      console.error(`[${requestId}] notification history completion failed`, error);
      return null;
    }
  }

  function requireCmccChannel() {
    if (!cmcc) {
      throw httpError(503, 'CMCC_CHANNEL_UNAVAILABLE', '请先在渠道管理中配置移动新消息的接入密钥和默认手机号。');
    }
    return cmcc;
  }

  async function deliverCmcc(content, { caller, actor = '', requestId, apiClient = null } = {}, recipient) {
    await requireChannelEnabled('cmcc', '中国移动新消息');
    const channel = requireCmccChannel();
    const to = recipient || mobile.recipient;
    const text = toCmccText(content);
    const startedAt = Date.now();
    const delivery = await safelyCreateDelivery({
      caller,
      actor: String(actor || '').slice(0, 128),
      requestId,
      apiClientId: apiClient?.clientId || null,
      apiClientName: apiClient?.clientName || '',
      apiKeyId: apiClient?.keyId || null,
      msgType: 'text',
      targetType: 'phone',
      targetValue: to,
      retryable: false,
      payload: { channel: 'cmcc', to, content: text },
    });
    try {
      const messageId = await channel.send({ to, content: text });
      const completed = await safelyCompleteDelivery(delivery?.id, {
        status: 'success',
        durationMs: Date.now() - startedAt,
      }, requestId);
      return { result: { messageId }, delivery: completed || delivery };
    } catch (error) {
      await safelyCompleteDelivery(delivery?.id, {
        ...deliveryFailure(error),
        durationMs: Date.now() - startedAt,
      }, requestId);
      throw error;
    }
  }

  function maskPhoneNumber(value) {
    const digits = String(value || '');
    return /^\d{11}$/.test(digits) ? `${digits.slice(0, 3)}****${digits.slice(7)}` : digits;
  }

  // 网关的富媒体帧没有 to 字段，只能投递给最近一次上行会话，这里统一解析实际目标。
  function cmccTargetPhone() {
    const sessionSender = cmcc && typeof cmcc.getSessionSender === 'function' ? cmcc.getSessionSender() : '';
    return String(sessionSender || mobile.recipient || '').trim();
  }

  async function deliverCmccMedia(input, { caller, actor = '', requestId, apiClient = null } = {}) {
    await requireChannelEnabled('cmcc', '中国移动新消息');
    const channel = requireCmccChannel();
    const to = cmccTargetPhone();
    const startedAt = Date.now();
    const delivery = await safelyCreateDelivery({
      caller,
      actor: String(actor || '').slice(0, 128),
      requestId,
      apiClientId: apiClient?.clientId || null,
      apiClientName: apiClient?.clientName || '',
      apiKeyId: apiClient?.keyId || null,
      msgType: input.mediaType.toLowerCase(),
      targetType: 'phone',
      targetValue: to,
      retryable: false,
      payload: {
        channel: 'cmcc',
        mediaType: input.mediaType,
        to,
        content: input.content,
        mediaUrl: input.mediaUrl,
        mediaFileName: input.mediaFileName || '',
      },
    });
    try {
      const messageId = await channel.sendRichMedia(input);
      const completed = await safelyCompleteDelivery(delivery?.id, {
        status: 'success',
        durationMs: Date.now() - startedAt,
      }, requestId);
      return { result: { messageId }, delivery: completed || delivery };
    } catch (error) {
      await safelyCompleteDelivery(delivery?.id, {
        ...deliveryFailure(error),
        durationMs: Date.now() - startedAt,
      }, requestId);
      throw error;
    }
  }

  async function recordCmccAutoReply({ to, content, ruleKey, error, durationMs }) {
    const delivery = await safelyCreateDelivery({
      caller: 'cmcc-inbound',
      actor: String(ruleKey || 'auto-reply').slice(0, 128),
      requestId: 'cmcc-inbound',
      msgType: 'text',
      targetType: 'phone',
      targetValue: to,
      retryable: false,
      payload: { channel: 'cmcc', to, content, autoReply: true, ruleKey: ruleKey || '' },
    });
    if (!delivery?.id) return null;
    return safelyCompleteDelivery(delivery.id, error
      ? { ...deliveryFailure(error), durationMs }
      : { status: 'success', durationMs }, 'cmcc-inbound');
  }

  async function handleCmccInbound(inbound) {
    let created = null;
    try {
      created = await store.createInboundCmccMessage(inbound);
    } catch (error) {
      console.error('[cmcc] 上行消息写入失败', error);
    }
    if (created?.duplicate) return;
    if (await channelStopped('cmcc') || !mobile.replyEnabled) return;
    let rules = [];
    try {
      rules = await store.listCmccCommands();
    } catch (error) {
      console.error('[cmcc] 读取指令规则失败', error);
    }
    const autoReply = resolveCmccAutoReply(rules, inbound);
    if (!autoReply) return;
    const startedAt = Date.now();
    let replyMessageId = '';
    try {
      replyMessageId = await cmcc.send({ to: inbound.from, content: autoReply.content });
    } catch (error) {
      console.error('[cmcc] 自动回复失败', error);
      await store.completeCmccMessageReply(inbound.id, {
        replyStatus: 'failed',
        replyError: String(error.message || error).slice(0, 300),
        ruleKey: autoReply.ruleId || '',
      }).catch(() => {});
      await recordCmccAutoReply({ to: inbound.from, content: autoReply.content, ruleKey: autoReply.ruleId, error, durationMs: Date.now() - startedAt });
      return;
    }
    // 回复已经发出，后续记录失败不再视为回复失败。
    await store.completeCmccMessageReply(inbound.id, {
      replyStatus: 'sent',
      replyContent: autoReply.content.slice(0, 512),
      replyMessageId,
      ruleKey: autoReply.ruleId || '',
    }).catch(() => {});
    await recordCmccAutoReply({ to: inbound.from, content: autoReply.content, ruleKey: autoReply.ruleId, durationMs: Date.now() - startedAt });
  }

  function applySettings({ version, channels }) {
    if (version <= activeVersion) return;
    const next = { ...config.wecom, ...channels.wecom };
    if (!client || next.corpId !== wecom.corpId || next.secret !== wecom.secret) {
      client = wecomClient || new WeComClient({ ...next, margin: config.tokenCacheMargin });
    }
    wecom = next;
    const options = { ...config.cmcc, ...channels.cmcc };
    const active = !isChannelDisabled('cmcc') && channels.cmcc?.enabled !== false &&
      Boolean(cmccClient || (options.apiKey && options.recipient));
    if (active !== Boolean(cmcc) || options.apiKey !== mobile.apiKey || options.recipient !== mobile.recipient ||
        options.receiveEnabled !== mobile.receiveEnabled) {
      cmcc?.close?.();
      cmcc = active ? cmccClient || new CmccClient({ ...options, defaultTo: options.recipient }) : null;
      app.locals.cmccClient = cmcc;
      cmcc?.onInbound?.(handleCmccInbound);
      if (cmcc && options.receiveEnabled) {
        cmcc.connect().catch(() => console.error('[cmcc] 上行通道连接失败，请检查渠道配置。'));
      }
    }
    mobile = options;
    activeVersion = version;
  }

  async function verify(id, settings) {
    applySettings(settings);
    if (id === 'wecom') {
      if (!await client.refreshAccessToken()) throw new Error('认证失败');
      return '企业微信凭据认证通过，应用权限和可见范围需试发确认。';
    }
    if (id === 'cmcc') {
      await requireCmccChannel().connect();
      return '移动网关连接及认证通过。';
    }
    await fcm.verify(settings);
    return 'Firebase 服务账号认证通过，设备接收情况需试发确认。';
  }

  function cmccOverview(summary = null) {
    const status = cmcc && typeof cmcc.getStatus === 'function' ? cmcc.getStatus() : null;
    return {
      configured: Boolean(cmcc),
      receiveEnabled: Boolean(cmcc && mobile.receiveEnabled),
      replyEnabled: Boolean(cmcc && mobile.replyEnabled),
      recipientMasked: cmcc ? maskPhoneNumber(mobile.recipient) : '',
      sessionSenderMasked: status?.sessionSender ? maskPhoneNumber(status.sessionSender) : '',
      wsUrl: cmcc ? mobile.wsUrl : '',
      uploadUrl: cmcc ? mobile.uploadUrl : '',
      inbound: summary,
      status,
    };
  }

  async function deliver(body, { caller, actor = '', requestId, parentDeliveryId = null, apiClient = null } = {}) {
    await requireChannelEnabled('wecom', '企业微信');
    const parsed = notificationSchema.parse(body);
    const target = targetMetadata(parsed);
    const startedAt = Date.now();
    const delivery = await safelyCreateDelivery({
      caller,
      actor: String(actor || '').slice(0, 128),
      requestId,
      apiClientId: apiClient?.clientId || null,
      apiClientName: apiClient?.clientName || '',
      apiKeyId: apiClient?.keyId || null,
      msgType: parsed.msg_type,
      ...target,
      parentDeliveryId,
      payload: parsed,
    });
    try {
      const result = await client.sendMessage(buildWeComPayload(parsed, wecom.agentId));
      const completed = await safelyCompleteDelivery(delivery?.id, {
        status: 'success',
        durationMs: Date.now() - startedAt,
        wecomCode: Number.isFinite(Number(result?.errcode)) ? Number(result.errcode) : 0,
      }, requestId);
      return { result, delivery: completed || delivery };
    } catch (error) {
      await safelyCompleteDelivery(delivery?.id, {
        ...deliveryFailure(error),
        durationMs: Date.now() - startedAt,
      }, requestId);
      throw error;
    }
  }

  async function createLegacyAppNotification(req) {
    const appRecipients = String(req.body?.touser || '')
      .split('|')
      .map((value) => value.trim())
      .filter((value) => value !== '@all' && /^[A-Za-z0-9._:@-]{1,128}$/.test(value));
    if (appRecipients.length === 0 || await channelStopped('app')) return null;
    try {
      const legacy = notificationSchema.parse(req.body);
      const contentText = [
        legacy.data?.content,
        legacy.data?.title,
        legacy.data?.description,
      ].filter((value) => typeof value === 'string' && value.trim()).join('\n').trim();
      const title = contentText.split(/\r?\n/, 1)[0].slice(0, 160) || '系统通知';
      const contentKind = legacy.msg_type === 'markdown' ? 'markdown' : 'text';
      const content = {
        kind: contentKind,
        title,
        summary: contentText.slice(0, 280),
        blocks: [{ type: contentKind, [contentKind]: contentText }],
      };
      const created = await store.createAppNotification({
        caller: req.serviceCaller || 'legacy-wecom',
        idempotencyKey: `legacy:${req.id}`,
        recipients: appRecipients,
        message: {
          category: 'system',
          priority: 'normal',
          title,
          summary: contentText.slice(0, 280),
          content,
          source: { service: req.serviceCaller || 'legacy-wecom', entityType: 'notification', entityId: req.id },
          actions: [],
        },
      });
      if (!created.deduplicated) {
        await safelyDispatchAppPush(req.id, {
          store,
          notification: { id: created.notification.id, category: 'system', priority: 'normal' },
          recipients: appRecipients,
        });

      }
      return created.notification?.id || null;
    } catch (error) {
      console.error(`[${req.id}] app inbox compatibility write failed`, error);
      return null;
    }
  }

  async function safelyDispatchAppPush(requestId, input) {
    try {
      return await pushDispatcher.dispatch(input);
    } catch (error) {
      console.error(`[${requestId}] app push dispatch failed`, error);
      return { attempted: 0, sent: 0, deferred: 0, failed: 1, suppressed: 0, results: [] };
    }
  }

  const center = createNotificationCenter({
    store, config, deliver, deliverCmcc, wxPusher: wxPusherClient, push: safelyDispatchAppPush, disabled: isChannelDisabled, applySettings, verify,
  });
  const deliverAppNotification = center.dispatch;

  const orchestrator = createNotificationOrchestrator({
    store,
    deliver,
    deliverApp: deliverAppNotification,
    retryChannel: center.retry,
    deliverManual: center.manual,
    concurrency: config.orchestrationConcurrency,
    leaseMs: config.orchestrationLeaseMs,
  });

  app.disable('x-powered-by');
  app.set('trust proxy', 1);
  app.use((req, res, next) => {
    const incoming = String(req.get('x-request-id') || '');
    req.id = /^[A-Za-z0-9._:-]{1,128}$/.test(incoming) ? incoming : crypto.randomUUID();
    res.setHeader('X-Request-Id', req.id);
    next();
  });
  app.use(helmet());
  morgan.token('request-id', (req) => req.id || '-');
  app.use(morgan(process.env.NODE_ENV === 'production'
    ? ':request-id :remote-addr - :remote-user [:date[clf]] ":method :url HTTP/:http-version" :status :res[content-length] ":referrer" ":user-agent"'
    : ':request-id :method :url :status :response-time ms - :res[content-length]'));
  // 富媒体上传需要携带 base64 文件，单独放宽该路由的请求体上限，其余接口保持 64kb。
  const jsonParser = (limit) => express.json({
    limit,
    verify(req, _res, buffer) { req.rawBody = Buffer.from(buffer); },
  });
  const defaultJsonParser = jsonParser('64kb');
  const uploadJsonParser = jsonParser('16mb');
  app.use((req, res, next) => (
    req.path === '/management/cmcc/media' ? uploadJsonParser : defaultJsonParser
  )(req, res, next));

  const serviceVersion = String(
    process.env.PLATFORM_RELEASE_REVISION || process.env.GIT_SHA || 'unknown',
  ).slice(0, 64);
  app.get('/livez', (_req, res) => res.json({ status: 'ok', service: 'notification-service', version: serviceVersion }));
  app.get('/healthz', (_req, res) => res.json({ status: 'ok', service: 'notification-service', version: serviceVersion }));
  app.get('/readyz', async (_req, res) => {
    try {
      const ready = await store.ping();
      res.status(ready ? 200 : 503).json({
        status: ready ? 'ready' : 'not-ready',
        service: 'notification-service',
        version: serviceVersion,
      });
    } catch {
      res.status(503).json({ status: 'not-ready', service: 'notification-service', version: serviceVersion });
    }
  });
  app.get('/version', (_req, res) => res.json({
    status: 'ok',
    service: 'notification-service',
    version: serviceVersion,
    node: process.version,
  }));
  app.get('/openapi.json', (_req, res) => res.json(buildOpenApiDocument()));

  app.post('/notify', rateLimit({
    windowMs: 60_000,
    limit: 120,
    standardHeaders: 'draft-8',
    legacyHeaders: false,
  }), checkNotifyAccess,
  requireApiScope('notifications:send', '/notify'),
  enforceClientRateLimit('/notify'),
  enforceManagedTarget('/notify', (body) => body),
  async (req, res, next) => {
    try {
      if (['platform-api', 'iot-service', 'core-api', 'campus-service'].includes(req.serviceCaller) && req.body?.category) {
        const prefixes = { 'platform-api': 'ops.', 'iot-service': 'iot.', 'core-api': 'platform.', 'campus-service': 'campus.' };
        const category = String(req.body.category);
        if (!category.startsWith(prefixes[req.serviceCaller])) throw httpError(400, 'VALIDATION_ERROR', '事件来源不匹配。');
        const summary = String(req.body.data?.content || '');
        const outcome = await center.event({ category, key: req.body.eventId || req.id,
          title: String(req.body.title || summary.split(String.fromCharCode(10))[0]).slice(0, 120), summary },
        { caller: req.serviceCaller, requestId: req.id });
        if (outcome) return res.json({ ...outcome, errcode: 0, wecom: outcome.channels.wecom });
        if (req.serviceCaller !== 'platform-api') return res.json({ delivered: false, managed: false });
      }
      const appNotificationId = await createLegacyAppNotification(req);
      // 企业微信渠道被停用时明示 disabled 且不发送，但不阻断请求：App 收件箱那条照常写入。
      const wecomDisabled = await channelStopped('wecom');
      const delivered = wecomDisabled ? null : await deliver(req.body, {
        caller: req.serviceCaller,
        requestId: req.id,
        apiClient: req.apiClient,
      });
      await recordManagedApiRequest(req, { endpoint: '/notify', httpStatus: 200, deliveryId: delivered?.delivery?.id || null, body: req.body });
      return res.json({
        errcode: 0,
        errmsg: 'ok',
        detail: delivered?.result || null,
        wecom: wecomDisabled ? 'disabled' : 'sent',
        deliveryId: delivered?.delivery?.id || null,
        appNotificationId,
      });
    } catch (error) {
      await recordManagedApiRequest(req, {
        endpoint: '/notify',
        httpStatus: Number(error.status) || 500,
        errorCode: error.code || 'DELIVERY_FAILED',
        body: req.body,
      });
      next(error);
      return undefined;
    }
  });

  app.post('/internal/resource-reminder', checkNotifyAccess, async (req, res) => {
    if (req.serviceCaller !== 'core-api') throw httpError(403, 'FORBIDDEN', '仅允许资源服务读取提醒日期。');
    const rule = (await store.center.settings()).rules['resource.expiry'];
    return res.json({ days: rule?.days || [], managed: Boolean(rule), emailEnabled: !(await channelStopped('email')) });
  });

  app.post('/v1/notifications', rateLimit({
    windowMs: 60_000,
    limit: 120,
    standardHeaders: 'draft-8',
    legacyHeaders: false,
  }), checkNotifyAccess,
  enforceClientRateLimit('/v1/notifications'),
  async (req, res, next) => {
    try {
      const parsed = appNotificationSchema.parse(req.body);
      if (req.apiClient?.managed && !hasScope(req.apiClient, 'notifications:app:send')) {
        await recordManagedApiRequest(req, { endpoint: '/v1/notifications', httpStatus: 403, errorCode: 'API_SCOPE_REQUIRED', body: req.body });
        return res.status(403).json({ ok: false, success: false, errcode: 403, errmsg: '当前 API Key 缺少 App 通知发送权限', code: 'API_SCOPE_REQUIRED', requestId: req.id });
      }
      const isBroadcast = parsed.audience.users.length > 1 || requiresBroadcastScope(parsed.wecom || {});
      if (req.apiClient?.managed && isBroadcast && !hasScope(req.apiClient, 'notifications:broadcast')) {
        await recordManagedApiRequest(req, { endpoint: '/v1/notifications', httpStatus: 403, errorCode: 'BROADCAST_SCOPE_REQUIRED', body: req.body });
        return res.status(403).json({ ok: false, success: false, errcode: 403, errmsg: '多用户通知需要广播权限', code: 'BROADCAST_SCOPE_REQUIRED', requestId: req.id });
      }
      const requiresExternalSendScope = parsed.channels.includes('wecom') || parsed.channels.includes('cmcc');
      if (req.apiClient?.managed && requiresExternalSendScope && !hasScope(req.apiClient, 'notifications:send')) {
        await recordManagedApiRequest(req, { endpoint: '/v1/notifications', httpStatus: 403, errorCode: 'API_SCOPE_REQUIRED', body: req.body });
        return res.status(403).json({ ok: false, success: false, errcode: 403, errmsg: '当前 API Key 缺少外部通道发送权限', code: 'API_SCOPE_REQUIRED', requestId: req.id });
      }
      if (parsed.scheduledAt && parsed.scheduledAt > new Date()) {
        if (req.apiClient?.managed && !hasScope(req.apiClient, 'notifications:enqueue')) {
          await recordManagedApiRequest(req, { endpoint: '/v1/notifications', httpStatus: 403, errorCode: 'API_SCOPE_REQUIRED', body: req.body });
          return res.status(403).json({ ok: false, success: false, errcode: 403, errmsg: '当前 API Key 缺少通知编排权限', code: 'API_SCOPE_REQUIRED', requestId: req.id });
        }
        const queued = await orchestrator.enqueueApp(req.body, {
          caller: req.serviceCaller,
          requestId: req.id,
          apiClient: req.apiClient,
        });
        await recordManagedApiRequest(req, { endpoint: '/v1/notifications', httpStatus: 202, body: req.body });
        return res.status(202).json({
          scheduled: true,
          jobId: queued.job.id,
          scheduledAt: queued.job.scheduledAt,
          deduplicated: queued.deduplicated,
          channels: {
            app: 'scheduled',
            wecom: plannedChannelStatus(parsed.channels, 'wecom', 'scheduled'),
            cmcc: plannedChannelStatus(parsed.channels, 'cmcc', 'scheduled'),
          },
          push: { attempted: 0, sent: 0, deferred: 0, failed: 0, suppressed: 0 },
          wecomDeliveryId: null,
          cmccDeliveryId: null,
          requestId: req.id,
        });
      }
      const outcome = await deliverAppNotification(req.body, {
        caller: req.serviceCaller,
        requestId: req.id,
        apiClient: req.apiClient,
      });
      await recordManagedApiRequest(req, {
        endpoint: '/v1/notifications',
        httpStatus: 202,
        deliveryId: outcome.wecomDeliveryId,
        body: req.body,
      });
      return res.status(202).json({
        ...outcome,
        requestId: req.id,
      });
    } catch (error) {
      await recordManagedApiRequest(req, {
        endpoint: '/v1/notifications',
        httpStatus: Number(error.status) || 500,
        errorCode: error.code || 'APP_NOTIFICATION_FAILED',
        body: req.body,
      });
      next(error);
      return undefined;
    }
  });

  app.get('/app/notifications', checkAppAccess, async (req, res, next) => {
    try {
      const result = await store.listAppNotifications(req.appUserId, {
        cursor: String(req.query.cursor || ''),
        limit: Number.parseInt(req.query.limit, 10) || 20,
        unreadOnly: ['true', '1'].includes(String(req.query.unreadOnly || '').toLowerCase()),
      });
      return res.json(result);
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/app/notifications/:id/read', checkAppAccess, async (req, res, next) => {
    try {
      const notification = await store.markAppNotificationRead(req.appUserId, String(req.params.id || ''));
      if (!notification) throw httpError(404, 'APP_NOTIFICATION_NOT_FOUND', '通知不存在。');
      return res.json({ notification });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/app/notifications/:id/unread', checkAppAccess, async (req, res, next) => {
    try {
      const notification = await store.markAppNotificationUnread(req.appUserId, String(req.params.id || ''));
      if (!notification) throw httpError(404, 'APP_NOTIFICATION_NOT_FOUND', '通知不存在。');
      return res.json({ notification });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/app/notifications/:id/snooze', checkAppAccess, async (req, res, next) => {
    try {
      const input = z.object({ snoozedUntil: z.string().datetime({ offset: true }) }).parse(req.body);
      const notification = await store.snoozeAppNotification(
        req.appUserId,
        String(req.params.id || ''),
        new Date(input.snoozedUntil),
      );
      if (!notification) throw httpError(404, 'APP_NOTIFICATION_NOT_FOUND', '通知不存在。');
      return res.json({ notification });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.delete('/app/notifications/:id', checkAppAccess, async (req, res, next) => {
    try {
      const result = await store.archiveAppNotification(req.appUserId, String(req.params.id || ''));
      if (!result) throw httpError(404, 'APP_NOTIFICATION_NOT_FOUND', '通知不存在。');
      return res.json(result);
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/app/notifications/read-all', checkAppAccess, async (req, res, next) => {
    try {
      return res.json(await store.markAllAppNotificationsRead(req.appUserId));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/app/notifications/clear-read', checkAppAccess, async (req, res, next) => {
    try {
      return res.json(await store.archiveReadAppNotifications(req.appUserId));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/app/energy-alert', checkAppAccess, rateLimit({ windowMs: 60000, limit: 10 }), async (req, res) => {
    const { balance, threshold } = z.object({ balance: z.number().finite(), threshold: z.number().nonnegative() }).parse(req.body);
    const category = 'campus.energy.low';
    const rule = (await store.center.settings()).rules[category];
    if (!rule || balance >= threshold) return res.json({ managed: false });
    const day = new Date(Date.now() + 480 * 60000).toISOString().slice(0, 10);
    const outcome = await center.dispatch({ idempotencyKey: 'energy-' + day, category, audience: { users: [req.appUserId] },
      content: { kind: 'text', title: '宿舍电费余额偏低', summary: '当前余额 ' + balance.toFixed(2) + ' 元，低于设置的 ' + threshold.toFixed(2) + ' 元。' },
      source: { service: 'android-app', entityType: 'energy' } }, { caller: 'android-app', requestId: req.id }, rule);
    return res.json({ managed: outcome.managed });
  });

  app.get('/app/preferences', checkAppAccess, async (req, res, next) => {
    try {
      const preference = await store.getRecipientPreference(req.appUserId);
      return res.json({ preference: preference || appPreferenceSchema.parse({}) });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.put('/app/preferences', checkAppAccess, async (req, res, next) => {
    try {
      const preference = await store.saveRecipientPreference(req.appUserId, appPreferenceSchema.parse(req.body));
      return res.json({ preference });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/app/devices', checkAppAccess, async (req, res, next) => {
    try {
      const device = await store.upsertAppDevice(req.appUserId, appDeviceSchema.parse(req.body));
      return res.status(201).json({ device });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.delete('/app/devices/:installationId', checkAppAccess, async (req, res, next) => {
    try {
      const removed = await store.removeAppDevice(req.appUserId, String(req.params.installationId || ''));
      return res.status(removed ? 204 : 404).end();
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/enqueue', rateLimit({
    windowMs: 60_000,
    limit: 120,
    standardHeaders: 'draft-8',
    legacyHeaders: false,
  }), checkNotifyAccess,
  requireApiScope('notifications:enqueue', '/enqueue'),
  enforceClientRateLimit('/enqueue'),
  enforceManagedTarget('/enqueue', (body) => body.target || {}),
  async (req, res, next) => {
    try {
      const result = await orchestrator.enqueue(req.body, {
        caller: req.serviceCaller,
        requestId: req.id,
        apiClient: req.apiClient,
      });
      const status = result.deduplicated ? 200 : 202;
      await recordManagedApiRequest(req, { endpoint: '/enqueue', httpStatus: status, body: req.body });
      return res.status(status).json(result);
    } catch (error) {
      await recordManagedApiRequest(req, {
        endpoint: '/enqueue',
        httpStatus: Number(error.status) || 500,
        errorCode: error.code || 'ENQUEUE_FAILED',
        body: req.body,
      });
      next(error);
      return undefined;
    }
  });

  app.get('/deliveries/:id', checkNotifyAccess,
  requireApiScope('notifications:status:read', '/deliveries/:id'),
  enforceClientRateLimit('/deliveries/:id'),
  async (req, res, next) => {
    try {
      if (!req.apiClient?.managed) throw httpError(403, 'MANAGED_API_CLIENT_REQUIRED', '发送结果查询仅向托管 API 客户端开放。');
      const delivery = await store.getApiClientDelivery(String(req.params.id || ''), req.apiClient.clientId);
      if (!delivery) throw httpError(404, 'DELIVERY_NOT_FOUND', '发送记录不存在。');
      await recordManagedApiRequest(req, { endpoint: '/deliveries/:id', httpStatus: 200, deliveryId: delivery.id });
      return res.json({ delivery });
    } catch (error) {
      await recordManagedApiRequest(req, {
        endpoint: '/deliveries/:id',
        httpStatus: Number(error.status) || 500,
        errorCode: error.code || 'DELIVERY_LOOKUP_FAILED',
      });
      next(error);
      return undefined;
    }
  });

  app.get('/management/overview', checkManagementAccess, async (_req, res, _next) => {
    try {
      applySettings(await store.center.settings());
      const [history, queue, cmccSummary] = await Promise.all([
        store.getOverview(),
        orchestrator.getQueueOverview(),
        store.getCmccMessageSummary().catch(() => null),
      ]);
      return res.json({
        configured: true,
        storageHealthy: true,
        retentionDays: config.historyRetentionDays,
        wecom: {
          corpIdConfigured: Boolean(wecom.corpId),
          agentId: wecom.agentId,
          secretConfigured: Boolean(wecom.secret),
        },
        cmcc: cmccOverview(cmccSummary),
        history,
        queue,
      });
    } catch (error) {
      console.error('notification history overview failed', error);
      return res.json({
        configured: true,
        storageHealthy: false,
        retentionDays: config.historyRetentionDays,
        wecom: {
          corpIdConfigured: Boolean(wecom.corpId),
          agentId: wecom.agentId,
          secretConfigured: Boolean(wecom.secret),
        },
        cmcc: cmccOverview(),
        history: null,
      });
    }
  });

  app.get('/management/deliveries', checkManagementAccess, async (req, res, next) => {
    try {
      const status = String(req.query.status || '');
      const msgType = String(req.query.msgType || '');
      const targetType = String(req.query.targetType || '').trim();
      if (status && !['pending', 'success', 'failed'].includes(status)) throw httpError(400, 'INVALID_STATUS', '发送状态筛选值无效。');
      if (msgType && !['text', 'markdown', 'textcard', 'news', 'image', 'audio', 'video', 'file'].includes(msgType)) throw httpError(400, 'INVALID_MESSAGE_TYPE', '消息类型筛选值无效。');
      if (targetType && !/^[a-z][a-z0-9_-]{0,31}$/.test(targetType)) throw httpError(400, 'INVALID_TARGET_TYPE', '发送目标类型筛选值无效。');
      return res.json(await store.listDeliveries({
        status,
        msgType,
        targetType,
        caller: String(req.query.caller || '').slice(0, 64),
        page: req.query.page,
        pageSize: req.query.pageSize,
      }));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/api-access', checkManagementAccess, async (req, res, next) => {
    try {
      const [overview, clients, requests, settings] = await Promise.all([
        store.getApiAccessOverview(),
        store.listApiClients(),
        store.listApiRequests({ page: req.query.page, pageSize: req.query.pageSize || 20 }),
        store.center.settings(),
      ]);
      return res.json({
        overview,
        clients,
        requests,
        supportedScopes: API_CLIENT_SCOPES,
        apiBasePath: '/api/notify',
        openApiPath: '/api/notify/openapi.json',
        legacyKeyConfigured: Boolean(config.apiKey),
        legacyKeyEnabled: Boolean(config.apiKey) && settings.legacyKeyEnabled !== false,
        settingsVersion: settings.version,
      });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/api-requests', checkManagementAccess, async (req, res, next) => {
    try {
      const outcome = String(req.query.outcome || '');
      if (outcome && !['success', 'failure'].includes(outcome)) throw httpError(400, 'INVALID_API_OUTCOME', 'API 调用结果筛选值无效。');
      return res.json(await store.listApiRequests({
        clientId: String(req.query.clientId || '').slice(0, 64),
        outcome,
        endpoint: String(req.query.endpoint || '').slice(0, 80),
        page: req.query.page,
        pageSize: req.query.pageSize,
      }));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.put('/management/api-access/legacy-key', checkManagementAccess, async (req, res, next) => {
    try {
      const input = z.object({
        enabled: z.boolean(),
        version: z.number().int().nonnegative(),
        actor: z.string().trim().min(1).max(128),
      }).parse(req.body);
      const settings = await store.center.settings();
      if (settings.version !== input.version) throw httpError(409, 'CONFLICT', '配置已更新，请刷新后重试。');
      const settingsVersion = await store.center.save({ ...settings, legacyKeyEnabled: input.enabled, updatedBy: input.actor });
      return res.json({ legacyKeyEnabled: Boolean(config.apiKey) && input.enabled, settingsVersion });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/api-clients', checkManagementAccess, async (req, res, next) => {
    try {
      const input = apiClientCreateSchema.parse(req.body);
      return res.status(201).json(await store.createApiClient(input));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.put('/management/api-clients/:id', checkManagementAccess, async (req, res, next) => {
    try {
      const id = apiClientIdSchema.parse(req.params.id);
      const input = apiClientUpdateSchema.parse(req.body);
      const clientRow = await store.updateApiClient(id, input);
      if (!clientRow) throw httpError(404, 'API_CLIENT_NOT_FOUND', 'API 应用不存在或已吊销。');
      return res.json({ client: clientRow });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/api-clients/:id/rotate', checkManagementAccess, async (req, res, next) => {
    try {
      const id = apiClientIdSchema.parse(req.params.id);
      const input = apiClientRotateSchema.parse(req.body);
      const result = await store.rotateApiClientKey(id, input);
      if (!result) throw httpError(404, 'API_CLIENT_NOT_FOUND', 'API 应用不存在或已吊销。');
      return res.status(201).json(result);
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/api-clients/:id/revoke', checkManagementAccess, async (req, res, next) => {
    try {
      const id = apiClientIdSchema.parse(req.params.id);
      const input = apiClientRevokeSchema.parse(req.body);
      const clientRow = await store.revokeApiClient(id, input);
      if (!clientRow) throw httpError(404, 'API_CLIENT_NOT_FOUND', 'API 应用不存在或已吊销。');
      return res.json({ client: clientRow });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.delete('/management/api-clients/:id', checkManagementAccess, async (req, res, next) => {
    try {
      const id = apiClientIdSchema.parse(req.params.id);
      const input = apiClientRevokeSchema.parse(req.body);
      const deleted = await store.deleteApiClient(id, input);
      if (!deleted) throw httpError(409, 'CONFLICT', '仅可删除尚未删除的已吊销应用，请刷新后重试。');
      return res.json({ deleted: true });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/templates', checkManagementAccess, async (_req, res, next) => {
    try {
      return res.json({ items: await orchestrator.listTemplates() });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.put('/management/templates/:key', checkManagementAccess, async (req, res, next) => {
    try {
      const actor = z.string().trim().min(1).max(128).parse(req.body?.actor);
      if (req.body.enabled === false && Object.values((await store.center.settings()).rules).some((rule) => rule.templateKey === req.params.key)) {
        throw httpError(409, 'CONFLICT', '该模板已关联通知规则，请先解除关联。');
      }
      const template = await orchestrator.saveTemplate({ ...req.body, key: req.params.key });
      return res.json({ template, actor });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.delete('/management/templates/:key', checkManagementAccess, async (req, res, next) => {
    try {
      if (Object.values((await store.center.settings()).rules).some((rule) => rule.templateKey === req.params.key)) {
        throw httpError(409, 'CONFLICT', '该模板已关联通知规则，请先解除关联。');
      }
      const deleted = await orchestrator.deleteTemplate(req.params.key);
      if (!deleted) throw httpError(404, 'TEMPLATE_NOT_FOUND', '通知模板不存在。');
      return res.status(204).end();
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/jobs', checkManagementAccess, async (req, res, next) => {
    try {
      const status = String(req.query.status || '');
      if (status && !['scheduled', 'retrying', 'processing', 'sent', 'failed', 'cancelled', 'suppressed'].includes(status)) {
        throw httpError(400, 'INVALID_JOB_STATUS', '通知任务状态筛选值无效。');
      }
      return res.json(await orchestrator.listJobs({
        status,
        caller: String(req.query.caller || '').slice(0, 64),
        page: req.query.page,
        pageSize: req.query.pageSize,
      }));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/jobs', checkManagementAccess, async (req, res, next) => {
    try {
      const actor = z.string().trim().min(1).max(128).parse(req.body?.actor);
      const result = await orchestrator.enqueue(req.body, { caller: req.serviceCaller, actor, requestId: req.id });
      return res.status(result.deduplicated ? 200 : 202).json(result);
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/jobs/:id/cancel', checkManagementAccess, async (req, res, next) => {
    try {
      z.string().trim().min(1).max(128).parse(req.body?.actor);
      const job = await orchestrator.cancelJob(String(req.params.id || ''));
      if (!job) throw httpError(409, 'JOB_NOT_CANCELLABLE', '通知任务不存在或当前状态不可取消。');
      return res.json({ job });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/preferences/:targetId', checkManagementAccess, async (req, res, next) => {
    try {
      return res.json({ preference: await orchestrator.getPreference(req.params.targetId) });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.put('/management/preferences/:targetId', checkManagementAccess, async (req, res, next) => {
    try {
      const actor = z.string().trim().min(1).max(128).parse(req.body?.actor);
      const preference = await orchestrator.savePreference(req.params.targetId, req.body);
      return res.json({ preference, actor });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  const managementSendLimiter = rateLimit({
    windowMs: 15 * 60_000,
    limit: 20,
    standardHeaders: 'draft-8',
    legacyHeaders: false,
    message: { error: '测试或重试操作过于频繁，请稍后再试。', code: 'MANAGEMENT_SEND_RATE_LIMITED' },
  });

  app.get('/management/center', checkManagementAccess, async (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json(await center.overview());
  });
  app.put('/management/center', checkManagementAccess, async (req, res) => {
    res.json(await center.save(req.body));
  });
  app.post('/management/center/action', managementSendLimiter, checkManagementAccess, async (req, res) => {
    res.json(await center.action(req.body, { caller: req.serviceCaller, requestId: req.id }));
  });

  app.post('/management/test', managementSendLimiter, checkManagementAccess, async (req, res, next) => {
    try {
      const input = testNotificationSchema.parse(req.body);
      const body = {
        msg_type: input.msgType,
        touser: input.touser,
        data: { content: input.content },
        enable_duplicate_check: 1,
        duplicate_check_interval: 60,
      };
      const { delivery } = await deliver(body, { caller: req.serviceCaller, actor: input.actor, requestId: req.id });
      return res.status(201).json({ delivered: true, delivery });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/cmcc/probe', managementSendLimiter, checkManagementAccess, async (_req, res, next) => {
    try {
      await requireChannelEnabled('cmcc', '移动新消息');
      const channel = requireCmccChannel();
      await channel.connect();
      return res.json({
        ok: true,
        recipientMasked: maskPhoneNumber(mobile.recipient),
        status: channel.getStatus(),
      });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/cmcc/test', managementSendLimiter, checkManagementAccess, async (req, res, next) => {
    try {
      const input = cmccTestNotificationSchema.parse(req.body);
      await requireChannelEnabled('cmcc', '移动新消息');
      const channel = requireCmccChannel();
      const { result, delivery } = await deliverCmcc(
        { title: input.title, summary: input.content },
        { caller: req.serviceCaller, actor: input.actor, requestId: req.id },
      );
      return res.status(201).json({
        delivered: true,
        messageId: result.messageId,
        recipientMasked: maskPhoneNumber(mobile.recipient),
        status: channel.getStatus(),
        delivery,
      });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/cmcc/messages', checkManagementAccess, async (req, res, next) => {
    try {
      const mediaType = String(req.query.mediaType || '').trim().toUpperCase();
      if (mediaType && !CMCC_MEDIA_TYPES.includes(mediaType)) throw httpError(400, 'INVALID_MEDIA_TYPE', '上行消息类型筛选值无效。');
      const replyStatus = String(req.query.replyStatus || '').trim();
      if (replyStatus && !['skipped', 'sent', 'failed'].includes(replyStatus)) throw httpError(400, 'INVALID_REPLY_STATUS', '自动回复状态筛选值无效。');
      return res.json(await store.listCmccMessages({
        mediaType,
        replyStatus,
        from: String(req.query.from || '').trim().slice(0, 32),
        page: req.query.page,
        pageSize: req.query.pageSize,
      }));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/cmcc/media', managementSendLimiter, checkManagementAccess, async (req, res, next) => {
    try {
      const input = cmccMediaSchema.parse(req.body);
      await requireChannelEnabled('cmcc', '移动新消息');
      const channel = requireCmccChannel();
      let mediaUrl = input.mediaUrl || '';
      let mediaFileName = String(input.fileName || '').trim();
      const mediaMimeType = String(input.mimeType || '').trim();
      let mediaSize = 0;
      if (input.fileBase64) {
        const buffer = Buffer.from(input.fileBase64, 'base64');
        if (!buffer.length) throw httpError(400, 'CMCC_UPLOAD_EMPTY', '上传的富媒体文件内容为空。');
        if (buffer.length > CMCC_MAX_UPLOAD_BYTES) {
          throw httpError(413, 'CMCC_UPLOAD_TOO_LARGE', `上传的富媒体文件不能超过 ${Math.floor(CMCC_MAX_UPLOAD_BYTES / 1024 / 1024)}MB。`);
        }
        if (!mediaFileName) mediaFileName = `cmcc-${Date.now()}`;
        mediaUrl = await channel.uploadMedia({
          data: buffer,
          fileName: mediaFileName,
          mimeType: mediaMimeType || 'application/octet-stream',
        });
        mediaSize = buffer.length;
      }
      const { result, delivery } = await deliverCmccMedia({
        mediaType: input.mediaType,
        content: input.content,
        mediaUrl,
        thumbnailUrl: input.thumbnailUrl || '',
        mediaFileName,
        mediaSize,
        mediaMimeType,
      }, { caller: req.serviceCaller, actor: input.actor, requestId: req.id });
      return res.status(201).json({
        delivered: true,
        messageId: result.messageId,
        mediaUrl,
        targetMasked: maskPhoneNumber(cmccTargetPhone()),
        status: channel.getStatus(),
        delivery,
      });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/cmcc/commands', checkManagementAccess, async (_req, res, next) => {
    try {
      return res.json({ items: await store.listCmccCommands() });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.put('/management/cmcc/commands/:key', checkManagementAccess, async (req, res, next) => {
    try {
      const key = String(req.params.key || '').trim();
      if (!/^[a-z0-9][a-z0-9._-]{1,63}$/i.test(key)) throw httpError(400, 'INVALID_COMMAND_KEY', '指令规则标识格式无效。');
      const input = cmccCommandSchema.parse(req.body);
      return res.json({ command: await store.saveCmccCommand({ ...input, key }) });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.delete('/management/cmcc/commands/:key', checkManagementAccess, async (req, res, next) => {
    try {
      const removed = await store.deleteCmccCommand(String(req.params.key || '').trim());
      if (!removed) throw httpError(404, 'COMMAND_NOT_FOUND', '指令规则不存在。');
      return res.status(204).end();
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.get('/management/app/overview', checkManagementAccess, async (req, res, next) => {
    try {
      const userId = String(req.query.userId || '').trim().slice(0, 128);
      const limit = Number.parseInt(req.query.limit, 10) || 10;
      return res.json(await store.getAppOverview({ userId, limit }));
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/app/test', managementSendLimiter, checkManagementAccess, async (req, res, next) => {
    try {
      await requireChannelEnabled('app', 'App');
      const input = appTestNotificationSchema.parse(req.body);
      const registration = await store.getAppOverview({ userId: input.userId, limit: 1 });
      if (registration.devices.total === 0) {
        throw httpError(409, 'APP_DEVICE_NOT_REGISTERED', '该用户尚未注册 Android App 设备，请先登录 App 完成同步。');
      }
      const created = await store.createAppNotification({
        caller: req.serviceCaller,
        idempotencyKey: `management-app-test:${req.id}`,
        recipients: [input.userId],
        message: {
          category: 'system.test',
          priority: input.priority,
          title: input.title,
          summary: input.summary,
          content: {
            kind: 'card',
            title: input.title,
            summary: input.summary,
            blocks: [{ type: 'text', text: input.summary }],
          },
          source: { service: req.serviceCaller, entityType: 'manual-test', entityId: req.id },
          actions: [{ id: 'open-notifications', label: '打开通知中心', deepLink: 'mycontrol://open?destination=notifications' }],
        },
      });
      const push = created.deduplicated
        ? { attempted: 0, sent: 0, deferred: 0, failed: 0, suppressed: 0, results: [] }
        : await safelyDispatchAppPush(req.id, {
          store,
          notification: { id: created.notification.id, category: 'system.test', priority: input.priority },
          recipients: [input.userId],
        });
      const recipient = await store.getAppOverview({ userId: input.userId, limit: 5 });
      return res.status(201).json({
        created: !created.deduplicated,
        deduplicated: created.deduplicated,
        notification: {
          id: created.notification.id,
          title: input.title,
          priority: input.priority,
          category: 'system.test',
        },
        recipient: {
          userId: input.userId,
          total: recipient.total,
          unread: recipient.unread,
          devices: recipient.devices,
        },
        push: {
          attempted: push.attempted,
          sent: push.sent,
          deferred: push.deferred,
          failed: push.failed,
          suppressed: push.suppressed,
        },
      });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  app.post('/management/deliveries/:id/retry', managementSendLimiter, checkManagementAccess, async (req, res, next) => {
    try {
      const actor = z.string().trim().min(1).max(128).parse(req.body?.actor);
      const previous = await store.getRetryDelivery(String(req.params.id || ''));
      if (!previous) throw httpError(404, 'DELIVERY_NOT_FOUND', '发送记录不存在。');
      if (previous.delivery.status !== 'failed' || previous.delivery.retryable !== true) {
        throw httpError(409, 'DELIVERY_NOT_RETRYABLE', '仅允许重试发送给单个用户的失败通知。');
      }
      const { delivery } = await deliver(previous.payload, {
        caller: req.serviceCaller,
        actor,
        requestId: req.id,
        parentDeliveryId: previous.delivery.id,
      });
      return res.status(201).json({ delivered: true, delivery });
    } catch (error) {
      next(error);
      return undefined;
    }
  });

  // 兜底 404：此前未知路径会落到 Express 默认 HTML 页，客户端 res.json() 直接抛错。
  app.use((req, res) => {
    res.status(404).json({
      ok: false,
      success: false,
      errcode: 404,
      errmsg: '接口不存在。',
      error: '接口不存在。',
      message: '接口不存在。',
      code: 'ROUTE_NOT_FOUND',
      requestId: req.id,
    });
  });

  app.use((error, req, res, _next) => {
    if (error.name === 'ZodError') {
      return res.status(400).json({
        ok: false,
        success: false,
        errcode: 400,
        errmsg: '请求参数错误',
        error: '请求参数错误。',
        message: '请求参数错误。',
        // 沿用既有 VALIDATION_ERROR，避免改 code 值造成破坏性变更（见规范 §17）。
        code: 'VALIDATION_ERROR',
        details: error.issues,
        requestId: req.id,
      });
    }
    const status = Number.isFinite(Number(error.status)) ? Number(error.status) : 500;
    if (status === 500) console.error(`[${req.id}]`, loggableError(error));
    const text = status === 500 ? '通知服务内部错误。' : error.message;
    return res.status(status).json({
      ok: false,
      success: false,
      // errcode / errmsg 是外部对接方在解析的旧字段，不能删。
      errcode: status,
      errmsg: status === 500 ? '服务器内部错误' : error.message,
      error: text,
      message: text,
      code: error.code || (status === 500 ? 'INTERNAL_ERROR' : 'DELIVERY_FAILED'),
      requestId: req.id,
    });
  });

  app.locals.notificationStore = store;
  app.locals.notificationOrchestrator = orchestrator;
  app.locals.initializeChannels = async () => applySettings(await store.center.settings());
  return app;
}

module.exports = { createApp, createReplayGuard, safeEqual, targetMetadata, loggableError };
