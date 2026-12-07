function encodeChunk(data) {
  const bytes = new Uint8Array(data);
  if (bytes.toBase64) return bytes.toBase64();
  let characters = '';
  for (let offset = 0; offset < bytes.length; offset += 16_384) {
    characters += String.fromCharCode(...bytes.subarray(offset, offset + 16_384));
  }
  return btoa(characters);
}

export function createEndpoint({ mobile, onSignal, onDisconnect }) {
  let socket;
  let port;
  let connectRequested = false;
  let requestId = 0;
  let deviceName = '';
  const pending = new Map();
  const post = (message) => port.postMessage(JSON.stringify(message));
  const canReceive = mobile || typeof window.showSaveFilePicker === 'function';

  function send(message) {
    if (mobile && port) {
      post({ type: 'signal', data: message });
      return true;
    }
    if (socket?.readyState !== WebSocket.OPEN) return false;
    socket.send(JSON.stringify(message));
    return true;
  }

  function register() {
    const os = /Windows|Mac OS|Linux/.exec(navigator.userAgent)?.[0]?.replace('Mac OS', 'Mac');
    send({ type: 'hello', name: deviceName || (os ? os + ' 电脑' : '电脑网页'), canReceive });
  }

  if (mobile) {
    window.addEventListener('message', ({ data, ports }) => {
      if (data !== 'my-file-transfer-android' || !ports[0] || port) return;
      port = ports[0];
      port.onmessage = ({ data: raw }) => {
        const message = JSON.parse(raw);
        if (message.type === 'connected') {
          deviceName = message.name;
          register();
        } else if (message.type === 'signal') {
          onSignal(message.data);
        } else if (message.type === 'disconnected') {
          connectRequested = false;
          onDisconnect(message.reason);
        } else if (message.type === 'storageResult') {
          const request = pending.get(message.requestId);
          if (!request) return;
          pending.delete(message.requestId);
          if (message.error === 'canceled') request.reject(new DOMException('已取消保存', 'AbortError'));
          else if (message.error) request.reject(new Error(message.error));
          else request.resolve();
        }
      };
      if (connectRequested) post({ type: 'connect' });
    });
  }

  function storageCall(type, id, fields = {}) {
    return new Promise((resolve, reject) => {
      const request = ++requestId;
      pending.set(request, { resolve, reject });
      try {
        post({ type, id, requestId: request, ...fields });
      } catch (error) {
        pending.delete(request);
        reject(error);
      }
    });
  }

  return {
    canReceive,
    connect() {
      if (mobile) {
        if (!connectRequested && port) post({ type: 'connect' });
        connectRequested = true;
        return;
      }
      if (socket?.readyState === WebSocket.OPEN || socket?.readyState === WebSocket.CONNECTING) return;
      const url = new URL('/api/file-transfer/ws', location.href);
      url.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
      const connection = socket = new WebSocket(url);
      connection.addEventListener('open', register);
      connection.addEventListener('message', (event) => {
        if (socket === connection) onSignal(JSON.parse(event.data));
      });
      connection.addEventListener('close', ({ code }) => {
        if (socket !== connection) return;
        socket = undefined;
        onDisconnect(code === 4001 ? 'session' : 'network');
      });
    },
    send,
    disconnect() {
      if (mobile && port) post({ type: 'disconnect' });
      connectRequested = false;
      const connection = socket;
      socket = undefined;
      connection?.close();
    },
    async openFile(name, size) {
      if (mobile) {
        const id = crypto.randomUUID();
        await storageCall('open', id, { name, size });
        return {
          write: (data) => storageCall('write', id, { data: encodeChunk(data) }),
          close: () => storageCall('finish', id),
          abort: () => storageCall('abort', id),
        };
      }
      const handle = await window.showSaveFilePicker({ suggestedName: name });
      const writable = await handle.createWritable();
      return {
        write: (data) => writable.write(data),
        close: () => writable.close(),
        abort: () => writable.abort(),
      };
    },
  };
}
