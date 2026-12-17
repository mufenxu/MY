import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useLatestRequest } from './useLatestRequest.js';
import { startAuthentication, startRegistration } from '@simplewebauthn/browser';
import {
  Activity,
  AlertTriangle,
  BellRing,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  CircleAlert,
  Clock3,
  Cloud,
  DatabaseBackup,
  Download,
  ExternalLink,
  FileClock,
  Fingerprint,
  Gauge,
  History,
  KeyRound,
  LoaderCircle,
  LockKeyhole,
  MessageSquareText,
  PackageCheck,
  Play,
  RefreshCw,
  Rocket,
  Save,
  ServerCog,
  Settings2,
  ShieldCheck,
  UserRoundCheck,
  XCircle,
} from 'lucide-react';
import { requestJson } from './api.js';
import {
  environmentLabel,
  releaseStateClass,
  releaseDuration,
  releaseIsActive,
  releaseStatusLabel,
  releaseTimingVerb,
  workflowNameLabel,
} from './release-presentation.js';
import { SegmentedTabs, SelectControl } from './UiControls.jsx';
import { EmptyState, StatusTag } from './Pearl.jsx';
import { ROLE_LABELS, formatBytes as formatBackupBytes, formatDateTime as formatSharedDateTime } from './shared.jsx';

const STATE_SHORT = {
  healthy: '在线',
  degraded: '异常',
  offline: '离线',
  unmonitored: '未监测',
};
const INCIDENT_LABELS = { open: '待处理', acknowledged: '已确认', resolved: '已恢复' };
const RELEASE_TONE ={ success: 'ok', failure: 'danger', queued: 'info', running: 'info', unknown: 'neutral' };
const SERVICE_BINDINGS = [
  { id: 'core', label: 'Core 业务账号', short: 'Core' },
  { id: 'exam', label: '考试业务账号', short: '考试' },
  { id: 'campus', label: '校园业务账号', short: '校园' },
];
const BACKUP_STORAGE_PROVIDERS = [
  { value: 'r2', label: 'Cloudflare R2' },
  { value: 'aws-s3', label: 'AWS S3' },
  { value: 'minio', label: 'MinIO' },
  { value: 'b2', label: 'Backblaze B2' },
];
const EMPTY_BACKUP_STORAGE = {
  enabled: false,
  provider: 'r2',
  accountId: '',
  endpoint: '',
  region: 'auto',
  bucket: '',
  prefix: 'my-platform/backups',
  forcePathStyle: false,
  localRetentionDays: 14,
  remoteRetentionDays: 14,
};
const ACTION_LABELS = {
  'auth.login': '管理员登录',
  'auth.logout': '退出登录',
  'auth.reauthenticate': '确认操作身份',
  'security.other_sessions_revoked': '退出其他设备',
  'security.account_recovery_issued': '签发账号恢复凭据',
  'security.account_recovered': '完成账号恢复',
  'security.account_created': '创建管理员',
  'security.account_updated': '更新管理员',
  'security.password_changed': '修改登录密码',
  'security.totp_enrollment_started': '开始绑定动态验证',
  'security.totp_enabled': '启用动态验证',
  'security.totp_disabled': '停用动态验证',
  'security.recovery_codes_regenerated': '重置恢复码',
  'security.passkey_enrollment_started': '开始注册 Passkey',
  'security.passkey_registered': '注册 Passkey',
  'security.passkey_deleted': '删除 Passkey',
  'incident.opened': '产生事件',
  'incident.resolved': '事件恢复',
  'incident.acknowledge': '确认事件',
  'incident.mute': '静默事件',
  'incident.assign': '指派事件',
  'incident.note': '添加备注',
  'incident.runbook_step': '更新处置步骤',
  'incident.postmortem': '保存事故复盘',
  'backup.started': '启动备份',
  'backup.restore': '恢复备份',
  'backup.deleted': '删除备份',
  'backup.uploaded': '上传备份',
  'backup.downloaded': '下载备份',
  'backup.backup_succeeded': '备份完成',
  'backup.backup_failed': '备份失败',
  'backup.restore_succeeded': '恢复完成',
  'backup.restore_failed': '恢复失败',
  'notification.opened': '发送告警通知',
  'notification.resolved': '发送恢复通知',
  'release.build': '触发构建',
  'release.build_succeeded': '镜像构建成功',
  'release.build_failed': '镜像构建失败',
  'release.build_cancelled': '镜像构建取消',
  'diagnostics.run': '运行诊断',
  'security.session_revoked': '撤销会话',
  'operations.settings_updated': '更新运维设置',
  'gateway.proxy_error': '网关请求异常',
};
const CHART_COLORS = ['#2877f7', '#11ad78', '#ff8a00', '#8a45ef', '#d75467', '#13bad6'];
const RELEASE_HISTORY_COLLAPSED_LIMIT = 5;
const formatDateTime = (value) => formatSharedDateTime(value, { fallback: '--', withSeconds: true });

function formatRelative(value, nowValue = Date.now()) {
  const milliseconds = Number(nowValue) - Date.parse(value || '');
  if (!Number.isFinite(milliseconds)) return '--';
  const minutes = Math.max(0, Math.round(milliseconds / 60000));
  if (minutes < 1) return '刚刚';
  if (minutes < 60) return `${minutes} 分钟前`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} 小时前`;
  return `${Math.round(hours / 24)} 天前`;
}

function shortValue(value, length = 12) {
  const text = String(value || '');
  return text ? text.slice(0, length) : '--';
}

function roleAtLeast(role, required) {
  return ({ viewer: 1, operator: 2, super_admin: 3 }[role] || 0) >= ({ viewer: 1, operator: 2, super_admin: 3 }[required] || 0);
}

function serviceShortLabel(service) {
  return SERVICE_BINDINGS.find((item) => item.id === service)?.short || service;
}

function Feedback({ error, message }) {
  if (!error && !message) return null;
  return (
    <div className={`alert ${error ? 'is-error' : 'is-ok'}`} role={error ? 'alert' : 'status'}>
      {error ? <CircleAlert size={15} /> : <CheckCircle2 size={15} />}
      <span>{error || message}</span>
    </div>
  );
}

function LoadingBlock({ label = '正在加载' }) {
  return <div className="loading-inline"><LoaderCircle className="spin" size={17} /> {label}</div>;
}

function StatePill({ value }) {
  if (!value) return <span className="tag">--</span>;
  return <StatusTag state={value} label={STATE_SHORT[value] || value} />;
}

function SeverityPill({ value }) {
  const tone = value === 'critical' ? 'danger' : value === 'warning' ? 'warn' : 'info';
  return <span className={`tag tone-${tone}`}>{value === 'critical' ? '严重' : value === 'warning' ? '警告' : '提示'}</span>;
}

function MonitoringChart({ groups }) {
  const entries = Object.entries(groups).filter(([, samples]) => samples.length).slice(0, 6);
  if (!entries.length) return <EmptyState title="当前时间范围暂无历史样本" detail="等待服务端继续采集" />;
  const allSamples = entries.flatMap(([, samples]) => samples);
  const timestamps = allSamples.map((sample) => Date.parse(sample.recordedAt)).filter(Number.isFinite);
  const latencies = allSamples.map((sample) => sample.latencyMs).filter(Number.isFinite);
  const start = Math.min(...timestamps);
  const end = Math.max(...timestamps, start + 1);
  const maximum = Math.max(...latencies, 1);
  const minimumPositive = Math.min(...latencies.filter((value) => value > 0), maximum);
  const useLogScale = maximum / Math.max(minimumPositive, 1) >= 10;
  const scaleLatency = (value) => useLogScale ? Math.log10(value + 1) : value;
  const scaledMaximum = scaleLatency(maximum);
  const width = 880;
  const height = 250;
  const x = (value) => 42 + ((Date.parse(value) - start) / (end - start)) * 806;
  const y = (value) => 212 - (scaleLatency(Math.min(value, maximum)) / scaledMaximum) * 164;

  return (
    <div className="chart-frame">
      <svg viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none" role="img" aria-label="服务响应时间历史趋势">
        {[48, 102, 157, 212].map((position) => <line key={position} x1="40" x2="850" y1={position} y2={position} />)}
        {entries.map(([serviceId, samples], index) => {
          const points = samples
            .filter((sample) => Number.isFinite(sample.latencyMs))
            .map((sample) => `${x(sample.recordedAt)},${y(sample.latencyMs)}`)
            .join(' ');
          return points ? <polyline key={serviceId} points={points} style={{ stroke: CHART_COLORS[index] }} /> : null;
        })}
      </svg>
      <div className="chart-legend">
        {entries.map(([serviceId], index) => <span key={serviceId}><i style={{ background: CHART_COLORS[index] }} />{serviceId}</span>)}
      </div>
    </div>
  );
}

function TrendMonitoringPanel({ services }) {
  const [hours, setHours] = useState(24);
  const [selected, setSelected] = useState('all');
  const [samples, setSamples] = useState([]);
  const { loading, error, runRequest } = useLatestRequest();

  const load = useCallback(async () => {
    await runRequest(async (signal) => {
      const query = new URLSearchParams({ hours: String(hours), limit: '3000' });
      if (selected !== 'all') query.set('serviceId', selected);
      return requestJson(`/api/operations/history?${query}`, { signal });
    }, (result) => setSamples(result.samples || []));
  }, [hours, selected, runRequest]);

  useEffect(() => {
    load();
  }, [load]);

  const groups = useMemo(() => samples.reduce((result, sample) => {
    const id = sample.serviceId || selected;
    if (!result[id]) result[id] = [];
    result[id].push(sample);
    return result;
  }, {}), [samples, selected]);
  const summaries = Object.entries(groups).map(([serviceId, values]) => {
    const monitored = values.filter((sample) => !sample.maintenance && sample.state !== 'unmonitored');
    const healthy = monitored.filter((sample) => sample.state === 'healthy').length;
    const sortedLatency = monitored.map((sample) => sample.latencyMs).filter(Number.isFinite).sort((a, b) => a - b);
    return {
      serviceId,
      samples: values.length,
      availability: monitored.length ? (healthy / monitored.length) * 100 : null,
      p95: sortedLatency.length ? sortedLatency[Math.max(0, Math.ceil(sortedLatency.length * 0.95) - 1)] : null,
      latest: values.at(-1),
    };
  });
  const averageAvailability = summaries.filter((item) => item.availability !== null);
  const availability = averageAvailability.length
    ? averageAvailability.reduce((sum, item) => sum + item.availability, 0) / averageAvailability.length
    : null;
  const p95Values = summaries.map((item) => item.p95).filter(Number.isFinite);

  return (
    <div className="view-stack">
      <div className="toolbar">
        <div className="segmented" aria-label="时间范围">
          {[1, 24, 168, 720].map((value) => <button key={value} className={hours === value ? 'active' : ''} type="button" onClick={() => setHours(value)}>{value === 1 ? '1 小时' : value === 24 ? '24 小时' : value === 168 ? '7 天' : '30 天'}</button>)}
        </div>
        <div className="toolbar-label">
          <span>服务</span>
          <SelectControl
            ariaLabel="筛选监控服务"
            value={selected}
            onChange={setSelected}
            options={[
              { value: 'all', label: '全部服务' },
              ...services.filter((service) => service.healthPath).map((service) => ({ value: service.id, label: service.shortName || service.name })),
            ]}
          />
        </div>
        <div className="toolbar-end">
          <button className="btn btn-secondary btn-sm" type="button" onClick={load} disabled={loading}><RefreshCw className={loading ? 'spin' : ''} size={15} />刷新</button>
        </div>
      </div>
      <Feedback error={error} />
      <div className="stat-strip">
        <div className="stat-card"><span className="stat-icon tone-info"><Activity size={17} /></span><div><span className="panel-meta">平均可用率</span><strong className="stat-figure">{availability === null ? '--' : `${availability.toFixed(2)}%`}</strong><small className="panel-meta">排除维护窗口</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-violet"><Gauge size={17} /></span><div><span className="panel-meta">最高 P95</span><strong className="stat-figure">{p95Values.length ? `${Math.max(...p95Values)} ms` : '--'}</strong><small className="panel-meta">健康检查响应</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-ok"><History size={17} /></span><div><span className="panel-meta">历史样本</span><strong className="stat-figure">{samples.length}</strong><small className="panel-meta">{hours === 720 ? '最近 30 天' : `最近 ${hours} 小时`}</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-info"><ServerCog size={17} /></span><div><span className="panel-meta">监测服务</span><strong className="stat-figure">{summaries.length}</strong><small className="panel-meta">服务端持续采集</small></div></div>
      </div>
      <section className="panel">
        <div className="panel-head">
          <div className="panel-title"><Gauge size={15} />性能趋势</div>
          <span className="panel-meta">真实响应时间序列</span>
        </div>
        <div className="panel-body">
          {loading && samples.length === 0 ? <LoadingBlock label="正在读取历史样本" /> : <MonitoringChart groups={groups} />}
        </div>
      </section>
      <section className="panel panel-flush">
        <div className="panel-head">
          <div className="panel-title"><ServerCog size={15} />服务响应明细</div>
          <span className="panel-meta">{summaries.length} 个服务</span>
        </div>
        <div className="data-list">
          <div className="data-head col-monitor"><span>服务</span><span>当前</span><span>可用率</span><span>P95</span><span>样本</span><span>最近采集</span></div>
          {summaries.map((item) => (
            <div className="data-row col-monitor" key={item.serviceId}>
              <span className="cell-stack"><strong>{services.find((service) => service.id === item.serviceId)?.shortName || item.serviceId}</strong></span>
              <StatePill value={item.latest?.state} />
              <span className="cell-num">{item.availability === null ? '--' : `${item.availability.toFixed(2)}%`}</span>
              <span className="cell-num">{Number.isFinite(item.p95) ? `${item.p95} ms` : '--'}</span>
              <span className="cell-num">{item.samples}</span>
              <span className="panel-meta">{formatRelative(item.latest?.recordedAt)}</span>
            </div>
          ))}
          {summaries.length === 0 && !loading && <div className="data-list-empty"><EmptyState title="暂无监控样本" detail="检查服务健康检查地址是否已接入" /></div>}
        </div>
      </section>
    </div>
  );
}

export function MonitoringView({ services }) {
  return (
    <section className="page-view" aria-label="运行趋势">
      <TrendMonitoringPanel services={services} />
    </section>
  );
}

export function IncidentsView({ session, targetEntityId = '', onNavigate }) {
  const [filter, setFilter] = useState(targetEntityId ? 'all' : 'active');
  const [incidents, setIncidents] = useState([]);
  const [selectedId, setSelectedId] = useState(null);
  const [note, setNote] = useState('');
  const [loading, setLoading] = useState(true);
  const [acting, setActing] = useState('');
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const canOperate = roleAtLeast(session.user?.role, 'operator');

  const locatedIncidentRef = useRef('');
  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const status = filter === 'active' ? 'open,acknowledged' : filter === 'resolved' ? 'resolved' : '';
      const query = status ? `?status=${encodeURIComponent(status)}&limit=200` : '?limit=200';
      const data = await requestJson(`/api/incidents${query}`);
      setIncidents(data.incidents || []);
      setSelectedId((current) => {
        // 深链目标只在首次到达时选中一次；之后用户选了别的事件，刷新列表不能再跳回去。
        if (targetEntityId && locatedIncidentRef.current !== targetEntityId
          && (data.incidents || []).some((item) => item.id === targetEntityId)) {
          locatedIncidentRef.current = targetEntityId;
          return targetEntityId;
        }
        return (data.incidents || []).some((item) => item.id === current) ? current : data.incidents?.[0]?.id || null;
      });
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setLoading(false);
    }
  }, [filter, targetEntityId]);

  useEffect(() => { load(); }, [load]);
  useEffect(() => {
    if (!targetEntityId) return;
    setFilter('all');
    setSelectedId(targetEntityId);
  }, [targetEntityId]);
  const selected = incidents.find((incident) => incident.id === selectedId) || null;

  async function act(action, extra = {}) {
    if (!selected) return;
    setActing(action);
    setError('');
    setMessage('');
    try {
      await requestJson(`/api/incidents/${encodeURIComponent(selected.id)}/actions`, {
        method: 'POST',
        body: JSON.stringify({ action, note, ...extra }),
      });
      setNote('');
      setMessage(action === 'acknowledge' ? '事件已确认'
        : action === 'resolve' ? '事件已关闭'
          : action === 'mute' ? '事件已静默'
            : '事件已更新');
      await load();
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setActing('');
    }
  }

  return (
    <section className="page-view view-stack" aria-label="告警事件">
      <div className="toolbar">
        <div className="segmented" aria-label="事件筛选">
          {[['active', '待处理'], ['resolved', '已恢复'], ['all', '全部']].map(([value, label]) => <button key={value} className={filter === value ? 'active' : ''} type="button" onClick={() => setFilter(value)}>{label}</button>)}
        </div>
        <div className="toolbar-end">
          <button className="btn btn-secondary btn-sm" type="button" onClick={load} disabled={loading}><RefreshCw className={loading ? 'spin' : ''} size={15} />刷新</button>
        </div>
      </div>
      <Feedback error={error} message={message} />
      <div className="stat-strip">
        <div className="stat-card"><span className="stat-icon tone-info"><BellRing size={17} /></span><div><span className="panel-meta">当前列表</span><strong className="stat-figure">{incidents.length}</strong><small className="panel-meta">符合筛选条件</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-warn"><AlertTriangle size={17} /></span><div><span className="panel-meta">严重事件</span><strong className="stat-figure">{incidents.filter((item) => item.severity === 'critical').length}</strong><small className="panel-meta">优先处理</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-violet"><UserRoundCheck size={17} /></span><div><span className="panel-meta">已确认</span><strong className="stat-figure">{incidents.filter((item) => item.status === 'acknowledged').length}</strong><small className="panel-meta">正在跟进</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-ok"><CheckCircle2 size={17} /></span><div><span className="panel-meta">已恢复</span><strong className="stat-figure">{incidents.filter((item) => item.status === 'resolved').length}</strong><small className="panel-meta">自动或手动关闭</small></div></div>
      </div>
      <div className="split">
        <section className="panel panel-flush">
          <div className="panel-head">
            <div className="panel-title"><BellRing size={15} />事件列表</div>
            <span className="panel-meta">{incidents.length} 条记录</span>
          </div>
          {loading && incidents.length === 0 ? <LoadingBlock label="正在读取事件" /> : incidents.length ? (
            <div className="incident-list">
              {incidents.map((incident) => (
                <button
                  type="button"
                  className={`incident-item ${selectedId === incident.id ? 'is-selected' : ''}`}
                  data-entity-id={incident.id}
                  key={incident.id}
                  onClick={() => {
                    // 备注属于当前事件：切到别的事件时清空，避免给 A 写的备注提交到 B 上。
                    if (incident.id !== selectedId) setNote('');
                    setSelectedId(incident.id);
                  }}
                >
                  <span className={`sev is-${incident.severity}`}><CircleAlert size={14} /></span>
                  <span className="incident-copy"><strong>{incident.title}</strong><small>{incident.description}</small></span>
                  <span className="incident-meta"><SeverityPill value={incident.severity} /><small>{formatRelative(incident.lastSeenAt)}</small></span>
                  <ChevronRight size={14} />
                </button>
              ))}
            </div>
          ) : <EmptyState title="当前没有事件" detail="所有服务状态都在预期范围内" />}
        </section>
        <aside className="panel split-side">
          {selected ? (
            <>
              <div className="detail-head">
                <div>
                  <span className="detail-eyebrow">{selected.serviceId || selected.source || 'incident'}</span>
                  <h3>{selected.title}</h3>
                </div>
                <SeverityPill value={selected.severity} />
              </div>
              <div className="detail-body">
                <p className="detail-desc">{selected.description}</p>
                <dl className="detail-grid">
                  <div><dt>状态</dt><dd>{INCIDENT_LABELS[selected.status] || selected.status}</dd></div>
                  <div><dt>严重度</dt><dd>{selected.severity === 'critical' ? '严重' : selected.severity === 'warning' ? '警告' : '提示'}</dd></div>
                  <div><dt>首次发生</dt><dd>{formatDateTime(selected.firstSeenAt)}</dd></div>
                  <div><dt>最近观测</dt><dd>{formatDateTime(selected.lastSeenAt)}</dd></div>
                </dl>
                {onNavigate && (
                  <div className="detail-section">
                    <span className="detail-section-title">关联工具</span>
                    <div className="inline-actions">
                      <button className="btn btn-secondary btn-sm" type="button" onClick={() => onNavigate('diagnostics', { entity: selected.serviceId || null })}><Play size={14} />运行诊断</button>
                      <button className="btn btn-secondary btn-sm" type="button" onClick={() => onNavigate('releases')}><Rocket size={14} />检查发布</button>
                      <button className="btn btn-secondary btn-sm" type="button" onClick={() => onNavigate('configuration')}><Settings2 size={14} />检查配置</button>
                    </div>
                  </div>
                )}
                {(selected.timeline || []).length > 0 && (
                  <div className="detail-section">
                    <span className="detail-section-title">处理时间线</span>
                    <div className="timeline">
                      {(selected.timeline || []).slice(-8).reverse().map((event, index) => (
                        <div className="timeline-row" key={`${event.at}-${index}`}>
                          <span><strong>{event.message}</strong><small>{event.actor} · {formatDateTime(event.at)}</small></span>
                        </div>
                      ))}
                    </div>
                  </div>
                )}
                {canOperate && selected.status !== 'resolved' && (
                  <div className="detail-section">
                    <span className="detail-section-title">处置</span>
                    <label className="field">
                      <span className="field-label">处理备注</span>
                      <textarea value={note} onChange={(event) => setNote(event.target.value)} maxLength={500} placeholder="记录判断和处理结果" rows={3} />
                    </label>
                    <div className="inline-actions">
                      <button className="btn btn-secondary btn-sm" type="button" onClick={() => act('note')} disabled={Boolean(acting) || !note.trim()}><MessageSquareText size={14} />记录备注</button>
                      {selected.status === 'open' && <button className="btn btn-secondary btn-sm" type="button" onClick={() => act('acknowledge')} disabled={Boolean(acting)}><Check size={14} />确认</button>}
                      <button className="btn btn-secondary btn-sm" type="button" onClick={() => act('mute', { muteMinutes: 60 })} disabled={Boolean(acting)}><Clock3 size={14} />静默 1 小时</button>
                      <button className="btn btn-primary btn-sm" type="button" onClick={() => act('resolve')} disabled={Boolean(acting)}>{acting === 'resolve' ? <LoaderCircle className="spin" size={14} /> : <CheckCircle2 size={14} />}关闭事件</button>
                    </div>
                  </div>
                )}
              </div>
            </>
          ) : <EmptyState title="选择一个事件查看详情" detail="左侧列表按最近观测排序" />}
        </aside>
      </div>
    </section>
  );
}


export function ReleasesView({ session, targetEntityId = '' }) {
  const [data, setData] = useState(null);
  const { loading, error, setError, runRequest } = useLatestRequest();
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState('');
  const [clockNow, setClockNow] = useState(Date.now());
  const [historyExpanded, setHistoryExpanded] = useState(false);
  const [targets, setTargets] = useState(['platform']);
  const [credentials, setCredentials] = useState({ password: '', totp: '' });

  const load = useCallback(async () => {
    await runRequest((signal) => requestJson('/api/releases', { signal }), setData);
  }, [runRequest]);
  useEffect(() => { load(); }, [load]);
  // 同上：深链只定位一次，之后的轮询刷新不再收起用户展开的历史、也不再抢滚动位置。
  const locatedReleaseRef = useRef('');
  useEffect(() => {
    if (!targetEntityId || !data) return undefined;
    if (locatedReleaseRef.current === targetEntityId) return undefined;
    locatedReleaseRef.current = targetEntityId;
    const buildIndex = (data.builds || []).findIndex((build) => build.id === targetEntityId);
    if (buildIndex >= 0) {
      setHistoryExpanded(buildIndex >= RELEASE_HISTORY_COLLAPSED_LIMIT);
    }
    const frame = window.requestAnimationFrame(() => window.requestAnimationFrame(() => {
      const target = [...document.querySelectorAll('[data-release-entity-id]')]
        .find((element) => element.dataset.releaseEntityId === targetEntityId);
      target?.scrollIntoView({ block: 'center' });
    }));
    return () => window.cancelAnimationFrame(frame);
  }, [data, targetEntityId]);
  const hasActiveOperations = Boolean(data?.metrics?.activeOperations)
    || (data?.runs || []).some((run) => releaseIsActive(run.conclusion || run.status));
  useEffect(() => {
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible') load();
    }, hasActiveOperations ? 10000 : 60000);
    return () => window.clearInterval(timer);
  }, [hasActiveOperations, load]);
  useEffect(() => {
    if (!hasActiveOperations) return undefined;
    const tick = () => {
      if (document.visibilityState === 'visible') setClockNow(Date.now());
    };
    tick();
    const timer = window.setInterval(tick, 1000);
    document.addEventListener('visibilitychange', tick);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', tick);
    };
  }, [hasActiveOperations]);

  function toggleTarget(target) {
    setTargets((current) => current.includes(target) ? current.filter((value) => value !== target) : [...current, target]);
  }

  async function triggerBuild() {
    setSubmitting(true);
    setError('');
    setMessage('');
    try {
      await requestJson('/api/releases/build', {
        method: 'POST',
        body: JSON.stringify({ targets, ...credentials }),
      });
      setCredentials({ password: '', totp: '' });
      setMessage('构建任务已提交到 GitHub Actions');
      await load();
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setSubmitting(false);
    }
  }

  if (loading && !data) return <section className="page-view view-stack"><LoadingBlock label="正在读取发布状态" /></section>;
  const capabilities = data?.capabilities || {};
  const metrics = data?.metrics || {};
  const successRate = metrics.completedBuilds ? Math.round((metrics.successfulBuilds / metrics.completedBuilds) * 100) : null;
  const buildRows = data?.builds || [];
  const visibleBuildRows = historyExpanded ? buildRows : buildRows.slice(0, RELEASE_HISTORY_COLLAPSED_LIMIT);
  const hiddenHistoryCount = Math.max(0, buildRows.length - RELEASE_HISTORY_COLLAPSED_LIMIT);
  const mode = capabilities.canBuild ? '可构建' : '只读';
  return (
    <section className="page-view" aria-label="发布中心">
      <div className="view-stack">
        <div className="toolbar">
          <span className="toolbar-label">
            <span className={`status-dot ${capabilities.githubConfigured ? 'is-ok' : ''}`} aria-hidden="true" />
            {capabilities.githubConfigured ? 'GitHub 已连接' : 'GitHub 未配置'}
          </span>
          <span className="toolbar-hint"><Cloud size={13} aria-hidden="true" />{environmentLabel(data?.environment)}</span>
          <div className="toolbar-end">
            <button className="btn btn-secondary btn-sm" type="button" onClick={load} disabled={loading}>
              <RefreshCw className={loading ? 'spin' : ''} size={15} />刷新状态
            </button>
          </div>
        </div>
        <Feedback error={error || capabilities.issue} message={message} />

        <div className="stat-strip">
          <article className="stat-card">
            <span className="stat-icon tone-info"><Rocket size={17} /></span>
            <div>
              <span className="stat-label">平台版本</span>
              <strong className="stat-figure stat-figure-sm">{data?.revision?.slice(0, 12) || '--'}</strong>
              <small className="stat-foot">{data?.imageBuiltAt ? `镜像构建 ${formatDateTime(data.imageBuiltAt)}` : '等待镜像版本标识'}</small>
            </div>
          </article>
          <article className="stat-card">
            <span className="stat-icon tone-violet"><PackageCheck size={17} /></span>
            <div>
              <span className="stat-label">镜像目标</span>
              <strong className="stat-figure">{metrics.configuredComponents || 0}/{data?.components?.length || 0}</strong>
              <small className="stat-foot">已配置构建镜像</small>
            </div>
          </article>
          <article className="stat-card">
            <span className="stat-icon tone-ok"><History size={17} /></span>
            <div>
              <span className="stat-label">完成构建</span>
              <strong className="stat-figure">{metrics.completedBuilds || 0}</strong>
              <small className="stat-foot">{metrics.latestRevision ? `最新 ${shortValue(metrics.latestRevision)}` : '暂无成功构建'}</small>
            </div>
          </article>
          <article className="stat-card">
            <span className="stat-icon tone-warn"><ShieldCheck size={17} /></span>
            <div>
              <span className="stat-label">操作模式</span>
              <strong className="stat-figure">{mode}</strong>
              <small className="stat-foot">{successRate === null ? '暂无持久化构建结果' : `最近构建成功率 ${successRate}%`}</small>
            </div>
          </article>
        </div>

        <section className="panel panel-flush" aria-label="组件镜像与最新产物">
          <div className="panel-head">
            <div className="panel-title"><PackageCheck size={15} aria-hidden="true" />组件镜像与最新产物</div>
            <span className="panel-meta">构建目标 · {data?.components?.length || 0} 个组件</span>
          </div>
          <div className="data-list">
            <div className="data-head col-component" aria-hidden="true">
              <span>组件</span><span>配置镜像</span><span>最新不可变产物</span><span>构建时间</span><span>状态</span>
            </div>
            {(data?.components || []).map((component) => {
              const latestBuild = buildRows.find((build) => build.status === 'succeeded'
                && build.artifacts?.some((artifact) => artifact.component === component.id));
              const artifact = latestBuild?.artifacts?.find((item) => item.component === component.id);
              return (
                <div className="data-row col-component" key={component.id}>
                  <span className="cell-stack"><strong>{component.id}</strong><small>ACR 构建目标</small></span>
                  <span className="cell-stack">
                    <strong title={component.image || ''}>{component.image || '未配置'}</strong>
                    <small>{component.configured ? '环境配置已声明' : '环境配置缺失'}</small>
                  </span>
                  <span className="cell-stack">
                    <strong title={artifact?.reference || ''}>{artifact?.reference || '暂无产物'}</strong>
                    <small>{artifact?.digest ? shortValue(artifact.digest, 24) : '等待构建回调'}</small>
                  </span>
                  <span className="panel-meta">{formatDateTime(latestBuild?.completedAt || latestBuild?.updatedAt)}</span>
                  <span className={`tag tone-${component.configured ? 'ok' : 'neutral'}`}>{component.configured ? '已配置' : '未配置'}</span>
                </div>
              );
            })}
            {(data?.components || []).length === 0 && <div className="data-list-empty"><span>暂无构建目标</span></div>}
          </div>
        </section>

        <section className="panel" aria-label="构建与产物">
          <div className="panel-head">
            <div className="panel-title"><History size={15} aria-hidden="true" />构建与产物</div>
            <span className="panel-meta">{buildRows.length} 条构建记录</span>
          </div>
          <div className="panel-body panel-body-flush">
            {buildRows.length ? (
              <div className="data-list">
                <div className="data-head col-build" aria-hidden="true">
                  <span /><span>版本 / 任务</span><span>执行人</span><span>执行时间</span><span>耗时 / 同步</span><span>状态</span><span>操作</span>
                </div>
                {visibleBuildRows.map((build) => (
                  <div className={`data-row col-build ${targetEntityId === build.id ? 'is-targeted' : ''}`} data-release-entity-id={build.id} key={build.id}>
                    <span className={`status-dot state-${releaseStateClass(build.status)}`} aria-hidden="true" />
                    <span className="cell-stack">
                      <strong>{shortValue(build.revision || build.id)}</strong>
                      <small>{build.observedOnly ? `GitHub 观察 · ${workflowNameLabel(build.name || build.workflow)}` : build.targets?.length ? build.targets.join('、') : workflowNameLabel(build.name || build.workflow)}</small>
                    </span>
                    <span className="cell-stack"><strong>{build.requestedBy || build.workflowRun?.actor || '--'}</strong><small>构建发起人</small></span>
                    <span className="cell-stack">
                      <strong>{formatDateTime(releaseIsActive(build.status) ? build.startedAt || build.createdAt : build.completedAt || build.updatedAt || build.createdAt)}</strong>
                      <small>{releaseIsActive(build.status) ? '开始时间' : '完成时间'}</small>
                    </span>
                    <span className="cell-stack">
                      <strong>{releaseIsActive(build.status) ? `${releaseTimingVerb(build.status)} ${releaseDuration(build.startedAt || build.createdAt, null, clockNow)}` : releaseDuration(build.startedAt || build.createdAt, build.completedAt || build.updatedAt)}</strong>
                      <small>{releaseIsActive(build.status) ? `同步 ${releaseDuration(data?.refreshedAt || build.updatedAt, null, clockNow)}前` : '总耗时'}</small>
                    </span>
                    <span className={`tag tone-${RELEASE_TONE[releaseStateClass(build.status)]}`}>{releaseStatusLabel(build.status)}</span>
                    <span className="row-actions">
                      {build.workflowRun?.url && <a className="icon-action" href={build.workflowRun.url} target="_blank" rel="noreferrer" aria-label="打开 GitHub 运行记录" title="打开 GitHub 运行记录"><ExternalLink size={15} /></a>}
                      {build.observedOnly && <span className="code-chip">未同步</span>}
                      {!build.observedOnly && build.status === 'succeeded' && !build.artifacts?.length && <span className="code-chip" title="缺少镜像 digest，等待 GitHub 回调或产物恢复">产物未同步</span>}
                    </span>
                  </div>
                ))}
              </div>
            ) : <div className="data-list-empty"><span>暂无构建记录</span></div>}
            {hiddenHistoryCount > 0 && (
              <div className="table-foot">
                <button className="btn btn-text" type="button" onClick={() => setHistoryExpanded((current) => !current)}>
                  {historyExpanded ? <ChevronUp size={15} /> : <ChevronDown size={15} />}
                  {historyExpanded ? '收起历史记录' : `展开 ${hiddenHistoryCount} 条历史记录`}
                </button>
                <span className="panel-meta">显示 {historyExpanded ? buildRows.length : Math.min(RELEASE_HISTORY_COLLAPSED_LIMIT, buildRows.length)} / {buildRows.length}</span>
              </div>
            )}
          </div>
        </section>

        {roleAtLeast(session.user?.role, 'super_admin') && (
          <section className="panel" aria-label="重新构建生产镜像">
            <div className="panel-head">
              <div className="panel-title"><LockKeyhole size={15} aria-hidden="true" />重新构建生产镜像</div>
              <span className="panel-meta">受保护操作</span>
            </div>
            <div className="panel-body">
              {!capabilities.canBuild && (
                <div className="alert is-error"><CircleAlert size={15} /><span>{capabilities.reasons?.build?.join('；') || '构建操作不可用'}</span></div>
              )}
              <div className="scope-grid">
                {(data?.components || []).map((component) => (
                  <label className="scope-option" key={component.id}>
                    <input type="checkbox" checked={targets.includes(component.id)} onChange={() => toggleTarget(component.id)} />
                    <span className="cell-stack"><strong>{component.id}</strong><small>生产镜像目标</small></span>
                  </label>
                ))}
              </div>
              <div className="reauth-row">
                <label className="config-field"><span>管理员密码</span><input type="password" autoComplete="current-password" value={credentials.password} onChange={(event) => setCredentials({ ...credentials, password: event.target.value })} /></label>
                {session.user?.totpEnabled && <label className="config-field"><span>动态验证码</span><input inputMode="numeric" maxLength={6} value={credentials.totp} onChange={(event) => setCredentials({ ...credentials, totp: event.target.value.replace(/\D/g, '') })} /></label>}
                <button className="btn btn-primary" type="button" disabled={!capabilities.canBuild || !targets.length || !credentials.password || (session.user?.totpEnabled && credentials.totp.length !== 6) || submitting} onClick={triggerBuild}>
                  {submitting ? <LoaderCircle className="spin" size={15} /> : <Rocket size={15} />}触发构建
                </button>
              </div>
            </div>
          </section>
        )}
      </div>
    </section>
  );
}

export function SecurityAuditView({ session, onLogout }) {
  const [tab, setTab] = useState('audit');
  const [events, setEvents] = useState([]);
  const [sessionData, setSessionData] = useState(null);
  const [passkeys, setPasskeys] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [credentials, setCredentials] = useState({ password: '', totp: '' });
  const [enrollment, setEnrollment] = useState(null);
  const [enrollmentCode, setEnrollmentCode] = useState('');
  const [recoveryCodes, setRecoveryCodes] = useState([]);
  const [passkeyName, setPasskeyName] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [reauthenticatedUntil, setReauthenticatedUntil] = useState(0);
  const [accounts, setAccounts] = useState([]);
  const [editingAccount, setEditingAccount] = useState(null);
  const [accountDraft, setAccountDraft] = useState({ username: '', role: 'viewer', active: true, newPassword: '', serviceBindings: {} });
  const [recoveryGrant, setRecoveryGrant] = useState(null);
  const canManageAccounts = roleAtLeast(session.user?.role, 'super_admin');

  useEffect(() => {
    if (!reauthenticatedUntil) return undefined;
    const timer = window.setTimeout(() => setReauthenticatedUntil(0), Math.max(0, reauthenticatedUntil - Date.now()));
    return () => window.clearTimeout(timer);
  }, [reauthenticatedUntil]);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const [auditResult, sessionsResult, passkeyResult, accountResult] = await Promise.all([
        requestJson('/api/audit?limit=200'),
        requestJson('/api/security/sessions'),
        requestJson('/api/security/passkeys'),
        canManageAccounts ? requestJson('/api/security/accounts') : Promise.resolve({ accounts: [] }),
      ]);
      setEvents(auditResult.events || []);
      setSessionData(sessionsResult);
      setPasskeys(passkeyResult.passkeys || []);
      setAccounts(accountResult.accounts || []);
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setLoading(false);
    }
  }, [canManageAccounts]);
  useEffect(() => { load(); }, [load]);

  async function revoke(nonce) {
    await runSensitive(async () => {
      const result = await requestJson(`/api/security/sessions/${encodeURIComponent(nonce)}`, { method: 'DELETE', body: sensitiveBody() });
      if (result.current) {
        onLogout();
        return false;
      }
      setMessage('会话已撤销');
    });
  }

  function sensitiveBody(extra = {}) {
    return JSON.stringify({ ...extra, password: credentials.password, totp: credentials.totp });
  }

  async function runSensitive(action) {
    setSubmitting(true);
    setError('');
    setMessage('');
    try {
      const shouldReload = await action();
      setCredentials({ password: '', totp: '' });
      if (shouldReload !== false) await load();
    } catch (requestError) {
      if (requestError.code === 'REAUTHENTICATION_FAILED') {
        setReauthenticatedUntil(0);
        setCredentials({ password: '', totp: '' });
      }
      setError(requestError.message);
    } finally {
      setSubmitting(false);
    }
  }

  async function beginTotpEnrollment() {
    await runSensitive(async () => {
      const result = await requestJson('/api/security/totp/enrollment', { method: 'POST', body: sensitiveBody() });
      setEnrollment(result.enrollment);
      setRecoveryCodes([]);
      setMessage('动态验证注册已创建');
    });
  }

  async function reauthenticateWithPasskey() {
    await runSensitive(async () => {
      const generated = await requestJson('/api/auth/reauth/passkey/options', { method: 'POST', body: '{}' });
      const response = await startAuthentication({ optionsJSON: generated.options });
      const result = await requestJson('/api/auth/reauth/passkey/verify', {
        method: 'POST', body: JSON.stringify({ challengeId: generated.challengeId, response }),
      });
      setReauthenticatedUntil(Date.parse(result.expiresAt));
      setMessage('身份已确认，五分钟内可执行账号安全操作。');
      return false;
    });
  }

  async function saveAccount(event) {
    event.preventDefault();
    await runSensitive(async () => {
      const result = await requestJson(editingAccount ? `/api/security/accounts/${encodeURIComponent(editingAccount)}` : '/api/security/accounts', {
        method: editingAccount ? 'PATCH' : 'POST',
        body: sensitiveBody(accountDraft),
      });
      setAccountDraft({ username: '', role: 'viewer', active: true, newPassword: '', serviceBindings: {} });
      setEditingAccount(null);
      if (result.currentSessionRevoked) { onLogout(); return false; }
      setMessage(editingAccount ? '账号已更新，该账号原有会话已退出。' : '平台账号已创建。');
      return true;
    });
  }

  async function issueAccountRecovery(username) {
    await runSensitive(async () => {
      const result = await requestJson(`/api/security/accounts/${encodeURIComponent(username)}/recovery`, { method: 'POST', body: sensitiveBody() });
      setRecoveryGrant(result);
      setMessage('恢复链接已生成，十分钟内可使用一次。');
      return false;
    });
  }

  async function confirmTotpEnrollment() {
    setSubmitting(true);
    setError('');
    try {
      const result = await requestJson('/api/security/totp/confirm', {
        method: 'POST',
        body: JSON.stringify({ totp: enrollmentCode }),
      });
      setEnrollment(null);
      setEnrollmentCode('');
      setRecoveryCodes(result.recoveryCodes || []);
      setMessage('动态验证已启用');
      await load();
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setSubmitting(false);
    }
  }

  async function registerPasskey() {
    await runSensitive(async () => {
      const generated = await requestJson('/api/security/passkeys/options', { method: 'POST', body: sensitiveBody() });
      const response = await startRegistration({ optionsJSON: generated.options });
      await requestJson('/api/security/passkeys/verify', {
        method: 'POST',
        body: JSON.stringify({ challengeId: generated.challengeId, response, name: passkeyName || '快捷登录' }),
      });
      setPasskeyName('');
      setMessage('快捷登录已添加');
    });
  }

  async function regenerateRecoveryCodes() {
    await runSensitive(async () => {
      const result = await requestJson('/api/security/totp/recovery-codes', { method: 'POST', body: sensitiveBody() });
      setRecoveryCodes(result.recoveryCodes || []);
      setMessage('恢复码已重置，旧恢复码已全部失效');
    });
  }

  async function disableTotp() {
    await runSensitive(async () => {
      const result = await requestJson('/api/security/totp', { method: 'DELETE', body: sensitiveBody() });
      if (result.currentSessionRevoked) {
        onLogout();
        return false;
      }
      setMessage('动态验证已停用');
      return true;
    });
  }

  async function changePassword() {
    await runSensitive(async () => {
      const result = await requestJson('/api/security/password', {
        method: 'POST',
        body: sensitiveBody({ newPassword }),
      });
      if (result.currentSessionRevoked) {
        setNewPassword('');
        onLogout();
        return false;
      }
      return true;
    });
  }

  const totpEnabled = Boolean(sessionData?.security?.totpEnabled);
  const sensitiveReady = session.authDisabled || Boolean(reauthenticatedUntil) || Boolean(credentials.password && (!totpEnabled || credentials.totp.length === 6));
  const failures = events.filter((event) => event.outcome === 'failure').length;
  const sessions = sessionData?.sessions || [];
  const summary = sessionData?.authSummary;
  const canRevokeSession = (item) => canManageAccounts || item.subject === session.user?.username;
  return (
    <section className="page-view view-stack" aria-label="账号与安全">
      <div className="toolbar">
        <SegmentedTabs ariaLabel="安全设置" idPrefix="security-view-tab" panelId="security-view-panel" items={[{ id: 'audit', label: '操作记录' }, { id: 'sessions', label: '登录设备' }, { id: 'authenticators', label: '登录保护' }, ...(canManageAccounts ? [{ id: 'accounts', label: '平台账号' }] : [])]} value={tab} onChange={setTab} />
        <div className="toolbar-end">
          <button className="btn btn-secondary btn-sm" type="button" onClick={load}><RefreshCw size={15} />刷新</button>
        </div>
      </div>
      <Feedback error={error} message={message} />
      {tab !== 'audit' && passkeys.length > 0 && (
        <div className="alert is-info">
          <Fingerprint size={15} />
          <span>{reauthenticatedUntil > 0 ? '身份已确认，五分钟内可执行账号安全操作，当前密码和动态验证码可留空。' : `已添加 ${passkeys.length} 个设备快捷登录，可用 Passkey 代替密码与动态验证码确认身份。`}</span>
          <button className="btn btn-secondary btn-sm" type="button" disabled={submitting || Boolean(reauthenticatedUntil)} onClick={reauthenticateWithPasskey}><Fingerprint size={14} />用 Passkey 确认身份</button>
        </div>
      )}
      <div className="stat-strip">
        <div className="stat-card"><span className="stat-icon tone-info"><ShieldCheck size={17} /></span><div><span className="panel-meta">当前账号</span><strong className="stat-figure">{session.user?.username || 'admin'}</strong><small className="panel-meta">{ROLE_LABELS[session.user?.role] || '个人管理员'}</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-ok"><KeyRound size={17} /></span><div><span className="panel-meta">登录保护</span><strong className="stat-figure">{totpEnabled ? '已开启' : '未开启'}</strong><small className="panel-meta">{totpEnabled ? `剩余 ${sessionData?.security?.recoveryCodesRemaining || 0} 个恢复码` : '建议开启动态验证'}</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-violet"><UserRoundCheck size={17} /></span><div><span className="panel-meta">登录设备</span><strong className="stat-figure">{sessions.length}</strong><small className="panel-meta">可让陌生设备退出</small></div></div>
        <div className="stat-card"><span className="stat-icon tone-warn"><XCircle size={17} /></span><div><span className="panel-meta">失败操作</span><strong className="stat-figure">{failures}</strong><small className="panel-meta">最近 200 条记录</small></div></div>
      </div>
      <div id="security-view-panel" role="tabpanel" aria-labelledby={`security-view-tab-${tab}`} aria-busy={loading}>
      {tab === 'sessions' && summary && (
        <p className="panel-meta">
          服务启动以来 · 登录成功 {summary.successes}/{summary.attempts} 次 · 续期失败 {summary.refreshFailures}/{summary.refreshes} 次 · 会话缓存命中 {summary.hits}/{summary.lookups} 次
        </p>
      )}
      {loading && !sessionData ? <LoadingBlock /> : tab === 'audit' ? (
        <section className="panel panel-flush">
          <div className="panel-head">
            <div className="panel-title"><FileClock size={15} />操作记录</div>
            <span className="panel-meta">{events.length} 条</span>
          </div>
          <div className="data-list">
            <div className="data-head col-audit"><span>时间</span><span>操作</span><span>操作者</span><span>目标</span><span>来源 IP</span><span>结果</span></div>
            {events.map((event) => (
              <div className="data-row col-audit" key={event.id}>
                <span className="cell-mono">{formatDateTime(event.occurredAt)}</span>
                <span className="cell-stack"><strong>{ACTION_LABELS[event.action] || event.action}</strong></span>
                <span className="cell-soft">{event.actor}</span>
                <span className="cell-stack"><strong>{event.targetId || event.targetType}</strong><small>{event.requestId || event.details?.errorKind || ''}</small></span>
                <span className="cell-mono">{event.ip || '--'}</span>
                <span><span className={`tag tone-${event.outcome === 'success' ? 'ok' : 'danger'}`}>{event.outcome === 'success' ? '成功' : '失败'}</span></span>
              </div>
            ))}
            {events.length === 0 && <div className="data-list-empty"><EmptyState title="暂无操作记录" detail="管理员的关键操作会记录在这里" /></div>}
          </div>
        </section>
      ) : tab === 'sessions' ? (
        <section className="panel panel-flush">
          <div className="panel-head">
            <div className="panel-title"><UserRoundCheck size={15} />登录设备</div>
            <div className="panel-tools">
              <span className="panel-meta">{sessions.length} 个活跃会话</span>
              <button className="btn btn-secondary btn-sm" type="button" disabled={submitting || !sensitiveReady} onClick={() => runSensitive(async () => { await requestJson('/api/security/sessions', { method: 'DELETE', body: sensitiveBody() }); setMessage('其他设备已退出。'); })}>退出我的其他设备</button>
            </div>
          </div>
          <div className="data-list">
            {!session.authDisabled && !reauthenticatedUntil && (
              <div className="reauth-row">
                <label className="config-field">撤销前请确认身份<input type="password" autoComplete="current-password" placeholder="当前密码" value={credentials.password} onChange={(event) => setCredentials({ ...credentials, password: event.target.value })} /></label>
                {totpEnabled && <label className="config-field">动态验证码<input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={credentials.totp} onChange={(event) => setCredentials({ ...credentials, totp: event.target.value.replace(/\D/g, '') })} /></label>}
              </div>
            )}
            <div className="data-head col-session"><span>会话主体</span><span>来源</span><span>最近活跃</span><span>预计到期</span><span>状态</span><span /></div>
            {sessions.map((item) => {
              const isCurrent = item.nonce === sessionData.currentNonce;
              return (
                <div className="data-row col-session" key={item.nonce}>
                  <span className="cell-stack"><strong>{item.subject}</strong><small>{ROLE_LABELS[item.role] || item.role}</small></span>
                  <span className="cell-stack"><strong>{item.deviceName || item.ip || '未知设备'}</strong><small>{[item.loginMethod, item.deviceName && item.ip, item.userAgent].filter(Boolean).join(' · ') || '未知客户端'}</small></span>
                  <span className="cell-mono" title={`登录于 ${formatDateTime(item.createdAt)}`}>{formatRelative(item.lastSeenAt || item.createdAt)}</span>
                  <span className="cell-mono">{formatDateTime(item.idleExpiresAt || item.expiresAt)}</span>
                  <span>{isCurrent ? <span className="tag tone-ok">当前会话</span> : <span className="tag">{item.parentSessionNonce ? '关联网页' : '活跃'}</span>}</span>
                  <span className="row-actions">{canRevokeSession(item) && <button className="btn btn-text is-danger" type="button" disabled={submitting || !sensitiveReady} onClick={() => revoke(item.nonce)}>下线</button>}</span>
                </div>
              );
            })}
            {sessions.length === 0 && <div className="data-list-empty"><EmptyState title="暂无活跃会话" detail="登录过的设备会显示在这里" /></div>}
          </div>
        </section>
      ) : tab === 'accounts' && canManageAccounts ? (
        <div className="split">
          <div className="split-main">
            <section className="panel panel-flush">
              <div className="panel-head">
                <div className="panel-title"><UserRoundCheck size={15} />平台账号</div>
                <span className="panel-meta">{accounts.length} 个账号</span>
              </div>
              <div className="data-list">
                <div className="data-head col-account"><span>账号</span><span>角色</span><span>业务绑定</span><span>状态</span><span /></div>
                {accounts.map((account) => {
                  const bindings = Object.entries(account.serviceBindings || {}).filter(([, value]) => Boolean(value));
                  return (
                    <div className={`data-row col-account${editingAccount === account.username ? ' is-selected' : ''}`} key={account.id}>
                      <span className="cell-stack"><strong>{account.username}</strong><small>已绑定 {bindings.length} 个业务系统</small></span>
                      <span><span className="tag tone-info">{ROLE_LABELS[account.role] || account.role}</span></span>
                      <span className="cell-scopes">{bindings.length === 0 ? <small className="cell-soft">未绑定</small> : bindings.map(([service]) => <span className="code-chip" key={service}>{serviceShortLabel(service)}</span>)}</span>
                      <span>{account.active ? <span className="tag tone-ok">启用</span> : <span className="tag">停用</span>}</span>
                      <span className="row-actions">
                        <button className="btn btn-text" type="button" disabled={submitting} onClick={() => { setEditingAccount(account.username); setAccountDraft({ username: account.username, role: account.role, active: account.active, newPassword: '', serviceBindings: account.serviceBindings || {} }); }}>编辑</button>
                        <button className="btn btn-text" type="button" disabled={submitting || !sensitiveReady || !account.active} onClick={() => issueAccountRecovery(account.username)}>恢复链接</button>
                      </span>
                    </div>
                  );
                })}
                {accounts.length === 0 && <div className="data-list-empty"><EmptyState title="暂无平台账号" detail="在右侧创建第一个平台账号" /></div>}
              </div>
              {recoveryGrant && (
                <div className="panel-body recovery-grant">
                  <div className="note-block">
                    <span>{recoveryGrant.username} 的一次性恢复链接</span>
                    <label className="config-field">
                      <input readOnly type="text" autoComplete="off" value={`${window.location.origin}/console#recover=${encodeURIComponent(recoveryGrant.recoveryToken)}`} onFocus={(event) => event.target.select()} />
                    </label>
                    <p className="config-hint">请妥善交给账号本人。有效期至 {formatDateTime(recoveryGrant.expiresAt)}，使用后会退出该账号所有设备并重置登录保护。</p>
                    <div className="inline-actions">
                      <button className="btn btn-secondary btn-sm" type="button" onClick={() => setRecoveryGrant(null)}>关闭并清除链接</button>
                    </div>
                  </div>
                </div>
              )}
            </section>
          </div>
          <div className="split-side">
            <section className="panel">
              <div className="panel-head">
                <div className="panel-title"><KeyRound size={15} />{editingAccount ? `编辑 ${editingAccount}` : '创建平台账号'}</div>
                {editingAccount && <button className="btn btn-ghost btn-sm" type="button" onClick={() => { setEditingAccount(null); setAccountDraft({ username: '', role: 'viewer', active: true, newPassword: '', serviceBindings: {} }); }}>取消编辑</button>}
              </div>
              <form className="config-form" onSubmit={saveAccount}>
                <p className="config-hint">业务绑定填写对应系统中已有的账号；留空表示不允许通过平台登录该系统。</p>
                <label className="config-field">
                  <span>平台账号</span>
                  <input value={accountDraft.username} disabled={Boolean(editingAccount)} maxLength={64} required onChange={(event) => setAccountDraft({ ...accountDraft, username: event.target.value })} />
                </label>
                <div className="config-field">
                  <span>角色</span>
                  <SelectControl ariaLabel="平台账号角色" value={accountDraft.role} options={Object.entries(ROLE_LABELS).map(([value, label]) => ({ value, label }))} onChange={(role) => setAccountDraft({ ...accountDraft, role })} />
                </div>
                {!editingAccount && (
                  <label className="config-field">
                    <span>初始密码 <small>至少 15 位</small></span>
                    <input type="password" autoComplete="new-password" minLength={15} maxLength={256} required value={accountDraft.newPassword} onChange={(event) => setAccountDraft({ ...accountDraft, newPassword: event.target.value })} />
                  </label>
                )}
                {editingAccount && (
                  <div className="config-field">
                    <span>账号状态</span>
                    <SelectControl ariaLabel="账号状态" value={accountDraft.active ? 'active' : 'disabled'} options={[{ value: 'active', label: '启用' }, { value: 'disabled', label: '停用' }]} onChange={(value) => setAccountDraft({ ...accountDraft, active: value === 'active' })} />
                  </div>
                )}
                {SERVICE_BINDINGS.map((binding) => (
                  <label className="config-field" key={binding.id}>
                    <span>{binding.label}</span>
                    <input value={accountDraft.serviceBindings[binding.id] || ''} maxLength={128} onChange={(event) => setAccountDraft({ ...accountDraft, serviceBindings: { ...accountDraft.serviceBindings, [binding.id]: event.target.value } })} />
                  </label>
                ))}
                <div className="config-subsection">
                  <div className="form-row-2">
                    <label className="config-field">
                      <span>当前管理员密码</span>
                      <input type="password" autoComplete="current-password" value={credentials.password} onChange={(event) => setCredentials({ ...credentials, password: event.target.value })} />
                    </label>
                    {totpEnabled && (
                      <label className="config-field">
                        <span>动态验证码</span>
                        <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={credentials.totp} onChange={(event) => setCredentials({ ...credentials, totp: event.target.value.replace(/\D/g, '') })} />
                      </label>
                    )}
                  </div>
                  <button className="btn btn-primary btn-block" type="submit" disabled={submitting || !sensitiveReady}><Save size={15} />{editingAccount ? '保存账号' : '创建账号'}</button>
                </div>
              </form>
            </section>
          </div>
        </div>
      ) : tab === 'authenticators' ? (
        <div className="view-stack">
          <section className="panel">
            <div className="panel-head">
              <div className="panel-title"><KeyRound size={15} />动态验证</div>
              {totpEnabled ? <span className="tag tone-ok">已启用</span> : <span className="tag">未启用</span>}
            </div>
            <div className="panel-body">
              {!enrollment && (
                <div className="field-row">
                  <label className="config-field">
                    <span>当前密码</span>
                    <input type="password" autoComplete="current-password" value={credentials.password} onChange={(event) => setCredentials({ ...credentials, password: event.target.value })} />
                  </label>
                  {totpEnabled && (
                    <label className="config-field">
                      <span>动态验证码</span>
                      <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={credentials.totp} onChange={(event) => setCredentials({ ...credentials, totp: event.target.value.replace(/\D/g, '') })} />
                    </label>
                  )}
                </div>
              )}
              {enrollment && (
                <div className="totp-enroll">
                  <img className="totp-qr" src={enrollment.qrDataUrl} alt="TOTP 二维码" />
                  <div className="totp-enroll-body">
                    <p className="panel-meta">用验证器 App 扫码添加，或手动输入下方密钥。</p>
                    <code className="code-chip">{enrollment.secret}</code>
                    <div className="field-row">
                      <label className="config-field">
                        <span>动态验证码</span>
                        <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={enrollmentCode} onChange={(event) => setEnrollmentCode(event.target.value.replace(/\D/g, ''))} />
                      </label>
                      <button className="btn btn-primary btn-sm" type="button" disabled={submitting || enrollmentCode.length !== 6} onClick={confirmTotpEnrollment}><Check size={15} />确认绑定</button>
                    </div>
                  </div>
                </div>
              )}
              {recoveryCodes.length > 0 && (
                <>
                  <p className="config-hint codes-hint">恢复码仅显示一次，请立即抄写保存</p>
                  <div className="code-grid">{recoveryCodes.map((code) => <code key={code}>{code}</code>)}</div>
                </>
              )}
              {!enrollment && (
                <div className="form-actions">
                  <button className="btn btn-primary btn-sm" type="button" disabled={submitting || !sensitiveReady} onClick={beginTotpEnrollment}><KeyRound size={15} />{totpEnabled ? '重新绑定' : '绑定动态验证码'}</button>
                  {totpEnabled && <button className="btn btn-secondary btn-sm" type="button" disabled={submitting || !sensitiveReady} onClick={regenerateRecoveryCodes}><RefreshCw size={15} />重置恢复码</button>}
                  {totpEnabled && <button className="btn btn-danger btn-sm" type="button" disabled={submitting || !sensitiveReady || (session.mfaRequired && passkeys.length === 0)} onClick={disableTotp}><XCircle size={15} />停用动态验证码</button>}
                </div>
              )}
            </div>
          </section>
          <div className="grid-2">
            <section className="panel">
              <div className="panel-head">
                <div className="panel-title"><Fingerprint size={15} />设备快捷登录</div>
                <span className="panel-meta">已添加 {passkeys.length} 个</span>
              </div>
              <div className="panel-body">
                <div className="field-row">
                  <label className="config-field">
                    <span>设备名称</span>
                    <input value={passkeyName} maxLength={64} placeholder="例如 办公笔记本指纹" onChange={(event) => setPasskeyName(event.target.value)} />
                  </label>
                  <label className="config-field">
                    <span>当前密码</span>
                    <input type="password" autoComplete="current-password" value={credentials.password} onChange={(event) => setCredentials({ ...credentials, password: event.target.value })} />
                  </label>
                  {totpEnabled && (
                    <label className="config-field">
                      <span>动态验证码</span>
                      <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={credentials.totp} onChange={(event) => setCredentials({ ...credentials, totp: event.target.value.replace(/\D/g, '') })} />
                    </label>
                  )}
                </div>
                <div className="form-actions">
                  <button className="btn btn-primary btn-sm" type="button" disabled={submitting || !sensitiveReady} onClick={registerPasskey}><Fingerprint size={15} />添加快捷登录</button>
                </div>
                <div className="data-list passkey-list">
                  {passkeys.map((item) => (
                    <div className="data-row col-passkey" key={item.id}>
                      <span className="cell-stack"><strong>{item.name || '快捷登录'}</strong><small>{item.deviceType || '登录设备'} · {formatDateTime(item.createdAt)}</small></span>
                      <span className="row-actions"><button className="btn btn-text is-danger" type="button" disabled={submitting} onClick={() => runSensitive(async () => { await requestJson(`/api/security/passkeys/${encodeURIComponent(item.id)}`, { method: 'DELETE', body: sensitiveBody() }); setMessage('快捷登录已删除'); })}>删除</button></span>
                    </div>
                  ))}
                  {passkeys.length === 0 && <div className="data-list-empty"><EmptyState title="还没有快捷登录" detail="添加后可用设备指纹或锁屏快速确认身份" /></div>}
                </div>
              </div>
            </section>
            <section className="panel">
              <div className="panel-head">
                <div className="panel-title"><LockKeyhole size={15} />登录密码</div>
                <span className="panel-meta">修改后所有会话下线</span>
              </div>
              <div className="panel-body">
                <div className="field-row">
                  <label className="config-field">
                    <span>新密码 <small>至少 15 位</small></span>
                    <input type="password" minLength={15} maxLength={256} autoComplete="new-password" value={newPassword} onChange={(event) => setNewPassword(event.target.value)} />
                  </label>
                  <label className="config-field">
                    <span>当前密码</span>
                    <input type="password" autoComplete="current-password" value={credentials.password} onChange={(event) => setCredentials({ ...credentials, password: event.target.value })} />
                  </label>
                  {totpEnabled && (
                    <label className="config-field">
                      <span>动态验证码</span>
                      <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={credentials.totp} onChange={(event) => setCredentials({ ...credentials, totp: event.target.value.replace(/\D/g, '') })} />
                    </label>
                  )}
                </div>
                <div className="form-actions">
                  <button className="btn btn-primary btn-sm" type="button" disabled={submitting || newPassword.length < 15 || !sensitiveReady} onClick={changePassword}><Save size={15} />修改密码</button>
                </div>
              </div>
            </section>
          </div>
        </div>
      ) : null}
      </div>
    </section>
  );
}

export function BackupOffsitePanel({ session, localBackups = [], backupJob = null, canExecuteBackup = false, onExecuteBackup, onImported }) {
  const [config, setConfig] = useState(null);
  const [draft, setDraft] = useState(EMPTY_BACKUP_STORAGE);
  const [schedule, setSchedule] = useState({ enabled: false, time: '02:30' });
  const [remoteBackups, setRemoteBackups] = useState([]);
  const [secrets, setSecrets] = useState({ accessKeyId: '', secretAccessKey: '', password: '', totp: '' });
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState('');
  const [executedJobId, setExecutedJobId] = useState('');
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const backupOffsiteConfigRef = useRef(null);
  const backupOffsiteListRef = useRef(null);
  const canOperate = roleAtLeast(session.user?.role, 'operator');
  const canManage = roleAtLeast(session.user?.role, 'super_admin');

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    const loadErrors = [];
    const [configResult, remoteResult, settingsResult] = await Promise.allSettled([
      requestJson('/api/backups/offsite/config'),
      requestJson('/api/backups/offsite'),
      requestJson('/api/operations/settings'),
    ]);
    let next = null;
    if (configResult.status === 'fulfilled') {
      next = configResult.value.config || EMPTY_BACKUP_STORAGE;
      setConfig(next);
      setDraft({ ...EMPTY_BACKUP_STORAGE, ...next, accessKeyId: '', secretAccessKey: '' });
    } else {
      loadErrors.push(configResult.reason.message);
    }
    setRemoteBackups(remoteResult.status === 'fulfilled' ? remoteResult.value.backups || [] : []);
    if (remoteResult.status === 'rejected' && next?.enabled) loadErrors.push(remoteResult.reason.message);
    if (settingsResult.status === 'fulfilled') {
      setSchedule(settingsResult.value.settings?.backupSchedule || { enabled: false, time: '02:30' });
    } else {
      loadErrors.push(settingsResult.reason.message);
    }
    setError(loadErrors.join('；'));
    setLoading(false);
  }, []);

  useEffect(() => { load(); }, [load]);

  useEffect(() => {
    const configPanel = backupOffsiteConfigRef.current;
    const remoteList = backupOffsiteListRef.current;
    if (!configPanel || !remoteList) return undefined;

    const syncRemoteListHeight = () => {
      const configHeight = configPanel.offsetHeight;
      const remoteHeader = remoteList.previousElementSibling;
      const headerHeight = remoteHeader?.offsetHeight || 34;
      remoteList.style.maxHeight = configHeight
        ? `${Math.max(180, configHeight - headerHeight - 10)}px`
        : '';
    };

    syncRemoteListHeight();
    const observer = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(syncRemoteListHeight) : null;
    observer?.observe(configPanel);
    window.addEventListener('resize', syncRemoteListHeight);
    return () => {
      observer?.disconnect();
      window.removeEventListener('resize', syncRemoteListHeight);
    };
  }, []);

  useEffect(() => {
    if (!executedJobId || backupJob?.id !== executedJobId || backupJob.status === 'running') return;
    const completedJob = backupJob;
    void load().then(() => {
      setBusy((current) => current === 'execute' ? '' : current);
      setExecutedJobId('');
      if (completedJob.status === 'failed') {
        setMessage('');
        setError(completedJob.error || '备份任务执行失败。');
      } else if (completedJob.result?.offsite?.status === 'failed') {
        setMessage('');
        setError(`本地备份已完成，但远端同步失败：${completedJob.result.offsite.error || '未知错误'}`);
      } else if (completedJob.result?.offsite?.status === 'succeeded') {
        setError('');
        setMessage('备份已完成并保存到远端。');
      } else {
        setMessage('');
        setError('本地备份已完成，但没有收到远端同步成功结果。');
      }
    });
  }, [backupJob, executedJobId, load]);

  function credentialsReady() {
    if (session.authDisabled) return true;
    return Boolean(secrets.password) && (!session.user?.totpEnabled || secrets.totp.length === 6);
  }

  async function saveConfig() {
    if (!credentialsReady()) {
      setError(session.user?.totpEnabled ? '请输入管理员密码和六位动态验证码。' : '请输入管理员密码。');
      return;
    }
    setBusy('save');
    setError('');
    setMessage('');
    try {
      const result = await requestJson('/api/backups/offsite/config', {
        method: 'PUT',
        body: JSON.stringify({
          ...draft,
          accessKeyId: secrets.accessKeyId,
          secretAccessKey: secrets.secretAccessKey,
          password: secrets.password,
          totp: secrets.totp,
        }),
      });
      const next = result.config;
      setConfig(next);
      setDraft({ ...EMPTY_BACKUP_STORAGE, ...next, accessKeyId: '', secretAccessKey: '' });
      setSecrets({ accessKeyId: '', secretAccessKey: '', password: '', totp: '' });
      setMessage('外部存储配置已保存。');
      await load();
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy('');
    }
  }

  async function testConnection() {
    if (!credentialsReady()) {
      setError(session.user?.totpEnabled ? '请输入管理员密码和六位动态验证码。' : '请输入管理员密码。');
      return;
    }
    setBusy('test');
    setError('');
    setMessage('');
    try {
      const result = await requestJson('/api/backups/offsite/test', {
        method: 'POST',
        body: JSON.stringify({ password: secrets.password, totp: secrets.totp }),
      });
      setConfig(result.config);
      setSecrets((current) => ({ ...current, password: '', totp: '' }));
      setMessage('对象存储连接正常。');
      await load();
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy('');
    }
  }

  async function saveSchedule() {
    setBusy('schedule');
    setError('');
    setMessage('');
    try {
      const result = await requestJson('/api/backups/schedule', {
        method: 'PUT',
        body: JSON.stringify(schedule),
      });
      setSchedule(result.schedule);
      setMessage('自动备份计划已保存并生效。');
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy('');
    }
  }

  async function executeBackupNow() {
    if (!onExecuteBackup) return;
    setBusy('execute');
    setError('');
    setMessage('');
    try {
      const result = await onExecuteBackup();
      if (!result?.job?.id) {
        setBusy('');
        setError(result?.error || '备份任务启动失败。');
        return;
      }
      setExecutedJobId(result.job.id);
      setMessage('备份任务已提交，完成后将自动同步到远端。');
    } catch (requestError) {
      setBusy('');
      setError(requestError.message);
    }
  }

  async function importRemote(backup) {
    setBusy(`import:${backup.key}`);
    setError('');
    setMessage('');
    try {
      const result = await requestJson('/api/backups/offsite/import', {
        method: 'POST',
        body: JSON.stringify({ key: backup.key }),
        timeoutMs: 10 * 60 * 1000,
      });
      setMessage('远端备份已拉回本地。');
      onImported?.(result.backup);
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy('');
    }
  }

  const localNames = new Set(localBackups.map((backup) => backup.name));
  const encryptionReady = config?.encryptionReady !== false;
  const providerNeedsEndpoint = draft.provider !== 'r2' && draft.provider !== 'aws-s3';
  const providerNeedsAccount = draft.provider === 'r2';

  return (
    <section className="panel" aria-label="自动备份与外部存储">
      <div className="panel-head">
        <div className="panel-title"><Cloud size={15} aria-hidden="true" />自动备份与外部存储</div>
        <div className="panel-tools">
          <span className="panel-meta">{config?.configured ? `${config.provider} · ${config.bucket}` : '尚未配置存储目标'}</span>
          <span className={`tag tone-${config?.healthy === true ? 'ok' : config?.configured ? 'warn' : 'neutral'}`}>
            {config?.healthy === true ? '同步正常' : config?.configured ? '等待检查' : '未配置'}
          </span>
        </div>
      </div>
      <div className="panel-body">
        <Feedback error={error} message={message} />
        {!encryptionReady && (
          <div className="alert is-error"><CircleAlert size={15} /><span>备份存储加密密钥未配置</span></div>
        )}
        <div className="offsite-layout">
          <div className="offsite-config" ref={backupOffsiteConfigRef}>
            <div className="config-subsection">
              <div className="section-bar">
                <div><h3>每日计划</h3><span>自动执行本地全量备份</span></div>
                <FileClock size={16} aria-hidden="true" />
              </div>
              <div className="offsite-schedule">
                <label className="config-toggle">
                  <span><strong>自动备份</strong><small>每日执行</small></span>
                  <input
                    type="checkbox"
                    checked={schedule.enabled}
                    disabled={!canOperate || loading}
                    onChange={(event) => setSchedule({ ...schedule, enabled: event.target.checked })}
                  />
                </label>
                <label className="config-field">
                  <span>执行时间</span>
                  <input
                    type="time"
                    value={schedule.time}
                    disabled={!canOperate || loading}
                    onChange={(event) => setSchedule({ ...schedule, time: event.target.value })}
                  />
                </label>
                <div className="offsite-actions">
                  <button className="btn btn-secondary btn-sm" type="button" disabled={!canOperate || loading || busy === 'schedule'} onClick={saveSchedule}>
                    {busy === 'schedule' ? <LoaderCircle className="spin" size={15} /> : <Save size={15} />}保存计划
                  </button>
                  <button className="btn btn-primary btn-sm" type="button" disabled={!canOperate || !canExecuteBackup || !config?.configured || !config?.enabled || loading || busy === 'execute'} onClick={executeBackupNow}>
                    {busy === 'execute' || backupJob?.status === 'running' ? <LoaderCircle className="spin" size={15} /> : <Play size={15} />}
                    {busy === 'execute' || backupJob?.status === 'running' ? '正在执行' : '立即执行'}
                  </button>
                </div>
              </div>
            </div>

            <div className="config-subsection">
              <div className="section-bar">
                <div><h3>S3 兼容目标</h3><span>备份完成后自动同步到异地</span></div>
                <DatabaseBackup size={16} aria-hidden="true" />
              </div>
              <div className="config-grid">
                <label className="config-toggle">
                  <span><strong>启用异地同步</strong><small>单一目标</small></span>
                  <input type="checkbox" checked={draft.enabled} disabled={!canManage || loading} onChange={(event) => setDraft({ ...draft, enabled: event.target.checked })} />
                </label>
                <div className="config-field">
                  <span>存储类型</span>
                  <SelectControl
                    ariaLabel="外部存储类型"
                    disabled={!canManage || loading}
                    value={draft.provider}
                    options={BACKUP_STORAGE_PROVIDERS}
                    onChange={(provider) => setDraft({ ...draft, provider, accountId: '', endpoint: '', region: provider === 'r2' ? 'auto' : 'us-east-1', bucket: '', forcePathStyle: provider === 'minio' })}
                  />
                </div>
                {providerNeedsAccount && <label className="config-field"><span>Cloudflare Account ID</span><input value={draft.accountId} disabled={!canManage} onChange={(event) => setDraft({ ...draft, accountId: event.target.value })} /></label>}
                {providerNeedsEndpoint && <label className="config-field"><span>Endpoint</span><input type="url" value={draft.endpoint} disabled={!canManage} placeholder="https://s3.example.com" onChange={(event) => setDraft({ ...draft, endpoint: event.target.value })} /></label>}
                <label className="config-field"><span>Region</span><input value={draft.region} disabled={!canManage || draft.provider === 'r2'} onChange={(event) => setDraft({ ...draft, region: event.target.value })} /></label>
                <label className="config-field"><span>Bucket</span><input value={draft.bucket} disabled={!canManage} onChange={(event) => setDraft({ ...draft, bucket: event.target.value })} /></label>
                <label className="config-field"><span>对象前缀</span><input value={draft.prefix} disabled={!canManage} onChange={(event) => setDraft({ ...draft, prefix: event.target.value })} /></label>
                <label className="config-field"><span>本地保留天数</span><input type="number" min="1" max="14" value={draft.localRetentionDays} disabled={!canManage} onChange={(event) => setDraft({ ...draft, localRetentionDays: Number(event.target.value) })} /></label>
                <label className="config-field"><span>远端保留天数</span><input type="number" min="1" max="14" value={draft.remoteRetentionDays} disabled={!canManage} onChange={(event) => setDraft({ ...draft, remoteRetentionDays: Number(event.target.value) })} /></label>
                <label className="config-toggle">
                  <span><strong>Path Style</strong><small>MinIO 常用</small></span>
                  <input type="checkbox" checked={draft.forcePathStyle} disabled={!canManage} onChange={(event) => setDraft({ ...draft, forcePathStyle: event.target.checked })} />
                </label>
                <label className="config-field"><span>Access Key ID</span><input type="password" autoComplete="new-password" value={secrets.accessKeyId} disabled={!canManage} placeholder={config?.accessKeyIdMasked || 'Access Key ID'} onChange={(event) => setSecrets({ ...secrets, accessKeyId: event.target.value })} /></label>
                <label className="config-field"><span>Secret Access Key</span><input type="password" autoComplete="new-password" value={secrets.secretAccessKey} disabled={!canManage} placeholder={config?.secretConfigured ? '已保存，留空则不修改' : 'Secret Access Key'} onChange={(event) => setSecrets({ ...secrets, secretAccessKey: event.target.value })} /></label>
                {!session.authDisabled && <label className="config-field"><span>管理员密码</span><input type="password" autoComplete="current-password" value={secrets.password} disabled={!canManage} onChange={(event) => setSecrets({ ...secrets, password: event.target.value })} /></label>}
                {!session.authDisabled && session.user?.totpEnabled && <label className="config-field"><span>动态验证码</span><input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={secrets.totp} disabled={!canManage} onChange={(event) => setSecrets({ ...secrets, totp: event.target.value.replace(/\D/g, '').slice(0, 6) })} /></label>}
              </div>
              {canManage && (
                <div className="offsite-actions">
                  <button className="btn btn-secondary btn-sm" type="button" disabled={!config?.configured || !config?.enabled || loading || busy === 'test' || !encryptionReady} onClick={testConnection}>
                    {busy === 'test' ? <LoaderCircle className="spin" size={15} /> : <RefreshCw size={15} />}测试已保存配置
                  </button>
                  <button className="btn btn-primary btn-sm" type="button" disabled={loading || busy === 'save' || !encryptionReady} onClick={saveConfig}>
                    {busy === 'save' ? <LoaderCircle className="spin" size={15} /> : <Save size={15} />}保存存储配置
                  </button>
                </div>
              )}
            </div>
          </div>

          <div className="offsite-remote">
            <div className="section-bar">
              <div><h3>远端备份</h3><span>{loading ? '正在读取' : `${remoteBackups.length} 个对象`}</span></div>
              <button className="icon-action" type="button" title="刷新远端清单" aria-label="刷新远端清单" onClick={load} disabled={loading}>
                {loading ? <LoaderCircle className="spin" size={15} /> : <RefreshCw size={15} />}
              </button>
            </div>
            <div className="data-list offsite-remote-list" ref={backupOffsiteListRef}>
              <div className="data-head col-remote" aria-hidden="true"><span>备份</span><span>大小</span><span>来源</span><span /></div>
              {loading ? (
                <div className="loading-inline"><LoaderCircle className="spin" size={16} /> 正在读取远端备份</div>
              ) : remoteBackups.length === 0 ? (
                <div className="data-list-empty"><span>暂无远端备份</span></div>
              ) : remoteBackups.map((backup) => {
                const existsLocally = localNames.has(backup.name);
                const importing = busy === `import:${backup.key}`;
                return (
                  <div className="data-row col-remote" key={backup.key}>
                    <span className="cell-stack"><strong>{backup.name}</strong><small>{formatDateTime(backup.createdAt)}</small></span>
                    <span className="cell-num">{formatBackupBytes(backup.sizeBytes)}</span>
                    <span className={`tag tone-${existsLocally ? 'ok' : 'neutral'}`}>{existsLocally ? '本地已有' : '仅远端'}</span>
                    <button className="icon-action" type="button" title="拉回本地" aria-label={`拉回远端备份 ${backup.name}`} disabled={!canOperate || existsLocally || importing} onClick={() => importRemote(backup)}>
                      {importing ? <LoaderCircle className="spin" size={15} /> : <Download size={15} />}
                    </button>
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}

export function BackupQualityStrip() {
  const [quality, setQuality] = useState(null);
  const [error, setError] = useState('');
  useEffect(() => {
    requestJson('/api/backups/quality').then(setQuality).catch((requestError) => setError(requestError.message));
  }, []);
  if (error) return <Feedback error={error} />;
  if (!quality) return null;
  return (
    <section className="quality-strip" aria-label="灾备质量">
      <div className={`quality-item ${quality.rpoState === 'healthy' ? 'is-ok' : quality.rpoState === 'warning' ? 'is-warn' : 'is-danger'}`}>
        <Clock3 size={14} aria-hidden="true" />
        <strong>{quality.ageHours === null ? '暂无可用备份' : `${quality.ageHours} 小时`}</strong>
        <span>最近可恢复 · RPO {quality.rpoHours}h</span>
      </div>
      <div className={`quality-item ${quality.offsite.healthy === true ? 'is-ok' : quality.offsite.configured ? 'is-warn' : ''}`}>
        <Cloud size={14} aria-hidden="true" />
        <strong>{quality.offsite.healthy === true ? '同步正常' : quality.offsite.configured ? '同步异常' : '未配置异地'}</strong>
        <span>异地备份</span>
      </div>
      <div className={`quality-item ${quality.schedule.enabled ? 'is-ok' : ''}`}>
        <FileClock size={14} aria-hidden="true" />
        <strong>{quality.schedule.enabled ? `每日 ${quality.schedule.time}` : '手动执行'}</strong>
        <span>自动备份计划</span>
      </div>
    </section>
  );
}
