const { isSafeHttpMethod } = require('@my-platform/platform-auth');
// 黑名单故意不锚定开头：同一段路径可能挂在 /api/admin、/api/manage、/api/console 下。
const OPERATOR_BLOCKED_PATHS = [
    /\/change-password(?:\/|$)/,
    /\/auth\/wechat\/(?:bind|unbind)(?:\/|$)/,
];

// 调用方可能传入带查询串的 originalUrl，而 Express 路由匹配默认不区分大小写。
// 不先归一化就会出现 /auth/wechat/bind?x=1 或 /BIND 这类绕过。
function normalizeRequestPath(value) {
    const raw = String(value || '/');
    let pathname = raw;
    try {
        pathname = new URL(raw, 'http://exam.internal').pathname;
    } catch {
        pathname = raw.split('?')[0].split('#')[0];
    }
    return pathname.toLowerCase();
}

function platformRoleAllowsRequest(role, method = 'GET', pathname = '/') {
    const normalizedMethod = String(method || 'GET').toUpperCase();
    if (role === 'super_admin') return true;
    if (role === 'viewer') return isSafeHttpMethod(normalizedMethod);
    if (role !== 'operator') return false;
    if (normalizedMethod === 'DELETE') return false;
    const normalizedPath = normalizeRequestPath(pathname);
    return !OPERATOR_BLOCKED_PATHS.some((pattern) => pattern.test(normalizedPath));
}

module.exports = { platformRoleAllowsRequest, normalizeRequestPath };
