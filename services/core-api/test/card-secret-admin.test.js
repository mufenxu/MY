'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'card-secret-admin-test-secret';

// 审计走 DB，单测里换成空实现；否则每次调用都会打一条 error 日志。
const auditPath = require.resolve('../utils/auditLogger');
require.cache[auditPath] = {
    id: auditPath,
    filename: auditPath,
    loaded: true,
    exports: async () => {}
};

const cardSecretService = require('../services/cardSecret');
const controller = require('../controllers/cardSecretController');
const cardSecretRouter = require('../routes/cardSecretRoutes');

function createRes() {
    return {
        statusCode: 200,
        headers: {},
        body: null,
        status(code) { this.statusCode = code; return this; },
        json(body) { this.body = body; return this; },
        send(body) { this.body = body; return this; },
        setHeader(key, value) { this.headers[key.toLowerCase()] = value; }
    };
}

function createReq({ query = {}, params = {}, body = {}, user = { _id: 'admin-1', role: 'admin' } } = {}) {
    return {
        query,
        params,
        body,
        user,
        ip: '127.0.0.1',
        id: 'req-test',
        headers: {}
    };
}

test('卡密路由整组挂在管理员鉴权之后', async () => {
    // 免登录验卡是唯一的匿名入口，必须显式排在最前面（/course 站点提交前要验卡）。
    const publicLayer = cardSecretRouter.stack[0];
    assert.equal(publicLayer.route?.path, '/verify');

    const [verifyLayer, authorizeLayer] = cardSecretRouter.stack.slice(1);
    assert.equal(verifyLayer.route, undefined);
    assert.equal(typeof verifyLayer.handle, 'function');
    assert.equal(authorizeLayer.route, undefined);

    const invoke = (user) => new Promise((resolve) => {
        const res = {
            statusCode: 200,
            status(code) { this.statusCode = code; return this; },
            json(body) { this.body = body; resolve({ res: this, body }); }
        };
        authorizeLayer.handle({ user }, res, () => resolve({ res, passed: true }));
    });

    const denied = await invoke({ role: 'user' });
    assert.equal(denied.res.statusCode, 403);
    assert.equal(denied.res.body.success, false);

    const accepted = await invoke({ role: 'admin' });
    assert.equal(accepted.passed, true);
});

test('导出必须显式 confirm=true', async () => {
    const res = createRes();
    await controller.exportBatch(createReq({ params: { batchId: 'csb_1' } }), res, assert.fail);
    assert.equal(res.statusCode, 400);
    assert.equal(res.body.code, 'VALIDATION_FAILED');

    const res2 = createRes();
    await controller.exportBatch(createReq({ query: { confirm: 'false' }, params: { batchId: 'csb_1' } }), res2, assert.fail);
    assert.equal(res2.statusCode, 400);
    assert.equal(res2.body.code, 'VALIDATION_FAILED');
});

test('导出 CSV 带 BOM、转义逗号与引号，且不回传明文以外的字段', async () => {
    const original = cardSecretService.exportBatch;
    cardSecretService.exportBatch = async () => ({
        batch: { batchId: 'csb_1', name: '12月,学习通"全包"', categoryName: '学习通' },
        rows: [
            { code: 'PXYB-AAAA-BBBB-CCCC', status: 'unused', totalTimes: 5, expiresAt: null },
            { code: 'PXYB-DDDD-EEEE-FFFF', status: 'used', totalTimes: 1, expiresAt: Date.now() }
        ]
    });

    try {
        const res = createRes();
        await controller.exportBatch(
            createReq({ query: { confirm: 'true' }, params: { batchId: 'csb_1' } }),
            res,
            assert.fail
        );

        assert.equal(res.statusCode, 200);
        assert.match(res.headers['content-type'], /text\/csv/);
        assert.match(res.headers['content-disposition'], /attachment/);
        assert.equal(res.headers['cache-control'], 'no-store');
        assert.ok(res.body.startsWith('\uFEFF'), 'CSV 必须带 BOM，否则 Excel 中文乱码');

        const lines = res.body.replace('\uFEFF', '').split('\r\n');
        assert.equal(lines[0], 'code,batchName,categoryName,totalTimes,status,expiresAt');
        assert.ok(lines[1].includes('"12月,学习通""全包"""'), '批次名里的逗号和引号必须转义');
        assert.ok(lines[1].startsWith('PXYB-AAAA-BBBB-CCCC,'));
        assert.equal(lines.length, 3);
    } finally {
        cardSecretService.exportBatch = original;
    }
});

test('生成批次的参数校验在查库之前就拦掉', async () => {
    const cases = [
        { body: { name: '', categoryId: '66f1c2a1b2c3d4e5f6a7b8c9', count: 10, totalTimes: 1 }, hint: 'name' },
        { body: { name: '批次', categoryId: 'not-an-id', count: 10, totalTimes: 1 }, hint: 'categoryId' },
        { body: { name: '批次', categoryId: '66f1c2a1b2c3d4e5f6a7b8c9', count: 0, totalTimes: 1 }, hint: 'count' },
        { body: { name: '批次', categoryId: '66f1c2a1b2c3d4e5f6a7b8c9', count: 501, totalTimes: 1 }, hint: 'count-max' },
        { body: { name: '批次', categoryId: '66f1c2a1b2c3d4e5f6a7b8c9', count: 10, totalTimes: 0 }, hint: 'times' },
        { body: { name: '批次', categoryId: '66f1c2a1b2c3d4e5f6a7b8c9', count: 10, totalTimes: 1000 }, hint: 'times-max' },
        {
            body: {
                name: '批次',
                categoryId: '66f1c2a1b2c3d4e5f6a7b8c9',
                count: 10,
                totalTimes: 1,
                expiresAt: '不是日期'
            },
            hint: 'expiresAt'
        }
    ];

    for (const item of cases) {
        const res = createRes();
        await controller.createBatch(createReq({ body: item.body }), res, assert.fail);
        assert.equal(res.statusCode, 400, `${item.hint} 应该被拒绝`);
        assert.equal(res.body.code, 'VALIDATION_FAILED', `${item.hint} 应该返回 VALIDATION_FAILED`);
    }
});

test('单卡作废对非法 ID 直接拒绝', async () => {
    const res = createRes();
    await controller.voidCode(createReq({ params: { codeId: 'not-an-object-id' } }), res, assert.fail);
    assert.equal(res.statusCode, 400);
    assert.equal(res.body.code, 'VALIDATION_FAILED');
});

test('列表不接受未定义的状态值，避免全表扫', async () => {
    const res = createRes();
    await controller.listCodes(createReq({ query: { status: 'anything' } }), res, assert.fail);
    assert.equal(res.statusCode, 400);
    assert.equal(res.body.code, 'VALIDATION_FAILED');

    const res2 = createRes();
    await controller.listBatches(createReq({ query: { status: 'anything' } }), res2, assert.fail);
    assert.equal(res2.statusCode, 400);
});

test('末位搜索只允许字母数字，挡掉正则注入式的输入', async () => {
    for (const suffix of ['A*', 'A.B', '../', 'ｒｅｄ']) {
        const res = createRes();
        await controller.listCodes(createReq({ query: { suffix } }), res, assert.fail);
        assert.equal(res.statusCode, 400, `suffix=${suffix} 应被拒绝`);
    }
});
