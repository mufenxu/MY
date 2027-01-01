import { issueServiceRequest } from '@my-platform/platform-auth';

export class NotificationManagementError extends Error {
  constructor(message, { status = 502, code = 'NOTIFICATION_MANAGEMENT_FAILED', details = null } = {}) {
    super(message);
    this.name = 'NotificationManagementError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

function boundedInteger(value, fallback, minimum, maximum) {
  const parsed = Number.parseInt(value, 10);
  return Math.min(Math.max(Number.isFinite(parsed) ? parsed : fallback, minimum), maximum);
}

function validateApiClientId(value) {
  const id = String(value || '').trim();
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(id)) {
    throw new NotificationManagementError('API 应用标识无效。', { status: 400, code: 'INVALID_API_CLIENT_ID' });
  }
  return id;
}

function actorName(value) {
  return String(value || '').trim().slice(0, 128);
}

function validateTestInput(input = {}) {
  const msgType = String(input.msgType || 'text');
  const touser = String(input.touser || '').trim();
  const content = String(input.content || '').trim();
  const maximum = msgType === 'markdown' ? 4096 : 2048;
  if (!['text', 'markdown'].includes(msgType)) {
    throw new NotificationManagementError('测试消息类型无效。', { status: 400, code: 'INVALID_MESSAGE_TYPE' });
  }
  if (!touser || touser === '@all' || touser.includes('|') || touser.length > 64) {
    throw new NotificationManagementError('测试通知必须指定一个明确的企业微信用户。', { status: 400, code: 'INVALID_TEST_RECIPIENT' });
  }
  if (!content || content.length > maximum) {
    throw new NotificationManagementError(`消息内容必须为 1 至 ${maximum} 个字符。`, { status: 400, code: 'INVALID_TEST_CONTENT' });
  }
  return { msgType, touser, content };
}

function validateAppTestInput(input = {}) {
  const userId = String(input.userId || '').trim();
  const title = String(input.title || 'Android App 通知测试').trim();
  const summary = String(input.summary || '').trim();
  const priority = String(input.priority || 'high');
  if (!userId || userId === '@all' || userId.includes('|') || userId.length > 128) {
    throw new NotificationManagementError('App 测试通知必须指定一个明确的平台用户。', { status: 400, code: 'INVALID_APP_TEST_RECIPIENT' });
  }
  if (!title || title.length > 120) {
    throw new NotificationManagementError('App 测试标题必须为 1 至 120 个字符。', { status: 400, code: 'INVALID_APP_TEST_TITLE' });
  }
  if (!summary || summary.length > 500) {
    throw new NotificationManagementError('App 测试内容必须为 1 至 500 个字符。', { status: 400, code: 'INVALID_APP_TEST_CONTENT' });
  }
  if (!['low', 'normal', 'high', 'critical'].includes(priority)) {
    throw new NotificationManagementError('App 测试优先级无效。', { status: 400, code: 'INVALID_APP_TEST_PRIORITY' });
  }
  return { userId, title, summary, priority };
}

function validateCmccTestInput(input = {}) {
  const title = String(input.title ?? '中国移动新消息测试').trim();
  const content = String(input.content || '').trim();
  if (title.length > 60) {
    throw new NotificationManagementError('新消息标题不能超过 60 个字符。', { status: 400, code: 'INVALID_CMCC_TEST_TITLE' });
  }
  if (!content || content.length > 2048) {
    throw new NotificationManagementError('新消息测试内容必须为 1 至 2048 个字符。', { status: 400, code: 'INVALID_CMCC_TEST_CONTENT' });
  }
  return { title, content };
}

const CMCC_MEDIA_TYPES = ['IMAGE', 'TEXT', 'AUDIO', 'VIDEO', 'FILE'];
const CMCC_COMMAND_MATCH_TYPES = ['prefix', 'exact', 'contains', 'regex'];

function validateCmccMediaInput(input = {}) {
  const mediaType = String(input.mediaType || '').trim().toUpperCase();
  if (!CMCC_MEDIA_TYPES.includes(mediaType)) {
    throw new NotificationManagementError('富媒体类型无效。', { status: 400, code: 'INVALID_CMCC_MEDIA_TYPE' });
  }
  const content = String(input.content || '').trim();
  if (content.length > 1024) {
    throw new NotificationManagementError('富媒体说明不能超过 1024 个字符。', { status: 400, code: 'INVALID_CMCC_MEDIA_CONTENT' });
  }
  const mediaUrl = String(input.mediaUrl || '').trim();
  const fileBase64 = String(input.fileBase64 || '').trim();
  if (Boolean(mediaUrl) === Boolean(fileBase64)) {
    throw new NotificationManagementError('请二选一填写 HTTPS 媒体地址或上传本地文件。', { status: 400, code: 'INVALID_CMCC_MEDIA_SOURCE' });
  }
  if (mediaUrl && !mediaUrl.startsWith('https://')) {
    throw new NotificationManagementError('媒体地址必须使用 HTTPS。', { status: 400, code: 'INVALID_CMCC_MEDIA_URL' });
  }
  if (fileBase64 && fileBase64.length > 9_000_000) {
    throw new NotificationManagementError('上传文件过大，请控制在 6MB 以内。', { status: 400, code: 'CMCC_MEDIA_TOO_LARGE' });
  }
  const payload = { mediaType, content };
  if (mediaUrl) payload.mediaUrl = mediaUrl;
  if (fileBase64) {
    payload.fileBase64 = fileBase64;
    payload.fileName = String(input.fileName || 'cmcc-media.bin').trim().slice(0, 180) || 'cmcc-media.bin';
    if (input.mimeType) payload.mimeType = String(input.mimeType).trim().slice(0, 120);
  }
  if (input.thumbnailUrl) {
    const thumbnailUrl = String(input.thumbnailUrl).trim();
    if (!thumbnailUrl.startsWith('https://')) {
      throw new NotificationManagementError('缩略图地址必须使用 HTTPS。', { status: 400, code: 'INVALID_CMCC_THUMBNAIL_URL' });
    }
    payload.thumbnailUrl = thumbnailUrl.slice(0, 2048);
  }
  return payload;
}

function validateCmccCommandKey(value) {
  const key = String(value || '').trim();
  if (!/^[a-z0-9][a-z0-9._-]{1,63}$/i.test(key)) {
    throw new NotificationManagementError('指令规则标识格式无效。', { status: 400, code: 'INVALID_CMCC_COMMAND_KEY' });
  }
  return key;
}

function validateCmccCommandInput(input = {}) {
  const name = String(input.name || '').trim();
  const description = String(input.description || '').trim();
  const matchType = String(input.matchType || 'prefix').trim();
  const pattern = String(input.pattern || '').trim();
  const reply = String(input.reply || '').trim();
  if (!name || name.length > 80) {
    throw new NotificationManagementError('指令名称必须为 1 至 80 个字符。', { status: 400, code: 'INVALID_CMCC_COMMAND_NAME' });
  }
  if (description.length > 160) {
    throw new NotificationManagementError('指令说明不能超过 160 个字符。', { status: 400, code: 'INVALID_CMCC_COMMAND_DESCRIPTION' });
  }
  if (!CMCC_COMMAND_MATCH_TYPES.includes(matchType)) {
    throw new NotificationManagementError('指令匹配方式无效。', { status: 400, code: 'INVALID_CMCC_COMMAND_MATCH_TYPE' });
  }
  if (!pattern || pattern.length > 160) {
    throw new NotificationManagementError('触发内容必须为 1 至 160 个字符。', { status: 400, code: 'INVALID_CMCC_COMMAND_PATTERN' });
  }
  if (matchType === 'regex') {
    try {
      new RegExp(pattern);
    } catch {
      throw new NotificationManagementError('正则表达式无法解析。', { status: 400, code: 'INVALID_CMCC_COMMAND_REGEX' });
    }
  }
  if (!reply || reply.length > 2048) {
    throw new NotificationManagementError('自动回复内容必须为 1 至 2048 个字符。', { status: 400, code: 'INVALID_CMCC_COMMAND_REPLY' });
  }
  return { name, description, matchType, pattern, reply, enabled: input.enabled !== false };
}

export function createNotificationManagementClient({
  serviceUrl,
  apiKey,
  fetchImpl = fetch,
  timeoutMs = 10_000,
} = {}) {
  const configured = Boolean(serviceUrl && apiKey);

  async function request(pathname, { method = 'GET', body = null, requestTimeoutMs = timeoutMs } = {}) {
    if (!configured) {
      throw new NotificationManagementError('通知服务管理连接尚未配置。', { status: 503, code: 'NOTIFICATION_NOT_CONFIGURED' });
    }
    const url = new URL(pathname, serviceUrl);
    const signedPath = `${url.pathname}${url.search}`;
    const serialized = body === null ? '' : JSON.stringify(body);
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), requestTimeoutMs);
    try {
      const response = await fetchImpl(url, {
        method,
        signal: controller.signal,
        headers: {
          Accept: 'application/json',
          ...(serialized ? { 'Content-Type': 'application/json' } : {}),
          ...issueServiceRequest({
            caller: 'admin-console',
            secret: apiKey,
            method,
            pathname: signedPath,
            body: serialized,
          }),
        },
        ...(serialized ? { body: serialized } : {}),
      });
      const data = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new NotificationManagementError(data.error || data.errmsg || `通知服务返回 HTTP ${response.status}`, {
          status: response.status,
          code: data.code || 'NOTIFICATION_UPSTREAM_ERROR',
          details: data.details || null,
        });
      }
      return data;
    } catch (error) {
      if (error instanceof NotificationManagementError) throw error;
      throw new NotificationManagementError(error?.name === 'AbortError' ? '通知服务请求超时。' : '无法连接通知服务。', {
        status: 502,
        code: error?.name === 'AbortError' ? 'NOTIFICATION_TIMEOUT' : 'NOTIFICATION_UNREACHABLE',
      });
    } finally {
      clearTimeout(timer);
    }
  }

  return {
    configured,
    center(method = 'GET', body = null) {
      return request(method === 'POST' ? '/management/center/action' : '/management/center', {
        method, body, requestTimeoutMs: method === 'POST' ? 30000 : timeoutMs,
      });
    },
    async getOverview() {
      if (!configured) return { configured: false, storageHealthy: null, retentionDays: null, wecom: {}, history: null };
      return request('/management/overview');
    },
    async listDeliveries(filters = {}) {
      if (!configured) return { items: [], page: 1, pageSize: 20, total: 0 };
      const query = new URLSearchParams();
      for (const key of ['status', 'caller', 'msgType', 'targetType']) {
        if (filters[key]) query.set(key, String(filters[key]));
      }
      query.set('page', String(boundedInteger(filters.page, 1, 1, 100000)));
      query.set('pageSize', String(boundedInteger(filters.pageSize, 20, 1, 100)));
      return request(`/management/deliveries?${query}`);
    },
    async getApiAccess() {
      if (!configured) {
        return {
          overview: { windowHours: 24, activeClients: 0, activeKeys: 0, totalRequests: 0, successRate: null, p95DurationMs: null },
          clients: [],
          requests: { items: [], page: 1, pageSize: 20, total: 0 },
          supportedScopes: ['notifications:send', 'notifications:app:send', 'notifications:enqueue', 'notifications:status:read', 'notifications:broadcast'],
          apiBasePath: '/api/notify',
          openApiPath: '/api/notify/openapi.json',
          legacyKeyConfigured: false,
          legacyKeyEnabled: false,
          settingsVersion: 0,
          configured: false,
        };
      }
      return request('/management/api-access');
    },
    async listApiRequests(filters = {}) {
      if (!configured) return { items: [], page: 1, pageSize: 20, total: 0 };
      const query = new URLSearchParams();
      for (const key of ['clientId', 'outcome', 'endpoint']) if (filters[key]) query.set(key, String(filters[key]));
      query.set('page', String(boundedInteger(filters.page, 1, 1, 100000)));
      query.set('pageSize', String(boundedInteger(filters.pageSize, 20, 1, 100)));
      return request(`/management/api-requests?${query}`);
    },
    async setLegacyKeyAccess(input, actor) {
      return request('/management/api-access/legacy-key', {
        method: 'PUT',
        body: { enabled: input.enabled, version: input.version, actor: actorName(actor) },
      });
    },
    async createApiClient(input, actor) {
      return request('/management/api-clients', {
        method: 'POST',
        body: { ...input, actor: actorName(actor) },
      });
    },
    async updateApiClient(id, input, actor) {
      const clientId = validateApiClientId(id);
      return request(`/management/api-clients/${encodeURIComponent(clientId)}`, {
        method: 'PUT',
        body: { ...input, actor: actorName(actor) },
      });
    },
    async rotateApiClient(id, overlapMinutes, actor) {
      const clientId = validateApiClientId(id);
      return request(`/management/api-clients/${encodeURIComponent(clientId)}/rotate`, {
        method: 'POST',
        body: { overlapMinutes: boundedInteger(overlapMinutes, 1440, 0, 10080), actor: actorName(actor) },
      });
    },
    async revokeApiClient(id, actor) {
      const clientId = validateApiClientId(id);
      return request(`/management/api-clients/${encodeURIComponent(clientId)}/revoke`, {
        method: 'POST',
        body: { actor: actorName(actor) },
      });
    },
    async deleteApiClient(id, actor) {
      const clientId = validateApiClientId(id);
      return request(`/management/api-clients/${encodeURIComponent(clientId)}`, {
        method: 'DELETE',
        body: { actor: actorName(actor) },
      });
    },
    async sendTest(input, actor) {
      return request('/management/test', { method: 'POST', body: { ...validateTestInput(input), actor: String(actor || '').slice(0, 128) } });
    },
    async getAppOverview(filters = {}) {
      if (!configured) return { userId: String(filters.userId || ''), total: 0, unread: 0, devices: { total: 0, pollOnly: 0, pushReady: 0, lastSeenAt: null }, registeredUsers: [], items: [] };
      const query = new URLSearchParams();
      if (filters.userId) query.set('userId', String(filters.userId));
      query.set('limit', String(boundedInteger(filters.limit, 10, 1, 50)));
      return request(`/management/app/overview?${query}`);
    },
    async sendAppTest(input, actor) {
      return request('/management/app/test', { method: 'POST', body: { ...validateAppTestInput(input), actor: String(actor || '').slice(0, 128) } });
    },
    async sendCmccTest(input, actor) {
      return request('/management/cmcc/test', { method: 'POST', body: { ...validateCmccTestInput(input), actor: String(actor || '').slice(0, 128) } });
    },
    async probeCmccChannel(actor) {
      return request('/management/cmcc/probe', { method: 'POST', body: { actor: String(actor || '').slice(0, 128) } });
    },
    async listCmccMessages(filters = {}) {
      if (!configured) return { items: [], page: 1, pageSize: 20, total: 0 };
      const query = new URLSearchParams();
      if (filters.mediaType) query.set('mediaType', String(filters.mediaType).toUpperCase());
      if (filters.replyStatus) query.set('replyStatus', String(filters.replyStatus));
      query.set('page', String(boundedInteger(filters.page, 1, 1, 100000)));
      query.set('pageSize', String(boundedInteger(filters.pageSize, 20, 1, 100)));
      return request(`/management/cmcc/messages?${query}`);
    },
    async sendCmccMedia(input, actor) {
      return request('/management/cmcc/media', {
        method: 'POST',
        body: { ...validateCmccMediaInput(input), actor: actorName(actor) },
        requestTimeoutMs: 90_000,
      });
    },
    async listCmccCommands() {
      if (!configured) return { items: [] };
      return request('/management/cmcc/commands');
    },
    async saveCmccCommand(key, input, actor) {
      const commandKey = validateCmccCommandKey(key);
      return request(`/management/cmcc/commands/${encodeURIComponent(commandKey)}`, {
        method: 'PUT',
        body: { ...validateCmccCommandInput(input), actor: actorName(actor) },
      });
    },
    async deleteCmccCommand(key) {
      const commandKey = validateCmccCommandKey(key);
      return request(`/management/cmcc/commands/${encodeURIComponent(commandKey)}`, { method: 'DELETE' });
    },
    async retryDelivery(id, actor) {
      const deliveryId = String(id || '').trim();
      if (!/^[A-Za-z0-9_-]{8,128}$/.test(deliveryId)) {
        throw new NotificationManagementError('发送记录标识无效。', { status: 400, code: 'INVALID_DELIVERY_ID' });
      }
      return request(`/management/deliveries/${encodeURIComponent(deliveryId)}/retry`, {
        method: 'POST',
        body: { actor: String(actor || '').slice(0, 128) },
      });
    },
    async listTemplates() {
      if (!configured) return { items: [] };
      return request('/management/templates');
    },
    async saveTemplate(input, actor) {
      const key = String(input?.key || '').trim();
      if (!/^[a-z0-9][a-z0-9._-]{1,79}$/i.test(key)) {
        throw new NotificationManagementError('模板标识格式无效。', { status: 400, code: 'INVALID_TEMPLATE_KEY' });
      }
      return request(`/management/templates/${encodeURIComponent(key)}`, {
        method: 'PUT', body: { ...input, actor: String(actor || '').slice(0, 128) },
      });
    },
    async deleteTemplate(key) {
      return request(`/management/templates/${encodeURIComponent(String(key || '').trim())}`, { method: 'DELETE' });
    },
    async listJobs(filters = {}) {
      if (!configured) return { items: [], page: 1, pageSize: 20, total: 0 };
      const query = new URLSearchParams();
      for (const key of ['status', 'caller']) if (filters[key]) query.set(key, String(filters[key]));
      query.set('page', String(boundedInteger(filters.page, 1, 1, 100000)));
      query.set('pageSize', String(boundedInteger(filters.pageSize, 20, 1, 100)));
      return request(`/management/jobs?${query}`);
    },
    async createJob(input, actor) {
      return request('/management/jobs', { method: 'POST', body: { ...input, actor: String(actor || '').slice(0, 128) } });
    },
    async cancelJob(id, actor) {
      return request(`/management/jobs/${encodeURIComponent(String(id || '').trim())}/cancel`, {
        method: 'POST', body: { actor: String(actor || '').slice(0, 128) },
      });
    },
    async getPreference(targetId) {
      return request(`/management/preferences/${encodeURIComponent(String(targetId || '').trim())}`);
    },
    async savePreference(targetId, input, actor) {
      return request(`/management/preferences/${encodeURIComponent(String(targetId || '').trim())}`, {
        method: 'PUT', body: { ...input, actor: String(actor || '').slice(0, 128) },
      });
    },
  };
}

export {
  validateAppTestInput,
  validateCmccCommandInput,
  validateCmccMediaInput,
  validateCmccTestInput,
  validateTestInput,
};
