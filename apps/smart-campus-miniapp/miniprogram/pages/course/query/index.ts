import * as logger from '../../../utils/logger'
import request from '../../../utils/request'
import { ROUTES } from '../../../utils/constants'

const ORDER_IDEMPOTENCY_STORAGE_KEY = 'course_order_idempotency_v1'

// 上游明确拒绝凭据后先本地锁住按钮：学习通对同一账号的连续失败登录有计数，
// 用户看到「失败」就再点一次，很容易把账号从「密码错」点成「已被冻结」。
const CREDENTIAL_LOCK_MS = 60 * 1000
// 查课超时大多发生在上游登录学习通的过程中，不是本地网络问题，同样不能鼓励重试。
const UPSTREAM_SLOW_LOCK_MS = 30 * 1000
// 必须明显大于后端打上游的超时（MX_QUERY_TIMEOUT_MS，默认 25 秒）和网关给这条
// 路径的 30 秒预算，否则上游刚给出「密码错误」的答复，小程序已经先超时，
// 用户只会看到「网络请求失败」。
const QUERY_TIMEOUT_MS = 35 * 1000
// 上游登录通常在 8 秒内回不来，过这个点给一句解释，避免用户以为页面卡死。
const QUERY_SLOW_HINT_MS = 8 * 1000

function hashSubmissionPayload(value: unknown): string {
  const text = JSON.stringify(value)
  let hash = 2166136261
  for (let index = 0; index < text.length; index += 1) {
    hash ^= text.charCodeAt(index)
    hash = Math.imul(hash, 16777619)
  }
  return (hash >>> 0).toString(16)
}

function getSubmissionKey(payload: Record<string, unknown>): string {
  const fingerprint = hashSubmissionPayload(payload)
  const now = Date.now()
  try {
    const stored = wx.getStorageSync(ORDER_IDEMPOTENCY_STORAGE_KEY)
    if (stored && stored.fingerprint === fingerprint && now - Number(stored.createdAt) < 86400000) {
      return String(stored.key)
    }
  } catch (error) {
    logger.warn('Read order idempotency key failed', error, 'CourseQuery')
  }

  const key = `course-${now.toString(36)}-${Math.random().toString(36).slice(2, 12)}`
  try {
    wx.setStorageSync(ORDER_IDEMPOTENCY_STORAGE_KEY, { fingerprint, key, createdAt: now })
  } catch (error) {
    logger.warn('Persist order idempotency key failed', error, 'CourseQuery')
  }
  return key
}

function clearSubmissionKey(key: string): void {
  try {
    const stored = wx.getStorageSync(ORDER_IDEMPOTENCY_STORAGE_KEY)
    if (stored && stored.key === key) wx.removeStorageSync(ORDER_IDEMPOTENCY_STORAGE_KEY)
  } catch (error) {
    logger.warn('Clear order idempotency key failed', error, 'CourseQuery')
  }
}

Page({
  formRevision: 0,
  queriedRevision: -1,
  // 本地重试闸门：到点之前不允许再点「立即查询」，避免把上游的失败登录刷成封号。
  queryCooldownUntil: 0,
  queryHintTimer: 0 as any,
  data: {
    platforms: [] as any[],
    platformIndex: null as number | null,
    showPlatformPopup: false,
    showConfirmPopup: false,
    scrollH: 0,
    school: '',
    user: '',
    pass: '',

    querying: false,
    querySlow: false,
    submitting: false,
    queried: false,

    courseList: [] as any[],
    selectedIndices: [] as number[],
  },

  onLoad() {
    logger.debug('Course Query Page Loaded', undefined, 'CourseQuery')
    this.fetchPlatforms()
  },

  onUnload() {
    this.clearQueryHint()
  },

  async fetchPlatforms() {
    try {
      const res = await request<any>('/course-category/active', 'GET')
      if (res && res.code === 200) {
        // 服务端返回的 data 包含 categories 和 stats
        this.setData({
          platforms: res.data?.categories || []
        })
      }
    } catch(err) {
      logger.error('Fetch Platforms Error', err, 'CourseQuery')
    }
  },

  openPlatformPopup() {
    // 动态计算 scroll-view 可用高度 = 屏幕高度 * 60% - header 高度(约50px)
    const windowInfo = (wx as any).getWindowInfo ? (wx as any).getWindowInfo() : wx.getSystemInfoSync()
    const scrollH = Math.floor(windowInfo.windowHeight * 0.6 - 50)
    this.setData({ showPlatformPopup: true, scrollH })
  },

  closePlatformPopup() {
    this.setData({ showPlatformPopup: false })
  },

  onSelectPlatform(e: any) {
    const index = Number(e.currentTarget.dataset.index)
    if (index !== this.data.platformIndex) this.invalidateQuery()
    this.setData({
      platformIndex: index,
      showPlatformPopup: false
    })
  },

  preventTouchMove() {
    // 防止滚动穿透
  },

  onPlatformChange(e: any) {
    const index = Number(e.detail.value)
    if (index !== this.data.platformIndex) this.invalidateQuery()
    this.setData({
      platformIndex: index
    })
  },

  invalidateQuery() {
    this.formRevision += 1
    this.queriedRevision = -1
    this.setData({ queried: false, courseList: [], selectedIndices: [], showConfirmPopup: false })
  },

  onFormInput(e: any) {
    const field = e.currentTarget.dataset.field as 'user' | 'pass' | 'school'
    const value = e.detail.value
    if (this.data[field] === value) return
    // 改密码等于换了一组凭据，允许立刻验证；后端也按密码哈希区分冷却，
    // 不会把「同一组错误密码」的防重试逻辑套到新密码上。
    if (field === 'pass') this.queryCooldownUntil = 0
    this.invalidateQuery()
    this.setData({ [field]: value })
  },

  startQueryHint() {
    this.clearQueryHint()
    this.queryHintTimer = setTimeout(() => {
      this.queryHintTimer = 0
      if (this.data.querying) this.setData({ querySlow: true })
    }, QUERY_SLOW_HINT_MS)
  },

  clearQueryHint() {
    if (this.queryHintTimer) {
      clearTimeout(this.queryHintTimer)
      this.queryHintTimer = 0
    }
    if (this.data.querySlow) this.setData({ querySlow: false })
  },

  async onQuery() {
    if (this.data.querying || this.data.submitting) return

    const cooldownLeft = this.queryCooldownUntil - Date.now()
    if (cooldownLeft > 0) {
      wx.showToast({
        title: `请 ${Math.ceil(cooldownLeft / 1000)} 秒后再查`,
        icon: 'none'
      })
      return
    }

    const { platformIndex, platforms, school, user, pass } = this.data

    if (platformIndex === null || !platforms[platformIndex]) {
      wx.showToast({ title: '请选择平台类型', icon: 'none' })
      return
    }
    if (!user || !pass) {
      wx.showToast({ title: '账号和密码必填', icon: 'none' })
      return
    }

    const selectedCategory = platforms[platformIndex]

    this.invalidateQuery()
    const revision = this.formRevision
    this.setData({ querying: true })
    this.startQueryHint()

    try {
      const res = await request<any>('/course-order/query', 'POST', {
        categoryId: selectedCategory._id,
        school,
        user,
        pass
      }, false, {
        showRateLimitModal: false,
        // 页面自己会弹窗说明原因，关掉 request 层的通用「请求超时」toast。
        showNetworkToast: false,
        timeout: QUERY_TIMEOUT_MS
      });

      // 表单变化后返回的旧查课结果不能再用于当前账号或平台下单。
      if (revision !== this.formRevision) return
      if (res && res.code === 200) {
        // 后端已经归一化为数组了
        let list = res.data || []
        
        // 把数据加个 checked
        list = list.map((item: any) => ({ ...item, checked: false }))

        this.queriedRevision = revision
        this.setData({
          queried: true,
          courseList: list
        })
        wx.showToast({ title: '查询成功', icon: 'success' })
      } else {
        wx.showModal({
          title: '查询失败',
          content: res?.message || '未知异常',
          showCancel: false
        })
      }
    } catch (err: any) {
      if (revision !== this.formRevision) return
      logger.error('Course Query Error', err, 'CourseQuery')

      const errorCode = String(err?.code || '')
      const message = String(err?.message || err?.errMsg || '')

      // 上游明确拒绝凭据：必须让用户停手。继续用同一组密码重试，
      // 学习通会累计失败次数，几次之后就直接冻结账号。
      if (errorCode === 'UPSTREAM_CREDENTIAL_REJECTED') {
        this.queryCooldownUntil = Date.now() + CREDENTIAL_LOCK_MS
        wx.showModal({
          title: '账号或密码有误',
          content: `${message || '上游拒绝了这个账号的登录'}\n\n连续输错会导致学习通账号被临时冻结。请先核对密码；若账号已被冻结，请到学习通官网或 APP 解冻后再试。`,
          showCancel: false
        })
        return
      }

      // 后端已在冷却期：把「为什么不让试」说清楚，而不是笼统的稍后再试。
      if (errorCode === 'UPSTREAM_CREDENTIAL_COOLDOWN') {
        this.queryCooldownUntil = Date.now() + CREDENTIAL_LOCK_MS
        wx.showModal({
          title: '暂时无法登录',
          content: message || '该账号刚刚登录失败过，为免被冻结已暂停提交，请核对密码后稍再试。',
          showCancel: false
        })
        return
      }

      // 同一账号上一次查询还没结束：后端会用 429 拦住，别提示成网络故障。
      if (errorCode === '429') {
        wx.showModal({
          title: '查询正在进行',
          content: message || '上一次查询还没有结束，请等结果，不要重复点击。',
          showCancel: false
        })
        return
      }

      // wx.request 的超时文案是 `request:fail fail:time out`（中间带空格），
      // 后端透传的是 `... timed out`，两种都要认，否则会落到最笼统的「网络请求失败」。
      if (errorCode === 'UPSTREAM_TIMEOUT' || /超时|time\s*out|timed\s*out/i.test(message)) {
        this.queryCooldownUntil = Date.now() + UPSTREAM_SLOW_LOCK_MS
        wx.showModal({
          title: '登录上游超时',
          content: '上游登录学习通通常需要 10~20 秒，这次没在时限内返回。查询可能仍在上游进行，反复点击会被判定为异常登录。请 30 秒后再试；若多次超时，先确认密码是否输错。',
          showCancel: false
        })
        return
      }

      const networkFailure = !errorCode && /request:fail/i.test(message)
      wx.showModal({
        title: networkFailure ? '网络连接失败' : '查询失败',
        content: message || '请检查网络或稍后再试',
        showCancel: false
      })
    } finally {
      this.clearQueryHint()
      this.setData({ querying: false })
    }
  },

  onCourseCheck(e: any) {
    const values = e.detail.value.map(Number)
    const list = this.data.courseList

    // 更新 checked 状态
    list.forEach((item, index) => {
      item.checked = values.includes(index)
    })

    this.setData({
      courseList: list,
      selectedIndices: values
    })
  },

  onSelectAll() {
    const list = this.data.courseList
    const allChecked = this.data.selectedIndices.length === list.length && list.length > 0
    
    const newList = list.map(item => ({ ...item, checked: !allChecked }))
    const newIndices = !allChecked ? list.map((_, i) => i) : []

    this.setData({
      courseList: newList,
      selectedIndices: newIndices
    })
  },

  async onSubmitOrder() {
    if (!this.data.queried || this.queriedRevision !== this.formRevision) {
      wx.showToast({ title: '信息已变化，请重新查课', icon: 'none' })
      return
    }
    const { courseList, selectedIndices } = this.data

    const selectedCourses = selectedIndices.map(i => courseList[i]).filter(Boolean)

    if (selectedCourses.length === 0) {
      wx.showToast({ title: '请先勾选课程', icon: 'none'})
      return
    }

    this.setData({
      showConfirmPopup: true
    })
  },

  closeConfirmPopup() {
    this.setData({
      showConfirmPopup: false
    })
  },

  async onConfirmSubmit() {
    if (this.data.submitting) return
    if (!this.data.queried || this.queriedRevision !== this.formRevision) {
      this.setData({ showConfirmPopup: false })
      wx.showToast({ title: '信息已变化，请重新查课', icon: 'none' })
      return
    }

    const { platformIndex, platforms, school, user, pass, courseList, selectedIndices } = this.data
    const selectedCategory = platforms[platformIndex as number]
    const selectedCourses = selectedIndices.map(i => courseList[i]).filter(Boolean)
    if (!selectedCategory || !selectedCourses.length) return

    this.setData({
      showConfirmPopup: false
    })
    return this.doSubmit(selectedCategory._id, school, user, pass, selectedCourses)
  },

  async doSubmit(categoryId: string, school: string, user: string, pass: string, courseList: any[]) {
    if (this.data.submitting) return

    this.setData({ submitting: true })

    try {
      const submissionPayload = {
        school,
        user,
        pass,
        categoryId,
        courseList,
        duration: 30 // 默认值
      }
      const idempotencyKey = getSubmissionKey(submissionPayload)
      const res = await request<any>('/course-order/submit', 'POST', {
        ...submissionPayload,
        idempotencyKey,
      }, false, { timeout: 10000, showRateLimitModal: false })

      if (res && (res.code === 202 || res.code === 200)) {
        clearSubmissionKey(idempotencyKey)
        wx.showModal({
          title: '订单已入队',
          content: res.message || '订单已加入系统列队。',
          showCancel: false,
          success: () => {
            wx.redirectTo({ url: ROUTES.COURSE_ORDERS })
          }
        })
      } else {
        wx.showModal({
          title: '提交失败',
          content: res?.message || '未知异常',
          showCancel: false
        })
      }
    } catch (err: any) {
      logger.error('Submit Course Order Error', err, 'CourseQuery')
      const errorCode = String(err?.code || '')
      // 被冷却拦下时订单根本没有入队，不能套用「网络中断，可能已入队」的说法。
      if (errorCode === 'UPSTREAM_CREDENTIAL_COOLDOWN' || errorCode === 'UPSTREAM_CREDENTIAL_REJECTED') {
        wx.showModal({
          title: '提交已暂停',
          content: String(err?.message || '该账号刚登录失败过，为免被冻结已暂停提交，请核对密码后再试。'),
          showCancel: false
        })
        return
      }
      wx.showModal({
        title: '提交结果待确认',
        content: '网络中断时订单仍可能已经入队。请先查看订单列表；再次提交相同内容时系统会使用同一幂等键去重。',
        confirmText: '查看订单',
        cancelText: '留在此页',
        success: (result) => {
          if (result.confirm) wx.redirectTo({ url: ROUTES.COURSE_ORDERS })
        },
      })
    } finally {
      this.setData({ submitting: false })
    }
  },

  onGoToOrders() {
    wx.navigateTo({ url: ROUTES.COURSE_ORDERS })
  }
})
