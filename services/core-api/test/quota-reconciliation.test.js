const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'quota-reconcile-unit-test-secret';

const cardSecret = require('../services/cardSecret');
const courseQuota = require('../services/courseQuota');
const reconciliation = require('../services/quotaReconciliation');

const CardRedemption = require('../models/CardRedemption');
const CardSecret = require('../models/CardSecret');
const CourseQuota = require('../models/CourseQuota');
const CourseOrder = require('../models/CourseOrder');
const QuotaHold = require('../models/QuotaHold');
const QuotaSettlement = require('../models/QuotaSettlement');

/** 模拟 mongoose 的链式查询：find().sort().limit().lean() */
const chain = (rows) => ({
    sort: () => ({
        limit: () => ({
            lean: async () => rows
        })
    })
});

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

test('concurrent runs collapse into one, so quota is never credited twice', async () => {
    const originals = {
        redemptions: cardSecret.reconcilePendingRedemptions,
        holds: courseQuota.reconcilePendingHolds,
        settlements: courseQuota.reconcilePendingSettlements
    };

    let started = 0;
    cardSecret.reconcilePendingRedemptions = async () => {
        started += 1;
        await new Promise((resolve) => setTimeout(resolve, 30));
        return { scanned: 0, fixed: 0, failed: 0, skipped: 0, errors: 0 };
    };
    courseQuota.reconcilePendingHolds = async () => ({ scanned: 0, released: 0, promoted: 0 });
    courseQuota.reconcilePendingSettlements = async () => ({ scanned: 0, applied: 0 });

    try {
        const [first, second] = await Promise.all([
            reconciliation.runQuotaReconciliation({ trigger: 'cron' }),
            reconciliation.runQuotaReconciliation({ trigger: 'manual' })
        ]);

        assert.equal(started, 1);
        assert.equal(first.skipped, undefined);
        assert.equal(second.skipped, true);
        assert.equal(second.reason, 'already-running');
        assert.equal(reconciliation.isRunning(), false, 'lock must be released after the run');
    } finally {
        cardSecret.reconcilePendingRedemptions = originals.redemptions;
        courseQuota.reconcilePendingHolds = originals.holds;
        courseQuota.reconcilePendingSettlements = originals.settlements;
    }
});

test('a section failure does not stop the other two', async () => {
    const originals = {
        redemptions: cardSecret.reconcilePendingRedemptions,
        holds: courseQuota.reconcilePendingHolds,
        settlements: courseQuota.reconcilePendingSettlements
    };

    cardSecret.reconcilePendingRedemptions = async () => {
        throw new Error('mongo timeout');
    };
    let holdsRan = false;
    courseQuota.reconcilePendingHolds = async () => {
        holdsRan = true;
        return { scanned: 0, released: 0, promoted: 0 };
    };
    courseQuota.reconcilePendingSettlements = async () => ({ scanned: 0, applied: 0 });

    try {
        const result = await reconciliation.runQuotaReconciliation();
        assert.equal(result.sections.redemptions, null);
        assert.equal(result.errors.length, 1);
        assert.equal(result.errors[0].section, 'redemptions');
        assert.equal(holdsRan, true);
    } finally {
        cardSecret.reconcilePendingRedemptions = originals.redemptions;
        courseQuota.reconcilePendingHolds = originals.holds;
        courseQuota.reconcilePendingSettlements = originals.settlements;
    }
});

test('redemption reconcile credits quota when the card was really claimed by that user', async () => {
    const row = { _id: 'red-1', userId: 'user-1', codeId: 'code-1', createdAt: Date.now() - 3600_000 };
    const quotaCalls = [];
    const redemptionUpdates = [];

    await withStubs([
        [CardRedemption, 'find', () => chain([row])],
        [CardRedemption, 'findOneAndUpdate', () => leanValue({ ...row, reconcilingAt: Date.now() })],
        [CardRedemption, 'updateOne', async (filter, update) => {
            redemptionUpdates.push({ filter, update });
        }],
        [CardSecret, 'findById', () => leanValue({ status: 'used', firstUsedBy: 'user-1', totalTimes: 5, categoryId: 'cat-1' })],
        [CourseQuota, 'findOneAndUpdate', async (filter, update) => {
            quotaCalls.push({ filter, update });
            return { availableTimes: 5 };
        }]
    ], async () => {
        const result = await cardSecret.reconcilePendingRedemptions();
        assert.deepEqual(
            { scanned: result.scanned, fixed: result.fixed, failed: result.failed, errors: result.errors },
            { scanned: 1, fixed: 1, failed: 0, errors: 0 }
        );
    });

    assert.equal(quotaCalls.length, 1);
    assert.equal(quotaCalls[0].update.$inc.availableTimes, 5);
    assert.equal(redemptionUpdates.length, 1);
    assert.equal(redemptionUpdates[0].update.$set.status, 'committed');
    assert.equal(redemptionUpdates[0].update.$set.reconcilingAt, null);
});

test('redemption reconcile fails the row when the card never got claimed', async () => {
    const row = { _id: 'red-2', userId: 'user-1', codeId: 'code-2', createdAt: Date.now() - 3600_000 };
    let quotaTouched = false;
    const updates = [];

    await withStubs([
        [CardRedemption, 'find', () => chain([row])],
        [CardRedemption, 'findOneAndUpdate', () => leanValue({ ...row, reconcilingAt: Date.now() })],
        [CardRedemption, 'updateOne', async (filter, update) => { updates.push(update); }],
        [CardSecret, 'findById', () => leanValue({ status: 'unused', totalTimes: 5, categoryId: 'cat-1' })],
        [CourseQuota, 'findOneAndUpdate', async () => { quotaTouched = true; }]
    ], async () => {
        const result = await cardSecret.reconcilePendingRedemptions();
        assert.equal(result.fixed, 0);
        assert.equal(result.failed, 1);
    });

    assert.equal(quotaTouched, false, 'an unclaimed card must never move quota');
    assert.equal(updates[0].$set.status, 'failed');
    assert.equal(updates[0].$set.failureCode, 'REDEMPTION_NOT_APPLIED');
});

test('a row claimed by another worker is skipped, not re-credited', async () => {
    const row = { _id: 'red-3', userId: 'user-1', codeId: 'code-3', createdAt: Date.now() - 3600_000 };
    let quotaTouched = false;

    await withStubs([
        [CardRedemption, 'find', () => chain([row])],
        // 另一个 worker 抢先写进了租约
        [CardRedemption, 'findOneAndUpdate', () => leanValue(null)],
        [CardRedemption, 'updateOne', async () => {
            throw new Error('should not write when the claim is lost');
        }],
        [CardSecret, 'findById', () => leanValue({ status: 'used', firstUsedBy: 'user-1', totalTimes: 1 })],
        [CourseQuota, 'findOneAndUpdate', async () => { quotaTouched = true; }]
    ], async () => {
        const result = await cardSecret.reconcilePendingRedemptions();
        assert.equal(result.skipped, 1);
        assert.equal(result.fixed, 0);
        assert.equal(result.failed, 0);
    });

    assert.equal(quotaTouched, false);
});

test('hold reconcile refunds only when the hold actually took the quota', async () => {
    const hold = {
        _id: 'hold-1', userId: 'user-1', categoryId: 'cat-1', batchId: 'batch-1',
        times: 3, status: 'pending', createdAt: Date.now() - 3600_000
    };
    const quotaCalls = [];
    const holdUpdates = [];

    await withStubs([
        [QuotaHold, 'find', () => chain([hold])],
        [QuotaHold, 'findOneAndUpdate', () => leanValue({ ...hold, reconcilingAt: Date.now() })],
        [QuotaHold, 'updateOne', async (filter, update) => { holdUpdates.push(update); }],
        [CourseOrder, 'countDocuments', async () => 0],
        [CourseQuota, 'findOneAndUpdate', (filter, update) => {
            quotaCalls.push({ filter, update });
            return leanValue({ availableTimes: 3 });
        }]
    ], async () => {
        const result = await courseQuota.reconcilePendingHolds();
        assert.equal(result.released, 1);
        assert.equal(result.mismatched, 0);
    });

    assert.deepEqual(quotaCalls[0].filter.heldTimes, { $gte: 3 });
    assert.deepEqual(quotaCalls[0].update.$inc, { availableTimes: 3, heldTimes: -3 });
    assert.equal(holdUpdates[0].$set.failureCode, 'ORDER_NOT_CREATED');
});

test('hold reconcile refuses to refund when the counters do not hold the quota', async () => {
    const hold = {
        _id: 'hold-2', userId: 'user-1', categoryId: 'cat-1', batchId: 'batch-2',
        times: 2, status: 'pending', createdAt: Date.now() - 3600_000
    };
    const holdUpdates = [];

    await withStubs([
        [QuotaHold, 'find', () => chain([hold])],
        [QuotaHold, 'findOneAndUpdate', () => leanValue({ ...hold, reconcilingAt: Date.now() })],
        [QuotaHold, 'updateOne', async (filter, update) => { holdUpdates.push(update); }],
        [CourseOrder, 'countDocuments', async () => 0],
        // 条件更新没命中：heldTimes 里没有这笔冻结
        [CourseQuota, 'findOneAndUpdate', () => leanValue(null)]
    ], async () => {
        const result = await courseQuota.reconcilePendingHolds();
        assert.equal(result.released, 0);
        assert.equal(result.mismatched, 1);
    });

    assert.equal(holdUpdates[0].$set.failureCode, 'QUOTA_COUNTER_MISMATCH');
});

test('hold reconcile promotes the hold when the order exists', async () => {
    const hold = {
        _id: 'hold-3', userId: 'user-1', categoryId: 'cat-1', batchId: 'batch-3',
        times: 1, status: 'pending', createdAt: Date.now() - 3600_000
    };
    const holdUpdates = [];
    let quotaTouched = false;

    await withStubs([
        [QuotaHold, 'find', () => chain([hold])],
        [QuotaHold, 'findOneAndUpdate', () => leanValue({ ...hold, reconcilingAt: Date.now() })],
        [QuotaHold, 'updateOne', async (filter, update) => { holdUpdates.push({ filter, update }); }],
        [CourseOrder, 'countDocuments', async () => 1],
        [CourseQuota, 'findOneAndUpdate', async () => { quotaTouched = true; }]
    ], async () => {
        const result = await courseQuota.reconcilePendingHolds();
        assert.equal(result.promoted, 1);
    });

    assert.equal(quotaTouched, false);
    assert.equal(holdUpdates[0].update.$set.status, 'held');
});

test('settlement reconcile applies a committed order that crashed after the receipt', async () => {
    const settlement = {
        _id: 'set-1', tradeNo: 'WK-1', batchId: 'batch-1', userId: 'user-1',
        categoryId: 'cat-1', outcome: 'committed', applied: false,
        createdAt: Date.now() - 3600_000
    };
    const hold = {
        _id: 'hold-1', batchId: 'batch-1', status: 'held',
        times: 0, orderTradeNos: ['WK-1']
    };
    const quotaCalls = [];
    const settlementUpdates = [];
    let holdDecremented = false;

    await withStubs([
        [QuotaSettlement, 'find', () => chain([settlement])],
        [QuotaSettlement, 'findOneAndUpdate', () => leanValue({ ...settlement, reconcilingAt: Date.now() })],
        [QuotaSettlement, 'updateOne', async (filter, update) => { settlementUpdates.push(update); }],
        [QuotaHold, 'findOne', () => leanValue(hold)],
        [QuotaHold, 'findOneAndUpdate', () => { holdDecremented = true; return leanValue(null); }],
        [QuotaHold, 'updateOne', async () => {}],
        [CourseQuota, 'findOneAndUpdate', (filter, update) => {
            quotaCalls.push({ filter, update });
            return leanValue({ heldTimes: 0 });
        }]
    ], async () => {
        const result = await courseQuota.reconcilePendingSettlements();
        assert.equal(result.applied, 1);
        assert.equal(result.mismatched, 0);
    });

    assert.equal(holdDecremented, false, 'hold already took this trade; do not decrement twice');
    assert.deepEqual(quotaCalls[0].update.$inc, { heldTimes: -1, usedTimes: 1 });
    assert.equal(settlementUpdates[0].$set.applied, true);
});

test('settlement reconcile decrements the hold when the trade was never taken', async () => {
    const settlement = {
        _id: 'set-2', tradeNo: 'WK-2', batchId: 'batch-2', userId: 'user-1',
        categoryId: 'cat-1', outcome: 'released', applied: false,
        createdAt: Date.now() - 3600_000
    };
    const hold = {
        _id: 'hold-2', batchId: 'batch-2', status: 'held',
        times: 1, orderTradeNos: []
    };
    const holdUpdates = [];
    const quotaCalls = [];

    await withStubs([
        [QuotaSettlement, 'find', () => chain([settlement])],
        [QuotaSettlement, 'findOneAndUpdate', () => leanValue({ ...settlement, reconcilingAt: Date.now() })],
        [QuotaSettlement, 'updateOne', async () => {}],
        [QuotaHold, 'findOne', () => leanValue(hold)],
        [QuotaHold, 'findOneAndUpdate', (filter, update) => {
            holdUpdates.push({ filter, update });
            return leanValue({ ...hold, times: 0 });
        }],
        [QuotaHold, 'updateOne', async () => {}],
        [CourseQuota, 'findOneAndUpdate', (filter, update) => {
            quotaCalls.push({ filter, update });
            return leanValue({ heldTimes: 0 });
        }]
    ], async () => {
        const result = await courseQuota.reconcilePendingSettlements();
        assert.equal(result.applied, 1);
    });

    assert.equal(holdUpdates[0].update.$inc.times, -1);
    assert.deepEqual(holdUpdates[0].update.$push, { orderTradeNos: 'WK-2' });
    assert.deepEqual(quotaCalls[0].update.$inc, { heldTimes: -1, availableTimes: 1 });
});

test('settlement reconcile stops at a mismatched counter instead of inflating usage', async () => {
    const settlement = {
        _id: 'set-3', tradeNo: 'WK-3', batchId: 'batch-3', userId: 'user-1',
        categoryId: 'cat-1', outcome: 'committed', applied: false,
        createdAt: Date.now() - 3600_000
    };
    const settlementUpdates = [];

    await withStubs([
        [QuotaSettlement, 'find', () => chain([settlement])],
        [QuotaSettlement, 'findOneAndUpdate', () => leanValue({ ...settlement, reconcilingAt: Date.now() })],
        [QuotaSettlement, 'updateOne', async (filter, update) => { settlementUpdates.push(update); }],
        [QuotaHold, 'findOne', () => leanValue({ _id: 'hold-3', batchId: 'batch-3', status: 'held', times: 1, orderTradeNos: ['WK-3'] })],
        [QuotaHold, 'findOneAndUpdate', () => leanValue(null)],
        [QuotaHold, 'updateOne', async () => {}],
        [CourseQuota, 'findOneAndUpdate', () => leanValue(null)]
    ], async () => {
        const result = await courseQuota.reconcilePendingSettlements();
        assert.equal(result.applied, 0);
        assert.equal(result.mismatched, 1);
    });

    assert.equal(settlementUpdates[0].$set.note, 'QUOTA_COUNTER_MISMATCH');
    assert.equal(settlementUpdates[0].$set.applied, true, 'a mismatched receipt must not stay pending forever');
});
