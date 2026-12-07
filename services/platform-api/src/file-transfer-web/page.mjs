import { attachFileChannel, selectedPath } from './channel.mjs';
import { createEndpoint } from './endpoint.mjs';

const params = new URLSearchParams(location.search);
const mobile = params.get('client') === 'android';
const theme = params.get('theme');
if (mobile && ['light', 'dark'].includes(theme)) document.documentElement.dataset.theme = theme;
const byId = (id) => document.getElementById(id);
const ui = {
  connection: byId('connection-status'), login: byId('login'), reconnect: byId('reconnect'),
  relayNote: byId('relay-note'), receiveNote: byId('receive-note'), fields: byId('send-fields'),
  device: byId('device'), file: byId('file'), send: byId('send'), active: byId('active'),
  fileName: byId('transfer-file'), state: byId('transfer-state'), accept: byId('accept'), cancel: byId('cancel'),
  progress: byId('progress'), progressText: byId('progress-text'), result: byId('result'),
};
byId('desktop-header').hidden = mobile;
const endpoint = createEndpoint({ mobile, onSignal, onDisconnect });
ui.receiveNote.hidden = endpoint.canReceive;

let connected = false;
let connectingTimer;
let relayAvailable = false;
let devices = [];
let outgoingFile;
let active;

function formatBytes(bytes) {
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB', 'PiB'];
  let unit = 0;
  while (bytes >= 1024 && unit < units.length - 1) {
    bytes /= 1024;
    unit += 1;
  }
  return bytes.toFixed(unit ? 1 : 0) + ' ' + units[unit];
}

function result(message) {
  ui.result.textContent = message;
  ui.result.hidden = !message;
}

function renderDevices() {
  const previous = ui.device.value;
  const eligible = devices.filter((device) => device.canReceive && !device.busy);
  ui.device.replaceChildren(new Option(devices.length ? '选择设备' : '等待设备上线', ''));
  for (const device of devices) {
    const detail = device.busy ? '传输中' : device.canReceive ? device.id.slice(0, 4) : '仅可发送';
    const option = new Option(device.name + ' · ' + detail, device.id);
    option.disabled = !device.canReceive || device.busy;
    ui.device.add(option);
  }
  if (eligible.some((device) => device.id === previous)) ui.device.value = previous;
  else if (eligible.length === 1) ui.device.value = eligible[0].id;
  renderControls();
}

function renderControls() {
  ui.fields.disabled = !connected || Boolean(active || outgoingFile);
  ui.send.disabled = !ui.device.value || !ui.file.files.length;
}

function renderTransfer() {
  ui.active.hidden = !active;
  renderControls();
  if (!active) return;
  const { fileInfo, name, stage, sending, failure } = active;
  ui.fileName.textContent = fileInfo.name + ' · ' + formatBytes(fileInfo.size);
  ui.state.textContent = failure || ({
    invited: sending ? '等待 ' + name + ' 确认' : name + ' 想发给你',
    choosing: '请选择保存位置',
    connecting: '正在建立文件通道…',
    transferring: sending ? '正在发送到 ' + name : '正在接收',
    saving: '正在完成保存…',
  })[stage];
  ui.accept.hidden = sending || !['invited', 'choosing'].includes(stage) || Boolean(failure);
  ui.accept.disabled = stage === 'choosing';
  ui.cancel.textContent = !sending && ['invited', 'choosing'].includes(stage) ? '拒绝' : '取消';
  ui.cancel.disabled = stage === 'saving' || Boolean(failure);
  ui.progress.hidden = ui.progressText.hidden = !active.started;
  renderProgress();
}

function renderProgress() {
  if (!active?.started) return;
  ui.progress.max = active.fileInfo.size || 1;
  ui.progress.value = active.bytes;
  const rate = active.bytes * 1000 / Math.max(performance.now() - active.started, 500);
  ui.progressText.textContent = [
    formatBytes(active.bytes) + ' / ' + formatBytes(active.fileInfo.size),
    formatBytes(rate) + '/s',
    active.path,
  ].filter(Boolean).join(' · ');
}

function release(transfer) {
  clearTimeout(transfer.timeout);
  clearInterval(transfer.statsTimer);
  transfer.stopChannel?.();
  transfer.peer?.close();
  if (!transfer.saved) void transfer.sink?.abort().catch(() => {});
}

function finish(message) {
  const transfer = active;
  active = undefined;
  if (transfer) release(transfer);
  result(message);
  renderTransfer();
}

function fail(transfer, message) {
  if (active !== transfer || transfer.failure) return;
  transfer.failure = message;
  release(transfer);
  renderTransfer();
  if (!endpoint.send({ type: 'fail', id: transfer.id })) finish(message);
}

function watch(transfer, delay, message) {
  clearTimeout(transfer.timeout);
  transfer.timeout = setTimeout(() => fail(transfer, message), delay);
}

function bindChannel(transfer, channel) {
  if (active !== transfer || transfer.stopChannel || channel.label !== 'file') {
    channel.close();
    return;
  }
  const stalled = '传输长时间没有进展，请检查网络或保存位置后重试。';
  const updatePath = async () => {
    const path = await selectedPath(transfer.peer).catch(() => '');
    if (active !== transfer || !path) return;
    transfer.path = path;
    renderProgress();
  };
  transfer.stopChannel = attachFileChannel(channel, {
    file: transfer.file,
    size: transfer.fileInfo.size,
    sink: transfer.sink,
    getMaxMessageSize: () => transfer.peer.sctp?.maxMessageSize,
    onOpen() {
      transfer.started = performance.now();
      transfer.stage = 'transferring';
      watch(transfer, 90_000, stalled);
      void updatePath();
      transfer.statsTimer = setInterval(updatePath, 2_000);
      renderTransfer();
    },
    onProgress(bytes) {
      transfer.bytes = bytes;
      watch(transfer, 90_000, stalled);
      if (performance.now() - (transfer.lastRender || 0) > 200 || bytes === transfer.fileInfo.size) {
        transfer.lastRender = performance.now();
        renderProgress();
      }
    },
    onSaving() {
      transfer.stage = 'saving';
      renderTransfer();
    },
    onSaved() {
      transfer.saved = true;
      if (active !== transfer) return;
      watch(transfer, 15_000, '文件已保存，等待发送端确认超时。');
      endpoint.send({ type: 'complete', id: transfer.id });
    },
    onFailure(message) { fail(transfer, message); },
  });
}

function signal(transfer, message) {
  if (active === transfer && !transfer.failure) endpoint.send({ ...message, id: transfer.id });
}

async function localDescription(transfer, type) {
  const peer = transfer.peer;
  const description = await (type === 'offer' ? peer.createOffer() : peer.createAnswer());
  await peer.setLocalDescription(description);
  signal(transfer, { type, sdp: peer.localDescription.sdp });
  transfer.localDescriptionSent = true;
  for (const candidate of transfer.localCandidates.splice(0)) signal(transfer, { type: 'ice', candidate });
}

async function negotiate(transfer, message) {
  if (active !== transfer || transfer.failure) return;
  if (message.type === 'accepted') {
    const peer = new RTCPeerConnection({ iceServers: message.iceServers });
    transfer.peer = peer;
    transfer.stage = 'connecting';
    watch(transfer, 45_000, relayAvailable
      ? '文件通道连接超时，请检查网络和 TURN 服务。'
      : '未能直连，请检查网络或配置 TURN 中继。');
    renderTransfer();
    peer.addEventListener('icecandidate', ({ candidate }) => {
      if (!candidate) return;
      const value = candidate.toJSON();
      if (transfer.localDescriptionSent) signal(transfer, { type: 'ice', candidate: value });
      else transfer.localCandidates.push(value);
    });
    peer.addEventListener('connectionstatechange', () => {
      if (peer.connectionState === 'failed') fail(transfer, '无法建立或维持文件通道。');
    });
    if (transfer.sending) {
      bindChannel(transfer, peer.createDataChannel('file', { ordered: true }));
      await localDescription(transfer, 'offer');
    } else {
      peer.addEventListener('datachannel', ({ channel }) => bindChannel(transfer, channel));
    }
    return;
  }
  const peer = transfer.peer;
  if (!peer) return;
  if (message.type === 'offer' || message.type === 'answer') {
    await peer.setRemoteDescription({ type: message.type, sdp: message.sdp });
    for (const candidate of transfer.remoteCandidates.splice(0)) await peer.addIceCandidate(candidate);
    if (message.type === 'offer') await localDescription(transfer, 'answer');
  } else if (message.type === 'ice') {
    if (peer.remoteDescription) await peer.addIceCandidate(message.candidate);
    else transfer.remoteCandidates.push(message.candidate);
  }
}

function onSignal(message) {
  if (message.type === 'welcome') {
    clearTimeout(connectingTimer);
    connected = true;
    relayAvailable = message.relayAvailable;
    ui.connection.textContent = '已连接 MY';
    ui.relayNote.hidden = relayAvailable;
    ui.reconnect.hidden = true;
    renderControls();
  } else if (message.type === 'devices') {
    devices = message.devices;
    renderDevices();
  } else if (message.type === 'invited' || message.type === 'invitation') {
    const sending = message.type === 'invited';
    active = {
      id: message.id, name: message.name, fileInfo: message.file,
      file: sending ? outgoingFile : undefined, sending, stage: 'invited', bytes: 0,
      signals: Promise.resolve(), localCandidates: [], remoteCandidates: [],
    };
    outgoingFile = undefined;
    result('');
    renderTransfer();
  } else if (message.type === 'inviteError' && outgoingFile) {
    outgoingFile = undefined;
    result(message.message);
    renderControls();
  } else if (active && message.id === active.id) {
    const transfer = active;
    if (message.type === 'ended') {
      if (message.status === 'completed') {
        const path = transfer.path ? ' · ' + transfer.path : '';
        if (transfer.sending) ui.file.value = '';
        finish(transfer.fileInfo.name + (transfer.sending ? ' 已送达' : ' 已保存') + path);
      } else {
        finish(transfer.saved ? '文件已保存，发送端确认中断。' : transfer.failure || ({
          rejected: '接收方已拒绝传输。',
          canceled: '传输已取消。',
          offline: '对方已离线，传输结束。',
          expired: '邀请或传输已超时。',
          failed: '对方中止了传输。',
        })[message.status]);
      }
    } else {
      transfer.signals = transfer.signals.then(() => negotiate(transfer, message))
        .catch(() => fail(transfer, '文件通道协商失败，请重试。'));
    }
  }
}

function onDisconnect(reason) {
  clearTimeout(connectingTimer);
  connected = false;
  outgoingFile = undefined;
  devices = [];
  renderDevices();
  if (active) finish(active.saved ? '文件已保存，发送端确认中断。' : '连接已断开，传输结束。');
  ui.connection.textContent = reason === 'session' ? '登录会话已失效，请重新登录。' : '与 MY 的连接已断开。';
  ui.reconnect.hidden = reason === 'session';
  ui.login.hidden = mobile;
  if (reason === 'session' && mobile) ui.connection.textContent = '登录会话已失效，请返回 MY 重新登录。';
}

function connect() {
  if (!window.RTCPeerConnection) {
    ui.connection.textContent = mobile ? '请更新 Android 系统 WebView 后重试。' : '请使用最新版 Chrome 或 Edge。';
    return;
  }
  ui.connection.textContent = '正在连接 MY…';
  ui.reconnect.hidden = ui.login.hidden = true;
  connectingTimer = setTimeout(() => {
    endpoint.disconnect();
    onDisconnect('network');
  }, 15_000);
  endpoint.connect();
}

ui.reconnect.addEventListener('click', connect);
ui.device.addEventListener('change', renderControls);
ui.file.addEventListener('change', renderControls);
ui.send.addEventListener('click', () => {
  outgoingFile = ui.file.files[0];
  const { name, size } = outgoingFile;
  result('正在发送邀请…');
  if (!endpoint.send({ type: 'invite', to: ui.device.value, file: { name, size } })) onDisconnect('network');
  renderControls();
});
ui.accept.addEventListener('click', async () => {
  const transfer = active;
  transfer.stage = 'choosing';
  renderTransfer();
  try {
    const sink = await endpoint.openFile(transfer.fileInfo.name, transfer.fileInfo.size);
    if (active !== transfer || transfer.failure) {
      await sink.abort();
      return;
    }
    transfer.sink = sink;
    transfer.stage = 'connecting';
    if (!endpoint.send({ type: 'accept', id: transfer.id })) onDisconnect('network');
  } catch (error) {
    if (active !== transfer) return;
    transfer.stage = 'invited';
    if (error.name !== 'AbortError') result('无法打开保存位置，请重新选择。');
  }
  renderTransfer();
});
ui.cancel.addEventListener('click', () => {
  const rejecting = !active.sending && ['invited', 'choosing'].includes(active.stage);
  if (!endpoint.send({ type: rejecting ? 'reject' : 'cancel', id: active.id })) onDisconnect('network');
});
window.addEventListener('pagehide', () => {
  if (active) release(active);
  endpoint.disconnect();
});
window.addEventListener('pageshow', ({ persisted }) => {
  if (persisted && !mobile) location.reload();
});
connect();
