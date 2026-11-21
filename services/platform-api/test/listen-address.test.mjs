import assert from 'node:assert/strict';
import test from 'node:test';
import { resolveListenAddress } from '../src/listen-address.mjs';

test('the gateway listens on every interface only when login is enforced', () => {
  assert.deepEqual(resolveListenAddress({ env: {}, authDisabled: false }), { host: '0.0.0.0', exposedWithoutAuth: false });
  // Compose and the image set the address explicitly; production can never disable login.
  assert.deepEqual(
    resolveListenAddress({ env: { PLATFORM_API_HOST: '0.0.0.0' }, authDisabled: false }),
    { host: '0.0.0.0', exposedWithoutAuth: false },
  );
});

test('the login-free development mode stays on loopback unless an address is chosen explicitly', () => {
  assert.deepEqual(resolveListenAddress({ env: {}, authDisabled: true }), { host: '127.0.0.1', exposedWithoutAuth: false });
  assert.deepEqual(resolveListenAddress({ env: { PLATFORM_API_HOST: '  ' }, authDisabled: true }), { host: '127.0.0.1', exposedWithoutAuth: false });
  for (const host of ['127.0.0.1', '127.0.0.2', '::1', 'localhost']) {
    assert.deepEqual(resolveListenAddress({ env: { PLATFORM_API_HOST: host }, authDisabled: true }), { host, exposedWithoutAuth: false });
  }
  // An explicit non-loopback address is honoured, and reported so the caller can warn.
  for (const host of ['0.0.0.0', '::', '192.168.1.20']) {
    assert.deepEqual(resolveListenAddress({ env: { PLATFORM_API_HOST: host }, authDisabled: true }), { host, exposedWithoutAuth: true });
  }
});
