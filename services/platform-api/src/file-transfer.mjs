import { createHmac, randomUUID } from 'node:crypto';
import { WebSocket, WebSocketServer } from 'ws';

export const FILE_TRANSFER_PAGE = '/console/file-transfer';
export const FILE_TRANSFER_SOCKET = '/api/file-transfer/ws';

const INVITE_TIMEOUT_MS = 90_000;
const TRANSFER_TIMEOUT_MS = 2 * 60 * 60_000;
const TURN_TTL_SECONDS = 3 * 60 * 60;
const HEARTBEAT_MS = 25_000;
const MAX_ACCOUNT_DEVICES = 8;
const MAX_CONNECTIONS = 256;

export function readFileTransferIceConfig(env = process.env) {
  const urls = [...new Set(String(env.PLATFORM_FILE_TRANSFER_ICE_URLS || '').split(',').map((url) => url.trim()).filter(Boolean))];
  const turnSecret = env.PLATFORM_FILE_TRANSFER_TURN_SECRET || '';
  const endpoint = '(?:[a-z0-9.-]+|\\[[0-9a-f:.]+\\])(?::[0-9]{1,5})?';
  const stun = new RegExp(`^stun[s]?:${endpoint}$`, 'i');
  const turn = new RegExp(`^turn[s]?:${endpoint}(?:\\?transport=(?:udp|tcp))?$`, 'i');
  const stunUrls = urls.filter((url) => stun.test(url));
  let turnUrls = urls.filter((url) => turn.test(url));
  if (urls.length !== stunUrls.length + turnUrls.length || (turnUrls.length && turnSecret.trim().length < 32)) {
    console.warn('文件快传 ICE 配置不完整，请检查地址格式和 TURN 共享密钥。已停用 TURN。');
    turnUrls = [];
  }
  return { stunUrls, turnUrls, turnSecret };
}

function iceServersFor({ stunUrls, turnUrls, turnSecret }, deviceId) {
  const iceServers = [];
  if (stunUrls.length) iceServers.push({ urls: stunUrls });
  if (turnUrls.length) {
    const username = `${Math.floor(Date.now() / 1000) + TURN_TTL_SECONDS}:${deviceId}`;
    const credential = createHmac('sha1', turnSecret).update(username).digest('base64');
    iceServers.push({ urls: turnUrls, username, credential });
  }
  return iceServers;
}

function cleanLabel(value, maxLength) {
  if (typeof value !== 'string') return '';
  return value.replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]/g, '').trim().slice(0, maxLength);
}

function cleanFile(file) {
  const name = cleanLabel(file?.name, 180).replace(/[<>:"/\\|?*]/g, '_').replace(/[. ]+$/, '');
  if (!name || !Number.isSafeInteger(file?.size) || file.size < 0) return null;
  return { name, size: file.size };
}

function signalPayload(message) {
  const { type, sdp, candidate } = message;
  if ((type === 'offer' || type === 'answer') && typeof sdp === 'string' && sdp.length > 0 && sdp.length <= 24_000) {
    return { type, sdp };
  }
  if (type === 'ice' && typeof candidate?.candidate === 'string' && candidate.candidate.length <= 2_000
    && (candidate.sdpMid === null || (typeof candidate.sdpMid === 'string' && candidate.sdpMid.length <= 32))
    && (candidate.sdpMLineIndex === null || candidate.sdpMLineIndex === 0)) {
    return { type, candidate: { candidate: candidate.candidate, sdpMid: candidate.sdpMid, sdpMLineIndex: candidate.sdpMLineIndex } };
  }
  return null;
}

export function createFileTransferHub({ iceConfig = readFileTransferIceConfig(), isSessionActive = async () => true } = {}) {
  const wss = new WebSocketServer({ noServer: true, maxPayload: 32 * 1024, perMessageDeflate: false });
  const accounts = new Map();
  const transfers = new Map();
  let closed = false;

  function send(device, message) {
    if (device.socket.readyState !== WebSocket.OPEN) return;
    if (device.socket.bufferedAmount > 256 * 1024) {
      device.socket.terminate();
      return;
    }
    device.socket.send(JSON.stringify(message));
  }

  function publishDevices(group) {
    const devices = [...group.values()].filter((device) => device.name && device.socket.readyState === WebSocket.OPEN);
    for (const device of devices) {
      send(device, {
        type: 'devices',
        devices: devices.filter((other) => other !== device).map((other) => ({
          id: other.id, name: other.name, native: other.native, canReceive: other.canReceive, busy: Boolean(other.transfer),
        })),
      });
    }
  }

  function end(transfer, status) {
    if (!transfers.delete(transfer.id)) return;
    for (const device of [transfer.sender, transfer.receiver]) {
      device.transfer = null;
      send(device, { type: 'ended', id: transfer.id, status });
    }
    publishDevices(transfer.sender.group);
  }

  function handleInvite(device, message) {
    const file = cleanFile(message.file);
    const receiver = device.group.get(message.to);
    const available = receiver && receiver !== device && receiver.canReceive
      && receiver.socket.readyState === WebSocket.OPEN && !receiver.transfer && !device.transfer;
    if (!file || !available) {
      send(device, { type: 'inviteError', message: '设备暂时无法接收，请重新选择。' });
      return;
    }
    const transfer = { id: randomUUID(), sender: device, receiver, expiresAt: Date.now() + INVITE_TIMEOUT_MS };
    device.transfer = transfer;
    receiver.transfer = transfer;
    transfers.set(transfer.id, transfer);
    send(device, { type: 'invited', id: transfer.id, name: receiver.name, file });
    send(receiver, { type: 'invitation', id: transfer.id, name: device.name, file });
    publishDevices(device.group);
  }

  function handleMessage(device, message) {
    if (message?.type === 'hello' && !device.name) {
      device.name = cleanLabel(message.name, 48) || (device.native ? 'Android 手机' : '电脑网页');
      device.canReceive = message.canReceive === true;
      send(device, { type: 'welcome', relayAvailable: Boolean(iceConfig.turnUrls.length) });
      publishDevices(device.group);
      return;
    }
    if (!device.name) return;
    if (message?.type === 'invite') {
      handleInvite(device, message);
      return;
    }
    const transfer = device.transfer;
    if (!transfer || message?.id !== transfer.id) return;
    if (Date.now() >= transfer.expiresAt) {
      end(transfer, 'expired');
      return;
    }
    const sending = device === transfer.sender;
    const other = sending ? transfer.receiver : transfer.sender;
    if (message.type === 'cancel' || message.type === 'fail') {
      end(transfer, message.type === 'fail' ? 'failed' : 'canceled');
      return;
    }
    if (!transfer.accepted) {
      if (sending) return;
      if (message.type === 'reject') {
        end(transfer, 'rejected');
      } else if (message.type === 'accept') {
        transfer.accepted = true;
        transfer.expiresAt = Date.now() + TRANSFER_TIMEOUT_MS;
        for (const participant of [transfer.receiver, transfer.sender]) {
          send(participant, { type: 'accepted', id: transfer.id, iceServers: iceServersFor(iceConfig, participant.id) });
        }
      }
      return;
    }
    if (message.type === 'complete' && !sending && transfer.answered) {
      end(transfer, 'completed');
      return;
    }
    const signal = signalPayload(message);
    if (!signal) return;
    if (signal.type === 'offer') {
      if (!sending || transfer.offered) return;
      transfer.offered = true;
    } else if (signal.type === 'answer') {
      if (sending || !transfer.offered || transfer.answered) return;
      transfer.answered = true;
    } else if (sending ? !transfer.offered : !transfer.answered) {
      return;
    }
    send(other, { ...signal, id: transfer.id });
  }

  function register(socket, session) {
    const account = session.accountId || session.sub;
    const group = accounts.get(account) || new Map();
    const device = { socket, session, group, id: randomUUID(), native: session.sessionKind === 'native_app', alive: true };
    accounts.set(account, group);
    group.set(device.id, device);
    const helloTimeout = setTimeout(() => {
      if (!device.name) socket.terminate();
    }, 10_000);
    helloTimeout.unref();
    let messageCount = 0;
    let messageWindow = Date.now();
    socket.on('message', (raw, binary) => {
      const now = Date.now();
      if (now - messageWindow >= 60_000) {
        messageWindow = now;
        messageCount = 0;
      }
      if (binary || ++messageCount > 240) {
        socket.close(1008);
        return;
      }
      let message;
      try { message = JSON.parse(raw); } catch { socket.close(1007); return; }
      handleMessage(device, message);
    });
    socket.on('pong', () => { device.alive = true; });
    socket.on('error', () => socket.terminate());
    socket.once('close', () => {
      clearTimeout(helloTimeout);
      group.delete(device.id);
      if (device.transfer) end(device.transfer, 'offline');
      else publishDevices(group);
      if (!group.size) accounts.delete(account);
    });
  }

  const heartbeat = setInterval(() => {
    const now = Date.now();
    for (const transfer of transfers.values()) {
      if (now >= transfer.expiresAt) end(transfer, 'expired');
    }
    for (const group of accounts.values()) {
      for (const device of group.values()) {
        if (!device.alive) {
          device.socket.terminate();
          continue;
        }
        if (device.socket.readyState !== WebSocket.OPEN) continue;
        device.alive = false;
        device.socket.ping();
        if (!device.checkingSession) {
          device.checkingSession = true;
          Promise.resolve().then(() => isSessionActive(device.session)).then(
            (active) => { if (!active) device.socket.close(4001); },
            () => device.socket.close(1011),
          ).finally(() => { device.checkingSession = false; });
        }
      }
    }
  }, HEARTBEAT_MS);
  heartbeat.unref();

  return {
    upgrade(req, socket, head, session) {
      const group = accounts.get(session.accountId || session.sub);
      if (closed || group?.size >= MAX_ACCOUNT_DEVICES || wss.clients.size >= MAX_CONNECTIONS) {
        socket.end('HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
        return;
      }
      wss.handleUpgrade(req, socket, head, (ws) => register(ws, session));
    },
    close() {
      closed = true;
      clearInterval(heartbeat);
      for (const socket of wss.clients) socket.terminate();
      wss.close();
    },
  };
}
