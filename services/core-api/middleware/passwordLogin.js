const { fail } = require('../utils/respond');

const DISABLED_VALUES = new Set(['0', 'false', 'no', 'off']);

// 综合后台自带的账号密码登录只有一个因素，而统一管理中心（/apps/core/）已带二次验证。
// 部署方确认不再从这个入口登录后，用 CORE_ADMIN_PASSWORD_LOGIN_ENABLED=false 把它关掉；
// 微信登录、扫码登录和令牌刷新不受影响。未设置时保持开启。
function isPasswordLoginEnabled(env = process.env) {
    return !DISABLED_VALUES.has(String(env.CORE_ADMIN_PASSWORD_LOGIN_ENABLED ?? '').trim().toLowerCase());
}

function requirePasswordLogin(req, res, next) {
    if (isPasswordLoginEnabled()) return next();
    return fail(res, { code: 'PASSWORD_LOGIN_DISABLED', requestId: req.id });
}

module.exports = { isPasswordLoginEnabled, requirePasswordLogin };
