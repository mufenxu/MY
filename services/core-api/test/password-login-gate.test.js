const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'password-login-gate-test-secret';

const authRouter = require('../routes/auth');
const { isPasswordLoginEnabled, requirePasswordLogin } = require('../middleware/passwordLogin');

function routeHandlers(path) {
    const layer = authRouter.stack.find((item) => item.route && item.route.path === path);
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

function withSwitch(value, run) {
    const previous = process.env.CORE_ADMIN_PASSWORD_LOGIN_ENABLED;
    if (value === undefined) delete process.env.CORE_ADMIN_PASSWORD_LOGIN_ENABLED;
    else process.env.CORE_ADMIN_PASSWORD_LOGIN_ENABLED = value;
    return Promise.resolve(run()).finally(() => {
        if (previous === undefined) delete process.env.CORE_ADMIN_PASSWORD_LOGIN_ENABLED;
        else process.env.CORE_ADMIN_PASSWORD_LOGIN_ENABLED = previous;
    });
}

test('password login stays available unless it is switched off explicitly', async () => {
    for (const value of [undefined, '', 'true', '1', 'on', 'anything-else']) {
        assert.equal(isPasswordLoginEnabled({ CORE_ADMIN_PASSWORD_LOGIN_ENABLED: value }), true, String(value));
        await withSwitch(value, async () => assert.deepEqual(await invoke(requirePasswordLogin), { nextCalled: true }));
    }
});

test('a switched-off password login answers with the registered error before any other work', async () => {
    for (const value of ['false', 'FALSE', ' off ', '0', 'no']) {
        assert.equal(isPasswordLoginEnabled({ CORE_ADMIN_PASSWORD_LOGIN_ENABLED: value }), false, value);
        await withSwitch(value, async () => {
            const result = await invoke(requirePasswordLogin);
            assert.equal(result.nextCalled, false);
            assert.equal(result.status, 403);
            assert.equal(result.body.code, 'PASSWORD_LOGIN_DISABLED');
            assert.equal(result.body.ok, false);
            assert.equal(result.body.success, false);
            assert.equal(result.body.error, result.body.message);
            assert.match(result.body.message, /统一管理中心/);
            assert.equal(result.body.requestId, 'req-password-login-test');
        });
    }
});

test('only the administrator password login is gated', () => {
    // 开关排在最前面，后面才是限流、校验和登录本身。
    assert.equal(routeHandlers('/login')[0], requirePasswordLogin);
    for (const path of ['/wechat-login', '/refresh', '/logout']) {
        assert.equal(routeHandlers(path).includes(requirePasswordLogin), false, path);
    }
});
