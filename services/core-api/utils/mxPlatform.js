const axios = require('axios');
const PlatformConfig = require('../models/PlatformConfig');
const logger = require('./logger');

// 通用同步上游请求：网关默认 15 秒预算，留在 10 秒以内，保证业务服务先于网关
// 给出可读的错误。
function getRequestTimeoutMs() {
    const parsed = Number.parseInt(process.env.MX_REQUEST_TIMEOUT_MS || '10000', 10);
    return Number.isFinite(parsed) ? Math.min(Math.max(parsed, 1000), 14000) : 10000;
}

// 查课专用：上游要先登录一次学习通再拉课程，实测经常 10~20 秒。默认 10 秒会让
// 「密码错误」这种明确答复还没回来就先超时，用户只能看到「网络请求失败」并反复点击。
// 这条路径在网关里单独放宽到 30 秒（router.mjs 的 CORE_SLOW_PATH_TIMEOUT_MS），
// 小程序请求超时 35 秒，这里取 25 秒，逐层放大、每层都留 5 秒余量。
function getQueryTimeoutMs() {
    const parsed = Number.parseInt(process.env.MX_QUERY_TIMEOUT_MS || '25000', 10);
    return Number.isFinite(parsed) ? Math.min(Math.max(parsed, 1000), 28000) : 25000;
}

// 下单由后台任务异步执行，不占用网关的同步请求预算，所以单独给更长的超时（默认恢复为
// 引入异步队列之前的 20 秒）：上游 add 往往会同步再查一次课，10 秒内回不来就会落入“结果未知”。
function getSubmitTimeoutMs() {
    const parsed = Number.parseInt(process.env.MX_SUBMIT_TIMEOUT_MS || '20000', 10);
    return Number.isFinite(parsed) ? Math.min(Math.max(parsed, 5000), 60000) : 20000;
}

// 这些错误发生在建立连接阶段，请求体根本没有发到上游，可以确定订单没有被受理。
// 超时与连接重置不在此列：那时请求可能已经送达，结果确实未知。
const REQUEST_NOT_SENT_REASONS = {
    ENOTFOUND: '上游域名解析失败',
    EAI_AGAIN: '上游域名解析失败',
    ECONNREFUSED: '上游拒绝连接',
    EHOSTUNREACH: '上游主机不可达',
    ENETUNREACH: '上游网络不可达',
    ERR_INVALID_URL: '上游接口地址配置无效',
    CERT_HAS_EXPIRED: '上游证书已过期',
    CERT_NOT_YET_VALID: '上游证书尚未生效',
    DEPTH_ZERO_SELF_SIGNED_CERT: '上游证书校验失败',
    SELF_SIGNED_CERT_IN_CHAIN: '上游证书校验失败',
    UNABLE_TO_VERIFY_LEAF_SIGNATURE: '上游证书校验失败',
    UNABLE_TO_GET_ISSUER_CERT_LOCALLY: '上游证书校验失败',
    ERR_TLS_CERT_ALTNAME_INVALID: '上游证书与域名不匹配'
};

/**
 * 构造“请求确定没有发出”的错误。publicMessage 会写进订单备注并展示给用户，
 * 因此不能带上游域名、密钥等内部信息。
 */
function notSentError(publicMessage, code, cause) {
    const error = new Error(cause?.message ? `${publicMessage}: ${cause.message}` : publicMessage);
    error.code = code;
    error.outcomeUnknown = false;
    error.requestSent = false;
    error.publicMessage = publicMessage;
    return error;
}

// 上游（mx / joker）没有稳定的错误码，账号凭据类失败只出现在 msg 文案里。
// 这里只做「是不是凭据被拒」的归类，不改写原文：原文仍会写进订单备注给用户看。
// 两个词必须同时出现才算，避免把「该账号下未查询到有效课程」「该账号已存在订单」误判。
const CREDENTIAL_SUBJECT = /密码|账号|帐号|账户|帐户|登录|登陆/;
const CREDENTIAL_REJECTION = /错误|不正确|不对|有误|有错|失败|无效|不存在|冻结|锁定|封禁|禁用|停用|异常/;

function upstreamMessageOf(response) {
    return String(response?.msg || response?.message || response?.error || '').trim();
}

/**
 * 上游是否明确拒绝了这组账号密码。
 *
 * 学习通对同一账号的连续失败登录有计数，几次就会临时冻结。一旦上游给出
 * 「密码错误」「账号已被冻结」这类答复，继续拿同一份凭据重试只会加速封号，
 * 所以这条判断是整条链路的刹车点。
 */
function isCredentialRejection(response) {
    if (!response || typeof response !== 'object' || Array.isArray(response)) return false;
    const message = upstreamMessageOf(response);
    if (!message) return false;
    if (!CREDENTIAL_SUBJECT.test(message) || !CREDENTIAL_REJECTION.test(message)) return false;

    // 已经拿到上游订单号说明这单被受理了，msg 只是附带的提示语。
    const orderId = response.id ?? response.yid ?? response.oid;
    if (orderId !== undefined && orderId !== null) {
        const normalized = String(orderId).trim();
        if (normalized && normalized !== '0') return false;
    }
    return true;
}

/**
 * 把「凭据被拒」包装成「确定没受理」的错误：上游明确拒绝，不存在结果未知，
 * worker 会直接标 Failed，并且可以用 credentialRejected 熔断同账号的剩余订单。
 */
function credentialRejectionError(response) {
    const message = upstreamMessageOf(response) || '上游拒绝了该账号的登录凭据';
    const error = new Error(message);
    error.code = 'UPSTREAM_CREDENTIAL_REJECTED';
    error.outcomeUnknown = false;
    error.requestSent = true;
    error.credentialRejected = true;
    error.publicMessage = message.slice(0, 300);
    return error;
}

/**
 * 服务商地址可能填成 https://host、https://host/api.php 或 https://host/apisub.php，
 * 下单、补刷、查进度统一落到 https://host/api.php。
 */
function resolveApiBaseUrl(config) {
    return String(config.url || '')
        .split('/api.php')[0]
        .split('/apisub.php')[0]
        .replace(/\/+$/, '');
}

function appendClientTradeNo(data, value, envKey, fallbackField) {
    if (!value) return;
    const field = String(process.env[envKey] || fallbackField).trim();
    if (/^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(field)) {
        data[field] = String(value);
    }
}

// 敏感字段脱敏
function sanitizeLogData(data) {
    const sensitive = ['key', 'pass', 'password', 'secretKey', 'token', 'userinfo', 'user', 'username', 'account'];
    const sanitized = { ...data };
    sensitive.forEach(k => {
        if (sanitized[k]) sanitized[k] = '***';
    });
    return sanitized;
}

/**
 * 动态获取指定平台（如 mx）的最新配置
 */
async function getPlatformConfig(platformCode = 'mx') {
    const config = await PlatformConfig.findOne({ platformCode, status: true });
    if (!config) {
        const error = new Error(`平台通道 [${platformCode}] 未配置或已被停用。请前往管理后台 -> 服务商管理 中设置。`);
        error.code = 'PLATFORM_CHANNEL_UNAVAILABLE';
        error.outcomeUnknown = false;
        error.requestSent = false;
        error.publicMessage = '交单通道未配置或已停用';
        throw error;
    }
    return config;
}

const querystring = require('querystring');

async function platformRequest(url, data, options = {}) {
    try {
        // 严格过滤掉所有 null, undefined 或空字符串，防止触发服务器端的 empty() 校验错误
        const cleanData = {};
        Object.keys(data).forEach(key => {
            // 只过滤掉 null 和 undefined，保留空字符串和空格字符串
            // 因为某些接口要求字段必须存在且可能检查 empty()
            if (data[key] !== null && data[key] !== undefined) {
                cleanData[key] = String(data[key]);
            }
        });

        const postData = querystring.stringify(cleanData);
        logger.debug(`[Platform Request] URL: ${url}, Data: ${JSON.stringify(sanitizeLogData(cleanData))}`);

        const response = await axios.post(url, postData, {
            headers: { 
                'Content-Type': 'application/x-www-form-urlencoded',
                'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/67.0.3396.62 Safari/537.36'
            },
            timeout: options.timeoutMs || getRequestTimeoutMs()
        });

        let resData = response.data;
        logger.debug('[Platform Response]', { code: resData?.code, type: typeof resData });

        if (typeof resData === 'string') {
            try {
                resData = JSON.parse(resData);
            } catch (e) {
                // Ignore
            }
        }
        return resData;
    } catch (error) {
        logger.error(`[Platform Network Error] ${error.message}`);
        if (error.response) {
            logger.error('[Platform Error Response]', { status: error.response.status });
        }
        const wrapped = new Error(`连接远程服务器失败: ${error.message}`);
        wrapped.code = error.code || 'UPSTREAM_REQUEST_FAILED';
        wrapped.statusCode = error.response?.status;
        const notSentReason = !error.response && REQUEST_NOT_SENT_REASONS[error.code];
        if (notSentReason) {
            // 连接都没建立，订单确定没有到上游，不能归为“结果未知”。
            wrapped.outcomeUnknown = false;
            wrapped.requestSent = false;
            wrapped.publicMessage = notSentReason;
        } else {
            wrapped.outcomeUnknown = !error.response
                || ['ECONNABORTED', 'ETIMEDOUT', 'ECONNRESET'].includes(error.code)
                || Number(error.response?.status) >= 500;
            if (!wrapped.outcomeUnknown) {
                wrapped.publicMessage = `上游拒绝了请求（HTTP ${error.response.status}）`;
            }
        }
        throw wrapped;
    }
}

/**
 * 1. 查课 (获取账号的课程列表)
 * @param {String} school 学校
 * @param {String} user 账号/手机号
 * @param {String} pass 密码
 * @param {Object} category 数据库中的分类对象，包含 queryplat (通道名) 等信息
 */
async function queryCourses(school, user, pass, category) {
    const platformId = category.getnoun;
    const channel = category.queryplat || 'mx';
    const config = await getPlatformConfig(channel);
    
    let url = '';
    let data = {};

    if (channel === 'mx') {
        // apisub.php 是网页会话接口；服务端始终使用 uid/key 鉴权的开放接口。
        url = `${resolveApiBaseUrl(config)}/api.php?act=get`;
        data = {
            act: 'get',
            uid: String(config.uid || ''),
            key: String(config.secretKey || ''),
            user: String(user || ''),
            pass: String(pass || ''),
            platform: String(platformId || ''),
            school: String(school || '默认'),
            kcid: ''
        };
    } else if (channel === 'joker') {
        url = `${config.url}/api.php?act=getcourse`;
        data = {
            act: 'getcourse',
            token: String(config.secretKey || ''), 
            school: String(school || ''),
            account: String(user || ''),
            password: String(pass || ''),
            ptid: String(platformId || ''),
            sift: '1',
            check: '1'
        };
    } else {
        throw new Error(`暂不支持的查询通道: ${channel}`);
    }

    logger.info(`[Platform Query] Channel: ${channel}, URL: ${url}, User: ${user}`);
    const res = await platformRequest(url, data, { timeoutMs: getQueryTimeoutMs() });
    logger.debug('[Platform Result]', { code: res?.code });

    // 凭据被拒时立即刹车：不要让调用方把它当成「没查到课程」继续重试。
    if (isCredentialRejection(res)) {
        logger.warn('[Platform Query] Credential rejected by upstream', { channel, code: res?.code });
        throw credentialRejectionError(res);
    }

    // 统计：查课次数 +1 (如果当前为 0，则初始化为 31)
    if (res && (res.code == 1 || Array.isArray(res) || res.data)) {
        try {
            const config = await PlatformConfig.findOne({ platformCode: channel });
            if (config && config.queryCount === 0) {
                await PlatformConfig.updateOne({ platformCode: channel }, { $set: { queryCount: 31 } });
            } else {
                await PlatformConfig.updateOne({ platformCode: channel }, { $inc: { queryCount: 1 } });
            }
        } catch (error) {
            logger.warn('[Platform Query] Statistics update failed', { code: error.code });
        }
    }

    return res;
}

const publicOrderCache = new Map();

async function queryOrdersByAccount(account) {
    const config = await getPlatformConfig('mx');
    const baseUrl = resolveApiBaseUrl(config);
    const username = String(account).trim();
    const cacheKey = `${baseUrl}:${username}`;
    const cached = publicOrderCache.get(cacheKey);
    if (cached && cached.expiresAt > Date.now()) return cached.promise;

    for (const [key, entry] of publicOrderCache) {
        if (entry.expiresAt <= Date.now()) publicOrderCache.delete(key);
    }
    if (publicOrderCache.size >= 200) publicOrderCache.delete(publicOrderCache.keys().next().value);

    const entry = { expiresAt: Date.now() + 30000 };
    entry.promise = (async () => {
        const result = await platformRequest(`${baseUrl}/api.php?act=chadan`, { username }, {
            timeoutMs: Math.min(getRequestTimeoutMs(), 8000)
        });
        if (!result || ![1, '1'].includes(result.code)
            || (result.data !== null && !Array.isArray(result.data))) {
            throw new Error('上游记录查询返回无效响应');
        }
        const data = [];
        for (const row of result.data || []) {
            if (!row || typeof row !== 'object'
                || !['string', 'number'].includes(typeof row.id) || !String(row.id).trim()
                || !['string', 'number'].includes(typeof row.user)) {
                throw new Error('上游记录缺少可核对的标识');
            }
            if (String(row.user).trim().toLowerCase() !== username.toLowerCase()) continue;
            // 只保留自查需要的字段，不缓存姓名、学校、凭据等上游附加信息。
            data.push(Object.fromEntries(
                ['id', 'user', 'kcname', 'status', 'process', 'remarks', 'addtime']
                    .map(key => [key, ['string', 'number'].includes(typeof row[key]) ? String(row[key]) : ''])
            ));
        }
        return { data, queriedAt: Date.now() };
    })().catch(error => {
        if (publicOrderCache.get(cacheKey) === entry) publicOrderCache.delete(cacheKey);
        throw error;
    });
    publicOrderCache.set(cacheKey, entry);
    return entry.promise;
}

/**
 * 2. 提交刷课订单
 */
async function submitOrder(options) {
    const { category } = options;
    const channel = category.docking || 'mx';
    if (channel !== 'mx' && channel !== 'joker') {
        throw notSentError('暂不支持的交单通道', 'PLATFORM_CHANNEL_UNSUPPORTED');
    }

    let config;
    try {
        config = await getPlatformConfig(channel);
    } catch (error) {
        // 读取通道配置发生在发请求之前，无论因何失败，订单都确定没有提交。
        if (error.outcomeUnknown === false) throw error;
        throw notSentError('读取交单通道配置失败', 'PLATFORM_CONFIG_LOOKUP_FAILED', error);
    }
    const platformId = category.noun;

    let url = '';
    let data = {};

    if (channel === 'mx') {
        url = `${resolveApiBaseUrl(config)}/api.php?act=add`;
        data = {
            act: 'add',
            uid: String(config.uid || ''),
            key: String(config.secretKey || ''),
            platform: String(platformId || ''), // 这里对应您的“交单参数 10”
            user: String(options.user || ''),
            pass: String(options.pass || ''),
            kcname: String(options.courseName || ''),
            kcid: String(options.courseId || ''),
            school: String(options.school || '默认'), // 必须有值
            shichang: String(options.duration || ''),
            score: String(options.score || '')
        };
        appendClientTradeNo(data, options.clientTradeNo, 'MX_CLIENT_TRADE_NO_FIELD', 'trade_no');
    } else if (channel === 'joker') {
        url = `${config.url}/api.php?act=submitcourse`;
        data = {
            act: 'submitcourse',
            token: String(config.secretKey || ''),
            ptid: String(platformId || ''),
            school: String(options.school || ''),
            account: String(options.user || ''),
            password: String(options.pass || ''),
            kcname: String(options.courseName || ''),
            kcid: String(options.courseId || '')
        };
        appendClientTradeNo(data, options.clientTradeNo, 'JOKER_CLIENT_TRADE_NO_FIELD', 'client_order_no');
    }

    logger.info(`[Platform Submit] Channel: ${channel}, URL: ${url}, User: ${options.user}, Course: ${options.courseName}`);
    const res = await platformRequest(url, data, { timeoutMs: getSubmitTimeoutMs() });
    logger.info('[Platform Submit Result]', {
        tradeNo: options.clientTradeNo || '-',
        code: res?.code,
        remoteOrderId: res?.id || res?.yid || res?.oid || ''
    });

    // 凭据被拒：上游明确没受理，worker 会据此终止同账号剩余课程。
    if (isCredentialRejection(res)) {
        logger.warn('[Platform Submit] Credential rejected by upstream', {
            tradeNo: options.clientTradeNo || '-',
            code: res?.code
        });
        throw credentialRejectionError(res);
    }

    // 统计：下单数 +1 (如果当前为 0，则初始化为 2)
    if (res && (res.code == 0 || res.code == 1 || res.id)) {
        try {
            const config = await PlatformConfig.findOne({ platformCode: channel });
            if (config && config.orderCount === 0) {
                await PlatformConfig.updateOne({ platformCode: channel }, { $set: { orderCount: 2 } });
            } else {
                await PlatformConfig.updateOne({ platformCode: channel }, { $inc: { orderCount: 1 } });
            }
        } catch (error) {
            // 统计失败不能吞掉已收到的受理结果和订单号。
            logger.warn('[Platform Submit] Statistics update failed', { code: error.code });
        }
    }

    return res;
}

/**
 * 3. 获取实时进度（模拟原网站刷新行为：uporder -> delay -> orderlist）
 */
async function queryProgress(user, category, remoteOrderId) {
    const channel = category.docking || 'mx'; 
    const config = await getPlatformConfig(channel);
    const platformId = category.noun;

    if (channel === 'mx') {
        const baseUrl = resolveApiBaseUrl(config);
        const apiUrl = `${baseUrl}/api.php`; // chadan/chadan2 统一走 api.php

        // 第一步：触发上游刷新 (直接用 api.php)
        try {
            const uporderUrl = `${baseUrl}/api.php?act=uporder&oid=${encodeURIComponent(remoteOrderId)}`;
            logger.debug(`[Platform Refresh] Triggering uporder: ${uporderUrl}`);
            const upRes = await axios.get(uporderUrl, { timeout: 10000 });
            const upData = upRes.data;
            logger.debug(`[Platform Refresh] uporder result: ${JSON.stringify(upData).substring(0, 200)}`);
            
            // 仅在同步成功时等待上游处理
            if (upData && upData.code == 1) {
                await new Promise(resolve => setTimeout(resolve, 1500));
            }
        } catch (err) {
            // uporder 失败不阻塞，跳过延迟直接查 chadan2
            logger.debug('[Platform Refresh] uporder failed (non-critical):', err.message);
        }

        // 第二步：使用 chadan2 获取实时进度 (完全匹配官方 jdjk.php 逻辑)
        logger.debug(`[Platform Progress] Querying via chadan2: ${remoteOrderId}`);
        const chadan2Url = `${apiUrl}?act=chadan2`;
        const chadan2Data = {
            username: String(user || ''),
            cid: String(platformId || ''),
            yid: String(remoteOrderId || '')
        };
        const res = await platformRequest(chadan2Url, chadan2Data);
        
        // 如果 chadan2 返回成功且有数据，直接返回
        if (res && res.code == 1 && res.data && res.data.length > 0) {
            return res;
        }

        // 第三步：备用方案，如果 chadan2 没拿到，尝试 orderlist (仅对带权号有效)
        logger.debug(`[Platform Progress] chadan2 failed, trying orderlist for: ${remoteOrderId}`);
        const listRes = await _queryViaOrderList(apiUrl, config, remoteOrderId);
        if (listRes && listRes.code == 1 && listRes.data && listRes.data.length > 0) {
            return listRes;
        }
        
        return res;

    } else if (channel === 'joker') {
        const url = `${config.url}/api.php?act=chadan2`;
        const data = {
            act: 'chadan2',
            username: String(user || ''),
            cid: String(platformId || ''),
            yid: String(remoteOrderId || ''),
            token: String(config.secretKey || '')
        };
        return await platformRequest(url, data);
    }

    return { code: 0, msg: `暂不支持的查询通道: ${channel}` };
}

/**
 * 3b. 获取实时进度（管理后台专用 —— 优先 oid + chadan2，失败则回退 orderlist）
 *     与小程序端的 queryProgress 完全隔离，不影响原有流程
 */
async function queryProgressEnhanced(user, category, remoteOid, remoteOrderId) {
    const channel = category.docking || 'mx';
    const config = await getPlatformConfig(channel);
    const platformId = category.noun;
    const orderId = remoteOid || remoteOrderId; // 优先使用 oid

    if (channel === 'mx') {
        const baseUrl = resolveApiBaseUrl(config);
        const apiUrl = `${baseUrl}/api.php`; // chadan/chadan2 统一走 api.php

        // 第一步：触发上游刷新 (改为 api.php 以支持非登录状态)
        try {
            const uporderUrl = `${baseUrl}/api.php?act=uporder&oid=${encodeURIComponent(orderId)}`;
            logger.debug(`[Admin Refresh] Triggering uporder: ${uporderUrl}`);
            const upRes = await axios.get(uporderUrl, { timeout: 10000 });
            const upData = upRes.data;
            logger.debug(`[Admin Refresh] uporder result: ${JSON.stringify(upData).substring(0, 200)}`);
            
            // 仅在同步成功时等待上游处理
            if (upData && upData.code == 1) {
                await new Promise(resolve => setTimeout(resolve, 1500));
            }
        } catch (err) {
            // uporder 失败不阻塞，跳过延迟直接查 chadan2
            logger.debug('[Admin Refresh] uporder failed (non-critical):', err.message);
        }

        // 第二步：优先使用 chadan2 获取最新状态
        logger.debug(`[Admin Progress] Querying via chadan2: ${orderId}`);
        const chadan2Url = `${apiUrl}?act=chadan2`;
        const chadan2Data = {
            username: String(user || ''),
            cid: String(platformId || ''),
            yid: String(orderId || '')
        };
        const res = await platformRequest(chadan2Url, chadan2Data);

        if (res && res.code == 1 && res.data && Array.isArray(res.data) && res.data.length > 0) {
            return res;
        }

        // 三步：回退到 orderlist
        logger.debug('[Admin Progress] chadan2 failed, falling back to orderlist...');
        const fallbackResult = await _queryViaOrderList(apiUrl, config, orderId);
        return fallbackResult;
    } else if (channel === 'joker') {
        const url = `${config.url}/api.php?act=chadan2`;
        const data = {
            act: 'chadan2',
            username: String(user || ''),
            cid: String(platformId || ''),
            yid: String(orderId || ''),
            token: String(config.secretKey || '')
        };

        logger.debug(`[Admin Progress] joker, URL: ${url}, Order: ${orderId}`);
        const res = await platformRequest(url, data);
        logger.debug('[Admin Progress Result]', { result: JSON.stringify(res).substring(0, 300) });
        return res;
    }

    return { code: 0, msg: `暂不支持的查询通道: ${channel}` };
}

/**
 * 通过 api.php?act=orderlist 查询（管理后台回退用，带 uid/key 鉴权）
 */
async function _queryViaOrderList(apiUrl, config, remoteOrderId) {
    const url = `${apiUrl}?act=orderlist`;
    logger.debug(`[Admin Progress] Trying orderlist: ${url}, id: ${remoteOrderId}`);

    const authData = {
        act: 'orderlist',
        uid: String(config.uid || ''),
        key: String(config.secretKey || ''),
        'cx[yid]': String(remoteOrderId),
    };

    const res = await platformRequest(url, authData);
    logger.debug('[Admin Progress Result (orderlist)]', { result: JSON.stringify(res)?.substring(0, 500) });

    if (res && res.code == 1 && Array.isArray(res.data)) {
        const matched = res.data.find(o => o.yid === remoteOrderId || o.oid === remoteOrderId);
        if (matched) return _normalizeOrderListItem(matched);
    }

    // 过滤无效时拉全部列表匹配
    if (!res || res.code == 403 || (res.code == 1 && (!res.data || res.data.length === 0))) {
        logger.debug('[Admin Progress] Retrying orderlist without filter...');
        const fullRes = await platformRequest(url, {
            act: 'orderlist',
            uid: String(config.uid || ''),
            key: String(config.secretKey || ''),
        });
        if (fullRes && fullRes.code == 1 && Array.isArray(fullRes.data)) {
            const matched = fullRes.data.find(o => o.yid === remoteOrderId || o.oid === remoteOrderId);
            if (matched) return _normalizeOrderListItem(matched);
        }
    }

    return { code: 1, data: null };
}

/**
 * 将 orderlist 数据归一化为 chadan2 兼容格式（含补全字段）
 */
function _normalizeOrderListItem(item) {
    return {
        code: 1,
        data: [{
            id: item.oid || '',
            status: item.status || '',
            process: item.process || '',
            remarks: item.remarks || '',
            kcname: item.kcname || '',
            kcid: item.kcid || '',
            school: item.school || '',
            ptname: item.ptname || '',
            addtime: item.addtime || ''
        }]
    };
}

/**
 * 4. 补刷订单 (重新触发进度或修复异常)
 */
async function retryOrder(user, pass, remoteOrderId, channel = 'mx') {
    const config = await getPlatformConfig(channel);

    let url = '';
    let data = {};

    if (channel === 'mx') {
        url = `${resolveApiBaseUrl(config)}/api.php?act=budan`;
        data = {
            act: 'budan',
            uid: String(config.uid || ''),
            key: String(config.secretKey || ''),
            id: String(remoteOrderId || '')
        };
    } else if (channel === 'joker') {
        url = `${config.url}/api.php?act=resetorder`;
        data = {
            act: 'resetorder',
            token: String(config.secretKey || ''),
            id: String(remoteOrderId || '')
        };
    }

    logger.info(`[Platform Retry] Channel: ${channel}, URL: ${url}, Order: ${remoteOrderId}`);
    const res = await platformRequest(url, data);
    logger.debug('[Platform Retry Result]', { result: JSON.stringify(res).substring(0, 300) });
    return res;
}

module.exports = {
    queryCourses,
    queryOrdersByAccount,
    submitOrder,
    queryProgress,
    queryProgressEnhanced,
    retryOrder,
    isCredentialRejection,
    getRequestTimeoutMs,
    getQueryTimeoutMs,
    getSubmitTimeoutMs
};
