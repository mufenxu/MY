import { isSafeHttpMethod } from '@my-platform/platform-auth';
const OPERATOR_BLOCKED_PATHS = [
  /^\/api\/app-auth\/password(?:\/|$)/,
  /^\/api\/users(?:\/|$)/,
  /^\/api\/invites(?:\/|$)/,
];

export function normalizeRequestPath(value) {
  const raw = String(value || '/');
  let pathname = raw;
  try {
    pathname = new URL(raw, 'http://campus.internal').pathname;
  } catch {
    pathname = raw.split('?')[0].split('#')[0];
  }
  return pathname.toLowerCase();
}

export function platformRoleAllowsRequest(role, method = 'GET', pathname = '/') {
  const normalizedMethod = String(method || 'GET').toUpperCase();
  if (role === 'super_admin') return true;
  if (role === 'viewer') return isSafeHttpMethod(normalizedMethod);
  if (role !== 'operator') return false;
  if (isSafeHttpMethod(normalizedMethod)) return true;
  if (normalizedMethod === 'DELETE') return false;
  const normalizedPath = normalizeRequestPath(pathname);
  return !OPERATOR_BLOCKED_PATHS.some((pattern) => pattern.test(normalizedPath));
}
