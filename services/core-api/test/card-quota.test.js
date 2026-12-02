const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'card-quota-unit-test-secret';
process.env.CORE_CARD_SECRET_PEPPER = process.env.CORE_CARD_SECRET_PEPPER || 'card-quota-unit-test-pepper';

const cardQuota = require('../services/cardQuota');
const CardSecret = require('../models/CardSecret');
const QuotaHold = require('../models/QuotaHold');
const { normalizeCode, hashCode } = require('../utils/card-secret-code');

const CODE = 'PXYB-7K3M-9QXT-2WHD';
const BODY = normalizeCode(CODE);

const leanValue = (value) => ({ lean: async () => value });

function withStubs(stubs, body) {
    const originals = stubs.map(([target, key]) => [target, key, target[key]]);
    for (const [target, key, value] of stubs) target[key] = value;
    return Promise.resolve()
        .then(body)
        .finally(() => {
            for (const [target, key, value] of originals) target[key] = value;
        });
}

function makeCard(overrides = {}) {
    return {
        _id: 'card-1',
        codeHash: hashCode(BODY),
        codeSuffix: '2WHD',
        batchId: 'batch-1',
        categoryId: 'cat-1',
        categoryName: '学习通全包',
        totalTimes: 3,
        remainingTimes: 3,
        heldTimes: 0,
        status: 'unused',
        expiresAt: null,
        ...overrides
    };
}

test('card user id round-trips through the prefix helpers', () => {
    const userId = cardQuota.cardUserId('abc123');
    assert.equal(userId, 'card:abc123');
    assert.equal(cardQuota.isCardUserId(userId), true);
    assert.equal(cardQuota.cardIdOf(userId), 'abc123');
    assert.equal(cardQuota.isCardUserId('web_13800138000'), false);
});

test('cardErrorOf only trusts the counter, not the status label', () => {
    assert.equal(cardQuota.cardErrorOf(null).code, 'CARD_SECRET_NOT_FOUND');
    assert.equal(cardQuota.cardErrorOf(makeCard({ status: 'void' })).code, 'CARD_SECRET_VOIDED');
    assert.equal(
        cardQuota.cardErrorOf(makeCard({ expiresAt: Date.now() - 1000 })).code,
        'CARD_SECRET_EXPIRED'
    );
    assert.equal(
        cardQuota.cardErrorOf(makeCard({ remainingTimes: 0, status: 'unused' })).code,
        'CARD_SECRET_USED'
    );
    // 状态还写着 unused，但只剩 1 次要下 3 门课，也必须挡住。
    assert.equal(
        cardQuota.cardErrorOf(makeCard({ remainingTimes: 1 }), 3).code,
        'QUOTA_INSUFFICIENT'
    );
    assert.equal(cardQuota.cardErrorOf(makeCard({ status: 'partially_used' })), null);
});

test('hold refuses a card from another platform before touching counters', async () => {
    await withStubs([
        [CardSecret, 'findOne', () => leanValue(makeCard())]
    ], async () => {
        const result = await cardQuota.holdForCard({
            code: CODE,
            categoryId: 'cat-2',
            batchId: 'batch-x',
            times: 1
        });
        assert.equal(result.ok, false);
        assert.equal(result.code, 'CARD_SECRET_CATEGORY_MISMATCH');
        assert.equal(result.status, 400);
    });
});

test('hold decrements remaining and freezes the same amount', async () => {
    let capturedUpdate = null;
    await withStubs([
        [CardSecret, 'findOne', () => leanValue(makeCard())],
        [QuotaHold, 'create', async (doc) => ({ _id: 'hold-1', ...doc })],
        [QuotaHold, 'updateOne', async () => ({ matchedCount: 1, modifiedCount: 1 })],
        [CardSecret, 'updateOne', async () => ({ modifiedCount: 0 })],
        [CardSecret, 'findOneAndUpdate', (filter, update) => {
            capturedUpdate = { filter, update };
            return leanValue(makeCard({ remainingTimes: 2, heldTimes: 1, status: 'partially_used' }));
        }]
    ], async () => {
        const result = await cardQuota.holdForCard({
            code: CODE,
            categoryId: 'cat-1',
            batchId: 'batch-1',
            times: 1
        });

        assert.equal(result.ok, true);
        assert.equal(result.userId, 'card:card-1');
        assert.equal(result.remainingTimes, 2);
        assert.equal(capturedUpdate.update.$inc.remainingTimes, -1);
        assert.equal(capturedUpdate.update.$inc.heldTimes, 1);
        assert.equal(capturedUpdate.update.$set['orderHolds.hold-1'], 'held');
        // 并发闸门：扣减条件里必须同时有限额与状态
        assert.deepEqual(capturedUpdate.filter.remainingTimes, { $gte: 1 });
        assert.deepEqual(capturedUpdate.filter.status, { $in: ['unused', 'partially_used', 'used'] });
        assert.equal(capturedUpdate.filter.categoryId, 'cat-1');
    });
});

test('hold deletes the anchor when the conditional update loses the race', async () => {
    let deletedHoldId = '';
    await withStubs([
        [CardSecret, 'findOne', () => leanValue(makeCard())],
        [QuotaHold, 'create', async (doc) => ({ _id: 'hold-1', ...doc })],
        [CardSecret, 'findOneAndUpdate', () => leanValue(null)],
        [CardSecret, 'findById', () => leanValue(makeCard({ remainingTimes: 0, status: 'used' }))],
        [QuotaHold, 'deleteOne', async (filter) => {
            deletedHoldId = String(filter._id);
            return { deletedCount: 1 };
        }]
    ], async () => {
        const result = await cardQuota.holdForCard({
            code: CODE,
            categoryId: 'cat-1',
            batchId: 'batch-1',
            times: 1
        });

        assert.equal(result.ok, false);
        assert.equal(result.code, 'CARD_SECRET_USED');
        // 锚点必须删掉，否则用户换了课再用同一个幂等键会被当成「已冻结」白拿一单
        assert.equal(deletedHoldId, 'hold-1');
    });
});

test('committed settlement only releases the freeze, never refunds', async () => {
    const updates = [];
    await withStubs([
        [CardSecret, 'findOneAndUpdate', (filter, update) => {
            updates.push({ filter, update });
            return leanValue(makeCard({ remainingTimes: 0, heldTimes: 0, status: 'partially_used' }));
        }],
        [CardSecret, 'updateOne', async () => ({ modifiedCount: 1 })]
    ], async () => {
        const result = await cardQuota.applySettlement({ cardId: 'card-1', outcome: 'committed' });
        assert.equal(result.applied, true);
        assert.equal(updates[0].update.$inc.heldTimes, -1);
        assert.equal(updates[0].update.$inc.remainingTimes, undefined);
        // 护栏：冻结为 0 时不能凭空扣
        assert.deepEqual(updates[0].filter.heldTimes, { $gte: 1 });
    });
});

test('released settlement puts the time back and revives a used card', async () => {
    const updates = [];
    await withStubs([
        [CardSecret, 'findOneAndUpdate', (filter, update) => {
            updates.push({ filter, update });
            return leanValue(makeCard({ remainingTimes: 1, heldTimes: 0, status: 'used' }));
        }],
        [CardSecret, 'updateOne', async () => ({ modifiedCount: 1 })]
    ], async () => {
        const result = await cardQuota.applySettlement({ cardId: 'card-1', outcome: 'released' });
        assert.equal(result.applied, true);
        assert.equal(updates[0].update.$inc.remainingTimes, 1);
        assert.equal(updates[0].update.$inc.heldTimes, -1);
    });
});

test('settlement is a no-op when the freeze was never applied', async () => {
    await withStubs([
        [CardSecret, 'findOneAndUpdate', () => leanValue(null)]
    ], async () => {
        const result = await cardQuota.applySettlement({ cardId: 'card-1', outcome: 'released' });
        assert.equal(result.applied, false);
    });
});

test('refundHold moves a batch of frozen times back at once', async () => {
    let captured = null;
    await withStubs([
        [CardSecret, 'findOneAndUpdate', (filter, update) => {
            captured = { filter, update };
            return leanValue(makeCard({ remainingTimes: 4, heldTimes: 0 }));
        }],
        [CardSecret, 'updateOne', async () => ({ modifiedCount: 0 })]
    ], async () => {
        const hold = { _id: 'hold-1', userId: 'card:card-1', status: 'held', ordersFinalizedAt: null };
        const ok = await cardQuota.refundHold({ hold, times: 3 });
        assert.equal(ok, true);
        assert.equal(captured.update.$inc.remainingTimes, 3);
        assert.equal(captured.update.$inc.heldTimes, -3);
        assert.deepEqual(captured.filter.heldTimes, { $gte: 3 });
        assert.equal(captured.filter['orderHolds.hold-1'], 'held');
        assert.equal(captured.update.$set['orderHolds.hold-1'], 'released');
    });
});
