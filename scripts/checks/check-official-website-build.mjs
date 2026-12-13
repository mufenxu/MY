import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const root = path.resolve(import.meta.dirname, '../..');
const distPath = path.join(root, 'apps', 'official-website', 'dist');
const indexPath = path.join(distPath, 'index.html');
const courseIndexPath = path.join(distPath, 'course', 'index.html');

assert.ok(fs.existsSync(indexPath), 'official website build must produce dist/index.html');
assert.ok(fs.existsSync(courseIndexPath), 'official website build must produce dist/course/index.html');

const index = fs.readFileSync(indexPath, 'utf8');
const bannedExternalOrigins = ['fonts.googleapis.com', 'fonts.gstatic.com'];
const icpLinkPattern = /<a\b(?=[^>]*\bclass=["'][^"']*\bicp-link\b[^"']*["'])(?=[^>]*\bhref=["']https:\/\/beian\.miit\.gov\.cn\/?["'])[^>]*>\s*宁ICP备2025009338号-4\s*<\/a>/;

function localScriptSources(html) {
  return [...html.matchAll(/<script\b[^>]*\bsrc=["']([^"']+)["'][^>]*>/gi)]
    .map((match) => match[1])
    .filter((source) => !/^https?:\/\//i.test(source));
}

function assertIsolatedAssets(html, label) {
  const scriptSources = localScriptSources(html);
  assert.ok(scriptSources.length > 0, `${label} must reference a local JavaScript bundle`);
  for (const source of scriptSources) {
    assert.match(source, /^\/?website-assets\//, `${label} script must use its isolated asset namespace: ${source}`);
    const relativePath = source.replace(/^\.\//, '').replace(/^\//, '').split(/[?#]/, 1)[0];
    assert.ok(
      fs.existsSync(path.join(distPath, relativePath)),
      `${label} references missing script: ${source}`,
    );
  }
}

function assertCspClean(html, label) {
  assert.doesNotMatch(html, /<style\b/i, `${label} must not ship <style> blocks under CSP style-src self`);
  assert.doesNotMatch(html, /\sstyle\s*=/i, `${label} must not ship inline style attributes under CSP style-src self`);
  assert.doesNotMatch(html, /\son[a-z]+\s*=/i, `${label} must not ship inline event handlers under CSP script-src self`);
}

assert.match(index, icpLinkPattern, 'official website footer must link the ICP record to the MIIT filing system');
assertIsolatedAssets(index, 'official website');
const courseIndex = fs.readFileSync(courseIndexPath, 'utf8');
assertIsolatedAssets(courseIndex, 'course site');

// 官网 CSP 是 `style-src 'self'` 且没有 'unsafe-inline'：内联 style 属性、<style> 块、
// 内联事件属性都会被浏览器直接拒绝。构建产物里出现任何一个都是线上白屏，这里卡死。
assert.match(courseIndex, icpLinkPattern, 'course site footer must link the ICP record to the MIIT filing system');
assertCspClean(index, 'official website');
assertCspClean(courseIndex, 'course site');

const scannableFiles = fs.readdirSync(distPath, { recursive: true })
  .map((entry) => path.join(distPath, entry))
  .filter((filePath) => fs.statSync(filePath).isFile() && /\.(?:css|html|js)$/.test(filePath));

for (const filePath of scannableFiles) {
  const source = fs.readFileSync(filePath, 'utf8');
  for (const origin of bannedExternalOrigins) {
    assert.ok(!source.includes(origin), `${path.relative(root, filePath)} contains blocking external origin ${origin}`);
  }
  // 构建产物里一旦出现 CSSOM 之外的样式注入入口，同样会在 CSP 下失效。
  assert.doesNotMatch(source, /\bsetAttribute\(\s*['"]style['"]/,
    `${path.relative(root, filePath)} must not set style attributes (blocked by CSP)`);
}

console.log('Official website build output is complete.');
