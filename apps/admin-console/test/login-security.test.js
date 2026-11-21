import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { once } from 'node:events';
import { createApp } from '../src/app.js';
import { createPasswordHash, createSessionRegistry } from '../src/auth.js';
import { createMemoryAuthStore, createMongoAuthStore } from '../src/auth-store.js';
import { loadConfig } from '../src/config.js';
import { createMemoryMongoClient } from './helpers/mongo-collection.js';
import { createTestDevice } from './helpers/native-device.js';

async function withServer(app, callback) {
  const server = app.listen(0, '127.0.0.1');
  await once(server, 'listening');
  try {
    await callback(`http://127.0.0.1:${server.address().port}`);
  } finally {
    server.closeIdleConnections?.();
    server.closeAllConnections?.();
    await new Promise((resolve, reject) => server.close((error) => error ? reject(error) : resolve()));
  }
}

function totp(secret, now = Date.now()) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const bits = [...secret].map((character) => alphabet.indexOf(character).toString(2).padStart(5, '0')).join('');
  const key = Buffer.from(Array.from({ length: Math.floor(bits.length / 8) }, (_, index) => Number.parseInt(bits.slice(index * 8, index * 8 + 8), 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(now / 1000 / 30)));
  const digest = crypto.createHmac('sha1', key).update(counter).digest();
  const offset = digest.at(-1) & 0x0f;
  return ((digest.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).toString().padStart(6, '0');
}

function legacyPasswordHash(password) {
  const salt = Buffer.alloc(16, 6);
  const hash = crypto.scryptSync(password, salt, 64, { N: 2 ** 14, r: 8, p: 1 });
  return `scrypt$${salt.toString('base64url')}$${hash.toString('base64url')}`;
}

test('production login enforces HTTPS, mandatory MFA enrollment, and host-only secure cookies', async (t) => {
  const password = 'security-test-password';
  const passwordHash = await createPasswordHash(password, Buffer.alloc(16, 8));
  const encryptionKey = Buffer.alloc(32, 9).toString('base64url');
  const authStore = createMemoryAuthStore({
    encryptionKey,
    bootstrap: { username: 'admin', passwordHash, role: 'super_admin' },
  });
  const config = {
    ...loadConfig({ NODE_ENV: 'development' }),
    isProduction: true,
    authDisabled: false,
    requireMfa: true,
    trustProxy: 1,
    publicOrigin: 'https://admin.example.com',
    adminUsername: 'admin',
    adminPasswordHash: passwordHash,
    adminRole: 'super_admin',
    authEncryptionKey: encryptionKey,
    sessionSecret: 's'.repeat(32),
    metricsToken: 'm'.repeat(32),
    webauthnRpName: 'MY Platform',
    webauthnRpId: 'admin.example.com',
  };
  const app = createApp({ config, authStore });

  await withServer(app, async (origin) => {
    const internalReadiness = await fetch(`${origin}/api/readyz`);
    assert.equal(internalReadiness.status, 200);

    const insecureApi = await fetch(`${origin}/api/auth/status`);
    assert.equal(insecureApi.status, 400);
    assert.equal((await insecureApi.json()).code, 'HTTPS_REQUIRED');

    const redirect = await fetch(`${origin}/console`, { redirect: 'manual' });
    assert.equal(redirect.status, 308);
    assert.equal(redirect.headers.get('location'), 'https://admin.example.com/console');

    const headers = {
      'Content-Type': 'application/json',
      'X-Platform-Request': 'console',
      'X-Forwarded-Proto': 'https',
    };
    const log = t.mock.method(console, 'error', () => {});
    try {
      const malformed = await fetch(`${origin}/api/auth/login`, {
        method: 'POST', headers, body: '{"password":"test-secret-must-not-be-logged",',
      });
      assert.equal(malformed.status, 400);
      assert.equal((await malformed.json()).code, 'INVALID_REQUEST_BODY');
      const oversized = await fetch(`${origin}/api/auth/login`, {
        method: 'POST', headers, body: JSON.stringify({ password: 'x'.repeat(129 * 1024) }),
      });
      assert.equal(oversized.status, 413);
      assert.equal(log.mock.callCount(), 0);
    } finally { log.mock.restore(); }
    const first = await fetch(`${origin}/api/auth/login`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ username: 'admin', password }),
    });
    assert.equal(first.status, 202);
    const { enrollment, challengeId } = (await first.json()).details;
    assert.match(enrollment.qrDataUrl, /^data:image\/png;base64,/);

    const confirmed = await fetch(`${origin}/api/auth/login/complete`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ challengeId, enrollmentCode: totp(enrollment.secret) }),
    });
    assert.equal(confirmed.status, 200);
    const session = await confirmed.json();
    assert.equal(session.user.mfaCompliant, true);
    assert.equal(session.recoveryCodes.length, 10);
    assert.equal(session.session.idleTimeoutMinutes, 30);
    const setCookie = confirmed.headers.get('set-cookie');
    assert.match(setCookie, /^__Host-my_platform_session=/);
    assert.match(setCookie, /HttpOnly/i);
    assert.match(setCookie, /Secure/i);
    assert.match(setCookie, /SameSite=Strict/i);

    const cookie = setCookie.split(';', 1)[0];
    const status = await fetch(`${origin}/api/auth/status`, {
      headers: { Cookie: cookie, 'X-Forwarded-Proto': 'https' },
    });
    assert.equal(status.status, 200);
    assert.equal(status.headers.get('cache-control'), 'no-store');
    const statusBody = await status.json();
    assert.equal(statusBody.authenticated, true);
    assert.equal(statusBody.mfaRequired, true);

    const unboundAndroid = await fetch(`${origin}/api/auth/login`, {
      method: 'POST',
      headers: { ...headers, 'User-Agent': 'MY-Control-Android/1.0.0' },
      body: JSON.stringify({ username: 'admin', password }),
    });
    assert.equal(unboundAndroid.status, 403);
    const device = createTestDevice(config.publicOrigin);
    const deviceRegistration = await device.registration(origin, headers);
    const androidFirst = await device.request(origin, '/api/auth/login', {
      headers, body: { username: 'admin', password, deviceRegistration },
    });
    assert.equal(androidFirst.status, 202);
    const androidChallenge = (await androidFirst.json()).details;
    const androidLogin = await device.request(origin, '/api/auth/login/complete', {
      headers, body: { challengeId: androidChallenge.challengeId, recoveryCode: session.recoveryCodes[0], deviceRegistration },
    });
    assert.equal(androidLogin.status, 200);
    const androidSession = await androidLogin.json();
    assert.equal(androidSession.session.idleTimeoutMinutes, 1440);
    assert.match(androidLogin.headers.get('set-cookie'), /Max-Age=900/i);
    assert.equal(androidSession.session.deviceBound, true);
    assert.equal(androidSession.session.deviceIntegrity, 'unverified');
    const nativeCookie = androidLogin.headers.get('set-cookie').split(';', 1)[0];
    const copied = await fetch(`${origin}/api/auth/status`, { headers: { ...headers, Cookie: nativeCookie } });
    assert.equal(copied.status, 403);
    const owned = await device.request(origin, '/api/auth/status', { method: 'GET', headers, cookie: nativeCookie });
    assert.equal((await owned.json()).authenticated, true);
    const wrongDevice = await createTestDevice(config.publicOrigin).request(origin, '/api/auth/status', { method: 'GET', headers, cookie: nativeCookie });
    assert.equal(wrongDevice.status, 403);
    const refreshed = await device.request(origin, '/api/auth/native/refresh', { headers, body: { refreshToken: androidSession.session.refreshToken } });
    assert.equal(refreshed.status, 200);
    const renewed = await refreshed.json();
    assert.notEqual(renewed.session.refreshToken, androidSession.session.refreshToken);
    const refreshedCookie = refreshed.headers.get('set-cookie').split(';', 1)[0];
    const reusedRefresh = await device.request(origin, '/api/auth/native/refresh', { headers, body: { refreshToken: androidSession.session.refreshToken } });
    assert.equal(reusedRefresh.status, 401);
    const revokedNative = await device.request(origin, '/api/auth/status', { method: 'GET', headers, cookie: refreshedCookie });
    assert.equal((await revokedNative.json()).authenticated, false);

    const reauthenticated = await fetch(`${origin}/api/auth/reauth`, {
      method: 'POST', headers: { ...headers, Cookie: cookie },
      body: JSON.stringify({ password, recoveryCode: session.recoveryCodes[1] }),
    });
    assert.equal(reauthenticated.status, 200);
    const reusedElevation = await fetch(`${origin}/api/auth/reauth`, {
      method: 'POST', headers: { ...headers, Cookie: cookie }, body: '{}',
    });
    assert.equal(reusedElevation.status, 403);
    assert.equal((await reusedElevation.json()).code, 'REAUTHENTICATION_FAILED');

    const changed = await fetch(`${origin}/api/security/password`, {
      method: 'POST',
      headers: { ...headers, Cookie: cookie },
      body: JSON.stringify({
        password,
        totp: totp(enrollment.secret, Date.now() + 30_000),
        newPassword: 'replacement-security-password',
      }),
    });
    assert.equal(changed.status, 200);
    assert.equal((await changed.json()).currentSessionRevoked, true);
    const revokedStatus = await fetch(`${origin}/api/auth/status`, {
      headers: { Cookie: cookie, 'X-Forwarded-Proto': 'https' },
    });
    assert.equal((await revokedStatus.json()).authenticated, false);
  });
});

test('mandatory MFA enrollment does not fail when a legacy short password cannot be rehashed', async () => {
  const password = 'short-pass';
  const passwordHash = legacyPasswordHash(password);
  const encryptionKey = Buffer.alloc(32, 10).toString('base64url');
  const authStore = createMemoryAuthStore({
    encryptionKey,
    bootstrap: { username: 'admin', passwordHash, role: 'super_admin' },
  });
  const config = {
    ...loadConfig({ NODE_ENV: 'development' }),
    isProduction: true,
    authDisabled: false,
    requireMfa: true,
    trustProxy: 1,
    publicOrigin: 'https://admin.example.com',
    adminUsername: 'admin',
    adminPasswordHash: passwordHash,
    adminRole: 'super_admin',
    authEncryptionKey: encryptionKey,
    sessionSecret: 's'.repeat(32),
    metricsToken: 'm'.repeat(32),
    webauthnRpName: 'MY Platform',
    webauthnRpId: 'admin.example.com',
  };
  const app = createApp({ config, authStore });

  await withServer(app, async (origin) => {
    const headers = {
      'Content-Type': 'application/json',
      'X-Platform-Request': 'console',
      'X-Forwarded-Proto': 'https',
    };
    const first = await fetch(`${origin}/api/auth/login`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ username: 'admin', password }),
    });
    assert.equal(first.status, 202);
    const { enrollment, challengeId } = (await first.json()).details;

    const confirmed = await fetch(`${origin}/api/auth/login/complete`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ challengeId, enrollmentCode: totp(enrollment.secret) }),
    });
    assert.equal(confirmed.status, 200);
    const session = await confirmed.json();
    assert.equal(session.authenticated, true);
    assert.equal(session.user.totpEnabled, true);
    assert.equal((await authStore.findAccount('admin')).passwordHash, passwordHash);
  });
});

test('a TOTP secret the configured key cannot read fails closed at login and at step-up', async (t) => {
  const password = 'security-test-password';
  const passwordHash = await createPasswordHash(password, Buffer.alloc(16, 8));
  const secret = 'JBSWY3DPEHPK3PXP';
  const originalKey = Buffer.alloc(32, 9).toString('base64url');
  const replacedKey = Buffer.alloc(32, 10).toString('base64url');
  const client = createMemoryMongoClient();
  const bootstrap = { username: 'admin', passwordHash, role: 'super_admin', totpSecret: secret };
  const original = await createMongoAuthStore({ client, encryptionKey: originalKey, bootstrap });
  // The same data opened after PLATFORM_AUTH_ENCRYPTION_KEY was replaced in place.
  const log = t.mock.method(console, 'error', () => {});
  const replaced = await createMongoAuthStore({ client, encryptionKey: replacedKey, bootstrap });
  log.mock.restore();

  const sessionRegistry = createSessionRegistry({ secret: 's'.repeat(32) });
  const appFor = (authStore, authEncryptionKey) => createApp({
    authStore,
    sessionRegistry,
    config: {
      ...loadConfig({ NODE_ENV: 'development' }),
      authDisabled: false,
      requireMfa: true,
      publicOrigin: 'http://127.0.0.1',
      adminUsername: 'admin',
      adminPasswordHash: passwordHash,
      authEncryptionKey,
      sessionSecret: 's'.repeat(32),
      metricsToken: 'm'.repeat(32),
      webauthnRpId: '127.0.0.1',
    },
  });
  const headers = { 'Content-Type': 'application/json', 'X-Platform-Request': 'console' };
  const login = async (origin, code) => {
    const first = await fetch(`${origin}/api/auth/login`, {
      method: 'POST', headers, body: JSON.stringify({ username: 'admin', password }),
    });
    assert.equal(first.status, 202);
    const { challengeId } = (await first.json()).details;
    return fetch(`${origin}/api/auth/login/complete`, {
      method: 'POST', headers, body: JSON.stringify({ challengeId, totp: code }),
    });
  };

  let cookie;
  await withServer(appFor(original, originalKey), async (origin) => {
    const accepted = await login(origin, totp(secret));
    assert.equal(accepted.status, 200);
    cookie = accepted.headers.get('set-cookie').split(';', 1)[0];
  });

  await withServer(appFor(replaced, replacedKey), async (origin) => {
    for (const code of [totp(secret, Date.now() + 30_000), '']) {
      const refused = await login(origin, code);
      assert.equal(refused.status, 401);
      assert.equal((await refused.json()).code, 'INVALID_CREDENTIALS');
      assert.equal(refused.headers.get('set-cookie'), null);
    }
    // A session opened before the key changed must not be able to step up with the password alone.
    const stepUp = await fetch(`${origin}/api/auth/reauth`, {
      method: 'POST',
      headers: { ...headers, Cookie: cookie },
      body: JSON.stringify({ password, totp: totp(secret, Date.now() + 30_000) }),
    });
    assert.equal(stepUp.status, 403);
    assert.equal((await stepUp.json()).code, 'REAUTHENTICATION_FAILED');
  });
});
