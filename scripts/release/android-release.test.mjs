import assert from 'node:assert/strict';
import test from 'node:test';

import {
  createAndroidReleaseManifest,
  nextAndroidVersion,
  refreshAndroidReleaseManifest,
  selectAndroidDraftRelease,
  versionCodeFor,
} from "./android-release.mjs";

test('patch releases keep multi-digit patch versions', () => {
  assert.equal(nextAndroidVersion(['android-v1.1.9'], 'patch', '1.1.0'), '1.1.10');
  assert.equal(versionCodeFor('1.1.10'), 1_001_010);
});

test('release version starts after the baseline and supports manual bumps', () => {
  assert.equal(nextAndroidVersion([], 'patch', '1.1.0'), '1.1.1');
  assert.equal(nextAndroidVersion(['android-v1.1.10'], 'minor', '1.1.0'), '1.2.0');
  assert.equal(nextAndroidVersion(['android-v1.9.4'], 'major', '1.1.0'), '2.0.0');
});

test('release manifest points at the immutable GitHub assets', () => {
  assert.deepEqual(
    createAndroidReleaseManifest({
      repository: 'mufenxu/MY',
      version: '1.2.0',
      sha256: 'a'.repeat(64),
      apkSize: 27_171_336,
      publishedAt: '2026-08-18T11:00:00Z',
      notes: '修复首页并优化更新体验',
    }),
    {
      packageName: 'cn.pxyb.mycontrol',
      versionName: '1.2.0',
      versionCode: 1_002_000,
      tag: 'android-v1.2.0',
      apkUrl: 'https://github.com/mufenxu/MY/releases/download/android-v1.2.0/my-control-1.2.0.apk',
      sha256: 'a'.repeat(64),
      apkSize: 27_171_336,
      releaseUrl: 'https://github.com/mufenxu/MY/releases/tag/android-v1.2.0',
      publishedAt: '2026-08-18T11:00:00Z',
      manifestVersion: 1,
      expiresAt: '2026-11-16T11:00:00.000Z',
      notes: '修复首页并优化更新体验',
    },
  );
});

test('release manifest uses Qiniu as the primary APK source when configured', () => {
  const manifest = createAndroidReleaseManifest({
    repository: 'mufenxu/MY',
    version: '1.2.0',
    sha256: 'b'.repeat(64),
    apkSize: 1,
    publishedAt: '2026-08-18T11:00:00Z',
    notes: '国内下载源',
    downloadBaseUrl: 'https://7n.pxyb.cn/',
  });

  assert.equal(manifest.apkUrl, 'https://7n.pxyb.cn/android/my-control-1.2.0.apk');
  assert.equal(
    manifest.fallbackApkUrl,
    'https://github.com/mufenxu/MY/releases/download/android-v1.2.0/my-control-1.2.0.apk',
  );
});

test('android release workflow selects one configured draft release', () => {
  const draft = selectAndroidDraftRelease([
    { tag_name: 'platform-v1.0.0', draft: true, body: '镜像发布' },
    {
      id: 1002,
      tag_name: 'android-v1.3.0',
      body: '新增应用版本管理\n',
      draft: true,
      created_at: '2026-09-10T01:00:00Z',
    },
  ]);

  assert.deepEqual(draft, {
    id: '1002',
    tag: 'android-v1.3.0',
    version: '1.3.0',
    notes: '新增应用版本管理',
  });
  assert.equal(selectAndroidDraftRelease([{ tag_name: 'android-v1.2.0', draft: false }]), null);
  assert.throws(
    () => selectAndroidDraftRelease([
      { id: 1, tag_name: 'android-v1.3.0', draft: true, body: '一' },
      { id: 2, tag_name: 'android-v1.4.0', draft: true, body: '二' },
    ]),
    /Multiple Android draft releases/,
  );
});

test('release manifest supports optional minSupportedVersion for required updates', () => {
  const manifest = createAndroidReleaseManifest({
    repository: 'mufenxu/MY',
    version: '1.3.0',
    sha256: 'c'.repeat(64),
    apkSize: 2048,
    publishedAt: '2026-08-18T11:00:00Z',
    notes: '登录协议升级，旧版需更新',
    minSupportedVersion: '1.2.0',
  });

  assert.equal(manifest.minSupportedVersionCode, 1_002_000);

  assert.throws(
    () => createAndroidReleaseManifest({
      repository: 'mufenxu/MY',
      version: '1.3.0',
      sha256: 'c'.repeat(64),
      apkSize: 2048,
      publishedAt: '2026-08-18T11:00:00Z',
      notes: '越界校验',
      minSupportedVersion: '1.4.0',
    }),
    /exceeds release version code/,
  );
});

test('refreshAndroidReleaseManifest skips healthy manifests and refreshes expiring signed payloads', () => {
  const unsigned = createAndroidReleaseManifest({
    repository: 'mufenxu/MY',
    version: '1.3.0',
    sha256: 'd'.repeat(64),
    apkSize: 4096,
    publishedAt: '2026-08-01T00:00:00.000Z',
    notes: '稳定性修复',
    downloadBaseUrl: 'https://7n.pxyb.cn',
    minSupportedVersion: '1.2.0',
  });
  const signedEnvelope = JSON.stringify({
    ...unsigned,
    sha256: 'tampered-outer-field',
    signedPayload: Buffer.from(JSON.stringify(unsigned), 'utf8').toString('base64url'),
    signatureAlgorithm: 'SHA256withECDSA',
    signature: 'fake-signature',
  });

  const healthy = refreshAndroidReleaseManifest(signedEnvelope, {
    now: '2026-08-20T00:00:00.000Z',
    minRemainingDays: 35,
  });
  assert.equal(healthy.refreshed, false);

  const expiring = refreshAndroidReleaseManifest(signedEnvelope, {
    now: '2026-10-01T00:00:00.000Z',
    minRemainingDays: 35,
  });
  assert.equal(expiring.refreshed, true);
  assert.equal(expiring.manifest.sha256, 'd'.repeat(64));
  assert.equal(expiring.manifest.minSupportedVersionCode, 1_002_000);
  assert.equal(expiring.manifest.publishedAt, '2026-10-01T00:00:00.000Z');
  assert.equal(expiring.manifest.expiresAt, '2026-12-30T00:00:00.000Z');
  assert.equal('signedPayload' in expiring.manifest, false);
  assert.equal('signature' in expiring.manifest, false);

  const forced = refreshAndroidReleaseManifest(signedEnvelope, {
    now: '2026-08-20T00:00:00.000Z',
    minRemainingDays: 35,
    force: true,
  });
  assert.equal(forced.refreshed, true);
});
