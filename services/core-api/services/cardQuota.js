/**
 * 卡密直扣（免登录下单）。
 *
 * 与「整卡入账」（services/cardSecret.redeem）的区别：
 *   - 整卡入账：一次核销把 N 次充进 CourseQuota，之后靠账号扣；
 *   - 直扣：站点不登录、不建号，卡就是凭证，每下单一次从卡上扣 1 次。
 *
 * 冻结 / 结算 / 退款复用 QuotaHold + QuotaSettlement 两张表，
 * 只是把「扣 CourseQuota」换成「扣 CardSecret」，userId 用 `card:<cardId>`。
 *
 * 为什么不新起一套表：QuotaHold.batchId 唯一索引已经是下单幂等的锚点，
 * QuotaSettlement.tradeNo 唯一索引已经是结算幂等的锚点，这两个不变量跟
 * 「钱从哪个池子扣」无关。换池子只需要换被扣的那张表。
 */
const CardSecret = require('../models/CardSecret');
const QuotaHold = require('../models/QuotaHold');
const {
    normalizeCode,
    hashCode
} = require('../utils/card-secret-code');

const CARD_USER_PREFIX = 'card:';

function cardUserId(cardId) {
    return `${CARD_USER_PREFIX}${String(cardId)}`;
}

function isCardUserId(userId) {
    return String(userId || '').startsWith(CARD_USER_PREFIX);
}

function cardIdOf(userId) {
    return String(userId || '').slice(CARD_USER_PREFIX.length);
}

/**
 * 卡是否还能用于下单。
 *
 * 判定只认 remainingTimes，不认 status：status 是展示与后台筛选用，
 * 并发下它可能滞后一次更新。「还有没有次数」必须以计数器为准。
 */
function cardErrorOf(card, needTimes = 1) {
    if (!card) return { status: 404, code: 'CARD_SECRET_NOT_FOUND' };
    if (card.status === 'void') return { status: 409, code: 'CARD_SECRET_VOIDED' };
    if (card.expiresAt && card.expiresAt <= Date.now()) {
        return { status: 410, code: 'CARD_SECRET_EXPIRED' };
    }
    const remaining = Number(card.remainingTimes) || 0;
    if (remaining <= 0) return { status: 409, code: 'CARD_SECRET_USED' };
    if (remaining < needTimes) return { status: 403, code: 'QUOTA_INSUFFICIENT' };
    return null;
}

/**
 * 只读预检：验证卡能用于这个平台、还剩几次。不扣卡。
 *
 * 前端「验证卡密」按钮与下单前置校验共用。
 */
async function inspectForOrder({ code, categoryId = '', needTimes = 1 }) {
    const body = normalizeCode(code);
    if (!body) return { ok: false, status: 404, code: 'CARD_SECRET_NOT_FOUND' };

    const card = await CardSecret.findOne({ codeHash: hashCode(body) }).lean();
    const error = cardErrorOf(card, needTimes);
    if (error) return { ok: false, ...error };

    if (categoryId && String(card.categoryId) !== String(categoryId)) {
        return { ok: false, status: 400, code: 'CARD_SECRET_CATEGORY_MISMATCH' };
    }

    return { ok: true, card };
}

/**
 * 下单前冻结次数。
 *
 * 顺序与 courseQuota.holdForBatch 完全一致：
 *   插冻结锚点（batchId 唯一） → 原子扣卡 → 标 held。
 *
 * 扣卡条件里同时带 remainingTimes >= n 与过期判断，
 * 并发下同一张卡的最后一次只会被一个人抢到。
 */
async function holdForCard({ code, categoryId, batchId, times }) {
    const count = Number.parseInt(times, 10);
    if (!Number.isFinite(count) || count < 1) {
        return { ok: false, status: 400, code: 'VALIDATION_FAILED' };
    }

    const peek = await inspectForOrder({ code, categoryId, needTimes: count });
    if (!peek.ok) return peek;

    const card = peek.card;
    const userId = cardUserId(card._id);

    let hold;
    try {
        hold = await QuotaHold.create({
            userId,
            categoryId: String(categoryId),
            batchId: String(batchId),
            times: count,
            status: 'pending',
            createdAt: Date.now()
        });
    } catch (error) {
        if (error && error.code === 11000) {
            const existing = await QuotaHold.findOne({ batchId: String(batchId) }).lean();
            // 与 holdForBatch 同样的口径：失败或正在对账的锚点不能当成「已冻结」放行，
            // 否则订单会不扣次数直接进队列。
            if (!existing || existing.status === 'failed' || existing.reconcilingAt) {
                return { ok: false, status: 409, code: 'CONFLICT' };
            }
            return { ok: true, duplicate: true, hold: existing, card, userId };
        }
        throw error;
    }

    const now = Date.now();
    const claimed = await CardSecret.findOneAndUpdate(
        {
            _id: card._id,
            remainingTimes: { $gte: count },
            status: { $in: ['unused', 'partially_used'] },
            $or: [{ expiresAt: null }, { expiresAt: { $gt: now } }]
        },
        {
            $inc: { remainingTimes: -count, heldTimes: count },
            $set: { status: 'partially_used', lastUsedAt: now }
        },
        { new: true }
    ).lean();

    if (!claimed) {
        // 冻结没成立就删掉锚点：用户换小一点的课时或充值后用同一个幂等键重试才能重新冻结。
        // 不能标 failed——重放时会被当成「已冻结」放行。
        await QuotaHold.deleteOne({ _id: hold._id });
        const latest = await CardSecret.findById(card._id).lean();
        const latestError = cardErrorOf(latest, count) || { status: 409, code: 'CONFLICT' };
        return { ok: false, ...latestError };
    }

    await QuotaHold.updateOne({ _id: hold._id }, { $set: { status: 'held' } });

    // remainingTimes 归零时状态收口成 used；这一步失败不影响判定（判定只看计数器）。
    if (claimed.remainingTimes <= 0) {
        await markUsedIfExhausted(claimed._id);
    }

    return { ok: true, hold, card: claimed, userId, remainingTimes: claimed.remainingTimes };
}

async function markUsedIfExhausted(cardId) {
    await CardSecret.updateOne(
        { _id: cardId, remainingTimes: 0, status: { $ne: 'void' } },
        { $set: { status: 'used' } }
    ).catch(() => {});
}

/**
 * 按单结算：worker 判定订单终态后调用。
 *
 * - committed：冻结转为已用（heldTimes -1）
 * - released：冻结退回可用（heldTimes -1，remainingTimes +1）
 *
 * 条件里带 heldTimes >= 1：冻结从未真正扣过时，绝不能凭空加次数。
 */
async function applySettlement({ cardId, outcome }) {
    if (!cardId) return { applied: false };
    if (!['committed', 'released'].includes(outcome)) {
        throw new Error(`Unsupported quota settlement outcome: ${outcome}`);
    }

    const inc = outcome === 'committed'
        ? { heldTimes: -1 }
        : { heldTimes: -1, remainingTimes: 1 };

    const updated = await CardSecret.findOneAndUpdate(
        { _id: cardId, heldTimes: { $gte: 1 } },
        { $inc: inc, $set: { lastUsedAt: Date.now() } },
        { new: true }
    ).lean();

    if (!updated) return { applied: false };

    if (outcome === 'released') {
        // 退回次数后这张卡必然「用过」，used 要退回 partially_used 才能继续下单。
        // 已作废的卡保持 void，不在这里复活。
        await CardSecret.updateOne(
            { _id: cardId, status: 'used' },
            { $set: { status: 'partially_used' } }
        ).catch(() => {});
    } else {
        await markUsedIfExhausted(cardId);
    }

    return { applied: true, card: updated };
}

/**
 * 建单失败时整批退回冻结（对账用）。
 * 与 applySettlement 的区别：一次退 N 次，不走 QuotaSettlement（那是以单为粒度）。
 */
async function refundHold({ cardId, times }) {
    const count = Number.parseInt(times, 10);
    if (!cardId || !Number.isFinite(count) || count < 1) return false;

    const updated = await CardSecret.findOneAndUpdate(
        { _id: cardId, heldTimes: { $gte: count } },
        { $inc: { heldTimes: -count, remainingTimes: count } },
        { new: true }
    ).lean();
    if (!updated) return false;

    await CardSecret.updateOne(
        { _id: cardId, status: 'used' },
        { $set: { status: 'partially_used' } }
    ).catch(() => {});

    return true;
}

/** 前端展示用：把卡压成不含明文的摘要。 */
function cardView(card) {
    if (!card) return null;
    return {
        categoryId: String(card.categoryId || ''),
        categoryName: card.categoryName || '',
        totalTimes: Number(card.totalTimes) || 0,
        remainingTimes: Number(card.remainingTimes) || 0,
        heldTimes: Number(card.heldTimes) || 0,
        expiresAt: card.expiresAt || null,
        suffix: card.codeSuffix || ''
    };
}

module.exports = {
    CARD_USER_PREFIX,
    cardUserId,
    isCardUserId,
    cardIdOf,
    cardErrorOf,
    inspectForOrder,
    holdForCard,
    applySettlement,
    refundHold,
    cardView
};
