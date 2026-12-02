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
const logger = require('../utils/logger');
const {
    normalizeCode,
    hashCode
} = require('../utils/card-secret-code');

const CARD_USER_PREFIX = 'card:';
const ORDER_WRITE_WINDOW_MS = 2 * 60 * 1000;

function cardUserId(cardId) {
    return `${CARD_USER_PREFIX}${String(cardId)}`;
}

function isCardUserId(userId) {
    return String(userId || '').startsWith(CARD_USER_PREFIX);
}

function cardIdOf(userId) {
    return String(userId || '').slice(CARD_USER_PREFIX.length);
}

async function findCardByCode(code) {
    const body = normalizeCode(code);
    return body ? CardSecret.findOne({ codeHash: hashCode(body) }).lean() : null;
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
    if (card.status === 'expired' || (card.expiresAt && card.expiresAt <= Date.now())) {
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
    const card = await findCardByCode(code);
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
 * 只有创建冻结记录的请求可写订单。扣卡时同时记录是哪一批扣的，
 * 供对账区分「冻结记录已建」与「卡上的次数已经扣了」。
 */
async function holdForCard({ code, categoryId, batchId, times }) {
    const count = Number.parseInt(times, 10);
    if (!Number.isFinite(count) || count < 1) {
        return { ok: false, status: 400, code: 'VALIDATION_FAILED' };
    }

    const peek = await inspectForOrder({ code, categoryId, needTimes: count });
    if (!peek.ok) {
        if (peek.code !== 'CARD_SECRET_USED' && peek.code !== 'QUOTA_INSUFFICIENT') return peek;
        const inFlight = await QuotaHold.exists({
            batchId: String(batchId),
            status: { $in: ['pending', 'held', 'settled'] }
        });
        return inFlight ? { ok: false, status: 409, code: 'CONFLICT' } : peek;
    }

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
        if (error?.code === 11000) return { ok: false, status: 409, code: 'CONFLICT' };
        throw error;
    }

    const now = Date.now();
    // 已超出请求建单窗口时，交给更晚运行的冻结对账收口。
    if (now - hold.createdAt >= ORDER_WRITE_WINDOW_MS) {
        return { ok: false, status: 409, code: 'CONFLICT' };
    }
    const claimed = await CardSecret.findOneAndUpdate(
        {
            _id: card._id,
            remainingTimes: { $gte: count },
            status: { $in: ['unused', 'partially_used', 'used'] },
            categoryId: String(categoryId),
            $or: [{ expiresAt: null }, { expiresAt: { $gt: now } }]
        },
        {
            $inc: { remainingTimes: -count, heldTimes: count },
            $set: { status: 'partially_used', lastUsedAt: now, [receiptPath(hold)]: 'held' }
        },
        { new: true, maxTimeMS: 10_000 }
    ).lean();

    if (!claimed) {
        // 冻结没成立就删掉锚点：用户换小一点的课时或充值后用同一个幂等键重试才能重新冻结。
        // 不能标 failed——重放时会被当成「已冻结」放行。
        await QuotaHold.deleteOne({ _id: hold._id });
        const latest = await CardSecret.findById(card._id).lean();
        const latestError = cardErrorOf(latest, count) || { status: 409, code: 'CONFLICT' };
        return { ok: false, ...latestError };
    }

    const updated = await QuotaHold.updateOne(
        { _id: hold._id, status: 'pending', reconcilingAt: null },
        { $set: { status: 'held' } }
    );
    if (!updated.matchedCount) return { ok: false, status: 409, code: 'CONFLICT' };

    // remainingTimes 归零时状态收口成 used；这一步失败不影响判定（判定只看计数器）。
    if (claimed.remainingTimes <= 0) {
        await markUsedIfExhausted(claimed._id);
    }

    return { ok: true, hold, card: claimed, userId, remainingTimes: claimed.remainingTimes };
}

function receiptPath(hold) {
    return `orderHolds.${String(hold._id)}`;
}

async function clearHoldReceipt(hold) {
    await CardSecret.updateOne(
        { _id: cardIdOf(hold.userId), [receiptPath(hold)]: { $exists: true } },
        { $unset: { [receiptPath(hold)]: 1 } }
    ).catch((error) => logger.warn('[CardQuota] 未能清理冻结凭据', {
        holdId: String(hold._id),
        code: error.code
    }));
}

async function finalizeOrderWrite(hold) {
    const updated = await QuotaHold.updateOne(
        { _id: hold._id, status: { $in: ['held', 'settled'] }, reconcilingAt: null, ordersFinalizedAt: null },
        { $set: { ordersFinalizedAt: Date.now() } }
    );
    if (updated.modifiedCount) await clearHoldReceipt(hold);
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
 * 只退回本批次没建成的订单次数。退款凭据与次数原子写入，
 * 进程在更新 QuotaHold 前退出时，下次对账可以继续完成。
 */
async function refundHold({ hold, times }) {
    const count = Number.parseInt(times, 10);
    const cardId = cardIdOf(hold.userId);
    if (!cardId || !Number.isFinite(count) || count < 1) return false;

    const receipt = receiptPath(hold);
    const updated = await CardSecret.findOneAndUpdate(
        {
            _id: cardId,
            heldTimes: { $gte: count },
            // 旧版 held 记录本身能证明已扣次。新记录依赖同批次凭据。
            [receipt]: hold.status === 'held' && hold.ordersFinalizedAt === undefined
                ? { $ne: 'released' } : 'held'
        },
        { $inc: { heldTimes: -count, remainingTimes: count }, $set: { [receipt]: 'released' } },
        { new: true }
    ).lean();
    if (!updated && !await CardSecret.exists({ _id: cardId, [receipt]: 'released' })) return false;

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
    ORDER_WRITE_WINDOW_MS,
    cardUserId,
    isCardUserId,
    cardIdOf,
    cardErrorOf,
    findCardByCode,
    inspectForOrder,
    holdForCard,
    finalizeOrderWrite,
    clearHoldReceipt,
    applySettlement,
    refundHold,
    cardView
};
