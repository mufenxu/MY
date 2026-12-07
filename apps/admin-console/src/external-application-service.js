const ROLE_LEVELS = Object.freeze({ viewer: 1, operator: 2, super_admin: 3 });
const OPEN_MODES = new Set(['webview', 'browser']);
const ACCESS_KINDS = new Set(['oidc', 'direct']);

function isLoopback(hostname) {
  return ['localhost', '127.0.0.1', '::1'].includes(String(hostname || '').toLowerCase());
}

function secureHttpUrl(value, label, { isProduction = true, optional = false, allowInsecure = false } = {}) {
  const raw = String(value || '').trim();
  if (!raw && optional) return null;
  let url;
  try {
    url = new URL(raw);
  } catch {
    throw new TypeError(`${label}无效。`);
  }
  if (url.username || url.password) throw new TypeError(`${label}不能包含账号信息。`);
  if (url.hash) throw new TypeError(`${label}不能包含 fragment。`);
  const allowed = url.protocol === 'https:'
    || (url.protocol === 'http:' && (allowInsecure || (!isProduction && isLoopback(url.hostname))));
  if (!allowed) {
    throw new TypeError(`${label}必须使用 HTTPS；开发环境仅允许 loopback HTTP。`);
  }
  return url.toString();
}

function normalizeAutoLogin(input, { isProduction = true, keepPassword = false } = {}) {
  if (input === null || input === undefined) return null;
  if (typeof input !== 'object' || Array.isArray(input)) throw new TypeError('自动登录配置无效。');
  const loginUrl = secureHttpUrl(input.loginUrl, '自动登录页地址', { isProduction, allowInsecure: true });
  const username = String(input.username || '').trim();
  if (!username || username.length > 100) throw new TypeError('自动登录账号必须为 1 到 100 个字符。');
  const password = String(input.password || '');
  if (password.length > 200) throw new TypeError('自动登录密码必须为 1 到 200 个字符。');
  // 编辑时允许留空沿用已保存密码，新密码是否存在由存储层校验。
  if (!password && !keepPassword) throw new TypeError('自动登录密码必须为 1 到 200 个字符。');
  let homeUrl = null;
  if (String(input.homeUrl || '').trim()) {
    homeUrl = secureHttpUrl(input.homeUrl, '自动登录后地址', { isProduction, allowInsecure: true });
    if (new URL(homeUrl).origin !== new URL(loginUrl).origin) {
      throw new TypeError('自动登录后地址必须与登录页同源。');
    }
  }
  return { loginUrl, username, password, homeUrl, allowInsecure: input.allowInsecure === true };
}

export function normalizeExternalApplicationInput(input, { isProduction = true, keepAutoLoginPassword = false } = {}) {
  if (!input || typeof input !== 'object') throw new TypeError('外部应用参数无效。');
  const name = String(input.name || '').trim();
  if (!name || name.length > 100) throw new TypeError('应用名称必须为 1 到 100 个字符。');
  const kind = String(input.kind || 'oidc').trim().toLowerCase();
  if (!ACCESS_KINDS.has(kind)) throw new TypeError('接入方式无效。');
  const direct = kind === 'direct';
  if (direct && input.autoLogin) throw new TypeError('直接打开类型不支持第三方自动登录。');
  const autoLogin = direct ? null : normalizeAutoLogin(input.autoLogin, { isProduction, keepPassword: keepAutoLoginPassword });
  const redirectUris = direct ? [] : [...new Set((Array.isArray(input.redirectUris) ? input.redirectUris : [])
    .map((value) => String(value || '').trim())
    .filter(Boolean))];
  if (redirectUris.length > 10) throw new TypeError('回调地址最多 10 个。');
  if (redirectUris.length === 0 && !autoLogin && !direct) throw new TypeError('至少需要一个回调地址。');
  if (redirectUris.some((value) => value.includes('*'))) throw new TypeError('回调地址禁止使用通配符。');
  const normalizedRedirects = redirectUris.map((value) => secureHttpUrl(value, '回调地址', { isProduction }));
  const requiredRole = String(input.requiredRole || 'viewer').trim().toLowerCase();
  if (!ROLE_LEVELS[requiredRole]) throw new TypeError('访问角色无效。');
  const openMode = String(input.openMode || 'webview').trim().toLowerCase();
  if (!OPEN_MODES.has(openMode)) throw new TypeError('打开方式无效。');
  // 直接打开类型只是把网址交给 App 的 WebView / 浏览器，平台不向该地址发送任何凭据，
  // 校园内网系统多为纯 HTTP，所以这里允许明文地址；OIDC 与自动登录仍强制 HTTPS。
  const launchAllowsInsecure = direct || Boolean(autoLogin);
  return {
    kind,
    name,
    description: String(input.description || '').trim().slice(0, 500),
    redirectUris: normalizedRedirects,
    launchUrl: secureHttpUrl(input.launchUrl, '启动地址', { isProduction, allowInsecure: launchAllowsInsecure }),
    healthUrl: secureHttpUrl(input.healthUrl, '健康检查地址', { isProduction, optional: true, allowInsecure: direct }),
    requiredRole,
    openMode,
    enabled: input.enabled !== false,
    autoLogin,
  };
}

export function roleCanAccessExternalApplication(role, application) {
  if (!application?.enabled) return false;
  return (ROLE_LEVELS[String(role || 'viewer')] || 0)
    >= (ROLE_LEVELS[String(application.requiredRole || 'viewer')] || Number.POSITIVE_INFINITY);
}

export function visibleExternalApplications(applications, role) {
  const rows = Array.isArray(applications) ? applications : [];
  if (role === 'super_admin') return rows;
  return rows.filter((application) => roleCanAccessExternalApplication(role, application));
}

export function sanitizeExternalApplication(application, { role = 'viewer', includeClient = false } = {}) {
  if (!application) return null;
  const sanitized = { ...structuredClone(application) };
  delete sanitized.clientSecretHash;
  if (!includeClient) {
    delete sanitized.clientId;
    delete sanitized.clientSecretHint;
  }
  if (sanitized.autoLogin) {
    sanitized.autoLogin = {
      loginUrl: sanitized.autoLogin.loginUrl,
      username: sanitized.autoLogin.username,
      homeUrl: sanitized.autoLogin.homeUrl,
      allowInsecure: sanitized.autoLogin.allowInsecure === true,
      hasPassword: Boolean(sanitized.autoLogin.password),
    };
  }
  sanitized.canAccess = roleCanAccessExternalApplication(role, application);
  return sanitized;
}

function isBlockedIpv4(host, { allowLoopback = false } = {}) {
  const parts = host.split('.').map((part) => Number.parseInt(part, 10));
  if (parts.length !== 4 || parts.some((part) => !Number.isInteger(part) || part < 0 || part > 255)) return false;
  const [a, b] = parts;
  if (a === 169 && b === 254) return true; // link-local & cloud metadata
  if (a === 127) return !allowLoopback;
  if (a === 0 || a === 10) return true;
  if (a === 172 && b >= 16 && b <= 31) return true;
  if (a === 192 && b === 168) return true;
  if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT
  return false;
}

export function isBlockedHealthTarget(healthUrl, { isProduction = false } = {}) {
  let parsed;
  try {
    parsed = new URL(String(healthUrl || ''));
  } catch {
    return true;
  }
  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') return true;
  const rawHost = parsed.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (!rawHost) return true;
  if (rawHost === 'metadata.google.internal' || rawHost === 'metadata.goog' || rawHost.endsWith('.internal')) {
    return true;
  }
  const allowLoopback = !isProduction;
  if (rawHost === 'localhost' || rawHost.endsWith('.localhost')) return !allowLoopback;
  if (rawHost === '::1' || rawHost === '0:0:0:0:0:0:0:1') return !allowLoopback;
  if (rawHost === '::' || rawHost.startsWith('fc') || rawHost.startsWith('fd') || rawHost.startsWith('fe80:')) {
    return true;
  }
  if (rawHost.startsWith('::ffff:')) {
    return isBlockedIpv4(rawHost.slice(7), { allowLoopback });
  }
  if (/^\d+(?:\.\d+){3}$/.test(rawHost)) {
    return isBlockedIpv4(rawHost, { allowLoopback });
  }
  if (isProduction && rawHost.endsWith('.local')) return true;
  return false;
}

export async function checkExternalApplicationHealth(application, {
  fetchImpl = fetch,
  timeoutMs = 5_000,
  isProduction = false,
  now = () => Date.now(),
} = {}) {
  const checkedAt = new Date().toISOString();
  if (!application?.enabled || !application?.healthUrl) {
    return { state: 'unmonitored', httpStatus: null, latencyMs: null, checkedAt };
  }
  if (isBlockedHealthTarget(application.healthUrl, { isProduction })) {
    return { state: 'offline', httpStatus: null, latencyMs: 0, checkedAt, reason: 'blocked_target' };
  }
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), Math.min(Math.max(Number(timeoutMs) || 5_000, 500), 15_000));
  const startedAt = now();
  try {
    const response = await fetchImpl(application.healthUrl, {
      method: 'GET',
      redirect: 'manual',
      signal: controller.signal,
      headers: { Accept: 'application/json, text/plain;q=0.5' },
    });
    return {
      state: response.ok ? 'healthy' : 'degraded',
      httpStatus: response.status,
      latencyMs: Math.max(0, Math.round(now() - startedAt)),
      checkedAt,
    };
  } catch {
    return {
      state: 'offline',
      httpStatus: null,
      latencyMs: Math.max(0, Math.round(now() - startedAt)),
      checkedAt,
    };
  } finally {
    clearTimeout(timer);
  }
}
