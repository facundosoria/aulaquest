import { randomUUID } from 'node:crypto';
import net from 'node:net';
import { PtyOutputCollector } from '../../../../agent/src/pty-output.ts';

export const PTY_CHUNK_BYTES = 16 * 1024;
export const PTY_OUTPUT_BYTES = 256 * 1024;
const TELEMETRY_SOCKET = '/run/tpi/telemetry.sock';
const CAPTURE_TIMEOUT_MS = 2_000;

function captureOverSocket(socketPath, frame) {
  return new Promise((resolve) => {
    const socket = net.createConnection(socketPath);
    let settled = false;
    let buffered = '';
    const finish = (value) => {
      if (settled) return;
      settled = true;
      clearTimeout(timeout);
      socket.destroy();
      resolve(value);
    };
    const timeout = setTimeout(() => finish(undefined), CAPTURE_TIMEOUT_MS);
    socket.once('error', () => finish(undefined));
    socket.on('data', (chunk) => {
      buffered += chunk.toString('utf8');
      const newline = buffered.indexOf('\n');
      if (newline < 0) return;
      try {
        const response = JSON.parse(buffered.slice(0, newline));
        finish(response.t === 'captured' ? response.eventIds?.[0] : undefined);
      } catch {
        finish(undefined);
      }
    });
    socket.once('connect', () => socket.write(`${JSON.stringify(frame)}\n`));
  });
}

/** Emits bounded PTY evidence through the root-owned telemetry socket. */
export function createPtyEvidenceCollector({
  socketPath = TELEMETRY_SOCKET,
  capture = (frame) => captureOverSocket(socketPath, frame),
} = {}) {
  async function emitPtyCommand(command) {
    return capture({
      t: 'pty-command',
      requestId: randomUUID(),
      command,
      cwd: '.',
      startedAt: new Date().toISOString(),
    });
  }

  function createOutputSink(commandEventId) {
    let finished = false;
    const collector = new PtyOutputCollector(PTY_CHUNK_BYTES, PTY_OUTPUT_BYTES);
    const emit = async (chunk, final = false) => {
      const resolvedCommandEventId = await commandEventId;
      if (resolvedCommandEventId === undefined) return;
      await capture({
        t: 'pty-output',
        requestId: randomUUID(),
        commandEventId: resolvedCommandEventId,
        chunk,
        truncated: collector.truncated,
        ...(final ? { final: true } : {}),
      });
    };
    return {
      async write(value) {
        if (finished) return;
        for (const item of collector.push(
          Buffer.isBuffer(value) ? value.toString('utf8') : value,
        )) {
          await emit(item.text);
        }
      },
      async finish() {
        if (finished) return;
        finished = true;
        const items = collector.finish();
        if (items.length === 0) await emit('', true);
        for (const item of items) await emit(item.text, true);
      },
      get truncated() {
        return collector.truncated;
      },
    };
  }
  return { emitPtyCommand, createOutputSink };
}
