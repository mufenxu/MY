import { createMongoAuthStore } from './auth-store.js';
import { createMongoOperationsStore } from './operations-store.js';

export const ACCOUNT_RECOVERY_TTL_MS = 10 * 60_000;

export class AccountRecoveryError extends Error {
  constructor(code) {
    super(code);
    this.name = 'AccountRecoveryError';
    this.code = code;
  }
}

// 控制台路由与本机恢复命令共用的签发步骤。凭据只能兑换一次，兑换始终走 POST /api/auth/recovery：
// 重设密码、清空 TOTP 与 Passkey、吊销该账号的全部会话都在那里完成。
export async function issueAccountRecovery(accounts, username, { now = Date.now() } = {}) {
  const account = await accounts.findAccount(username);
  if (!account?.active) return null;
  const recoveryToken = await accounts.saveChallenge({
    kind: 'account_recovery',
    username: account.username,
    ttlMs: ACCOUNT_RECOVERY_TTL_MS,
    challenge: { accountId: account.id, authVersion: account.authVersion || 0 },
  });
  return {
    recoveryToken,
    username: account.username,
    expiresAt: new Date(now + ACCOUNT_RECOVERY_TTL_MS).toISOString(),
  };
}

export function accountRecoveryLink(publicOrigin, recoveryToken) {
  const link = new URL('/console', publicOrigin);
  link.hash = new URLSearchParams({ recover: recoveryToken }).toString();
  return link.href;
}

// 本机应急入口：没有任何管理员能登录时，由能接触服务器和平台数据库的人签发恢复链接。
// 签发的是和控制台里同一种凭据，只是审计上记为 local-operator。
export async function issueLocalAccountRecovery({ config, client, username }) {
  const accounts = await createMongoAuthStore({
    client,
    encryptionKey: config.authEncryptionKey,
    issuer: config.webauthnRpName,
    legacyBindings: config.legacyServiceBindings,
    bootstrap: {
      username: config.adminUsername,
      passwordHash: config.adminPasswordHash,
      role: config.adminRole,
      totpSecret: config.adminTotpSecret,
    },
  });
  const audit = await createMongoOperationsStore({
    client,
    statusRetentionDays: config.statusRetentionDays,
    auditRetentionDays: config.auditRetentionDays,
  });
  const grant = await issueAccountRecovery(accounts, username);
  if (!grant) throw new AccountRecoveryError('ACCOUNT_NOT_FOUND');
  await audit.addAudit({
    actor: 'local-operator',
    action: 'security.account_recovery_issued',
    targetType: 'account',
    targetId: grant.username,
    details: { method: 'local-command' },
  });
  return { ...grant, link: accountRecoveryLink(config.publicOrigin, grant.recoveryToken) };
}

const FAILURE_REASONS = {
  RECOVERY_REQUIRES_TERMINAL: '请在可信的交互终端里运行，并给出要恢复的账号。恢复链接不会写入管道或日志。',
  MONGODB_REQUIRED: '没有配置 PLATFORM_MONGODB_URI，本机恢复只适用于用数据库保存账号的部署。',
  ACCOUNT_NOT_FOUND: '账号不存在或已停用。',
};

// 只回显这里定义的原因和配置校验列出的变量名；其余错误只给出类型，不把连接串之类的内容打到终端。
export function accountRecoveryFailureMessage(error) {
  if (error instanceof AccountRecoveryError && FAILURE_REASONS[error.code]) {
    return `恢复凭据签发失败：${FAILURE_REASONS[error.code]}`;
  }
  const message = String(error?.message || '');
  if (message.startsWith('管理门户鉴权配置不完整')) return `恢复凭据签发失败：${message}`;
  return `恢复凭据签发失败（${error?.name || 'Error'}）。请检查平台数据库连接和加密配置。`;
}
