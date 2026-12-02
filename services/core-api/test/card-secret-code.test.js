const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'card-secret-unit-test-secret';

const {
    ALPHABET,
    CODE_BODY_LENGTH,
    generateCode,
    generateCodes,
    normalizeCode,
    formatCode,
    hashCode,
    suffixOf
} = require('../utils/card-secret-code');
const cardSecret = require('../services/cardSecret');

test('generated code matches the documented shape', () => {
    const code = generateCode();
    assert.match(code, /^PXYB-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$/);
    // 易混字符不能出现在卡密里，否则客服每天都要处理「0 还是 O」
    assert.doesNotMatch(code.replace('PXYB', ''), /[01OIL]/);
});

test('generated codes are unique inside a batch', () => {
    const codes = generateCodes(500);
    assert.equal(codes.length, 500);
    assert.equal(new Set(codes).size, 500);
    for (const code of codes) {
        assert.equal(normalizeCode(code).length, CODE_BODY_LENGTH);
    }
});

test('normalize accepts the formats users actually paste', () => {
    const body = 'A3K9M2XT7Q4W';
    assert.equal(normalizeCode(`PXYB-${body.slice(0, 4)}-${body.slice(4, 8)}-${body.slice(8, 12)}`), body);
    assert.equal(normalizeCode(`pxyb ${body}`), body);
    assert.equal(normalizeCode(`  pxyb-a3k9-m2xt-7q4w  `), body);
    // 只贴后 12 位也要能用
    assert.equal(normalizeCode('a3k9 m2xt 7q4w'), body);
    // 全角连字符
    assert.equal(normalizeCode('PXYB－A3K9－M2XT－7Q4W'), body);
});

test('normalize rejects malformed input instead of guessing', () => {
    assert.equal(normalizeCode(''), null);
    assert.equal(normalizeCode(null), null);
    assert.equal(normalizeCode('PXYB-1234'), null);
    // 0/O/1/I/L 不在字母表里，必须判为非法而不是纠正
    assert.equal(normalizeCode('PXYB-0O1I-L2XT-7Q4W'), null);
    assert.equal(normalizeCode('PXYB-A3K9-M2XT-7Q4W-EXTRA'), null);
});

test('every alphabet character is reachable by normalize', () => {
    for (const char of ALPHABET) {
        const body = `${char}${'A'.repeat(CODE_BODY_LENGTH - 1)}`;
        assert.equal(normalizeCode(body), body);
    }
});

test('formatCode round-trips through normalize', () => {
    const body = 'A3K9M2XT7Q4W';
    const formatted = formatCode(body);
    assert.equal(formatted, 'PXYB-A3K9-M2XT-7Q4W');
    assert.equal(normalizeCode(formatted), body);
});

test('hash is stable and pepper-dependent', () => {
    const body = 'A3K9M2XT7Q4W';
    assert.equal(hashCode(body, 'pepper-a'), hashCode(body, 'pepper-a'));
    assert.notEqual(hashCode(body, 'pepper-a'), hashCode(body, 'pepper-b'));
    assert.equal(hashCode(body, 'pepper-a').length, 64);
});

test('suffix keeps the last four characters for support lookup', () => {
    assert.equal(suffixOf('A3K9M2XT7Q4W'), '7Q4W');
    assert.equal(suffixOf(''), '');
});

test('redeem rejects a malformed code before touching the database', async () => {
    const result = await cardSecret.redeem({
        code: 'not-a-card',
        userId: 'user-1',
        idempotencyKey: 'key-1'
    });
    assert.equal(result.ok, false);
    assert.equal(result.status, 404);
    assert.equal(result.code, 'CARD_SECRET_NOT_FOUND');
});

test('redeem requires an idempotency key', async () => {
    const result = await cardSecret.redeem({
        code: generateCode(),
        userId: 'user-1'
    });
    assert.equal(result.ok, false);
    assert.equal(result.status, 400);
    assert.equal(result.code, 'IDEMPOTENCY_KEY_REQUIRED');
});
