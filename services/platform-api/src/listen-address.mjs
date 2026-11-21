// 免登录模式下，能连到这个端口的人就是超级管理员。没有显式指定监听地址时只监听回环地址；
// 显式指定了对外地址就照办，但把这件事交代给调用方，由它在启动时给出警告。
function isLoopbackHost(host) {
  return host === 'localhost' || host === '::1' || /^127(?:\.\d{1,3}){3}$/.test(host);
}

export function resolveListenAddress({ env = process.env, authDisabled = false } = {}) {
  const host = String(env.PLATFORM_API_HOST || '').trim() || (authDisabled ? '127.0.0.1' : '0.0.0.0');
  return { host, exposedWithoutAuth: Boolean(authDisabled) && !isLoopbackHost(host) };
}
