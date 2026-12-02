/**
 * 额度对账总入口。
 *
 * 三件事：
 *   1. 卡密核销卡在 pending —— 卡已扣、次数没进账
 *   2. 下单冻结卡在 pending —— 订单没建成，次数要退回去
 *   3. 结算凭据 applied=false —— 订单终态已定，额度计数器没动
 *
 * 这里只负责编排和日志，具体补偿逻辑在各业务服务里。
 * 单飞锁是必须的：定时任务和后台「立即执行」撞在一起时，
 * 两条流程会同时扫到同一条 pending 记录，把额度加/退两次。
 * 服务层的租约抢占是第二道闸，防的是多实例部署。
 */

const cardSecret = require('./cardSecret');
const courseQuota = require('./courseQuota');
const logger = require('../utils/logger');

const SECTIONS = [
    ['redemptions', () => cardSecret.reconcilePendingRedemptions()],
    ['holds', () => courseQuota.reconcilePendingHolds()],
    ['settlements', () => courseQuota.reconcilePendingSettlements()]
];

let inFlight = null;

function isRunning() {
    return Boolean(inFlight);
}

function changedCount(sections) {
    const pick = (section, key) => Number(sections[section]?.[key] || 0);
    return pick('redemptions', 'fixed')
        + pick('redemptions', 'failed')
        + pick('holds', 'released')
        + pick('holds', 'promoted')
        + pick('holds', 'mismatched')
        + pick('settlements', 'applied')
        + pick('settlements', 'mismatched');
}

function logSummary(result) {
    const changed = changedCount(result.sections);
    if (!changed && !result.errors.length) {
        // 正常情况每 10 分钟一次，没必要刷 info 日志
        logger.debug(`[QuotaReconcile] 无待处理记录 (${result.durationMs}ms)`);
        return;
    }
    logger.info('[QuotaReconcile] 对账完成', result);
}

/**
 * 跑一轮对账。
 *
 * @param {{ trigger?: 'cron'|'manual' }} options
 * @returns {Promise<object>} 上一轮未结束时返回 { skipped: true }
 */
function runQuotaReconciliation({ trigger = 'cron' } = {}) {
    if (inFlight) {
        return Promise.resolve({
            skipped: true,
            reason: 'already-running',
            trigger
        });
    }

    const startedAt = Date.now();
    const run = (async () => {
        const result = { trigger, startedAt, sections: {}, errors: [] };

        for (const [name, execute] of SECTIONS) {
            try {
                result.sections[name] = await execute();
            } catch (error) {
                // 一段失败不影响另外两段
                result.sections[name] = null;
                result.errors.push({ section: name, message: error?.message || String(error) });
                logger.error(`[QuotaReconcile] ${name} 对账失败`, error);
            }
        }

        result.durationMs = Date.now() - startedAt;
        logSummary(result);
        return result;
    })();

    inFlight = run;
    return run.finally(() => {
        if (inFlight === run) inFlight = null;
    });
}

module.exports = {
    runQuotaReconciliation,
    isRunning
};
