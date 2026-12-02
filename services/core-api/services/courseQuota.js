/**
 * 次数额度：冻结、结算、释放。
 *
 * 与卡密核销一样，全部依赖单文档原子更新，不使用事务。
 * 唯一的防重锚点是 QuotaSettlement.tradeNo（一张订单最多结算一次）。
 */
const CourseQuota = require('../models/CourseQuota');
const CourseCategory = require('../models/CourseCategory');
const QuotaHold = require('../models/QuotaHold');
const QuotaSettlement = require('../models/QuotaSettlement');
const CourseOrder = require('../models/CourseOrder');
const CourseOrderBatch = require('../models/CourseOrderBatch');
const cardQuota = require('./cardQuota');
const logger = require('../utils/logger');

const PENDING_RECONCILE_MS = 10 * 60 * 1000;
// 对账租约，语义同 CardRedemption.reconcilingAt
const RECONCILE_LEASE_MS = 10 * 60 * 1000;

async function getQuota(userId, categoryId) {
    return CourseQuota.findOne({ userId: String(userId), categoryId: String(categoryId) }).lean();
}

/**
 * 列出用户还有意义的额度。
 *
 * 三个计数器全为 0 的分类不返回，否则前端会把全部分类都铺一遍。
 */
async function listQuotas(userId) {
    const rows = await CourseQuota.find({
        userId: String(userId),
        $or: [
            { availableTimes: { $gt: 0 } },
            { heldTimes: { $gt: 0 } },
            { usedTimes: { $gt: 0 } }
        ]
    }).sort({ updatedAt: -1 }).lean();

    if (!rows.length) return [];

    const categories = await CourseCategory.find({
        _id: { $in: rows.map((row) => row.categoryId) }
    }).select('name status').lean();
    const nameById = new Map(categories.map((item) => [String(item._id), item.name || '']));

    return rows.map((row) => ({
        categoryId: row.categoryId,
        categoryName: nameById.get(String(row.categoryId)) || '',
        availableTimes: row.availableTimes,
        heldTimes: row.heldTimes,
        usedTimes: row.usedTimes
    }));
}

/**
 * 下发订单前冻结额度。
 *
 * batchId 唯一：同一个提交批次重放时不会再扣一次。
 * 条件里带 availableTimes >= times，是唯一的并发闸门。
 */
async function holdForBatch({ userId, categoryId, batchId, times }) {
    const count = Number.parseInt(times, 10);
    if (!Number.isFinite(count) || count < 1) {
        return { ok: false, code: 'VALIDATION_FAILED' };
    }

    let hold;
    try {
        hold = await QuotaHold.create({
            userId: String(userId),
            categoryId: String(categoryId),
            batchId: String(batchId),
            times: count,
            status: 'pending',
            createdAt: Date.now()
        });
    } catch (error) {
        if (error && error.code === 11000) {
            const existing = await QuotaHold.findOne({ batchId: String(batchId) }).lean();
            // 记录被删掉或标失败，说明上一次冻结没成立（例如额度不足）。
            // 这时不能再当成「已冻结」放行，否则订单会不扣次数直接进队列。
            // 正在对账（携带租约）的冻结同样不能放行：对账可能正要把它退掉。
            if (!existing || existing.status === 'failed' || existing.reconcilingAt) {
                return { ok: false, code: 'CONFLICT' };
            }
            return { ok: true, duplicate: true, hold: existing };
        }
        throw error;
    }

    const quota = await CourseQuota.findOneAndUpdate(
        {
            userId: String(userId),
            categoryId: String(categoryId),
            availableTimes: { $gte: count }
        },
        {
            $inc: { availableTimes: -count, heldTimes: count },
            $set: { updatedAt: Date.now() }
        },
        { new: true }
    ).lean();

    if (!quota) {
        // 冻结没成立就把锚点删掉，用户充值后用同一个幂等键重试才能重新冻结。
        await QuotaHold.deleteOne({ _id: hold._id });
        return { ok: false, code: 'QUOTA_INSUFFICIENT' };
    }

    await QuotaHold.updateOne({ _id: hold._id }, { $set: { status: 'held' } });
    return { ok: true, hold, quota };
}

/**
 * 结算一笔订单。
 *
 * outcome 由 worker 按订单终态给出：
 *   Completed / Processing → committed
 *   Failed                 → released（次数退回可用）
 *   ReconcilePending / Unknown → 不调用，保持冻结等对账
 */
async function settleOrder({ tradeNo, batchId, userId, categoryId, outcome }) {
    if (!['committed', 'released'].includes(outcome)) {
        throw new Error(`Unsupported quota settlement outcome: ${outcome}`);
    }

    let settlement;
    try {
        settlement = await QuotaSettlement.create({
            tradeNo: String(tradeNo),
            batchId: String(batchId),
            userId: String(userId),
            categoryId: String(categoryId),
            outcome,
            applied: false,
            createdAt: Date.now()
        });
    } catch (error) {
        if (error && error.code === 11000) return { duplicate: true };
        throw error;
    }

    // hold 不存在说明这笔订单没有走过额度（例如额度上线前的老订单），
    // 只留结算凭据，不动计数器。
    const hold = await QuotaHold.findOneAndUpdate(
        { batchId: String(batchId), status: 'held', times: { $gt: 0 } },
        {
            $inc: { times: -1 },
            $push: { orderTradeNos: String(tradeNo) }
        },
        { new: true }
    ).lean();

    if (!hold) return { duplicate: false, applied: false };

    // 免登录站点用卡密直扣：同一套冻结/结算凭据，被扣的是 CardSecret 而不是 CourseQuota。
    if (cardQuota.isCardUserId(userId)) {
        const cardResult = await cardQuota.applySettlement({
            cardId: cardQuota.cardIdOf(userId),
            outcome
        });

        if (hold.times <= 0) {
            await QuotaHold.updateOne(
                { _id: hold._id },
                { $set: { status: 'settled', settledAt: Date.now() } }
            );
        }

        await QuotaSettlement.updateOne(
            { _id: settlement._id },
            {
                $set: {
                    applied: true,
                    appliedAt: Date.now(),
                    note: cardResult.applied ? '' : 'CARD_COUNTER_MISMATCH'
                }
            }
        );

        return { duplicate: false, applied: cardResult.applied };
    }

    const inc = outcome === 'committed'
        ? { heldTimes: -1, usedTimes: 1 }
        : { heldTimes: -1, availableTimes: 1 };

    await CourseQuota.updateOne(
        { userId: String(userId), categoryId: String(categoryId) },
        { $inc: inc, $set: { updatedAt: Date.now() } }
    );

    if (hold.times <= 0) {
        await QuotaHold.updateOne(
            { _id: hold._id },
            { $set: { status: 'settled', settledAt: Date.now() } }
        );
    }

    await QuotaSettlement.updateOne(
        { _id: settlement._id },
        { $set: { applied: true, appliedAt: Date.now() } }
    );

    return { duplicate: false, applied: true };
}

async function reconcileCardHold(hold) {
    const batch = await CourseOrderBatch.findOne({ batchId: hold.batchId }).select('orderCount').lean();
    const orders = await CourseOrder.find({ batchId: hold.batchId }).select('tradeNo').lean();
    const settled = hold.orderTradeNos || [];
    const persisted = new Set([...orders.map(order => order.tradeNo), ...settled]).size;
    const expected = batch?.orderCount ?? hold.times + settled.length;
    const missing = Math.max(0, expected - persisted);
    const claim = { _id: hold._id, reconcilingAt: hold.reconcilingAt, ordersFinalizedAt: null };

    if (missing > hold.times) {
        await QuotaHold.updateOne(claim, {
            $set: { reconcilingAt: null, failureCode: 'CARD_COUNTER_MISMATCH' }
        });
        return 'mismatched';
    }

    const refunded = missing > 0 && await cardQuota.refundHold({ hold, times: missing });
    if (missing && !refunded && (hold.status === 'held' || persisted)) {
        await QuotaHold.updateOne(claim, {
            $set: { reconcilingAt: null, failureCode: 'CARD_COUNTER_MISMATCH' }
        });
        return 'mismatched';
    }

    const now = Date.now();
    const completion = { ordersFinalizedAt: now, reconcilingAt: null, failureCode: '' };
    if (!persisted) {
        completion.status = 'failed';
        completion.failureCode = refunded || hold.ordersFinalizedAt === null
            ? 'ORDER_NOT_CREATED'
            : 'CARD_HOLD_UNVERIFIED';
        completion.settledAt = now;
    } else if (hold.status === 'pending') {
        completion.status = 'held';
    }

    const updated = await QuotaHold.findOneAndUpdate(
        { ...claim, times: { $gte: missing } },
        { $inc: { times: -missing }, $set: completion },
        { new: true }
    ).lean();
    if (!updated) return 'skipped';

    if (updated.status === 'held' && updated.times === 0) {
        await QuotaHold.updateOne({ _id: hold._id, status: 'held', times: 0 }, {
            $set: { status: 'settled', settledAt: now }
        });
    }
    // 旧版冻结没有扣次凭据，保留已退款凭据以拦住迟到的对账。
    if (!refunded || hold.ordersFinalizedAt !== undefined) await cardQuota.clearHoldReceipt(hold);
    if (refunded) return 'released';
    return completion.failureCode === 'CARD_HOLD_UNVERIFIED' ? 'mismatched' : 'promoted';
}

/** 卡密批次对账包含已冻结但只建成部分订单的情况。 */
async function reconcilePendingHolds({
    olderThanMs = PENDING_RECONCILE_MS,
    limit = 100,
    leaseMs = RECONCILE_LEASE_MS
} = {}) {
    const now = Date.now();
    const staleLease = [{ reconcilingAt: null }, { reconcilingAt: { $lt: now - leaseMs } }];
    const rows = await QuotaHold.find({
        createdAt: { $lt: now - olderThanMs },
        $and: [
            { $or: staleLease },
            { $or: [
                { status: 'pending' },
                { status: 'held', userId: /^card:/, ordersFinalizedAt: null }
            ] }
        ]
    })
        .sort({ createdAt: 1 })
        .limit(limit)
        .lean();

    let released = 0;
    let promoted = 0;
    let mismatched = 0;
    let skipped = 0;
    let errors = 0;

    for (const hold of rows) {
        const cardHold = cardQuota.isCardUserId(hold.userId);
        const claim = await QuotaHold.findOneAndUpdate(
            {
                _id: hold._id,
                status: hold.status,
                ...(cardHold ? { ordersFinalizedAt: null } : {}),
                $or: staleLease
            },
            { $set: { reconcilingAt: now } },
            { new: true }
        ).lean();
        if (!claim) {
            skipped += 1;
            continue;
        }

        try {
            if (cardHold) {
                const outcome = await reconcileCardHold(claim);
                if (outcome === 'released') released += 1;
                if (outcome === 'promoted') promoted += 1;
                if (outcome === 'mismatched') mismatched += 1;
                if (outcome === 'skipped') skipped += 1;
                continue;
            }

            const orderCount = await CourseOrder.countDocuments({ batchId: hold.batchId });
            if (orderCount === 0) {
                const refunded = await CourseQuota.findOneAndUpdate(
                    {
                        userId: hold.userId,
                        categoryId: hold.categoryId,
                        heldTimes: { $gte: hold.times }
                    },
                    {
                        $inc: { availableTimes: hold.times, heldTimes: -hold.times },
                        $set: { updatedAt: Date.now() }
                    },
                    { new: true }
                ).lean();

                if (!refunded) {
                    // 计数器里没有对应的冻结量，说明扣减从未发生（或已被别的路径退过）。
                    // 这时不能退次数，只能把冻结标死，留给运营核对。
                    await QuotaHold.updateOne(
                        { _id: hold._id },
                        {
                            $set: {
                                status: 'failed',
                                failureCode: 'QUOTA_COUNTER_MISMATCH',
                                settledAt: Date.now(),
                                reconcilingAt: null
                            }
                        }
                    );
                    mismatched += 1;
                    continue;
                }

                await QuotaHold.updateOne(
                    { _id: hold._id },
                    {
                        $set: {
                            status: 'failed',
                            failureCode: 'ORDER_NOT_CREATED',
                            settledAt: Date.now(),
                            reconcilingAt: null
                        }
                    }
                );
                released += 1;
                continue;
            }

            await QuotaHold.updateOne(
                { _id: hold._id },
                { $set: { status: 'held', reconcilingAt: null } }
            );
            promoted += 1;
        } catch (error) {
            errors += 1;
            logger.error('[CourseQuota] 冻结对账失败', {
                holdId: String(hold._id),
                batchId: hold.batchId,
                message: error?.message || String(error)
            });
        }
    }

    return { scanned: rows.length, released, promoted, mismatched, skipped, errors };
}

/**
 * 对账：补做「结算凭据已落库、额度计数器没动」的订单。
 *
 * settleOrder 的顺序是「凭证 → 扣冻结 → 动计数器 → 标记 applied」。
 * 进程在中间退出时，凭证的 applied 永远是 false，而 worker 重试会因为
 * tradeNo 唯一索引直接返回 duplicate，这笔订单的额度就再也不会结算。
 *
 * 是否已经扣过冻结，用 QuotaHold.orderTradeNos 判断——它和 `times: -1`
 * 是同一次原子更新写进去的，没有二义性。
 */
async function reconcilePendingSettlements({
    olderThanMs = PENDING_RECONCILE_MS,
    limit = 100,
    leaseMs = RECONCILE_LEASE_MS
} = {}) {
    const now = Date.now();
    const rows = await QuotaSettlement.find({
        applied: false,
        createdAt: { $lt: now - olderThanMs },
        $or: [{ reconcilingAt: null }, { reconcilingAt: { $lt: now - leaseMs } }]
    })
        .sort({ createdAt: 1 })
        .limit(limit)
        .lean();

    let appliedCount = 0;
    let mismatched = 0;
    let skipped = 0;
    let errors = 0;

    const finish = (id, note) => QuotaSettlement.updateOne(
        { _id: id, applied: false },
        { $set: { applied: true, appliedAt: Date.now(), reconcilingAt: null, note } }
    );

    for (const row of rows) {
        const claim = await QuotaSettlement.findOneAndUpdate(
            {
                _id: row._id,
                applied: false,
                $or: [{ reconcilingAt: null }, { reconcilingAt: { $lt: now - leaseMs } }]
            },
            { $set: { reconcilingAt: now } },
            { new: true }
        ).lean();
        if (!claim) {
            skipped += 1;
            continue;
        }

        try {
            const hold = await QuotaHold.findOne({ batchId: row.batchId }).lean();
            if (!hold) {
                // 额度上线前的老订单：没有冻结记录，凭证只是留档
                await finish(row._id, 'NO_HOLD');
                appliedCount += 1;
                continue;
            }

            const alreadyDecremented = Array.isArray(hold.orderTradeNos)
                && hold.orderTradeNos.includes(String(row.tradeNo));

            if (!alreadyDecremented) {
                const decremented = await QuotaHold.findOneAndUpdate(
                    { _id: hold._id, times: { $gt: 0 } },
                    {
                        $inc: { times: -1 },
                        $push: { orderTradeNos: String(row.tradeNo) }
                    },
                    { new: true }
                ).lean();

                if (!decremented) {
                    // 冻结已经结算完，凭证不能再动额度
                    await finish(row._id, 'HOLD_ALREADY_SETTLED');
                    mismatched += 1;
                    continue;
                }

                if (decremented.times <= 0 && hold.status === 'held') {
                    await QuotaHold.updateOne(
                        { _id: hold._id, status: 'held' },
                        { $set: { status: 'settled', settledAt: Date.now() } }
                    );
                }
            } else if (hold.status === 'held' && hold.times <= 0) {
                // 冻结早扣到 0，但 worker 死在「扣完 → 标 settled」之间
                await QuotaHold.updateOne(
                    { _id: hold._id, status: 'held' },
                    { $set: { status: 'settled', settledAt: Date.now() } }
                );
            }

            // 卡密直扣：冻结锚点已扣过，这里只需要把计数从 held 挪到 used / 可用。
            // 用 orderTradeNos 判断是否已扣的逻辑在卡模式下同样成立。
            if (cardQuota.isCardUserId(row.userId)) {
                const cardResult = await cardQuota.applySettlement({
                    cardId: cardQuota.cardIdOf(row.userId),
                    outcome: row.outcome
                });
                await finish(row._id, cardResult.applied ? '' : 'CARD_COUNTER_MISMATCH');
                if (cardResult.applied) appliedCount += 1;
                else mismatched += 1;
                continue;
            }

            const inc = row.outcome === 'committed'
                ? { heldTimes: -1, usedTimes: 1 }
                : { heldTimes: -1, availableTimes: 1 };

            const quota = await CourseQuota.findOneAndUpdate(
                {
                    userId: row.userId,
                    categoryId: row.categoryId,
                    heldTimes: { $gte: 1 }
                },
                { $inc: inc, $set: { updatedAt: Date.now() } },
                { new: true }
            ).lean();

            if (!quota) {
                await finish(row._id, 'QUOTA_COUNTER_MISMATCH');
                mismatched += 1;
                continue;
            }

            await finish(row._id, '');
            appliedCount += 1;
        } catch (error) {
            errors += 1;
            logger.error('[CourseQuota] 结算对账失败', {
                tradeNo: row.tradeNo,
                message: error?.message || String(error)
            });
        }
    }

    return { scanned: rows.length, applied: appliedCount, mismatched, skipped, errors };
}

module.exports = {
    PENDING_RECONCILE_MS,
    getQuota,
    listQuotas,
    holdForBatch,
    settleOrder,
    reconcilePendingHolds,
    reconcilePendingSettlements
};
