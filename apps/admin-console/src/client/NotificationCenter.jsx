import { Fragment, useCallback, useState } from 'react';
import { Bell, Check, CheckCircle2, ChevronRight, FileText, Mail, MessageSquare, Minus, Radio, Send, Settings2, Smartphone, TriangleAlert, UserRound, Users, Webhook, X } from 'lucide-react';
import { SelectControl } from './UiControls.jsx';
import { formatDateTime } from './shared.jsx';
import { requestJson } from './api.js';

const names = { app: 'App 收件箱', wecom: '企业微信', wxpusher: 'WxPusher', cmcc: '移动新消息', email: '电子邮件', webhook: 'Webhook' };
const icons = { app: Smartphone, wecom: MessageSquare, wxpusher: Bell, cmcc: Radio, email: Mail, webhook: Webhook };
const states = { cancelled: '已取消重试', recovered: '已由备用渠道受理', accepted: '已受理', sent: '已提交', disabled: '渠道停用', suppressed: '已静默', skipped: '已跳过', retrying: '等待重试', failed: '投递失败', pending: '等待投递' };
const success = (r) => ['accepted', 'sent'].includes(r.status);
const failed = (r) => ['failed', 'retrying'].includes(r.status);
const options = (map) => Object.entries(map).map(([value, label]) => ({ value, label }));
const label = (r) => r.readAt ? '已读' : r.channel === 'app' && success(r) ? '已入箱' : states[r.status];
const day = (time) => new Date(time).toLocaleDateString('zh-CN', { month: 'numeric', day: 'numeric' });

function unavailable(c) {
  if (c.locked) return '部署锁定';
  if (!c.enabled) return '已停用';
  if (!c.configured) return '未配置';
  return '';
}

function channelHint(c) {
  if (c.locked) return '部署已锁定，需由运维从 NOTIFY_DISABLED_CHANNELS 移除 ' + c.id + ' 并重新部署通知服务。';
  if (c.missing?.length) return '待配置 · ' + c.missing.join('、');
  if (!c.enabled) return '在渠道配置中启用后即可检测和试发。';
  if (c.id === 'app') return c.pushConfigured ? '收件箱与 FCM 推送' : '使用收件箱轮询，可选配 FCM 主动推送。';
  return c.managed ? '已使用后台配置' : '使用部署配置';
}

function bindingNeeded(c, contact) {
  return c.binding && !contact?.bindings?.[c.id] ? '未绑定' + c.binding : '';
}

/* 消息记录（时间线）：状态图标块 + 渠道胶囊 + 结论标签，按天分组。 */
const delivered = (r) => success(r) || r.status === 'recovered';
const toneOf = (r) => r.readAt ? 'info' : delivered(r) ? 'ok' : r.status === 'failed' ? 'danger' : ['retrying', 'disabled'].includes(r.status) ? 'warn' : 'mute';
const stateText = (r) => label(r) || r.status;
const toneIcons = { ok: Check, danger: X, warn: TriangleAlert, neutral: Minus };
const clockOf = (value) => {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '--:--' : new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(date);
};
const dateKeyOf = (value) => {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? 'unknown' : date.getFullYear() + '-' + (date.getMonth() + 1) + '-' + date.getDate();
};
function dayHeading(value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return { title: '未知日期', sub: '' };
  const now = new Date();
  const sameDay = (a, b) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  const week = '周' + '日一二三四五六'[date.getDay()];
  const sub = (date.getMonth() + 1) + ' 月 ' + date.getDate() + ' 日 · ' + week;
  if (sameDay(date, now)) return { title: '今天', sub };
  if (sameDay(date, yesterday)) return { title: '昨天', sub };
  return { title: (date.getMonth() + 1) + ' 月 ' + date.getDate() + ' 日', sub: date.getFullYear() === now.getFullYear() ? week : date.getFullYear() + ' 年 · ' + week };
}
function recordSummary(row) {
  const total = row.results.length;
  const good = row.results.filter(delivered).length;
  const failed = row.results.filter((r) => r.status === 'failed').length;
  const retrying = row.results.filter((r) => r.status === 'retrying').length;
  const others = row.results.filter((r) => !delivered(r) && !['failed', 'retrying'].includes(r.status));
  if (!total) return { tone: 'neutral', label: '规则停发' };
  if (failed) return { tone: 'danger', label: good ? failed + ' 个渠道失败' : '投递失败' };
  if (retrying) return { tone: 'warn', label: '等待重试' };
  if (others.length) return { tone: 'warn', label: good ? '部分未送达' : others.every((r) => r.status === 'disabled') ? '渠道停用' : '未送达' };
  return { tone: 'ok', label: good + '/' + total + ' 已受理' };
}

function ResultPill({ item }) {
  const Icon = icons[item.channel] || Webhook;
  return <span className={'nc-pill is-' + toneOf(item)} data-ch={item.channel}>
    <Icon size={13} />
    <span className="nc-pill-name">{names[item.channel] || item.channel}</span>
    <span className="nc-pill-state">{stateText(item)}</span>
  </span>;
}

function Timeline({ records, catalog, inspect }) {
  const groups = [];
  for (const row of records) {
    const key = dateKeyOf(row.createdAt);
    const current = groups[groups.length - 1];
    if (current?.key === key) current.items.push(row);
    else groups.push({ key, ...dayHeading(row.createdAt), items: [row] });
  }
  return <div className="nc-tl">{groups.map((group) => <Fragment key={group.key}>
    <div className="nc-tl-day"><b>{group.title}</b>{group.sub && <span>{group.sub}</span>}<span className="nc-tl-count">{group.items.length} 条</span></div>
    {group.items.map((row) => {
      const summary = recordSummary(row);
      const Icon = toneIcons[summary.tone];
      return <button type="button" className="nc-tl-row" key={row.id} onClick={() => inspect(row)}>
        <span className={'nc-tl-tile is-' + summary.tone}><Icon size={17} strokeWidth={2.3} /></span>
        <span className="nc-tl-main"><strong>{row.title}</strong><small>{catalog?.[row.category]?.[1] || row.category} · {clockOf(row.createdAt)}</small></span>
        <span className="nc-tl-pills">{row.results.map((item, index) => <ResultPill key={index} item={item} />)}</span>
        <span className="nc-tl-side"><span className={'tag tone-' + summary.tone}><i className="tag-dot" />{summary.label}</span><ChevronRight size={15} /></span>
      </button>;
    })}
  </Fragment>)}
    {!records.length && <div className="nc-tl-empty">没有匹配的消息</div>}
  </div>;
}

function Overview({ data, go, inspect }) {
  const days = Array.from({ length: 7 }, (_, i) => day(data.generatedAt - (6 - i) * 86400000));
  const recent = data.records.filter((r) => Date.parse(r.createdAt) > data.generatedAt - 7 * 86400000);
  const counts = days.map((d) => recent.filter((r) => day(r.createdAt) === d).length);
  const maximum = Math.max(1, ...counts);
  const today = recent.filter((r) => day(r.createdAt) === days[6]);
  const results = today.flatMap((r) => r.results);
  const sources = {};
  for (const row of recent) {
    const source = data.catalog[row.category]?.[0] || '其他通知';
    sources[source] = (sources[source] || 0) + 1;
  }
  const segments = Object.entries(sources).map(([source, count], index, all) => ({
    source, count, portion: count / recent.length * 100,
    start: all.slice(0, index).reduce((sum, [, n]) => sum + n, 0) / recent.length * 100,
  }));
  const issues = data.records.filter((r) => r.results.some(failed));
  return <>
    <div className="stat-strip">{[['今日消息', today.length], ['已入箱或提交', results.filter(success).length], ['渠道失败', results.filter((r) => r.status === 'failed').length], ['等待重试', results.filter((r) => r.status === 'retrying').length]].map(([title, value], i) =>
      <button className="stat-card" key={title} onClick={() => go('timeline', i >= 2 ? 'failed' : '')}><span className="cell-stack"><small>{title}</small><strong className="stat-figure">{value}</strong></span><ChevronRight size={16} /></button>)}</div>
    <div className="nc-grid">
      <section className="panel"><div className="panel-head"><strong>近七日消息</strong><small>最近 500 条 · 按创建时间</small></div>
        <div className="panel-body nc-chart"><svg viewBox="0 0 350 108" role="img" aria-label={counts.join('、')}>
          <polyline points={counts.map((v, i) => (25 + 50 * i) + ',' + (82 - 60 * v / maximum)).join(' ')} fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round" />
          {counts.map((v, i) => <g key={days[i]} transform={'translate(' + (25 + 50 * i) + ' 0)'}><circle cy={82 - 60 * v / maximum} r="3" /><text y={73 - 60 * v / maximum}>{v}</text><text y="103">{days[i]}</text></g>)}
        </svg></div></section>
      <section className="panel"><div className="panel-head"><strong>通知来源</strong><small>近七日</small></div><div className="panel-body nc-stack">
        {segments.length > 0 && <div className="nc-sources"><svg viewBox="0 0 108 108" aria-label="近七日来源占比" role="img">
          {segments.map(({ source, portion, start }, index) => <circle key={source} className={'nc-tone-' + index} cx="54" cy="54" r="44" fill="none" pathLength="100" strokeWidth="11" stroke="currentColor" transform="rotate(-90 54 54)" strokeDasharray={portion + ' ' + (100 - portion)} strokeDashoffset={-start} />)}
          <text x="54" y="60" textAnchor="middle" fill="currentColor">{recent.length}</text>
        </svg><div className="nc-stack">{segments.map(({ source, count }, i) => <div key={source} className="nc-row"><span><b className={'nc-tone-' + i}>●</b> {source}</span><b>{count}</b></div>)}</div></div>}
        {!recent.length && <small>暂无消息。配置接收人后可发送测试通知。</small>}
      </div></section>
    </div>
    <section className="panel"><div className="panel-head"><strong>需要处理 · {issues.length}</strong><button className="btn btn-secondary btn-sm" onClick={() => go('timeline', 'failed')}>全部异常</button></div>
      <div className="panel-body nc-stack">{issues.slice(0, 4).map((row) => <button key={row.id} className="nc-row nc-link" onClick={() => inspect(row)}><span>{row.title}</span><small>{row.results.filter(failed).map((r) => names[r.channel] + ' · ' + label(r)).join('、')}</small></button>)}
        {!issues.length && <span className="nc-empty"><CheckCircle2 size={15} />暂无失败或等待重试的消息</span>}
      </div></section>
  </>;
}

function Matrix({ data, edit, admin, save, busy }) {
  const [draft, setDraft] = useState({});
  const [filter, setFilter] = useState('');
  const rows = Object.entries(data.catalog).filter(([, labels]) => labels.join(' ').includes(filter.trim()));
  const current = (category) => draft[category] || data.rules[category] || { category, channels: [], inherit: true };
  function change(keys, ids, checked) {
    const next = { ...draft };
    for (const key of keys) {
      const rule = current(key);
      next[key] = { ...rule, inherit: false, channels: checked ? [...new Set([...rule.channels, ...ids])] : rule.channels.filter((id) => !ids.includes(id)) };
    }
    setDraft(next);
  }
  const ids = data.channels.map((c) => c.id);
  const dirty = Object.keys(draft).length;
  return <section className="panel">
    <div className="panel-head"><strong>按业务事件选择渠道</strong><div className="nc-actions"><input aria-label="查找事件" placeholder="查找事件或业务" value={filter} onChange={(e) => setFilter(e.target.value)} />
      <button className="btn btn-secondary btn-sm" disabled={!dirty} onClick={() => setDraft({})}>撤销修改</button>
      <button className="btn btn-primary btn-sm" disabled={!admin || !dirty || busy} onClick={async () => { if (await save('rules', Object.values(draft))) setDraft({}); }}>保存规则{dirty ? ' · ' + dirty : ''}</button></div></div>
    <div className="panel-body nc-stack"><small>沿用原有配置时由业务自行发送，点击「接管」后改由本表决定发送渠道。序号表示发送顺序，箭头表示依次或主备，「+」表示同时发送；移除全部渠道并保存将停发该事件。点击事件或状态可指定接收对象、发送方式与模板。</small>
      <div className="nc-chain-list">{rows.map(([key, [group, title]]) => {
        const rule = current(key);
        const state = rule.inherit ? 'inherit' : !rule.channels.length ? 'stop' : rule.strategy === 'fallback' ? 'fallback' : rule.strategy === 'ordered' ? 'ordered' : 'parallel';
        const ordered = state === 'ordered' || state === 'fallback';
        const open = () => edit({ kind: 'rule', title, value: rule, apply: (value) => setDraft({ ...draft, [key]: value }) });
        const next = ids.find((id) => !rule.channels.includes(id));
        const target = rule.target?.replace(/^group:/, '组 · ').replace(/^user:/, '');
        return <div key={key} className={'nc-chain-row' + (rule.inherit ? ' is-inherit' : '') + (state === 'stop' ? ' is-stop' : '')}>
          <div className="nc-chain-event"><button className="nc-link cell-stack" onClick={open}><strong>{title}</strong><small>{group} · {rule.inherit ? '原有配置' : target || '业务接收人'}</small></button>
            {!rule.inherit && <div className="nc-chain-metas">{target && <span className="nc-chain-meta">接收：{target}</span>}{rule.urgent && <span className="nc-chain-meta is-urgent">紧急可穿透免打扰</span>}
              {key === 'resource.expiry' && rule.days?.length > 0 && <span className="nc-chain-meta">提前 {rule.days.join(' / ')} 天</span>}</div>}</div>
          <div className="nc-chain">{rule.inherit
            ? <button className="nc-chain-empty" disabled={!admin} onClick={() => change([key], [], true)}>沿用{group}原有配置 · 点击接管</button>
            : <>{rule.channels.map((id, index) => { const Icon = icons[id]; return <span key={id} className="nc-chain-step">{index > 0 && <span className={'nc-chain-arrow' + (ordered ? '' : ' is-parallel')} aria-hidden="true"></span>}
              <button className="nc-chain-ch" data-ch={id} disabled={!admin} aria-label={title + '移除' + names[id]} title="点击移除" onClick={() => change([key], [id], false)}>
                {ordered ? <span className="nc-chain-n">{index + 1}</span> : <Icon size={13} />}{names[id]}</button></span>; })}
              <button className="nc-chain-add" disabled={!admin || !next} aria-label={title + '追加渠道'} title={next ? '追加渠道' : '全部渠道已添加'} onClick={() => change([key], [next], true)}>+</button></>}</div>
          <button className={'nc-stat nc-stat-' + state} onClick={open}>{({ inherit: '继承', stop: '停发', fallback: '主备', ordered: '依次', parallel: '同时' })[state]}<ChevronRight size={13} /></button>
        </div>;
      })}
        {!rows.length && <span className="nc-empty">没有匹配的事件</span>}</div>
    </div>
  </section>;
}

function Editor({ editor, close, data, save, admin, templates, busy, error, devices, edit, preferences }) {
  const { kind, title, existing } = editor;
  const [form, setForm] = useState(editor.value);
  const [container, setContainer] = useState(null);
  const mount = useCallback((node) => {
    setContainer(node);
    if (node && !node.open) node.showModal();
  }, []);
  const [removing, setRemoving] = useState(false);
  const update = (key, value) => {
    const next = { ...form, [key]: value };
    if (kind === 'test' && key === 'user') {
      const target = data.contacts.find((c) => c.user === value);
      next.channels = form.channels.filter((id) => !bindingNeeded(data.channels.find((c) => c.id === id), target));
    }
    if (key === 'defaultUid' && value) delete next.wxpusher;
    setForm(next);
  };
  const field = (key, text, type = 'text', extra = {}) => <label className="config-field"><span>{text}</span>
    <input type={type} value={form[key] ?? ''} autoComplete={type === 'password' ? 'new-password' : 'off'} {...extra} onChange={(e) => update(key, type === 'number' ? e.target.valueAsNumber : e.target.value)} /></label>;
  const select = (key, text, items, fallback = '') => <div className="config-field"><span>{text}</span><SelectControl portalContainer={container} ariaLabel={text} options={items} value={form[key] || fallback} onChange={(value) => update(key, value)} /></div>;
  const toggle = (key, text, detail) => <label className="nc-row editor-sheet-toggle"><span><strong>{text}</strong>{detail && <small>{detail}</small>}</span><input type="checkbox" role="switch" checked={Boolean(form[key])} onChange={(e) => update(key, e.target.checked)} /></label>;
  const users = data.contacts.map((c) => ({ value: c.user, label: c.name + ' · ' + c.user }));
  const contact = kind === 'test' && data.contacts.find((c) => c.user === form.user);
  const previous = { ...editor, value: form };
  const chosen = templates.find((t) => t.key === form.templateKey);
  const record = kind === 'detail' ? data.records.find((row) => row.id === form.id) || form : null;
  const EditorIcon = kind === 'channel' ? icons[form.id] : ({ contact: UserRound, group: Users, rule: Settings2, test: Send, detail: FileText })[kind];
  const description = ({ channel: '配置通知接收与投递方式', contact: '管理账号信息与渠道绑定', group: '将接收人组织为通知接收组', rule: '配置事件的发送渠道与提醒策略', test: '选择接收人、发送渠道与通知内容', detail: '查看消息的投递结果与处理时间线' })[kind];
  const submit = async (event) => {
    event.preventDefault();
    if (kind === 'rule') { editor.apply(form); close(); return; }
    if (await save(kind, form, removing)) {
      if (editor.previous && !removing) edit(editor.previous);
      else close();
    }
  };
  return <dialog className="nc-sheet editor-sheet" ref={mount} onCancel={close} aria-label={title}>
    <header className="editor-sheet-head"><span className="editor-sheet-icon"><EditorIcon size={22} aria-hidden="true" /></span><div className="editor-sheet-heading"><h2>{title}</h2><p>{description}</p></div><button type="button" aria-label="关闭" className="icon-action editor-sheet-close" onClick={close}><X size={18} /></button></header>
    <form className="editor-sheet-form" onSubmit={submit}>
      <div className="editor-sheet-body nc-stack">
      {kind === 'channel' && <>
        {form.id === 'app' ? <div className="nc-channel-status"><CheckCircle2 size={15} aria-hidden="true" /><span>{form.pushConfigured ? '已配置 FCM' : '收件箱轮询可用'}</span><small>{devices.total || 0} 台设备 · {devices.pushReady || 0} 个推送令牌</small></div> : <small>{channelHint(editor.value)}</small>}
        {form.id === 'app' && form.locked && <small>{channelHint(editor.value)}</small>}
        {form.locked ? <small>可提前保存配置。解除锁定后，本地开关才会生效。</small> : null}
        {toggle('enabled', form.locked ? '解除部署锁定后启用' : '启用渠道', '通过' + names[form.id] + '接收平台通知')}
        <section className="editor-sheet-section nc-stack" aria-label="渠道凭据">
        <h3>{form.id === 'app' ? '推送凭据' : '渠道凭据'}</h3>
        <small>凭据加密保存，留空保留原值。保存后可检测连接，检测不会发送通知。</small>
        {form.id === 'wecom' && <>{field('corpId', '企业 ID', 'text')}{field('agentId', '应用 ID', 'number', { min: 1, placeholder: form.defaultAgentId || '' })}{field('secret', '应用密钥', 'password')}</>}
        {form.id === 'wxpusher' && <>{field('appToken', '应用令牌', 'password', { placeholder: 'AT_ 开头' })}<small>请在接收人档案中为每个账号绑定对应应用的 UID。</small></>}
        {form.id === 'cmcc' && <>{field('apiKey', '接入密钥', 'password', { placeholder: 'ak_ 或 app_ 开头' })}{field('recipient', '默认手机号', 'tel', { pattern: '1[0-9]{10}' })}<small>默认号码用于原有业务发送。通知中心按接收人档案中的手机号投递。</small>
          {toggle('receiveEnabled', '保持网关连接以接收上行消息')}{toggle('replyEnabled', '按指令规则自动回复上行消息')}</>}
        {form.id === 'app' && <label className="config-field"><span>Firebase 服务账号 JSON <small>选填</small></span><textarea rows={4} spellCheck={false} placeholder="粘贴服务账号 JSON，启用 FCM 主动推送" value={form.accountText || ''} onChange={(e) => update('accountText', e.target.value)} /></label>}
        {form.id === 'email' && <>{field('host', 'SMTP 服务器', 'text', { required: form.enabled })}{select('port', '加密端口', [{ value: 465, label: '465 · TLS' }, { value: 587, label: '587 · STARTTLS' }], 465)}{field('user', '发信邮箱', 'email')}{field('password', '更新授权码', 'password')}</>}
        {form.id === 'webhook' && field('endpoint', '更新 HTTPS 公网回调地址', 'password')}
        {form.managed && <>{toggle('reset', '清除后台凭据并恢复默认配置')}
          {form.reset && <small>保存后将清除本渠道的后台凭据。没有部署默认值时，请先关闭渠道。App 将恢复轮询。</small>}</>}
        </section>
        <section className="editor-sheet-section nc-stack" aria-label="投递策略"><h3>投递策略</h3><div className="editor-sheet-fields">
        {field('attempts', '最多投递次数（含首次）', 'number', { min: 1, max: 8, required: true })}
        {field('interval', '首次重试间隔（秒）', 'number', { min: 5, max: 3600, required: true })}
        </div></section>
      </>}
      {kind === 'contact' && <>
        {field('name', '显示名称', 'text', { required: true })}
        {field('user', '平台账号 ID', 'text', { required: true, disabled: existing, list: 'nc-accounts' })}
        <datalist id="nc-accounts">{devices.users?.map((u) => <option key={u.userId} value={u.userId} />)}</datalist>
        <small>已有绑定不会回显。输入新值可替换，清空已修改的字段可解绑。</small>
        {['wecom', 'wxpusher', 'cmcc', 'email'].map((id) => <div className="nc-stack" key={id}>
          {field(id, names[id] + ({ wecom: '成员 ID', wxpusher: ' UID', cmcc: '手机号', email: '地址' })[id], id === 'email' ? 'email' : 'text', { placeholder: form.bindings?.[id] || '未绑定', disabled: id === 'wxpusher' && Boolean(form.defaultUid) })}
          {id === 'wxpusher' && admin && data.defaultUids?.length > 0 && select('defaultUid', '绑定部署中的 WxPusher UID', [{ value: '', label: '保留原绑定或手动输入' }, ...data.defaultUids])}
        </div>)}
      </>}
      {kind === 'group' && <>{field('name', '接收组名称', 'text', { required: true, disabled: existing })}
        {users.map((u) => <label key={u.value} className="nc-row">{u.label}<input type="checkbox" checked={form.members.includes(u.value)} onChange={(e) => update('members', e.target.checked ? [...form.members, u.value] : form.members.filter((id) => id !== u.value))} /></label>)}
      </>}
      {kind === 'rule' && <>
        {toggle('inherit', '沿用原有业务配置')}
        {form.inherit && <small>关闭继承可配置渠道、接收对象、提醒策略和模板。</small>}
        {!form.inherit && <>
          {select('target', '接收对象', [{ value: '', label: '业务接收人' }, ...users.map((u) => ({ ...u, value: 'user:' + u.value })), ...data.groups.map((g) => ({ value: 'group:' + g.name, label: '组 · ' + g.name }))])}
          {select('strategy', '发送方式', options({ parallel: '同时发送', ordered: '按顺序全部发送', fallback: '失败后尝试下一渠道' }), 'parallel')}
          <small>点击渠道可移除或按顺序添加。主备模式以首个入箱或受理为准。</small>
          <div className="nc-actions">{[...form.channels, ...Object.keys(names).filter((id) => !form.channels.includes(id))].map((id) => {
            const index = form.channels.indexOf(id);
            return <button key={id} type="button" className={'btn btn-sm ' + (index < 0 ? 'btn-secondary' : 'btn-primary')} onClick={() => update('channels', index < 0 ? [...form.channels, id] : form.channels.filter((item) => item !== id))}>{index >= 0 && (index + 1) + ' · '}{names[id]}</button>;
          })}</div>
          {form.category === 'resource.expiry' && <><small>到期前提醒日期 · 全部取消则沿用资源原有提前量</small>
            <div className="nc-actions">{[30, 14, 7, 3, 1, 0].map((d) => <label key={d}><input type="checkbox" checked={form.days?.includes(d) || false} onChange={(e) => update('days', e.target.checked ? [...(form.days || []), d] : form.days.filter((v) => v !== d))} /> {d ? d + ' 天' : '当天'}</label>)}</div></>}
          {toggle('urgent', '紧急提醒允许在免打扰时段发送')}
          {select('templateKey', '消息模板', [{ value: '', label: '原始消息' }, ...templates.filter((t) => t.enabled).map((t) => ({ value: t.key, label: t.name }))])}
          {chosen && <div className="nc-preview"><b>示例预览</b><p>{chosen.content.replaceAll('{{title}}', title).replaceAll('{{summary}}', '示例摘要').replaceAll('{{content}}', '示例正文').replaceAll('{{category}}', form.category)}</p></div>}
        </>}
      </>}
      {kind === 'test' && <>{select('user', '接收人', users)}
        <div className="nc-choices">{data.channels.map((c) => {
          const reason = unavailable(c) || bindingNeeded(c, contact);
          return <div key={c.id} className="nc-row">
            <label className="nc-actions"><input type="checkbox" checked={form.channels.includes(c.id)} disabled={Boolean(reason)} onChange={(e) => update('channels', e.target.checked ? [...form.channels, c.id] : form.channels.filter((id) => id !== c.id))} />{names[c.id]}</label>
            {reason && <small>{reason}</small>}
            {admin && reason && !c.locked && <button type="button" className="nc-link" onClick={() => edit(unavailable(c)
              ? { kind: 'channel', title: names[c.id], value: c, previous }
              : { kind: 'contact', title: contact.name, existing: true, value: contact, previous })}>{unavailable(c) ? '配置' : '绑定'}</button>}
          </div>;
        })}</div>
        {contact && <button className="nc-link" type="button" onClick={() => { close(); preferences(contact.user); }}>查看接收偏好与免打扰时段</button>}
        {field('scheduledAt', '定时发送（留空立即发送）', 'datetime-local')}{field('title', '标题', 'text', { required: true, maxLength: 80 })}{field('summary', '正文', 'text', { required: true, maxLength: 500 })}<small>确认后会通过所选渠道发送一条真实消息。</small></>}
      {record && <><small>{formatDateTime(record.createdAt)} · {record.caller}</small>
        {record.results.map((r, i) => <div className="nc-row" key={i}><span className="cell-stack"><b>{names[r.channel]} · {r.user}</b><small>{label(r)} · {r.attempts} 次 {r.error}</small>
          {r.push && <small>推送提交 {r.push.sent} · 失败 {r.push.failed} · 静默 {r.push.suppressed}</small>}</span>
          {failed(r) && <button type="button" disabled={busy} className="btn btn-secondary btn-sm" onClick={() => save('retry', { id: record.id, index: i })}>单独重试</button>}</div>)}
        <strong>投递时间线</strong>{record.history.map((h, i) => <small key={i}>{formatDateTime(h.at)} · {names[record.results[h.index].channel]} · {record.results[h.index].user} · {states[h.status]}</small>)}
      </>}
      {error && <strong role="alert">{error}</strong>}
      </div>
      <footer className="editor-sheet-foot">
      {!record && (admin || kind === 'test') ? <>
        {existing && !editor.previous && ['contact', 'group'].includes(kind) && <button type="button" className="btn btn-secondary" onClick={() => setRemoving(!removing)}>{removing ? '取消移除' : '移除'}</button>}
        {editor.previous && <button type="button" className="btn btn-secondary" onClick={() => edit(editor.previous)}>返回发送</button>}
        <button type="button" className="btn btn-secondary editor-sheet-cancel" onClick={close}>取消</button>
        <button className="btn btn-primary" disabled={busy || (kind === 'test' && (!form.user || !form.channels.length))} type="submit">{removing ? '确认移除' : kind === 'test' ? '确认发送' : kind === 'rule' ? '应用到矩阵' : '保存配置'}</button>
      </> : <button type="button" className="btn btn-secondary" onClick={close}>关闭</button>}
      </footer>
    </form>
  </dialog>;
}

export default function NotificationCenter({ tab, go, data, reload, admin, templates, devices, preferences }) {
  const [editor, setEditor] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [note, setNote] = useState('');
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState('');
  const [limit, setLimit] = useState(25);
  const [checks, setChecks] = useState({});
  const [checking, setChecking] = useState('');
  if (!data) return <div className="nc-center">暂无通知中心数据，请检查服务连接及管理权限。</div>;
  function edit(value) { setError(''); setNote(''); setEditor(value); }
  function inspect(row) { edit({ kind: 'detail', title: row.title, value: row }); }
  function send(channel = 'app', user, test = true) {
    const c = data.channels.find((item) => item.id === channel);
    const target = user ? data.contacts.find((item) => item.user === user) : data.contacts.find((item) => !bindingNeeded(c, item)) || data.contacts[0];
    const selected = unavailable(c) || bindingNeeded(c, target) ? [] : [channel];
    edit({ kind: 'test', title: test ? '测试渠道' : '发送通知', value: { test, channels: selected, user: target?.user, title: test ? '渠道测试' : '', summary: test ? '这是一条通知中心测试消息。' : '' } });
  }
  async function probe(id) {
    setChecking(id);
    setError(''); setNote('');
    try {
      const result = await requestJson('/api/notifications/center/action', {
        method: 'POST', timeoutMs: 32000, body: JSON.stringify({ kind: 'probe', id }),
      });
      setChecks((current) => ({ ...current, [id]: { ...result, at: new Date().toISOString() } }));
    } catch (err) { setError(names[id] + '检测未完成，' + err.message); }
    finally { setChecking(''); }
  }
  async function save(kind, value, remove = false) {
    if (busy) return false;
    setBusy(true); setError(''); setNote('');
    try {
      const action = ['retry', 'test'].includes(kind);
      if (kind === 'channel') {
        value = { ...value };
        if (!value.reset && value.accountText) value.account = JSON.parse(value.accountText);
        delete value.accountText;
        for (const key of ['user', 'password', 'endpoint', 'corpId', 'secret', 'appToken', 'apiKey', 'recipient', 'agentId']) if (!value[key]) delete value[key];
        value.port = Number(value.port || 465);
      }
      if (kind === 'test') value = { ...value, scheduledAt: value.scheduledAt ? new Date(value.scheduledAt).toISOString() : undefined };
      const result = await requestJson('/api/notifications/center' + (action ? '/action' : ''), {
        method: action ? 'POST' : 'PUT', timeoutMs: 32000,
        body: JSON.stringify(action ? { ...value, kind } : { version: data.version, kind, value, remove, reset: value.reset === true }),
      });
      const problems = result.outcomes?.filter((r) => !success(r)).map((r) => names[r.channel] + ' · ' + (r.error || label(r))) || [];
      if (result.preflight) { setError('本次未发送。' + problems.join(' ')); return false; }
      let refreshError = '';
      try { await reload(); } catch { refreshError = ' 数据刷新失败，请手动刷新。'; }
      if (result.scheduled) { setNote('已加入定时任务。' + refreshError); return true; }
      if (action && !result.delivered && !result.outcomes?.some((r) => r.status === 'retrying')) {
        setError((problems.join(' ') || '未受理，请在消息记录查看投递详情。') + refreshError); return false;
      }
      const summary = problems.length ? (result.delivered ? '部分渠道已受理。' : '已安排自动重试。') + problems.join(' ')
        : action ? '操作完成，可在消息记录查看结果。' : '配置已保存。';
      setNote(summary + refreshError);
      return true;
    } catch (err) { setError(err instanceof SyntaxError ? '服务账号 JSON 格式有误。' : err.message); return false; }
    finally { setBusy(false); }
  }
  const records = data.records.filter((r) => (!status || r.results.some(failed)) &&
    [r.title, r.caller, r.category, ...r.results.map((i) => i.user)].join(' ').toLowerCase().includes(query.trim().toLowerCase()));
  return <div className="nc-stack nc-center">
    <div className="nc-row"><strong>{({ overview: '通知概览', channels: '渠道管理', rules: '通知规则', contacts: '接收人管理', timeline: '消息记录' })[tab]}</strong>
      <div className="nc-actions">{tab === 'contacts' && admin && <>
        <button className="btn btn-secondary btn-sm" onClick={() => edit({ kind: 'group', title: '新建接收组', value: { members: [] } })}>新建接收组</button>
        <button className="btn btn-secondary btn-sm" onClick={() => edit({ kind: 'contact', title: '新增接收人', value: {} })}>新增接收人</button></>}
        <button className="btn btn-primary btn-sm" onClick={() => data.contacts.length ? send('app', data.contacts[0].user, false) : go('contacts')} disabled={!data.contacts.length && tab === 'contacts'}>{data.contacts.length ? '发送通知' : '先绑定接收人'}</button>
      </div>
    </div>
    {note && <span role="status">{note}</span>}{error && !editor && <strong role="alert">{error}</strong>}
    {tab === 'overview' && <Overview data={data} inspect={inspect} go={(id, filter) => { setStatus(filter); go(id); }} />}
    {['overview', 'channels'].includes(tab) && <div className="nc-grid">{data.channels.map((c) => {
      const Icon = icons[c.id];
      const list = data.records.flatMap((r) => r.results).filter((r) => r.channel === c.id);
      const issue = list.find(failed);
      const blocked = unavailable(c);
      const bound = data.contacts.filter((item) => !bindingNeeded(c, item)).length;
      const check = checks[c.id]?.version === data.version ? checks[c.id] : null;
      const latest = list.find((item) => failed(item) || success(item));
      const checkedLast = check && (!latest?.at || Date.parse(check.at) > Date.parse(latest.at));
      const state = blocked || (checkedLast ? check.passed ? '检测通过' : '检测异常'
        : latest && failed(latest) ? '最近投递异常' : latest ? '最近已受理' : '待检测');
      const warning = !blocked && (checkedLast ? !check.passed : latest && failed(latest));
      const hint = !blocked && !bound ? '请先' + (data.contacts.length ? '为接收人绑定' + c.binding : '添加接收人') : '';
      return <section key={c.id} className="panel"><div className="panel-head"><span className="panel-title"><Icon size={16} />{names[c.id]}</span>
        <span className={'nc-state' + (warning ? ' is-warning' : !blocked && (checkedLast || latest) ? ' is-ready' : '')}>{state}</span></div>
        <div className="panel-body nc-stack">
          <div className="cell-stack"><span>{channelHint(c)}</span>
            <small>已入箱或提交 {list.filter(success).length} · 异常 {list.filter(failed).length} · 最近 {list[0] ? formatDateTime(list[0].at) : '暂无记录'}</small>
            {c.binding && <small>已绑定 {bound} / {data.contacts.length} 位接收人</small>}
          </div>
          {check && <span className="nc-check" role="status">{formatDateTime(check.at)} · {check.message}</span>}
          {warning && !checkedLast && latest.error && <small>{latest.error}</small>}
          {hint && <small>{hint}</small>}
          <div className="nc-actions">{admin && <button className="btn btn-secondary btn-sm" onClick={() => edit({ kind: 'channel', title: names[c.id], value: c })}>配置</button>}
            <button className="btn btn-secondary btn-sm" title={blocked || '检测连接，不发送消息'} disabled={Boolean(blocked || checking)} onClick={() => probe(c.id)}>{checking === c.id ? '检测中…' : '检测连接'}</button>
            <button className="btn btn-secondary btn-sm" title={blocked || hint || '向接收人发送真实测试消息'} disabled={Boolean(blocked || hint)} onClick={() => send(c.id)}>测试</button>
            {(!bound || (c.binding && bound < data.contacts.length)) && <button className="nc-link" onClick={() => go('contacts')}>{data.contacts.length ? '管理绑定' : '添加接收人'}</button>}
            {['app', 'cmcc'].includes(c.id) && <button className="btn btn-secondary btn-sm" onClick={() => go(c.id)}>{c.id === 'app' ? '设备与收件箱' : '会话与指令'}</button>}
            {issue && <button className="nc-link" onClick={() => inspect(data.records.find((r) => r.results.includes(issue)))}>查看异常</button>}
          </div></div></section>;
    })}</div>}
    {tab === 'rules' && <Matrix key={data.version} data={data} edit={edit} admin={admin} save={save} busy={busy} />}
    {tab === 'contacts' && <>
      {!data.contacts.length && <p>添加平台账号并绑定渠道地址后，即可创建接收组和发送测试。</p>}
      <div className="nc-grid">{[...data.contacts, ...data.groups].map((item) => <section className="panel" key={item.user ? 'user:' + item.user : 'group:' + item.name}>
        <div className="panel-head"><strong>{item.name}</strong><small>{item.user || '接收组'}</small></div>
        <div className="panel-body nc-stack">{item.members ? <span>{item.members.join('、')}</span> : Object.entries(item.bindings).map(([key, masked]) => <small key={key}>{names[key]} · {masked}</small>)}
          <div className="nc-actions"><button className="btn btn-secondary btn-sm" onClick={() => edit({ kind: item.members ? 'group' : 'contact', title: item.name, existing: true, value: item })}>查看与编辑</button>
            {item.user && <><button className="btn btn-secondary btn-sm" onClick={() => preferences(item.user)}>接收偏好</button><button className="btn btn-secondary btn-sm" onClick={() => send('app', item.user)}>测试</button></>}
          </div></div></section>)}</div>
    </>}
    {tab === 'timeline' && <section className="panel"><div className="panel-head"><div className="nc-actions">
      <input placeholder="搜索标题、来源、账号" aria-label="搜索消息" value={query} onChange={(e) => setQuery(e.target.value)} />
      <button className="btn btn-secondary btn-sm" onClick={() => setStatus(status ? '' : 'failed')}>{status ? '显示全部' : '仅看异常'}</button>
      <button className="btn btn-secondary btn-sm" onClick={() => go('records')}>渠道原始台账</button></div><small>最近 500 条 · 匹配 {records.length} 条</small></div>
      <Timeline records={records.slice(0, limit)} catalog={data.catalog} inspect={inspect} />
      {records.length > limit && <div className="nc-tl-foot"><button className="btn btn-secondary" onClick={() => setLimit(limit + 25)}>加载更多</button></div>}
    </section>}
    {editor && <Editor key={editor.kind} editor={editor} edit={edit} preferences={preferences} close={() => editor.previous ? edit(editor.previous) : setEditor(null)} data={data} save={save} admin={admin} templates={templates} busy={busy} error={error} devices={devices} />}
  </div>;
}
