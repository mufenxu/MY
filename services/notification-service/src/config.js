const path = require("path");
const dotenv = require("dotenv");
const { decodeEncryptionKey } = require('./history-crypto');

const envFile = process.env.ENV_FILE || ".env";
dotenv.config({ path: path.resolve(process.cwd(), envFile) });

function ensureEnv(name) {
  const value = process.env[name];
  if (!value) {
    throw new Error(`缺少必要环境变量：${name}`);
  }
  return value;
}

function ensureStrongSecret(name, { minLength = 32 } = {}) {
  const value = ensureEnv(name);
  if (process.env.NODE_ENV === "production") {
    const placeholder = /^(?:replace|change)_with_/i.test(value);
    if (value.length < minLength || placeholder) {
      throw new Error(`环境变量 ${name} 必须是至少 ${minLength} 位的随机值`);
    }
  }
  return value;
}

const parseInteger = (value, name) => {
  const parsed = Number.parseInt(value, 10);
  if (Number.isNaN(parsed)) {
    throw new Error(`环境变量 ${name} 必须是整数`);
  }
  return parsed;
};

function parseInternalCallers(value) {
  const callers = String(value || "platform-api,core-api,campus-service")
    .split(",")
    .map((item) => item.trim())
    .filter((item) => /^[a-z0-9][a-z0-9._-]{0,63}$/i.test(item));
  if (callers.length === 0) throw new Error("NOTIFY_INTERNAL_CALLERS must contain at least one caller");
  return [...new Set(callers)];
}

function parseManagementCallers(value) {
  const callers = String(value || 'admin-console')
    .split(',')
    .map((item) => item.trim())
    .filter((item) => /^[a-z0-9][a-z0-9._-]{0,63}$/i.test(item));
  if (callers.length === 0) throw new Error('NOTIFY_MANAGEMENT_CALLERS must contain at least one caller');
  return [...new Set(callers)];
}

function parseBoundedInteger(value, name, fallback, minimum, maximum) {
  const parsed = value === undefined ? fallback : parseInteger(value, name);
  if (parsed < minimum || parsed > maximum) throw new Error(`${name} must be between ${minimum} and ${maximum}`);
  return parsed;
}

const historyEncryptionKey = ensureEnv('NOTIFY_HISTORY_ENCRYPTION_KEY');
decodeEncryptionKey(historyEncryptionKey);
const notificationMongoUri = String(process.env.NOTIFICATION_MONGODB_URI || '').trim();
if (process.env.NODE_ENV === 'production' && !notificationMongoUri) {
  throw new Error('缺少必要环境变量：NOTIFICATION_MONGODB_URI');
}

const CMCC_DEFAULT_WS_URL = 'wss://5gvas01.cmicmaap.com/gtw-ai/openclaw/ws/msg';
const CMCC_DEFAULT_UPLOAD_URL = 'https://5gvas01.cmicmaap.com/gtw-ai/openclaw/api';

function parseBoolean(value, fallback) {
  const normalized = String(value ?? '').trim().toLowerCase();
  if (!normalized) return fallback;
  return ['1', 'true', 'yes', 'on'].includes(normalized);
}

// 中国移动新消息通道只会投递给固定手机号，未配置时整个通道停用。
function parseCmccConfig() {
  const apiKey = String(process.env.CMCC_API_KEY || '').trim();
  const recipient = String(process.env.CMCC_RECIPIENT || '').trim();
  const wsUrl = String(process.env.CMCC_WS_URL || CMCC_DEFAULT_WS_URL).trim();
  const uploadUrl = String(process.env.CMCC_UPLOAD_URL || CMCC_DEFAULT_UPLOAD_URL).trim();
  if (!apiKey && !recipient) {
    return { enabled: false, apiKey: '', recipient: '', wsUrl, uploadUrl, receiveEnabled: false, replyEnabled: false };
  }
  if (!apiKey || !recipient) throw new Error('CMCC_API_KEY 与 CMCC_RECIPIENT 必须同时配置');
  if (!/^(?:ak|app)_/.test(apiKey)) throw new Error('CMCC_API_KEY 必须以 ak_ 或 app_ 开头');
  if (!/^1\d{10}$/.test(recipient)) throw new Error('CMCC_RECIPIENT 必须是 11 位手机号');
  if (!wsUrl.startsWith('wss://')) throw new Error('CMCC_WS_URL 必须使用 wss://');
  if (!/^https?:\/\//.test(uploadUrl)) throw new Error('CMCC_UPLOAD_URL 必须是完整的 http(s) 地址');
  return {
    enabled: true,
    apiKey,
    recipient,
    wsUrl,
    uploadUrl,
    receiveEnabled: parseBoolean(process.env.CMCC_RECEIVE_ENABLED, true),
    replyEnabled: parseBoolean(process.env.CMCC_REPLY_ENABLED, true),
  };
}

// WxPusher 通道只为自用场景服务：固定投递给 WXPUSHER_UIDS 列出的 UID，两者留空即停用该通道。
function parseWxPusherConfig() {
  const appToken = String(process.env.WXPUSHER_APP_TOKEN || '').trim();
  const uids = String(process.env.WXPUSHER_UIDS || '')
    .split(',')
    .map((item) => item.trim())
    .filter((item) => /^UID_[A-Za-z0-9]{8,64}$/.test(item));
  if (!appToken && uids.length === 0) return { enabled: false, appToken: '', uids: [] };
  if (!appToken || uids.length === 0) throw new Error('WXPUSHER_APP_TOKEN 与 WXPUSHER_UIDS 必须同时配置');
  if (!/^AT_[A-Za-z0-9]{8,64}$/.test(appToken)) throw new Error('WXPUSHER_APP_TOKEN 必须以 AT_ 开头');
  return { enabled: true, appToken, uids: [...new Set(uids)] };
}

const DISABLEABLE_CHANNELS = ['wecom', 'cmcc', 'wxpusher'];

// 全局停用投递渠道：只拦发送，不影响入队与 App 收件箱；app 通道不可停用（通知必须留在收件箱）。
function parseDisabledChannels(value) {
  const channels = String(value || '')
    .split(',')
    .map((item) => item.trim().toLowerCase())
    .filter(Boolean);
  const unknown = channels.filter((item) => !DISABLEABLE_CHANNELS.includes(item));
  if (unknown.length > 0) throw new Error(`NOTIFY_DISABLED_CHANNELS 只支持 ${DISABLEABLE_CHANNELS.join('、')}，收到：${unknown.join('、')}`);
  return [...new Set(channels)];
}

const config = {
  port: parseInt(process.env.PORT || "3000", 10),
  apiKey: ensureStrongSecret("NOTIFY_API_KEY"),
  // 管理接口单独一把密钥：未配置时回退到共享密钥以保持现有部署可用；
  // 配置后即使发送侧密钥泄露，拿到它的一方也无法冒充 admin-console 调管理接口。
  managementApiKey: String(process.env.NOTIFY_MANAGEMENT_API_KEY || '').trim() || null,
  internalCallers: parseInternalCallers(process.env.NOTIFY_INTERNAL_CALLERS),
  managementCallers: parseManagementCallers(process.env.NOTIFY_MANAGEMENT_CALLERS),
  mongoUri: notificationMongoUri,
  mongoDatabase: String(process.env.NOTIFICATION_MONGODB_DATABASE || 'notification_app').trim(),
  historyEncryptionKey,
  historyRetentionDays: parseBoundedInteger(process.env.NOTIFY_HISTORY_RETENTION_DAYS, 'NOTIFY_HISTORY_RETENTION_DAYS', 30, 1, 365),
  orchestrationIntervalMs: parseBoundedInteger(process.env.NOTIFY_ORCHESTRATION_INTERVAL_MS, 'NOTIFY_ORCHESTRATION_INTERVAL_MS', 15000, 1000, 300000),
  orchestrationBatchSize: parseBoundedInteger(process.env.NOTIFY_ORCHESTRATION_BATCH_SIZE, 'NOTIFY_ORCHESTRATION_BATCH_SIZE', 20, 1, 100),
  orchestrationConcurrency: parseBoundedInteger(process.env.NOTIFY_ORCHESTRATION_CONCURRENCY, 'NOTIFY_ORCHESTRATION_CONCURRENCY', 4, 3, 5),
  orchestrationLeaseMs: parseBoundedInteger(process.env.NOTIFY_ORCHESTRATION_LEASE_MS, 'NOTIFY_ORCHESTRATION_LEASE_MS', 120000, 30000, 900000),
  wecom: {
    corpId: ensureEnv("WECOM_CORP_ID"),
    agentId: parseInteger(ensureEnv("WECOM_AGENT_ID"), "WECOM_AGENT_ID"),
    secret: ensureEnv("WECOM_SECRET"),
  },
  cmcc: parseCmccConfig(),
  wxpusher: parseWxPusherConfig(),
  disabledChannels: parseDisabledChannels(process.env.NOTIFY_DISABLED_CHANNELS),
  tokenCacheMargin: parseInteger(
    process.env.TOKEN_CACHE_MARGIN || "120",
    "TOKEN_CACHE_MARGIN"
  ),
};

module.exports = config;
