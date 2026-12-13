import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { cleanWorkspace } from './clean-workspace.mjs';

function makeTempWorkspace() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'my-clean-workspace-'));
  fs.mkdirSync(path.join(root, '.tmp-debug'), { recursive: true });
  fs.writeFileSync(path.join(root, '.tmp-debug', 'a.log'), 'temp');
  fs.mkdirSync(path.join(root, 'apps', 'demo-web', 'dist'), { recursive: true });
  fs.writeFileSync(path.join(root, 'apps', 'demo-web', 'dist', 'bundle.js'), 'built');
  fs.mkdirSync(path.join(root, 'apps', 'demo-web', 'src'), { recursive: true });
  fs.writeFileSync(path.join(root, 'apps', 'demo-web', 'src', 'index.js'), 'source');
  fs.writeFileSync(path.join(root, '.env'), 'SECRET=1');
  return root;
}

test('cleanWorkspace discovers dist directories relative to the provided root and honors dryRun', () => {
  const root = makeTempWorkspace();
  try {
    const logs = [];
    const preview = cleanWorkspace({ root, all: true, dryRun: true, log: (line) => logs.push(line) });
    assert.equal(preview.removed, 2);
    assert.ok(logs.some((line) => line.includes('apps/demo-web/dist')));
    assert.ok(fs.existsSync(path.join(root, 'apps', 'demo-web', 'dist', 'bundle.js')));

    const actual = cleanWorkspace({ root, all: true, dryRun: false, log: () => {} });
    assert.equal(actual.removed, 2);
    assert.equal(fs.existsSync(path.join(root, '.tmp-debug')), false);
    assert.equal(fs.existsSync(path.join(root, 'apps', 'demo-web', 'dist')), false);
    assert.equal(fs.existsSync(path.join(root, 'apps', 'demo-web', 'src', 'index.js')), true);
    assert.equal(fs.existsSync(path.join(root, '.env')), true);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
