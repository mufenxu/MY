// 配置文件
export type RuntimeEnv = 'develop' | 'trial' | 'release'

interface RuntimeConfig {
  apiBaseUrl: string
  tempHumidityBaseUrl: string
}

const DEFAULT_API_BASE_URL = 'https://pxyb.cn/api/core'
const DEFAULT_TEMP_HUMIDITY_BASE_URL = 'https://pxyb.cn/api/iot'

// 开发版本地调试可在调试器里执行：
// wx.setStorageSync('dev_api_base_url', 'http://localhost:3045')
const DEV_API_OVERRIDE_KEY = 'dev_api_base_url'

const CONFIG_BY_ENV: Record<RuntimeEnv, RuntimeConfig> = {
  develop: {
    apiBaseUrl: DEFAULT_API_BASE_URL,
    tempHumidityBaseUrl: DEFAULT_TEMP_HUMIDITY_BASE_URL,
  },
  trial: {
    apiBaseUrl: DEFAULT_API_BASE_URL,
    tempHumidityBaseUrl: DEFAULT_TEMP_HUMIDITY_BASE_URL,
  },
  release: {
    apiBaseUrl: DEFAULT_API_BASE_URL,
    tempHumidityBaseUrl: DEFAULT_TEMP_HUMIDITY_BASE_URL,
  },
}

function normalizeBaseUrl(url: string): string {
  return String(url || '').replace(/\/+$/, '')
}

function joinUrl(baseUrl: string, path: string): string {
  return `${normalizeBaseUrl(baseUrl)}${path.startsWith('/') ? path : `/${path}`}`
}

export function getMiniProgramEnvVersion(fallback: RuntimeEnv = 'develop'): RuntimeEnv {
  try {
    const info = (wx as any).getAccountInfoSync && (wx as any).getAccountInfoSync()
    const env = info && info.miniProgram && info.miniProgram.envVersion
    if (env === 'develop' || env === 'trial' || env === 'release') {
      return env
    }
  } catch (err) {
    // ignore
  }
  return fallback
}

function readDevelopOverride(env: RuntimeEnv, fallback: string): string {
  if (env === 'release') return fallback

  try {
    const override = wx.getStorageSync(DEV_API_OVERRIDE_KEY)
    if (typeof override === 'string' && /^https?:\/\//i.test(override.trim())) {
      return normalizeBaseUrl(override.trim())
    }
  } catch (err) {
    // ignore
  }

  return fallback
}

const CURRENT_ENV: RuntimeEnv = getMiniProgramEnvVersion('release')

const APP_CONFIG: RuntimeConfig = {
  ...CONFIG_BY_ENV[CURRENT_ENV],
  apiBaseUrl: readDevelopOverride(CURRENT_ENV, CONFIG_BY_ENV[CURRENT_ENV].apiBaseUrl),
}

const API_BASE_URL = normalizeBaseUrl(APP_CONFIG.apiBaseUrl)
export const API_PREFIX = joinUrl(API_BASE_URL, '/api')

export const CT8_ENDPOINTS = {
  trigger: joinUrl(API_PREFIX, '/ct8/trigger'),
  status: joinUrl(API_PREFIX, '/ct8/status'),
  updateSecret: joinUrl(API_PREFIX, '/ct8/secret/update'),
  secretCache: joinUrl(API_PREFIX, '/ct8/secret/cache'),
}

export const EMQX_API = {
  publishUrl: joinUrl(API_PREFIX, '/iot/control'),
  target: 'primary',
  topic: 'home/esp8266/relay/set',
  clientId: 'miniapp-relay',
  qos: 1,
  payload: {
    on: 'ON',
    off: 'OFF',
  },
}

export const ESP01S_RELAY_API = {
  publishUrl: joinUrl(API_PREFIX, '/iot/control'),
  target: 'secondary',
  deviceId: 'relay_balcony',
  relayId: 'relay2',
  topic: 'home/relay/control',
  statusTopic: 'home/relay/status',
  clientId: 'miniapp-esp01s-relay',
  qos: 1,
  payload: {
    on: 'ON',
    off: 'OFF',
  },
}

export const TEMP_HUMIDITY_API = {
  baseUrl: normalizeBaseUrl(APP_CONFIG.tempHumidityBaseUrl),
  devicesEndpoint: '/api/devices',
  historyEndpoint: '/api/devices/:deviceId/history',
  pollingInterval: 8000, // 8秒轮询一次，降低前台功耗和请求压力
}
