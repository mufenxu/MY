// 网课免登录下单站（/course）
//
// 约束（改之前先看一眼）：
//   1. 官网 CSP 是 `style-src 'self'`，所以这里不能用内联 style / <style>，
//      也不能用 onclick 之类的内联事件；所有交互走 addEventListener。
//      唯一的例外是 CSSOM 单属性赋值（el.style.width），进度条靠它。
//   2. 接口有两套信封：新 `/v1` 是 `{ ok, data }`，存量 `/course-order/*` 是
//      `{ code: 200, data }`。apiRequest 统一归一化，调用方只判 `res.ok`。
//   3. 没有登录态。卡密就是凭证：验证一次后存 localStorage，下单时随请求带上。
//      要换卡就点「更换卡密」，不要把卡密塞进 URL。
//   4. 页面按 hash 分视图，服务端只发一个文档，不需要为每个视图加路由。

import { mountThemeMenu } from '../../../packages/pearl-tokens/theme-menu.js';

const API = '/api/core';
const V1 = `${API}/v1`;

const ROUTES = ['order', 'query'];

const STORE = {
  card: 'course.card.v1',
  idem: 'course.idem.',
};

const QUERY_TIMEOUT_MS = 35000;
const QUERY_SLOW_HINT_MS = 8000;
const CREDENTIAL_LOCK_MS = 60 * 1000;
const PROGRESS_SYNC_COOLDOWN_MS = 3 * 60 * 1000;

const STATUS_META = {
  Pending: { label: '排队中', tone: 'live' },
  Submitting: { label: '提交中', tone: 'live' },
  Processing: { label: '学习中', tone: 'live' },
  Refushing: { label: '同步中', tone: 'live' },
  Completed: { label: '已完成', tone: 'ok' },
  Failed: { label: '失败', tone: 'danger' },
  Cancelled: { label: '已取消', tone: '' },
  ReconcilePending: { label: '待对账', tone: 'warn' },
  Unknown: { label: '结果未知', tone: 'warn' },
};

const ERROR_HINTS = {
  CARD_SECRET_NOT_FOUND: '卡号不存在。卡密只含字母数字，不含 0 / O / 1 / I / L',
  CARD_SECRET_USED: '这张卡已经没有可用次数了',
  CARD_SECRET_VOIDED: '这张卡已被作废，请联系发卡人',
  CARD_SECRET_EXPIRED: '这张卡已过期',
  CARD_SECRET_CATEGORY_MISMATCH: '这张卡只能用于卡面标注的平台',
  CARD_SECRET_REQUIRED: '请先输入卡密',
  QUOTA_INSUFFICIENT: '卡内剩余次数不足，请减少课程数量或更换卡密',
  UPSTREAM_CREDENTIAL_REJECTED: '账号或密码被上游拒绝，请核对后再试',
  UPSTREAM_CREDENTIAL_COOLDOWN: '这组账号密码刚被拒绝，稍后再试；连续输错会冻结学习通账号',
  INVALID_PARAMETER: '输入内容不合法，请检查后重试',
  RATE_LIMITED: '操作太频繁，请稍后再试',
  NETWORK: '网络连接失败，请检查网络后重试',
  TIMEOUT: '请求超时，请稍后再试',
};

const state = {
  /** { code, categoryId, categoryName, totalTimes, remainingTimes, heldTimes, expiresAt, suffix } */
  card: null,
  /** 缓存恢复的卡还没跟服务端对过，提交前必须再验一次 */
  cardVerified: false,
  categories: null,
  categoriesFailed: false,
  courses: [],
  selected: new Set(),
  querySignature: '',
  queryLockedUntil: 0,
  busy: { query: false, submit: false, verify: false, search: false },
  search: { keyword: '', list: [], loaded: false, card: null },
  lastProgressSync: 0,
};

const $ = (id) => document.getElementById(id);

/* ============================ 基础工具 ============================ */

function escapeHtml(value) {
  const replacements = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
  return String(value ?? '').replace(/[&<>"']/g, (char) => replacements[char]);
}

function randomKey() {
  if (window.crypto?.randomUUID) return window.crypto.randomUUID().replace(/-/g, '');
  const bytes = new Uint8Array(16);
  window.crypto.getRandomValues(bytes);
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

/** 把一份载荷压成短指纹，只用来判断「是不是同一笔」，不参与鉴权。 */
function fingerprint(value) {
  const text = JSON.stringify(value);
  let hash = 2166136261;
  for (let index = 0; index < text.length; index += 1) {
    hash ^= text.charCodeAt(index);
    hash = Math.imul(hash, 16777619);
  }
  return (hash >>> 0).toString(16);
}

/**
 * 同一笔提交在结果不明时重试，必须复用同一个幂等键，否则会重复建单。
 * 存 sessionStorage 而不是内存：刷新页面后仍能接上同一次提交。
 */
function readIdempotency(scope, signature) {
  try {
    const raw = sessionStorage.getItem(STORE.idem + scope);
    if (raw) {
      const saved = JSON.parse(raw);
      if (saved?.signature === signature && Date.now() - Number(saved.at) < 86400000) {
        return String(saved.key);
      }
    }
    const key = randomKey();
    sessionStorage.setItem(STORE.idem + scope, JSON.stringify({ signature, key, at: Date.now() }));
    return key;
  } catch {
    return randomKey();
  }
}

function clearIdempotency(scope) {
  try {
    sessionStorage.removeItem(STORE.idem + scope);
  } catch {
    // 存储被禁用时没有残留，忽略即可
  }
}

function toast(message, tone = '') {
  const stack = $('toast-stack');
  if (!stack || !message) return;
  const node = document.createElement('div');
  node.className = tone ? `toast is-${tone}` : 'toast';
  node.textContent = message;
  stack.append(node);
  window.setTimeout(() => node.remove(), 3600);
}

function setBusy(button, busy) {
  if (!button) return;
  button.classList.toggle('is-busy', Boolean(busy));
  button.disabled = Boolean(busy);
}

function showFormError(id, message) {
  const node = $(id);
  if (!node) return;
  node.textContent = message || '';
  node.hidden = !message;
}

function formatTime(value) {
  const time = Number(value);
  if (!Number.isFinite(time) || time <= 0) return '-';
  const date = new Date(time);
  const pad = (num) => String(num).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function formatExpire(value) {
  const time = Number(value);
  if (!Number.isFinite(time) || time <= 0) return '长期有效';
  const date = new Date(time);
  const pad = (num) => String(num).padStart(2, '0');
  return `有效至 ${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/** 上游进度是一段自然语言（"85%"、"85/100"、"第 3 章"），能解析就画条，解析不出就不画。 */
function parseProgress(text) {
  const value = String(text || '');
  if (!value) return null;
  const percent = value.match(/(\d+(?:\.\d+)?)\s*%/);
  if (percent) return Math.min(Number(percent[1]), 100);
  const fraction = value.match(/(\d+)\s*\/\s*(\d+)/);
  if (fraction) {
    const total = Number(fraction[2]);
    return total > 0 ? Math.min(Math.round((Number(fraction[1]) / total) * 100), 100) : null;
  }
  return null;
}

function confirmAction({ title, html, confirmText = '确认' }) {
  const dialog = $('confirm-dialog');
  if (!dialog || typeof dialog.showModal !== 'function') {
    return Promise.resolve(window.confirm(`${title}\n\n${String(html).replace(/<[^>]+>/g, '')}`));
  }
  $('dialog-title').textContent = title;
  $('dialog-body').innerHTML = html;
  $('dialog-confirm').textContent = confirmText;
  dialog.returnValue = '';
  return new Promise((resolve) => {
    const handleClose = () => {
      dialog.removeEventListener('close', handleClose);
      resolve(dialog.returnValue === 'confirm');
    };
    dialog.addEventListener('close', handleClose);
    dialog.showModal();
  });
}

/* ============================ 接口 ============================ */

async function apiRequest(path, options = {}) {
  const { method = 'GET', body, timeout = 15000 } = options;

  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';

  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeout);

  let response;
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      credentials: 'same-origin',
      signal: controller.signal,
    });
  } catch (error) {
    const aborted = error?.name === 'AbortError';
    return {
      ok: false,
      status: 0,
      code: aborted ? 'TIMEOUT' : 'NETWORK',
      message: aborted ? '请求超时，请稍后再试' : '网络连接失败，请检查网络',
      data: null,
      raw: null,
    };
  } finally {
    window.clearTimeout(timer);
  }

  const text = await response.text().catch(() => '');
  let payload = null;
  try {
    payload = text ? JSON.parse(text) : null;
  } catch {
    payload = null;
  }
  const envelope = payload && typeof payload === 'object' ? payload : {};
  const isV1 = typeof envelope.ok === 'boolean';
  const numericCode = Number(envelope.code);
  const declaredSuccess = isV1
    ? envelope.ok === true
    : (numericCode === 200 || numericCode === 202);

  return {
    ok: declaredSuccess && response.status >= 200 && response.status < 300,
    status: response.status,
    code: isV1 ? String(envelope.code || '') : (Number.isFinite(numericCode) ? String(numericCode) : ''),
    message: String(envelope.message || envelope.error || ''),
    data: envelope.data ?? null,
    // 公开查单会把卡信息挂在顶层，不在 data 里
    raw: envelope,
  };
}

function errorText(result, fallback) {
  return result?.message || ERROR_HINTS[result?.code] || fallback;
}

/* ============================ 卡密 ============================ */

function loadCard() {
  try {
    const raw = localStorage.getItem(STORE.card);
    if (!raw) return;
    const saved = JSON.parse(raw);
    if (!saved?.code) return;
    state.card = saved;
    // 缓存只是展示用：可能已经被别处用掉、过期，提交前必须重新验证。
    state.cardVerified = false;
  } catch {
    state.card = null;
  }
}

function saveCard(code, data) {
  state.card = {
    code,
    categoryId: String(data?.categoryId || ''),
    categoryName: data?.categoryName || '',
    totalTimes: Number(data?.totalTimes) || 0,
    remainingTimes: Number(data?.remainingTimes) || 0,
    heldTimes: Number(data?.heldTimes) || 0,
    expiresAt: data?.expiresAt || null,
    suffix: data?.suffix || '',
  };
  state.cardVerified = true;
  try {
    localStorage.setItem(STORE.card, JSON.stringify(state.card));
  } catch {
    // 无痕模式禁写时只保留内存态
  }
}

function clearCard() {
  state.card = null;
  state.cardVerified = false;
  try {
    localStorage.removeItem(STORE.card);
  } catch {
    // ignore
  }
}

function cardMasked(card) {
  const suffix = card?.suffix || String(card?.code || '').slice(-4);
  return `PXYB-****-****-${suffix || '****'}`;
}

/** 卡是否适用于当前平台。没有选平台时不拦。 */
function cardMatchesPlatform(categoryId) {
  if (!state.card || !categoryId) return true;
  return String(state.card.categoryId) === String(categoryId);
}

function renderCard() {
  const card = state.card;
  const form = $('card-form');
  const panel = $('card-state');
  const chip = $('card-chip');

  if (!card) {
    form.hidden = false;
    panel.hidden = true;
    chip.hidden = true;
    return;
  }

  form.hidden = true;
  panel.hidden = false;

  const remaining = Number(card.remainingTimes) || 0;
  $('card-remaining').textContent = String(remaining);
  $('card-held').textContent = String(Number(card.heldTimes) || 0);
  $('card-total').textContent = String(Number(card.totalTimes) || 0);
  $('card-platform').textContent = card.categoryName || '—';
  $('card-expire').textContent = formatExpire(card.expiresAt);

  const categoryId = $('platform-select').value;
  const matches = cardMatchesPlatform(categoryId);

  chip.hidden = false;
  chip.textContent = cardMasked(card);
  chip.classList.toggle('is-danger', remaining <= 0 || !matches);
  chip.classList.toggle('is-warn', !state.cardVerified && remaining > 0);

  const hint = $('card-hint');
  if (remaining <= 0) {
    const held = Number(card.heldTimes) || 0;
    if (held > 0) {
      // 次数全在提交中：不是「用完了」，是「还没结算」，别让用户以为次数丢了
      hint.className = 'hint is-warn';
      hint.textContent = `卡内 ${held} 次正在提交中，等订单出结果会自动结算；失败会退回。`;
    } else {
      hint.className = 'hint is-danger';
      hint.textContent = '这张卡已经没有可用次数了，请更换卡密。';
    }
  } else if (!matches) {
    hint.className = 'hint is-warn';
    hint.textContent = `这张卡属于「${card.categoryName || '其他平台'}」，不能用于当前选择的平台。`;
  } else if (!state.cardVerified) {
    hint.className = 'hint is-warn';
    hint.textContent = '卡密来自上次访问的缓存，提交时会再校验一次。';
  } else {
    hint.className = 'hint';
    hint.textContent = '验证通过。提交后会直接从这张卡扣次数，失败自动退回。';
  }
}

/**
 * 验证卡密。
 *
 * categoryId 传当前选中的平台：卡是绑平台的，验证时就比对，
 * 别等到用户勾完课、点了提交才发现卡不对。
 */
async function verifyCard(code, { silent = false, categoryId = '' } = {}) {
  const trimmed = String(code || '').trim();
  if (!trimmed) {
    if (!silent) showFormError('card-error', '请输入卡号');
    return false;
  }

  showFormError('card-error', '');
  state.busy.verify = true;
  setBusy($('card-verify'), true);
  try {
    const result = await apiRequest(`${V1}/card-secrets/verify`, {
      method: 'POST',
      body: { code: trimmed, categoryId },
      timeout: 15000,
    });

    if (!result.ok) {
      clearCard();
      renderCard();
      const message = errorText(result, '卡密验证失败');
      if (silent) toast(message, 'error');
      else showFormError('card-error', message);
      // 验证失败的卡号要留在输入框里，让用户能改一个字符重试
      $('card-code').value = trimmed;
      return false;
    }

    saveCard(trimmed, result.data);
    renderCard();
    renderSelection();
    $('card-code').value = '';

    const remaining = Number(result.data?.remainingTimes) || 0;
    if (!silent) {
      toast(`验证通过 · ${result.data?.categoryName || ''} 剩余 ${remaining} 次`, 'ok');
      if (remaining <= 0) toast('这张卡没有可用次数了', 'error');
    }
    return true;
  } finally {
    state.busy.verify = false;
    setBusy($('card-verify'), false);
  }
}

/* ============================ 路由 ============================ */

function parseRoute() {
  const raw = location.hash.replace(/^#\/?/, '').split('?')[0].trim();
  return ROUTES.includes(raw) ? raw : '';
}

function navigate(route, { replace = false } = {}) {
  const target = `#/${route}`;
  if (replace) {
    history.replaceState(null, '', target);
    render();
    return;
  }
  if (location.hash === target) {
    render();
    return;
  }
  location.hash = target;
  // hashchange 是异步的，而且不是所有环境都会派发（无头浏览器、虚拟时间下就见过不触发）。
  // 这里直接渲染一次：render 本身幂等，重复调用只是白跑一遍 DOM 更新，
  // 比「用户点了提交却停在原页面」划算得多。
  render();
}

function render() {
  const route = parseRoute() || 'order';
  const target = `#/${route}`;
  if (location.hash !== target) history.replaceState(null, '', target);

  document.querySelectorAll('[data-view]').forEach((section) => {
    section.hidden = section.dataset.view !== route;
  });
  document.querySelectorAll('[data-route]').forEach((link) => {
    link.classList.toggle('is-active', link.dataset.route === route);
  });

  if (route === 'order') void enterOrder().catch(() => {});
  else if (route === 'query') enterQuery();
}

/* ============================ 查课 ============================ */

async function ensurePlatforms() {
  const select = $('platform-select');
  if (select.dataset.ready === '1') return;
  try {
    const list = await fetchCategories();
    if (!list.length) {
      select.innerHTML = '<option value="">暂无可用平台</option>';
      return;
    }
    const current = select.value;
    select.innerHTML = ['<option value="">请选择平台</option>']
      .concat(list.map((row) => `<option value="${escapeHtml(row.id)}">${escapeHtml(row.name)}</option>`))
      .join('');
    if (current) select.value = current;
    select.dataset.ready = '1';
  } catch (error) {
    state.categoriesFailed = true;
    select.innerHTML = '<option value="">平台列表加载失败</option>';
    toast(error?.message || '平台列表加载失败', 'error');
  }
}

async function fetchCategories() {
  if (state.categories) return state.categories;
  // 免登录端点：只回平台名和 id。`/active` 要 token，公开页不能调。
  const result = await apiRequest(`${API}/course-category/public-active`);
  if (!result.ok) throw new Error(errorText(result, '平台列表加载失败'));
  const rows = Array.isArray(result.data?.categories) ? result.data.categories : [];
  state.categories = rows
    .map((row) => ({
      id: String(row._id ?? row.id ?? ''),
      name: String(row.name || row.title || '未命名平台'),
    }))
    .filter((row) => row.id);
  return state.categories;
}

function normalizeCourseRow(raw) {
  const id = String(raw?.id ?? raw?.kcid ?? raw?.courseId ?? '').trim();
  const name = String(raw?.name ?? raw?.kcname ?? raw?.courseName ?? raw?.title ?? '').trim();
  return { id, name: name || (id ? `课程 ${id}` : '未命名课程') };
}

function currentQueryInput() {
  return {
    categoryId: $('platform-select').value,
    school: $('school-input').value.trim(),
    account: $('account-input').value.trim(),
    pass: $('password-input').value,
  };
}

function resetQueryResult({ notice = '' } = {}) {
  state.courses = [];
  state.selected.clear();
  state.querySignature = '';
  // 第 2 步始终留在页面上：只是隐藏整块会让首次打开看到「第 1 步」直接跳「第 3 步」，
  // 像是漏了一步。这里改成显示空态占位，步骤编号固定。
  $('course-panel').hidden = false;
  $('course-list').innerHTML = '<li class="course-empty">先在上方填入账号并查课，这里会列出可勾选的课程。</li>';
  $('course-warning').hidden = true;
  $('submit-bar').hidden = true;
  $('course-count').textContent = '0';
  $('selected-count').textContent = '0';
  $('select-all-btn').hidden = true;
  if (notice) {
    const hint = $('query-hint');
    hint.className = 'hint';
    hint.textContent = notice;
  }
}

function handleQueryFailure(result) {
  const hint = $('query-hint');
  if (result.code === 'UPSTREAM_CREDENTIAL_REJECTED' || result.code === 'UPSTREAM_CREDENTIAL_COOLDOWN') {
    state.queryLockedUntil = Date.now() + CREDENTIAL_LOCK_MS;
    toast('账号或密码被上游拒绝，已暂停 60 秒。连续输错会导致学习通账号被冻结。', 'error');
    hint.textContent = '上游拒绝这组凭据，请核对密码后再试';
    hint.className = 'hint is-danger';
    return;
  }
  if (result.code === '429' || result.code === 'RATE_LIMITED') {
    toast(errorText(result, '上一次查询还没结束，请等结果，不要重复点击'), 'error');
    return;
  }
  if (result.code === 'TIMEOUT' || result.code === 'UPSTREAM_TIMEOUT') {
    state.queryLockedUntil = Date.now() + 30000;
    toast('上游登录超时，30 秒后再试；反复点击会被判定为异常登录', 'error');
    hint.textContent = '上游超时，30 秒后可重试';
    hint.className = 'hint is-warn';
    return;
  }
  toast(errorText(result, '查课失败，请稍后重试'), 'error');
}

async function runQuery() {
  if (state.busy.query) return;

  const wait = state.queryLockedUntil - Date.now();
  if (wait > 0) {
    toast(`请 ${Math.ceil(wait / 1000)} 秒后再查询`, 'error');
    return;
  }

  const input = currentQueryInput();
  if (!input.categoryId) return toast('请先选择网课平台', 'error');
  if (!input.account || !input.pass) return toast('请填写平台账号和密码', 'error');

  state.busy.query = true;
  setBusy($('query-btn'), true);
  const hint = $('query-hint');
  hint.className = 'hint';
  hint.textContent = '正在登录上游抓取课程，通常需要 10–20 秒';
  const slowTimer = window.setTimeout(() => {
    hint.textContent = '上游登录较慢，仍在等待……请不要重复点击';
  }, QUERY_SLOW_HINT_MS);

  try {
    const result = await apiRequest(`${API}/course-order/public-query`, {
      method: 'POST',
      body: {
        categoryId: input.categoryId,
        school: input.school,
        user: input.account,
        pass: input.pass,
      },
      timeout: QUERY_TIMEOUT_MS,
    });

    if (!result.ok) {
      handleQueryFailure(result);
      return;
    }

    const rows = Array.isArray(result.data) ? result.data : [];
    const courses = rows.map(normalizeCourseRow).filter((row) => row.id);
    if (!courses.length) {
      resetQueryResult();
      toast('该账号下没有可下单的课程', 'error');
      return;
    }

    state.courses = courses;
    state.selected.clear();
    state.querySignature = fingerprint(input);
    renderCourses();
    renderCard();

    const warning = String(result.message || '');
    const warningNode = $('course-warning');
    if (warning.includes('警告')) {
      warningNode.hidden = false;
      warningNode.className = 'hint is-warn';
      warningNode.textContent = warning.replace(/^\s*\n+/, '');
    } else {
      warningNode.hidden = true;
    }

    hint.textContent = `已拉到 ${courses.length} 门课程，勾选后在下方输入卡密提交`;
    toast(`查到 ${courses.length} 门课程`, 'ok');
  } finally {
    window.clearTimeout(slowTimer);
    state.busy.query = false;
    setBusy($('query-btn'), false);
  }
}

function renderCourses() {
  $('course-list').innerHTML = state.courses.length ? state.courses.map((course, index) => `
    <li>
      <label class="course-item" data-course-item="${index}">
        <input type="checkbox" data-course-index="${index}">
        <span class="course-tick" aria-hidden="true">✓</span>
        <span class="course-body">
          <span class="course-name">${escapeHtml(course.name)}</span>
          ${course.id ? `<span class="course-id">${escapeHtml(course.id)}</span>` : ''}
        </span>
      </label>
    </li>`).join('') : '<li class="course-empty">这次没有查到可下单的课程，请核对账号或换个平台再试。</li>';
  $('course-count').textContent = String(state.courses.length);
  $('select-all-btn').textContent = '全选';
  $('select-all-btn').hidden = state.courses.length === 0;
  $('course-panel').hidden = false;
  renderSelection();
}

function renderSelection() {
  const count = state.selected.size;
  const bar = $('submit-bar');
  $('selected-count').textContent = String(count);
  bar.hidden = state.courses.length === 0;
  $('submit-btn').disabled = count === 0 || state.busy.submit;

  const hint = $('submit-hint');
  if (count === 0) {
    hint.className = 'hint';
    hint.textContent = '每门课消耗 1 次，勾选后提交';
    return;
  }

  const card = state.card;
  if (!card) {
    hint.className = 'hint';
    hint.textContent = `本次消耗 ${count} 次，需要在下方输入卡密`;
    return;
  }

  const remaining = Number(card.remainingTimes) || 0;
  if (remaining >= count) {
    hint.className = 'hint';
    hint.textContent = `卡内剩余 ${remaining} 次，本次消耗 ${count} 次`;
  } else {
    hint.className = 'hint is-danger';
    hint.textContent = `卡内只剩 ${remaining} 次，还差 ${count - remaining} 次`;
  }
}

/* ============================ 下单 ============================ */

/**
 * 提交前把卡准备好。
 *
 * 三种情况都要收口到这里：
 *   - 根本没卡 → 提示输入
 *   - 有卡但没跟服务端校验过（缓存恢复）→ 静默验一次
 *   - 卡属于别的平台 → 直接拒绝，不要让用户白等一次提交
 */
async function resolveCardForSubmit(categoryId) {
  const typed = $('card-code').value.trim();
  const code = typed || state.card?.code || '';
  if (!code) {
    toast('请先在下方输入卡密', 'error');
    $('card-code').focus();
    return null;
  }

  if (state.card && state.cardVerified && cardMatchesPlatform(categoryId) && !typed) {
    return state.card;
  }

  if (state.card && !cardMatchesPlatform(categoryId) && !typed) {
    toast(`这张卡属于「${state.card.categoryName || '其他平台'}」，请更换卡密`, 'error');
    return null;
  }

  const verified = await verifyCard(code, { silent: true, categoryId });
  if (!verified) return null;
  if (!cardMatchesPlatform(categoryId)) {
    toast(`这张卡只能用于「${state.card.categoryName || '其他平台'}」`, 'error');
    return null;
  }
  return state.card;
}

async function submitOrder() {
  if (state.busy.submit) return;

  const count = state.selected.size;
  if (!count) return toast('请先勾选课程', 'error');

  const input = currentQueryInput();
  if (!state.querySignature || fingerprint(input) !== state.querySignature) {
    resetQueryResult({ notice: '账号信息已变化，请重新查课' });
    return toast('账号信息已变化，请重新查课', 'error');
  }

  const card = await resolveCardForSubmit(input.categoryId);
  if (!card) return;

  const remaining = Number(card.remainingTimes) || 0;
  if (remaining < count) {
    toast(`卡内只剩 ${remaining} 次，不够本次 ${count} 门`, 'error');
    return;
  }

  const selected = [...state.selected]
    .sort((left, right) => left - right)
    .map((index) => state.courses[index])
    .filter(Boolean);
  const platformName = state.categories?.find((row) => row.id === input.categoryId)?.name || '所选平台';

  const confirmed = await confirmAction({
    title: '确认提交',
    confirmText: `确认下单 ${count} 门`,
    html: `本次向「${escapeHtml(platformName)}」提交 <b>${count}</b> 门课程，从卡密 <b>${escapeHtml(cardMasked(card))}</b> 扣 <b>${count}</b> 次。
      <ul>${selected.map((course) => `<li>${escapeHtml(course.name)}</li>`).join('')}</ul>
      <p>订单由系统排队提交，上游没接单会自动把次数退回这张卡。</p>`,
  });
  if (!confirmed) return;

  const payload = {
    school: input.school,
    user: input.account,
    pass: input.pass,
    categoryId: input.categoryId,
    cardCode: card.code,
    courseList: selected.map((course) => ({
      id: course.id,
      kcid: course.id,
      name: course.name,
      kcname: course.name,
    })),
    duration: 30,
  };
  const idempotencyKey = readIdempotency('submit', fingerprint(payload));

  state.busy.submit = true;
  setBusy($('submit-btn'), true);
  try {
    const result = await apiRequest(`${API}/course-order/public-submit`, {
      method: 'POST',
      body: { ...payload, idempotencyKey },
      timeout: 25000,
    });

    if (result.ok) {
      clearIdempotency('submit');
      // 立即把卡内次数减掉，避免用户连点第二次时看到旧数字。
      if (state.card) {
        state.card.remainingTimes = Math.max(0, remaining - count);
        state.card.heldTimes = (Number(state.card.heldTimes) || 0) + count;
        try {
          localStorage.setItem(STORE.card, JSON.stringify(state.card));
        } catch {
          // ignore
        }
      }
      resetQueryResult({ notice: '订单已提交，可在「查询进度」里用卡密或下单账号查' });
      renderCard();
      toast('订单已入队，正在处理', 'ok');
      navigate('query');
      $('search-input').value = card.code;
      state.search.keyword = '';
      state.search.loaded = false;
      runSearch().catch(() => {});
      return;
    }

    if (result.code === 'QUOTA_INSUFFICIENT' || result.code?.startsWith('CARD_SECRET_')) {
      // 卡状态变了：以服务端为准重新验一次，页面上的次数不能继续骗人
      clearCard();
      renderCard();
      $('card-code').value = card.code;
      toast(errorText(result, '卡密不可用，请重新验证'), 'error');
      return;
    }
    if (result.code === '409') {
      toast('上一次提交还在处理中，请稍等几秒', 'error');
      return;
    }
    toast(errorText(result, '提交失败。若结果不明，请先到「查询进度」确认，不要重复提交'), 'error');
  } finally {
    state.busy.submit = false;
    setBusy($('submit-btn'), false);
    renderSelection();
  }
}

/* ============================ 查单 ============================ */

function enterQuery() {
  // 不传 card，沿用上一次查到的卡摘要：
  // navigate() 会同步 render 一次，hashchange 还会再 render 一次，
  // 第二次如果重置成 null，用户刚看到的「卡内剩余」会闪一下消失。
  renderSearch();
}

function orderCard(order) {
  const meta = STATUS_META[order.status] || { label: order.statusText || order.status || '未知', tone: '' };
  const percent = parseProgress(order.progress);
  const progressBlock = percent === null && !order.progress
    ? ''
    : `<div class="progress">
        <span class="bar"><i data-progress-bar="${escapeHtml(order.tradeNo || order.recordKey)}" data-percent="${percent ?? 0}"></i></span>
        <span class="progress-text">${escapeHtml(order.progress || `${percent ?? 0}%`)}</span>
      </div>`;

  const refreshBtn = order.canRefresh && order.tradeNo
    ? `<button class="btn btn-ghost" type="button" data-action="refresh" data-trade-no="${escapeHtml(order.tradeNo)}">同步进度</button>`
    : '';

  return `
    <li class="order-card" data-order="${escapeHtml(order.tradeNo || order.recordKey)}">
      <div class="order-top">
        <div class="order-title">
          <span class="order-course">${escapeHtml(order.courseName || '未知课程')}</span>
          <span class="order-sub">${order.tradeNo ? `${escapeHtml(order.tradeNo)} · ` : ''}${escapeHtml(order.statusText || '')}</span>
        </div>
        <span class="chip ${meta.tone ? `is-${meta.tone}` : ''}">${escapeHtml(meta.label)}</span>
      </div>
      ${progressBlock}
      <div class="order-meta">
        <span><i>账号</i>${escapeHtml(order.account || '-')}</span>
        <span><i>提交</i>${formatTime(order.createTime)}</span>
        <span><i>更新</i>${formatTime(order.updateTime)}</span>
      </div>
      ${order.remarks ? `<p class="hint">${escapeHtml(order.remarks)}</p>` : ''}
      ${refreshBtn ? `<div class="order-actions">${refreshBtn}</div>` : ''}
    </li>`;
}

function paintProgressBars() {
  document.querySelectorAll('[data-progress-bar]').forEach((bar) => {
    const percent = Number(bar.dataset.percent) || 0;
    bar.style.width = `${Math.max(0, Math.min(percent, 100))}%`;
  });
}

function renderSearch(card = state.search.card) {
  state.search.card = card;
  const list = $('query-list');
  list.innerHTML = state.search.list.map(orderCard).join('');
  paintProgressBars();

  const empty = $('query-empty');
  if (state.search.list.length) {
    empty.hidden = true;
  } else {
    empty.hidden = false;
    empty.textContent = state.search.loaded
      ? '没有查到记录，请核对卡密、账号或订单号。'
      : '输入卡密、下单账号或订单号开始查询。';
  }

  const summary = $('card-summary');
  if (!card) {
    summary.hidden = true;
    return;
  }
  summary.hidden = false;
  $('summary-remaining').textContent = String(Number(card.remainingTimes) || 0);
  $('summary-held').textContent = String(Number(card.heldTimes) || 0);
  $('summary-total').textContent = String(Number(card.totalTimes) || 0);
  $('summary-platform').textContent = card.categoryName || '—';
  $('summary-expire').textContent = formatExpire(card.expiresAt);
}

async function runSearch() {
  if (state.busy.search) return;
  const input = $('search-input');
  const q = String(input?.value || '').trim();
  if (q.length < 2) {
    toast('请输入卡密、下单账号或订单号', 'error');
    return;
  }

  state.busy.search = true;
  setBusy($('search-btn'), true);
  try {
    const result = await apiRequest(`${API}/course-order/public-search?q=${encodeURIComponent(q)}`, {
      timeout: 25000,
    });

    if (!result.ok) {
      state.search.list = [];
      state.search.loaded = true;
      renderSearch(null);
      $('query-empty').textContent = errorText(result, '查询失败，请稍后重试');
      $('query-empty').hidden = false;
      return;
    }

    state.search.keyword = q;
    state.search.list = Array.isArray(result.data) ? result.data : [];
    state.search.loaded = true;
    renderSearch(result.raw?.card || null);
    if (!state.search.list.length) toast('没有查到记录', 'error');
  } finally {
    state.busy.search = false;
    setBusy($('search-btn'), false);
  }
}

/** 单笔同步会打上游，按 PROGRESS_SYNC_COOLDOWN_MS 限一下，别让用户连点。 */
async function refreshOrder(tradeNo, { silent = false } = {}) {
  const now = Date.now();
  if (!silent && now - state.lastProgressSync < PROGRESS_SYNC_COOLDOWN_MS) {
    const wait = Math.ceil((PROGRESS_SYNC_COOLDOWN_MS - (now - state.lastProgressSync)) / 1000);
    toast(`同步太频繁，请 ${wait} 秒后再试`, 'error');
    return false;
  }
  state.lastProgressSync = now;

  const result = await apiRequest(`${API}/course-order/public-refresh`, {
    method: 'POST',
    body: { tradeNo },
    timeout: 25000,
  });
  if (!result.ok) {
    if (!silent) toast(errorText(result, '同步失败'), 'error');
    return false;
  }

  const index = state.search.list.findIndex((order) => order.tradeNo === tradeNo);
  if (index >= 0) {
    state.search.list[index] = {
      ...state.search.list[index],
      ...result.data,
      canRefresh: state.search.list[index].canRefresh,
    };
    // 同步单笔进度不该把卡摘要（剩余次数）抹掉
    renderSearch();
  }
  if (!silent) toast('已同步最新进度', 'ok');
  return true;
}

/* ============================ 视图钩子 ============================ */

async function enterOrder() {
  await ensurePlatforms();
  renderCard();
  renderSelection();
  if (!state.courses.length) {
    const hint = $('query-hint');
    if (hint.classList.contains('is-danger')) {
      hint.className = 'hint';
      hint.textContent = '查询会带着这组账号登录上游，通常需要 10–20 秒，期间请不要重复点击。';
    }
  }
}

/* ============================ 事件绑定 ============================ */

function bindEvents() {
  $('card-form').addEventListener('submit', (event) => {
    event.preventDefault();
    verifyCard($('card-code').value).catch((error) => {
      showFormError('card-error', error?.message || '验证失败');
    });
  });

  $('card-change').addEventListener('click', () => {
    clearCard();
    showFormError('card-error', '');
    renderCard();
    renderSelection();
    $('card-code').value = '';
    $('card-code').focus();
  });

  $('platform-select').addEventListener('change', () => {
    resetQueryResult();
    renderCard();
    renderSelection();
  });

  ['school-input', 'account-input', 'password-input'].forEach((id) => {
    $(id).addEventListener('input', () => {
      if (state.courses.length) resetQueryResult({ notice: '账号信息已变化，请重新查课' });
    });
  });

  $('query-btn').addEventListener('click', () => {
    runQuery().catch((error) => toast(error?.message || '查课失败', 'error'));
  });

  $('course-list').addEventListener('change', (event) => {
    const input = event.target.closest('input[data-course-index]');
    if (!input) return;
    const index = Number(input.dataset.courseIndex);
    if (input.checked) state.selected.add(index);
    else state.selected.delete(index);
    const item = input.closest('.course-item');
    if (item) item.classList.toggle('is-checked', input.checked);
    renderSelection();
  });

  $('select-all-btn').addEventListener('click', () => {
    const all = state.selected.size >= state.courses.length;
    state.selected = all ? new Set() : new Set(state.courses.map((_, index) => index));
    document.querySelectorAll('input[data-course-index]').forEach((input) => {
      const index = Number(input.dataset.courseIndex);
      input.checked = state.selected.has(index);
      input.closest('.course-item')?.classList.toggle('is-checked', input.checked);
    });
    $('select-all-btn').textContent = all ? '全选' : '取消全选';
    renderSelection();
  });

  $('submit-btn').addEventListener('click', () => {
    submitOrder().catch((error) => toast(error?.message || '提交失败', 'error'));
  });

  $('search-form').addEventListener('submit', (event) => {
    event.preventDefault();
    runSearch().catch((error) => toast(error?.message || '查询失败', 'error'));
  });

  $('query-list').addEventListener('click', (event) => {
    const button = event.target.closest('[data-action="refresh"]');
    if (!button) return;
    setBusy(button, true);
    refreshOrder(button.dataset.tradeNo).finally(() => setBusy(button, false));
  });

  window.addEventListener('hashchange', render);
  window.addEventListener('online', () => toast('网络已恢复', 'ok'));
}

/* ============================ 启动 ============================ */

function boot() {
  loadCard();
  mountThemeMenu($('theme-toggle'));
  bindEvents();
  render();
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', boot);
} else {
  boot();
}
