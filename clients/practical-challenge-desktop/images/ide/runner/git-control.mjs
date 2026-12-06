// TEMPORARY SECURITY RISK: this bounded helper exposes Git TCP bytes through app-owned docker exec
// stdio. Remove when Docker offers a native per-container control channel.
import net from 'node:net';
const PORT = Number(process.env.TPI_GIT_RELAY_PORT ?? 43125),
  MAX_FRAME = 64 * 1024,
  MAX_SOCKETS = 8,
  MAX_HEADER = 32 * 1024,
  MAX_BODY = 512 * 1024 * 1024,
  MAX_REQUEST_BYTES = MAX_HEADER + MAX_BODY,
  REQUEST_TIMEOUT = 120_000,
  testLimit = (name, maximum) => {
    if (process.env.NODE_ENV !== 'test') return maximum;
    const candidate = Number(process.env[`TPI_GIT_RELAY_TEST_${name}`]);
    return Number.isSafeInteger(candidate) && candidate > 0
      ? Math.min(candidate, maximum)
      : maximum;
  },
  HEADER_LIMIT = testLimit('MAX_HEADER', MAX_HEADER),
  BODY_LIMIT = testLimit('MAX_BODY', MAX_BODY),
  DEADLINE = testLimit('TIMEOUT_MS', REQUEST_TIMEOUT);
// Git's libcurl must bypass inherited host proxies for this guest-only loopback socket.
for (const key of [
  'HTTP_PROXY',
  'HTTPS_PROXY',
  'ALL_PROXY',
  'http_proxy',
  'https_proxy',
  'all_proxy',
])
  delete process.env[key];
process.env.NO_PROXY = '127.0.0.1,localhost';
process.env.no_proxy = process.env.NO_PROXY;
// Push triggers the app may arm over the control channel (frame 11). The relay stamps the armed
// one as X-TPI-Operation on the matching push; the app-side proxy forwards it to the backend. A
// DEADLINE arm also carries the opaque upload claim, which only the app-side proxy turns into
// X-Assessment-Deadline-Upload for this push's receive advertisement and receive-pack.
const PUSH_TRIGGERS = new Set(['STUDENT', 'AUTO_PERIODIC', 'SUBMIT', 'DEADLINE']);
const UPLOAD_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const peers = new Map();
const requestStates = new Map();
const paused = new Set();
let next = 1,
  input = Buffer.alloc(0),
  relaySecret = '',
  submitPushId = '',
  armedPushTrigger = 'SUBMIT',
  deadlineUploadId = '';
function emit(kind, id, bytes = Buffer.alloc(0)) {
  const h = Buffer.alloc(9);
  h[0] = kind;
  h.writeUInt32BE(id, 1);
  h.writeUInt32BE(bytes.length, 5);
  if (!process.stdout.write(Buffer.concat([h, bytes]))) {
    for (const s of peers.values()) {
      s.pause();
      paused.add(s);
    }
  }
}
process.stdout.on('drain', () => {
  for (const s of paused) s.resume();
  paused.clear();
});
const server = net.createServer((socket) => {
  if (relaySecret === '' || peers.size >= MAX_SOCKETS) return socket.destroy();
  socket.setTimeout(DEADLINE);
  socket.on('timeout', () => socket.destroy());
  const id = next++;
  peers.set(id, socket);
  requestStates.set(id, {
    buffer: Buffer.alloc(0),
    bodyRemaining: 0,
    bodyMode: '',
    bodyBytes: 0,
    requestBytes: 0,
    requestStarted: Date.now(),
    chunkState: 'size',
    chunkRemaining: 0,
  });
  emit(1, id);
  socket.on('drain', () => emit(8, id));
  socket.on('data', (b) => {
    forwardRequestBytes(id, b);
  });
  socket.on('end', () => {
    removePeer(id);
  });
  socket.on('error', () => {
    removePeer(id);
  });
  socket.on('close', () => removePeer(id));
});

function removePeer(id) {
  if (!peers.has(id)) return;
  peers.delete(id);
  requestStates.delete(id);
  emit(3, id);
}

function emitData(id, bytes) {
  for (let i = 0; i < bytes.length; i += MAX_FRAME) emit(2, id, bytes.subarray(i, i + MAX_FRAME));
}

function forwardRequestBytes(id, bytes) {
  const socket = peers.get(id);
  const state = requestStates.get(id);
  if (!socket || !state) return;
  if (!state.timer) {
    state.requestStarted = Date.now();
    state.timer = setTimeout(() => socket.destroy(), DEADLINE);
  }
  state.requestBytes += bytes.length;
  if (state.requestBytes > MAX_REQUEST_BYTES || Date.now() - state.requestStarted > DEADLINE)
    return socket.destroy();
  state.buffer = Buffer.concat([state.buffer, bytes]);
  while (state.buffer.length > 0) {
    if (state.bodyMode === 'close') {
      if (state.bodyBytes + state.buffer.length > BODY_LIMIT) return socket.destroy();
      state.bodyBytes += state.buffer.length;
      emitData(id, state.buffer);
      state.buffer = Buffer.alloc(0);
      return;
    }
    if (state.bodyMode === 'chunked') {
      const consumed = consumeChunked(id, state);
      if (consumed === false) return socket.destroy();
      if (consumed === 0) return;
      continue;
    }
    if (state.bodyRemaining > 0) {
      const count = Math.min(state.bodyRemaining, state.buffer.length);
      state.bodyBytes += count;
      if (state.bodyBytes > BODY_LIMIT) return socket.destroy();
      emitData(id, state.buffer.subarray(0, count));
      state.buffer = state.buffer.subarray(count);
      state.bodyRemaining -= count;
      if (state.bodyRemaining === 0) finishRequest(state);
      continue;
    }
    const end = state.buffer.indexOf('\r\n\r\n');
    if (end < 0) {
      if (state.buffer.length > HEADER_LIMIT) socket.destroy();
      return;
    }
    if (end + 4 > HEADER_LIMIT) return socket.destroy();
    const raw = state.buffer.subarray(0, end + 4);
    const text = raw.toString('latin1');
    if (!/^\S+\s+\S+\s+HTTP\/1\.[01]\r\n/i.test(text) || !validHeaderLines(text))
      return socket.destroy();
    const contentLengthValues = [...text.matchAll(/^content-length:\s*(\d+)\s*$/gim)];
    const transferValues = [...text.matchAll(/^transfer-encoding:\s*([^\r\n]+)\s*$/gim)];
    if (
      contentLengthValues.length > 1 ||
      transferValues.length > 1 ||
      (contentLengthValues.length && transferValues.length)
    )
      return socket.destroy();
    if (
      /\r\n(?:x-tpi-git-relay|x-assessment-push-trigger|x-tpi-operation|x-assessment-deadline-upload|x-tpi-deadline-upload):/i.test(
        text,
      )
    )
      return socket.destroy();
    const bodyLength = contentLengthValues.length === 0 ? 0 : Number(contentLengthValues[0][1]);
    if (!Number.isSafeInteger(bodyLength) || bodyLength < 0 || bodyLength > BODY_LIMIT)
      return socket.destroy();
    let bodyMode = '';
    if (transferValues.length) {
      if (transferValues[0][1].trim().toLowerCase() !== 'chunked') return socket.destroy();
      bodyMode = 'chunked';
    } else if (!contentLengthValues.length && !/^(?:GET|HEAD)\s/i.test(text)) bodyMode = 'close';
    const submitHeaders = [...text.matchAll(/^x-tpi-submit-id:\s*([A-Za-z0-9_-]{16,64})\s*$/gim)];
    const submitId = submitHeaders[0]?.[1] ?? '';
    if (submitHeaders.length > 1 || (/\r\nx-tpi-submit-id:/i.test(text) && submitId === ''))
      return socket.destroy();
    if (submitId !== '' && submitId !== submitPushId) return socket.destroy();
    const receivePack = /^POST\s+\S*\/git-receive-pack\sHTTP\//i.test(text);
    const receivePackAdvertisement =
      /^GET\s+\S*\/info\/refs\?service=git-receive-pack\sHTTP\//i.test(text);
    if (submitId !== '' && !receivePack && !receivePackAdvertisement) return socket.destroy();
    const operation = /^(?:GET|HEAD)\s/i.test(text)
      ? ''
      : `X-TPI-Operation: ${submitId !== '' ? armedPushTrigger : 'STUDENT'}\r\n`;
    // The claim is scoped to this armed push's receive advertisement and receive-pack, and only when
    // the client did not inject one of its own (rejected above).
    const deadline =
      submitId !== '' && deadlineUploadId !== '' && (receivePack || receivePackAdvertisement)
        ? `X-TPI-Deadline-Upload: ${deadlineUploadId}\r\n`
        : '';
    if (submitId !== '' && receivePack) {
      submitPushId = '';
      armedPushTrigger = 'SUBMIT';
      deadlineUploadId = '';
    }
    const pendingBody = state.buffer.subarray(end + 4);
    if (bodyMode === 'close' && pendingBody.length > BODY_LIMIT) return socket.destroy();
    if (bodyMode === 'chunked' && pendingBody.length > BODY_LIMIT + HEADER_LIMIT)
      return socket.destroy();
    if (bodyMode === 'chunked') {
      const firstChunkEnd = pendingBody.indexOf('\r\n');
      if (firstChunkEnd >= 0) {
        const firstSize = /^(?:[0-9a-fA-F]+)(?:;[^\r\n]*)?$/.test(
          pendingBody.subarray(0, firstChunkEnd).toString('ascii'),
        )
          ? Number.parseInt(
              pendingBody.subarray(0, firstChunkEnd).toString('ascii').split(';', 1)[0],
              16,
            )
          : NaN;
        if (!Number.isSafeInteger(firstSize) || firstSize > BODY_LIMIT) return socket.destroy();
      }
    }
    const header = Buffer.from(
      `${text.slice(0, -2).replace(/^x-tpi-submit-id:[^\r\n]*\r\n/im, '')}${operation}${deadline}X-TPI-Git-Relay: ${relaySecret}\r\n\r\n`,
      'latin1',
    );
    emitData(id, header);
    state.buffer = state.buffer.subarray(end + 4);
    state.bodyRemaining = bodyLength;
    state.bodyMode = bodyMode;
    state.bodyBytes = 0;
    state.requestBytes = state.buffer.length;
    state.requestStarted = Date.now();
    if (bodyMode === 'close') {
      if (state.buffer.length) {
        state.bodyBytes = state.buffer.length;
        emitData(id, state.buffer);
        state.buffer = Buffer.alloc(0);
      }
      return;
    }
    if (!bodyMode && bodyLength === 0) finishRequest(state);
  }
}

function finishRequest(state) {
  clearTimeout(state.timer);
  state.timer = null;
  state.requestBytes = state.buffer.length;
  state.requestStarted = Date.now();
}

function validHeaderLines(text) {
  const lines = text.slice(text.indexOf('\r\n') + 2, -4).split('\r\n');
  return lines.every((line) => /^[!#$%&'*+.^_`|~0-9A-Za-z-]+:[ \t]*[^\r\n]*$/.test(line));
}

function consumeChunked(id, state) {
  while (true) {
    if (state.chunkState === 'size') {
      const end = state.buffer.indexOf('\r\n');
      if (end < 0) return state.buffer.length > 1024 ? false : 0;
      const line = state.buffer.subarray(0, end).toString('ascii');
      const match = /^(?:[0-9a-fA-F]+)(?:;[^\r\n]*)?$/.exec(line);
      if (!match) return false;
      const size = Number.parseInt(line.split(';', 1)[0], 16);
      if (!Number.isSafeInteger(size) || size > BODY_LIMIT - state.bodyBytes) return false;
      emitData(id, state.buffer.subarray(0, end + 2));
      state.buffer = state.buffer.subarray(end + 2);
      state.chunkRemaining = size;
      state.chunkState = size === 0 ? 'trailers' : 'data';
    } else if (state.chunkState === 'data') {
      if (state.buffer.length < state.chunkRemaining + 2) return 0;
      if (
        state.buffer[state.chunkRemaining] !== 13 ||
        state.buffer[state.chunkRemaining + 1] !== 10
      )
        return false;
      const count = state.chunkRemaining + 2;
      state.bodyBytes += state.chunkRemaining;
      emitData(id, state.buffer.subarray(0, count));
      state.buffer = state.buffer.subarray(count);
      state.chunkState = 'size';
    } else {
      const end = state.buffer.indexOf('\r\n\r\n');
      if (state.buffer.length >= 2 && state.buffer[0] === 13 && state.buffer[1] === 10) {
        emitData(id, state.buffer.subarray(0, 2));
        state.buffer = state.buffer.subarray(2);
        state.bodyMode = '';
        state.chunkState = 'size';
        finishRequest(state);
        return 1;
      }
      if (end < 0) return state.buffer.length > HEADER_LIMIT ? false : 0;
      const trailers = state.buffer.subarray(0, end + 4).toString('latin1');
      if (
        !trailers
          .slice(0, -4)
          .split('\r\n')
          .every((line) => /^[!#$%&'*+.^_`|~0-9A-Za-z-]+:[ \t]*[^\r\n]*$/.test(line)) ||
        /\r\n(?:content-length|transfer-encoding|x-tpi-git-relay|x-assessment-push-trigger|x-tpi-operation|x-assessment-deadline-upload|x-tpi-deadline-upload):/i.test(
          trailers,
        )
      )
        return false;
      emitData(id, state.buffer.subarray(0, end + 4));
      state.buffer = state.buffer.subarray(end + 4);
      state.bodyMode = '';
      state.chunkState = 'size';
      finishRequest(state);
      return 1;
    }
  }
}

server.listen(PORT, process.env.TPI_GIT_RELAY_BIND ?? '127.0.0.1', () => emit(4, 0));
process.stdin.on('data', (b) => {
  input = Buffer.concat([input, b]);
  if (input.length > 1024 * 1024) process.exit(2);
  while (input.length >= 9) {
    const k = input[0],
      id = input.readUInt32BE(1),
      n = input.readUInt32BE(5);
    if (n > MAX_FRAME) process.exit(2);
    if (input.length < n + 9) return;
    const p = input.subarray(9, n + 9);
    input = input.subarray(n + 9);
    const socket = peers.get(id);
    if (k === 9 && id === 0) {
      const candidate = p.toString('utf8');
      if (!/^[A-Za-z0-9_-]{32,128}$/.test(candidate)) process.exit(2);
      relaySecret = candidate;
      emit(10, 0);
    } else if (k === 11 && id === 0) {
      try {
        const value = JSON.parse(p.toString('utf8'));
        if (
          !PUSH_TRIGGERS.has(value?.trigger) ||
          typeof value.requestId !== 'string' ||
          !/^[A-Za-z0-9_-]{16,64}$/.test(value.requestId) ||
          (value.trigger === 'DEADLINE') !== (value.deadlineUploadId !== undefined) ||
          (value.deadlineUploadId !== undefined && !UPLOAD_ID.test(value.deadlineUploadId))
        )
          process.exit(2);
        submitPushId = value.requestId;
        armedPushTrigger = value.trigger;
        deadlineUploadId = value.deadlineUploadId ?? '';
      } catch {
        process.exit(2);
      }
    } else if (k === 2 && socket && !socket.write(p)) emit(7, id);
    else if (k === 3 && socket) socket.end();
    else if (k === 5 && socket) socket.pause();
    else if (k === 6 && socket) socket.resume();
  }
});
function stop() {
  server.close();
  for (const s of peers.values()) s.destroy();
  process.exit(0);
}
process.on('SIGTERM', stop);
process.on('SIGINT', stop);
