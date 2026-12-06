import {
  MAX_VM_FS_FILE_BYTES,
  vmPortFrameSchema,
  type VmEnvelope,
  utf8ByteLength,
} from '@tpi/contracts';
import { QuotaExceededError } from './errors';
import {
  DEFAULT_MAX_IN_FLIGHT,
  DEFAULT_RATE_LIMIT_FRAMES,
  DEFAULT_RATE_LIMIT_WINDOW_MS,
} from './limits';

export interface QuotaConfig {
  /** Maximum allowed file size for FS operations in bytes (default 5 MiB). */
  readonly maxFsFileBytes?: number | undefined;
  /** Maximum concurrent in-flight requests per channel (default 64). */
  readonly maxInFlight?: number | undefined;
  /** Maximum frames allowed within the sliding window (default 1000). */
  readonly maxFramesPerWindow?: number | undefined;
  /** Sliding window duration in milliseconds (default 1000 ms). */
  readonly rateLimitWindowMs?: number | undefined;
  /** Maximum total bytes allowed within the sliding window (optional). */
  readonly maxBytesPerWindow?: number | undefined;
}

/**
 * Validates FS frame payload size against the MAX_VM_FS_FILE_BYTES quota.
 */
export function validateFsQuota(
  envelope: VmEnvelope,
  maxFsFileBytes: number = MAX_VM_FS_FILE_BYTES,
): void {
  if (envelope.s !== 'fs') return;

  if (envelope.t === 'write') {
    const text = typeof envelope['text'] === 'string' ? envelope['text'] : undefined;
    if (text !== undefined) {
      const textBytes = utf8ByteLength(text);
      if (textBytes > maxFsFileBytes) {
        throw new QuotaExceededError(
          'fs-file-size',
          `FS write text size (${textBytes} bytes) exceeds maximum file quota of ${maxFsFileBytes} bytes`,
          { actualBytes: textBytes, maxBytes: maxFsFileBytes },
        );
      }
    }

    const b64 =
      typeof envelope['contentBase64'] === 'string' ? envelope['contentBase64'] : undefined;
    if (b64 !== undefined) {
      // Approximate decoded length from base64 length: (len * 3 / 4)
      const estimatedBytes = Math.ceil((b64.length * 3) / 4);
      if (estimatedBytes > maxFsFileBytes) {
        throw new QuotaExceededError(
          'fs-file-size',
          `FS write base64 size (~${estimatedBytes} bytes) exceeds maximum file quota of ${maxFsFileBytes} bytes`,
          { estimatedBytes, maxBytes: maxFsFileBytes },
        );
      }
    }
  }

  if (envelope.t === 'read') {
    const maxBytes = typeof envelope['maxBytes'] === 'number' ? envelope['maxBytes'] : undefined;
    if (maxBytes !== undefined && maxBytes > maxFsFileBytes) {
      throw new QuotaExceededError(
        'fs-file-size',
        `FS read maxBytes (${maxBytes}) exceeds maximum file quota of ${maxFsFileBytes} bytes`,
        { maxBytes, maxAllowed: maxFsFileBytes },
      );
    }
  }

  if (envelope.t === 'read-result') {
    const sizeBytes = typeof envelope['sizeBytes'] === 'number' ? envelope['sizeBytes'] : undefined;
    if (sizeBytes !== undefined && sizeBytes > maxFsFileBytes) {
      throw new QuotaExceededError(
        'fs-file-size',
        `FS read-result size (${sizeBytes} bytes) exceeds maximum file quota of ${maxFsFileBytes} bytes`,
        { sizeBytes, maxAllowed: maxFsFileBytes },
      );
    }
  }
}

/**
 * Sliding window rate limiter to prevent flooding and denial of service.
 */
export class RateLimiter {
  private readonly maxFrames: number;
  private readonly windowMs: number;
  private readonly maxBytes?: number | undefined;
  private history: Array<{ timestamp: number; bytes: number }> = [];

  constructor(
    maxFrames: number = DEFAULT_RATE_LIMIT_FRAMES,
    windowMs: number = DEFAULT_RATE_LIMIT_WINDOW_MS,
    maxBytes?: number,
  ) {
    this.maxFrames = maxFrames;
    this.windowMs = windowMs;
    this.maxBytes = maxBytes;
  }

  /**
   * Records a frame and checks if the rate quota is exceeded.
   * Throws QuotaExceededError if rate limit is exceeded.
   */
  consume(frameBytes: number, now: number = Date.now()): void {
    const cutoff = now - this.windowMs;
    this.history = this.history.filter((entry) => entry.timestamp >= cutoff);

    if (this.history.length >= this.maxFrames) {
      throw new QuotaExceededError(
        'rate-limit',
        `Rate limit exceeded: ${this.history.length + 1} frames within ${this.windowMs}ms (max: ${this.maxFrames})`,
        { currentFrames: this.history.length, maxFrames: this.maxFrames, windowMs: this.windowMs },
      );
    }

    if (this.maxBytes !== undefined) {
      const currentBytes = this.history.reduce((sum, entry) => sum + entry.bytes, 0) + frameBytes;
      if (currentBytes > this.maxBytes) {
        throw new QuotaExceededError(
          'byte-rate-limit',
          `Byte rate limit exceeded: ${currentBytes} bytes within ${this.windowMs}ms (max: ${this.maxBytes})`,
          { currentBytes, maxBytes: this.maxBytes, windowMs: this.windowMs },
        );
      }
    }

    this.history.push({ timestamp: now, bytes: frameBytes });
  }

  reset(): void {
    this.history = [];
  }
}

/**
 * Concurrency limiter that bounds active in-flight requests by ID.
 */
export class ConcurrencyLimiter {
  private readonly maxInFlight: number;
  private readonly inFlight = new Set<string>();

  constructor(maxInFlight: number = DEFAULT_MAX_IN_FLIGHT) {
    this.maxInFlight = maxInFlight;
  }

  get activeCount(): number {
    return this.inFlight.size;
  }

  acquire(id: string): void {
    if (this.inFlight.size >= this.maxInFlight) {
      throw new QuotaExceededError(
        'concurrency',
        `Concurrency quota exceeded: ${this.inFlight.size} active requests (max: ${this.maxInFlight})`,
        { activeCount: this.inFlight.size, maxInFlight: this.maxInFlight },
      );
    }
    this.inFlight.add(id);
  }

  release(id: string): boolean {
    return this.inFlight.delete(id);
  }

  has(id: string): boolean {
    return this.inFlight.has(id);
  }

  clear(): void {
    this.inFlight.clear();
  }
}

/**
 * Unified quota tracker for VM channel communication.
 */
export class QuotaTracker {
  readonly maxFsFileBytes: number;
  readonly rateLimiter: RateLimiter;
  readonly concurrencyLimiter: ConcurrencyLimiter;

  constructor(config: QuotaConfig = {}) {
    this.maxFsFileBytes = config.maxFsFileBytes ?? MAX_VM_FS_FILE_BYTES;
    this.rateLimiter = new RateLimiter(
      config.maxFramesPerWindow ?? DEFAULT_RATE_LIMIT_FRAMES,
      config.rateLimitWindowMs ?? DEFAULT_RATE_LIMIT_WINDOW_MS,
      config.maxBytesPerWindow,
    );
    this.concurrencyLimiter = new ConcurrencyLimiter(config.maxInFlight ?? DEFAULT_MAX_IN_FLIGHT);
  }

  /**
   * Enforces all frame-level quotas (payload size, rate limit).
   */
  checkInboundFrame(frame: VmEnvelope, rawByteLength: number): void {
    if (frame.s === 'port' && !vmPortFrameSchema.safeParse(frame).success)
      throw new QuotaExceededError('port-frame', 'Invalid port frame');
    validateFsQuota(frame, this.maxFsFileBytes);
    this.rateLimiter.consume(rawByteLength);
  }

  /**
   * Enforces outbound quotas.
   */
  checkOutboundFrame(frame: VmEnvelope, rawByteLength: number): void {
    if (frame.s === 'port' && !vmPortFrameSchema.safeParse(frame).success)
      throw new QuotaExceededError('port-frame', 'Invalid port frame');
    validateFsQuota(frame, this.maxFsFileBytes);
    this.rateLimiter.consume(rawByteLength);
  }

  reset(): void {
    this.rateLimiter.reset();
    this.concurrencyLimiter.clear();
  }
}
