import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PORT = 5188;
const SHARED_ASSETS = new Map(['tokens.css', 'theme.css', 'theme-menu.js', 'theme.js', 'index.js'].map((file) => [
  `/packages/pearl-tokens/${file}`,
  path.resolve(__dirname, '../../packages/pearl-tokens', file),
]));

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.svg': 'image/svg+xml',
};

const server = http.createServer((req, res) => {
  let reqPath = new URL(req.url, `http://localhost:${PORT}`).pathname;
  // `/course` 与 `/course/` 都指向第二个入口文档，和线上网关的行为保持一致。
  if (reqPath === '/' || reqPath === '/course' || reqPath === '/course/') {
    reqPath = reqPath === '/course' || reqPath === '/course/' ? '/course/index.html' : '/index.html';
  }

  const sharedAsset = SHARED_ASSETS.get(reqPath);
  const filePath = sharedAsset || path.join(__dirname,
    reqPath === '/website-assets/theme-bootstrap.js' ? 'public/website-assets/theme-bootstrap.js' : reqPath);

  if (!sharedAsset && !filePath.startsWith(__dirname)) {
    res.writeHead(403);
    res.end('Access Denied');
    return;
  }

  fs.readFile(filePath, (err, data) => {
    if (err) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('404 Not Found');
      return;
    }

    const ext = path.extname(filePath).toLowerCase();
    const contentType = MIME_TYPES[ext] || 'application/octet-stream';
    res.writeHead(200, { 'Content-Type': contentType });
    res.end(data);
  });
});

server.listen(PORT, () => {
  console.log(`\n  🚀 MY Platform 官方门户预览服务已在本地启动：`);
  console.log(`  > 本地预览地址: http://127.0.0.1:${PORT}\n`);
});
