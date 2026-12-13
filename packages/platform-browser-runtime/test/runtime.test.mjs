import assert from 'node:assert/strict';
import test from 'node:test';

import {
  createPlatformBrowserRuntime,
  createSequentialPoller,
  fnv1aHash,
  readCookie,
} from '../index.js';

test('managed app paths are resolved and stripped consistently', () => {
  global.window = {
    location: { pathname: '/apps/exam/dashboard', search: '', hash: '', replace() {} },
  };
  const runtime = createPlatformBrowserRuntime({ appName: 'exam' });

  assert.equal(runtime.APP_BASE_PATH, '/apps/exam');
  assert.equal(runtime.API_BASE_PATH, '/apps/exam/api');
  assert.equal(runtime.resolveAppUrl('/favicon.png'), '/apps/exam/favicon.png');
  assert.equal(runtime.stripAppBase('/apps/exam/dashboard'), '/dashboard');
  delete global.window;
});

test('standalone apps keep root-relative URLs unchanged', () => {
  global.window = {
    location: { pathname: '/dashboard', search: '', hash: '', replace() {} },
  };
  const runtime = createPlatformBrowserRuntime({ appName: 'core' });

  assert.equal(runtime.APP_BASE_PATH, '');
  assert.equal(runtime.API_BASE_PATH, '/api');
  assert.equal(runtime.resolveAppUrl('/favicon.png'), '/favicon.png');
  delete global.window;
});

test('managed apps redirect expired sessions through the console login', () => {
  let replacement = '';
  global.window = {
    location: {
      pathname: '/apps/core/dashboard',
      search: '?tab=users',
      hash: '#recent',
      replace(value) { replacement = value; },
    },
  };
  const runtime = createPlatformBrowserRuntime({ appName: 'core' });

  runtime.redirectToPlatformLogin();

  assert.equal(replacement, '/console?returnTo=%2Fapps%2Fcore%2Fdashboard%3Ftab%3Dusers%23recent');
  delete global.window;
});

test('fnv1aHash computes deterministic unsigned 32-bit FNV-1a digests', () => {
  assert.equal(fnv1aHash(''), 0x811c9dc5);
  assert.equal(fnv1aHash('hello'), fnv1aHash('hello'));
  assert.notEqual(fnv1aHash('hello'), fnv1aHash('world'));
});

test('readCookie decodes values safely and returns empty string without document', () => {
  assert.equal(readCookie('csrf'), '');
  global.document = { cookie: 'foo=1; csrf=a%20b%2Fc; malformed=%E0%A4%A' };
  assert.equal(readCookie('csrf'), 'a b/c');
  assert.equal(readCookie('malformed'), '%E0%A4%A');
  assert.equal(readCookie('missing'), '');
  delete global.document;
});

test('createSequentialPoller runs sequentially and stops cleanly when task returns false', async () => {
  let runs = 0;
  await new Promise((resolve, reject) => {
    const poller = createSequentialPoller(async (signal) => {
      assert.equal(signal.aborted, false);
      runs += 1;
      if (runs >= 1) {
        setTimeout(() => resolve(), 20);
        return false;
      }
      return true;
    }, { interval: 250, onError: reject });
    poller.start({ immediate: true });
  });
  assert.equal(runs, 1);
});
