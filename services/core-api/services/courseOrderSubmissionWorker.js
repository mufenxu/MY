const CourseOrder = require('../models/CourseOrder');
const CourseCategory = require('../models/CourseCategory');
const mxPlatform = require('../utils/mxPlatform');
const credentialCooldown = require('../utils/credentialCooldown');
const { decrypt } = require('../utils/crypto');
const logger = require('../utils/logger');
const courseQuota = require('./courseQuota');

const DEFAULT_CONCURRENCY = 3;
const DEFAULT_POLL_INTERVAL_MS = 5000;
const STALE_SUBMISSION_MS = 2 * 60 * 1000;
// 上游受理即视为服务已开始（Processing），失败则把次数退回可用（Failed）。
// ReconcilePending 刻意不在表里：结果未知时保持冻结，等对账结束再定。
const QUOTA_OUTCOME_BY_STATUS = {
    Processing: 'committed',
    Completed: 'committed',
    Failed: 'released'
};
// 一次下单会按课程拆成多条订单，它们共用同一组账号密码。第一条被上游判定
// 凭据错误之后，剩下的每一条都只是在给学习通累加失败登录次数。
const CREDENTIAL_BLOCKED_REMARKS = '该账号已被上游判定账号凭据错误，这门课未再提交；请核对密码后重新下单';

let timer = null;
let drainPromise = null;
let drainAgain = false;

function configuredConcurrency() {
    const parsed = Number.parseInt(process.env.ORDER_SUBMIT_CONCURRENCY || '', 10);
    return Number.isFinite(parsed)
        ? Math.min(Math.max(parsed, 1), 10)
        : DEFAULT_CONCURRENCY;
}

function configuredPollInterval() {
    const parsed = Number.parseInt(process.env.ORDER_SUBMIT_POLL_INTERVAL_MS || '', 10);
    return Number.isFinite(parsed)
        ? Math.min(Math.max(parsed, 1000), 60000)
        : DEFAULT_POLL_INTERVAL_MS;
}

/**
 * 同一账号的订单必须串行。
 *
 * 上游每接一单都要拿账号密码登录一次学习通，并发提交同一账号会被判成异常登录；
 * 密码错的时候并发更是直接把失败次数翻倍。组间仍然并发，不同账号互不影响。
 */
function groupByAccount(candidates) {
    const groups = new Map();
    for (const candidate of candidates) {
        const key = String(candidate.account || '').trim().toLowerCase();
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push(candidate);
    }
    return [...groups.values()];
}

async function runAccountGroups(groups, limit, handler) {
    let cursor = 0;
    const workers = Array.from(
        { length: Math.max(1, Math.min(limit, groups.length)) },
        async () => {
            while (cursor < groups.length) {
                const group = groups[cursor++];
                for (const candidate of group) {
                    const outcome = await handler(candidate);
                    // 凭据被拒后这个账号剩余课程一律不再发请求，即使批量更新失败也停。
                    if (outcome === 'credential_rejected') break;
                }
            }
        }
    );
    await Promise.all(workers);
}

/**
 * 订单状态落库后结算次数额度。
 *
 * 这是次生动作：额度结算失败绝不能让订单卡在 Submitting，
 * 所以全部吞掉异常并记日志，由对账任务兜底。
 */
async function settleQuotaForOrder(order, status) {
    const outcome = QUOTA_OUTCOME_BY_STATUS[status];
    if (!outcome || !order?.batchId || order.quotaRequired === false) return;

    try {
        await courseQuota.settleOrder({
            tradeNo: order.tradeNo,
            batchId: order.batchId,
            userId: String(order.userId),
            categoryId: order.categoryId,
            outcome
        });
    } catch (error) {
        logger.error('[CourseOrderWorker] Quota settlement failed', {
            tradeNo: order.tradeNo,
            targetStatus: status,
            message: error.message
        });
    }
}

async function markOrder(orderId, status, values = {}) {
    const updated = await CourseOrder.findOneAndUpdate(
        { _id: orderId, status: 'Submitting' },
        {
            $set: {
                status,
                updateTime: Date.now(),
                ...values
            }
        },
        { new: true }
    );
    if (!updated) {
        logger.error('[CourseOrderWorker] Lost status ownership while finalizing an order', {
            orderId: String(orderId),
            targetStatus: status
        });
        return updated;
    }
    await settleQuotaForOrder(updated, status);
    return updated;
}

async function loadCategory(order) {
    if (order.categoryId) {
        const byId = await CourseCategory.findById(order.categoryId);
        if (byId) return byId;
    }
    return CourseCategory.findOne({ noun: order.platformId });
}

/**
 * 账号处于凭据冷却期时，把这个账号所有待提交订单一次性收口。
 *
 * 这些订单从未发到上游（本账号的前一次提交已经被明确拒绝），所以直接标 Failed
 * 是安全的：不会出现「上游其实受理了」的未知结果。只改 Pending，绝不碰已经
 * Submitting 或已有上游订单号的单子。
 */
async function failPendingForAccount(account, remarks) {
    if (!account) return 0;

    // 先取到具体订单再定向更新：这批单会退还次数，必须逐单结算，
    // 不能只拿 modifiedCount 就完事。用 _id 限定也避免把查询之后新入队的单误伤。
    const pending = await CourseOrder.find({ account, status: 'Pending' })
        .select('tradeNo batchId userId categoryId quotaRequired')
        .lean();
    if (!pending.length) return 0;

    const result = await CourseOrder.updateMany(
        { account, status: 'Pending', _id: { $in: pending.map((order) => order._id) } },
        {
            $set: {
                status: 'Failed',
                statusText: '未受理',
                remarks,
                updateTime: Date.now()
            }
        }
    );

    for (const order of pending) {
        await settleQuotaForOrder(order, 'Failed');
    }

    return Number(result?.modifiedCount) || 0;
}

function upstreamMessage(response) {
    return String(response?.msg || response?.message || '').trim().slice(0, 200);
}

function unknownOutcomeReason(error) {
    if (['ECONNABORTED', 'ETIMEDOUT'].includes(error.code)) return '上游响应超时';
    if (error.code === 'ECONNRESET') return '与上游的连接被中断';
    if (Number(error.statusCode) >= 500) return `上游服务异常（HTTP ${error.statusCode}）`;
    return '';
}

async function processClaimedOrder(order) {
    const category = await loadCategory(order);
    if (!category) {
        await markOrder(order._id, 'Failed', {
            statusText: '配置错误',
            remarks: '订单对应的课程平台配置不存在'
        });
        return 'failed';
    }

    let plainPassword;
    try {
        plainPassword = decrypt(order.password);
    } catch (error) {
        // 解密发生在请求上游之前，订单确定没有提交。
        logger.error(`[CourseOrderWorker] Credential decrypt failed for ${order.tradeNo}`, {
            message: error.message
        });
        await markOrder(order._id, 'Failed', {
            statusText: '未受理',
            remarks: '订单凭据无法解密，未提交到上游；请重新下单'
        });
        return 'failed';
    }

    // 账号还在凭据冷却期内：这条订单连上游都不打，直接收口。
    // 队列里可能有别的批次在同一账号下排队，所以按账号收口，不只按 batchId。
    const cooldown = credentialCooldown.read(order.account, plainPassword);
    if (cooldown) {
        const reason = `该账号近期被上游拒绝登录（${cooldown.message || '账号或密码错误'}），为免冻结未再提交；请核对密码后重新下单`;
        await markOrder(order._id, 'Failed', {
            statusText: '未受理',
            remarks: reason.slice(0, 500)
        });
        const stopped = await failPendingForAccount(order.account, reason.slice(0, 500));
        logger.warn('[CourseOrderWorker] Account is cooling down, orders were not submitted', {
            orderId: String(order._id),
            stopped
        });
        return 'credential_rejected';
    }

    try {
        const response = await mxPlatform.submitOrder({
            school: order.school,
            user: order.account,
            pass: plainPassword,
            category,
            courseId: order.courseId,
            courseName: order.courseName,
            duration: order.duration,
            clientTradeNo: order.tradeNo
        });
        const rawOrderId = response && (response.id || response.yid || response.oid);
        const remoteOrderId = ['string', 'number'].includes(typeof rawOrderId)
            ? String(rawOrderId).trim() : '';
        const hasCode = response && !Array.isArray(response)
            && ['string', 'number'].includes(typeof response.code)
            && /^-?\d+$/.test(String(response.code));

        if (hasCode && Number(response.code) === 0 && remoteOrderId && remoteOrderId !== '0') {
            await markOrder(order._id, 'Processing', {
                remoteOrderId: String(remoteOrderId),
                statusText: '进行中',
                remarks: '第三方已受理'
            });
            return 'accepted';
        }

        if (!hasCode || Number(response.code) >= 0) {
            // 非标准响应不能证明请求被拒绝；保留待核对状态，避免诱导重复提交。
            const hint = upstreamMessage(response);
            const reason = hasCode && Number(response.code) === 0
                ? '上游未返回订单号' : '上游响应无法确认是否受理';
            await markOrder(order._id, 'ReconcilePending', {
                statusText: '待核对',
                remarks: hint
                    ? `${reason}，上游提示：${hint}；请先核对上游是否已有此单，勿直接重复提交`
                    : '上游响应无法确认是否受理，或未返回有效订单号；请先核对，勿直接重复提交'
            });
            return 'unknown';
        }

        await markOrder(order._id, 'Failed', {
            statusText: '未受理',
            remarks: String(response?.msg || response?.message || '第三方明确拒绝订单').slice(0, 500)
        });
        return 'rejected';
    } catch (error) {
        const outcomeUnknown = error.outcomeUnknown !== false;
        logger.error(`[CourseOrderWorker] Submission ${outcomeUnknown ? 'outcome unknown' : 'not accepted'} for ${order.tradeNo}`, {
            message: error.message,
            code: error.code
        });
        if (error.credentialRejected === true) {
            const reason = String(error.publicMessage || error.message || '上游拒绝该账号的登录凭据').slice(0, 500);
            await markOrder(order._id, 'Failed', {
                statusText: '未受理',
                remarks: reason
            });
            // 写冷却：这个账号在冷却窗口内不再向学习通发起任何登录，
            // 包括队列里其他批次的待提交订单。
            credentialCooldown.markRejected(order.account, plainPassword, reason);
            const stopped = await failPendingForAccount(
                order.account,
                `${CREDENTIAL_BLOCKED_REMARKS}（上游提示：${reason.slice(0, 120)}）`
            );
            logger.warn('[CourseOrderWorker] Credential rejection stopped the rest of the batch', {
                orderId: String(order._id),
                batchId: order.batchId || '',
                stopped
            });
            return 'credential_rejected';
        }
        if (!outcomeUnknown) {
            const reason = String(error.publicMessage || error.message || '第三方明确拒绝订单').slice(0, 500);
            await markOrder(order._id, 'Failed', {
                statusText: '未受理',
                remarks: error.requestSent === false ? `未提交到上游：${reason}` : reason
            });
            return 'failed';
        }
        const reason = unknownOutcomeReason(error);
        await markOrder(order._id, 'ReconcilePending', {
            statusText: '待核对',
            remarks: `提交结果未知${reason ? `（${reason}）` : ''}，系统不会自动重投；请等待人工或上游核对`
        });
        return 'unknown';
    }
}

async function claimAndProcess(orderId) {
    const now = Date.now();
    const order = await CourseOrder.findOneAndUpdate(
        {
            _id: orderId,
            status: 'Pending',
            submissionKey: { $type: 'string' },
            batchId: { $type: 'string', $ne: '' }
        },
        {
            $set: {
                status: 'Submitting',
                statusText: '提交中',
                lastSubmitAttemptAt: now,
                updateTime: now
            },
            $inc: { submitAttempts: 1 }
        },
        { new: true }
    );
    if (!order) return 'skipped';
    return processClaimedOrder(order);
}

async function drainOnce() {
    await recoverStaleSubmissions();
    const candidates = await CourseOrder.find({
        status: 'Pending',
        submissionKey: { $type: 'string' },
        batchId: { $type: 'string', $ne: '' }
    })
        .select('_id account')
        .sort({ createTime: 1 })
        .limit(50)
        .lean();
    if (candidates.length === 0) return 0;
    await runAccountGroups(
        groupByAccount(candidates),
        configuredConcurrency(),
        (candidate) => claimAndProcess(candidate._id)
    );
    return candidates.length;
}

async function recoverLegacyPendingOrders() {
    return CourseOrder.updateMany(
        {
            status: 'Pending',
            $or: [
                { submissionKey: { $exists: false } },
                { submissionKey: { $not: { $type: 'string' } } },
                { batchId: { $exists: false } },
                { batchId: '' }
            ]
        },
        {
            $set: {
                status: 'ReconcilePending',
                statusText: '待核对',
                remarks: '历史待处理订单的上游结果未知；升级后不会自动重投',
                updateTime: Date.now()
            }
        }
    );
}

async function recoverStaleSubmissions() {
    const staleBefore = Date.now() - STALE_SUBMISSION_MS;
    return CourseOrder.updateMany(
        { status: 'Submitting', lastSubmitAttemptAt: { $lte: staleBefore } },
        {
            $set: {
                status: 'ReconcilePending',
                statusText: '待核对',
                remarks: '提交任务失去执行上下文，结果未知；系统不会自动重投',
                updateTime: Date.now()
            }
        }
    );
}

function kick() {
    if (drainPromise) {
        drainAgain = true;
        return drainPromise;
    }

    drainPromise = (async () => {
        do {
            drainAgain = false;
            const processed = await drainOnce();
            if (processed === 50) drainAgain = true;
        } while (drainAgain);
    })().catch((error) => {
        logger.error('[CourseOrderWorker] Drain failed', { message: error.message, stack: error.stack });
    }).finally(() => {
        drainPromise = null;
    });
    return drainPromise;
}

async function start() {
    await recoverLegacyPendingOrders();
    await recoverStaleSubmissions();
    if (!timer) {
        timer = setInterval(kick, configuredPollInterval());
        timer.unref?.();
    }
    kick();
}

async function stop() {
    if (timer) {
        clearInterval(timer);
        timer = null;
    }
    if (drainPromise) await drainPromise;
}

module.exports = {
    claimAndProcess,
    // 只给单测用：验证同账号串行与凭据熔断，生产入口是 kick()/start()。
    drainOnce,
    kick,
    processClaimedOrder,
    recoverLegacyPendingOrders,
    recoverStaleSubmissions,
    start,
    stop
};
