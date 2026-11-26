import test from 'node:test';
import assert from 'node:assert/strict';

import { inspectEnvContract, parseCompose, parseTemplate } from './check-env-contract.mjs';

function build(overrides = {}) {
  return {
    template: '# [必填]\nPLATFORM_PUBLIC_ORIGIN=https://pxyb.cn\n',
    composeSources: [
      {
        file: 'compose.yml',
        source: ['services:', '  platform-api:', '    environment:', '      PLATFORM_PUBLIC_ORIGIN: ${PLATFORM_PUBLIC_ORIGIN:?Set}', ''].join('\n'),
      },
    ],
    contract: { renames: {}, aliases: {}, templateOnly: {}, composeDefaults: {} },
    baseline: [],
    codeNames: [],
    kotlinFills: new Map(),
    ...overrides,
  };
}

test('模板解析：同时支持独占一行与行内标记', () => {
  const { entries, duplicates } = parseTemplate(
    ['# [必填] PLATFORM_PUBLIC_ORIGIN：公网地址', 'PLATFORM_PUBLIC_ORIGIN=x', '# [保持默认]', 'TZ=Asia/Shanghai'].join('\n'),
  );
  assert.deepEqual(entries, [
    { key: 'PLATFORM_PUBLIC_ORIGIN', fill: '必填' },
    { key: 'TZ', fill: '保持默认' },
  ]);
  assert.deepEqual(duplicates, []);
});

test('模板解析：注释掉的变量也计入，并识别重复键', () => {
  const { entries, duplicates } = parseTemplate(
    ['# [按需填写]', '# CMCC_WS_URL=wss://x', '# [保持默认]', 'TZ=Asia/Shanghai', 'TZ=UTC'].join('\n'),
  );
  assert.deepEqual(
    entries.map((entry) => entry.key),
    ['CMCC_WS_URL', 'TZ', 'TZ'],
  );
  assert.deepEqual(duplicates, ['TZ']);
});

test('compose 解析：区分容器名与宿主名，并收集全部宿主引用', () => {
  const parsed = parseCompose(
    [
      'services:',
      '  iot-service:',
      '    environment:',
      '      IOT_PORT: 22102',
      '      IOT_MONGODB_URI: mongodb://${MONGO_IOT_USERNAME}:${MONGO_IOT_PASSWORD}@mongo',
      '      PUBLIC_ORIGIN: ${IOT_PUBLIC_ORIGIN:?Set}',
    ].join('\n'),
  );
  assert.deepEqual(
    [...parsed.hostRefs].sort(),
    ['IOT_PUBLIC_ORIGIN', 'MONGO_IOT_PASSWORD', 'MONGO_IOT_USERNAME'],
  );
  assert.deepEqual(parsed.renames, [
    { file: 'compose', service: 'iot-service', container: 'PUBLIC_ORIGIN', host: 'IOT_PUBLIC_ORIGIN' },
  ]);
});

test('合法的契约不报错', () => {
  assert.deepEqual(inspectEnvContract(build()), []);
});

test('缺少三层标记时报错', () => {
  const errors = inspectEnvContract(build({ template: 'PLATFORM_PUBLIC_ORIGIN=https://pxyb.cn\n' }));
  assert.equal(errors.length, 1);
  assert.match(errors[0], /缺少 \[必填\]/);
});

test('头部声明的层数与实际不一致时报错', () => {
  const errors = inspectEnvContract(
    build({ template: '# [必填] 共（3 项）\n# [必填]\nPLATFORM_PUBLIC_ORIGIN=https://pxyb.cn\n' }),
  );
  assert.ok(errors.some((error) => error.includes('头部写「必填 3 项」，实际是 1 项')));
});

test('compose 读取了模板没写的变量时报错', () => {
  const inputs = build();
  inputs.composeSources[0].source += '      NOTIFY_MANAGEMENT_CALLERS: ${NOTIFY_MANAGEMENT_CALLERS:-admin-console}\n';
  const errors = inspectEnvContract(inputs);
  assert.ok(errors.some((error) => error.includes('NOTIFY_MANAGEMENT_CALLERS')));
});

test('模板里有 compose 从不引用的死变量时报错', () => {
  const inputs = build({ template: '# [必填]\nPLATFORM_PUBLIC_ORIGIN=https://pxyb.cn\n# [保持默认]\nTZ=Asia/Shanghai\n' });
  const errors = inspectEnvContract(inputs);
  assert.ok(errors.some((error) => error.includes('模板声明了 TZ')));
});

test('未登记的容器改名时报错', () => {
  const inputs = build();
  inputs.composeSources[0].source = inputs.composeSources[0].source.replace(
    'PLATFORM_PUBLIC_ORIGIN: ${PLATFORM_PUBLIC_ORIGIN:?Set}',
    'PUBLIC_ORIGIN: ${PLATFORM_PUBLIC_ORIGIN:?Set}',
  );
  const errors = inspectEnvContract(inputs);
  assert.ok(errors.some((error) => error.includes('把 PLATFORM_PUBLIC_ORIGIN 改名成 PUBLIC_ORIGIN')));
});

test('登记了但 compose 已不再改名时报错', () => {
  const inputs = build();
  inputs.contract.renames = {
    PUBLIC_ORIGIN: { host: 'PLATFORM_PUBLIC_ORIGIN', kind: 'legacy-host', reason: 'x' },
  };
  const errors = inspectEnvContract(inputs);
  assert.ok(errors.some((error) => error.includes('但 compose 里已经没有这处改名')));
});

test('代码读取了未登记的变量时报错', () => {
  const errors = inspectEnvContract(build({ codeNames: ['CAMPUS_LIBRARY_SEAT_CACHE_MS'] }));
  assert.equal(errors.length, 1);
  assert.match(errors[0], /config\/env-internal-baseline\.json/);
});

test('内部变量进了基线就不再报错', () => {
  const errors = inspectEnvContract(
    build({ codeNames: ['CAMPUS_LIBRARY_SEAT_CACHE_MS'], baseline: ['CAMPUS_LIBRARY_SEAT_CACHE_MS'] }),
  );
  assert.deepEqual(errors, []);
});

test('基线里已经没人读取的名字会被要求删除', () => {
  const errors = inspectEnvContract(build({ codeNames: [], baseline: ['REMOVED_FLAG'] }));
  assert.equal(errors.length, 1);
  assert.match(errors[0], /REMOVED_FLAG 已经没有任何代码读取/);
});

test('安卓对照表与模板的层数不一致时报错', () => {
  const errors = inspectEnvContract(build({ kotlinFills: new Map([['PLATFORM_PUBLIC_ORIGIN', '保持默认']]) }));
  assert.ok(errors.some((error) => error.includes('模板把 PLATFORM_PUBLIC_ORIGIN 标成 [必填]')));
});
