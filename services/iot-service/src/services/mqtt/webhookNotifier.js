const { issueServiceRequest } = require('@my-platform/platform-auth');
const http = require('http');
const https = require('https');

function createDevicePresencePayload(type, device, thresholdMs) {
  return {
    event: type === 'online' ? 'device_online' : 'device_offline',
    title: type === 'online' ? '🚨 物联网设备恢复上线' : '🚨 物联网设备失联告警',
    message: type === 'online'
      ? `设备【${device.name}】(ID: ${device.id}) 已恢复连接，重新开始上报传感器数据。`
      : `设备【${device.name}】(ID: ${device.id}) 已超过 ${thresholdMs / 1000} 秒未收到任何消息，已被判定为离线。`,
    timestamp: Date.now(),
    deviceId: device.id,
    deviceName: device.name
  };
}

function postJson(webhookUrl, payload, timeout = 5000) {
  const url = new URL(webhookUrl);
  const httpLib = url.protocol === 'https:' ? https : http;
  const postData = JSON.stringify(payload);
  const options = {
    hostname: url.hostname,
    port: url.port || (url.protocol === 'https:' ? 443 : 80),
    path: url.pathname + url.search,
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Content-Length': Buffer.byteLength(postData)
    },
    timeout
  };

  return new Promise((resolve, reject) => {
    const req = httpLib.request(options, (res) => {
      res.resume();
      res.once('end', () => resolve(res.statusCode));
    });

    req.once('timeout', () => {
      const error = new Error(`Webhook request timed out after ${timeout}ms`);
      error.code = 'ETIMEDOUT';
      req.destroy(error);
    });
    req.once('error', reject);
    req.write(postData);
    req.end();
  });
}

async function sendCenterEvent(category, title, content, eventId) {
  const { NOTIFICATION_SERVICE_URL: origin, NOTIFY_API_KEY: secret } = process.env;
  if (!origin || !secret) return false;
  const body = JSON.stringify({ category, title, eventId, msg_type: 'text', data: { content } });
  const pathname = '/notify';
  try {
    const response = await fetch(new URL(pathname, origin), {
      method: 'POST', body, signal: AbortSignal.timeout(8000), redirect: 'error',
      headers: { 'Content-Type': 'application/json', ...issueServiceRequest({ caller: 'iot-service', secret, method: 'POST', pathname, body }) },
    });
    if (!response.ok) throw new Error('HTTP ' + response.status);
    return (await response.json()).managed === true;
  } catch {
    console.warn('物联网通知提交失败。');
    return false;
  }
}

async function sendDevicePresenceWebhook(config, type, device) {
  const payload = createDevicePresencePayload(type, device, config.api.deviceOnlineThreshold);
  if (await sendCenterEvent('iot.' + type, payload.title, payload.message, [type, device.id, payload.timestamp].join('-'))) return;
  if (!config.api.webhookEnabled || !config.api.webhookUrl) return;

  try {
    await postJson(config.api.webhookUrl, payload);
  } catch (error) {
    console.error('Webhook notification failed:', error.message);
  }
}

module.exports = {
  createDevicePresencePayload,
  postJson,
  sendCenterEvent,
  sendDevicePresenceWebhook
};
