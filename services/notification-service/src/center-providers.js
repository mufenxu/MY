const crypto = require('node:crypto');
const dns = require('node:dns/promises');
const https = require('node:https');
const ipaddr = require('ipaddr.js');
const nodemailer = require('nodemailer');

async function publicAddress(host) {
  const addresses = await dns.lookup(host, { all: true });
  if (!addresses.length || addresses.some(({ address }) => {
    const ip = ipaddr.process(address);
    return ip.range() !== 'unicast' || (ip.kind() === 'ipv6' && !ip.match(ipaddr.parse('2000::'), 3));
  })) throw new Error('仅支持公网地址');
  return addresses[0];
}

async function email(settings, to, subject, text) {
  const { host, port, user, password } = settings;
  if (!host || !user || !password || !to) throw new Error('邮件配置不完整');
  const target = await publicAddress(host);
  const client = nodemailer.createTransport({
    host: target.address, port, secure: port === 465, requireTLS: true,
    tls: { servername: host }, auth: { user, pass: password },
    connectionTimeout: 6000, greetingTimeout: 6000, socketTimeout: 10000,
    disableFileAccess: true, disableUrlAccess: true,
  });
  const result = await client.sendMail({ from: user, to, subject, text });
  if (!result.accepted.length) throw new Error('邮件未受理');
}

async function webhook(endpoint, payload) {
  const url = new URL(endpoint);
  if (url.protocol !== 'https:' || url.port || url.username || url.password) throw new Error('回调地址无效');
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
  return { async send({ token, priority }) {
    const settings = await store.center.settings();
    const account = settings.channels.app?.account;
    if (!account) throw new Error('FCM 未配置');
    const now = Math.floor(Date.now() / 1000);
    if (cache?.version !== settings.version || cache.expires <= now + 90) {
      const audience = 'https://oauth2.googleapis.com/token';
      const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
      const data = encode({ alg: 'RS256', typ: 'JWT' }) + '.' + encode({
        iss: account.client_email, aud: audience, iat: now, exp: now + 3600,
        scope: 'https://www.googleapis.com/auth/firebase.messaging',
      });
      const assertion = data + '.' + crypto.sign('RSA-SHA256', Buffer.from(data), account.private_key).toString('base64url');
      const auth = await post(audience, { body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }) });
      cache = { version: settings.version, expires: now + auth.expires_in, access: auth.access_token };
    }
    await post('https://fcm.googleapis.com/v1/projects/' + encodeURIComponent(account.project_id) + '/messages:send', {
      headers: { Authorization: 'Bearer ' + cache.access, 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: { token, data: { type: 'inbox' }, android: {
        priority: ['critical', 'high'].includes(priority) ? 'HIGH' : 'NORMAL', collapse_key: 'inbox', ttl: '3600s',
      } } }),
    });
  } };
}

module.exports = { email, webhook, createFcmProvider };
