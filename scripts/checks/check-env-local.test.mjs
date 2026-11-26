import assert from 'node:assert/strict';
import test from 'node:test';

import { inspectLocalEnv, parseEnvDocument } from './check-env-local.mjs';

const TEMPLATE = [
  '# [必填]',
  '# PLATFORM_ORIGIN：公网地址，必须带协议。',
  'PLATFORM_ORIGIN=https://admin.internal',
  '# [按需填写]',
  '# OPTIONAL_TOKEN：可留空。',
  'OPTIONAL_TOKEN=',
  '# [保持默认]',
  'KEEP_TIMEOUT_MS=8000',
  '',
].join('\n');

const CLEAN_LOCAL = [
  '# [必填]',
  'PLATFORM_ORIGIN=https://admin.internal',
  '# [按需填写]',
  'OPTIONAL_TOKEN=',
  '# [保持默认]',
  'KEEP_TIMEOUT_MS=8000',
  '',
].join('\n');

const inspect = (localSource, extra = {}) =>
  inspectLocalEnv({ templateSource: TEMPLATE, localSource, ...extra });

const codes = (items) => items.map((item) => item.code);

test('干净实例不报任何问题', () => {
  const result = inspect(CLEAN_LOCAL);
  assert.deepEqual(result.errors, []);
  assert.deepEqual(result.warnings, []);
  assert.deepEqual(result.notes, []);
});

test('解析保留注释状态、行号与三层标记', () => {
  const parsed = parseEnvDocument(['# [必填]', '# A_KEY=1', 'B_KEY=2'].join('\n'));
  assert.equal(parsed.entries[0].active, false);
  assert.equal(parsed.entries[0].line, 2);
  assert.equal(parsed.entries[1].line, 3);
  assert.equal(parsed.markers.get('A_KEY'), '必填');
});

test('重复键是错误', () => {
  const result = inspect(`${CLEAN_LOCAL}PLATFORM_ORIGIN=https://admin.internal\n`);
  assert.deepEqual(codes(result.errors), ['duplicate-key']);
});

test('.env 独有键是错误，登记到 localOnly 后放行', () => {
  const withExtra = `${CLEAN_LOCAL}DEBUG_LOCAL_ONLY=1\n`;
  assert.deepEqual(codes(inspect(withExtra).errors), ['unknown-key']);
  assert.deepEqual(inspect(withExtra, { localOnly: ['DEBUG_LOCAL_ONLY'] }).errors, []);
});

test('密钥仍是占位符是错误，非密钥键不误报', () => {
  const placeholder = CLEAN_LOCAL.replace('OPTIONAL_TOKEN=', 'OPTIONAL_TOKEN=replace_with_random');
  assert.deepEqual(codes(inspect(placeholder).errors), ['placeholder-secret']);
  const harmless = CLEAN_LOCAL.replace('KEEP_TIMEOUT_MS=8000', 'KEEP_TIMEOUT_MS=8000');
  assert.deepEqual(inspect(harmless).errors, []);
});

test('必填缺失、被注释、为空都只算警告', () => {
  const missing = inspect(CLEAN_LOCAL.replace('PLATFORM_ORIGIN=https://admin.internal\n', ''));
  assert.deepEqual(codes(missing.warnings), ['missing-required']);

  const commented = inspect(CLEAN_LOCAL.replace('PLATFORM_ORIGIN=', '# PLATFORM_ORIGIN='));
  assert.deepEqual(codes(commented.warnings), ['commented-required']);

  const empty = inspect(CLEAN_LOCAL.replace('PLATFORM_ORIGIN=https://admin.internal', 'PLATFORM_ORIGIN='));
  assert.deepEqual(codes(empty.warnings), ['empty-required']);
});

test('按需填写留空不算问题', () => {
  const result = inspect(CLEAN_LOCAL);
  assert.deepEqual(result.warnings, []);
});

test('布尔写成 1/yes 提示，true/false 不提示', () => {
  const template = `${TEMPLATE}FEATURE_ENABLED=false\n`;
  const local = `${CLEAN_LOCAL}FEATURE_ENABLED=1\n`;
  const result = inspectLocalEnv({ templateSource: template, localSource: local });
  assert.deepEqual(codes(result.warnings), ['boolean-notation']);

  const ok = inspectLocalEnv({ templateSource: template, localSource: `${CLEAN_LOCAL}FEATURE_ENABLED=false\n` });
  assert.deepEqual(ok.warnings, []);
});

test('ORIGIN 缺协议、HOSTS 带协议、数值键写单位都会提示', () => {
  const local = CLEAN_LOCAL
    .replace('PLATFORM_ORIGIN=https://admin.internal', 'PLATFORM_ORIGIN=admin.internal')
    + 'CAMPUS_ALLOWED_HOSTS=https://a.example\n'
    + 'KEEP_TIMEOUT_MS=8s\n';
  const template = `${TEMPLATE}CAMPUS_ALLOWED_HOSTS=\n`;
  const result = inspectLocalEnv({ templateSource: template, localSource: local });
  assert.deepEqual(codes(result.warnings).sort(), ['host-scheme', 'numeric-unit', 'origin-scheme']);
});

test('示例域名会提示', () => {
  const local = CLEAN_LOCAL.replace('https://admin.internal', 'https://admin.example.com');
  assert.deepEqual(codes(inspect(local).warnings), ['example-domain']);
});

test('模板新增的可选键只给提示', () => {
  const template = `${TEMPLATE}NEW_OPTIONAL=\n`;
  const result = inspectLocalEnv({ templateSource: template, localSource: CLEAN_LOCAL });
  assert.deepEqual(codes(result.notes), ['missing-optional']);
});

test('顺序不一致只给提示', () => {
  const local = [
    '# [必填]',
    'PLATFORM_ORIGIN=https://admin.internal',
    '# [保持默认]',
    'KEEP_TIMEOUT_MS=8000',
    '# [按需填写]',
    'OPTIONAL_TOKEN=',
    '',
  ].join('\n');
  assert.deepEqual(codes(inspect(local).notes), ['order-drift']);
});

test('没有三层标记只给提示', () => {
  const local = 'PLATFORM_ORIGIN=https://admin.internal\nOPTIONAL_TOKEN=\nKEEP_TIMEOUT_MS=8000\n';
  assert.deepEqual(codes(inspect(local).notes), ['missing-markers']);
});
