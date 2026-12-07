import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { createMemoryAuthStore, createMongoAuthStore } from '../src/auth-store.js';
import { createMemoryMongoClient } from './helpers/mongo-collection.js';

const TOTP_SECRET = 'JBSWY3DPEHPK3PXP';
const encryptionKey = (fill) => Buffer.alloc(32, fill).toString('base64url');

function totp(secret, now) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const bits = [...secret].map((character) => alphabet.indexOf(character).toString(2).padStart(5, '0')).join('');
  const key = Buffer.from(Array.from({ length: Math.floor(bits.length / 8) }, (_, index) => Number.parseInt(bits.slice(index * 8, index * 8 + 8), 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(now / 1000 / 30)));
  const digest = crypto.createHmac('sha1', key).update(counter).digest();
  const offset = digest.at(-1) & 0x0f;
  return ((digest.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).toString().padStart(6, '0');
}

function createStore(now) {
  return createMemoryAuthStore({
    now: () => now.value,
    encryptionKey: Buffer.alloc(32, 5).toString('base64url'),
    bootstrap: {
      username: 'admin',
      passwordHash: 'test-password-hash',
      role: 'super_admin',
      totpSecret: 'JBSWY3DPEHPK3PXP',
    },
  });
}

function createMongoStore(client, key, now = () => Date.now()) {
  return createMongoAuthStore({
    client,
    now,
    encryptionKey: key,
    bootstrap: { username: 'admin', passwordHash: 'test-password-hash', role: 'super_admin', totpSecret: TOTP_SECRET },
  });
}

test('TOTP values and recovery codes are replay protected', async () => {
  const now = { value: Date.UTC(2026, 6, 21, 12, 0, 0) };
  const store = createStore(now);
  const current = totp('JBSWY3DPEHPK3PXP', now.value);
  assert.deepEqual(await store.consumeSecondFactor('admin', { totp: current }), { valid: true, method: 'totp' });
  assert.deepEqual(await store.consumeSecondFactor('admin', { totp: current }), { valid: false, method: 'invalid' });

  const enrollment = await store.beginTotpEnrollment('admin');
  assert.match(enrollment.qrDataUrl, /^data:image\/png;base64,/);
  const result = await store.confirmTotpEnrollment('admin', totp(enrollment.secret, now.value));
  assert.equal(result.recoveryCodes.length, 10);
  const recoveryCode = result.recoveryCodes[0];
  assert.deepEqual(await store.consumeSecondFactor('admin', { recoveryCode }), { valid: true, method: 'recovery_code' });
  assert.deepEqual(await store.consumeSecondFactor('admin', { recoveryCode }), { valid: false, method: 'invalid' });
});

test('account management preserves a final active super administrator', async () => {
  const store = createStore({ value: Date.now() });
  await store.createAccount({ username: 'operator', passwordHash: 'hash', role: 'operator' });
  await assert.rejects(store.updateAccount('admin', { active: false }), /LAST_SUPER_ADMIN/);
  await store.createAccount({ username: 'backup-admin', passwordHash: 'hash', role: 'super_admin' });
  assert.equal((await store.updateAccount('admin', { active: false })).active, false);
});

test('authentication challenges and new-IP detection are one-time and privacy keyed', async () => {
  const store = createStore({ value: Date.now() });
  const challengeId = await store.saveChallenge({ kind: 'passkey_authentication', username: 'admin', challenge: 'abc' });
  assert.equal(await store.consumeChallenge(challengeId, 'passkey_authentication', 'admin'), 'abc');
  assert.equal(await store.consumeChallenge(challengeId, 'passkey_authentication', 'admin'), null);
  assert.equal((await store.rememberLoginIp('admin', '203.0.113.10')).newIp, true);
  assert.equal((await store.rememberLoginIp('admin', '203.0.113.10')).newIp, false);
});

test('a missing or unreadable TOTP secret never satisfies the second factor', async (t) => {
  const now = { value: Date.UTC(2026, 6, 21, 12, 0, 0) };
  const code = totp(TOTP_SECRET, now.value);

  const memory = createStore(now);
  await memory.disableTotp('admin');
  assert.deepEqual(await memory.consumeSecondFactor('admin', { totp: code }), { valid: false, method: 'none' });
  assert.deepEqual(await memory.consumeSecondFactor('nobody', { totp: code }), { valid: false, method: 'none' });

  // One database read with two keys: what an in-place replacement of PLATFORM_AUTH_ENCRYPTION_KEY,
  // or a restore onto a host with a regenerated .env, leaves behind.
  const client = createMemoryMongoClient();
  const log = t.mock.method(console, 'error', () => {});
  const original = await createMongoStore(client, encryptionKey(5), () => now.value);
  assert.equal(log.mock.callCount(), 0);
  const replaced = await createMongoStore(client, encryptionKey(6), () => now.value);
  assert.equal(log.mock.callCount(), 1);
  const warning = JSON.parse(log.mock.calls[0].arguments[0]);
  assert.equal(warning.logType, 'auth_totp_secret_unreadable');
  assert.deepEqual(warning.accounts, ['admin']);

  const account = await replaced.findAccount('admin');
  assert.equal(account.totpEnabled, true);
  assert.equal(account.totpSecret, '');
  assert.deepEqual(await replaced.consumeSecondFactor('admin', { totp: code }), { valid: false, method: 'none' });
  assert.deepEqual(await replaced.consumeSecondFactor('admin', { totp: '' }), { valid: false, method: 'none' });
  // The rejected attempts consumed nothing: the original key still accepts the same code once.
  assert.deepEqual(await original.consumeSecondFactor('admin', { totp: code }), { valid: true, method: 'totp' });
  assert.deepEqual(await original.consumeSecondFactor('admin', { totp: code }), { valid: false, method: 'invalid' });
});

test('the Mongo-backed store claims each device proof once, even over leftover duplicates', async () => {
  const expiresAt = Date.now() + 125_000;
  const client = createMemoryMongoClient();
  const store = await createMongoStore(client, encryptionKey(5));
  assert.equal(await store.claimDeviceProof('thumbprint:jti-1', expiresAt), true);
  assert.equal(await store.claimDeviceProof('thumbprint:jti-1', expiresAt), false);
  assert.equal(await store.claimDeviceProof('thumbprint:jti-2', expiresAt), true);

  // Rows written before the unique index existed must not keep the service from starting.
  const legacy = createMemoryMongoClient();
  const challenges = legacy.collection('auth_challenges');
  await challenges.insertOne({ id: 'replayed-proof', kind: 'device_proof', expiresAt: new Date(expiresAt) });
  await challenges.insertOne({ id: 'replayed-proof', kind: 'device_proof', expiresAt: new Date(expiresAt) });
  const recovered = await createMongoStore(legacy, encryptionKey(5));
  assert.deepEqual(await challenges.find().toArray(), []);
  assert.equal(await recovered.claimDeviceProof('thumbprint:jti-1', expiresAt), true);
  assert.equal(await recovered.claimDeviceProof('thumbprint:jti-1', expiresAt), false);
});

test('pending TOTP enrollment invalidates after five failed confirmation attempts', async () => {
  const store = createMemoryAuthStore({
    encryptionKey: encryptionKey(6),
    bootstrap: { username: 'admin', passwordHash: 'unused', role: 'super_admin' },
  });
  const enrollment = await store.beginTotpEnrollment('admin');
  assert.ok(enrollment?.secret);
  for (let attempt = 0; attempt < 5; attempt += 1) {
    assert.equal(await store.confirmTotpEnrollment('admin', '000000'), null);
  }
  const validCode = totp(enrollment.secret, Date.now());
  assert.equal(await store.confirmTotpEnrollment('admin', validCode), null);
});
