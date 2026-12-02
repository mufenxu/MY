const crypto = require('crypto');
const CourseOrder = require('../models/CourseOrder');
const CourseOrderBatch = require('../models/CourseOrderBatch');
const CourseCategory = require('../models/CourseCategory');
const PlatformConfig = require('../models/PlatformConfig');
const QuotaHold = require('../models/QuotaHold');
const mxPlatform = require('../utils/mxPlatform');
const credentialCooldown = require('../utils/credentialCooldown');
const logger = require('../utils/logger');
const { encrypt, decrypt } = require('../utils/crypto');
const { escapeRegex } = require('../utils/helpers');
const courseOrderSubmissionWorker = require('../services/courseOrderSubmissionWorker');
const courseQuota = require('../services/courseQuota');
const cardQuota = require('../services/cardQuota');
const { parsePagination } = require('../utils/pagination');
const { fail } = require('../utils/respond');

// 卡密类错误在免登录链路上的文案。错误码本身的定义在 packages/api-contract/error-codes.json。
const CARD_ERROR_MESSAGES = {
    CARD_SECRET_NOT_FOUND: '卡号不存在，请核对后重试。',
    CARD_SECRET_USED: '这张卡已经没有可用次数了。',
    CARD_SECRET_VOIDED: '这张卡已被作废。',
    CARD_SECRET_EXPIRED: '这张卡已过期。',
    CARD_SECRET_CATEGORY_MISMATCH: '这张卡只能用于卡面标注的平台。',
    QUOTA_INSUFFICIENT: '卡内剩余次数不足，请减少课程数量或更换卡密。'
};

// 全局记录正在进行的查课账号（同分类同账号防止并发多次向第三方发起请求）
const activeQueries = new Set();

/**
 * 账号刚被上游判定凭据错误时，直接拒绝下一次查课/提交，不再打上游。
 *
 * 这不是普通的频率限制：学习通对同一账号连续失败登录有计数，继续试会把账号
 * 真的冻结。所以文案里必须给出可执行的下一步，而不是笼统的「稍后再试」。
 */
function rejectIfCoolingDown(res, user, pass) {
    const cooldown = credentialCooldown.read(user, pass);
    if (!cooldown) return false;

    const minutes = Math.max(1, Math.ceil(cooldown.remainingMs / 60000));
    const detail = cooldown.message ? `上游提示：${cooldown.message}。` : '';
    const scopeHint = cooldown.scope === 'account'
        ? '该账号短时间内失败次数过多'
        : '这组账号密码刚被上游拒绝';
    fail(res, {
        status: 429,
        code: 'UPSTREAM_CREDENTIAL_COOLDOWN',
        message: `${detail}${scopeHint}，为免被平台冻结，${minutes} 分钟内不再向学习通提交登录；请核对密码，或先到学习通官网/APP 解冻。`,
        retryAfter: Math.ceil(cooldown.remainingMs / 1000)
    });
    return true;
}

// 生成安全的订单号（crypto 随机，防碰撞）
function generateTradeNo() {
    return `WK${Date.now()}${crypto.randomBytes(4).toString('hex')}`;
}

function sha256(value) {
    return crypto.createHash('sha256').update(String(value), 'utf8').digest('hex');
}

function keyedRequestDigest(value) {
    const secret = process.env.CORE_IDEMPOTENCY_SECRET
        || process.env.CORE_ENCRYPTION_KEY
        || process.env.ENCRYPTION_KEY
        || process.env.CORE_JWT_SECRET
        || process.env.JWT_SECRET;
    if (!secret) throw new Error('Order idempotency digest secret is not configured');
    return crypto.createHmac('sha256', secret).update(String(value), 'utf8').digest('hex');
}

function normalizeCourse(course) {
    return {
        courseId: String(course?.id ?? course?.kcid ?? '').trim(),
        courseName: String(course?.name ?? course?.kcname ?? '').trim()
    };
}

function buildOrderRequestDigest({ school, user, pass, categoryId, courses, duration }) {
    const canonicalCourses = [...courses].sort((a, b) =>
        `${a.courseId}:${a.courseName}`.localeCompare(`${b.courseId}:${b.courseName}`)
    );
    return keyedRequestDigest(JSON.stringify({
        school: String(school || ''),
        user: String(user || ''),
        password: String(pass || ''),
        categoryId: String(categoryId || ''),
        courses: canonicalCourses,
        duration: Number(duration || 30)
    }));
}

function queuedOrders(res, batch, orders, duplicate) {
    courseOrderSubmissionWorker.kick();
    res.setHeader('Retry-After', '2');
    res.setHeader('Location', `/api/course-order/batch/${encodeURIComponent(batch.batchId)}`);
    return res.status(202).json({
        code: 202,
        message: '订单已安全入队，请在订单列表查看处理结果',
        data: { batchId: batch.batchId, duplicate, legacyIdempotency: batch.legacyKey, orders }
    });
}

function serializeOrderForClient(order) {
    const source = order && typeof order.toObject === 'function'
        ? order.toObject({ versionKey: false })
        : (order || {});
    const canRefresh = Boolean(source.remoteOrderId || source.remoteOid);

    return {
        _id: source._id,
        tradeNo: source.tradeNo,
        platformCode: source.platformCode,
        platformId: source.platformId,
        platformName: source.platformName,
        school: source.school,
        account: source.account,
        courseId: source.courseId,
        courseName: source.courseName,
        duration: source.duration,
        status: source.status,
        statusText: source.statusText,
        progress: source.progress,
        remarks: source.remarks,
        price: source.price,
        isMiaoshua: source.isMiaoshua,
        isManual: source.isManual,
        canRefresh,
        canRetry: Boolean(source.remoteOrderId),
        createTime: source.createTime,
        updateTime: source.updateTime
    };
}

/**
 * 查课功能 (直接透传给mx工具，不存数据库)
 * 请求参数: { school, user, pass, categoryId }
 */
exports.queryCourseList = async (req, res) => {
    try {
        const { school, user, pass, categoryId } = req.body;
        if (!user || !pass || !categoryId) {
            return res.status(400).json({ code: 400, message: '缺少账号、密码或者平台信息' });
        }
        if (rejectIfCoolingDown(res, user, pass)) return;

        const category = await CourseCategory.findById(categoryId);
        if (!category) {
            return res.status(404).json({ code: 404, message: '无效的网课分类' });
        }
        
        // 并发锁防刷逻辑
        const queryKey = `${categoryId}:${user}`;
        if (activeQueries.has(queryKey)) {
            return res.status(429).json({ code: 429, message: '该账号正在查询中，请勿重复提交' });
        }
        activeQueries.add(queryKey);
        
        try {
            const mxResult = await mxPlatform.queryCourses(school, user, pass, category);
            
            // 归一化处理：MX 平台返回的数据结构比较杂，有的是 {data: []}，有的是 {0: {}, 1: {}}
            let normalizedData = [];
            
            if (mxResult) {
                let rawList = mxResult.data || mxResult;
                
                if (typeof rawList === 'string') {
                    try { rawList = JSON.parse(rawList); } catch(e) {}
                }

                if (rawList && typeof rawList === 'object' && !Array.isArray(rawList)) {
                    if (rawList.data && Array.isArray(rawList.data)) {
                        normalizedData = rawList.data;
                    } else {
                        const keys = Object.keys(rawList).filter(k => !isNaN(k));
                        if (keys.length > 0) {
                            normalizedData = keys.map(k => rawList[k]);
                        } else if (!rawList.code && !rawList.msg) {
                            normalizedData = [rawList];
                        }
                    }
                } else if (Array.isArray(rawList)) {
                    normalizedData = rawList;
                }
            }

            if (normalizedData.length > 0) {
                 const stats = await PlatformConfig.findOne({ platformCode: category.docking || 'mx' });
                 let warning = '';
                 if (stats && stats.queryCount > 20) {
                     const ratio = (stats.orderCount / stats.queryCount) * 100;
                     if (ratio < 2) {
                         warning = `\n\n⚠️ 警告：当前平台[下单/查课]比例为 ${ratio.toFixed(2)}%，已低于安全阈值(2%)。继续查询每单将扣除0.1积分。`;
                     }
                 }

                 res.json({ 
                     code: 200, 
                     message: '查课成功' + warning, 
                     data: normalizedData,
                     _raw: mxResult
                 });
                 // 能查到课程就证明这组凭据有效，解除之前因误判/改密留下的冷却。
                 credentialCooldown.clear(user, pass);
            } else {
                 const errorMsg = mxResult?.msg || mxResult?.message || '该账号下未查询到有效课程';
                 return fail(res, { status: 400, code: 'INVALID_PARAMETER', message: errorMsg });
            }
        } finally {
            // 确保并发锁一定会释放
            activeQueries.delete(queryKey);
        }
    } catch (error) {
        if (error.code === 'UPSTREAM_CREDENTIAL_REJECTED') {
            // 上游明确拒绝凭据：写冷却，后续请求不再打到上游。
            credentialCooldown.markRejected(
                req.body.user,
                req.body.pass,
                error.publicMessage || error.message
            );
            logger.warn('[QueryCourse] Upstream rejected the credential', {
                account: String(req.body.user || '').slice(0, 64)
            });
            return fail(res, {
                status: 400,
                code: 'UPSTREAM_CREDENTIAL_REJECTED',
                message: `${error.publicMessage || '账号或密码错误'}。请核对密码后再试；连续输错会导致学习通账号被临时冻结。`
            });
        }
        // 上游登录学习通超时：这不是客户端网络故障，也不能当成「账号密码没错」。
        // 直接把 504 和「不要连续点击」的理由说清楚，避免用户靠重试把账号试进冻结。
        if (error.code === 'UPSTREAM_TIMEOUT'
            || error.code === 'ECONNABORTED'
            || error.code === 'ETIMEDOUT') {
            logger.warn('[QueryCourse] Upstream login timed out', {
                account: String(req.body.user || '').slice(0, 64),
                code: error.code
            });
            return fail(res, {
                status: 504,
                code: 'UPSTREAM_TIMEOUT',
                message: '上游登录学习通超时，暂时拿不到课程列表。这次查询可能仍在上游进行，请不要连续点击；等 1 分钟后再试。'
            });
        }
        logger.error(`[QueryCourse] ${error.message}`, { stack: error.stack });
        res.status(500).json({ code: 500, message: '服务器内部错误，请稍后重试' });
    }
};

/**
 * 提交订单 (本地生成订单 -> 向上游请求 -> 写入 remoteOrderId)
 *
 * 两种身份：
 *   - 带 Bearer token（小程序）：扣账号额度（CourseQuota）
 *   - 不带 token、带 cardCode（免登录站点）：直接扣卡密次数（CardSecret）
 *
 * 「先验卡再建单」的顺序不能反：卡不可用时连批次都不该留下。
 */
exports.submitOrder = async (req, res) => {
    try {
        const { school, user, pass, categoryId, courseList, duration, idempotencyKey, cardCode } = req.body;
        const tokenUserId = req.user?._id ? String(req.user._id) : '';
        const anonymous = !tokenUserId;

        if (!Array.isArray(courseList) || courseList.length === 0) {
            return res.status(400).json({ code: 400, message: '请至少选择一门课程' });
        }
        if (courseList.length > 20) {
            return res.status(400).json({ code: 400, message: '单次最多提交20门课程' });
        }
        if (anonymous && !String(cardCode || '').trim()) {
            return fail(res, {
                status: 403,
                code: 'CARD_SECRET_REQUIRED',
                message: '请输入卡密后再提交订单。'
            });
        }
        // 查课阶段刚被上游判定凭据错误时，这里直接拦住：入队只会让 worker 再打一遍上游。
        if (!anonymous && rejectIfCoolingDown(res, user, pass)) return;

        const category = await CourseCategory.findById(categoryId);
        if (!category) {
            return res.status(404).json({ code: 404, message: '系统不存在此网课' });
        }

        // 持卡可查回原批次。余额、卡有效期和凭据冷却仅限制新订单。
        let userId = tokenUserId;
        let cardId = '';
        let card;
        if (anonymous) {
            card = await cardQuota.findCardByCode(cardCode);
            if (!card) {
                return fail(res, {
                    status: 404,
                    code: 'CARD_SECRET_NOT_FOUND',
                    message: CARD_ERROR_MESSAGES.CARD_SECRET_NOT_FOUND
                });
            }
            cardId = String(card._id);
            userId = cardQuota.cardUserId(cardId);
        }

        const courses = courseList.map(normalizeCourse);
        const courseKeys = courses.map((course) => sha256(`${course.courseId}\n${course.courseName}`));
        if (new Set(courseKeys).size !== courseKeys.length) {
            return res.status(400).json({ code: 400, message: '课程列表包含重复项目' });
        }

        const requestDigest = buildOrderRequestDigest({
            school, user, pass, categoryId, courses, duration
        });
        const suppliedKey = String(idempotencyKey || req.get('Idempotency-Key') || '').trim();
        // 规范 §9 要求幂等键可界定；之前完全没校验，超长键会直接进哈希与唯一索引。
        // 只卡上限、不设 16 字符下限，避免打断已经在传短键的调用方。
        if (suppliedKey.length > 128) {
            return fail(res, {
                status: 400,
                code: 'VALIDATION_FAILED',
                message: '幂等键不能超过 128 个字符。',
                details: [{ field: 'Idempotency-Key', message: '长度必须在 128 个字符以内' }],
            });
        }
        const legacyKey = !suppliedKey;
        const effectiveKey = suppliedKey || `legacy:${requestDigest}:${Math.floor(Date.now() / 300000)}`;
        const idempotencyKeyHash = sha256(effectiveKey);
        const candidateBatchId = crypto.randomUUID();
        const batchFilter = { userId, idempotencyKeyHash };
        const cardError = () => cardQuota.cardErrorOf(card, courses.length)
            || (String(card.categoryId) !== String(categoryId)
                ? { status: 400, code: 'CARD_SECRET_CATEGORY_MISMATCH' }
                : null);

        let batch = anonymous ? await CourseOrderBatch.findOne(batchFilter).lean() : null;
        if (!batch) {
            if (anonymous) {
                if (rejectIfCoolingDown(res, user, pass)) return;
                const error = cardError();
                if (error) return fail(res, { ...error, message: CARD_ERROR_MESSAGES[error.code] });
            }
            try {
                batch = await CourseOrderBatch.findOneAndUpdate(
                    batchFilter,
                    {
                        $setOnInsert: {
                            batchId: candidateBatchId,
                            userId,
                            idempotencyKeyHash,
                            requestDigest,
                            legacyKey,
                            orderCount: courses.length,
                            createdAt: Date.now(),
                            updatedAt: Date.now()
                        }
                    },
                    { new: true, upsert: true, setDefaultsOnInsert: true }
                );
            } catch (error) {
                if (error?.code !== 11000) throw error;
                batch = await CourseOrderBatch.findOne(batchFilter);
            }
        }

        if (!batch || batch.requestDigest !== requestDigest) {
            return fail(res, {
                status: 409,
                code: 'ORDER_IDEMPOTENCY_CONFLICT',
                message: '同一幂等键不能用于不同的订单内容',
            });
        }

        if (anonymous && batch.batchId !== candidateBatchId) {
            const existingOrders = await CourseOrder.find({ batchId: batch.batchId, userId })
                .select('tradeNo status -_id')
                .sort({ createTime: 1 })
                .lean();
            if (existingOrders.length === batch.orderCount) {
                return queuedOrders(res, batch, existingOrders, true);
            }
            const hold = await QuotaHold.findOne({ batchId: batch.batchId }).lean();
            if (existingOrders.length && hold?.ordersFinalizedAt) {
                return queuedOrders(res, batch, existingOrders, true);
            }
            if (hold && !(hold.status === 'failed' && hold.failureCode === 'ORDER_NOT_CREATED')) {
                return fail(res, {
                    status: 409,
                    code: 'CONFLICT',
                    message: hold.status === 'failed'
                        ? '上一次提交未入队，冻结记录需要核对，请联系发卡人。'
                        : '上一次提交还在处理中，请稍后重试或查询进度。'
                });
            }
            if (rejectIfCoolingDown(res, user, pass)) return;
            if (hold) await QuotaHold.deleteOne({ _id: hold._id, status: 'failed', failureCode: 'ORDER_NOT_CREATED' });
        }

        // 卡密激活账号的 _id 固定为 web_<手机号>。普通小程序账号沿用原下单路径。
        const quotaRequired = anonymous || /^web_\d{11}$/.test(tokenUserId);
        const encryptedPassword = encrypt(pass);
        const quotaHold = anonymous
            ? await cardQuota.holdForCard({
                code: cardCode,
                categoryId,
                batchId: batch.batchId,
                times: courses.length
            })
            : quotaRequired ? await courseQuota.holdForBatch({
                userId,
                categoryId,
                batchId: batch.batchId,
                times: courses.length
            }) : null;

        if (quotaHold && !quotaHold.ok) {
            const status = quotaHold.status
                || (quotaHold.code === 'QUOTA_INSUFFICIENT' ? 403 : 409);
            return fail(res, {
                status,
                code: quotaHold.code || 'CONFLICT',
                message: (anonymous && CARD_ERROR_MESSAGES[quotaHold.code])
                    || (quotaHold.code === 'QUOTA_INSUFFICIENT'
                        ? '可用次数不足，请先购买卡密后再下单。'
                        : '上一次提交还在处理中，请稍后重试。')
            });
        }

        const orders = [];
        const orderWriteOptions = { new: true, upsert: true, setDefaultsOnInsert: true };
        if (anonymous) orderWriteOptions.maxTimeMS = 10_000;
        for (let index = 0; index < courses.length; index += 1) {
            if (anonymous && Date.now() - quotaHold.hold.createdAt >= cardQuota.ORDER_WRITE_WINDOW_MS) {
                throw new Error('Card order write window elapsed');
            }
            const course = courses[index];
            const submissionKey = sha256(`${batch.batchId}:${courseKeys[index]}`);
            const tradeNo = generateTradeNo();
            let order;
            try {
                order = await CourseOrder.findOneAndUpdate(
                    { submissionKey },
                    {
                        $setOnInsert: {
                            userId,
                            tradeNo,
                            batchId: batch.batchId,
                            submissionKey,
                            categoryId: String(categoryId),
                            cardId,
                            quotaRequired,
                            platformCode: category.docking || 'mx',
                            platformId: category.noun,
                            platformName: category.name || category.title || '未知平台',
                            school,
                            account: user,
                            password: encryptedPassword,
                            courseId: course.courseId,
                            courseName: course.courseName,
                            duration: duration || 30,
                            status: 'Pending',
                            statusText: '已入队',
                            createTime: Date.now(),
                            updateTime: Date.now()
                        }
                    },
                    orderWriteOptions
                );
            } catch (error) {
                if (error?.code !== 11000) throw error;
                order = await CourseOrder.findOne({ submissionKey });
            }
            if (!order) throw new Error('Unable to persist course order');
            orders.push({ tradeNo: order.tradeNo, status: order.status });
        }

        if (anonymous) await cardQuota.finalizeOrderWrite(quotaHold.hold);
        return queuedOrders(res, batch, orders, batch.batchId !== candidateBatchId);

    } catch (error) {
        logger.error(`[SubmitOrder] ${error.message}`, { stack: error.stack });
        return res.status(500).json({
            code: 500,
            message: '订单入队失败；若请求结果不明确，请先查看订单列表，不要直接重复提交'
        });
    }
};

exports.getOrderBatchStatus = async (req, res) => {
    try {
        const userId = req.user._id;
        const batchId = String(req.params.batchId || '').trim();
        if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(batchId)) {
            return res.status(400).json({ code: 400, message: '无效的订单批次号' });
        }
        const batch = await CourseOrderBatch.findOne({ batchId, userId }).lean();
        if (!batch) {
            return res.status(404).json({ code: 404, message: '订单批次不存在' });
        }
        const orders = await CourseOrder.find({ batchId, userId })
            .select('tradeNo status statusText remarks remoteOrderId updateTime')
            .sort({ createTime: 1 })
            .lean();
        const statuses = orders.map((order) => order.status);
        let state = 'completed';
        if (orders.length < batch.orderCount || statuses.some((status) => ['Pending', 'Submitting'].includes(status))) state = 'processing';
        else if (statuses.some((status) => ['ReconcilePending', 'Unknown'].includes(status))) state = 'attention_required';
        else if (statuses.some((status) => status === 'Failed')) state = 'completed_with_failures';

        return res.json({
            code: 200,
            data: {
                batchId,
                state,
                orderCount: batch.orderCount,
                orders
            }
        });
    } catch (error) {
        logger.error(`[OrderBatchStatus] ${error.message}`, { stack: error.stack });
        return res.status(500).json({ code: 500, message: '订单批次查询失败' });
    }
};

/**
 * 获取我的全部订单清单
 */
exports.getMyOrders = async (req, res) => {
    try {
        const userId = req.user._id;
        const { limit, skip } = parsePagination(req.query, { defaultLimit: 10, maxLimit: 50 });
        const keyword = req.query.keyword ? req.query.keyword.trim().slice(0, 80) : '';
        const searchField = req.query.searchField ? req.query.searchField.trim() : '';

        const match = { userId, isHidden: { $ne: true }, account: { $ne: '' } };
        if (keyword) {
            const safeKeyword = escapeRegex(keyword);
            const regex = new RegExp(`^${safeKeyword}`, 'i');

            // 支持精确字段搜索：当 searchField 指定时，只搜索对应字段
            const allowedSearchFields = ['account', 'platformName', 'courseName', 'tradeNo'];
            if (searchField && allowedSearchFields.includes(searchField)) {
                match[searchField] = regex;
            } else {
                // 通用搜索模式：搜索多个字段
                const matchedCategories = await CourseCategory.find({
                    $or: [{ name: regex }, { title: regex }, { noun: regex }]
                }).select('noun').limit(100).lean();
                const matchedNouns = matchedCategories.map(c => c.noun);

                match.$or = [
                    { account: regex },
                    { platformName: regex },
                    { platformId: regex },
                    { platformId: { $in: matchedNouns } },
                    { platformCode: regex },
                    { courseName: regex },
                    { tradeNo: regex }
                ];
            }
        }

        // 并行执行查询 + 计数，提升性能
        const [orders, total] = await Promise.all([
            CourseOrder.find(match)
                .select('tradeNo platformCode platformId platformName school account courseId courseName duration status statusText progress remarks price isMiaoshua isManual createTime updateTime remoteOrderId remoteOid')
                .lean()
                .sort({ createTime: -1 })
                .skip(skip)
                .limit(limit),
            CourseOrder.countDocuments(match)
        ]);

        // 兼容历史订单的显示
        const nouns = [...new Set(orders.map(o => o.platformId))];
        const categories = await CourseCategory.find({ noun: { $in: nouns } }).lean();
        const categoryMap = {};
        categories.forEach(c => { categoryMap[c.noun] = c.name });

        const enrichedOrders = orders.map(order => {
            return serializeOrderForClient({
                ...order,
                platformName: order.platformName || categoryMap[order.platformId] || order.platformCode
            });
        });

        res.json({ code: 200, data: { list: enrichedOrders, total } });
    } catch (error) {
        logger.error(`[GetMyOrders] ${error.message}`, { stack: error.stack });
        res.status(500).json({ code: 500, message: '服务器内部错误，请稍后重试' });
    }
};

/**
 * 查询单笔订单进度 (触发第三方实时接口，将结果覆写回本地数据库)
 */
exports.refreshProgress = async (req, res) => {
    try {
        const userId = req.user._id;
        const { tradeNo } = req.body;

        const order = await CourseOrder.findOne({ tradeNo, userId });
        if (!order) {
            return res.status(404).json({ code: 404, message: '找不到订单，或无权操作此订单' });
        }

        if (!order.remoteOrderId && !order.remoteOid) {
            return fail(res, { status: 400, code: 'INVALID_PARAMETER', message: '该订单为无底单异常流，无法查到远程进度' });
        }

        const category = await CourseCategory.findOne({ noun: order.platformId });
        const orderId = order.remoteOid || order.remoteOrderId;
        const mxRes = await mxPlatform.queryProgress(order.account, category, orderId);

        if (mxRes && mxRes.code == 1 && mxRes.data && mxRes.data.length > 0) {
            const row = mxRes.data[0];
            order.statusText = row.status || order.statusText;
            
            let rawProgress = row.process;
            if (rawProgress === 'NAN%' || !rawProgress) {
                const progressMatch = (row.remarks || '').match(/进度:(\d+)\/100/);
                if (progressMatch) rawProgress = progressMatch[1] + '%';
            }
            order.progress = (rawProgress && rawProgress !== 'NAN%') ? rawProgress : order.progress;
            order.remarks = row.remarks || order.remarks;

            if (row.status === '已完成' || row.status === '已完结') order.status = 'Completed';
            if (row.status === '异常' || row.status === '失败') order.status = 'Failed';
            
            if (order.isManual) {
                if (row.kcname) order.courseName = row.kcname;
                if (row.school) order.school = row.school;
                if (row.ptname) order.platformName = row.ptname;
                if (row.id) order.remoteOid = row.id;
                if (row.kcid) order.courseId = row.kcid;
                
                if (row.addtime) {
                    const timeStr = row.addtime.replace(/-/g, '/');
                    const remoteTime = new Date(timeStr).getTime();
                    if (!isNaN(remoteTime)) {
                        order.createTime = remoteTime;
                        order.markModified('createTime');
                    }
                }
            } else {
                if (!order.courseName && row.kcname) order.courseName = row.kcname;
                if (!order.school && row.school) order.school = row.school;
                if (!order.platformName && row.ptname) order.platformName = row.ptname;
                if (!order.remoteOid && row.id) order.remoteOid = row.id;
            }

            await order.save();
            return res.json({ code: 200, message: '进度已刷新', data: serializeOrderForClient(order) });
        } else {
            return res.json({ code: 200, message: mxRes?.msg || '已请求刷新，请稍后再试', data: serializeOrderForClient(order) });
        }

    } catch (error) {
        logger.error(`[RefreshProgress] ${error.message}`, { stack: error.stack });
        res.status(500).json({ code: 500, message: '服务器内部错误，请稍后重试' });
    }
};

/**
 * 补刷订单
 */
exports.retryOrder = async (req, res) => {
    try {
        const userId = req.user._id;
        const { tradeNo } = req.body;

        const order = await CourseOrder.findOne({ tradeNo, userId });
        if (!order) {
            return res.status(404).json({ code: 404, message: '找不到订单，或无权操作此订单' });
        }

        if (!order.remoteOrderId) {
            return fail(res, { status: 400, code: 'INVALID_PARAMETER', message: '该订单为无底单异常流，无法远程补刷' });
        }

        const mxRes = await mxPlatform.retryOrder(order.account, decrypt(order.password), order.remoteOrderId, order.platformCode);

        if (mxRes && (mxRes.code == 1 || mxRes.code == 0)) {
            order.status = 'Processing';
            order.statusText = '已补刷';
            order.remarks = mxRes.msg || '操作成功，请稍后再查进度';
            await order.save();
            return res.json({ code: 200, message: '补单提交成功', data: serializeOrderForClient(order) });
        } else {
            return fail(res, { status: 400, code: 'INVALID_PARAMETER', message: mxRes?.msg || '操作失败' });
        }
    } catch (error) {
        logger.error(`[RetryOrder] ${error.message}`, { stack: error.stack });
        res.status(500).json({ code: 500, message: '服务器内部错误，请稍后重试' });
    }
};

function maskPublicAccount(account) {
    const value = String(account || '');
    return value.length > 7
        ? value.substring(0, 3) + '****' + value.substring(value.length - 4)
        : value.length > 2 ? value.substring(0, 2) + '***' : '***';
}

function normalizePublicProgress(value, remarks = '', fallback = '未提供') {
    let text = String(value ?? '').trim();
    if (!text || /^nan%?$/i.test(text)) {
        text = String(remarks).match(/进度[:：]\s*(\d+(?:\.\d+)?)\/100/)?.[1] || '';
    }
    if (/^-?\d+(?:\.\d+)?\s*%?$/.test(text)) {
        return `${Math.min(100, Math.max(0, Number(text.replace('%', '').trim())))}%`;
    }
    return text || fallback;
}

function parsePublicOrderTime(value) {
    // 源站 addtime 没有时区，按源站使用的北京时间解释，而非服务器本地时区。
    const text = String(value || '').trim();
    const timestamp = Date.parse(/^\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}$/.test(text)
        ? `${text.replace(' ', 'T')}+08:00` : text);
    return Number.isFinite(timestamp) ? timestamp : null;
}

/** 公开查单里单笔订单的形状。卡密查询与账号查询共用，避免两处脱敏口径走偏。 */
function toPublicOrder(order) {
    return {
        recordKey: `local:${order.tradeNo}`,
        tradeNo: order.tradeNo,
        account: maskPublicAccount(order.account),
        courseName: order.courseName,
        statusText: order.statusText || '进行中',
        progress: normalizePublicProgress(order.progress, order.remarks, '0%'),
        remarks: order.remarks || '',
        updateTime: order.updateTime,
        createTime: order.createTime,
        canRefresh: Boolean(order.remoteOrderId || order.remoteOid)
    };
}

async function searchPublicOrders(q, res, { allowCard = false } = {}) {
    if (typeof q !== 'string' || q.trim().length < 2 || q.length > 128) {
        return fail(res, { status: 400, code: 'INVALID_PARAMETER', message: '请输入有效的订单号或下单账号' });
    }
    const keyword = q.trim();

    // 卡密查询：免登录站点上，用户手上可能只有卡、没有订单号和账号。
    // 先按卡密形态试一次；查不到卡就继续走订单号 / 账号，不要在这里直接判死
    // ——纯数字学号也有极小概率长得像卡密，误判的代价不能是「查不到自己的单」。
    const card = await cardQuota.findCardByCode(keyword);
    if (card) {
        res.setHeader('Cache-Control', 'no-store');
        if (!allowCard) return fail(res, {
            status: 400,
            code: 'INVALID_PARAMETER',
            message: '请在网课下单页使用卡密查询。'
        });
        const cardOrders = await CourseOrder.find({ cardId: String(card._id), isHidden: { $ne: true } })
            .select('tradeNo account courseName statusText progress remarks updateTime createTime platformCode remoteOrderId remoteOid')
            .sort({ createTime: -1 })
            .limit(100)
            .lean();
        return res.json({
            code: 200,
            data: cardOrders.map(toPublicOrder),
            card: cardQuota.cardView(card)
        });
    }

    const regex = new RegExp(`^${escapeRegex(keyword)}$`, 'i');
    // 隐藏记录只用于过滤，防止源站结果重新暴露已隐藏的记录。
    const orders = await CourseOrder.find({ $or: [{ tradeNo: regex }, { account: regex }] })
        .select('tradeNo account courseName statusText progress remarks updateTime createTime platformCode remoteOrderId remoteOid isHidden')
        .sort({ createTime: -1 })
        .lean();
    const byTradeNo = orders.some(order => regex.test(order.tradeNo));
    const matchedOrders = byTradeNo ? orders.filter(order => regex.test(order.tradeNo)) : orders;
    const safeOrders = matchedOrders.filter(order => !order.isHidden).map(toPublicOrder);
    // 记录编号只查询该笔本地记录，不展开该账号的其他订单。
    if (byTradeNo) return res.json({ code: 200, data: safeOrders });

    let upstream;
    try {
        upstream = await mxPlatform.queryOrdersByAccount(keyword);
    } catch (error) {
        logger.warn('[PublicSearch] Upstream lookup unavailable', { code: error.code });
        if (!safeOrders.length) {
            return fail(res, { status: 502, code: 'UPSTREAM_UNAVAILABLE', message: '记录查询暂时不可用，请稍后重试' });
        }
        return res.json({
            code: 200, data: safeOrders, partial: true,
            message: '暂时无法获取最新记录，当前仅展示本地已保存的记录，请稍后重试。'
        });
    }

    const localByRemoteId = new Map();
    const hiddenRemoteIds = new Set();
    const hiddenCourseNames = new Set();
    for (const order of orders) {
        if (order.platformCode !== 'mx') continue;
        const ids = [order.remoteOid, order.remoteOrderId].filter(Boolean).map(id => String(id).trim());
        for (const id of ids) {
            if (order.isHidden) hiddenRemoteIds.add(id);
            else localByRemoteId.set(id, `local:${order.tradeNo}`);
        }
        // 缺少源站 ID 的隐藏旧记录只能保守屏蔽同账号同名课程，不能据此关联订单。
        if (order.isHidden && !ids.length) hiddenCourseNames.add(String(order.courseName || '').trim());
    }
    const safeByKey = new Map(safeOrders.map(order => [order.recordKey, order]));
    const seenRemoteIds = new Set();
    for (const row of upstream.data) {
        const remoteId = String(row.id).trim();
        if (seenRemoteIds.has(remoteId) || hiddenRemoteIds.has(remoteId)
            || hiddenCourseNames.has(row.kcname.trim())) continue;
        seenRemoteIds.add(remoteId);
        const local = safeByKey.get(localByRemoteId.get(remoteId));
        const progress = {
            statusText: row.status || local?.statusText || '未提供',
            progress: normalizePublicProgress(row.process, row.remarks, local?.progress),
            remarks: row.remarks || local?.remarks || '',
            queriedAt: upstream.queriedAt
        };
        if (local) {
            Object.assign(local, progress);
        } else {
            safeOrders.push({
                recordKey: `upstream:${sha256(`mx:${remoteId}`)}`,
                tradeNo: '',
                account: maskPublicAccount(row.user),
                courseName: row.kcname,
                ...progress,
                updateTime: null,
                createTime: parsePublicOrderTime(row.addtime),
                canRefresh: false
            });
        }
    }
    safeOrders.sort((a, b) => (b.createTime || 0) - (a.createTime || 0));
    return res.json({ code: 200, data: safeOrders });
}

/** 免登录自查：仅返回脱敏后的本地和源站记录，不创建本地订单。 */
exports.publicSearch = async (req, res) => {
    try {
        if (req.method === 'POST') {
            res.setHeader('Cache-Control', 'no-store');
            return await searchPublicOrders(req.body?.q, res, { allowCard: true });
        }
        return await searchPublicOrders(req.query.q, res);
    } catch (error) {
        logger.error('[PublicSearch] Query failed', { code: error.code });
        return fail(res, { status: 500, code: 'INTERNAL_ERROR', message: '系统繁忙，请稍后再试' });
    }
};

/**
 * 公开强制刷新 (免登录)
 * 为单笔订单触发上游同步
 */
exports.publicRefresh = async (req, res) => {
    try {
        if (req.body.q !== undefined) return await searchPublicOrders(req.body.q, res);
        const { tradeNo } = req.body;
        // 公开接口：只接受字符串，拒绝 {"$gt":""} 这类查询操作符对象
        if (typeof tradeNo !== 'string' || !tradeNo || tradeNo.length > 128) {
            return res.status(400).json({ code: 400, message: '无效的订单号' });
        }

        // 仅根据订单号查询，且未隐藏的
        const order = await CourseOrder.findOne({ tradeNo, isHidden: { $ne: true } });
        if (!order) {
            return res.status(404).json({ code: 404, message: '未找到该订单，无法刷新' });
        }

        if (!order.remoteOrderId && !order.remoteOid) {
            return fail(res, { status: 400, code: 'INVALID_PARAMETER', message: '该订单为无底单异常流，无法获取远程进度' });
        }

        // 调用第三方同步逻辑 (与 refreshProgress 复用同样逻辑，但不带 userId 校验)
        const category = await CourseCategory.findOne({ noun: order.platformId });
        const orderId = order.remoteOid || order.remoteOrderId;
        const mxRes = await mxPlatform.queryProgress(order.account, category, orderId);

        if (mxRes && mxRes.code == 1 && mxRes.data && mxRes.data.length > 0) {
            const row = mxRes.data[0];
            order.statusText = row.status || order.statusText;
            
            let rawProgress = row.process;
            if (rawProgress === 'NAN%' || !rawProgress) {
                const progressMatch = (row.remarks || '').match(/进度:(\d+)\/100/);
                if (progressMatch) rawProgress = progressMatch[1] + '%';
            }
            order.progress = (rawProgress && rawProgress !== 'NAN%') ? rawProgress : order.progress;
            order.remarks = row.remarks || order.remarks;
            if (row.status === '已完成' || row.status === '已完结') order.status = 'Completed';
            if (row.status === '异常' || row.status === '失败') order.status = 'Failed';

            await order.save();
            
            // 数据脱敏后返回
            return res.json({ 
                code: 200, 
                message: '同步成功', 
                data: {
                    tradeNo: order.tradeNo,
                    statusText: order.statusText,
                    progress: normalizePublicProgress(order.progress, order.remarks),
                    remarks: order.remarks,
                    updateTime: order.updateTime,
                    queriedAt: Date.now()
                } 
            });
        } else {
            return res.json({ code: 200, message: mxRes?.msg || '已请求同步，请稍后再查', data: { tradeNo: order.tradeNo } });
        }

    } catch (error) {
        logger.error(`[PublicRefresh] ${error.message}`, { stack: error.stack });
        res.status(500).json({ code: 500, message: '服务器繁忙，请稍后再试' });
    }
};
