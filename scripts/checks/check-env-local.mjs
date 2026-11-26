import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * 本地 .env 只读体检。
 *
 * 设计前提：.env 里是线上真实值，本脚本**只读**，不写文件、不做备份、不给 --fix。
 * 修复一律由人决定；这里只回答“有没有事故、有没有写法偏差、和模板差在哪”。
 *
 * 分级：
 *   errors   真事故（重复键、拼写错误导致的独有键、密钥仍是占位符）→ 退出码 1
 *   warnings 值得看一眼（必填缺失/为空、布尔写法、地址类型不符）→ 退出码 0
 *   notes    结构提示（模板新增的键、键顺序、三层标记）→ 退出码 0
 */

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

const DEFAULT_TEMPLATE = '.env.example';
const DEFAULT_LOCAL = '.env';
const CONTRACT_PATH = 'config/env-contract.json';

const MARKER_RE = /^# \[(必填|按需填写|保持默认)\](?:\s+([A-Z][A-Z0-9_]*)[：:])?/;
const ACTIVE_RE = /^([A-Z][A-Z0-9_]*)=(.*)$/;
const COMMENTED_RE = /^#\s*([A-Z][A-Z0-9_]*)=(.*)$/;

const SECRET_KEY_RE = /(_PASSWORD|_SECRET|_KEY|_TOKEN|_PRIVATE_KEY)$/;
const PLACEHOLDER_RE = /(replace[_-]?with|change[_-]?me|changeme|xxxxxxxx|YOUR_)/i;
const BOOLEAN_KEY_RE = /(_ENABLED|_DISABLED|_LOG_HTTP_REQUESTS|_DRY_RUN|_FORCE|_REQUIRED|_STRICT)$/;
const NON_BOOLEAN_VALUE_RE = /^(1|0|yes|no|on|off|TRUE|FALSE|True|False)$/;
const NUMERIC_KEY_RE = /(_MS|_SECONDS|_MINUTES|_HOURS|_DAYS|_BYTES|_PERCENT|_MAX_ATTEMPTS)$/;
const ADDRESS_KEY_RE = /(_URL|_ORIGIN|_HOST|_HOSTS)$/;

/** 解析 env 文件，保留出现顺序、注释状态、三层标记与行号。 */
export function parseEnvDocument(source) {
  const lines = String(source ?? '').split(/\r?\n/);
  const entries = [];
  const duplicates = [];
  const markers = new Map();
  const seen = new Set();
  let pendingFill = null;

  for (let index = 0; index < lines.length; index += 1) {
    const raw = lines[index];
    const marker = raw.match(MARKER_RE);
    if (marker) {
      pendingFill = marker[1];
      if (marker[2]) markers.set(marker[2], marker[1]);
      continue;
    }

    const active = raw.match(ACTIVE_RE);
    const commented = active ? null : raw.match(COMMENTED_RE);
    const matched = active ?? commented;
    if (!matched) continue;

    const key = matched[1];
    if (seen.has(key)) duplicates.push(key);
    seen.add(key);
    entries.push({ key, value: matched[2], active: Boolean(active), line: index + 1 });

    if (pendingFill) {
      markers.set(key, pendingFill);
      pendingFill = null;
    }
  }

  return { entries, duplicates, markers };
}

function unquote(value) {
  const text = String(value ?? '').trim();
  if (text.length >= 2) {
    const first = text[0];
    if ((first === '"' || first === "'") && text.endsWith(first)) return text.slice(1, -1);
  }
  return text;
}

/**
 * 纯函数体检，便于单测。返回 { errors, warnings, notes }，每项 { code, key, line, message }。
 */
export function inspectLocalEnv({ templateSource, localSource, localOnly = [] }) {
  const template = parseEnvDocument(templateSource);
  const local = parseEnvDocument(localSource);
  const errors = [];
  const warnings = [];
  const notes = [];

  const templateByKey = new Map(template.entries.map((entry) => [entry.key, entry]));
  const localByKey = new Map(local.entries.map((entry) => [entry.key, entry]));
  const allowedExtra = new Set(localOnly);

  for (const key of local.duplicates) {
    errors.push({
      code: 'duplicate-key',
      key,
      message: `${key} 出现多次。dotenv 只保留最后一处，前面那行不会生效。`,
    });
  }

  for (const entry of local.entries) {
    if (!templateByKey.has(entry.key) && !allowedExtra.has(entry.key)) {
      errors.push({
        code: 'unknown-key',
        key: entry.key,
        line: entry.line,
        message: `${entry.key} 既不在 .env.example 也不在契约 localOnly 里，多半是拼写错误或已废弃的旧名。`,
      });
    }
  }

  for (const entry of local.entries) {
    if (!entry.active || !SECRET_KEY_RE.test(entry.key)) continue;
    const value = unquote(entry.value);
    if (PLACEHOLDER_RE.test(value) && value.length < 48) {
      errors.push({
        code: 'placeholder-secret',
        key: entry.key,
        line: entry.line,
        message: `${entry.key} 的值仍是占位符，线上会直接失败或等于没有密钥。`,
      });
    }
  }

  for (const [key, templateEntry] of templateByKey) {
    const fill = template.markers.get(key) ?? '保持默认';
    const current = localByKey.get(key);

    if (!current) {
      if (fill === '必填') {
        warnings.push({
          code: 'missing-required',
          key,
          message: `${key} 是必填项，但 .env 里没有。`,
        });
      } else {
        notes.push({
          code: 'missing-optional',
          key,
          message: `${key}（${fill}）模板有、.env 没有；不写就按 compose 默认值或缺省行为运行。`,
        });
      }
      continue;
    }

    if (fill !== '必填') continue;
    if (!current.active) {
      warnings.push({
        code: 'commented-required',
        key,
        line: current.line,
        message: `${key} 是必填项，但在第 ${current.line} 行被注释掉了。`,
      });
    } else if (unquote(current.value) === '') {
      warnings.push({
        code: 'empty-required',
        key,
        line: current.line,
        message: `${key} 是必填项，但值为空。若是有意留空，请在契约里说明或改标为按需填写。`,
      });
    }
  }

  for (const entry of local.entries) {
    if (!entry.active) continue;
    const value = unquote(entry.value);
    if (value === '') continue;

    if (BOOLEAN_KEY_RE.test(entry.key) && NON_BOOLEAN_VALUE_RE.test(value)) {
      warnings.push({
        code: 'boolean-notation',
        key: entry.key,
        line: entry.line,
        message: `${entry.key} 写作 ${value}，建议统一成 true/false（多数服务两者都认，但混写容易误判）。`,
      });
    }

    if (NUMERIC_KEY_RE.test(entry.key) && !/^\d+(\.\d+)?$/.test(value)) {
      warnings.push({
        code: 'numeric-unit',
        key: entry.key,
        line: entry.line,
        message: `${entry.key} 带单位后缀，值却不是纯数字（不要写 30s 这类单位）。`,
      });
    }

    if (/_ORIGIN$/.test(entry.key) && !/^https?:\/\//.test(value)) {
      warnings.push({
        code: 'origin-scheme',
        key: entry.key,
        line: entry.line,
        message: `${entry.key} 是 ORIGIN，必须带 http:// 或 https:// 协议头。`,
      });
    }

    if (/(_HOST|_HOSTS)$/.test(entry.key) && value.includes('://')) {
      warnings.push({
        code: 'host-scheme',
        key: entry.key,
        line: entry.line,
        message: `${entry.key} 是 HOST/HOSTS，只写主机名，不带协议。`,
      });
    }

    if (ADDRESS_KEY_RE.test(entry.key) && /example\.com/i.test(value)) {
      warnings.push({
        code: 'example-domain',
        key: entry.key,
        line: entry.line,
        message: `${entry.key} 仍是示例域名 example.com。`,
      });
    }
  }

  const shared = template.entries.filter((entry) => localByKey.has(entry.key)).map((entry) => entry.key);
  const localOrder = local.entries.filter((entry) => templateByKey.has(entry.key)).map((entry) => entry.key);
  if (shared.length > 0 && shared.join('\n') !== localOrder.join('\n')) {
    notes.push({
      code: 'order-drift',
      message: '.env 的键顺序与模板不一致；只影响对照阅读，不影响运行。',
    });
  }

  if (template.markers.size > 0 && local.markers.size === 0) {
    notes.push({
      code: 'missing-markers',
      message: '.env 没有 [必填]/[按需填写]/[保持默认] 标记；这些标记只给人看，不影响运行。',
    });
  }

  return { errors, warnings, notes };
}

function printGroup(title, items) {
  if (items.length === 0) return;
  console.log(`\n${title}（${items.length}）`);
  for (const item of items) {
    const where = item.line ? ` 第 ${item.line} 行` : '';
    console.log(`  - ${item.message}${where}`);
  }
}

function main() {
  const fileFlag = process.argv.indexOf('--file');
  const localPath = fileFlag > 0
    ? path.resolve(process.argv[fileFlag + 1])
    : path.join(root, DEFAULT_LOCAL);

  if (!fs.existsSync(localPath)) {
    console.log(`未发现 ${path.relative(root, localPath) || localPath}，跳过本地 .env 体检（CI 环境属正常）。`);
    return 0;
  }

  const contractPath = path.join(root, CONTRACT_PATH);
  const contract = fs.existsSync(contractPath) ? JSON.parse(fs.readFileSync(contractPath, 'utf8')) : {};
  const localOnly = contract.localOnly && typeof contract.localOnly === 'object'
    ? Object.keys(contract.localOnly)
    : [];

  const templateSource = fs.readFileSync(path.join(root, DEFAULT_TEMPLATE), 'utf8');
  const localSource = fs.readFileSync(localPath, 'utf8');
  const result = inspectLocalEnv({ templateSource, localSource, localOnly });

  const keyCount = new Set(parseEnvDocument(localSource).entries.map((entry) => entry.key)).size;
  const templateCount = new Set(parseEnvDocument(templateSource).entries.map((entry) => entry.key)).size;

  console.log(`本地 .env 体检：${path.relative(root, localPath) || localPath}`);
  console.log(`共 ${keyCount} 个键，模板 ${templateCount} 个键。本检查只读，不改动任何值。`);
  console.log(`\n错误 ${result.errors.length} · 警告 ${result.warnings.length} · 提示 ${result.notes.length}`);

  printGroup('错误（必须人工修，否则可能起不来或行为不符）', result.errors);
  printGroup('警告（值得看一眼，不影响启动）', result.warnings);
  printGroup('提示（结构差异，按需处理）', result.notes);

  if (result.errors.length > 0) {
    console.log('\n结论：有问题。请按上面的行号人工修改 .env，本工具不会代改。');
    return 1;
  }

  console.log('\n结论：没有发现配置事故。');
  return 0;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exitCode = main();
}
