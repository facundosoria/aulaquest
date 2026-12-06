import { Buffer } from 'node:buffer';
import type { Duplex } from 'node:stream';
import type { GuestVmChannel, GuestVmFrame, GuestVmStreamName } from '@tpi/core';

export const MAX_VM_FRAME_BYTES = 512 * 1024; // 512 KiB
export const VALID_VM_STREAMS: readonly GuestVmStreamName[] = [
  'control',
  'runner',
  'lsp',
  'fs',
  'git',
  'sys',
  // Port forwarding to the guest (the IDE and the student's dev server): without it the editor never opens.
  'port',
];

export class VmChannelError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'VmChannelError';
  }
}

export function validateFrameEnvelope(frame: unknown): GuestVmFrame {
  if (typeof frame !== 'object' || frame === null) {
    throw new VmChannelError('Invalid frame: payload must be a non-null object.');
  }

  const f = frame as Record<string, unknown>;

  if (f.v !== 1) {
    throw new VmChannelError(`Invalid frame version: expected 1, received ${String(f.v)}.`);
  }

  if (typeof f.s !== 'string' || !VALID_VM_STREAMS.includes(f.s as GuestVmStreamName)) {
    throw new VmChannelError(
      `Invalid frame stream: "${String(f.s)}" is not in the allowed stream list.`,
    );
  }

  if (typeof f.t !== 'string' || f.t.length === 0 || f.t.length > 64) {
    throw new VmChannelError(`Invalid frame type: "t" must be a non-empty string of length <= 64.`);
  }

  if (f.id !== undefined && (typeof f.id !== 'string' || f.id.length === 0 || f.id.length > 128)) {
    throw new VmChannelError(
      'Invalid frame id: "id" must be an optional non-empty string <= 128 chars.',
    );
  }

  return frame as GuestVmFrame;
}

export class MacosGuestVmChannel implements GuestVmChannel {
  private _isClosed = false;
  private readonly listeners = new Set<(frame: GuestVmFrame) => void>();
  private readonly stream?: Duplex | undefined;
  private buffer = '';

  constructor(stream?: Duplex) {
    this.stream = stream;

    if (stream) {
      stream.on('data', (chunk: Buffer | string) => {
        this.handleData(typeof chunk === 'string' ? chunk : chunk.toString('utf-8'));
      });

      stream.on('error', () => {
        this.close();
      });

      stream.on('close', () => {
        this.close();
      });

      stream.on('end', () => {
        this.close();
      });
    }
  }

  get isClosed(): boolean {
    return this._isClosed;
  }

  /**
   * Dispatches incoming raw chunk and parses newline-delimited JSON frames.
   */
  public handleData(chunk: string): void {
    if (this._isClosed) return;

    this.buffer += chunk;

    if (Buffer.byteLength(this.buffer, 'utf-8') > MAX_VM_FRAME_BYTES * 2) {
      // Buffer flooded beyond acceptable limits without delimiter -> close channel
      this.close();
      throw new VmChannelError('Channel stream buffer exceeded max frame limit without delimiter.');
    }

    let newlineIndex: number;
    while ((newlineIndex = this.buffer.indexOf('\n')) !== -1) {
      const line = this.buffer.slice(0, newlineIndex).trim();
      this.buffer = this.buffer.slice(newlineIndex + 1);

      if (line.length === 0) continue;

      const byteLength = Buffer.byteLength(line, 'utf-8');
      if (byteLength > MAX_VM_FRAME_BYTES) {
        this.close();
        throw new VmChannelError(
          `Incoming frame size ${byteLength} exceeds limit of ${MAX_VM_FRAME_BYTES} bytes.`,
        );
      }

      let parsed: unknown;
      try {
        parsed = JSON.parse(line);
      } catch (err) {
        this.close();
        throw new VmChannelError(
          `Failed to parse incoming JSON frame: ${err instanceof Error ? err.message : String(err)}`,
        );
      }

      let frame: GuestVmFrame;
      try {
        frame = validateFrameEnvelope(parsed);
      } catch (err) {
        // Spec: Unknown stream or invalid frame terminates channel
        this.close();
        throw err;
      }

      for (const listener of this.listeners) {
        try {
          listener(frame);
        } catch {
          // Swallow listener errors to avoid breaking channel loop
        }
      }
    }
  }

  send(frame: GuestVmFrame | string): void {
    if (this._isClosed) {
      throw new VmChannelError('Cannot send frame: channel is closed.');
    }

    let frameObj: GuestVmFrame;
    let serialized: string;

    if (typeof frame === 'string') {
      try {
        frameObj = validateFrameEnvelope(JSON.parse(frame));
      } catch (err) {
        throw new VmChannelError(
          `Cannot send invalid raw frame string: ${err instanceof Error ? err.message : String(err)}`,
        );
      }
      serialized = frame.trim();
    } else {
      frameObj = validateFrameEnvelope(frame);
      serialized = JSON.stringify(frameObj);
    }

    const byteLength = Buffer.byteLength(serialized, 'utf-8');
    if (byteLength > MAX_VM_FRAME_BYTES) {
      throw new VmChannelError(
        `Frame size (${byteLength} bytes) exceeds maximum limit (${MAX_VM_FRAME_BYTES} bytes).`,
      );
    }

    if (this.stream && !this.stream.writableEnded) {
      this.stream.write(serialized + '\n');
    }
  }

  onMessage(listener: (frame: GuestVmFrame) => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  close(): void {
    if (this._isClosed) return;
    this._isClosed = true;
    this.listeners.clear();

    if (this.stream) {
      try {
        this.stream.destroy();
      } catch {
        // Ignore stream destroy errors
      }
    }
  }
}
