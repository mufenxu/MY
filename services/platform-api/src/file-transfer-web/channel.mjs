const CHUNK_BYTES = 64 * 1024;
const BUFFER_BYTES = 512 * 1024;
const WINDOW_BYTES = 4 * 1024 * 1024;
const ACK_BYTES = 256 * 1024;

export function attachFileChannel(channel, { file, size, sink, getMaxMessageSize, onOpen, onProgress, onSaving, onSaved, onFailure }) {
  let stopped = false;
  const stop = () => { stopped = true; };
  const fail = (message) => {
    if (stopped) return;
    stop();
    onFailure(message);
  };
  const isOpen = () => !stopped && channel.readyState === 'open';

  channel.binaryType = 'arraybuffer';
  channel.addEventListener('error', () => fail('文件通道发生错误。'));
  channel.addEventListener('close', () => fail('文件通道已断开。'));

  let start = onOpen;
  if (file) {
    let chunkSize = CHUNK_BYTES;
    let sent = 0;
    let acknowledged = 0;
    let pumping = false;
    let sentEnd = false;
    async function pump() {
      if (pumping || !isOpen()) return;
      pumping = true;
      try {
        while (isOpen() && sent < size && channel.bufferedAmount < BUFFER_BYTES) {
          const end = Math.min(sent + chunkSize, size);
          if (end - acknowledged > WINDOW_BYTES) break;
          const chunk = await file.slice(sent, end).arrayBuffer();
          if (!isOpen()) return;
          if (chunk.byteLength !== end - sent) throw new Error('short read');
          channel.send(chunk);
          sent = end;
        }
        if (isOpen() && sent === size && !sentEnd) {
          channel.send('end');
          sentEnd = true;
        }
      } catch {
        fail('文件读取或发送失败。');
      } finally {
        pumping = false;
      }
    }

    channel.bufferedAmountLowThreshold = BUFFER_BYTES / 2;
    channel.addEventListener('bufferedamountlow', pump);
    channel.addEventListener('message', ({ data }) => {
      const bytes = typeof data === 'string' && /^\d{1,16}$/.test(data) ? Number(data) : -1;
      if (stopped) return;
      if (!Number.isSafeInteger(bytes) || bytes <= acknowledged || bytes > sent) {
        fail('收到无效的保存进度。');
        return;
      }
      acknowledged = bytes;
      onProgress(bytes);
      void pump();
    });
    start = () => {
      const limit = getMaxMessageSize?.();
      if (limit > 0) chunkSize = Math.min(CHUNK_BYTES, limit);
      onOpen();
      void pump();
    };
  } else {
    let received = 0;
    let written = 0;
    let lastAck = 0;
    let queuedChunks = 0;
    let receivedEnd = false;
    let writes = Promise.resolve();
    channel.addEventListener('message', ({ data }) => {
      if (stopped) return;
      if (data === 'end' && !receivedEnd && received === size) {
        receivedEnd = true;
        writes = writes.then(async () => {
          if (stopped) return;
          onSaving();
          await sink.close();
          stop();
          onSaved();
        }).catch(() => fail('文件保存失败。'));
        return;
      }
      if (receivedEnd || !(data instanceof ArrayBuffer) || !data.byteLength || data.byteLength > CHUNK_BYTES
        || received + data.byteLength > size || received + data.byteLength - written > WINDOW_BYTES
        || queuedChunks >= 512) {
        fail('收到的文件数据与邀请不符。');
        return;
      }
      received += data.byteLength;
      queuedChunks += 1;
      writes = writes.then(async () => {
        if (stopped) return;
        await sink.write(data);
        written += data.byteLength;
        queuedChunks -= 1;
        if (isOpen() && (written - lastAck >= ACK_BYTES || written === size)) {
          channel.send(String(written));
          lastAck = written;
          onProgress(written);
        }
      }).catch(() => fail('文件写入失败。'));
    });
  }

  if (channel.readyState === 'open') start();
  else channel.addEventListener('open', () => { if (!stopped) start(); }, { once: true });
  return stop;
}

export async function selectedPath(peer) {
  const stats = await peer.getStats();
  let pair;
  let nominated;
  for (const item of stats.values()) {
    if (item.type === 'transport' && item.selectedCandidatePairId) pair = stats.get(item.selectedCandidatePairId);
    if (item.type === 'candidate-pair' && item.nominated && item.state === 'succeeded') nominated = item;
  }
  pair ||= nominated;
  if (!pair) return '';
  const local = stats.get(pair.localCandidateId);
  const remote = stats.get(pair.remoteCandidateId);
  if (!local?.candidateType || !remote?.candidateType) return '';
  return [local, remote].some((candidate) => candidate.candidateType === 'relay') ? 'TURN 中继' : '直连';
}
