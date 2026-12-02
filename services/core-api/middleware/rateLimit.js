const rateLimit = require('express-rate-limit');
const { fail } = require('../utils/respond');

/**
 * 所有限流器共用的超限响应。
 *
 * 不要改回 `message: '...'`：express-rate-limit v8 在只给字符串时会走 res.send(string)，
 * Content-Type 变成 text/html，前端 response.json() 直接抛 SyntaxError，
 * 用户看到的是“网络错误”而不是“请求过于频繁”。
 */
function createRateLimitedHandler(message) {
    return (req, res, _next, options) => {
        const retryAfter = Math.ceil(options.windowMs / 1000);
        res.setHeader('Retry-After', String(retryAfter));
        return fail(res, {
            status: options.statusCode || 429,
            code: 'RATE_LIMITED',
            message,
            retryAfter,
            requestId: req.id,
        });
    };
}

// 全局兜底（按 IP）：15 分钟 1000 次
exports.globalLimiter = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 1000,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('Too many requests from this IP, please try again later.'),
});

// 登录（按 IP）：每小时 15 次失败尝试
exports.authLimiter = rateLimit({
    windowMs: 60 * 60 * 1000,
    max: 15,
    skipSuccessfulRequests: true,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('登录尝试过于频繁，请一小时后再试'),
});

// 扫码登录（按 IP）：15 分钟 200 次
exports.scanLimiter = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 200,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('请求过于频繁，请稍后再试'),
});

// Token 交换（按 IP）：15 分钟 30 次，防止暴力枚举 tempAuthCode
exports.exchangeLimiter = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 30,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('操作过于频繁，请稍后再试'),
});

// 公开查询（按 IP）：每分钟 30 次
exports.publicSearchLimiter = rateLimit({
    windowMs: 1 * 60 * 1000,
    max: 30,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('查询频率过快，请稍后再试'),
});

// 卡密明文导出：每个管理员每小时 5 次。
// 导出等于把一批卡变成可流通的现金，被撞库成功一次就能刷走一整批，限流比审计更靠前。
// 按用户而不是按 IP：办公室多个管理员共用一个出口 IP，按 IP 会互相挤占额度。
exports.cardSecretExportLimiter = rateLimit({
    windowMs: 60 * 60 * 1000,
    max: 5,
    standardHeaders: true,
    legacyHeaders: false,
    keyGenerator: (req) => String(req.user?._id || req.user?.userId || 'anonymous'),
    handler: createRateLimitedHandler('导出过于频繁，请一小时后再试'),
});

// 网页端用户登录 / 首卡激活（按 IP）：15 分钟 30 次失败尝试。
// 只算失败：校园网出口是一个 IP，几百人共用，按总数算会把正常注册的人挡在外面。
exports.customerAuthLimiter = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 30,
    skipSuccessfulRequests: true,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('操作过于频繁，请 15 分钟后再试'),
});

// 网页端核销卡密（按用户）：10 分钟 20 次。卡密熵足够高，这里只是防有人拿脚本试号。
exports.customerRedeemLimiter = rateLimit({
    windowMs: 10 * 60 * 1000,
    max: 20,
    standardHeaders: true,
    legacyHeaders: false,
    keyGenerator: (req) => String(req.user?._id || 'anonymous'),
    handler: createRateLimitedHandler('核销过于频繁，请稍后再试'),
});

// 公开同步刷新（按 IP）：每 10 分钟 5 次，保护上游额度
exports.publicRefreshLimiter = rateLimit({
    windowMs: 10 * 60 * 1000,
    max: 5,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('您的同步操作过于频繁，请 10 分钟后再试（每个订单每10分钟限5次）'),
});

// 免登录查课（按 IP）：10 分钟 40 次。
// 查课每次都要登录上游，是这条链路上最贵的一步；但校园 / 公司共用出口 IP 很常见，
// 卡太死会把同一个 NAT 后面的正常用户互相挡掉，所以按「一次查课 10-20 秒」估上限。
exports.publicCourseQueryLimiter = rateLimit({
    windowMs: 10 * 60 * 1000,
    max: 40,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('查课过于频繁，请稍后再试'),
});

// 免登录下单（按 IP）：10 分钟 20 次。
// 下单必须持卡，滥用成本已经是钱；这里只挡脚本化的重复提交。
exports.publicCourseSubmitLimiter = rateLimit({
    windowMs: 10 * 60 * 1000,
    max: 20,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('提交过于频繁，请稍后再试'),
});

// 公开平台列表（按 IP）：10 分钟 300 次。
// 页面每次打开拉一次，校园网常常整栋楼共用一个出口 IP，
// 这里必须留足额度，只挡脚本化高频抓取。
exports.publicCategoryLimiter = rateLimit({
    windowMs: 10 * 60 * 1000,
    max: 300,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('请求过于频繁，请稍后再试'),
});

// 卡密验证（按 IP）：10 分钟 30 次。卡密熵约 59 bit，穷举不现实，这里只挡脚本刷接口。
exports.publicCardVerifyLimiter = rateLimit({
    windowMs: 10 * 60 * 1000,
    max: 30,
    standardHeaders: true,
    legacyHeaders: false,
    handler: createRateLimitedHandler('验证过于频繁，请稍后再试'),
});
