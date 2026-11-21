/**
 * 管理员账号密码登录开关。
 * 关闭后只拒绝账号密码这一种方式，微信登录、扫码登录和统一管理中心入口照常可用。
 */
const config = require('../config');
const { fail } = require('../utils/respond');

function requireAdminPasswordLogin(req, res, next) {
    if (config.adminPasswordLoginEnabled) return next();
    return fail(res, { code: 'PASSWORD_LOGIN_DISABLED', requestId: req.id });
}

module.exports = requireAdminPasswordLogin;
