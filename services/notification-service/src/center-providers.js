const crypto = require('node:crypto');
const dns = require('node:dns/promises');
const https = require('node:https');
const tls = require('node:tls');
const ipaddr = require('ipaddr.js');
const nodemailer = require('nodemailer');
const { renderNotificationEmail } = require('../../../packages/notification-email');

async function publicAddress(host) {
  const addresses = await dns.lookup(host, { all: true });
  if (!addresses.length || addresses.some(({ address }) => {
    const ip = ipaddr.process(address);
    return ip.range() !== 'unicast' || (ip.kind() === 'ipv6' && !ip.match(ipaddr.parse('2000::'), 3));
  })) throw new RangeError('仅支持公网地址');
  return addresses[0];
}

async function smtpClient(settings) {
  const { host, port, user, password } = settings;
  if (!host || !user || !password) throw new Error('邮件配置不完整');
  const target = await publicAddress(host);
  return nodemailer.createTransport({
    host: target.address, port, secure: port === 465, requireTLS: true,
    tls: { servername: host }, auth: { user, pass: password },
    connectionTimeout: 6000, greetingTimeout: 6000, socketTimeout: 10000,
    disableFileAccess: true, disableUrlAccess: true,
  });
}

async function email(settings, to, input, categoryInfo) {
  if (!to) throw new Error('未绑定邮箱');
  const client = await smtpClient(settings);
  const from = settings.fromName ? { name: settings.fromName, address: settings.user } : settings.user;
  const result = await client.sendMail({ from, to, ...renderNotificationEmail(input, categoryInfo) });
  if (!result.accepted.length) throw new Error('邮件未受理');
}

function webhookUrl(endpoint) {
  const url = new URL(endpoint);
  if (url.protocol !== 'https:' || url.port || url.username || url.password) throw new Error('回调地址无效');
  return url;
}

async function webhook(endpoint, payload) {
  const url = webhookUrl(endpoint);
  const { address } = await publicAddress(url.hostname);
  await new Promise((resolve, reject) => {
    const req = https.request({ hostname: address, servername: url.hostname, path: url.pathname + url.search,
      agent: false, method: 'POST', signal: AbortSignal.timeout(8000),
      headers: { Host: url.hostname, 'Content-Type': 'application/json' } }, (res) => {
      res.resume();
      if (res.statusCode >= 200 && res.statusCode < 300) resolve();
      else reject(new Error('回调未受理'));
    });
    req.on('error', reject);
    req.end(JSON.stringify(payload));
  });
}

function createFcmProvider(store) {
  let cache;
  async function post(url, options) {
    const response = await fetch(url, { ...options, method: 'POST', redirect: 'error', signal: AbortSignal.timeout(8000) });
    if (!response.ok) throw new Error('FCM 请求失败');
    return response.json();
  }
  async function authorize(settings, refresh = false) {
    const account = settings.channels.app?.account;
    if (!account) throw new Error('FCM 未配置');
    const now = Math.floor(Date.now() / 1000);
    if (refresh || cache?.version !== settings.version || cache.expires <= now + 90) {
      const audience = 'https://oauth2.googleapis.com/token';
      const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
      const data = encode({ alg: 'RS256', typ: 'JWT' }) + '.' + encode({
        iss: account.client_email, aud: audience, iat: now, exp: now + 3600,
        scope: 'https://www.googleapis.com/auth/firebase.messaging',
      });
      const assertion = data + '.' + crypto.sign('RSA-SHA256', Buffer.from(data), account.private_key).toString('base64url');
      const auth = await post(audience, { body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }) });
      if (!auth.access_token) throw new Error('FCM 认证失败');
      cache = { version: settings.version, expires: now + auth.expires_in, access: auth.access_token };
    }
    return { account, access: cache.access };
  }
  return { async verify(settings) { await authorize(settings, true); }, async send({ token, priority }) {
    const { account, access } = await authorize(await store.center.settings());
    await post('https://fcm.googleapis.com/v1/projects/' + encodeURIComponent(account.project_id) + '/messages:send', {
      headers: { Authorization: 'Bearer ' + access, 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: { token, data: { type: 'inbox' }, android: {
        priority: ['critical', 'high'].includes(priority) ? 'HIGH' : 'NORMAL', collapse_key: 'inbox', ttl: '3600s',
      } } }),
    });
  } };
}

// 仅完成 TLS 握手，不访问回调路径，也不提交消息。
async function checkTls(host) {
  const { address } = await publicAddress(host);
  await new Promise((resolve, reject) => {
    const socket = tls.connect({ host: address, port: 443, servername: host, rejectUnauthorized: true });
    socket.setTimeout(8000, () => socket.destroy(new Error('连接超时')));
    socket.once('error', reject);
    socket.once('secureConnect', () => { socket.destroy(); resolve(); });
  });
}

module.exports = { email, webhook, createFcmProvider, smtpClient, webhookUrl, checkTls };
