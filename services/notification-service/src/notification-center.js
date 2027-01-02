const { z } = require('zod');
const crypto = require('node:crypto');
const { appNotificationSchema, contentToText, toWeComMessage } = require('./app-notification-schema');
const { renderTemplate, nextAllowedTime } = require('./notification-orchestrator');
const { appDedupeScopeKey } = require('./notification-store-utils');
const { email, webhook, smtpClient, webhookUrl, checkTls } = require('./center-providers');
const { createWxPusherClient } = require('./wxpusher-client');

const catalog = {
  'campus.course.reminder': ['校园服务', '课前提醒'],
  'campus.chaoxing.auto-sign': ['校园服务', '学习通签到失败'],
  'campus.libroom.auto-reservation': ['校园服务', '研讨间预约结果'],
  'campus.library-seat.waitlist': ['校园服务', '座位候补'],
  'campus.library-seat.reminder': ['校园服务', '座位签到与离座'],
  'campus.energy.low': ['校园服务', '宿舍电费余额偏低'],
  'todo.reminder': ['个人工作台', '待办提醒'],
  'resource.expiry': ['个人工作台', '服务器与域名到期'],
  'iot.offline': ['物联网', '设备离线'],
  'iot.online': ['物联网', '设备恢复'],
  'iot.failure': ['物联网', '自动化执行失败'],
  'ops.incident': ['运维告警', '服务故障与恢复'],
  'ops.backup': ['运维告警', '备份失败'],
  'ops.release': ['运维告警', '构建与发布结果'],
  'ops.security': ['运维告警', '安全告警'],
  'platform.announcement': ['平台公告', '平台公告'],
};
const channels = ['app', 'wecom', 'wxpusher', 'cmcc', 'email', 'webhook'];
const channel = z.enum(channels);
const fields = {
  app: {}, wecom: { corpId: '企业 ID', agentId: '应用 ID', secret: '应用密钥' },
  wxpusher: { appToken: '应用令牌' }, cmcc: { apiKey: '接入密钥', recipient: '默认手机号' },
  email: { host: 'SMTP 服务器', user: '发信邮箱', password: '授权码' }, webhook: { endpoint: 'HTTPS 回调地址' },
};
const bindings = { wecom: '企业微信成员 ID', wxpusher: 'WxPusher UID', cmcc: '手机号', email: '邮箱' };
const uidPattern = /^UID_[a-zA-Z0-9]{8,64}$/;
const maskUid = (uid) => 'UID_••••' + uid.slice(-4);
const uidKey = (uid) => crypto.createHash('sha256').update(uid).digest('hex');

function channelError(error, id) {
  if (error.code === 'VALIDATION_ERROR') return error.message;
  if (error instanceof RangeError && error.message === '仅支持公网地址') return '请使用公网服务器地址。';
  const reasons = {
    EAUTH: 'SMTP 认证失败，请核对发信邮箱和授权码。', EENVELOPE: '请核对发信邮箱和接收邮箱。',
    ENOTFOUND: '无法解析服务器域名。', ECONNREFUSED: '服务器拒绝连接，请检查地址和端口。',
    ETIMEDOUT: '服务器连接超时。', ERR_TLS_CERT_ALTNAME_INVALID: '服务器证书与域名不匹配。',
    CMCC_AUTH_FAILED: '网关认证失败，请检查接入密钥。', CMCC_AUTH_TIMEOUT: '网关认证超时。',
    WECOM_TOKEN_ERROR: '企业微信认证失败，请检查企业 ID、密钥及可信 IP。',
    WXPUSHER_REQUEST_FAILED: '无法连接 WxPusher 服务。', WXPUSHER_SEND_FAILED: '服务拒绝请求，请核对应用令牌和 UID。',
    WXPUSHER_TARGET_REJECTED: '未受理该 UID，请核对绑定及应用关注状态。',
  };
  const fallback = { wecom: '请检查企业微信应用、可信 IP 和成员权限。', cmcc: '请检查移动网关连接和认证配置。',
    app: '请检查收件箱服务和 Firebase 配置。', email: '请检查 SMTP 地址、端口和授权码。',
    webhook: '请检查公网地址、证书及回调响应。', wxpusher: '请检查 WxPusher 服务连接。' };
  const detail = Object.hasOwn(reasons, error.code) ? reasons[error.code] : fallback[id];
  return detail + (Number.isInteger(error.wecomCode) && error.wecomCode ? ' 企业微信错误码 ' + error.wecomCode : '');
}
const name = z.string().trim().min(1).max(80);
const user = z.string().trim().regex(/^[a-zA-Z0-9_.:@-]{1,128}$/).refine((s) => s !== '@all');
const ruleSchema = z.object({
  category: z.enum(Object.keys(catalog)), channels: z.array(channel).max(6),
  strategy: z.enum(['parallel', 'fallback', 'ordered']).default('parallel'),
  target: z.string().max(150).default(''), templateKey: z.string().max(80).default(''),
  days: z.array(z.number().int().min(0).max(3650)).max(32).default([]),
  urgent: z.boolean().default(false), inherit: z.boolean().default(false),
});
const contactSchema = z.object({
  user, name, wecom: user.or(z.literal('')).optional(), wxpusher: user.or(z.literal('')).optional(),
  cmcc: z.string().regex(/^1[0-9]{10}$/).or(z.literal('')).optional(), email: z.string().email().or(z.literal('')).optional(),
});
const groupSchema = z.object({ name, members: z.array(user).min(1).max(100) });
const channelSchema = z.object({
  id: channel, enabled: z.boolean(), attempts: z.number().int().min(1).max(8),
  interval: z.number().int().min(5).max(3600), host: z.string().trim().max(200).optional(),
  port: z.union([z.literal(465), z.literal(587)]).default(465), user: z.string().email().optional(),
  fromName: z.string().trim().max(80).optional(),
  password: z.string().max(512).optional(), endpoint: z.string().url().startsWith('https://').max(2048).optional(),
  corpId: name.optional(), agentId: z.number().int().positive().safe().optional(), secret: z.string().trim().min(1).max(512).optional(),
  apiKey: z.string().trim().max(512).optional(), recipient: z.string().trim().optional(), appToken: z.string().trim().max(512).optional(),
  receiveEnabled: z.boolean().optional(), replyEnabled: z.boolean().optional(),
  account: z.object({ project_id: name, client_email: z.string().email(), private_key: z.string().max(8192) }).optional(),
});
const attempted = (item) => ['accepted', 'sent'].includes(item.status);
function invalid(message) {
  throw Object.assign(new Error(message), { status: 400, code: 'VALIDATION_ERROR' });
}
function targets(settings, target, original) {
  if (!target) return original;
  if (target.startsWith('group:')) return settings.groups.find((g) => g.name === target.slice(6))?.members || [];
  return settings.contacts.filter((c) => 'user:' + c.user === target).map((c) => c.user);
}
function createNotificationCenter({ store, config, deliver, deliverCmcc, wxPusher, push, disabled, applySettings, verify }) {
  const db = store.center;
  const defaults = config.wxpusher?.uids || [];
  function channelInfo(settings, id) {
    const value = settings.channels[id] || {};
    const effective = { ...config[id], ...value };
    const managed = Object.keys(fields[id]).some((key) => value[key]) || Boolean(value.account);
    const missing = Object.entries(fields[id]).filter(([key]) => !effective[key]).map(([, label]) => label);
    if (id === 'wxpusher' && wxPusher?.enabled) missing.length = 0;
    return { id, configured: !missing.length, missing, managed, enabled: value.enabled !== false, locked: disabled(id),
      attempts: value.attempts ?? 4, interval: value.interval ?? 30, pushConfigured: Boolean(value.account),
      ...(id === 'email' && { host: value.host, port: value.port, fromName: value.fromName || '' }),
      ...(id === 'wecom' && { agentId: value.agentId, defaultAgentId: config.wecom?.agentId }),
      ...(id === 'cmcc' && { receiveEnabled: Boolean(effective.receiveEnabled), replyEnabled: Boolean(effective.replyEnabled) }),
      binding: bindings[id] };
  }
  function blocked(info) {
    if (info.locked) return '部署已锁定，请检查 NOTIFY_DISABLED_CHANNELS。';
    if (!info.enabled) return '渠道已停用。';
    if (!info.configured) return '请先配置' + info.missing.join('、') + '。';
    return '';
  }
  async function overview() {
    const settings = await db.settings();
    const contacts = settings.contacts.map(({ user, name, ...addresses }) => ({ user, name,
      bindings: Object.fromEntries(Object.entries(addresses).filter(([, value]) => value)
        .map(([key, value]) => [key, key === 'wxpusher' ? maskUid(value) : value.slice(0, 1) + '•••' + (value.length > 4 ? value.slice(-2) : '')])),
    }));
    return { ...settings, generatedAt: Date.now(), catalog, contacts, records: await db.recent(),
      defaultUids: defaults.map((uid, i) => ({ value: uidKey(uid), label: (i + 1) + ' · ' + maskUid(uid) })),
      channels: channels.map((id) => channelInfo(settings, id)),
    };
  }
  async function save(input) {
    const settings = await db.settings();
    if (settings.version !== input.version) invalid('配置已更新，请刷新后重试。');
    if (input.kind === 'channel') {
      const parsed = channelSchema.safeParse(input.value);
      if (!parsed.success) invalid('请检查渠道参数、凭据格式、端口和重试范围。');
      const { id, enabled, attempts, interval, ...params } = parsed.data;
      const value = { id, enabled, attempts, interval };
      const previous = settings.channels[id] || {};
      if (input.reset !== true) {
        for (const key of Object.keys(fields[id])) if (params[key] !== undefined) value[key] = params[key];
        if (id === 'app' && params.account) value.account = params.account;
        if (id === 'email') {
          value.port = params.port;
          if (params.fromName !== undefined) value.fromName = params.fromName;
        }
        if (id === 'cmcc') {
          if (params.receiveEnabled !== undefined) value.receiveEnabled = params.receiveEnabled;
          if (params.replyEnabled !== undefined) value.replyEnabled = params.replyEnabled;
        }
      }
      if (value.secret && value.secret.length < 16) invalid('企业微信应用密钥长度不足，请检查是否填写完整。');
      if (value.appToken !== undefined && !/^AT_[a-zA-Z0-9]{8,64}$/.test(value.appToken)) invalid('WxPusher 应用令牌须以 AT_ 开头，请检查长度和格式。');
      if (value.apiKey !== undefined && !/^(ak|app)_\S+$/.test(value.apiKey)) invalid('移动新消息密钥须以 ak_ 或 app_ 开头。');
      if (value.recipient !== undefined && !/^1[0-9]{10}$/.test(value.recipient)) invalid('请填写 11 位默认手机号。');
      if (value.endpoint) {
        try { webhookUrl(value.endpoint); } catch { invalid('请使用不含账号密码的公网 HTTPS 地址，端口仅支持 443。'); }
      }
      if (id === 'email' && previous.password && !value.password &&
          ((value.host && value.host !== previous.host) || (value.user && value.user !== previous.user))) invalid('变更 SMTP 服务器或发信邮箱时请重新填写授权码。');
      if (value.account) {
        try {
          if (crypto.createPrivateKey(value.account.private_key).asymmetricKeyType !== 'rsa') invalid('请检查 Firebase 私钥。');
        } catch { invalid('Firebase 服务账号需要有效的 RSA 私钥。'); }
      }
      settings.channels[id] = input.reset === true ? value : { ...previous, ...value };
      const info = channelInfo(settings, id);
      if (enabled && !info.configured) invalid('启用前请补齐' + info.missing.join('、') + '。');
    } else if (input.kind === 'rules') {
      for (const rule of z.array(ruleSchema).max(100).parse(input.value)) {
        if (rule.inherit) { delete settings.rules[rule.category]; continue; }
        rule.channels = [...new Set(rule.channels)];
        if (rule.channels.length && !rule.target && /^(ops|iot|platform)[.]/.test(rule.category)) invalid('该事件需要指定接收人或接收组。');
        if (rule.target && !targets(settings, rule.target, []).length) invalid('接收对象不存在。');
        if (rule.templateKey) {
          const template = await store.getTemplate(rule.templateKey);
          if (!template?.enabled) invalid('请选择可用模板。');
          renderTemplate(template.content, { title: '', summary: '', content: '', category: '' });
        }
        settings.rules[rule.category] = rule;
      }
    } else if (input.kind === 'contact' || input.kind === 'group') {
      const group = input.kind === 'group';
      const list = group ? settings.groups : settings.contacts;
      const field = group ? 'name' : 'user';
      const value = (group ? groupSchema : contactSchema).parse(input.value);
      if (!group && !input.remove) {
        if (input.value.defaultUid) {
          if (value.wxpusher) invalid('请在手动输入和部署默认 UID 中选择一种绑定方式。');
          const uid = defaults.find((item) => uidKey(item) === input.value.defaultUid);
          if (!uid) invalid('默认 UID 已变更，请刷新后重新选择。');
          value.wxpusher = uid;
        }
        if (value.wxpusher && !uidPattern.test(value.wxpusher)) invalid('请填写以 UID_ 开头的 WxPusher 用户 UID。');
      }
      const index = list.findIndex((item) => item[field] === value[field]);
      if (input.remove === true) {
        const key = input.kind === 'group' ? 'group:' + value.name : 'user:' + value.user;
        if (Object.values(settings.rules).some((r) => r.target === key) || (!group && settings.groups.some((g) => g.members.includes(value.user)))) invalid('请先移除关联的规则或接收组。');
        if (index >= 0) list.splice(index, 1);
      } else {
        if (group && value.members.some((id) => !settings.contacts.some((c) => c.user === id))) invalid('接收组包含未知账号。');
        if (index < 0) list.push(value);
        else list[index] = { ...list[index], ...value };
      }
    } else invalid('不支持的操作。');
    const version = await db.save(settings);
    if (input.kind === 'channel') applySettings?.({ ...settings, version });
    return { version };
  }
  async function sendOne(record, item, settings, context) {
    const { input, rule } = record;
    const { user, channel } = item;
    const contact = settings.contacts.find((c) => c.user === user);
    const preference = await store.getRecipientPreference(user);
    const options = settings.channels[channel];
    if (disabled(channel) || options?.enabled === false) return { status: 'disabled', error: disabled(channel) ? '部署已锁定。' : '渠道已停用。' };
    const now = new Date();
    const quiet = nextAllowedTime(now, preference) > now;
    if (channel !== 'app' && (preference?.enabled === false || (quiet && !rule.urgent))) {
      return { status: 'suppressed', error: preference?.enabled === false ? '接收人已关闭通知。' : '当前处于接收人的免打扰时段。' };
    }
    const { content } = input;
    if (channel === 'app') {
      const created = await store.createAppNotification({
        caller: record.caller, idempotencyKey: record.id, recipients: [user],
        message: { category: input.category, priority: input.priority, content, title: content.title,
          summary: content.summary, actions: input.actions, source: input.source,
          expiresAt: input.expiresAt ? new Date(input.expiresAt) : undefined },
      });
      const notificationId = created.notification.id;
      const result = await push(context.requestId, { store, notification: { id: notificationId, category: input.category,
        priority: input.priority }, recipients: [user], urgent: rule.urgent });
      const { attempted, sent, failed, suppressed, deferred } = result;
      return { status: 'accepted', notificationId, push: { attempted, sent, failed, suppressed, deferred } };
    }
    if (channel === 'wecom') {
      const wecom = record.managed && contact?.wecom ? { touser: contact.wecom }
        : !rule.target && item.originalTarget ? input.wecom : null;
      if (!wecom) invalid('未绑定企业微信。');
      const out = await deliver(toWeComMessage({ ...input, wecom }), context);
      return { status: 'sent', deliveryId: out.delivery?.id };
    }
    if (channel === 'wxpusher') {
      const client = wxPusher || createWxPusherClient({ appToken: options?.appToken || config.wxpusher?.appToken });
      if (!client.enabled) invalid('未配置 WxPusher 应用令牌。');
      if (!contact?.wxpusher) invalid('接收人未绑定 WxPusher UID。');
      await client.send({ content, summary: content.summary, actions: input.actions, uid: contact.wxpusher });
    } else if (channel === 'cmcc') {
      if (record.managed && !contact?.cmcc) invalid('未绑定手机号。');
      const out = await deliverCmcc(content, context, record.managed ? contact.cmcc : undefined);
      return { status: 'accepted', deliveryId: out.delivery?.id };
    } else if (channel === 'email') {
      if (!contact?.email) invalid('未绑定邮箱。');
      await email(options || {}, contact.email, content.title, contentToText(content));
    } else if (channel === 'webhook') {
      await webhook(options?.endpoint, { id: record.id, category: input.category, user, content });
    }
    return { status: 'accepted' };
  }

  async function execute(id, initial, context, only) {
    return db.run(id, initial, async (record, persist) => {
      const settings = await db.settings();
      const { results, input, rule } = record;
      if (only != null && !['failed', 'retrying'].includes(results[only]?.status)) {
        if (context.job && results[only]) return { delivered: attempted(results[only]), recordId: id };
        invalid('仅可重试失败的渠道。');
      }
      const replay = record.history.length > 0;
      let saving = Promise.resolve();
      const attempt = async (item) => {
        const index = results.indexOf(item);
        if (only != null && index !== only) return;
        if (attempted(item) || ['skipped', 'suppressed', 'disabled', 'cancelled', 'recovered'].includes(item.status)) return;
        if (only == null && !context.job && item.status === 'retrying') return;
        const option = settings.channels[item.channel];
        const max = option?.attempts || input.maxAttempts;
        if (only == null && item.attempts >= max) return;
        item.attempts++;
        delete item.error;
        try {
          if (input.expiresAt && Date.parse(input.expiresAt) <= Date.now()) invalid('消息已过期。');
          Object.assign(item, await sendOne(record, item, settings, { ...context, caller: record.caller }));
        } catch (error) {
          item.status = 'failed';
          item.error = channelError(error, item.channel);
        }
        item.at = new Date().toISOString();
        record.history.push({ index, at: item.at, status: item.status, error: item.error });
        saving = saving.then(persist);
        await saving;
      };
      for (const user of new Set(results.map((item) => item.user))) {
        const selected = results.filter((item) => item.user === user);
        if (rule.strategy === 'parallel') {
          await Promise.all(selected.map(attempt));
        } else {
          for (const item of selected) {
            if (only == null && rule.strategy === 'fallback' && selected.some(attempted)) {
              if (item.status === 'pending') item.status = 'skipped';
            } else await attempt(item);
          }
        }
      }
      if (rule.strategy === 'fallback' && only == null) {
        for (const item of results) {
          if (item.status === 'failed' && results.some((other) => other.user === item.user && attempted(other))) item.status = 'recovered';
        }
      }
      const failed = results.filter((r, index) => (only == null || only === index) && r.status === 'failed' && !(rule.strategy === 'fallback' && results.some((i) => i.user === r.user && attempted(i))));
      if (failed.length && context.job) {
        const remaining = failed.filter((r) => only != null || r.attempts < (settings.channels[r.channel]?.attempts || input.maxAttempts));
        const interval = Math.min(...remaining.map((r) => settings.channels[r.channel]?.interval || 30));
        if (context.moreAttempts && remaining.length) {
          for (const item of remaining) item.status = 'retrying';
        }
        await persist();
        throw Object.assign(new Error('部分渠道投递失败。'), { status: 502, code: 'DELIVERY_FAILED',
          interval: Number.isFinite(interval) ? interval : 30, exhausted: !remaining.length });
      }
      if (only == null && !context.test) {
        for (const item of failed) {
          const option = settings.channels[item.channel];
          const remaining = (option?.attempts || input.maxAttempts) - item.attempts;
          if (remaining <= 0) continue;
          const index = results.indexOf(item);
          const { job } = await store.createNotificationJob({ deliveryKind: 'center', caller: record.caller, requestId: context.requestId,
            centerId: id, centerIndex: index,
            msgType: item.channel, targetType: 'app-user', targetValue: item.user, status: 'scheduled',
            scheduledAt: new Date(Date.now() + (option?.interval || 30) * 1000), maxAttempts: remaining,
            dedupeKey: id + '-' + index, dedupeWindowMs: 86400000, payload: { id, index, interval: option?.interval || 30 } });
          item.status = 'retrying';
          item.jobId = job.id;
        }
      }
      await persist();
      const push = { attempted: 0, sent: 0, failed: 0, deferred: 0, suppressed: 0 };
      for (const item of results) for (const key of Object.keys(push)) push[key] += item.push?.[key] || 0;
      const result = (key) => results.find((item) => item.channel === key);
      const status = (key) => results.find((i) => i.channel === key && !attempted(i))?.status || result(key)?.status || 'not-requested';
      return { recordId: id, notificationId: result('app')?.notificationId || null, deduplicated: replay && !failed.length && results.some((item) => item.channel === 'app' && attempted(item)),
        ...(context.management && { outcomes: (only == null ? results : [results[only]]).map(({ channel, status, error }) => ({ channel, status, error })) }),
        managed: record.managed, delivered: only == null ? results.some(attempted) : attempted(results[only]), push,
        channels: Object.fromEntries(channels.map((key) => [key, status(key)])),
        wecomDeliveryId: result('wecom')?.deliveryId || null, cmccDeliveryId: result('cmcc')?.deliveryId || null,
        wxPusherStatus: status('wxpusher') };
    });
  }
  async function dispatch(raw, context, override) {
    const input = appNotificationSchema.parse(raw);
    const { caller } = context;
    const settings = await db.settings();
    const trusted = (caller === 'core-api' && ['todo.reminder', 'resource.expiry', 'platform.announcement'].includes(input.category))
      || (caller === 'campus-service' && input.category.startsWith('campus.'))
      || (caller === 'platform-api' && input.category.startsWith('ops.'))
      || (caller === 'iot-service' && input.category.startsWith('iot.'));
    const configured = override || (trusted && settings.rules[input.category]);
    const rule = configured || { channels: [...new Set(input.channels)], strategy: 'parallel' };
    const users = [...new Set(targets(settings, rule.target, input.audience.users))];
    if (rule.templateKey) {
      const template = await store.getTemplate(rule.templateKey);
      if (!template?.enabled) invalid('通知模板不可用。');
      const body = renderTemplate(template.content, { title: input.content.title, summary: input.content.summary,
        content: contentToText(input.content), category: input.category });
      input.content = { kind: template.msgType, title: input.content.title, summary: body.slice(0, 500),
        blocks: body.length > 500 ? [{ type: template.msgType, [template.msgType]: body.slice(500) }] : [] };
    }
    const id = appDedupeScopeKey(caller + '/' + (context.apiClient?.clientId || ''), input.dedupeKey, input.audience.users);
    const results = [];
    for (const user of users) {
      const selected = !configured && trusted && channelInfo(settings, 'wxpusher').configured && settings.contacts.some((c) => c.user === user && c.wxpusher)
        ? [...rule.channels, 'wxpusher'] : rule.channels;
      for (const channel of selected) {
        if (!configured && user !== users[0] && !['app', 'wxpusher'].includes(channel)) continue;
        results.push({ channel, user, status: 'pending', attempts: 0, originalTarget: users.length === 1 || !configured });
      }
    }
    return execute(id, { id, caller, input, category: input.category, title: input.content.title, createdAt: new Date().toISOString(),
      rule, managed: Boolean(configured), results, history: [] }, context);
  }
  async function event({ category, title, summary, key }, context) {
    const settings = await db.settings();
    if (!settings.rules[category]) return null;
    return dispatch({ idempotencyKey: key, audience: { users: ['system'] }, category,
      priority: 'high', content: { kind: 'text', title, summary: summary.slice(0, 500),
        blocks: summary.length > 500 ? [{ type: 'text', text: summary.slice(500, 2400) }] : [] },
      source: { service: context.caller, entityType: 'event' } }, context);
  }
  async function probe(id) {
    const settings = await db.settings();
    const reason = blocked(channelInfo(settings, id));
    if (reason) invalid(reason);
    const value = settings.channels[id];
    try {
      let message;
      if (id === 'wxpusher' || id === 'webhook') {
        await checkTls(id === 'webhook' ? webhookUrl(value.endpoint).hostname : 'wxpusher.zjiecode.com');
        message = id === 'webhook' ? '服务器 TLS 连接正常，回调路径和响应需试发确认。' : '服务 TLS 连接正常，应用令牌和 UID 需试发确认。';
      } else if (id === 'email') {
        await (await smtpClient(value)).verify();
        message = 'SMTP 连接与发信账号认证通过。';
      } else if (id === 'app' && !value?.account) {
        await store.getAppOverview();
        message = '收件箱存储可读，当前使用轮询，未配置 FCM。';
      } else {
        message = await verify(id, settings);
      }
      return { passed: true, message, version: settings.version };
    } catch (error) {
      return { passed: false, message: channelError(error, id), version: settings.version };
    }
  }
  async function action(body, context) {
    if (body.kind === 'probe') return probe(channel.parse(body.id));
    context = { ...context, management: true };
    if (body.kind === 'retry') {
      const { id, index } = z.object({ id: z.string().regex(/^[a-f0-9]{64}$/), index: z.number().int().nonnegative() }).parse(body);
      return execute(id, null, context, index);
    }
    const input = z.object({ channels: z.array(channel).min(1).max(6), user, title: name, summary: z.string().trim().min(1).max(500),
      scheduledAt: z.string().datetime().optional() }).parse(body);
    const settings = await db.settings();
    const contact = settings.contacts.find((c) => c.user === input.user);
    if (!contact) invalid('请选择已绑定的接收人。');
    const preference = await store.getRecipientPreference(input.user);
    const when = input.scheduledAt ? new Date(input.scheduledAt) : new Date();
    const problems = [];
    for (const id of new Set(input.channels)) {
      const info = channelInfo(settings, id);
      let error = blocked(info);
      if (!error && info.binding && !contact[id]) error = '请先为接收人绑定' + info.binding + '。';
      if (!error && id === 'wxpusher' && !uidPattern.test(contact[id])) error = '请更正接收人的 WxPusher UID 格式。';
      if (!error && id !== 'app' && preference?.enabled === false) error = '接收人已关闭通知，请检查接收偏好。';
      if (!error && id !== 'app' && nextAllowedTime(when, preference) > when) error = '发送时间处于免打扰时段，请更换时间。';
      if (error) problems.push({ channel: id, status: 'skipped', error });
    }
    if (problems.length) return { delivered: false, preflight: true, outcomes: problems };
    const rule = { channels: [...new Set(input.channels)], strategy: 'parallel', target: 'user:' + input.user };
    const raw = { idempotencyKey: crypto.randomUUID(), audience: { users: [input.user] }, category: 'system.test',
      content: { kind: 'text', title: input.title, summary: input.summary }, source: { service: context.caller, entityType: 'test' } };
    if (input.scheduledAt) {
      const scheduledAt = new Date(input.scheduledAt);
      if (scheduledAt <= new Date()) invalid('请选择未来的时间。');
      const { job } = await store.createNotificationJob({ caller: context.caller, deliveryKind: 'manual',
        requestId: context.requestId, msgType: 'manual', targetType: 'app-user', targetValue: input.user,
        maxAttempts: 4, scheduledAt, status: 'scheduled', payload: { raw, rule } });
      return { scheduled: true, recordId: job.id };
    }
    return dispatch(raw, { ...context, test: body.test === true }, rule);
  }
  async function manual({ raw, rule }, context) {
    if (!targets(await db.settings(), rule.target, []).length) invalid('接收人已移除。');
    return dispatch(raw, context, rule);
  }
  return { overview, save, dispatch, event, action, manual, retry: ({ id, index }, ctx) => execute(id, null, ctx, index) };
}

module.exports = { createNotificationCenter };
