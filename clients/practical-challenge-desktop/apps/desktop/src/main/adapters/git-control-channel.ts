import { createConnection, type Socket } from 'node:net';
import type { AttachedControlProcess } from '@tpi/core';

const MAX_FRAME = 64 * 1024;
const MAX_BUFFER = 1024 * 1024;
const MAX_SOCKETS = 8;
const HEADER = 9;
/** The server-issued opaque claim of the registered final deadline push. */
const UPLOAD_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

/**
 * TEMPORARY SECURITY RISK: multiplexes only guest-loopback Git sockets to this session's local
 * verified HTTP relay over docker exec stdio. Remove with the temporary Git relay after a native
 * engine control-channel API is available. No container network is enabled.
 */
export class GitControlChannel {
  readonly #process: AttachedControlProcess;
  readonly #relayPort: number;
  readonly #relaySecret: string | undefined;
  readonly #sockets = new Map<number, Socket>();
  #pending = Buffer.alloc(0);
  #closed = false;
  #processExited = false;
  #queued = 0;
  #outbound: Buffer[] = [];
  #writeBlocked = false;
  readonly #paused = new Set<Socket>();
  #readyResolve!: () => void;
  #readyReject!: (error: Error) => void;
  #readySettled = false;
  readonly ready = new Promise<void>((resolve, reject) => {
    this.#readyResolve = resolve;
    this.#readyReject = reject;
  });

  constructor(process: AttachedControlProcess, relayPort: number, relaySecret?: string) {
    this.#process = process;
    this.#relayPort = relayPort;
    void this.ready.catch(() => undefined);
    void process.done.then(() => {
      this.#processExited = true;
      if (!this.#readySettled) {
        this.#readySettled = true;
        this.#readyReject(new Error('Git control helper exited before readiness.'));
      }
      for (const socket of this.#sockets.values()) socket.destroy();
      this.#sockets.clear();
    });
    this.#relaySecret = relaySecret;
    process.onDrain(() => {
      this.#writeBlocked = false;
      this.#flush();
      this.#resumePaused();
      this.#parse();
    });
  }

  onBytes(chunk: Uint8Array): void {
    if (this.#closed) return;
    this.#pending = Buffer.concat([this.#pending, chunk]);
    if (this.#pending.length > MAX_BUFFER + HEADER) {
      this.close();
      return;
    }
    this.#parse();
  }

  #parse(): void {
    while (!this.#writeBlocked && this.#pending.length >= HEADER) {
      const kind = this.#pending[0];
      if (kind === undefined) return;
      const id = this.#pending.readUInt32BE(1);
      const size = this.#pending.readUInt32BE(5);
      if (size > MAX_FRAME) {
        this.close();
        return;
      }
      if (this.#pending.length < HEADER + size) return;
      const payload = this.#pending.subarray(HEADER, HEADER + size);
      this.#pending = this.#pending.subarray(HEADER + size);
      if (kind === 4 && id === 0 && size === 0) {
        if (this.#relaySecret === undefined) this.#markReady();
        else this.#send(9, 0, Buffer.from(this.#relaySecret, 'utf8'));
      } else if (kind === 10 && id === 0 && size === 0) this.#markReady();
      else if (kind === 1) this.#open(id);
      else if (kind === 2) {
        const socket = this.#sockets.get(id);
        if (socket && !socket.destroyed && !socket.write(payload)) this.#send(5, id);
      } else if (kind === 3) this.#drop(id);
      else if (kind === 7) this.#sockets.get(id)?.pause();
      else if (kind === 8) this.#sockets.get(id)?.resume();
      else {
        this.close();
        return;
      }
    }
  }

  close(): void {
    if (this.#closed) return;
    this.#closed = true;
    if (!this.#readySettled) {
      this.#readySettled = true;
      this.#readyReject(new Error('Git control channel closed before helper readiness.'));
    }
    for (const socket of this.#sockets.values()) socket.destroy();
    this.#sockets.clear();
    this.#process.stop();
  }

  stop(): void {
    this.close();
  }

  get isRunning(): boolean {
    return !this.#closed && !this.#processExited;
  }

  /**
   * Arms the sidecar to stamp the next receive-pack request with the app-selected trigger, and, for a
   * registered final deadline push, the app-owned upload claim it forwards only for that push's receive
   * advertisement and receive-pack.
   */
  setNextPushTrigger(
    trigger: 'STUDENT' | 'AUTO_PERIODIC' | 'SUBMIT' | 'DEADLINE',
    requestId: string,
    deadlineUploadId?: string,
  ): void {
    // The sidecar exits on a malformed arm frame; refuse it here instead of killing the session relay.
    if ((trigger === 'DEADLINE') !== (deadlineUploadId !== undefined)) {
      throw new Error('A deadline push needs exactly one upload claim.');
    }
    if (deadlineUploadId !== undefined && !UPLOAD_ID.test(deadlineUploadId)) {
      throw new Error('Invalid deadline upload id.');
    }
    this.#send(
      11,
      0,
      Buffer.from(
        JSON.stringify({
          trigger,
          requestId,
          ...(deadlineUploadId === undefined ? {} : { deadlineUploadId }),
        }),
        'utf8',
      ),
    );
  }

  #open(id: number): void {
    if (this.#sockets.has(id) || this.#sockets.size >= MAX_SOCKETS) {
      this.#send(3, id);
      return;
    }
    const socket = createConnection({ host: '127.0.0.1', port: this.#relayPort });
    socket.setTimeout(120_000);
    this.#sockets.set(id, socket);
    socket.on('data', (bytes: Buffer) => {
      if (!this.#send(2, id, Buffer.from(bytes))) {
        socket.pause();
        this.#paused.add(socket);
      }
    });
    socket.on('drain', () => this.#send(6, id));
    socket.on('timeout', () => socket.destroy());
    socket.on('close', () => {
      this.#drop(id);
      void this.#send(3, id);
    });
    socket.on('error', () => {
      this.#drop(id);
      void this.#send(3, id);
    });
  }

  #drop(id: number): void {
    const socket = this.#sockets.get(id);
    this.#sockets.delete(id);
    socket?.destroy();
  }

  #send(kind: number, id: number, payload = Buffer.alloc(0)): boolean {
    if (
      this.#closed ||
      payload.length > MAX_FRAME ||
      this.#queued + payload.length + HEADER > MAX_BUFFER
    ) {
      this.close();
      return false;
    }
    const frame = Buffer.alloc(HEADER + payload.length);
    frame[0] = kind;
    frame.writeUInt32BE(id, 1);
    frame.writeUInt32BE(payload.length, 5);
    payload.copy(frame, HEADER);
    this.#outbound.push(frame);
    this.#queued += frame.length;
    this.#flush();
    return !this.#writeBlocked && this.#queued < MAX_BUFFER / 2;
  }

  #flush(): void {
    while (!this.#closed && !this.#writeBlocked && this.#outbound.length > 0) {
      const frame = this.#outbound.shift();
      if (frame === undefined) return;
      this.#queued -= frame.length;
      if (!this.#process.write(frame)) this.#writeBlocked = true;
    }
  }

  #resumePaused(): void {
    if (this.#writeBlocked || this.#queued >= MAX_BUFFER / 2) return;
    for (const socket of this.#paused) socket.resume();
    this.#paused.clear();
  }

  #markReady(): void {
    if (this.#readySettled) return;
    this.#readySettled = true;
    this.#readyResolve();
  }
}
