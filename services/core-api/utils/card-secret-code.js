/**
 * 卡密编码工具。
 *
 * 这里只放纯函数：生成、归一化、指纹。不碰数据库，便于单测。
 * 核销走 HMAC 指纹而不是明文，卡密明文只以密文形式落库（导出时解密）。
 */
const crypto = require('crypto');

// 31 个字符，刻意去掉 0/O、1/I/L 这类肉眼易混的字符。
// 用户是照着微信截图或纸质卡手输的，少一个歧义字符就少一类客服工单。
const ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
const CODE_BODY_LENGTH = 12;
const DEFAULT_PREFIX = 'PXYB';

function randomBody(length = CODE_BODY_LENGTH) {
    let body = '';
    for (let index = 0; index < length; index += 1) {
        // randomInt 内部是拒绝采样，不会像 % 31 那样引入模偏差。
        body += ALPHABET[crypto.randomInt(0, ALPHABET.length)];
    }
    return body;
}

/**
 * 生成一张卡密的明文，形如 PXYB-7K3M-9QXT-2WHD。
 */
function generateCode(prefix = DEFAULT_PREFIX) {
    const body = randomBody();
    return [prefix, body.slice(0, 4), body.slice(4, 8), body.slice(8, 12)]
        .filter(Boolean)
        .join('-');
}

/**
 * 批量生成，批内去重。
 *
 * 12 位 × log2(31) ≈ 59.4 bit，单批 500 张的碰撞概率可以忽略，
 * 但去重成本极低，顺手做掉，免得真撞上时排查半天。
 */
function generateCodes(count, prefix = DEFAULT_PREFIX) {
    const seen = new Set();
    const codes = [];
    let guard = 0;
    while (codes.length < count) {
        guard += 1;
        if (guard > count * 20) throw new Error('Unable to generate unique card secret codes');
        const code = generateCode(prefix);
        if (seen.has(code)) continue;
        seen.add(code);
        codes.push(code);
    }
    return codes;
}

/**
 * 归一化用户输入。
 *
 * 用户可能带着空格、全角连字符、小写、或者只贴了后 12 位。
 * 返回 null 表示格式不对，调用方直接按「卡号不存在」处理，不要提示得太具体。
 */
function normalizeCode(input, prefix = DEFAULT_PREFIX) {
    if (typeof input !== 'string') return null;
    const compact = input
        .toUpperCase()
        // 全角空格、全角连字符（U+FF0D）、各种破折号、下划线，用户从微信或纸张抄过来时都会有
        .replace(/[\s\u3000\uFF0D\u2010-\u2015\-_]/g, '');
    if (!compact) return null;

    let body = compact;
    if (body.startsWith(prefix)) body = body.slice(prefix.length);
    if (body.length !== CODE_BODY_LENGTH) return null;
    for (const char of body) {
        if (!ALPHABET.includes(char)) return null;
    }
    return body;
}

/**
 * 展示用的分组格式，用于导出与客服核对。
 */
function formatCode(body, prefix = DEFAULT_PREFIX) {
    if (!body || body.length !== CODE_BODY_LENGTH) return '';
    return [prefix, body.slice(0, 4), body.slice(4, 8), body.slice(8, 12)].join('-');
}

function resolvePepper(env = process.env) {
    const pepper = env.CORE_CARD_SECRET_PEPPER
        || env.CORE_ENCRYPTION_KEY
        || env.ENCRYPTION_KEY
        || env.CORE_JWT_SECRET
        || env.JWT_SECRET;
    if (!pepper) throw new Error('Card secret pepper is not configured');
    return pepper;
}

/**
 * 卡密指纹。
 *
 * 用 HMAC 而不是裸 SHA-256：卡密只有 59 bit 熵，裸哈希在拿到库的前提下
 * 可以离线穷举。HMAC 把「拿到库」升级成「拿到库 + 拿到密钥」。
 *
 * 注意：换 pepper 等于让所有既有卡密失效，这个值一旦上线就不能动。
 */
function hashCode(body, pepper = resolvePepper()) {
    return crypto.createHmac('sha256', pepper).update(String(body), 'utf8').digest('hex');
}

function suffixOf(body) {
    return String(body || '').slice(-4);
}

module.exports = {
    ALPHABET,
    CODE_BODY_LENGTH,
    DEFAULT_PREFIX,
    generateCode,
    generateCodes,
    normalizeCode,
    formatCode,
    hashCode,
    suffixOf,
    resolvePepper
};
