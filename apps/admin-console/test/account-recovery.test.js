import test from 'node:test';
import assert from 'node:assert/strict';
import { once } from 'node:events';
import {
  AccountRecoveryError,
  accountRecoveryFailureMessage,
  issueAccountRecovery,
  issueLocalAccountRecovery,
} from '../src/account-recovery.js';
import { createApp } from '../src/app.js';
import { createPasswordHash } from '../src/auth.js';
import { createMemoryAuthStore, createMongoAuthStore } from '../src/auth-store.js';
import { loadConfig } from '../src/config.js';
import { createMemoryMongoClient } from './helpers/mongo-collection.js';

const TOTP_SECRET = 'JBSWY3DPEHPK3PXP';
const OLD_PASSWORD = 'recovery-test-old-password';
const NEW_PASSWORD = 'recovery-test-new-password';
const encryptionKey = (fill) => Buffer.alloc(32, fill).toString('base64url');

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

function configFor(passwordHash, authEncryptionKey) {
  return {
    ...loadConfig({ NODE_ENV: 'development' }),
    authDisabled: false,
    requireMfa: true,
    publicOrigin: 'https://admin.example.com',
    adminUsername: 'admin',
    adminPasswordHash: passwordHash,
    adminRole: 'super_admin',
    adminTotpSecret: TOTP_SECRET,
    authEncryptionKey,
    sessionSecret: 's'.repeat(32),
    metricsToken: 'm'.repeat(32),
    webauthnRpId: 'admin.example.com',
  };
}

function post(origin, path, body, extraHeaders = {}) {
  return fetch(`${origin}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Platform-Request': 'console', ...extraHeaders },
    body: JSON.stringify(body),
  });
}

test('a recovery grant resets the password, clears every factor and ends existing sessions', async () => {
  const passwordHash = await createPasswordHash(OLD_PASSWORD, Buffer.alloc(16, 3));
  const authStore = createMemoryAuthStore({
    encryptionKey: encryptionKey(4),
    bootstrap: { username: 'admin', passwordHash, role: 'super_admin', totpSecret: TOTP_SECRET },
  });
  const app = createApp({ config: configFor(passwordHash, encryptionKey(4)), authStore });

  assert.equal(await issueAccountRecovery(authStore, 'nobody'), null);
  // A grant is bound to the account version it was issued for.
  const stale = await issueAccountRecovery(authStore, 'admin');
  await authStore.setPasswordHash('admin', passwordHash);
  const account = await authStore.findAccount('admin');
  const cookie = `my_platform_session=${app.locals.sessionRegistry.issue({
    username: 'admin', accountId: account.id, authVersion: account.authVersion, role: 'super_admin', ttlHours: 1,
  })}`;
  const grant = await issueAccountRecovery(authStore, 'admin');
  assert.equal(grant.username, 'admin');
  assert.ok(Date.parse(grant.expiresAt) > Date.now());

  await withServer(app, async (origin) => {
    const authenticated = () => fetch(`${origin}/api/auth/status`, { headers: { Cookie: cookie } })
      .then((response) => response.json()).then((body) => body.authenticated);
    const recover = (recoveryToken, newPassword) => post(origin, '/api/auth/recovery', { recoveryToken, newPassword });
    assert.equal(await authenticated(), true);

    for (const token of [stale.recoveryToken, 'not-a-recovery-token']) {
      const refused = await recover(token, NEW_PASSWORD);
      assert.equal(refused.status, 400);
      assert.equal((await refused.json()).code, 'ACCOUNT_RECOVERY_INVALID');
    }
    // A rejected password does not burn the grant.
    const tooShort = await recover(grant.recoveryToken, 'short');
    assert.equal(tooShort.status, 400);
    assert.equal((await tooShort.json()).code, 'INVALID_PASSWORD');

    const recovered = await recover(grant.recoveryToken, NEW_PASSWORD);
    assert.equal(recovered.status, 200);
    assert.deepEqual(await recovered.json(), { recovered: true, username: 'admin', mfaEnrollmentRequired: true });
    assert.equal((await recover(grant.recoveryToken, NEW_PASSWORD)).status, 400);

    assert.equal(await authenticated(), false);
    assert.equal((await post(origin, '/api/auth/login', { username: 'admin', password: OLD_PASSWORD })).status, 401);
    // The old TOTP secret is gone, so the new password leads to enrollment rather than to a code prompt.
    const login = await post(origin, '/api/auth/login', { username: 'admin', password: NEW_PASSWORD });
    assert.equal(login.status, 202);
    assert.equal((await login.json()).code, 'MFA_ENROLLMENT_REQUIRED');
  });

  const recoveredAccount = await authStore.findAccount('admin');
  assert.equal(recoveredAccount.totpEnabled, false);
  assert.equal(recoveredAccount.recoveryCodesRemaining, 0);
  assert.equal(recoveredAccount.passkeyCount, 0);
});

test('the local recovery command lets an administrator back in after the encryption key was lost', async (t) => {
  const passwordHash = await createPasswordHash(OLD_PASSWORD, Buffer.alloc(16, 3));
  const client = createMemoryMongoClient();
  const bootstrap = { username: 'admin', passwordHash, role: 'super_admin', totpSecret: TOTP_SECRET };
  // The account and its TOTP secret were written under one key; the deployment now runs with another,
  // so no code can be verified and nobody is left who could issue a grant from the console.
  await createMongoAuthStore({ client, encryptionKey: encryptionKey(4), bootstrap });
  const config = configFor(passwordHash, encryptionKey(5));
  const log = t.mock.method(console, 'error', () => {});

  await assert.rejects(issueLocalAccountRecovery({ config, client, username: 'nobody' }), { code: 'ACCOUNT_NOT_FOUND' });
  const grant = await issueLocalAccountRecovery({ config, client, username: 'admin' });
  assert.equal(grant.link, `https://admin.example.com/console#recover=${grant.recoveryToken}`);
  const audit = await client.collection('operations_audit').find().toArray();
  assert.equal(audit.length, 1);
  assert.deepEqual(
    { actor: audit[0].actor, action: audit[0].action, targetId: audit[0].targetId, details: audit[0].details },
    { actor: 'local-operator', action: 'security.account_recovery_issued', targetId: 'admin', details: { method: 'local-command' } },
  );

  const authStore = await createMongoAuthStore({ client, encryptionKey: config.authEncryptionKey, bootstrap });
  assert.ok(log.mock.calls.every((call) => JSON.parse(call.arguments[0]).logType === 'auth_totp_secret_unreadable'));
  log.mock.restore();

  await withServer(createApp({ config, authStore }), async (origin) => {
    const recovered = await post(origin, '/api/auth/recovery', { recoveryToken: grant.recoveryToken, newPassword: NEW_PASSWORD });
    assert.equal(recovered.status, 200);
    const login = await post(origin, '/api/auth/login', { username: 'admin', password: NEW_PASSWORD });
    assert.equal(login.status, 202);
    assert.equal((await login.json()).code, 'MFA_ENROLLMENT_REQUIRED');
  });
  assert.equal((await authStore.findAccount('admin')).totpEnabled, false);
});

test('recovery failures name their cause without echoing arbitrary error text', () => {
  assert.match(accountRecoveryFailureMessage(new AccountRecoveryError('RECOVERY_REQUIRES_TERMINAL')), /交互终端/);
  assert.match(accountRecoveryFailureMessage(new AccountRecoveryError('MONGODB_REQUIRED')), /PLATFORM_MONGODB_URI/);
  assert.match(accountRecoveryFailureMessage(new AccountRecoveryError('ACCOUNT_NOT_FOUND')), /不存在或已停用/);
  assert.match(
    accountRecoveryFailureMessage(new Error('管理门户鉴权配置不完整：PLATFORM_SESSION_SECRET')),
    /PLATFORM_SESSION_SECRET/,
  );
  const opaque = accountRecoveryFailureMessage(Object.assign(
    new Error('connect ECONNREFUSED mongodb://platform_app:secret@mongodb:27017'),
    { name: 'MongoServerSelectionError' },
  ));
  assert.match(opaque, /MongoServerSelectionError/);
  assert.doesNotMatch(opaque, /secret|mongodb:\/\//);
});
