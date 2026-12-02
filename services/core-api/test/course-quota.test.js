const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'course-quota-unit-test-secret';

const courseQuota = require('../services/courseQuota');

test('hold rejects non-positive times before touching the database', async () => {
    const zero = await courseQuota.holdForBatch({
        userId: 'user-1', categoryId: 'cat-1', batchId: 'batch-1', times: 0
    });
    assert.equal(zero.ok, false);
    assert.equal(zero.code, 'VALIDATION_FAILED');

    const garbage = await courseQuota.holdForBatch({
        userId: 'user-1', categoryId: 'cat-1', batchId: 'batch-2', times: 'not-a-number'
    });
    assert.equal(garbage.ok, false);
    assert.equal(garbage.code, 'VALIDATION_FAILED');
});

test('settle refuses an outcome the ledger cannot represent', async () => {
    await assert.rejects(
        () => courseQuota.settleOrder({
            tradeNo: 'WK1', batchId: 'batch-1', userId: 'user-1',
            categoryId: 'cat-1', outcome: 'refunded'
        }),
        /Unsupported quota settlement outcome/
    );
});
