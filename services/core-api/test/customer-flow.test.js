'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'customer-flow-test-secret';

// 审计走 DB，单测里换成空实现。
const auditPath = require.resolve('../utils/auditLogger');
require.cache[auditPath] = {
    id: auditPath,
    filename: auditPath,
    loaded: true,
    exports: async () => {}
};

const User = require('../models/User');
const CourseQuota = require('../models/CourseQuota');
const CourseCategory = require('../models/CourseCategory');
const CardSecret = require('../models/CardSecret');
const CardRedemption = require('../models/CardRedemption');
const authService = require('../services/authService');
const cardSecret = require('../services/cardSecret');
const controller = require('../controllers/customerController');

function createRes() {
    return {
        statusCode: 200,
        headers: {},
        body: null,
        status(code) { this.statusCode = code; return this; },
        json(body) { this.body = body; return this; },
        setHeader(key, value) { this.headers[key.toLowerCase()] = value; }
    };
}

function createReq({ body = {}, user = { _id: 'web_13800138000', role: 'user' }, headers = {} } = {}) {
    return {
        body,
        user,
        headers,
        ip: '127.0.0.1',
        id: 'req-customer',
        get(name) { return headers[String(name).toLowerCase()] || ''; }
    };
}

/** 把一组模型的静态方法换成 stub，结束时统一还原。 */
async function withStubs(stubs, run) {
    const restore = [];
    for (const [target, method, impl] of stubs) {
        const original = target[method];
        target[method] = impl;
        restore.push(() => { target[method] = original; });
    }
    try {
        return await run();
    } finally {
        // 倒序还原，避免同名方法被前一次覆盖
        for (const item of restore.reverse()) item();
    }
}

const VALID_BODY = {
    code: 'PXYB-A3K9-M2XT-7Q4W',
    phone: '13800138000',
    password: 'passw0rd123',
    idempotencyKey: 'idem-activation-1'
};

test('激活：手机号 / 密码 / 卡号 / 幂等键不合法时直接拒绝', async () => {
    const cases = [
        { body: { ...VALID_BODY, phone: '12345' }, label: 'phone' },
        { body: { ...VALID_BODY, phone: '23800138000' }, label: 'phone-prefix' },
        { body: { ...VALID_BODY, password: 'short' }, label: 'password' },
        { body: { ...VALID_BODY, password: 'x'.repeat(65) }, label: 'password-long' },
        { body: { ...VALID_BODY, code: '' }, label: 'code' },
        { body: { ...VALID_BODY, idempotencyKey: '' }, label: 'idempotency' }
    ];

    for (const item of cases) {
        const res = createRes();
        await controller.activateWithCard(createReq({ body: item.body }), res, assert.fail);
        assert.equal(res.statusCode, 400, `${item.label} 应该被拒绝`);
        assert.ok(['VALIDATION_FAILED', 'IDEMPOTENCY_KEY_REQUIRED'].includes(res.body.code));
    }
});

test('激活：卡不可用时一张账号都不建', async () => {
    let created = false;
    await withStubs([
        [cardSecret, 'inspectCard', async () => ({ ok: false, status: 409, code: 'CARD_SECRET_USED' })],
        [User, 'create', async () => { created = true; return {}; }]
    ], async () => {
        const res = createRes();
        await controller.activateWithCard(createReq({ body: VALID_BODY }), res, assert.fail);
        assert.equal(res.statusCode, 409);
        assert.equal(res.body.code, 'CARD_SECRET_USED');
    });
    assert.equal(created, false);
});

test('激活：建号成功但核销失败时删掉空账号', async () => {
    let deletedFilter = null;
    const createdUser = { _id: 'web_13800138000', userId: '13800138000', role: 'user', tokenVersion: 0 };

    await withStubs([
        [cardSecret, 'inspectCard', async () => ({ ok: true, card: { categoryId: 'c1' } })],
        [User, 'findOne', () => ({ lean: async () => null })],
        [User, 'create', async () => createdUser],
        [User, 'deleteOne', async (filter) => { deletedFilter = filter; return { deletedCount: 1 }; }],
        [cardSecret, 'redeem', async () => ({ ok: false, status: 409, code: 'CARD_SECRET_USED' })]
    ], async () => {
        const res = createRes();
        await controller.activateWithCard(createReq({ body: VALID_BODY }), res, assert.fail);
        assert.equal(res.statusCode, 409);
        assert.equal(res.body.code, 'CARD_SECRET_USED');
    });

    assert.deepEqual(deletedFilter, { _id: 'web_13800138000' });
});

test('激活：成功时返回 201 + token + 首次额度', async () => {
    const createdUser = { _id: 'web_13800138000', userId: '13800138000', role: 'user', tokenVersion: 0 };

    await withStubs([
        [cardSecret, 'inspectCard', async () => ({ ok: true, card: { categoryId: 'c1' } })],
        [User, 'findOne', () => ({ lean: async () => null })],
        [User, 'create', async () => createdUser],
        [authService, 'generateRefreshToken', async () => 'refresh-token-1'],
        [cardSecret, 'redeem', async () => ({
            ok: true,
            categoryId: 'c1',
            categoryName: '学习通全包',
            addedTimes: 5,
            availableTimes: 5
        })]
    ], async () => {
        const res = createRes();
        await controller.activateWithCard(createReq({ body: VALID_BODY }), res, assert.fail);

        assert.equal(res.statusCode, 201);
        assert.equal(res.body.ok, true);
        assert.equal(res.body.data.refreshToken, 'refresh-token-1');
        assert.ok(res.body.data.token.split('.').length === 3, '应该签发 JWT');
        assert.equal(res.body.data.user.phone, '138****8000');
        assert.equal(res.body.data.user.role, 'user');
        assert.equal(res.body.data.quota.availableTimes, 5);
        assert.equal(res.body.data.quota.categoryName, '学习通全包');
    });
});

test('激活：手机号已注册返回 PHONE_ALREADY_REGISTERED', async () => {
    await withStubs([
        [cardSecret, 'inspectCard', async () => ({ ok: true, card: { categoryId: 'c1' } })],
        [User, 'findOne', () => ({ lean: async () => ({ _id: 'web_13800138000', userId: '13800138000' }) })]
    ], async () => {
        const res = createRes();
        await controller.activateWithCard(createReq({ body: VALID_BODY }), res, assert.fail);
        assert.equal(res.statusCode, 409);
        assert.equal(res.body.code, 'PHONE_ALREADY_REGISTERED');
    });
});

test('登录：只查 role=user，管理员账号不能被 C 端登录', async () => {
    let seenFilter = null;
    await withStubs([
        [User, 'findOne', (filter) => {
            seenFilter = filter;
            return { select: async () => null };
        }]
    ], async () => {
        const res = createRes();
        await controller.login(createReq({ body: { phone: '13800138000', password: 'passw0rd123' } }), res, assert.fail);
        assert.equal(res.statusCode, 401);
        assert.equal(res.body.code, 'INVALID_PASSWORD');
    });

    assert.equal(seenFilter.role, 'user');
    assert.equal(seenFilter.userId, '13800138000');
});

test('额度列表：过滤全零分类，并补上分类名', async () => {
    await withStubs([
        [CourseQuota, 'find', () => ({
            lean: async () => [
                { categoryId: 'c1', availableTimes: 2, heldTimes: 1, usedTimes: 3 },
                { categoryId: 'c2', availableTimes: 0, heldTimes: 0, usedTimes: 0 },
                { categoryId: 'c3', availableTimes: 0, heldTimes: 1, usedTimes: 0 }
            ]
        })],
        [CourseCategory, 'find', () => ({
            lean: async () => [
                { _id: 'c1', name: '学习通全包' },
                { _id: 'c3', name: '智慧树' }
            ]
        })]
    ], async () => {
        const res = createRes();
        await controller.listQuotas(createReq({}), res, assert.fail);

        assert.equal(res.statusCode, 200);
        assert.equal(res.body.data.length, 2, '全零的分类必须被过滤，冻结中的要保留');
        assert.deepEqual(res.body.data.map((item) => item.categoryName).sort(), ['学习通全包', '智慧树']);
        assert.equal(res.body.data.find((item) => item.categoryId === 'c1').availableTimes, 2);
    });
});

test('核销：重放时设置 Idempotent-Replay，并返回首次结果', async () => {
    await withStubs([
        [cardSecret, 'redeem', async () => ({
            ok: true,
            replay: true,
            categoryId: 'c1',
            categoryName: '学习通全包',
            addedTimes: 5,
            availableTimes: 8
        })]
    ], async () => {
        const res = createRes();
        await controller.redeemCode(createReq({
            body: { code: 'PXYB-A3K9-M2XT-7Q4W', idempotencyKey: 'idem-2' }
        }), res, assert.fail);

        assert.equal(res.statusCode, 200);
        assert.equal(res.headers['idempotent-replay'], 'true');
        assert.equal(res.body.data.addedTimes, 5);
        assert.equal(res.body.data.availableTimes, 8);
    });
});

test('核销：同一个幂等键换了用户时不能返回别人的核销结果', async () => {
    const original = {
        findOne: CardSecret.findOne,
        create: CardRedemption.create,
        redemptionFindOne: CardRedemption.findOne
    };

    CardSecret.findOne = () => ({
        lean: async () => ({
            _id: 'card-1',
            status: 'unused',
            remainingTimes: 5,
            expiresAt: null,
            totalTimes: 5,
            batchId: 'b1',
            categoryId: 'c1',
            categoryName: '学习通全包'
        })
    });
    CardRedemption.create = async () => {
        const error = new Error('duplicate key');
        error.code = 11000;
        throw error;
    };
    CardRedemption.findOne = () => ({
        lean: async () => ({
            userId: 'web_13900139000',
            status: 'committed',
            categoryId: 'c1',
            times: 5
        })
    });

    try {
        const result = await cardSecret.redeem({
            code: 'PXYB-A3K9-M2XT-7Q4W',
            userId: 'web_13800138000',
            idempotencyKey: 'shared-key'
        });

        assert.equal(result.ok, false);
        assert.equal(result.code, 'CONFLICT');
        assert.equal(result.availableTimes, undefined, '不能泄露别人的额度');
    } finally {
        CardSecret.findOne = original.findOne;
        CardRedemption.create = original.create;
        CardRedemption.findOne = original.redemptionFindOne;
    }
});
