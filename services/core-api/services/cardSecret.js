/**
 * 卡密业务：生成、导出、作废、核销。
 *
 * 所有扣减都是「单文档原子条件更新 + 唯一索引幂等记录」，
 * 不依赖事务（core-api 连的是单机 MongoDB，没有 replicaSet）。
 */
const crypto = require('crypto');
const mongoose = require('mongoose');

const CardSecret = require('../models/CardSecret');
const CardSecretBatch = require('../models/CardSecretBatch');
const CardRedemption = require('../models/CardRedemption');
const CourseCategory = require('../models/CourseCategory');
const CourseQuota = require('../models/CourseQuota');
const { encrypt, decrypt } = require('../utils/crypto');
const {
    generateCodes,
    normalizeCode,
    hashCode,
    suffixOf,
    DEFAULT_PREFIX
} = require('../utils/card-secret-code');
const logger = require('../utils/logger');

const MAX_BATCH_COUNT = 500;
const MAX_TOTAL_TIMES = 999;
// 对账租约：抢到记录后 10 分钟内不再被别人抢，进程退出后由下一轮接手。
const RECONCILE_LEASE_MS = 10 * 60 * 1000;

function newBatchId() {
    return `csb_${Date.now().toString(36)}_${crypto.randomBytes(4).toString('hex')}`;
}

function clampInt(value, fallback) {
    const parsed = Number.parseInt(value, 10);
    return Number.isFinite(parsed) ? parsed : fallback;
}

function parseExpiresAt(value) {
    if (value === null || value === undefined || value === '') return null;
    const time = typeof value === 'number' ? value : Date.parse(String(value));
    return Number.isFinite(time) ? time : null;
}

/**
 * 生成一批卡密。
 *
 * 返回的 codes 是明文，**只有这一次能拿到**；之后要重新导出必须走 exportBatch。
 */
async function createBatch(options) {
    const {
        name,
        categoryId,
        count,
        totalTimes = 1,
        amountCents = 0,
        expiresAt = null,
        remark = '',
        actorId = ''
    } = options || {};

    const batchCount = clampInt(count, 0);
    const times = clampInt(totalTimes, 0);
    if (!name || !String(name).trim()) throw new Error('批次名称必填');
    if (!categoryId) throw new Error('必须绑定网课分类');
    if (batchCount < 1 || batchCount > MAX_BATCH_COUNT) {
        throw new Error(`单批数量必须在 1-${MAX_BATCH_COUNT} 之间`);
    }
    if (times < 1 || times > MAX_TOTAL_TIMES) {
        throw new Error(`单卡次数必须在 1-${MAX_TOTAL_TIMES} 之间`);
    }

    const category = await CourseCategory.findById(categoryId).lean();
    if (!category) throw new Error('网课分类不存在');

    const batchId = newBatchId();
    const codes = generateCodes(batchCount, DEFAULT_PREFIX);
    const now = Date.now();
    const expiresAtMs = parseExpiresAt(expiresAt);

    await CardSecretBatch.create({
        batchId,
        name: String(name).trim().slice(0, 80),
        categoryId: String(categoryId),
        categoryName: category.name || '',
        totalTimes: times,
        count: batchCount,
        amountCents: Math.max(0, clampInt(amountCents, 0)),
        status: 'active',
        expiresAt: expiresAtMs,
        remark: String(remark || '').slice(0, 200),
        createdBy: String(actorId || ''),
        createdAt: now
    });

    try {
        await CardSecret.insertMany(codes.map((code) => {
            const body = normalizeCode(code);
            return {
                codeHash: hashCode(body),
                codeCipher: encrypt(code),
                codeSuffix: suffixOf(body),
                batchId,
                categoryId: String(categoryId),
                categoryName: category.name || '',
                totalTimes: times,
                remainingTimes: times,
                status: 'unused',
                expiresAt: expiresAtMs,
                createdBy: String(actorId || ''),
                createdAt: now
            };
        }), { ordered: false });
    } catch (error) {
        // 卡没写全就留着批次，导出的数量会对不上，清理掉比留个半成品好。
        await Promise.all([
            CardSecret.deleteMany({ batchId }),
            CardSecretBatch.deleteOne({ batchId })
        ]).catch(() => {});
        throw error;
    }

    return { batchId, count: batchCount, totalTimes: times, codes };
}

async function listBatches({ page = 1, limit = 20, status = '' } = {}) {
    const safeLimit = Math.min(Math.max(clampInt(limit, 20), 1), 100);
    const safePage = Math.max(clampInt(page, 1), 1);
    const filter = {};
    if (status) filter.status = String(status);

    const [items, total] = await Promise.all([
        CardSecretBatch.find(filter)
            .sort({ createdAt: -1, batchId: -1 })
            .skip((safePage - 1) * safeLimit)
            .limit(safeLimit)
            .lean(),
        CardSecretBatch.countDocuments(filter)
    ]);

    return { items, total, page: safePage, limit: safeLimit };
}

async function getBatchDetail(batchId) {
    const batch = await CardSecretBatch.findOne({ batchId }).lean();
    if (!batch) return null;

    const grouped = await CardSecret.aggregate([
        { $match: { batchId } },
        {
            $group: {
                _id: '$status',
                count: { $sum: 1 },
                usedTimes: { $sum: { $subtract: ['$totalTimes', '$remainingTimes'] } }
            }
        }
    ]);

    const stats = { unused: 0, partially_used: 0, used: 0, void: 0, expired: 0, redeemedTimes: 0 };
    for (const row of grouped) {
        if (Object.prototype.hasOwnProperty.call(stats, row._id)) stats[row._id] = row.count;
        // 已扣次数按「总次数 - 剩余次数」累加，整卡核销和按次直扣两种路径都能算进来。
        stats.redeemedTimes += Number(row.usedTimes) || 0;
    }

    return { batch, stats };
}

/**
 * 导出明文。敏感操作，路由层必须做二次确认、限流与审计。
 */
async function exportBatch(batchId) {
    const batch = await CardSecretBatch.findOne({ batchId }).lean();
    if (!batch) return null;

    const rows = await CardSecret.find({ batchId })
        .select('codeCipher status totalTimes expiresAt')
        .sort({ createdAt: 1, _id: 1 })
        .lean();

    return {
        batch,
        rows: rows.map((row) => ({
            code: decrypt(row.codeCipher),
            status: row.status,
            totalTimes: row.totalTimes,
            expiresAt: row.expiresAt
        }))
    };
}

async function voidBatch(batchId, actorId) {
    const batch = await CardSecretBatch.findOne({ batchId }).lean();
    if (!batch) return null;

    const now = Date.now();
    // partially_used（按次直扣过）也要能整批作废，否则只用过 1 次的卡会漏在批次外面。
    // 但有冻结中订单的卡必须跳过：作废了订单还在跑，结算时额度会对不上。
    const result = await CardSecret.updateMany(
        {
            batchId,
            status: { $in: ['unused', 'partially_used'] },
            remainingTimes: { $gt: 0 },
            heldTimes: { $not: { $gt: 0 } }
        },
        { $set: { status: 'void', voidedBy: String(actorId || ''), voidedAt: now } }
    );

    if (batch.status !== 'voided') {
        await CardSecretBatch.updateOne(
            { batchId },
            { $set: { status: 'voided', voidedBy: String(actorId || ''), voidedAt: now } }
        );
    }

    return { voided: result.modifiedCount || 0, batch };
}

async function voidCode(codeId, actorId) {
    const now = Date.now();
    return CardSecret.findOneAndUpdate(
        {
            _id: codeId,
            status: { $in: ['unused', 'partially_used'] },
            remainingTimes: { $gt: 0 },
            // 有冻结中订单的卡不能单张作废，理由同 voidBatch
            heldTimes: { $not: { $gt: 0 } }
        },
        { $set: { status: 'void', voidedBy: String(actorId || ''), voidedAt: now } },
        { new: true }
    ).lean();
}

async function listCodes({ batchId = '', status = '', suffix = '', page = 1, limit = 20 } = {}) {
    const safeLimit = Math.min(Math.max(clampInt(limit, 20), 1), 100);
    const safePage = Math.max(clampInt(page, 1), 1);
    const filter = {};
    if (batchId) filter.batchId = String(batchId);
    if (status) filter.status = String(status);
    if (suffix) filter.codeSuffix = String(suffix).toUpperCase();

    const [items, total] = await Promise.all([
        CardSecret.find(filter)
            .select('-codeHash -codeCipher')
            .sort({ createdAt: -1, _id: -1 })
            .skip((safePage - 1) * safeLimit)
            .limit(safeLimit)
            .lean(),
        CardSecret.countDocuments(filter)
    ]);

    return { items, total, page: safePage, limit: safeLimit };
}

function cardErrorOf(card) {
    if (!card) return { status: 404, code: 'CARD_SECRET_NOT_FOUND' };
    if (card.status === 'void') return { status: 409, code: 'CARD_SECRET_VOIDED' };
    // partially_used 是按次直扣过的卡：还剩次数，但已经不能整卡核销了。
    // 允许它走整卡入账会让同一张卡被「按次扣 + 整卡充」双花。
    if (card.status === 'partially_used') return { status: 409, code: 'CARD_SECRET_USED' };
    if (card.status === 'used' || card.remainingTimes <= 0) {
        return { status: 409, code: 'CARD_SECRET_USED' };
    }
    if (card.expiresAt && card.expiresAt <= Date.now()) {
        return { status: 410, code: 'CARD_SECRET_EXPIRED' };
    }
    return null;
}

/**
 * 只读预检，不扣卡。
 *
 * 「首卡激活建号」必须先确认卡可用再建账号，否则一张废卡也能开出一个空账号。
 * 预检通过不代表核销一定成功（并发下仍可能被别人先抢），真正的判定在 redeem 里。
 */
async function inspectCard(code) {
    const body = normalizeCode(code);
    if (!body) return { ok: false, status: 404, code: 'CARD_SECRET_NOT_FOUND' };

    const card = await CardSecret.findOne({ codeHash: hashCode(body) }).lean();
    const error = cardErrorOf(card);
    if (error) return { ok: false, ...error };

    return { ok: true, card };
}

/**
 * 核销：整卡入账。
 *
 * 顺序是「判卡 → 插幂等记录 → 原子扣卡 → 原子加额度 → 记录 committed」。
 * 第 4 步失败时卡已扣，记录停在 pending，由对账任务补加额度；
 * 反过来（先加额度再扣卡）会让重放把一张卡充两次。
 */
async function redeem({ code, userId, idempotencyKey }) {
    const body = normalizeCode(code);
    if (!body) return { ok: false, status: 404, code: 'CARD_SECRET_NOT_FOUND' };
    if (!idempotencyKey) return { ok: false, status: 400, code: 'IDEMPOTENCY_KEY_REQUIRED' };

    const keyHash = crypto.createHash('sha256').update(String(idempotencyKey), 'utf8').digest('hex');
    const codeHash = hashCode(body);
    const card = await CardSecret.findOne({ codeHash }).lean();
    const cardError = cardErrorOf(card);
    if (cardError) return { ok: false, ...cardError };

    let redemption;
    try {
        redemption = await CardRedemption.create({
            userId: String(userId),
            codeId: card._id,
            batchId: card.batchId,
            categoryId: card.categoryId,
            times: card.totalTimes,
            idempotencyKeyHash: keyHash,
            status: 'pending',
            createdAt: Date.now()
        });
    } catch (error) {
        if (error && error.code === 11000) {
            const existing = await CardRedemption.findOne({ idempotencyKeyHash: keyHash }).lean();
            // 幂等键全局唯一。别人的键绝不能返回别人的核销结果——
            // 否则拿到键的人会看到「核销成功」却没给自己加额度。
            if (existing && String(existing.userId) !== String(userId)) {
                return { ok: false, status: 409, code: 'CONFLICT' };
            }
            if (existing && existing.status === 'committed') {
                const quota = await CourseQuota
                    .findOne({ userId: String(userId), categoryId: existing.categoryId })
                    .lean();
                const usedCard = await CardSecret
                    .findById(existing.codeId)
                    .select('categoryName')
                    .lean();
                return {
                    ok: true,
                    replay: true,
                    categoryId: existing.categoryId,
                    categoryName: usedCard ? usedCard.categoryName : '',
                    addedTimes: existing.times,
                    availableTimes: quota ? quota.availableTimes : 0
                };
            }
            // 上一次还停在 pending：可能扣了卡没加额度，交给对账，不在这里重复扣。
            return { ok: false, status: 409, code: 'CONFLICT' };
        }
        throw error;
    }

    const now = Date.now();
    // 条件里同时校验「未用 / 有余次 / 未过期」，并发核销同一张卡只有一个能成功。
    const claimed = await CardSecret.findOneAndUpdate(
        {
            codeHash,
            status: 'unused',
            remainingTimes: { $gt: 0 },
            $or: [{ expiresAt: null }, { expiresAt: { $gt: now } }]
        },
        {
            $set: {
                remainingTimes: 0,
                status: 'used',
                firstUsedBy: String(userId),
                firstUsedAt: now
            }
        },
        { new: true }
    ).lean();

    if (!claimed) {
        const latest = await CardSecret.findOne({ codeHash }).lean();
        const latestError = cardErrorOf(latest) || { status: 409, code: 'CARD_SECRET_USED' };
        await CardRedemption.updateOne(
            { _id: redemption._id },
            { $set: { status: 'failed', failureCode: latestError.code } }
        );
        return { ok: false, ...latestError };
    }

    const quota = await CourseQuota.findOneAndUpdate(
        { userId: String(userId), categoryId: claimed.categoryId },
        {
            $inc: { availableTimes: claimed.totalTimes },
            $set: { updatedAt: now },
            $setOnInsert: { heldTimes: 0, usedTimes: 0 }
        },
        { upsert: true, new: true }
    ).lean();

    await CardRedemption.updateOne(
        { _id: redemption._id },
        { $set: { status: 'committed', committedAt: Date.now() } }
    );

    return {
        ok: true,
        categoryId: claimed.categoryId,
        categoryName: claimed.categoryName,
        addedTimes: claimed.totalTimes,
        availableTimes: quota.availableTimes
    };
}

/**
 * 把卡在 pending 太久的核销记录收尾。
 *
 * 只补「卡已扣给这个人、额度没加上」的情况；卡没扣的直接标 failed，让用户重试。
 *
 * 两个安全阀：
 * 1. 租约抢占（reconcilingAt）：定时任务和后台手动触发同时跑时，只有抢到的那个会动额度。
 *    否则两轮会读到同一条 pending，把同一张卡加两次。
 * 2. 逐条 try/catch：一条脏数据不能让整批对账停摆。
 */
async function reconcilePendingRedemptions({
    olderThanMs = 10 * 60 * 1000,
    limit = 100,
    leaseMs = RECONCILE_LEASE_MS
} = {}) {
    const now = Date.now();
    const rows = await CardRedemption.find({
        status: 'pending',
        createdAt: { $lt: now - olderThanMs },
        $or: [{ reconcilingAt: null }, { reconcilingAt: { $lt: now - leaseMs } }]
    })
        .sort({ createdAt: 1 })
        .limit(limit)
        .lean();

    let fixed = 0;
    let failed = 0;
    let skipped = 0;
    let errors = 0;

    for (const row of rows) {
        const claim = await CardRedemption.findOneAndUpdate(
            {
                _id: row._id,
                status: 'pending',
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
            const card = await CardSecret.findById(row.codeId).lean();
            const applied = card
                && card.status === 'used'
                && card.firstUsedBy === String(row.userId);

            if (!applied) {
                await CardRedemption.updateOne(
                    { _id: row._id, status: 'pending' },
                    {
                        $set: {
                            status: 'failed',
                            failureCode: card ? 'REDEMPTION_NOT_APPLIED' : 'CARD_SECRET_NOT_FOUND',
                            reconcilingAt: null
                        }
                    }
                );
                failed += 1;
                continue;
            }

            await CourseQuota.findOneAndUpdate(
                { userId: String(row.userId), categoryId: card.categoryId },
                {
                    $inc: { availableTimes: card.totalTimes },
                    $set: { updatedAt: Date.now() },
                    $setOnInsert: { heldTimes: 0, usedTimes: 0 }
                },
                { upsert: true, new: true }
            );
            await CardRedemption.updateOne(
                { _id: row._id, status: 'pending' },
                { $set: { status: 'committed', committedAt: Date.now(), reconcilingAt: null } }
            );
            fixed += 1;
        } catch (error) {
            // 留着租约不清，等下一轮重试
            errors += 1;
            logger.error('[CardSecret] 核销对账失败', {
                redemptionId: String(row._id),
                message: error?.message || String(error)
            });
        }
    }

    return { scanned: rows.length, fixed, failed, skipped, errors };
}

module.exports = {
    MAX_BATCH_COUNT,
    MAX_TOTAL_TIMES,
    createBatch,
    listBatches,
    getBatchDetail,
    exportBatch,
    voidBatch,
    voidCode,
    listCodes,
    inspectCard,
    redeem,
    reconcilePendingRedemptions
};
