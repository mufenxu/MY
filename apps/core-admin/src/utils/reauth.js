import { fetchWithTimeout, IS_PLATFORM_SSO } from './runtime';

async function requestReauthentication(path, body) {
  const response = await fetchWithTimeout(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      'Content-Type': 'application/json',
      'X-Platform-Request': 'console',
    },
    body: JSON.stringify(body),
  });
  if (!response.ok) {
    const payload = await response.json().catch(() => ({}));
    throw new Error(payload.error || '统一管理账号二次验证失败');
  }
  return response.json();
}

export async function establishSensitiveSession({ password, totp = '', passkey = false }) {
  if (IS_PLATFORM_SSO && passkey) {
    const { options, challengeId } = await requestReauthentication('/api/auth/reauth/passkey/options', {});
    let credential;
    try {
      credential = await navigator.credentials.get({
        publicKey: window.PublicKeyCredential.parseRequestOptionsFromJSON(options),
      });
    } catch (error) {
      throw new Error(error.name === 'NotAllowedError' ? '已取消验证，可改用密码。' : '设备验证失败，请重试或改用密码。');
    }
    await requestReauthentication('/api/auth/reauth/passkey/verify', { challengeId, response: credential.toJSON() });
  } else {
    if (!password) throw new Error('请输入当前管理员密码');
    if (!IS_PLATFORM_SSO) return { currentPassword: password };
    await requestReauthentication('/api/auth/reauth', { password, totp });
  }
  return {};
}
