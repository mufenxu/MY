import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import eslintConfig from '../eslint.config.js';

const appRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const workspaceRoot = path.resolve(appRoot, '..', '..');
const readSource = (...parts) => fs.readFileSync(path.join(appRoot, ...parts), 'utf8');
const readWorkspaceSource = (...parts) => fs.readFileSync(path.join(workspaceRoot, ...parts), 'utf8');

test('fundamental Hook rules block CI while React Compiler adoption stays incremental', () => {
  const applicationConfig = eslintConfig.find(
    (entry) => entry.rules?.['react-hooks/set-state-in-effect'] === 'warn',
  );

  assert.equal(applicationConfig.rules['react-hooks/rules-of-hooks'], 'error');
  assert.equal(applicationConfig.rules['react-hooks/exhaustive-deps'], 'warn');
  assert.equal(applicationConfig.rules['react-hooks/set-state-in-effect'], 'warn');
  assert.equal(applicationConfig.rules['react-hooks/static-components'], 'warn');
  assert.equal(applicationConfig.rules['react-hooks/immutability'], 'warn');
});

test('backup and restore override the short interactive request timeout', () => {
  const source = readSource('src', 'pages', 'Settings.jsx');

  assert.match(source, /BACKUP_REQUEST_TIMEOUT_MS\s*=\s*120000/);
  assert.match(source, /RESTORE_REQUEST_TIMEOUT_MS\s*=\s*300000/);
  assert.match(source, /settings\/backup[\s\S]*?timeout:\s*BACKUP_REQUEST_TIMEOUT_MS/);
  assert.match(source, /settings\/restore[\s\S]*?timeout:\s*RESTORE_REQUEST_TIMEOUT_MS/);
});

test('other externally bound operations override the short request timeout', () => {
  const settings = readSource('src', 'pages', 'Settings.jsx');
  const orders = readSource('src', 'pages', 'CourseOrders.jsx');
  const publicQuery = readSource('src', 'pages', 'PublicQuery.jsx');

  assert.match(settings, /settings\/run-task[\s\S]*?timeout:\s*MANUAL_TASK_TIMEOUT_MS/);
  assert.doesNotMatch(settings, /settings\/test-notify|NOTIFICATION_TEST_TIMEOUT_MS/);
  assert.match(settings, /\/console\?view=notification/);
  assert.match(orders, /course-order\/admin\/refresh[\s\S]*?timeout:\s*ORDER_REFRESH_TIMEOUT_MS/);
  assert.match(publicQuery, /course-order\/public-refresh[\s\S]*?timeout:\s*PUBLIC_REFRESH_TIMEOUT_MS/);
});

test('resource expiry task keeps its recipient target configurable', () => {
  const settings = readSource('src', 'pages', 'Settings.jsx');

  assert.match(settings, /settings\/notify/);
  assert.match(settings, /qywxEnabled/);
  assert.match(settings, /qywxToUser/);
  assert.match(settings, /到期提醒接收目标/);
});

test('QR creation requests are cancelled when login surfaces are replaced', () => {
  const source = readSource('src', 'pages', 'Login.jsx');
  assert.match(source, /createRequestRef\.current\?\.abort\(\)/);
  assert.match(source, /signal:\s*controller\.signal/);
});

test('retired scan management and global configuration surfaces stay removed', () => {
  const app = readSource('src', 'App.jsx');
  const layout = readSource('src', 'components', 'MainLayout.jsx');
  const dashboard = readSource('src', 'pages', 'Dashboard.jsx');

  for (const source of [app, layout, dashboard]) {
    assert.doesNotMatch(source, /scan-management|扫码管理|全局配置/);
  }
  assert.doesNotMatch(app, /pages\/ScanManagement|pages\/Resources|path="resources"/);
  assert.equal(fs.existsSync(path.join(appRoot, 'src', 'pages', 'ScanManagement.jsx')), false);
  assert.equal(fs.existsSync(path.join(appRoot, 'src', 'pages', 'Resources.jsx')), false);
});

test('platform console return is rendered only in the managed SSO shell', () => {
  const source = readSource('src', 'components', 'MainLayout.jsx');

  assert.match(source, /\{IS_PLATFORM_SSO && \([\s\S]*?pearl-console-switch/);
  assert.match(source, /aria-label="返回统一控制台"/);
  assert.match(source, /window\.location\.assign\('\/console'\)/);
});

test('platform error fallbacks return to the console instead of the brand site', () => {
  const app = readSource('src', 'App.jsx');
  const boundary = readSource('src', 'components', 'ErrorBoundary.jsx');

  assert.match(app, /window\.location\.href = IS_PLATFORM_SSO \? '\/console' : '\/'/);
  assert.match(app, /<ErrorBoundary homePath=\{IS_PLATFORM_SSO \? '\/console' : '\/'\}>/);
  assert.match(boundary, /window\.location\.href = this\.props\.homePath \|\| '\/'/);
});

test('legacy CT8 admin route redirects to the canonical automation center', () => {
  const app = readSource('src', 'App.jsx');
  const layout = readSource('src', 'components', 'MainLayout.jsx');

  assert.match(app, /path="ct8-monitor"[\s\S]*?PlatformViewRedirect view="automation"/);
  assert.doesNotMatch(app, /pages\/ct8\/Ct8Dashboard/);
  assert.doesNotMatch(layout, /CT8节点|\/ct8-monitor/);
});

test('legacy IoT route redirects to the service-owned management app', () => {
  const app = readSource('src', 'App.jsx');
  const dashboard = readSource('src', 'pages', 'Dashboard.jsx');
  const layout = readSource('src', 'components', 'MainLayout.jsx');

  assert.match(app, /path="iot-monitor"[\s\S]*?ExternalAppRedirect href="\/apps\/iot\/"/);
  assert.doesNotMatch(app, /pages\/IotMonitor/);
  assert.doesNotMatch(dashboard, /\/iot-monitor/);
  assert.doesNotMatch(layout, /\/iot-monitor/);
});

test('header icon tools and tabs remain keyboard and screen-reader accessible', () => {
  const layout = readSource('src', 'components', 'MainLayout.jsx');
  const styles = readSource('src', 'styles', 'shell.css');

  assert.match(layout, /role="tablist"/);
  assert.match(layout, /role="tab"[\s\S]*?tabIndex=\{isActive \? 0 : -1\}[\s\S]*?aria-selected/);
  assert.match(layout, /aria-controls="core-admin-route-panel"/);
  assert.match(layout, /id="core-admin-route-panel"[\s\S]*?role="tabpanel"/);
  for (const key of ['ArrowRight', 'ArrowLeft', 'Home', 'End', 'Delete']) {
    assert.match(layout, new RegExp(`event\\.key === '${key}'`));
  }
  assert.match(layout, /aria-label="打开导航菜单"/);
  assert.match(layout, /aria-label="刷新当前页"/);
  assert.match(layout, /<button[^>]*onClick=\{openNotificationConsole\}[\s\S]*?aria-label="打开统一通知控制中心"/);
  assert.match(layout, /<button className="app-avatar-trigger"[\s\S]*?aria-label="打开用户菜单"/);
  assert.match(styles, /\.app-tab:focus-visible/);
  assert.match(styles, /\.app-avatar-trigger:focus-visible/);
  assert.match(styles, /\.app-tab\s*\{[\s\S]*?height:\s*38px/);
});

test('Ant Design feedback is bound to the application context', () => {
  const app = readSource('src', 'App.jsx');
  const feedback = readSource('src', 'utils', 'feedback.js');

  assert.match(app, /import \{ App as AntApp/);
  assert.match(app, /bindFeedbackApis\(AntApp\.useApp\(\)\)/);
  assert.match(app, /<AntApp>[\s\S]*?<FeedbackBinder \/>[\s\S]*?<\/AntApp>/);
  assert.match(feedback, /export function bindFeedbackApis/);
});

test('platform SSO distinguishes authentication, mapping and availability failures', () => {
  const app = readSource('src', 'App.jsx');

  assert.match(app, /status === 401[\s\S]*?redirectToPlatformLogin/);
  assert.match(app, /isMappingError = IS_PLATFORM_SSO && status === 403/);
  assert.match(app, /综合管理服务暂时不可用/);
  assert.match(app, /setSessionRetry/);
});

test('local admin credentials remain in HttpOnly cookies with CSRF replay protection', () => {
  const api = readSource('src', 'utils', 'api.js');
  const app = readSource('src', 'App.jsx');
  const login = readSource('src', 'pages', 'Login.jsx');

  assert.doesNotMatch(api, /localStorage\.getItem\('token'\)/);
  assert.doesNotMatch(login, /localStorage\.setItem\('token'/);
  assert.match(api, /core_admin_csrf/);
  assert.match(api, /X-CSRF-Token/);
  assert.match(api, /csrfTokenMemory/);
  assert.match(api, /headers\?\.get\?\.\('x-csrf-token'\)/);
  assert.match(app, /api\.get\('\/users\/me', \{ skipAuthRedirect: true \}\)/);
  assert.match(app, /core-auth-changed/);
});

test('order reliability states are explicit and submitting orders cannot be refreshed concurrently', () => {
  const orders = readSource('src', 'pages', 'CourseOrders.jsx');

  assert.match(orders, /Submitting: \{ label: '提交中', tone: 'info' \}/);
  assert.match(orders, /ReconcilePending: \{ label: '需要确认', tone: 'warn' \}/);
  assert.match(orders, /Unknown: \{ label: '状态未知', tone: 'neutral' \}/);
  assert.match(orders, /disabled: record\.status === 'Submitting'/);
  assert.match(orders, /<Option value="Pending" disabled>/);
});

test('secret cache and Turnstile mutations perform server-backed reauthentication', () => {
  const secrets = readSource('src', 'components', 'SecretSettings.jsx');
  const turnstile = readSource('src', 'components', 'TurnstileSettings.jsx');
  const reauth = readSource('src', 'utils', 'reauth.js');

  assert.match(secrets, /establishSensitiveSession\(credentials\)/);
  assert.match(secrets, /api\.delete\(`\/secrets\/\$\{pendingAction\.key\}`[^]*data: proof/);
  assert.match(turnstile, /establishSensitiveSession\(credentials\)/);
  assert.match(turnstile, /value: values\.secretKey,[\s\S]*\.\.\.proof/);
  assert.match(turnstile, /key: 'turnstile_config',[\s\S]*remark:[\s\S]*\.\.\.proof/);
  assert.match(turnstile, /const onFinish = async \(values\) => \{\s*setPendingValues\(values\);\s*setReauthVisible\(true\);/);
  assert.match(reauth, /await fetchWithTimeout\(path,\s*\{\s*method: 'POST'/);
  assert.match(reauth, /await requestReauthentication\('\/api\/auth\/reauth',\s*\{ password, totp \}\)/);
  assert.match(reauth, /await requestReauthentication\('\/api\/auth\/reauth\/passkey\/options'/);
  assert.match(reauth, /await requestReauthentication\('\/api\/auth\/reauth\/passkey\/verify',\s*\{ challengeId, response:/);
  assert.match(reauth, /currentPassword: password/);
});

test('logout keeps the active UI session when the server cannot revoke cookies', () => {
  const layout = readSource('src', 'components', 'MainLayout.jsx');
  const runtime = readSource('src', 'utils', 'runtime.js');
  const sharedRuntime = readWorkspaceSource('packages', 'platform-browser-runtime', 'index.js');

  assert.match(layout, /await api\.post\('\/auth\/logout'[\s\S]*localStorage\.removeItem\('user'\)/);
  assert.match(layout, /catch \(error\)[\s\S]*退出失败/);
  assert.match(runtime, /appName: 'core'/);
  assert.match(sharedRuntime, /if \(!response\.ok\)[\s\S]*throw new Error/);
  assert.doesNotMatch(sharedRuntime, /logoutPlatformSession[\s\S]*\.catch\(\(\) => \{\}\)/);
});

test('operator settings hide super-admin security and secret surfaces', () => {
  const settings = readSource('src', 'pages', 'Settings.jsx');

  assert.match(settings, /if \(!isSuperAdmin\) return;[\s\S]*loadAdminInfo\(\);/);
  assert.match(settings, /filter\(\(item\) => isSuperAdmin \|\| !\['1', '2', '3', '4'\]\.includes\(item\.key\)\)/);
  assert.match(settings, /defaultActiveKey=\{isSuperAdmin \? '1' : '6'\}/);
});

test('heat pump data points map each device code to exactly one switch case', () => {
  const source = readSource('src', 'pages', 'AirEnergyMonitor.jsx');
  const mapBody = source.match(/const DP_MAP = \{([\s\S]*?)\};/)[1];
  const codes = [...mapBody.matchAll(/:\s*'([^']+)'/g)].map((match) => match[1]);

  // 两个键映射到同一个设备码时，switch 里靠后的 case 永远不会命中。
  assert.equal(new Set(codes).size, codes.length);
  assert.match(source, /case DP_MAP\.WATER_BACK: d\.currentTemp = val; d\.waterBackTemp = val; break;/);
});

test('order editor never carries values over from a previous edit', () => {
  const source = readSource('src', 'pages', 'CourseOrders.jsx');

  assert.match(
    source,
    /setEditingOrder\(record\);[\s\S]*?createForm\.resetFields\(\);\s*createForm\.setFieldsValue\(\{[\s\S]*?categoryId: record\.categoryId/,
  );
  assert.match(source, /onCancel=\{\(\) => \{[\s\S]*?setEditingOrder\(null\);\s*createForm\.resetFields\(\);/);
});

test('in-app links stay inside the router basename and the platform console lives at /console', () => {
  const settings = readSource('src', 'pages', 'Settings.jsx');
  const app = readSource('src', 'App.jsx');

  assert.doesNotMatch(settings, /window\.location\.href = '\/(?:course-orders|query)'/);
  assert.match(settings, /navigate\('\/course-orders'\)/);
  assert.match(settings, /navigate\('\/query'\)/);
  assert.match(app, /window\.location\.replace\(`\/console\?view=\$\{encodeURIComponent\(view\)\}`\)/);
});

test('saving the admin account ends the session only after a real password change', () => {
  const settings = readSource('src', 'pages', 'Settings.jsx');

  assert.match(settings, /usernameChanged = nextUsername !== savedUsername/);
  assert.match(settings, /if \(passwordChanged && !IS_PLATFORM_SSO\) \{[\s\S]*?await endRevokedSession\(\);/);
  assert.match(settings, /endRevokedSession = useCallback[\s\S]*?api\.post\('\/auth\/logout'[\s\S]*?core-auth-expired/);
  assert.doesNotMatch(settings, /hasUsernameChange = values\.username/);
  assert.doesNotMatch(settings, /setTimeout\(\(\) => \{\s*localStorage\.removeItem\('token'\)/);
});

test('every failed login requests a fresh Turnstile token', () => {
  const login = readSource('src', 'pages', 'Login.jsx');

  assert.match(
    login,
    /if \(turnstileConfig\.enabled\) \{\s*setCaptchaToken\(null\);\s*turnstileRef\.current\?\.reset\(\);/,
  );
  assert.doesNotMatch(login, /status === 403\) \{\s*setCaptchaToken/);
});

test('token refresh is serialised across tabs and stale order responses are dropped', () => {
  const api = readSource('src', 'utils', 'api.js');
  const orders = readSource('src', 'pages', 'CourseOrders.jsx');

  // refresh token 用过即作废：多个标签页必须排队，后到者发现已刷新就直接重放。
  assert.match(api, /navigator\.locks\.request\(REFRESH_LOCK_NAME, task\)/);
  assert.match(api, /if \(readRefreshMark\(\) >= failedAt\) return null;/);
  assert.match(api, /if \(!response\.data\.success\) throw new Error\('Refresh failed'\);\s*writeRefreshMark\(\);/);

  assert.match(orders, /if \(requestId !== listRequestRef\.current\) return;/);
  assert.match(orders, /pendingFiltersRef\.current = \{ \.\.\.pendingFiltersRef\.current, \[field\]: value \};/);
  assert.doesNotMatch(orders, /destroyOnClose/);
});
