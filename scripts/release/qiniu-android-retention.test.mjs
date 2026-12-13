import assert from 'node:assert/strict';
import test from 'node:test';
import { buildQiniuAndroidRetentionPlan } from './qiniu-android-retention.mjs';

test('buildQiniuAndroidRetentionPlan keeps newest semantic versions and removes paired artifacts', () => {
  const listing = [
    'android/latest.json\t120\thash',
    'android/my-control-1.2.0.apk\t1000\thash',
    'android/my-control-1.2.0.apk.sha256\t64\thash',
    'android/my-control-1.10.0.apk\t1000\thash',
    'android/my-control-1.10.0.apk.sha256\t64\thash',
    'android/my-control-1.9.1.apk\t1000\thash',
    'android/my-control-1.9.1.apk.sha256\t64\thash',
    'android/my-control-2.0.0.apk\t1000\thash',
  ].join('\n');

  const toDelete = buildQiniuAndroidRetentionPlan(listing, 2);
  assert.deepEqual(toDelete, [
    'android/my-control-1.2.0.apk',
    'android/my-control-1.2.0.apk.sha256',
    'android/my-control-1.9.1.apk',
    'android/my-control-1.9.1.apk.sha256',
  ]);
});

test('buildQiniuAndroidRetentionPlan rejects invalid keepCount', () => {
  assert.throws(() => buildQiniuAndroidRetentionPlan('', 0), /positive integer/i);
  assert.throws(() => buildQiniuAndroidRetentionPlan('', -3), /positive integer/i);
  assert.throws(() => buildQiniuAndroidRetentionPlan('', 1.5), /positive integer/i);
});
