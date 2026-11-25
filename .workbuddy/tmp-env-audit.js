const fs = require("fs");
const path = require("path");

const root = process.cwd();
const lines = fs.readFileSync(path.join(root, "infra/docker/compose.yml"), "utf8").split(/\r?\n/);

const services = {};
let current = null;
let inEnv = false;
for (const line of lines) {
  const svc = line.match(/^ {2}([a-z0-9-]+):\s*$/);
  if (svc) {
    current = svc[1];
    services[current] = { direct: new Set(), host: new Set() };
    inEnv = false;
    continue;
  }
  if (/^ {4}environment:\s*$/.test(line)) {
    inEnv = true;
    continue;
  }
  if (inEnv) {
    const m = line.match(/^ {6}([A-Za-z_][A-Za-z0-9_]*):\s*(.*)$/);
    if (m) {
      services[current].direct.add(m[1]);
      for (const r of m[2].matchAll(/\$\{([A-Za-z_][A-Za-z0-9_]*)/g)) {
        services[current].host.add(r[1]);
      }
      continue;
    }
    if (/^ {6}/.test(line)) continue;
    inEnv = false;
  }
}

const map = {
  "platform-api": ["services/platform-api/src", "services/platform-api/server.mjs"],
  "notification-service": ["services/notification-service/src"],
  "campus-service": ["services/campus-service/src"],
  "iot-service": ["services/iot-service/src"],
  "backup-runner": ["services/platform-api/src"],
};

function walk(p, out) {
  if (!fs.existsSync(p)) return out;
  const st = fs.statSync(p);
  if (st.isFile()) {
    if (/\.(js|mjs|cjs)$/.test(p)) out.push(p);
    return out;
  }
  for (const e of fs.readdirSync(p)) {
    if (e === "node_modules" || e === "test" || e.startsWith(".")) continue;
    walk(path.join(p, e), out);
  }
  return out;
}

for (const [svc, dirs] of Object.entries(map)) {
  const files = dirs.flatMap((d) => walk(path.join(root, d), []));
  const used = new Set();
  for (const f of files) {
    const src = fs.readFileSync(f, "utf8");
    for (const m of src.matchAll(/process\.env\.([A-Za-z_][A-Za-z0-9_]*)/g)) used.add(m[1]);
    for (const m of src.matchAll(/process\.env\[['"]([A-Za-z_][A-Za-z0-9_]*)['"]\]/g)) used.add(m[1]);
  }
  const s = services[svc] || { direct: new Set(), host: new Set() };
  const missing = [...used].filter((v) => !s.direct.has(v) && !s.host.has(v)).sort();
  console.log(`\n### ${svc} 代码引用=${used.size} compose直传=${s.direct.size} 宿主机透传=${s.host.size}`);
  console.log(`--- 代码读、compose 未注入（${missing.length}）:`);
  console.log(missing.join(", ") || "(无)");
}

console.log("\n\n=== compose 各服务宿主机变量统计 ===");
for (const [svc, s] of Object.entries(services)) {
  console.log(`${svc}: direct=${s.direct.size} host=${s.host.size}`);
}

// compose 需要但 .env.example 没写的宿主机变量
const example = new Set(
  fs.readFileSync(path.join(root, ".env.example"), "utf8")
    .split(/\r?\n/)
    .map((l) => l.match(/^([A-Za-z_][A-Za-z0-9_]*)=/))
    .filter(Boolean)
    .map((m) => m[1])
);
const hostAll = new Set(Object.values(services).flatMap((s) => [...s.host]));
console.log("\n=== compose 从宿主机读取、但根 .env.example 未声明（%d）===", [...hostAll].filter((v) => !example.has(v)).length);
console.log([...hostAll].filter((v) => !example.has(v)).sort().join(", "));

console.log("\n=== 根 .env.example 声明、但 compose 从不使用（由应用直读或不生效）===");
console.log([...example].filter((v) => !hostAll.has(v)).sort().join(", "));
