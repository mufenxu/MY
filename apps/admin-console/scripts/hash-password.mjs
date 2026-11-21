import { createPasswordHash } from '../src/auth.js';

const password = process.argv[2];
if (password === '--recover') {
  // 没有任何管理员能登录时的本机应急入口：签发一次性恢复链接，密码重设仍在登录页完成。
  const { AccountRecoveryError, accountRecoveryFailureMessage, issueLocalAccountRecovery } = await import('../src/account-recovery.js');
  let client;
  try {
    if (!process.stdin.isTTY || !process.stdout.isTTY || !process.argv[3]) {
      throw new AccountRecoveryError('RECOVERY_REQUIRES_TERMINAL');
    }
    const [{ MongoClient }, { loadConfig }] = await Promise.all([import('mongodb'), import('../src/config.js')]);
    const config = loadConfig();
    if (!config.mongoUri) throw new AccountRecoveryError('MONGODB_REQUIRED');
    client = new MongoClient(config.mongoUri, { maxPoolSize: 2, serverSelectionTimeoutMS: 5000 });
    await client.connect();
    const { link } = await issueLocalAccountRecovery({ config, client, username: process.argv[3] });
    process.stdout.write(`一次性恢复链接（十分钟有效，请妥善保管）：\n${link}\n`);
  } catch (error) {
    console.error(accountRecoveryFailureMessage(error));
    process.exitCode = 1;
  } finally {
    await client?.close();
  }
} else if (!password) {
  console.error('用法：npm run password -- "你的管理员密码"；本机恢复：npm run recover -- <账号>');
  process.exitCode = 1;
} else {
  console.log(await createPasswordHash(password));
}
