const fs = require('node:fs');
const path = require('node:path');

const logoCid = 'my-brand-logo@my-platform';
const logo = fs.readFileSync(path.join(__dirname, 'assets', 'brand-logo.png'));
const font = '-apple-system,BlinkMacSystemFont,Segoe UI,Microsoft YaHei,sans-serif';
const paragraphStyle = 'margin:0;color:#637083;font-size:14px;line-height:1.9;overflow-wrap:anywhere;';

function contentToText(content, maxLength = 4096) {
  const parts = [content.title, content.summary];
  for (const block of content.blocks || []) {
    if (block.type === 'text') parts.push(block.text);
    if (block.type === 'markdown') parts.push(block.markdown);
    if (block.type === 'keyValue') parts.push(...block.items.map((item) => `${item.key}: ${item.value}`));
    if (block.type === 'list') parts.push(...block.items.map((item) => `${item.title} ${item.description}`.trim()));
    if (block.type === 'progress') parts.push(`${block.label} ${block.value}%`.trim());
  }
  return parts.filter(Boolean).join('\n').slice(0, maxLength);
}

function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, (character) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
  })[character]);
}

function linkUrl(value, allowApp = false) {
  try {
    const url = new URL(value);
    if (url.username || url.password) return '';
    return url.protocol === 'https:' || (allowApp && url.protocol === 'mycontrol:') ? url.href : '';
  } catch { return ''; }
}

function inlineMarkdown(text) {
  const tokens = /`([^`\n]+)`|\*\*([^*\n]+)\*\*|\[([^\]\n]+)\]\(([^\s)]+)\)/g;
  let html = '';
  let offset = 0;
  for (const match of text.matchAll(tokens)) {
    html += escapeHtml(text.slice(offset, match.index));
    if (match[1]) html += `<code style="font-family:Consolas,monospace;background:#eff5ff;color:#253d61;padding:2px 4px;border-radius:3px;">${escapeHtml(match[1])}</code>`;
    else if (match[2]) html += `<strong style="color:#172131;">${escapeHtml(match[2])}</strong>`;
    else {
      const url = linkUrl(match[4]);
      html += url ? `<a href="${escapeHtml(url)}" style="color:#236de9;">${escapeHtml(match[3])}</a>` : escapeHtml(match[0]);
    }
    offset = match.index + match[0].length;
  }
  return html + escapeHtml(text.slice(offset));
}

function markdown(text) {
  let code = null;
  const sections = [];
  const codeBlock = () => `<pre style="margin:12px 0;padding:14px;background:#f3f6fb;border-radius:8px;white-space:pre-wrap;overflow-wrap:anywhere;font-size:12px;color:#334155;">${escapeHtml(code.join('\n'))}</pre>`;
  for (const line of String(text).split(/\r?\n/)) {
    if (/^\s*```/.test(line)) {
      if (code) { sections.push(codeBlock()); code = null; }
      else code = [];
    } else if (code) code.push(line);
    else {
      const heading = line.match(/^\s{0,3}#{1,6}\s+(.+)/);
      const content = heading ? heading[1] : line.replace(/^\s*[-*+]\s+/, '• ').replace(/^\s*>\s?/, '');
      sections.push(heading
        ? `<h3 style="margin:16px 0 7px;font-size:16px;line-height:1.6;color:#172131;">${inlineMarkdown(content)}</h3>`
        : `<div style="${paragraphStyle}">${inlineMarkdown(content) || '<br>'}</div>`);
    }
  }
  if (code) sections.push(codeBlock());
  return sections.join('');
}

function renderBlock(block) {
  if (block.type === 'text') return `<p style="${paragraphStyle}">${escapeHtml(block.text).replace(/\r?\n/g, '<br>')}</p>`;
  if (block.type === 'markdown') return markdown(block.markdown);
  if (block.type === 'keyValue') {
    const rows = block.items.map((item) => `<tr><td style="padding:13px 14px 13px 0;border-bottom:1px solid #e6ebf2;color:#637083;font-size:12px;width:32%;vertical-align:top;">${escapeHtml(item.key)}</td><td style="padding:13px 0;border-bottom:1px solid #e6ebf2;font-size:13px;color:#172131;vertical-align:top;overflow-wrap:anywhere;">${escapeHtml(item.value).replace(/\r?\n/g, '<br>')}</td></tr>`).join('');
    return `<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="width:100%;table-layout:fixed;border-collapse:collapse;border-top:1px solid #e6ebf2;">${rows}</table>`;
  }
  if (block.type === 'list') return `<ul style="margin:0;padding-left:20px;">${block.items.map((item) => `<li style="padding:7px 0;color:#172131;font-size:13px;line-height:1.8;"><strong>${escapeHtml(item.title)}</strong>${item.description ? `<br><span style="color:#637083;">${escapeHtml(item.description).replace(/\r?\n/g, '<br>')}</span>` : ''}</li>`).join('')}</ul>`;
  if (block.type === 'image') {
    const url = linkUrl(block.url);
    return url ? `<img src="${escapeHtml(url)}" alt="${escapeHtml(block.alt)}" width="100%" style="display:block;max-width:100%;height:auto;border:0;border-radius:10px;">` : '';
  }
  if (block.type === 'progress') {
    const value = Math.min(100, Math.max(0, Number(block.value) || 0));
    return `<p style="${paragraphStyle}">${escapeHtml(block.label || '完成进度')} <strong style="color:#172131;">${value}%</strong></p><table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="width:100%;margin-top:9px;background:#eaf0fa;border-radius:4px;"><tr>${value > 0 ? `<td width="${value}%" height="7" style="background:#236de9;border-radius:4px;font-size:0;line-height:0;">&nbsp;</td>` : ''}${value < 100 ? `<td width="${100 - value}%" height="7" style="font-size:0;line-height:0;">&nbsp;</td>` : ''}</tr></table>`;
  }
  if (block.type === 'attachment') {
    const url = linkUrl(block.url);
    return url ? `<p style="${paragraphStyle}">附件：<a href="${escapeHtml(url)}" style="color:#236de9;text-decoration:underline;">${escapeHtml(block.fileName)}</a></p>` : '';
  }
  return '';
}

function renderNotificationEmail(input, categoryInfo) {
  const { content, actions = [], priority } = input;
  const [group, label] = categoryInfo || ['MY 统一平台', input.category === 'system.test' ? '测试通知' : '通知提醒'];
  const important = priority === 'high' || priority === 'critical';
  const blocks = (content.blocks || []).map(renderBlock).filter(Boolean)
    .map((html) => `<tr><td style="padding-top:22px;">${html}</td></tr>`).join('');
  const links = actions.map((action) => ({ ...action, url: linkUrl(action.deepLink, true) })).filter((action) => action.url);
  const buttons = links.map((action, index) => `<tr><td align="center" style="padding-top:${index ? 12 : 26}px;"><a href="${escapeHtml(action.url)}" style="display:block;padding:14px 20px;background:${index ? '#eff5ff' : '#236de9'};color:${index ? '#236de9' : '#ffffff'};border-radius:11px;font-size:13px;line-height:20px;font-weight:600;text-align:center;text-decoration:none;">${escapeHtml(action.label)} &nbsp;↗</a></td></tr>`).join('');
  const summary = content.kind === 'markdown' ? markdown(content.summary) : `<p style="${paragraphStyle}">${escapeHtml(content.summary).replace(/\r?\n/g, '<br>')}</p>`;
  const html = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="light"><title>${escapeHtml(content.title)}</title>
<style>body,table,td,a{-webkit-text-size-adjust:100%;}table{mso-table-lspace:0;mso-table-rspace:0;}@media(max-width:440px){.mail-padding{padding:25px 21px!important;}.mail-heading{font-size:24px!important;}.mail-brand{font-size:13px!important;}.mail-category{font-size:10px!important;}}</style></head>
<body style="margin:0;padding:0;background:#f3f6fb;font-family:${font};color:#172131;">
<div style="display:none;max-height:0;overflow:hidden;mso-hide:all;">${escapeHtml(content.summary.slice(0, 120))}</div>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="width:100%;background:#f3f6fb;"><tr><td align="center" style="padding:28px 12px;">
<!--[if mso]><table role="presentation" width="596" cellpadding="0" cellspacing="0"><tr><td><![endif]-->
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="width:100%;max-width:596px;"><tr><td class="mail-padding" style="padding:30px 36px 27px;background:#ffffff;border:1px solid #e6ebf2;border-radius:22px;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="width:100%;table-layout:fixed;">
<tr><td width="60" style="width:60px;vertical-align:middle;"><img src="cid:${logoCid}" alt="MY" width="48" height="48" style="display:block;width:48px;height:48px;border:0;"></td><td class="mail-brand" style="font-size:14px;font-weight:600;line-height:1.6;vertical-align:middle;">MY 统一平台<br><span style="font-size:9px;letter-spacing:1.4px;color:#637083;">MY PLATFORM</span></td><td class="mail-category" style="width:32%;font-size:11px;color:#637083;text-align:right;vertical-align:middle;overflow-wrap:anywhere;">${escapeHtml(group)}<br>${escapeHtml(label)}</td></tr>
</table>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="width:100%;table-layout:fixed;">
<tr><td align="center" style="padding-top:34px;"><table role="presentation" cellpadding="0" cellspacing="0"><tr><td width="48" height="48" align="center" style="width:48px;height:48px;border-radius:50%;background:#eff5ff;color:#236de9;font-size:23px;font-weight:600;">${important ? '!' : 'i'}</td></tr></table></td></tr>
<tr><td align="center" style="padding-top:18px;"><h1 class="mail-heading" style="margin:0;font-size:28px;line-height:1.45;font-weight:600;letter-spacing:-.5px;overflow-wrap:anywhere;">${escapeHtml(content.title)}</h1>${important ? '<p style="margin:9px 0 0;font-size:11px;color:#637083;">重要通知 · 请及时查看</p>' : ''}</td></tr>
${content.summary ? `<tr><td style="padding-top:15px;">${summary}</td></tr>` : ''}
${blocks}${buttons}
${links.some((action) => action.url.startsWith('mycontrol:')) ? '<tr><td align="center" style="padding-top:12px;color:#637083;font-size:11px;line-height:1.8;">App 内链接需要已安装 MY；若无法跳转，请在 MY 通知中心查看。</td></tr>' : ''}
<tr><td align="center" style="padding-top:31px;"><table role="presentation" width="100%" cellpadding="0" cellspacing="0"><tr><td align="center" style="border-top:1px solid #e6ebf2;padding-top:21px;font-size:11px;font-weight:600;letter-spacing:1.2px;">MY PLATFORM</td></tr><tr><td align="center" style="padding-top:4px;color:#637083;font-size:10px;line-height:1.9;">智慧校园、考试学习、物联网与统一运维平台</td></tr></table></td></tr>
</table></td></tr><tr><td align="center" style="padding-top:17px;font-size:10px;line-height:1.9;color:#637083;"><span style="font-size:11px;letter-spacing:.6px;">pxyb.cn</span><br>此邮件由 MY 统一平台自动发送，请勿直接回复。</td></tr></table>
<!--[if mso]></td></tr></table><![endif]-->
</td></tr></table></body></html>`;
  const extras = (content.blocks || []).flatMap((block) => {
    if (block.type === 'image') return [`${block.alt}: ${block.url}`];
    if (block.type === 'attachment') return [`${block.fileName}: ${block.url}`];
    return [];
  });
  // 明文保留完整通知和链接，供不支持 HTML 的客户端使用。
  const text = [contentToText(content, Infinity), ...extras, ...links.map((action) => `${action.label}: ${action.url}`),
    'MY 统一平台 · pxyb.cn', '此邮件由 MY 统一平台自动发送，请勿直接回复。'].filter(Boolean).join('\n\n');
  return { subject: content.title, text, html, attachments: [{ filename: 'my-logo.png', content: logo, cid: logoCid, contentType: 'image/png', contentDisposition: 'inline' }] };
}

module.exports = { renderNotificationEmail, contentToText };
