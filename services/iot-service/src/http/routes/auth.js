const { createErrorPayload } = require('../middleware/requestContext');

function registerAuthRoutes(app, { authManager, loginLimiter }) {
  app.get('/api/auth/status', async (req, res) => {
    const authState = await authManager.getRequestAuth(req);

    res.json({
      enabled: authState.enabled,
      authenticated: authState.authenticated,
      username: authState.username,
      platformSso: Boolean(authState.platformSso),
      passwordLoginEnabled: authManager.isPasswordLoginEnabled()
    });
  });

  // 放在限流之前：已关闭的入口不做任何事，不该消耗同一 IP 的登录额度。
  // 整体未启用鉴权时仍走原有分支，由它回答“当前未启用登录鉴权”。
  const requirePasswordLogin = (req, res, next) => {
    if (!authManager.isEnabled() || authManager.isPasswordLoginEnabled()) return next();
    return res.status(403).json(
      createErrorPayload(req, 403, '已关闭本地密码登录，请从统一管理中心登录。', 'PASSWORD_LOGIN_DISABLED')
    );
  };

  app.post('/api/auth/login', requirePasswordLogin, loginLimiter, async (req, res) => {
    const username = String(req.body.username || '');
    const password = String(req.body.password || '');
    const result = await authManager.authenticate(username, password);

    if (result.disabled) {
      return res.json({
        message: '当前未启用登录鉴权。',
        enabled: false
      });
    }

    if (!result.ok) {
      return res.status(401).json({
        error: result.message
      });
    }

    authManager.applySessionCookie(res, result.session, {
      secure: authManager.isSecureRequest(req)
    });

    return res.json({
      message: '登录成功。',
      enabled: true
    });
  });

  app.post('/api/auth/logout', async (req, res) => {
    await authManager.clearSession(res, req);
    res.json({
      message: '已退出登录。'
    });
  });
}

module.exports = {
  registerAuthRoutes
};
