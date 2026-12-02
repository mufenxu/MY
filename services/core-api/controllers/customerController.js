'use strict';

const bcrypt = require('bcryptjs');
const mongoose = require('mongoose');

const User = require('../models/User');
const CourseQuota = require('../models/CourseQuota');
const CourseCategory = require('../models/CourseCategory');
const authService = require('../services/authService');
const cardSecret = require('../services/cardSecret');
const logAudit = require('../utils/auditLogger');
const { ok, fail } = require('../utils/respond');

/**
 * 网页端（网课卡密站）用户接口。
 *
 * 与小程序 / 管理端的边界：
 *   - 只签发 role=user 的账号，管理员不能从这些入口登录；
 *   - 用 Bearer token，不写管理端的 HttpOnly cookie，避免和 `core_admin_*` 互相污染；
 *   - 不依赖 CORE_ADMIN_PASSWORD_LOGIN_ENABLED，那个开关只管管理员入口。
 */

const PHONE_RE = /^1[3-9]\d{9}$/;
const MIN_PASSWORD_LENGTH = 8;
const MAX_PASSWORD_LENGTH = 64;
const BCRYPT_ROUNDS = 10;

function normalizePhone(value) {
    return String(value || '').replace(/[\s-]/g, '');
}

function maskPhone(phone) {
    const text = String(phone || '');
    if (text.length !== 11) return text;
    return `${text.slice(0, 3)}****${text.slice(7)}`;
}

/** 首次激活建的账号统一带 `web_` 前缀，便于后台一眼区分来源。 */
function customerUserId(phone) {
    return `web_${phone}`;
}

function customerView(user, phone) {
    return {
        id: String(user._id),
        phone: maskPhone(phone),
        role: 'user'
    };
}

function readIdempotencyKey(req) {
    const fromHeader = req.get?.('Idempotency-Key') || req.headers?.['idempotency-key'] || '';
    const fromBody = req.body?.idempotencyKey || '';
    return String(fromHeader || fromBody || '').trim();
}

/** AppError 的 statusCode 映射到契约错误码；文案仍用服务层给的原文。 */
function loginErrorCode(status) {
    if (status === 401) return 'INVALID_PASSWORD';
    if (status === 423) return 'CONFLICT';
    if (status === 403) return 'FORBIDDEN';
    if (status === 400) return 'VALIDATION_FAILED';
    return 'INTERNAL_ERROR';
}

// 首卡激活即建号
exports.activateWithCard = async (req, res, next) => {
    try {
        const phone = normalizePhone(req.body?.phone);
        const password = String(req.body?.password || '');
        const code = String(req.body?.code || '').trim();
        const idempotencyKey = readIdempotencyKey(req);

        if (!PHONE_RE.test(phone)) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '请输入正确的手机号' });
        }
        if (password.length < MIN_PASSWORD_LENGTH || password.length > MAX_PASSWORD_LENGTH) {
            return fail(res, {
                status: 400,
                code: 'VALIDATION_FAILED',
                message: `密码长度需在 ${MIN_PASSWORD_LENGTH}-${MAX_PASSWORD_LENGTH} 位之间`
            });
        }
        if (!code) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '请输入卡号' });
        }
        if (!idempotencyKey) {
            return fail(res, { status: 400, code: 'IDEMPOTENCY_KEY_REQUIRED' });
        }

        // 先只读预检：卡不可用时不建号，避免留下一个没有额度的空账号。
        const peek = await cardSecret.inspectCard(code);
        if (!peek.ok) {
            return fail(res, { status: peek.status, code: peek.code });
        }

        const existing = await User.findOne({ userId: phone }).lean();
        if (existing) {
            return fail(res, {
                status: 409,
                code: 'PHONE_ALREADY_REGISTERED',
                message: '该手机号已注册，请直接登录后在「核销卡密」里兑换'
            });
        }

        const userId = customerUserId(phone);
        let created;
        try {
            created = await User.create({
                _id: userId,
                userId: phone,
                nickName: `学员${phone.slice(-4)}`,
                password: await bcrypt.hash(password, BCRYPT_ROUNDS),
                role: 'user',
                status: 'active',
                tokenVersion: 0,
                createdAt: Date.now(),
                updatedAt: Date.now(),
                lastLoginAt: Date.now()
            });
        } catch (error) {
            if (error && error.code === 11000) {
                return fail(res, { status: 409, code: 'PHONE_ALREADY_REGISTERED' });
            }
            throw error;
        }

        const result = await cardSecret.redeem({ code, userId, idempotencyKey });
        if (!result.ok) {
            // 建号成功但卡没核销掉：这个账号是空的，删掉比留着让用户困惑好。
            // 只有刚创建、还没签发过 token 的账号走到这里，删了不会影响任何人。
            await User.deleteOne({ _id: userId }).catch(() => {});
            return fail(res, {
                status: result.status || 400,
                code: result.code || 'VALIDATION_FAILED'
            });
        }

        const token = authService.generateToken(created);
        const refreshToken = await authService.generateRefreshToken(created._id, created.tokenVersion);

        await logAudit(req, {
            action: 'CUSTOMER_CARD_ACTIVATION',
            targetId: userId,
            payload: {
                phone: maskPhone(phone),
                batchId: peek.card?.batchId || '',
                categoryId: result.categoryId,
                categoryName: result.categoryName,
                addedTimes: result.addedTimes
            },
            actorId: userId
        });

        return ok(res, {
            token,
            refreshToken,
            user: customerView(created, phone),
            quota: {
                categoryId: result.categoryId,
                categoryName: result.categoryName,
                availableTimes: result.availableTimes
            }
        }, { status: 201 });
    } catch (error) {
        return next(error);
    }
};

// 手机号 + 密码登录
exports.login = async (req, res, next) => {
    try {
        const phone = normalizePhone(req.body?.phone);
        const password = String(req.body?.password || '');

        if (!PHONE_RE.test(phone) || !password) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '请输入手机号和密码' });
        }

        let result;
        try {
            result = await authService.customerLogin(phone, password);
        } catch (error) {
            const status = Number(error?.statusCode) || 500;
            await logAudit(req, {
                action: 'CUSTOMER_LOGIN_FAILURE',
                targetId: phone,
                payload: { reason: error?.message },
                result: 'failure',
                actorId: phone
            });
            if (status >= 500) throw error;
            return fail(res, {
                status,
                code: loginErrorCode(status),
                message: error.message
            });
        }

        await logAudit(req, {
            action: 'CUSTOMER_LOGIN_SUCCESS',
            targetId: String(result.user._id),
            actorId: String(result.user._id)
        });

        return ok(res, {
            token: result.token,
            refreshToken: result.refreshToken,
            user: customerView(result.user, phone)
        });
    } catch (error) {
        return next(error);
    }
};

// 我的次数
exports.listQuotas = async (req, res, next) => {
    try {
        const userId = String(req.user._id);
        const rows = await CourseQuota.find({ userId }).lean();

        // 只吐「有数字」的分类：全部 20 个分类都返回会让页面全是 0，用户以为系统坏了。
        const visible = rows.filter((row) => (
            (Number(row.availableTimes) || 0)
            + (Number(row.usedTimes) || 0)
            + (Number(row.heldTimes) || 0)
        ) > 0);
        if (!visible.length) return ok(res, []);

        const categories = await CourseCategory.find(
            {
                _id: {
                    // 历史脏数据里可能混进非 ObjectId 的 categoryId，直接丢给 Mongoose 会抛 CastError。
                    $in: visible.map((row) => row.categoryId).filter((id) => mongoose.isValidObjectId(id))
                }
            },
            'name'
        ).lean();
        const nameById = new Map(categories.map((item) => [String(item._id), item.name]));

        return ok(res, visible.map((row) => ({
            categoryId: row.categoryId,
            categoryName: nameById.get(String(row.categoryId)) || '未知分类',
            availableTimes: Number(row.availableTimes) || 0,
            heldTimes: Number(row.heldTimes) || 0,
            usedTimes: Number(row.usedTimes) || 0
        })));
    } catch (error) {
        return next(error);
    }
};

// 核销卡密充次数
exports.redeemCode = async (req, res, next) => {
    try {
        const code = String(req.body?.code || '').trim();
        const idempotencyKey = readIdempotencyKey(req);

        if (!code) {
            return fail(res, { status: 400, code: 'VALIDATION_FAILED', message: '请输入卡号' });
        }
        if (!idempotencyKey) {
            return fail(res, { status: 400, code: 'IDEMPOTENCY_KEY_REQUIRED' });
        }

        const result = await cardSecret.redeem({
            code,
            userId: String(req.user._id),
            idempotencyKey
        });
        if (!result.ok) {
            return fail(res, {
                status: result.status || 400,
                code: result.code || 'VALIDATION_FAILED'
            });
        }

        let categoryName = result.categoryName || '';
        if (!categoryName && result.categoryId && mongoose.isValidObjectId(result.categoryId)) {
            const category = await CourseCategory.findById(result.categoryId, 'name').lean();
            categoryName = category ? category.name : '';
        }

        if (result.replay) res.setHeader('Idempotent-Replay', 'true');

        await logAudit(req, {
            action: 'CUSTOMER_CARD_REDEEM',
            targetId: String(req.user._id),
            payload: {
                categoryId: result.categoryId,
                addedTimes: result.addedTimes,
                replay: Boolean(result.replay)
            },
            actorId: String(req.user._id)
        });

        return ok(res, {
            categoryId: result.categoryId,
            categoryName: categoryName || '未知分类',
            addedTimes: result.addedTimes,
            availableTimes: result.availableTimes
        });
    } catch (error) {
        return next(error);
    }
};
