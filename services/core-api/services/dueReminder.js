/*
  dueReminder - 后端定时任务服务
  作用：每天固定时间检查资源到期信息（servers/domains），
       根据通知配置的提前天数与收件人配置，发送提醒邮件/企业微信通知。

  邮件内容统一使用 MY 品牌模板。
*/

const crypto = require('node:crypto');
const nodemailer = require('nodemailer');
const dayjs = require('dayjs');
const { renderNotificationEmail } = require('../../../packages/notification-email');
const {
    buildWecomPayload,
    getRecipients,
    isWecomEnabled,
    isWecomResponseOk,
    sendWecomText,
} = require('./wecomNotification');

const ResourceConfig = require('../models/ResourceConfig');
const NotifyConfig = require('../models/NotifyConfig');
const User = require('../models/User');
const { getNotificationApiKey, getResourceReminder, sendAppNotification } = require('./notificationClient');
const logger = require('../utils/logger');

function buildTransport(cfg) {
    return nodemailer.createTransport({
        host: cfg.smtpHost || 'smtp.qq.com',
        port: Number(cfg.smtpPort || '465'),
        secure: true,
        auth: { user: cfg.smtpUser, pass: cfg.smtpPass },
    });
}

function isDue(dateStr, advanceDays) {
    if (!dateStr) return false;
    const today = dayjs().startOf('day');
    const due = dayjs(dateStr);
    const diff = due.diff(today, 'day');
    return diff <= advanceDays;
}

function parseAdvanceDays(input, fallback = 7) {
    if (typeof input === 'number') {
        if (Number.isFinite(input)) return Math.round(input);
        return fallback;
    }
    if (input === undefined || input === null) return fallback;
    const text = String(input).trim();
    if (!text) return fallback;
    const match = text.match(/-?\d+(?:\.\d+)?/);
    if (!match) return fallback;
    const num = Number(match[0]);
    if (Number.isNaN(num)) return fallback;
    return Math.round(num);
}

function plainText(value, fallback = '') {
    // eslint-disable-next-line no-control-regex
    const text = String(value ?? '').replace(/[\u0000-\u001f\u007f]+/g, ' ').trim();
    return text || fallback;
}

function safeHttpUrl(value) {
    if (!value) return '';
    try {
        const url = new URL(String(value));
        return url.protocol === 'http:' || url.protocol === 'https:' ? url.toString() : '';
    } catch (_) {
        return '';
    }
}

// Reminder rendering accepts only non-sensitive fields. This remains a second
// line of defense even when a database projection is changed later.
function safeReminderItem(item = {}) {
    return {
        name: plainText(item.name),
        host: plainText(item.host),
        expiresAt: plainText(item.expiresAt),
        advanceNoticeDays: item.advanceNoticeDays,
        registrar: plainText(item.registrar),
        siteUrl: safeHttpUrl(item.siteUrl),
        type: plainText(item.type),
        renewPeriod: plainText(item.renewPeriod)
    };
}

function formatWecomItem(item, typeLabel) {
    const name = plainText(item.name || item.host, '未命名');
    const expiresAt = plainText(item.expiresAt, '未填写');
    let icon = '🟢'; 
    let statusText = '正常';
    let overdueText = '';

    if (item.expiresAt) {
        const today = dayjs().startOf('day');
        const diff = dayjs(item.expiresAt).diff(today, 'day');
        
        if (diff < 0) {
            icon = '🔴';
            statusText = '已过期';
            overdueText = `(超时 ${Math.abs(diff)} 天)`;
        } else if (diff <= 7) {
            icon = '🟠';
            statusText = '即将到期';
            overdueText = `(剩余 ${diff} 天)`;
        } else if (diff <= 30) {
            icon = '🟡';
            statusText = '预警中';
            overdueText = `(剩余 ${diff} 天)`;
        }
    }

    const lines = [
        `${icon} [${typeLabel}] ${name}`,
        `  · 状态：${statusText} ${overdueText}`,
        `  · 到期：${expiresAt}`,
    ];

    if (item.siteUrl) lines.push(`  · 链接：${plainText(item.siteUrl)}`);
    if (item.registrar) lines.push(`  · 平台：${plainText(item.registrar)}`);

    return lines.join('\n');
}

function buildWecomText(servers, domains) {
    const now = dayjs().format('YYYY-MM-DD HH:mm:ss');
    const total = servers.length + domains.length;
    let expired = 0;
    let urgent = 0;
    
    [...servers, ...domains].forEach((item) => {
        if (!item.expiresAt) return;
        const diff = dayjs(item.expiresAt).diff(dayjs().startOf('day'), 'day');
        if (diff < 0) expired++;
        else if (diff <= 7) urgent++;
    });

    let riskLevel = '🟢 正常 (Healthy)';
    if (expired > 0) riskLevel = '🔴 紧急 (Urgent)';
    else if (urgent > 0) riskLevel = '🟠 警告 (Warning)';

    const lines = [
        'MY 统一平台 · 资源到期提醒',
        '【资源到期监控报告】',
        '',
        '系统监控到您的部分核心资源状态告急，',
        '为保障业务连续性，请尽快查阅处理。',
        '',
        `▶ 报告生成：${now}`,
        `▶ 风险等级：${riskLevel}`,
        `▶ 总体概况：共发现 ${total} 项临期资源，其中 ${expired} 项已过期。`
    ];

    if (servers.length) {
        lines.push('', `--- 🖥️ 云服务器 (${servers.length}) ---`);
        servers.forEach((item) => {
            lines.push(formatWecomItem(item, item.type || '服务器'), '');
        });
    }

    if (domains.length) {
        lines.push('', `--- 🌐 域名资产 (${domains.length}) ---`);
        domains.forEach((item) => {
            lines.push(formatWecomItem(item, item.type || '域名'), '');
        });
    }

    // 移除最后一个空行，替换为底部提示
    if (lines[lines.length - 1] === '') lines.pop();

    lines.push(
        '',
        '续期提醒：为避免服务中断和数据丢失，',
        '请务必尽快登录相关服务商后台完成续费操作。'
    );

    return lines.join('\n');
}

async function dispatchWecom(cfg, text, extra = {}) {
    return sendWecomText(cfg, text, extra);
}

function createReminderDeliveryKey(force = false, now = new Date(), idFactory = crypto.randomUUID) {
    return force ? `manual-${idFactory()}` : dayjs(now).format('YYYY-MM-DD');
}

function normalizeAppDeliveryResponse(recipientId, responseData = {}) {
    const push = {
        attempted: Number(responseData.push?.attempted) || 0,
        sent: Number(responseData.push?.sent) || 0,
        deferred: Number(responseData.push?.deferred) || 0,
        failed: Number(responseData.push?.failed) || 0,
        suppressed: Number(responseData.push?.suppressed) || 0,
    };
    const deduplicated = Boolean(responseData.deduplicated);
    const inboxAccepted = deduplicated || responseData.channels?.app === 'accepted';
    const systemDelivered = push.sent > 0;
    const status = systemDelivered
        ? 'pushed'
        : deduplicated
            ? 'deduplicated'
            : push.failed > 0
                ? 'push_failed'
                : push.deferred > 0
                    ? 'polling'
                    : push.suppressed > 0
                        ? 'suppressed'
                        : inboxAccepted
                            ? 'inbox_only'
                            : 'failed';
    return {
        recipientId,
        notificationId: responseData.notificationId || '',
        inboxAccepted,
        deduplicated,
        systemDelivered,
        status,
        wecomStatus: responseData.channels?.wecom || 'not-requested',
        push,
    };
}

function resolveReminderOwner(configuredOwnerId, dueOwnerIds = []) {
    const configured = String(configuredOwnerId || '').trim();
    const owners = [...new Set(dueOwnerIds.map((value) => String(value || '').trim()).filter(Boolean))];
    if (configured && owners.includes(configured)) return configured;
    return owners.length === 1 ? owners[0] : '';
}

function shouldScanAllResourceOwners(appEnabled, wecomEnabled) {
    return Boolean(appEnabled || wecomEnabled);
}

function buildAppNotificationPayload({ recipientId, ownerId, servers, domains, includeWecom, cfg, deliveryKey }) {
    const resources = [...servers, ...domains];
    const today = dayjs().format('YYYY-MM-DD');
    const reminderKey = String(deliveryKey || today).trim() || today;
    const expiredCount = resources.filter((item) => dayjs(item.expiresAt).diff(dayjs().startOf('day'), 'day') < 0).length;
    const urgentCount = resources.filter((item) => {
        const days = dayjs(item.expiresAt).diff(dayjs().startOf('day'), 'day');
        return days >= 0 && days <= 7;
    }).length;
    const title = expiredCount > 0
        ? `${expiredCount} 项资源已过期`
        : urgentCount > 0
            ? `${urgentCount} 项资源即将到期`
            : `${resources.length} 项资源进入提醒期`;
    const summary = `服务器 ${servers.length} 项，域名 ${domains.length} 项，请及时检查续期状态。`;
    const signature = resources
        .map((item) => `${item.name || item.host || ''}:${item.expiresAt || ''}`)
        .sort()
        .join('|');
    const digest = crypto.createHash('sha256').update(`${ownerId}|${reminderKey}|${signature}`).digest('hex').slice(0, 24);
    const payload = {
        idempotencyKey: `resource-expiry:${reminderKey}:${digest}`,
        dedupeKey: `resource-expiry:${reminderKey}:${digest}`,
        audience: { users: [recipientId] },
        channels: includeWecom ? ['app', 'wecom'] : ['app'],
        priority: expiredCount > 0 || urgentCount > 0 ? 'high' : 'normal',
        category: 'resource.expiry',
        content: {
            kind: 'text',
            title,
            summary,
            blocks: [{ type: 'text', text: buildWecomText(servers, domains).slice(0, 12000) }],
        },
        source: {
            service: 'core-api',
            entityType: 'resource-expiry',
            entityId: `${today}:${reminderKey}`,
        },
        actions: [{ id: 'open-resources', label: '查看资源', deepLink: 'mycontrol://open?destination=today' }],
    };
    if (includeWecom) {
        payload.wecom = {
            ...(cfg.qywxToUser ? { touser: String(cfg.qywxToUser).trim() } : {}),
            ...(cfg.qywxToParty ? { toparty: String(cfg.qywxToParty).trim() } : {}),
            ...(cfg.qywxToTag ? { totag: String(cfg.qywxToTag).trim() } : {}),
        };
    }
    return payload;
}

/**
 * 执行到期检查任务
 */
async function checkAndNotify(force = false) {
    try {
        logger.info(`资源到期检查任务被触发 (来源: ${force ? '手动' : '定时'})`);

        // App 通知不依赖旧版邮件/企微配置；旧配置仅作为附加投递渠道。
        const notifyConfig = await NotifyConfig.findById('default');
        const cfg = {
            smtpHost: 'smtp.qq.com',
            smtpPort: '465',
            ...(notifyConfig ? notifyConfig.toObject() : {}),
            emailEnabled: notifyConfig ? notifyConfig.emailEnabled !== false : false,
        };
        const ownerId = String(cfg.ownerId || '').trim();
        const emailEnabled = Boolean(cfg.emailEnabled && cfg.smtpUser && cfg.smtpPass && cfg.toList);
        const wecomEnabled = isWecomEnabled(cfg);
        const wecomRecipients = getRecipients(cfg);
        const wecomConfigReason = !cfg.qywxEnabled
            ? 'disabled'
            : !getNotificationApiKey(cfg.qywxApiKey)
                ? 'api_key_missing'
                : !Object.values(wecomRecipients).some(Boolean)
                    ? 'recipient_missing'
                    : '';
        const appEnabled = Boolean(getNotificationApiKey(cfg.qywxApiKey));
        if (!appEnabled && !emailEnabled && !wecomEnabled) {
            logger.info('通知渠道未配置，跳过检查');
            return { skipped: true, reason: 'no_channel' };
        }

        // Fetch only fields that are safe to include in a reminder. Credentials,
        // contact details and arbitrary config never enter the notification path.
        // App 通知按资源所有者分别发送；邮件和企微仍只使用旧配置绑定的所有者。
        const resourceFilter = shouldScanAllResourceOwners(appEnabled, wecomEnabled) ? {} : { ownerId };
        const allResources = await ResourceConfig.find(resourceFilter)
            .select({
                ownerId: 1,
                'servers.name': 1,
                'servers.host': 1,
                'servers.expiresAt': 1,
                'servers.advanceNoticeDays': 1,
                'servers.registrar': 1,
                'servers.siteUrl': 1,
                'servers.type': 1,
                'servers.renewPeriod': 1,
                'domains.name': 1,
                'domains.host': 1,
                'domains.expiresAt': 1,
                'domains.advanceNoticeDays': 1,
                'domains.registrar': 1,
                'domains.siteUrl': 1,
                'domains.type': 1,
                'domains.renewPeriod': 1
            })
            .lean();
        const policy = appEnabled ? await getResourceReminder({ apiKey: cfg.qywxApiKey, maxAttempts: 1 })
            .then((response) => response.data).catch(() => null) : null;
        const defaultAdvanceDays = parseAdvanceDays(cfg.advanceDays, 7);
        const dueForReminder = (item) => !force && policy?.days?.length
            ? Boolean(item.expiresAt) && policy.days.includes(dayjs(item.expiresAt).diff(dayjs().startOf('day'), 'day'))
            : isDue(item.expiresAt, parseAdvanceDays(item.advanceNoticeDays, defaultAdvanceDays));
        const dueByOwner = new Map();
        allResources.forEach((resource) => {
            const resourceOwnerId = String(resource.ownerId || '').trim();
            if (!resourceOwnerId) return;
            const dueServers = (Array.isArray(resource.servers) ? resource.servers : [])
                .map(safeReminderItem)
                .filter(dueForReminder);
            const dueDomains = (Array.isArray(resource.domains) ? resource.domains : [])
                .map(safeReminderItem)
                .filter(dueForReminder);
            if (dueServers.length || dueDomains.length) {
                dueByOwner.set(resourceOwnerId, { servers: dueServers, domains: dueDomains });
            }
        });

        if (dueByOwner.size === 0) {
            logger.info('无需要提醒的资源');
            return { sent: false, servers: 0, domains: 0 };
        }

        const deliveryOwnerId = resolveReminderOwner(ownerId, [...dueByOwner.keys()]);
        const deliveryKey = createReminderDeliveryKey(force);

        const allDueServers = [...dueByOwner.values()].flatMap((group) => group.servers);
        const allDueDomains = [...dueByOwner.values()].flatMap((group) => group.domains);
        const result = {
            sent: false,
            servers: allDueServers.length,
            domains: allDueDomains.length,
            owners: dueByOwner.size,
            channels: {},
            ownerBinding: {
                configuredOwnerId: ownerId,
                deliveryOwnerId,
                autoMatched: Boolean(deliveryOwnerId && deliveryOwnerId !== ownerId),
            },
        };

        result.channels.wecom = {
            enabled: wecomEnabled && Boolean(deliveryOwnerId),
            status: wecomEnabled && deliveryOwnerId ? 'pending' : 'skipped',
            ...(wecomConfigReason ? { reason: wecomConfigReason } : {}),
            ...(!deliveryOwnerId && wecomEnabled ? { reason: 'owner_not_matched' } : {}),
        };

        if (appEnabled) {
            const ownerIds = [...dueByOwner.keys()];
            const users = await User.find({ _id: { $in: ownerIds } }).select('_id userId').lean();
            const appRecipients = new Map(users.map((user) => [String(user._id), String(user.userId || user._id)]));
            let sent = 0;
            let failed = 0;
            const deliveries = [];
            const push = { attempted: 0, sent: 0, deferred: 0, failed: 0, suppressed: 0 };

            for (const [resourceOwnerId, group] of dueByOwner.entries()) {
                const recipientId = appRecipients.get(resourceOwnerId) || resourceOwnerId;
                const includeWecom = wecomEnabled && resourceOwnerId === deliveryOwnerId;
                try {
                    const response = await sendAppNotification(
                        buildAppNotificationPayload({
                            recipientId,
                            ownerId: resourceOwnerId,
                            servers: group.servers,
                            domains: group.domains,
                            includeWecom,
                            cfg,
                            deliveryKey,
                        }),
                        { apiKey: cfg.qywxApiKey },
                    );
                    if (response.data?.managed && resourceOwnerId === deliveryOwnerId) {
                        result.channels.email = { status: response.data.channels.email, success: response.data.channels.email === 'accepted' };
                    }
                    const delivery = normalizeAppDeliveryResponse(recipientId, response.data);
                    deliveries.push(delivery);
                    sent += delivery.inboxAccepted ? 1 : 0;
                    result.sent = result.sent || delivery.inboxAccepted || Boolean(response.data?.delivered);
                    Object.keys(push).forEach((key) => { push[key] += delivery.push[key]; });
                    if (includeWecom) {
                        const wecomStatus = delivery.wecomStatus;
                        result.channels.wecom = {
                            success: wecomStatus === 'sent' || wecomStatus === 'deduplicated',
                            status: wecomStatus,
                        };
                    }
                } catch (error) {
                    failed += 1;
                    logger.error(`发送资源 App 通知失败 (owner=${resourceOwnerId}): ${error.message || error}`);
                    if (includeWecom && !policy?.managed) {
                        try {
                            const resp = await dispatchWecom(cfg, buildWecomText(group.servers, group.domains));
                            const ok = isWecomResponseOk(resp);
                            result.channels.wecom = { success: ok, error: ok ? undefined : (resp?.errmsg || '发送失败') };
                            if (ok) result.sent = true;
                        } catch (wecomError) {
                            result.channels.wecom = { success: false, error: wecomError.message || '发送失败' };
                        }
                    }
                }
            }
            result.channels.app = {
                success: sent > 0 && failed === 0,
                sent,
                failed,
                deliveries,
                notificationIds: deliveries.map((item) => item.notificationId).filter(Boolean),
                inboxAccepted: deliveries.filter((item) => item.inboxAccepted).length,
                systemDelivered: deliveries.some((item) => item.systemDelivered),
                push,
            };
        }

        const configuredOwnerDue = dueByOwner.get(deliveryOwnerId) || { servers: [], domains: [] };

        // 发送邮件通知
        if (emailEnabled && policy?.emailEnabled !== false && !policy?.managed && !result.channels.email && configuredOwnerDue.servers.length + configuredOwnerDue.domains.length > 0) {
            try {
                const transporter = buildTransport(cfg);
                const to = (cfg.toList || '')
                    .split(',')
                    .map((x) => x.trim())
                    .filter(Boolean);
                const notification = buildAppNotificationPayload({
                    recipientId: deliveryOwnerId,
                    ownerId: deliveryOwnerId,
                    servers: configuredOwnerDue.servers,
                    domains: configuredOwnerDue.domains,
                    includeWecom: false,
                    cfg,
                    deliveryKey,
                });

                await transporter.sendMail({
                    from: { name: 'MY 统一平台', address: cfg.smtpUser },
                    to: to.join(','),
                    ...renderNotificationEmail(notification, ['个人工作台', '服务器与域名到期']),
                });

                result.channels.email = { success: true };
                result.sent = true;
                logger.info(`邮件通知已发送，收件人: ${to.join(', ')}`);
            } catch (error) {
                logger.error('发送提醒邮件失败:', error);
                result.channels.email = { success: false, error: error.message || '发送失败' };
            }
        }

        logger.info(`到期检查任务完成: ${JSON.stringify(result)}`);
        return result;

    } catch (error) {
        logger.error('执行到期检查任务失败:', error);
        return { error: error.message };
    }
}

module.exports = {
    checkAndNotify,
    // Export pure render helpers for regression tests.
    safeReminderItem,
    buildWecomText,
    buildWecomPayload,
    isWecomEnabled,
    buildAppNotificationPayload,
    createReminderDeliveryKey,
    normalizeAppDeliveryResponse,
    resolveReminderOwner,
    shouldScanAllResourceOwners
};

