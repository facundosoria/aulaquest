import { describe, expect, it } from 'vitest';
import { MAX_VM_FS_FILE_BYTES, type VmEnvelope } from '@tpi/contracts';
import { QuotaExceededError } from './errors';
import { ConcurrencyLimiter, QuotaTracker, RateLimiter, validateFsQuota } from './quota';

describe('validateFsQuota', () => {
  it('accepts FS write frame within 5 MiB quota', () => {
    const frame: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'write',
      path: 'app.ts',
      text: 'hello world',
    };
    expect(() => {
      validateFsQuota(frame, MAX_VM_FS_FILE_BYTES);
    }).not.toThrow();
  });

  it('rejects FS write frame when text exceeds 5 MiB', () => {
    const frame: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'write',
      path: 'huge.txt',
      text: 'a'.repeat(MAX_VM_FS_FILE_BYTES + 10),
    };
    expect(() => {
      validateFsQuota(frame, MAX_VM_FS_FILE_BYTES);
    }).toThrow(QuotaExceededError);
  });

  it('rejects FS write frame when base64 payload exceeds 5 MiB', () => {
    // 5 MiB binary in base64 is ~6.67 MB chars.
    // Length * 3 / 4 > MAX_VM_FS_FILE_BYTES
    const oversizedB64Length = Math.ceil((MAX_VM_FS_FILE_BYTES * 4) / 3) + 100;
    const frame: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'write',
      path: 'huge.bin',
      contentBase64: 'A'.repeat(oversizedB64Length),
    };
    expect(() => {
      validateFsQuota(frame, MAX_VM_FS_FILE_BYTES);
    }).toThrow(QuotaExceededError);
  });

  it('validates FS read maxBytes against 5 MiB limit', () => {
    const okRead: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'read',
      path: 'file.txt',
      maxBytes: MAX_VM_FS_FILE_BYTES,
    };
    expect(() => {
      validateFsQuota(okRead, MAX_VM_FS_FILE_BYTES);
    }).not.toThrow();

    const badRead: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'read',
      path: 'file.txt',
      maxBytes: MAX_VM_FS_FILE_BYTES + 1,
    };
    expect(() => {
      validateFsQuota(badRead, MAX_VM_FS_FILE_BYTES);
    }).toThrow(QuotaExceededError);
  });

  it('validates FS read-result sizeBytes against 5 MiB limit', () => {
    const okResult: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'read-result',
      path: 'file.txt',
      sizeBytes: 1024,
    };
    expect(() => {
      validateFsQuota(okResult, MAX_VM_FS_FILE_BYTES);
    }).not.toThrow();

    const badResult: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'read-result',
      path: 'file.txt',
      sizeBytes: MAX_VM_FS_FILE_BYTES + 100,
    };
    expect(() => {
      validateFsQuota(badResult, MAX_VM_FS_FILE_BYTES);
    }).toThrow(QuotaExceededError);
  });

  it('does not apply FS file size quotas to non-fs streams', () => {
    const sysFrame: VmEnvelope = {
      v: 1,
      s: 'sys',
      t: 'health-ack',
      sizeBytes: MAX_VM_FS_FILE_BYTES * 2,
    };
    expect(() => {
      validateFsQuota(sysFrame, MAX_VM_FS_FILE_BYTES);
    }).not.toThrow();
  });
});

describe('RateLimiter', () => {
  it('allows frames up to maxFrames limit within window', () => {
    const limiter = new RateLimiter(5, 1000);
    const now = 10000;

    for (let i = 0; i < 5; i++) {
      expect(() => {
        limiter.consume(100, now);
      }).not.toThrow();
    }
  });

  it('throws QuotaExceededError when frame rate limit is exceeded', () => {
    const limiter = new RateLimiter(3, 1000);
    const now = 10000;

    limiter.consume(50, now);
    limiter.consume(50, now);
    limiter.consume(50, now);

    expect(() => {
      limiter.consume(50, now);
    }).toThrow(QuotaExceededError);
  });

  it('slides window forward and allows new frames after window expiry', () => {
    const limiter = new RateLimiter(2, 1000);
    limiter.consume(50, 1000);
    limiter.consume(50, 1500);

    // At 1600ms, still within window: exceeds
    expect(() => {
      limiter.consume(50, 1600);
    }).toThrow(QuotaExceededError);

    // At 2100ms, first entry (at 1000ms) has expired: only 1 in window
    expect(() => {
      limiter.consume(50, 2100);
    }).not.toThrow();
  });

  it('enforces byte rate limit when specified', () => {
    const limiter = new RateLimiter(100, 1000, 1000); // max 1000 bytes per second
    limiter.consume(600, 1000);
    expect(() => {
      limiter.consume(500, 1000);
    }).toThrow(QuotaExceededError);
  });
});

describe('ConcurrencyLimiter', () => {
  it('acquires and releases in-flight request IDs within quota', () => {
    const limiter = new ConcurrencyLimiter(3);
    limiter.acquire('req-1');
    limiter.acquire('req-2');
    limiter.acquire('req-3');

    expect(limiter.activeCount).toBe(3);
    expect(limiter.has('req-2')).toBe(true);

    // 4th request exceeds quota
    expect(() => {
      limiter.acquire('req-4');
    }).toThrow(QuotaExceededError);

    // Release req-1
    expect(limiter.release('req-1')).toBe(true);
    expect(limiter.activeCount).toBe(2);

    // Now req-4 can be acquired
    expect(() => {
      limiter.acquire('req-4');
    }).not.toThrow();
    expect(limiter.activeCount).toBe(3);
  });
});

describe('QuotaTracker', () => {
  it('coordinates rate limiting and FS payload validation', () => {
    const tracker = new QuotaTracker({
      maxFsFileBytes: 1000,
      maxFramesPerWindow: 10,
    });

    const validFrame: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'write',
      path: 'f.txt',
      text: 'short',
    };

    expect(() => {
      tracker.checkInboundFrame(validFrame, 100);
    }).not.toThrow();
    expect(() => {
      tracker.checkOutboundFrame(validFrame, 100);
    }).not.toThrow();

    const oversizedFrame: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'write',
      path: 'f.txt',
      text: 'x'.repeat(1001),
    };

    expect(() => {
      tracker.checkInboundFrame(oversizedFrame, 1100);
    }).toThrow(QuotaExceededError);
  });
});
