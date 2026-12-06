import { EventEmitter } from 'node:events';
import type { Duplex } from 'node:stream';
import { type VmEnvelope, type VmStream, utf8ByteLength } from '@tpi/contracts';
import { BackpressureWriter } from './backpressure';
import { ChannelClosedError, StreamTimeoutError } from './errors';
import { StreamingFrameDecoder, encodeFrame } from './frame-codec';
import { DEFAULT_REQUEST_TIMEOUT_MS } from './limits';
import { QuotaTracker, type QuotaConfig } from './quota';

export interface VmChannelOptions {
  /** Quota and rate-limit configuration. */
  readonly quota?: QuotaConfig | undefined;
  /** Maximum bytes that can be buffered before applying backpressure or failing. */
  readonly maxBufferedBytes?: number | undefined;
  /** Maximum bytes allowed per individual frame (default 512 KiB). */
  readonly maxFrameBytes?: number | undefined;
  /** Default timeout for request-response cycles in ms. */
  readonly defaultTimeoutMs?: number | undefined;
}

export type StreamHandler = (frame: VmEnvelope) => void | Promise<void>;

/**
 * Bi-directional VM <-> Main channel multiplexer.
 *
 * Implements:
 * - Single channel multiplexing across approved streams: control, runner, lsp, fs, git, sys, port.
 * - Fail-closed teardown on unknown streams, version mismatch, or oversized frames (DSK-037).
 * - Bounded backpressure-safe frame transmission.
 * - Quota and concurrency enforcement.
 * - Correlation of request-response frames by envelope ID.
 */
export class VmChannel extends EventEmitter {
  private readonly duplex: Duplex;
  private readonly decoder: StreamingFrameDecoder;
  private readonly writer: BackpressureWriter;
  private readonly quotaTracker: QuotaTracker;
  private readonly defaultTimeoutMs: number;

  private isClosed: boolean = false;
  private readonly streamHandlers = new Map<VmStream, Set<StreamHandler>>();
  private readonly pendingRequests = new Map<
    string,
    {
      resolve: (frame: VmEnvelope) => void;
      reject: (err: Error) => void;
      timer: NodeJS.Timeout;
    }
  >();
  private requestIdCounter: number = 0;

  constructor(duplex: Duplex, options: VmChannelOptions = {}) {
    super();
    this.duplex = duplex;
    this.defaultTimeoutMs = options.defaultTimeoutMs ?? DEFAULT_REQUEST_TIMEOUT_MS;
    this.decoder = new StreamingFrameDecoder({ maxFrameBytes: options.maxFrameBytes });
    this.writer = new BackpressureWriter(duplex, {
      maxBufferedBytes: options.maxBufferedBytes,
    });
    this.quotaTracker = new QuotaTracker(options.quota);

    this.setupTransportListeners();
  }

  get alive(): boolean {
    return !this.isClosed && !this.duplex.destroyed;
  }

  get bufferedBytes(): number {
    return this.writer.bufferedBytes;
  }

  private setupTransportListeners(): void {
    this.duplex.on('data', (chunk: Buffer | string) => {
      if (this.isClosed) return;
      try {
        const frames = this.decoder.push(chunk);
        for (const frame of frames) {
          this.handleInboundFrame(frame);
        }
      } catch (err) {
        // Any protocol or decoding violation fails closed immediately (DSK-037)
        this.failClosed(err instanceof Error ? err : new Error(String(err)));
      }
    });

    this.duplex.on('end', () => {
      try {
        const trailingFrames = this.decoder.end();
        for (const frame of trailingFrames) {
          this.handleInboundFrame(frame);
        }
      } catch (err) {
        this.failClosed(err instanceof Error ? err : new Error(String(err)));
        return;
      }
      void this.closeGracefully();
    });

    this.duplex.on('error', (err) => {
      this.failClosed(err);
    });

    this.duplex.on('close', () => {
      if (!this.isClosed) {
        void this.closeGracefully();
      }
    });
  }

  private handleInboundFrame(frame: VmEnvelope): void {
    const rawLen = utf8ByteLength(JSON.stringify(frame));
    try {
      this.quotaTracker.checkInboundFrame(frame, rawLen);
    } catch (err) {
      this.failClosed(err instanceof Error ? err : new Error(String(err)));
      return;
    }

    // Resolve matching pending request if envelope carries an id
    if (frame.id !== undefined && this.pendingRequests.has(frame.id)) {
      const pending = this.pendingRequests.get(frame.id);
      if (!pending) return;
      clearTimeout(pending.timer);
      this.pendingRequests.delete(frame.id);
      this.quotaTracker.concurrencyLimiter.release(frame.id);
      pending.resolve(frame);
    }

    // Emit global event
    this.emit('frame', frame);

    // Dispatch to stream-specific handlers
    const handlers = this.streamHandlers.get(frame.s);
    if (handlers) {
      for (const handler of handlers) {
        try {
          const res = handler(frame);
          if (res instanceof Promise) {
            res.catch((handlerErr: unknown) => {
              this.emit('handlerError', handlerErr, frame);
            });
          }
        } catch (handlerErr) {
          this.emit('handlerError', handlerErr, frame);
        }
      }
    }
  }

  /**
   * Registers a handler for a specific VM stream allowlist entry.
   */
  onStream(stream: VmStream, handler: StreamHandler): () => void {
    let set = this.streamHandlers.get(stream);
    if (!set) {
      set = new Set();
      this.streamHandlers.set(stream, set);
    }
    set.add(handler);
    return () => {
      set.delete(handler);
    };
  }

  /**
   * Sends an outbound frame with strict backpressure and quota enforcement.
   */
  async send(frame: VmEnvelope): Promise<void> {
    if (this.isClosed || !this.alive) {
      throw new ChannelClosedError('Cannot send frame on closed channel');
    }

    const wire = encodeFrame(frame);
    const wireBytes = utf8ByteLength(wire);

    // Validate outbound quotas
    this.quotaTracker.checkOutboundFrame(frame, wireBytes);

    // Send through backpressure-safe writer
    await this.writer.write(wire);
  }

  /**
   * Sends a request frame and awaits the correlating response frame with the same id.
   */
  async request(frame: VmEnvelope, timeoutMs: number = this.defaultTimeoutMs): Promise<VmEnvelope> {
    if (this.isClosed || !this.alive) {
      throw new ChannelClosedError('Cannot send request on closed channel');
    }

    const id = frame.id ?? `req-${Date.now()}-${++this.requestIdCounter}`;
    const fullFrame: VmEnvelope = {
      ...frame,
      id,
    };

    // Acquire in-flight concurrency quota
    this.quotaTracker.concurrencyLimiter.acquire(id);

    return new Promise<VmEnvelope>((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pendingRequests.delete(id);
        this.quotaTracker.concurrencyLimiter.release(id);
        reject(
          new StreamTimeoutError(
            `Request timed out after ${timeoutMs}ms for stream "${frame.s}" (id: ${id})`,
            { id, stream: frame.s, timeoutMs },
          ),
        );
      }, timeoutMs);

      this.pendingRequests.set(id, { resolve, reject, timer });

      this.send(fullFrame).catch((err: unknown) => {
        clearTimeout(timer);
        this.pendingRequests.delete(id);
        this.quotaTracker.concurrencyLimiter.release(id);
        reject(err instanceof Error ? err : new Error(String(err)));
      });
    });
  }

  /**
   * Fails closed immediately upon security or protocol violation (DSK-037).
   */
  failClosed(error: Error): void {
    if (this.isClosed) return;
    this.isClosed = true;

    // Reject all in-flight requests
    for (const [id, req] of this.pendingRequests) {
      clearTimeout(req.timer);
      req.reject(error);
      this.quotaTracker.concurrencyLimiter.release(id);
    }
    this.pendingRequests.clear();
    this.streamHandlers.clear();

    // Destroy underlying transport immediately
    try {
      this.duplex.destroy();
    } catch {
      // Ignored if already destroyed
    }

    this.emit('error', error);
    this.emit('close');
  }

  /**
   * Initiates graceful shutdown of the channel.
   */
  async closeGracefully(): Promise<void> {
    if (this.isClosed) return;
    this.isClosed = true;

    for (const [id, req] of this.pendingRequests) {
      clearTimeout(req.timer);
      req.reject(new ChannelClosedError('Channel closed during request'));
      this.quotaTracker.concurrencyLimiter.release(id);
    }
    this.pendingRequests.clear();
    this.streamHandlers.clear();

    try {
      await this.writer.waitUntilDrained();
      this.duplex.end();
    } catch {
      // Ignore
    }

    this.emit('close');
  }
}
