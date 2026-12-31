import { useCallback, useState } from 'react';
import { Bell, CheckCircle2, ChevronRight, Mail, MessageSquare, Radio, Smartphone, Webhook, X } from 'lucide-react';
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
    <div className="panel-body nc-stack"><small>继承时沿用业务原有配置。勾选后以此表为准，清空整行并保存将停发该事件。点击事件可指定顺序、接收对象与模板。</small>
      <div className="nc-scroll"><table><thead><tr><th>事件 / 接收对象</th>{ids.map((id) => <th key={id}><label>{names[id]} <input type="checkbox" disabled={!admin || !rows.length} checked={rows.length > 0 && rows.every(([key]) => current(key).channels.includes(id))} onChange={(e) => change(rows.map(([k]) => k), [id], e.target.checked)} /></label></th>)}<th>策略</th></tr></thead>
        <tbody>{rows.map(([key, [group, title]]) => {
          const rule = current(key);
          return <tr key={key}><td><div className="nc-actions"><input type="checkbox" aria-label={title + '全部渠道'} disabled={!admin} checked={rule.channels.length === ids.length} onChange={(e) => change([key], ids, e.target.checked)} />
            <button className="nc-link cell-stack" onClick={() => edit({ kind: 'rule', title, value: rule, apply: (value) => setDraft({ ...draft, [key]: value }) })}>
              <strong>{title}</strong><small>{group} · {rule.target?.replace(/^group:/, '组 · ').replace(/^user:/, '') || (rule.inherit ? '原有配置' : '业务接收人')}</small></button></div></td>
            {ids.map((id) => <td key={id}><input type="checkbox" disabled={!admin} aria-label={title + names[id]} checked={rule.channels.includes(id)} onChange={(e) => change([key], [id], e.target.checked)} /></td>)}
            <td><button className="btn btn-secondary btn-sm" onClick={() => edit({ kind: 'rule', title, value: rule, apply: (value) => setDraft({ ...draft, [key]: value }) })}>{rule.inherit ? '继承' : !rule.channels.length ? '停发' : rule.strategy === 'fallback' ? '主备' : rule.strategy === 'ordered' ? '依次' : '同时'} <ChevronRight size={13} /></button></td></tr>;
        })}</tbody></table></div>
    </div>
  </section>;
}

function Editor({ editor, close, data, save, admin, templates, busy, error, devices }) {
  const { kind, title, existing } = editor;
  const [form, setForm] = useState(editor.value);
  const [container, setContainer] = useState(null);
  const mount = useCallback((node) => {
    setContainer(node);
    if (node && !node.open) node.showModal();
  }, []);
  const [removing, setRemoving] = useState(false);
  const update = (key, value) => setForm({ ...form, [key]: value });
  const field = (key, text, type = 'text', extra = {}) => <label className="config-field"><span>{text}</span>
    <input type={type} value={form[key] ?? ''} autoComplete={type === 'password' ? 'new-password' : 'off'} {...extra} onChange={(e) => update(key, type === 'number' ? e.target.valueAsNumber : e.target.value)} /></label>;
  const select = (key, text, items, fallback = '') => <div className="config-field"><span>{text}</span><SelectControl portalContainer={container} ariaLabel={text} options={items} value={form[key] || fallback} onChange={(value) => update(key, value)} /></div>;
  const toggle = (key, text) => <label className="nc-row"><span>{text}</span><input type="checkbox" checked={Boolean(form[key])} onChange={(e) => update(key, e.target.checked)} /></label>;
  const users = data.contacts.map((c) => ({ value: c.user, label: c.name + ' · ' + c.user }));
  const chosen = templates.find((t) => t.key === form.templateKey);
  const record = kind === 'detail' ? data.records.find((row) => row.id === form.id) || form : null;
  const submit = async (event) => {
    event.preventDefault();
    if (kind === 'rule') { editor.apply(form); close(); return; }
    if (await save(kind, form, removing)) close();
  };
  return <dialog className="nc-sheet" ref={mount} onCancel={close} aria-label={title}>
    <form className="nc-stack" onSubmit={submit}><div className="nc-row"><h2>{title}</h2><button type="button" aria-label="关闭" className="btn btn-secondary btn-sm" onClick={close}><X size={16} /></button></div>
      {kind === 'channel' && <>
        {toggle('enabled', '启用渠道')}
        <small>{form.locked ? '部署配置已停用，需先解除部署限制。' : form.configured ? '已配置，敏感信息不回显。留空保留原值。' : '尚未配置渠道凭据。'}</small>
        {form.id === 'app' && <><small>已注册 {devices.total || 0} 台设备 · {devices.pushReady || 0} 台已注册推送令牌 · {form.pushConfigured ? '已配置 FCM' : '收件箱轮询可用'}</small>
          <label className="config-field"><span>更新 Firebase 服务账号 JSON</span><textarea rows={4} value={form.accountText || ''} onChange={(e) => update('accountText', e.target.value)} /></label></>}
        {form.id === 'email' && <>{field('host', 'SMTP 服务器', 'text', { required: form.enabled })}{select('port', '加密端口', [{ value: 465, label: '465 · TLS' }, { value: 587, label: '587 · STARTTLS' }], 465)}{field('user', '发信邮箱', 'email')}{field('password', '更新授权码', 'password')}</>}
        {form.id === 'webhook' && field('endpoint', '更新 HTTPS 公网回调地址', 'password')}
        {['wecom', 'wxpusher', 'cmcc'].includes(form.id) && <small>通道凭据由部署环境托管，个人接收地址在接收人档案中绑定。</small>}
        {field('attempts', '最多投递次数（含首次）', 'number', { min: 1, max: 8, required: true })}
        {field('interval', '首次重试间隔（秒）', 'number', { min: 5, max: 3600, required: true })}
      </>}
      {kind === 'contact' && <>
        {field('name', '显示名称', 'text', { required: true })}
        {field('user', '平台账号 ID', 'text', { required: true, disabled: existing, list: 'nc-accounts' })}
        <datalist id="nc-accounts">{devices.users?.map((u) => <option key={u.userId} value={u.userId} />)}</datalist>
        <small>已有绑定不会回显。输入新值可替换，清空已修改的字段可解绑。</small>
        {['wecom', 'wxpusher', 'cmcc', 'email'].map((id) => <div key={id}>{field(id, names[id] + ({ wecom: '成员 ID', wxpusher: ' UID', cmcc: '手机号', email: '地址' })[id], id === 'email' ? 'email' : 'text', { placeholder: form.bindings?.[id] || '未绑定' })}</div>)}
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
        <div className="nc-actions">{Object.entries(names).map(([key, text]) => <label key={key}><input type="checkbox" checked={form.channels.includes(key)} onChange={(e) => update('channels', e.target.checked ? [...form.channels, key] : form.channels.filter((id) => id !== key))} /> {text}</label>)}</div>
        {field('scheduledAt', '定时发送（留空立即发送）', 'datetime-local')}{field('title', '标题', 'text', { required: true, maxLength: 80 })}{field('summary', '正文', 'text', { required: true, maxLength: 500 })}<small>确认后会通过所选渠道发送一条真实消息。</small></>}
      {record && <><small>{formatDateTime(record.createdAt)} · {record.caller}</small>
        {record.results.map((r, i) => <div className="nc-row" key={i}><span className="cell-stack"><b>{names[r.channel]} · {r.user}</b><small>{label(r)} · {r.attempts} 次 {r.error}</small>
          {r.push && <small>推送提交 {r.push.sent} · 失败 {r.push.failed} · 静默 {r.push.suppressed}</small>}</span>
          {failed(r) && <button type="button" disabled={busy} className="btn btn-secondary btn-sm" onClick={() => save('retry', { id: record.id, index: i })}>单独重试</button>}</div>)}
        <strong>投递时间线</strong>{record.history.map((h, i) => <small key={i}>{formatDateTime(h.at)} · {names[record.results[h.index].channel]} · {record.results[h.index].user} · {states[h.status]}</small>)}
      </>}
      {error && <strong role="alert">{error}</strong>}
      {!record && (admin || kind === 'test') && <div className="nc-actions">
        {existing && ['contact', 'group'].includes(kind) && <button type="button" className="btn btn-secondary" onClick={() => setRemoving(!removing)}>{removing ? '取消移除' : '移除'}</button>}
        <button className="btn btn-primary" disabled={busy || (kind === 'test' && (!form.user || !form.channels.length))} type="submit">{removing ? '确认移除' : kind === 'test' ? '确认发送' : kind === 'rule' ? '应用到矩阵' : '保存配置'}</button>
      </div>}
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
  if (!data) return <div className="nc-center">暂无通知中心数据，请检查服务连接及管理权限。</div>;
  function edit(value) { setError(''); setNote(''); setEditor(value); }
  function inspect(row) { edit({ kind: 'detail', title: row.title, value: row }); }
  function send(channel = 'app', user = data.contacts[0]?.user, test = true) {
    edit({ kind: 'test', title: test ? '测试渠道' : '发送通知', value: { test, channels: [channel], user, title: test ? '渠道测试' : '', summary: test ? '这是一条通知中心测试消息。' : '' } });
  }
  async function save(kind, value, remove = false) {
    if (busy) return false;
    setBusy(true); setError(''); setNote('');
    try {
      const action = ['retry', 'test'].includes(kind);
      if (kind === 'channel') {
        value = { ...value };
        if (value.accountText) value.account = JSON.parse(value.accountText);
        delete value.accountText;
        for (const key of ['user', 'password', 'endpoint']) if (!value[key]) delete value[key];
        value.port = Number(value.port || 465);
      }
      if (kind === 'test') value = { ...value, scheduledAt: value.scheduledAt ? new Date(value.scheduledAt).toISOString() : undefined };
      const result = await requestJson('/api/notifications/center' + (action ? '/action' : ''), {
        method: action ? 'POST' : 'PUT', timeoutMs: 32000,
        body: JSON.stringify(action ? { ...value, kind } : { version: data.version, kind, value, remove }),
      });
      await reload();
      if (result.scheduled) { setNote('已加入定时任务。'); return true; }
      if (action && !result.delivered) { setError('渠道未受理，请检查接收人、渠道状态或免打扰设置。'); return false; }
      const partial = action && Object.values(result.channels || {}).some((v) => ['failed', 'disabled', 'suppressed', 'retrying'].includes(v));
      setNote(partial ? '部分渠道未受理，请在消息记录中查看详情。' : action ? '操作完成，可在消息记录查看结果。' : '配置已保存。');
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
      return <section key={c.id} className="panel"><div className="panel-head"><span className="panel-title"><Icon size={16} />{names[c.id]}</span>
        <small>{c.locked ? '部署已停用' : !c.enabled ? '已停用' : !c.configured ? '未配置' : c.id === 'app' && !c.pushConfigured ? '收件箱轮询' : '已启用'}</small></div>
        <div className="panel-body nc-stack"><small>已入箱或提交 {list.filter(success).length} · 异常 {list.filter(failed).length} · 最近 {list[0] ? formatDateTime(list[0].at) : '暂无记录'}</small>
          <div className="nc-actions"><button className="btn btn-secondary btn-sm" onClick={() => edit({ kind: 'channel', title: names[c.id], value: c })}>配置</button>
            <button className="btn btn-secondary btn-sm" disabled={!data.contacts.length || c.locked || !c.enabled || !c.configured} onClick={() => send(c.id)}>测试</button>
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
      <div className="panel-body nc-stack">{records.slice(0, limit).map((r) => <button className="nc-row nc-link" key={r.id} onClick={() => inspect(r)}>
        <span className="cell-stack"><strong>{r.title}</strong><small>{data.catalog[r.category]?.[1] || r.category} · {formatDateTime(r.createdAt)}</small></span>
        <span className="cell-stack"><span>{r.results.filter(success).length} / {r.results.length} 已受理</span><small>{r.results.slice(0, 3).map((i) => names[i.channel] + ' ' + label(i)).join(' · ') || '规则停发'}</small></span><ChevronRight size={15} /></button>)}
        {!records.length && <small>没有匹配的消息</small>}{records.length > limit && <button className="btn btn-secondary" onClick={() => setLimit(limit + 25)}>加载更多</button>}
      </div></section>}
    {editor && <Editor editor={editor} close={() => setEditor(null)} data={data} save={save} admin={admin} templates={templates} busy={busy} error={error} devices={devices} />}
  </div>;
}
