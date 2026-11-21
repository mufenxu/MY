const assert = require('node:assert/strict');
const test = require('node:test');

process.env.MONGODB_URI ||= 'mongodb://127.0.0.1:27017/exam_test';
process.env.EXAM_JWT_SECRET ||= 'test-jwt-secret-at-least-32-characters';

const config = require('../src/config');
const adminRouter = require('../src/routes/adminRoutes');
const consoleRouter = require('../src/routes/consoleRoutes');
const publicRouter = require('../src/routes/publicRoutes');
const requireAdminPasswordLogin = require('../src/middleware/passwordLogin');

const CONFIG_PATH = require.resolve('../src/config');

function routeHandlers(router, path) {
    const layer = router.stack.find((item) => item.route && item.route.path === path);
    assert.ok(layer, `route ${path} must exist`);
    return layer.route.stack.map((item) => item.handle);
}

function invoke(middleware) {
    return new Promise((resolve) => {
        const res = {
            statusCode: 200,
            status(code) { this.statusCode = code; return this; },
            json(body) { resolve({ status: this.statusCode, body, nextCalled: false }); },
        };
        middleware({ id: 'req-password-login-test' }, res, () => resolve({ nextCalled: true }));
    });
}

// 配置在模块加载时读取环境变量：换一个取值就重新加载一次，结束后把缓存里的那份放回去。
function loadConfigWith(value) {
    const cached = require.cache[CONFIG_PATH];
    const previous = process.env.EXAM_ADMIN_PASSWORD_LOGIN_ENABLED;
    if (value === undefined) delete process.env.EXAM_ADMIN_PASSWORD_LOGIN_ENABLED;
    else process.env.EXAM_ADMIN_PASSWORD_LOGIN_ENABLED = value;
    delete require.cache[CONFIG_PATH];
    try {
        return require('../src/config');
    } finally {
        require.cache[CONFIG_PATH] = cached;
        if (previous === undefined) delete process.env.EXAM_ADMIN_PASSWORD_LOGIN_ENABLED;
        else process.env.EXAM_ADMIN_PASSWORD_LOGIN_ENABLED = previous;
    }
}

test('admin password login stays available unless it is switched off explicitly', () => {
    for (const value of [undefined, '', 'true', '1', 'on', 'anything-else']) {
        assert.equal(loadConfigWith(value).adminPasswordLoginEnabled, true, String(value));
    }
    for (const value of ['false', 'FALSE', ' off ', '0', 'no']) {
        assert.equal(loadConfigWith(value).adminPasswordLoginEnabled, false, value);
    }
});

test('a switched-off admin password login answers with the registered error', async (t) => {
    const original = config.adminPasswordLoginEnabled;
    t.after(() => { config.adminPasswordLoginEnabled = original; });

    config.adminPasswordLoginEnabled = true;
    assert.deepEqual(await invoke(requireAdminPasswordLogin), { nextCalled: true });

    config.adminPasswordLoginEnabled = false;
    const result = await invoke(requireAdminPasswordLogin);
    assert.equal(result.nextCalled, false);
    assert.equal(result.status, 403);
    assert.equal(result.body.code, 'PASSWORD_LOGIN_DISABLED');
    assert.equal(result.body.ok, false);
    assert.equal(result.body.success, false);
    assert.equal(result.body.error, result.body.message);
    assert.match(result.body.message, /统一管理中心/);
    assert.equal(result.body.requestId, 'req-password-login-test');
});

test('only the administrator password login is gated', () => {
    // 开关排在最前面，后面才是限流、校验和登录本身。
    assert.equal(routeHandlers(adminRouter, '/login')[0], requireAdminPasswordLogin);
    for (const [router, path] of [
        [adminRouter, '/auth/wechat/login'],
        [adminRouter, '/logout'],
        [consoleRouter, '/auth/wechat/login'],
        [publicRouter, '/scan-login/auth/login'],
    ]) {
        assert.equal(routeHandlers(router, path).includes(requireAdminPasswordLogin), false, path);
    }
});
