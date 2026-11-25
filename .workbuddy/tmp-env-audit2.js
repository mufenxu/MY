const fs = require("fs");
const path = require("path");

const root = process.cwd();
const lines = fs.readFileSync(path.join(root, "infra/docker/compose.yml"), "utf8").split(/\r?\n/);

let current = null;
let inEnv = false;
const services = {};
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
      for (const r of m[2].matchAll(/\$\{([A-Za-z_][A-Za-z0-9_]*)/g)) services[current].host.add(r[1]);
      continue;
    }
    if (/^ {6}/.test(line)) continue;
    inEnv = false;
  }
}

function walk(p, out) {
  if (!fs.existsSync(p)) return out;
  const st = fs.statSync(p);
  if (st.isFile()) {
    if (/\.(js|mjs)$/.test(p)) out.push(p);
    return out;
  }
  for (const e of fs.readdirSync(p)) {
    if (e === "node_modules" || e === "test" || e.startsWith(".")) continue;
    walk(path.join(p, e), out);
  }
  return out;
}

function usedIn(dirs) {
  const used = new Set();
  for (const f of dirs.flatMap((d) => walk(path.join(root, d), []))) {
    const src = fs.readFileSync(f, "utf8");
    for (const m of src.matchAll(/process\.env\.([A-Za-z_][A-Za-z0-9_]*)/g)) used.add(m[1]);
    for (const m of src.matchAll(/process\.env\[['"]([A-Za-z_][A-Za-z0-9_]*)['"]\]/g)) used.add(m[1]);
  }
  return used;
}

const platform = services["platform-api"];
const injected = new Set([...platform.direct, ...platform.host]);

for (const [label, dir] of [
  ["core-api", "services/core-api"],
  ["exam-api", "services/exam-api"],
]) {
  const used = usedIn([dir]);
  const missing = [...used].filter((v) => !injected.has(v)).sort();
  console.log(`\n### ${label}（跑在 platform-api 容器内）代码引用=${used.size}`);
  console.log(`--- platform-api 未注入（${missing.length}）:`);
  console.log(missing.join(", ") || "(无)");
}

// 明确「有文档、但没透传」的高危清单：出现在任一 .env.example 但 compose 不注入
const docs = new Set();
for (const p of [
  ".env.example",
  "services/campus-service/.env.example",
  "services/iot-service/.env.example",
  "services/notification-service/.env.example",
  "services/core-api/.env.example",
  "services/exam-api/.env.example",
  "apps/admin-console/.env.example",
]) {
  for (const l of fs.readFileSync(path.join(root, p), "utf8").split(/\r?\n/)) {
    const m = l.match(/^([A-Za-z_][A-Za-z0-9_]*)=/);
    if (m) docs.add(m[1]);
  }
}

console.log("\n\n=== 有文档、但 compose 完全不注入（设了也不生效）===");
console.log([...docs].filter((v) => !injected.has(v)).sort().join(", "));
