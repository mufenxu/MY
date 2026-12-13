'use strict';

const mongoose = require('mongoose');

const CardSecret = require('../models/CardSecret');
const CourseCategory = require('../models/CourseCategory');
const cardSecret = require('../services/cardSecret');
const cardQuota = require('../services/cardQuota');
const logAudit = require('../utils/auditLogger');
const { ok, fail } = require('../utils/respond');
const { buildPageMeta, parsePagination } = require('../utils/pagination');

const CARD_VERIFY_MESSAGES = {
    CARD_SECRET_NOT_FOUND: '卡号不存在，请核对后重试。',
    CARD_SECRET_USED: '这张卡已经没有可用次数了。',
    CARD_SECRET_VOIDED: '这张卡已被作废，请联系发卡人。',
    CARD_SECRET_EXPIRED: '这张卡已过期。',
    CARD_SECRET_CATEGORY_MISMATCH: '这张卡只能用于卡面标注的平台。'
};

/**
 * 管理端卡密接口。
 *
 * 约定（与 docs/course-card-secret-api.md 一致）：
 *   - 所有接口 admin / super_admin，写操作全部落审计；
 *   - 列表永不返回明文，明文只在「生成响应」和「导出 CSV」出现；
 *   - 导出必须显式带 confirm=true，防止误点。
 */

function actorOf(req) {
    return String(req.user?._id || req.user?.userId || '');
}

function parsePositiveInt(value) {
    const parsed = Number.parseInt(value, 10);
    return Number.isInteger(parsed) ? parsed : NaN;
}

/** CSV 单元格转义：逗号、引号、换行都要包起来；不转义会让批次名带逗号时整列错位。 */
function csvCell(value) {
    const text = value === null || value === undefined ? '' : String(value);
    if (!/[",\n\r]/.test(text)) return text;
    return `"${text.replace(/"/g, '""')}"`;
}

function formatExpiresAt(value) {
    if (!value) return '';
    const date = new Date(Number(value));
    if (Number.isNaN(date.getTime())) return '';
    const pad = (n) => String(n).padStart(2, '0');
    // 导出给人看，用服务器本地时区，不写 ISO 里那串 Z，避免运营对不上日期。
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/** 给批次列表补使用统计，避免前端每行再单独拉一次详情。 */
async function attachBatchStats(batches) {
    if (!batches.length) return batches;

    const grouped = await CardSecret.aggregate([
        { $match: { batchId: { $in: batches.map((item) => item.batchId) } } },
        { $group: { _id: { batchId: '$batchId', status: '$status' }, count: { $sum: 1 } } }
    ]);

    const map = new Map();
    for (const row of grouped) {
        const key = row._id.batchId;
        if (!map.has(key)) map.set(key, { unused: 0, partially_used: 0, used: 0, void: 0, expired: 0 });
        const bucket = map.get(key);
        if (Object.prototype.hasOwnProperty.call(bucket, row._id.status)) {
            bucket[row._id.status] = row.count;
        }
    }

    return batches.map((item) => ({
        ...item,
        stats: map.get(item.batchId) || { unused: 0, partially_used: 0, used: 0, void: 0, expired: 0 }
    }));
}

/**
 * 免登录验卡。
 *
 * 只读，不扣次、不建单。站点在「提交下单」之前调一次，把不可用的卡
 * 和平台不匹配挡在下单动作外面——用户在点击提交前就能看到原因。
 *
 * 返回里不含明文、不含 codeHash，只给展示需要的次数与有效期。
 */
exports.verifyPublic = async (req, res, next) => {
    try {
        const code = String(req.body?.code || '').trim();
        const categoryId = String(req.body?.categoryId || '').trim();
        if (!code) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '请输入卡号' });
        }

        const peek = await cardQuota.inspectForOrder({ code, categoryId: '' });
        if (!peek.ok) {
            return fail(res, {
                status: peek.status || 400,
                code: peek.code || 'CARD_SECRET_NOT_FOUND',
                message: CARD_VERIFY_MESSAGES[peek.code] || '卡密不可用'
            });
        }

        // 分类校验放在这里而不是 inspectForOrder 里传参，是为了让「卡本身可用、
        // 但当前选的平台不对」返回 400 而不是 403，前端好区分是换卡还是换平台。
        if (categoryId && String(peek.card.categoryId) !== categoryId) {
            return fail(res, {
                status: 400,
                code: 'CARD_SECRET_CATEGORY_MISMATCH',
                message: CARD_VERIFY_MESSAGES.CARD_SECRET_CATEGORY_MISMATCH
            });
        }

        return ok(res, cardQuota.cardView(peek.card));
    } catch (error) {
        return next(error);
    }
};

// 生成一批卡密
exports.createBatch = async (req, res, next) => {
    try {
        const body = req.body || {};
        const name = String(body.name || '').trim();
        const categoryId = String(body.categoryId || '').trim();
        const count = parsePositiveInt(body.count);
        const totalTimes = parsePositiveInt(body.totalTimes);

        if (!name) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '批次名称必填' });
        }
        if (!mongoose.isValidObjectId(categoryId)) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '请选择网课平台分类' });
        }
        if (!Number.isInteger(count) || count < 1 || count > cardSecret.MAX_BATCH_COUNT) {
            return fail(res, {
                status: 400,
                code: 'VALIDATION_FAILED',
                message: `单批数量必须在 1-${cardSecret.MAX_BATCH_COUNT} 之间`
            });
        }
        if (!Number.isInteger(totalTimes) || totalTimes < 1 || totalTimes > cardSecret.MAX_TOTAL_TIMES) {
            return fail(res, {
                status: 400,
                code: 'VALIDATION_FAILED',
                message: `单卡次数必须在 1-${cardSecret.MAX_TOTAL_TIMES} 之间`
            });
        }

        let expiresAt = null;
        if (body.expiresAt !== undefined && body.expiresAt !== null && body.expiresAt !== '') {
            const parsed = Date.parse(String(body.expiresAt));
            if (!Number.isFinite(parsed)) {
                return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '有效期格式不正确' });
            }
            if (parsed <= Date.now()) {
                return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '有效期必须晚于当前时间' });
            }
            expiresAt = parsed;
        }

        const category = await CourseCategory.findById(categoryId).lean();
        if (!category) {
            return fail(res, { status: 404, code: 'NOT_FOUND', message: '网课分类不存在' });
        }

        const parsedAmount = parsePositiveInt(body.amountCents);
        const amountCents = Number.isInteger(parsedAmount) ? Math.max(0, parsedAmount) : 0;

        const result = await cardSecret.createBatch({
            name,
            categoryId,
            count,
            totalTimes,
            amountCents,
            expiresAt,
            remark: body.remark,
            actorId: actorOf(req)
        });

        await logAudit(req, {
            action: 'CARD_SECRET_BATCH_CREATE',
            targetId: result.batchId,
            payload: {
                batchId: result.batchId,
                name,
                categoryId,
                categoryName: category.name,
                count: result.count,
                totalTimes: result.totalTimes,
                expiresAt
            }
        });

        res.setHeader('Location', `/api/core/v1/card-secrets/batches/${result.batchId}`);
        return ok(res, result, { status: 201, message: '卡密已生成，明文仅本次返回' });
    } catch (error) {
        return next(error);
    }
};

// 批次列表
exports.listBatches = async (req, res, next) => {
    try {
        const { page, limit } = parsePagination(req.query, { defaultLimit: 20 });
        const status = String(req.query.status || '').trim();
        if (status && !['active', 'voided'].includes(status)) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '批次状态不合法' });
        }

        const { items, total } = await cardSecret.listBatches({ page, limit, status });
        const withStats = await attachBatchStats(items);

        return ok(res, { list: withStats, total, page, limit }, { page: buildPageMeta({ page, limit, total }) });
    } catch (error) {
        return next(error);
    }
};

// 批次详情（含统计）
exports.getBatchDetail = async (req, res, next) => {
    try {
        const detail = await cardSecret.getBatchDetail(String(req.params.batchId || ''));
        if (!detail) {
            return fail(res, { status: 404, code: 'NOT_FOUND', message: '批次不存在' });
        }
        return ok(res, detail);
    } catch (error) {
        return next(error);
    }
};

// 卡密列表（永不返回明文）
exports.listCodes = async (req, res, next) => {
    try {
        const { page, limit } = parsePagination(req.query, { defaultLimit: 20 });
        const status = String(req.query.status || '').trim();
        if (status && !['unused', 'partially_used', 'used', 'void', 'expired'].includes(status)) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '卡密状态不合法' });
        }

        const suffix = String(req.query.suffix || '').trim().toUpperCase();
        if (suffix && !/^[A-Z0-9]{1,8}$/.test(suffix)) {
            // 末 4 位才是正常输入，放宽到 8 位兼容「记错了多打几位」。
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '卡号末位只能包含字母和数字' });
        }

        const { items, total } = await cardSecret.listCodes({
            batchId: String(req.query.batchId || '').trim(),
            status,
            suffix,
            page,
            limit
        });

        return ok(res, { list: items, total, page, limit }, { page: buildPageMeta({ page, limit, total }) });
    } catch (error) {
        return next(error);
    }
};

// 导出明文 CSV
exports.exportBatch = async (req, res, next) => {
    try {
        if (String(req.query.confirm || '') !== 'true') {
            return fail(res, {
                status: 400,
                code: 'VALIDATION_FAILED',
                message: '导出明文需要二次确认（confirm=true）'
            });
        }

        const batchId = String(req.params.batchId || '');
        const detail = await cardSecret.exportBatch(batchId);
        if (!detail) {
            return fail(res, { status: 404, code: 'NOT_FOUND', message: '批次不存在' });
        }

        const header = ['code', 'batchName', 'categoryName', 'totalTimes', 'status', 'expiresAt'];
        const lines = [header.join(',')];
        for (const row of detail.rows) {
            lines.push([
                csvCell(row.code),
                csvCell(detail.batch.name),
                csvCell(detail.batch.categoryName),
                csvCell(row.totalTimes),
                csvCell(row.status),
                csvCell(formatExpiresAt(row.expiresAt))
            ].join(','));
        }

        await logAudit(req, {
            action: 'CARD_SECRET_EXPORT',
            targetId: batchId,
            payload: {
                batchId,
                batchName: detail.batch.name,
                count: detail.rows.length,
                // 刻意不记明文，只记数量与批次
            }
        });

        const filename = `card-secrets-${batchId}.csv`;
        res.setHeader('Content-Type', 'text/csv; charset=utf-8');
        res.setHeader('Content-Disposition', `attachment; filename="${filename}"`);
        res.setHeader('Cache-Control', 'no-store');
        // BOM：不加的话 Excel 打开中文批次名是乱码，运营会以为导出坏了。
        return res.send(`\uFEFF${lines.join('\r\n')}`);
    } catch (error) {
        return next(error);
    }
};

// 整批作废（只动未使用的）
exports.voidBatch = async (req, res, next) => {
    try {
        const batchId = String(req.params.batchId || '');
        const result = await cardSecret.voidBatch(batchId, actorOf(req));
        if (!result) {
            return fail(res, { status: 404, code: 'NOT_FOUND', message: '批次不存在' });
        }

        await logAudit(req, {
            action: 'CARD_SECRET_BATCH_VOID',
            targetId: batchId,
            payload: { batchId, voided: result.voided }
        });

        return ok(res, { voided: result.voided }, {
            message: result.voided > 0 ? `已作废 ${result.voided} 张未使用的卡密` : '没有可作废的卡密'
        });
    } catch (error) {
        return next(error);
    }
};

// 单张作废
exports.voidCode = async (req, res, next) => {
    try {
        const codeId = String(req.params.codeId || '');
        if (!mongoose.isValidObjectId(codeId)) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '卡密 ID 不合法' });
        }

        const updated = await cardSecret.voidCode(codeId, actorOf(req));
        if (!updated) {
            // 只有「不存在」和「已用/已作废」两种可能，统一按状态不可用报，避免泄露存在性。
            const exists = await CardSecret.exists({ _id: codeId });
            if (!exists) {
                return fail(res, { status: 404, code: 'CARD_SECRET_NOT_FOUND' });
            }
            return fail(res, { status: 409, code: 'CONFLICT', message: '只有未使用的卡密可以作废' });
        }

        await logAudit(req, {
            action: 'CARD_SECRET_VOID',
            targetId: codeId,
            payload: { codeId, batchId: updated.batchId, suffix: updated.codeSuffix }
        });

        return ok(res, { id: codeId, suffix: updated.codeSuffix }, { message: '卡密已作废' });
    } catch (error) {
        return next(error);
    }
};
