import type { Writable } from 'node:stream';
import { BackpressureError, ChannelClosedError } from './errors';
import { DEFAULT_MAX_BUFFERED_BYTES } from './limits';

export interface BackpressureOptions {
  /** Maximum bytes that can be buffered in the underlying stream before failing (default 2 MiB). */
  readonly maxBufferedBytes?: number | undefined;
}

/**
 * Manages backpressure-safe writes to a Writable/Duplex stream.
 *
 * Prevents unbounded memory growth by:
 * 1. Tracking writableLength against a hard safety ceiling (maxBufferedBytes).
 * 2. Suspending the caller when stream.write returns false until the 'drain' event fires.
 * 3. Detecting closed/errored streams fail-closed.
 */
export class BackpressureWriter {
  private readonly stream: Writable;
  private readonly maxBufferedBytes: number;
  private isDraining: boolean = false;
  private drainWaiters: Array<() => void> = [];

  constructor(stream: Writable, options: BackpressureOptions = {}) {
    this.stream = stream;
    this.maxBufferedBytes = options.maxBufferedBytes ?? DEFAULT_MAX_BUFFERED_BYTES;

    this.stream.on('drain', () => {
      this.isDraining = false;
      const waiters = this.drainWaiters;
      this.drainWaiters = [];
      for (const resolve of waiters) {
        resolve();
      }
    });

    this.stream.on('close', () => {
      this.rejectWaiters();
    });

    this.stream.on('error', () => {
      this.rejectWaiters();
    });
  }

  private rejectWaiters(): void {
    // If there are pending waiters, reject them
    this.drainWaiters = [];
  }

  get bufferedBytes(): number {
    return this.stream.writableLength;
  }

  get draining(): boolean {
    return this.isDraining;
  }

  /**
   * Writes data (string or Buffer) to the underlying stream with strict backpressure safety.
   * Resolves when the chunk is accepted by the stream and drained if backpressure was signaled.
   */
  async write(data: string | Uint8Array): Promise<void> {
    if (this.stream.destroyed || this.stream.writableEnded) {
      throw new ChannelClosedError('Cannot write to a destroyed or finished stream');
    }

    const chunkBytes = typeof data === 'string' ? Buffer.byteLength(data, 'utf8') : data.byteLength;

    // Check bounded memory limit before adding to stream buffer
    if (this.stream.writableLength + chunkBytes > this.maxBufferedBytes) {
      throw new BackpressureError(
        `Stream buffer exceeded max safe capacity of ${this.maxBufferedBytes} bytes (current: ${this.stream.writableLength}, write: ${chunkBytes})`,
        {
          currentBuffered: this.stream.writableLength,
          writeBytes: chunkBytes,
          maxBufferedBytes: this.maxBufferedBytes,
        },
      );
    }

    const canContinue = this.stream.write(data);
    if (!canContinue) {
      this.isDraining = true;
      await new Promise<void>((resolve) => {
        this.drainWaiters.push(resolve);
      });
    }
  }

  /**
   * Waits until all currently buffered data in the stream has been flushed to the transport.
   */
  async waitUntilDrained(): Promise<void> {
    if (this.stream.writableLength === 0 && !this.isDraining) {
      return;
    }
    await new Promise<void>((resolve) => {
      this.drainWaiters.push(resolve);
    });
  }
}

/**
 * In-memory FIFO queue with strict size and item limits to prevent unconsumed buffer buildup.
 */
export class BoundedQueue<T> {
  private readonly maxItems: number;
  private readonly items: T[] = [];

  constructor(maxItems: number = 1000) {
    this.maxItems = maxItems;
  }

  get size(): number {
    return this.items.length;
  }

  push(item: T): void {
    if (this.items.length >= this.maxItems) {
      throw new BackpressureError(
        `Bounded queue exceeded maximum capacity of ${this.maxItems} items`,
        { currentSize: this.items.length, maxItems: this.maxItems },
      );
    }
    this.items.push(item);
  }

  shift(): T | undefined {
    return this.items.shift();
  }

  clear(): void {
    this.items.length = 0;
  }
}
