import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

const TEMPLATE_PATH = '.env.example';
const CONTRACT_PATH = 'config/env-contract.json';
const BASELINE_PATH = 'config/env-internal-baseline.json';
const COMPOSE_FILES = [
  'infra/docker/compose.yml',
  'infra/docker/compose.split.yml',
  'infra/docker/compose.ci.yml',
  'infra/docker/compose.debug.yml',
];
const KOTLIN_CATALOG =
  'apps/android-app/app/src/main/java/cn/pxyb/mycontrol/ui/feature/envreference/EnvReferenceCatalog.kt';
const CODE_DIRS = ['services', 'apps/admin-console/src', 'apps/admin-console/scripts', 'scripts', 'packages'];

const MARKER_RE = /^# \[(必填|按需填写|保持默认)\](?:\s+([A-Z][A-Z0-9_]*)[：:])?/;
const VAR_RE = /^#? ?([A-Z][A-Z0-9_]*)=(.*)$/;

/** 解析模板：返回每个变量的三层标记、重复键。 */
export function parseTemplate(source) {
  const entries = [];
  const duplicates = [];
  const seen = new Set();
  let pendingFill = null;

  for (const raw of String(source || '').split(/\r?\n/)) {
    const marker = raw.match(MARKER_RE);
    if (marker) {
      pendingFill = marker[1];
      continue;
    }
    const line = raw.match(VAR_RE);
    if (!line) continue;
    const key = line[1];
    if (seen.has(key)) duplicates.push(key);
    seen.add(key);
    entries.push({ key, fill: pendingFill });
    pendingFill = null;
  }

  return { entries, duplicates };
}

/** 采集 compose 里 `容器名: ${宿主名...}` 的映射，以及出现过的全部宿主变量名。 */
export function parseCompose(source, file = 'compose') {
  const renames = [];
  const hostRefs = new Set();
  let service = null;

  for (const line of String(source || '').split(/\r?\n/)) {
    for (const ref of line.matchAll(/\$\{([A-Z][A-Z0-9_]*)/g)) hostRefs.add(ref[1]);
    const svc = line.match(/^ {2}([a-z0-9-]+):\s*$/);
    if (svc) {
      service = svc[1];
      continue;
    }
    const env = line.match(/^ {6}([A-Za-z_][A-Za-z0-9_]*):\s*\$\{([A-Za-z_][A-Za-z0-9_]*)/);
    if (env) renames.push({ file, service, container: env[1], host: env[2] });
  }

  return { renames, hostRefs };
}

/** 解析安卓对照表的三层分类（避免与 .env.example 各写一套）。 */
export function parseKotlinFills(source) {
  const fills = new Map();
  const labels = { required: '必填', optional: '按需填写', keep: '保持默认' };
  for (const m of String(source || '').matchAll(/\b(required|keep|optional)\(\s*"([A-Z][A-Z0-9_]*)"/g)) {
    fills.set(m[2], labels[m[1]]);
  }
  return fills;
}

/** 遍历目录收集 process.env 读取的变量名（跳过测试与依赖）。 */
export function collectCodeEnvNames(dirs = CODE_DIRS, workspaceRoot = root) {
  const names = new Set();

  function walk(target) {
    if (!fs.existsSync(target)) return;
    const stat = fs.statSync(target);
    if (stat.isFile()) {
      if (!/\.(js|mjs|cjs)$/.test(target)) return;
      const source = fs.readFileSync(target, 'utf8');
      for (const m of source.matchAll(/process\.env\.([A-Z][A-Z0-9_]*)/g)) names.add(m[1]);
      for (const m of source.matchAll(/process\.env\[["']([A-Z][A-Z0-9_]*)["']\]/g)) names.add(m[1]);
      return;
    }
    for (const entry of fs.readdirSync(target)) {
      if (['node_modules', '.git', 'dist', 'test', '__fixtures__'].includes(entry)) continue;
      walk(path.join(target, entry));
    }
  }

  for (const dir of dirs) walk(path.join(workspaceRoot, dir));
  return [...names].sort();
}

/**
 * 六条断言，全部来自真实踩过的坑：
 * 1. 模板变量必须有且只有一个三层标记
 * 2. 模板不允许重复键
 * 3. 头部声明的层数与实际标记数一致
 * 4. compose 从宿主机读的每个变量都要能在模板或豁免表里找到
 * 5. 模板里的每个变量都必须真的被 compose 引用（防死变量）
 * 6. 容器名必须等于宿主名，或登记在 renames；代码读取必须已登记
 */
export function inspectEnvContract({
  template,
  composeSources = [],
  contract = {},
  baseline = [],
  codeNames = [],
  kotlinFills = new Map(),
}) {
  const errors = [];
  const { entries, duplicates } = parseTemplate(template);

  for (const key of new Set(duplicates)) errors.push(`模板重复声明了 ${key}`);

  for (const entry of entries) {
    if (!entry.fill) errors.push(`模板变量 ${entry.key} 缺少 [必填]/[按需填写]/[保持默认] 标记`);
  }

  const counts = { 必填: 0, 按需填写: 0, 保持默认: 0 };
  for (const entry of entries) if (entry.fill && counts[entry.fill] !== undefined) counts[entry.fill] += 1;

  for (const m of String(template).matchAll(/\[(必填|按需填写|保持默认)\][^\n]*?（(\d+) 项）/g)) {
    const declared = Number.parseInt(m[2], 10);
    if (declared !== counts[m[1]]) {
      errors.push(`模板头部写「${m[1]} ${declared} 项」，实际是 ${counts[m[1]]} 项`);
    }
  }

  const templateKeys = new Set(entries.map((entry) => entry.key));
  const aliases = contract.aliases || {};
  const composeDefaults = contract.composeDefaults || {};
  const templateOnly = contract.templateOnly || {};
  const renameTable = contract.renames || {};

  const hostRefs = new Set();
  const renames = [];
  for (const item of composeSources) {
    const parsed = parseCompose(item.source, item.file);
    for (const ref of parsed.hostRefs) hostRefs.add(ref);
    renames.push(...parsed.renames);
  }

  for (const name of hostRefs) {
    if (!templateKeys.has(name) && !(name in aliases) && !(name in composeDefaults)) {
      errors.push(`compose 从宿主机读取 ${name}，但它既不在 .env.example，也没登记在 contract.aliases / composeDefaults`);
    }
  }

  for (const key of templateKeys) {
    if (!hostRefs.has(key) && !(key in templateOnly)) {
      errors.push(`模板声明了 ${key}，但所有 compose 文件都没有引用它（死变量，或应登记到 contract.templateOnly）`);
    }
  }

  const usedRenames = new Set();
  for (const item of renames) {
    if (item.container === item.host) continue;
    const registered = renameTable[item.container];
    if (!registered) {
      errors.push(`${item.file} 的 ${item.service} 把 ${item.host} 改名成 ${item.container}，但没有登记在 contract.renames`);
      continue;
    }
    if (registered.host !== item.host) {
      errors.push(`contract.renames 里 ${item.container} 应来自 ${registered.host}，实际来自 ${item.host}`);
    }
    usedRenames.add(item.container);
  }
  for (const [container, entry] of Object.entries(renameTable)) {
    if (!usedRenames.has(container)) {
      errors.push(`contract.renames 登记了 ${container}（来自 ${entry.host}），但 compose 里已经没有这处改名`);
    }
  }

  for (const name of codeNames) {
    if (!templateKeys.has(name) && !(name in aliases) && !baseline.includes(name)) {
      errors.push(
        `代码读取了 ${name}，但它既不在 .env.example，也不在 contract.aliases，也没进 config/env-internal-baseline.json。` +
          '按 docs/engineering-standards.md §11.5 决定：要么进模板，要么登记为内部变量。',
      );
    }
  }

  const codeSet = new Set(codeNames);
  for (const name of baseline) {
    if (!codeSet.has(name)) {
      errors.push(`config/env-internal-baseline.json 里的 ${name} 已经没有任何代码读取，删掉这一行`);
    }
  }

  for (const [key, fill] of kotlinFills) {
    if (!templateKeys.has(key)) continue;
    const entry = entries.find((item) => item.key === key);
    if (entry && entry.fill && entry.fill !== fill) {
      errors.push(`模板把 ${key} 标成 [${entry.fill}]，安卓对照表写的是 [${fill}]`);
    }
  }

  return errors;
}

export function loadEnvContractInputs(workspaceRoot = root) {
  return {
    template: fs.readFileSync(path.join(workspaceRoot, TEMPLATE_PATH), 'utf8'),
    composeSources: COMPOSE_FILES.map((file) => ({
      file,
      source: fs.readFileSync(path.join(workspaceRoot, file), 'utf8'),
    })),
    contract: JSON.parse(fs.readFileSync(path.join(workspaceRoot, CONTRACT_PATH), 'utf8')),
    baseline: JSON.parse(fs.readFileSync(path.join(workspaceRoot, BASELINE_PATH), 'utf8')).names,
    codeNames: collectCodeEnvNames(CODE_DIRS, workspaceRoot),
    kotlinFills: parseKotlinFills(fs.readFileSync(path.join(workspaceRoot, KOTLIN_CATALOG), 'utf8')),
  };
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const inputs = loadEnvContractInputs();
  const errors = inspectEnvContract(inputs);
  if (errors.length > 0) {
    console.error(errors.join('\n'));
    console.error(`\n共 ${errors.length} 条环境变量契约问题。规则见 docs/engineering-standards.md §11。`);
    process.exit(1);
  }
  const { entries } = parseTemplate(inputs.template);
  console.log(
    `环境变量契约通过：模板 ${entries.length} 个变量，容器改名 ${Object.keys(inputs.contract.renames || {}).length} 处已登记，内部变量基线 ${inputs.baseline.length} 个。`,
  );
}
