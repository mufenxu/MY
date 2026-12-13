#!/usr/bin/env node
// 对目标文件或目录内全部 JS 源文件做 node --check 语法校验。
import { spawnSync } from 'node:child_process';
import { existsSync, readdirSync, statSync } from 'node:fs';
import path from 'node:path';

const EXTENSIONS = new Set(['.js', '.mjs', '.cjs']);
const DEFAULT_SKIP_DIRS = new Set(['node_modules', 'dist', '__fixtures__']);

function parseArgs(argv) {
  let root = process.cwd();
  const targets = [];
  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--root') {
      const next = argv[i + 1];
      if (!next) throw new Error('--root requires a directory path');
      root = path.resolve(next);
      i += 1;
    } else {
      targets.push(arg);
    }
  }
  if (targets.length === 0) {
    throw new Error('Usage: node check-js-syntax.mjs [--root <dir>] <target...>');
  }
  return { root, targets };
}

function collect(targetPath) {
  if (!existsSync(targetPath)) {
    return [];
  }
  if (statSync(targetPath).isFile()) {
    return EXTENSIONS.has(path.extname(targetPath)) ? [targetPath] : [];
  }
  return readdirSync(targetPath, { withFileTypes: true })
    .filter((entry) => !DEFAULT_SKIP_DIRS.has(entry.name))
    .flatMap((entry) => collect(path.join(targetPath, entry.name)));
}

const { root, targets } = parseArgs(process.argv.slice(2));
const files = [...new Set(targets.flatMap((target) => collect(path.resolve(root, target))))]
  .sort((left, right) => left.localeCompare(right));

if (files.length === 0) {
  process.stderr.write(`No JavaScript files matched under ${root}: ${targets.join(', ')}\n`);
  process.exit(1);
}

for (const file of files) {
  const relative = path.relative(root, file).split(path.sep).join('/');
  const result = spawnSync(process.execPath, ['--check', file], {
    encoding: 'utf8',
    stdio: 'pipe',
  });
  if (result.status !== 0) {
    process.stderr.write(`Syntax check failed: ${relative}\n`);
    process.stderr.write(result.stderr || result.stdout || '');
    process.exit(result.status || 1);
  }
}

process.stdout.write(`Syntax ok: ${files.length} files\n`);
