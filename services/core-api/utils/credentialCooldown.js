'use strict';

const crypto = require('node:crypto');

/**
 * 上游账号凭据失败的短期冷却。
 *
 * 学习通对同一账号的连续失败登录有计数，几次就会临时冻结账号；冻结之后即使
 * 密码改对了也要等平台解封。所以一旦上游明确拒绝过某组凭据，就必须在冷却窗口内
 * 停止用同一组凭据登录上游，否则用户反复点「立即查询」就会把账号真的点进冻结。
 *
 * 两层闸门：
 *   1. 密码层：同一组「账号 + 密码」被拒绝后，这段时间内不再试。用户改了密码
 *      就等于换了新凭据，可以立即重试——不然改完密码还要干等十分钟。
 *   2. 账号层：同一账号在窗口内累计失败到上限后整体锁住，防止有人靠不停换错密码
 *      绕过密码层，把学习通的失败计数刷满。
 *
 * 只认「上游明确拒绝凭据」这一种原因。超时、连接失败不能证明密码错了，不进入
 * 冷却，否则一次网络抖动就会误伤正常用户。
 *
 * 状态放内存：core-api 是单容器部署，和 controllers/courseOrderController 里的
 * activeQueries 同一口径；重启后冷却丢失最多让用户多试一次，不影响正确性。
 */

const DEFAULT_COOLDOWN_MS = 10 * 60 * 1000;
const DEFAULT_MAX_FAILURES = 3;
const MAX_ENTRIES = 500;

// accountKey:passHash -> { message, until }
const passwordCooldowns = new Map();
// accountKey -> { count, firstAt }
const accountFailures = new Map();
// accountKey -> { message, until }
const accountLocks = new Map();

function accountKey(account) {
    return String(account || '').trim().toLowerCase();
}

function passHash(pass) {
    const text = String(pass || '');
    if (!text) return '';
    return crypto.createHash('sha256').update(text, 'utf8').digest('hex').slice(0, 32);
}

function passwordKey(account, pass) {
    const key = accountKey(account);
    if (!key) return '';
    const hash = passHash(pass);
    return hash ? `${key}:${hash}` : key;
}

function configuredCooldownMs() {
    // 故意不做成环境变量：这是防封号的内部节奏，暴露给部署配置只会让不同环境
    // 的刹车阈值不一致；需要调整时改这里，并同步 test/credential-cooldown.test.js。
    return DEFAULT_COOLDOWN_MS;
}

function configuredMaxFailures() {
    return DEFAULT_MAX_FAILURES;
}

function trim(map) {
    const now = Date.now();
    for (const [key, entry] of map) {
        if (entry.until && entry.until <= now) map.delete(key);
    }
    while (map.size >= MAX_ENTRIES) {
        const oldest = map.keys().next().value;
        if (oldest === undefined) break;
        map.delete(oldest);
    }
}

/**
 * 读取冷却状态。传了 pass 才会检查密码层，不传只检查账号层。
 * @returns {null|{scope: 'account'|'password', message: String, until: Number, remainingMs: Number}}
 */
function read(account, pass) {
    const key = accountKey(account);
    if (!key) return null;
    const now = Date.now();

    const lock = accountLocks.get(key);
    if (lock) {
        if (lock.until > now) {
            return { scope: 'account', message: lock.message, until: lock.until, remainingMs: lock.until - now };
        }
        accountLocks.delete(key);
    }

    const pKey = passwordKey(account, pass);
    const entry = pKey && passwordCooldowns.get(pKey);
    if (entry) {
        if (entry.until > now) {
            return { scope: 'password', message: entry.message, until: entry.until, remainingMs: entry.until - now };
        }
        passwordCooldowns.delete(pKey);
    }
    return null;
}

/**
 * 记录一次「上游明确拒绝凭据」。
 * @param {String} account 用户填的上游账号
 * @param {String} pass 用户填的密码（用于区分「同一组错误凭据」和「换了一组」）
 * @param {String} message 上游返回的原始提示，会展示给用户
 * @param {Object} [options] durationMs / maxFailures 可覆盖默认值，主要给测试用
 * @returns {null|{until: Number, failures: Number, locked: Boolean}}
 */
function markRejected(account, pass, message, options = {}) {
    const key = accountKey(account);
    if (!key) return null;

    const now = Date.now();
    const durationMs = Number(options.durationMs) > 0 ? Number(options.durationMs) : configuredCooldownMs();
    const maxFailures = Number(options.maxFailures) > 0
        ? Math.floor(Number(options.maxFailures))
        : configuredMaxFailures();
    const text = String(message || '').slice(0, 300);

    const pKey = passwordKey(account, pass);
    if (pKey) {
        trim(passwordCooldowns);
        passwordCooldowns.set(pKey, { message: text, until: now + durationMs });
    }

    const window = accountFailures.get(key);
    const failures = window && window.firstAt + durationMs > now ? window.count + 1 : 1;
    accountFailures.set(key, { count: failures, firstAt: window && window.firstAt + durationMs > now ? window.firstAt : now });

    let locked = false;
    if (failures >= maxFailures) {
        trim(accountLocks);
        accountLocks.set(key, { message: text, until: now + durationMs });
        accountFailures.delete(key);
        locked = true;
    }

    return { until: now + durationMs, failures, locked };
}

/** 凭据被证明有效（例如查课成功）时解除这个账号的冷却与失败计数。 */
function clear(account, pass) {
    const key = accountKey(account);
    if (!key) return;
    const pKey = passwordKey(account, pass);
    if (pKey) passwordCooldowns.delete(pKey);
    accountFailures.delete(key);
    accountLocks.delete(key);
}

/** 仅供测试重置。 */
function reset() {
    passwordCooldowns.clear();
    accountFailures.clear();
    accountLocks.clear();
}

module.exports = {
    read,
    markRejected,
    clear,
    reset,
    DEFAULT_COOLDOWN_MS,
    DEFAULT_MAX_FAILURES
};
