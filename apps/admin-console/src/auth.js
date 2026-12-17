import crypto from 'node:crypto';
import { promisify } from 'node:util';

const scryptAsync = promisify(crypto.scrypt);
export const SESSION_COOKIE_NAME = 'my_platform_session';
export const PRODUCTION_SESSION_COOKIE_NAME = '__Host-my_platform_session';

const LEGACY_SCRYPT_COST = 2 ** 14;
const SCRYPT_COST = 2 ** 17;
const SCRYPT_BLOCK_SIZE = 8;
const SCRYPT_PARALLELIZATION = 1;
const SCRYPT_KEY_LENGTH = 64;
const SCRYPT_MAX_MEMORY = 192 * 1024 * 1024;

export function sessionCookieName(isProduction = false) {
  return isProduction ? PRODUCTION_SESSION_COOKIE_NAME : SESSION_COOKIE_NAME;
}

function encodeJson(value) {
  return Buffer.from(JSON.stringify(value), 'utf8').toString('base64url');
}

function decodeJson(value) {
  return JSON.parse(Buffer.from(value, 'base64url').toString('utf8'));
}

function sign(value, secret) {
  return crypto.createHmac('sha256', secret).update(value).digest('base64url');
}

function safeEqual(left, right) {
  const leftBuffer = Buffer.from(String(left));
  const rightBuffer = Buffer.from(String(right));
  return leftBuffer.length === rightBuffer.length
    && crypto.timingSafeEqual(leftBuffer, rightBuffer);
}

export function parseCookies(header = '') {
  return String(header)
    .split(';')
    .map((part) => part.trim())
    .filter(Boolean)
    .reduce((cookies, part) => {
      const separatorIndex = part.indexOf('=');
      if (separatorIndex < 1) return cookies;
      const key = part.slice(0, separatorIndex);
      const value = part.slice(separatorIndex + 1);
      try {
        cookies[key] = decodeURIComponent(value);
      } catch {
        cookies[key] = value;
      }
      return cookies;
    }, {});
}

export function issueSession({ username, accountId, authVersion = 0, role = 'super_admin', secret, ttlHours, now = Date.now(), nonce, expiresAt, deviceKeyThumbprint }) {
  const payload = encodeJson({
    sub: username,
    accountId,
    authVersion,
    role,
    iat: Math.floor(now / 1000),
    exp: expiresAt ?? Math.floor(now / 1000) + ttlHours * 60 * 60,
    nonce: nonce || crypto.randomBytes(12).toString('base64url'),
    ...(deviceKeyThumbprint ? { cnf: { jkt: deviceKeyThumbprint }, jti: crypto.randomBytes(12).toString('base64url') } : {}),
  });
  return `${payload}.${sign(payload, secret)}`;
}

export function verifySession(token, secret, now = Date.now()) {
  if (!token || !secret) return null;
  const [payload, signature, extra] = String(token).split('.');
  if (!payload || !signature || extra || !safeEqual(signature, sign(payload, secret))) return null;

  try {
    const parsed = decodeJson(payload);
    if (!parsed.sub || !Number.isFinite(parsed.exp) || parsed.exp <= Math.floor(now / 1000)) return null;
    return parsed;
  } catch {
    return null;
  }
}

export const sessionTokenHash = (token) => crypto.createHash('sha256').update(token).digest('hex');

export function createNativeCredentials(session, secret, accessTtlSeconds, now = Date.now()) {
  const accessExpiresAt = Math.min(session.exp, Math.floor(now / 1000) + accessTtlSeconds);
  const token = issueSession({
    username: session.sub, accountId: session.accountId, authVersion: session.authVersion,
    role: session.role, secret, nonce: session.nonce, expiresAt: accessExpiresAt,
    deviceKeyThumbprint: session.nativeKeyThumbprint, now,
  });
  const refreshToken = `${session.nonce}.${crypto.randomBytes(32).toString('base64url')}`;
  return {
    token, refreshToken, accessExpiresAt,
    accessTokenHash: sessionTokenHash(token), refreshTokenHash: sessionTokenHash(refreshToken),
  };
}

export function nativeAccessMatches(active, token, now = Date.now()) {
  const digest = sessionTokenHash(token);
  return safeEqual(active.accessTokenHash, digest) ||
    (active.previousAccessUntil > now && safeEqual(active.previousAccessTokenHash, digest));
}

export function createSessionRegistry({
  secret,
  maxSessions = 1024,
  maxSessionsPerUser = 32,
  idleTimeoutMinutes = 30,
  touchIntervalMs = 60_000,
} = {}) {
  const activeSessions = new Map();
  const defaultIdleTimeoutMinutes = Math.max(Number(idleTimeoutMinutes) || 30, 1);
  const perUserLimit = Math.max(Math.min(Number(maxSessionsPerUser) || 32, maxSessions), 1);

  function sessionIdleTimeoutMs(session) {
    return Math.max(Number(session?.idleTimeoutMinutes) || defaultIdleTimeoutMinutes, 1) * 60_000;
  }

  function prune(now = Date.now()) {
    const nowSeconds = Math.floor(now / 1000);
    for (const [nonce, session] of activeSessions) {
      if (session.exp <= nowSeconds || session.lastSeenAt + sessionIdleTimeoutMs(session) <= now) {
        activeSessions.delete(nonce);
      }
    }
  }

  function legacySessionKind(session) {
    return String(session?.sessionKind || '').trim()
      || (String(session?.userAgent || '').startsWith('MY-Control-Android/') ? 'native_app' : 'browser');
  }

  function issue({
    username,
    accountId,
    authVersion = 0,
    role = 'super_admin',
    ttlHours,
    idleTimeoutMinutes: sessionIdleTimeoutMinutes = defaultIdleTimeoutMinutes,
    ip = '',
    userAgent = '',
    deviceId = '',
    deviceName = '',
    sessionKind = 'browser',
    authenticationMethod = '',
    onEvict,
    parentSessionNonce = '',
    replaceExisting = false,
    nativeSecurity = null,
    accessTtlSeconds = 900,
    now = Date.now(),
  }) {
    prune(now);
    const userNonces = [];
    for (const [nonce, active] of activeSessions) {
      if (active.sub === username) userNonces.push(nonce);
    }
    while (userNonces.length >= perUserLimit) {
      const nonce = userNonces.shift();
      activeSessions.delete(nonce);
      onEvict?.({ nonce });
    }
    while (activeSessions.size >= maxSessions) {
      const nonce = activeSessions.keys().next().value;
      activeSessions.delete(nonce);
      onEvict?.({ nonce });
    }
    const token = issueSession({ username, accountId, authVersion, role, secret, ttlHours, now });
    const session = verifySession(token, secret, now);
    const normalizedKind = String(sessionKind || 'browser').slice(0, 32);
    const normalizedParentNonce = String(parentSessionNonce || '').slice(0, 160);
    const normalizedDeviceId = String(deviceId || '').slice(0, 128);
    const normalizedDeviceName = String(deviceName || '').replace(/[\x00-\x1f\x7f]/g, ' ').trim().slice(0, 96);
    const normalizedIp = String(ip || '').slice(0, 128);
    const normalizedUserAgent = String(userAgent || '').slice(0, 256);
    if (replaceExisting && (normalizedParentNonce || normalizedDeviceId)) {
      for (const [nonce, active] of activeSessions) {
        if (
          active.sub === username
          && legacySessionKind(active) === normalizedKind
          && (
            (normalizedParentNonce && active.parentSessionNonce === normalizedParentNonce)
            || (normalizedDeviceId && active.deviceId === normalizedDeviceId)
          )
        ) activeSessions.delete(nonce);
      }
    }
    const active = {
      ...session,
      ip: normalizedIp,
      userAgent: normalizedUserAgent,
      deviceId: normalizedDeviceId,
      deviceName: normalizedDeviceName,
      sessionKind: normalizedKind,
      authenticationMethod,
      parentSessionNonce: normalizedParentNonce,
      idleTimeoutMinutes: Math.max(Number(sessionIdleTimeoutMinutes) || defaultIdleTimeoutMinutes, 1),
      createdAt: new Date(now).toISOString(),
      lastSeenAt: now,
    };
    if (nativeSecurity) {
      Object.assign(active, {
        nativeKeyThumbprint: nativeSecurity.thumbprint,
        nativeIntegrity: nativeSecurity.integrity,
        nativeAttestedAt: nativeSecurity.attestedAt,
        nativeVersionCode: nativeSecurity.versionCode,
      });
      const credentials = createNativeCredentials(active, secret, accessTtlSeconds, now);
      active.accessTokenHash = credentials.accessTokenHash;
      active.refreshTokenHash = credentials.refreshTokenHash;
      activeSessions.set(session.nonce, active);
      return { token: credentials.token, refreshToken: credentials.refreshToken, accessExpiresAt: credentials.accessExpiresAt, expiresAt: session.exp };
    }
    activeSessions.set(session.nonce, active);
    return token;
  }

  function verify(token, now = Date.now()) {
    prune(now);
    const session = verifySession(token, secret, now);
    const active = session ? activeSessions.get(session.nonce) : null;
    if (!active || active.sub !== session.sub ||
        (active.nativeKeyThumbprint ? !nativeAccessMatches(active, token, now) : active.exp !== session.exp)) return null;
    if (active.parentSessionNonce && !isActive({ nonce: active.parentSessionNonce, subject: active.sub, now })) return null;
    const idleTimeoutMs = sessionIdleTimeoutMs(active);
    if (active.lastSeenAt + idleTimeoutMs <= now) {
      activeSessions.delete(session.nonce);
      return null;
    }
    if (now - active.lastSeenAt >= touchIntervalMs) active.lastSeenAt = now;
    return {
      ...session,
      role: active.role || session.role || 'super_admin',
      sessionKind: legacySessionKind(active),
      parentSessionNonce: active.parentSessionNonce || '',
      nativeKeyThumbprint: active.nativeKeyThumbprint || '',
      nativeIntegrity: active.nativeIntegrity || 'unverified',
      nativeAttestedAt: active.nativeAttestedAt || 0,
      nativeVersionCode: active.nativeVersionCode || 0,
      idleExpiresAt: Math.min(session.exp, Math.floor((active.lastSeenAt + idleTimeoutMs) / 1000)),
      reauthenticatedUntil: active.reauthenticatedUntil > Math.floor(now / 1000)
        ? active.reauthenticatedUntil
        : 0,
    };
  }

  function markReauthenticated(token, { now = Date.now(), ttlSeconds = 300 } = {}) {
    const session = verify(token, now);
    const active = session ? activeSessions.get(session.nonce) : null;
    if (!active) return null;
    const nowSeconds = Math.floor(now / 1000);
    active.reauthenticatedUntil = Math.min(
      active.exp,
      nowSeconds + Math.min(Math.max(Number(ttlSeconds) || 300, 30), 300),
    );
    return active.reauthenticatedUntil;
  }

  function refreshNative(refreshToken, { thumbprint, accessTtlSeconds = 900, now = Date.now() } = {}) {
    prune(now);
    const nonce = String(refreshToken || '').split('.')[0];
    const active = activeSessions.get(nonce);
    if (!active?.nativeKeyThumbprint || active.nativeKeyThumbprint !== thumbprint) return null;
    if (!safeEqual(active.refreshTokenHash, sessionTokenHash(refreshToken))) {
      revokeByNonce(nonce);
      return null;
    }
    const credentials = createNativeCredentials(active, secret, accessTtlSeconds, now);
    Object.assign(active, {
      previousAccessTokenHash: active.accessTokenHash, previousAccessUntil: now + 60_000,
      accessTokenHash: credentials.accessTokenHash, refreshTokenHash: credentials.refreshTokenHash, lastSeenAt: now,
    });
    return {
      token: credentials.token, refreshToken: credentials.refreshToken, accessExpiresAt: credentials.accessExpiresAt,
      expiresAt: active.exp, sub: active.sub, accountId: active.accountId, authVersion: active.authVersion,
      nonce, nativeIntegrity: active.nativeIntegrity, nativeAttestedAt: active.nativeAttestedAt,
      nativeVersionCode: active.nativeVersionCode,
    };
  }

  function revoke(token, now = Date.now()) {
    const session = verifySession(token, secret, now);
    if (!session) return false;
    return revokeByNonce(session.nonce);
  }

  function revokeByNonce(nonce, { subject } = {}) {
    const target = activeSessions.get(String(nonce || ''));
    if (!target || (subject && target.sub !== subject)) return false;
    activeSessions.delete(target.nonce);
    for (const [childNonce, session] of activeSessions) {
      if (session.parentSessionNonce === target.nonce && session.sub === target.sub) activeSessions.delete(childNonce);
    }
    return true;
  }

  function revokeBySubject(subject, { exceptNonce } = {}) {
    let revoked = 0;
    const retained = activeSessions.get(exceptNonce);
    // Keeping this browser must not depend on another device that is about to be revoked.
    if (retained?.sub === subject) retained.parentSessionNonce = '';
    for (const [nonce, session] of activeSessions) {
      if (session.sub === subject && nonce !== exceptNonce && activeSessions.delete(nonce)) revoked += 1;
    }
    return revoked;
  }

  function isActive({ nonce, subject, now = Date.now() } = {}) {
    if (!nonce || !subject) return false;
    prune(now);
    const session = activeSessions.get(String(nonce));
    return Boolean(session && session.sub === String(subject));
  }

  function list({ subject } = {}) {
    prune();
    return [...activeSessions.values()]
      .filter((session) => !subject || session.sub === subject)
      .sort((left, right) => right.iat - left.iat)
      .map((session) => ({
        nonce: session.nonce,
        subject: session.sub,
        role: session.role || 'super_admin',
        ip: session.ip,
        userAgent: session.userAgent,
        sessionKind: legacySessionKind(session),
        authenticationMethod: session.authenticationMethod || '',
        parentSessionNonce: session.parentSessionNonce || '',
        deviceId: session.deviceId || '',
        deviceName: session.deviceName || '',
        createdAt: session.createdAt,
        lastSeenAt: new Date(session.lastSeenAt).toISOString(),
        idleExpiresAt: new Date(Math.min(
          session.exp * 1000,
          session.lastSeenAt + sessionIdleTimeoutMs(session),
        )).toISOString(),
        expiresAt: new Date(session.exp * 1000).toISOString(),
      }));
  }

  return {
    issue,
    verify,
    markReauthenticated,
    refreshNative,
    revoke,
    revokeByNonce,
    revokeBySubject,
    isActive,
    list,
    size: () => activeSessions.size,
  };
}

function decodeBase32(value) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const normalized = String(value || '').toUpperCase().replace(/[\s=-]/g, '');
  if (!normalized || [...normalized].some((character) => !alphabet.includes(character))) return null;
  let bits = '';
  for (const character of normalized) bits += alphabet.indexOf(character).toString(2).padStart(5, '0');
  const bytes = [];
  for (let index = 0; index + 8 <= bits.length; index += 8) {
    bytes.push(Number.parseInt(bits.slice(index, index + 8), 2));
  }
  return Buffer.from(bytes);
}

export function matchTotp(token, secret, now = Date.now(), { window = 1, periodSeconds = 30 } = {}) {
  const normalizedToken = String(token || '').replace(/\s/g, '');
  const key = decodeBase32(secret);
  if (!/^\d{6}$/.test(normalizedToken) || !key?.length) return null;

  const counter = Math.floor(now / 1000 / periodSeconds);
  for (let offset = -window; offset <= window; offset += 1) {
    const buffer = Buffer.alloc(8);
    buffer.writeBigUInt64BE(BigInt(counter + offset));
    const digest = crypto.createHmac('sha1', key).update(buffer).digest();
    const position = digest[digest.length - 1] & 0x0f;
    const code = ((digest.readUInt32BE(position) & 0x7fffffff) % 1_000_000).toString().padStart(6, '0');
    if (safeEqual(code, normalizedToken)) return counter + offset;
  }
  return null;
}

export function verifyTotp(token, secret, now = Date.now(), options) {
  return matchTotp(token, secret, now, options) !== null;
}

function parsePasswordHash(storedHash) {
  const parts = String(storedHash || '').split('$');
  let cost;
  let blockSize;
  let parallelization;
  let saltValue;
  let hashValue;

  if (parts.length === 3 && parts[0] === 'scrypt') {
    [, saltValue, hashValue] = parts;
    cost = LEGACY_SCRYPT_COST;
    blockSize = SCRYPT_BLOCK_SIZE;
    parallelization = SCRYPT_PARALLELIZATION;
  } else if (parts.length === 6 && parts[0] === 'scrypt') {
    cost = Number.parseInt(parts[1], 10);
    blockSize = Number.parseInt(parts[2], 10);
    parallelization = Number.parseInt(parts[3], 10);
    saltValue = parts[4];
    hashValue = parts[5];
  } else {
    return null;
  }

  if (
    !Number.isSafeInteger(cost)
    || cost < LEGACY_SCRYPT_COST
    || cost > 2 ** 20
    || (cost & (cost - 1)) !== 0
    || !Number.isSafeInteger(blockSize)
    || blockSize < 1
    || blockSize > 32
    || !Number.isSafeInteger(parallelization)
    || parallelization < 1
    || parallelization > 16
    || !saltValue
    || !hashValue
  ) return null;

  const salt = Buffer.from(saltValue, 'base64url');
  const hash = Buffer.from(hashValue, 'base64url');
  if (salt.length < 16 || salt.length > 64 || hash.length !== SCRYPT_KEY_LENGTH) return null;
  return { cost, blockSize, parallelization, salt, hash, legacy: parts.length === 3 };
}

export function isPasswordHash(value) {
  return Boolean(parsePasswordHash(value));
}

export function passwordHashNeedsUpgrade(value) {
  const parsed = parsePasswordHash(value);
  return Boolean(parsed && (parsed.legacy || parsed.cost < SCRYPT_COST));
}

export async function createPasswordHash(password, salt = crypto.randomBytes(16)) {
  if (typeof password !== 'string' || password.length < 15 || password.length > 256) {
    throw new Error('管理员密码长度需要在 15 到 256 个字符之间。');
  }
  const derivedKey = await scryptAsync(password, salt, SCRYPT_KEY_LENGTH, {
    N: SCRYPT_COST,
    r: SCRYPT_BLOCK_SIZE,
    p: SCRYPT_PARALLELIZATION,
    maxmem: SCRYPT_MAX_MEMORY,
  });
  return [
    'scrypt',
    SCRYPT_COST,
    SCRYPT_BLOCK_SIZE,
    SCRYPT_PARALLELIZATION,
    Buffer.from(salt).toString('base64url'),
    derivedKey.toString('base64url'),
  ].join('$');
}

export async function verifyPassword(password, storedHash) {
  const parsed = parsePasswordHash(storedHash);
  if (!parsed) return false;

  try {
    const actual = await scryptAsync(String(password || ''), parsed.salt, parsed.hash.length, {
      N: parsed.cost,
      r: parsed.blockSize,
      p: parsed.parallelization,
      maxmem: Math.max(SCRYPT_MAX_MEMORY, 128 * parsed.cost * parsed.blockSize + 1024 * 1024),
    });
    return parsed.hash.length === actual.length && crypto.timingSafeEqual(parsed.hash, actual);
  } catch {
    return false;
  }
}
