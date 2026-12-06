import { describe, expect, it } from 'vitest';
import { Duplex, PassThrough, Writable } from 'node:stream';
import {
  MAX_VM_FRAME_BYTES,
  MAX_VM_FS_FILE_BYTES,
  VM_CHANNEL_VERSION,
  VM_STREAMS,
  type VmEnvelope,
} from '@tpi/contracts';
import {
  BackpressureError,
  FrameTooLargeError,
  InvalidEnvelopeError,
  MalformedFrameError,
  QuotaExceededError,
  UnknownStreamError,
  VersionMismatchError,
} from './errors';
import { StreamingFrameDecoder, decodeFrame, encodeFrame } from './frame-codec';
import { ConcurrencyLimiter, RateLimiter, validateFsQuota } from './quota';
import { BackpressureWriter } from './backpressure';
import { VmChannel } from './channel';

function requireCallback<T>(value: T | null): NonNullable<T> {
  if (value === null) throw new Error('Expected write callback');
  return value as NonNullable<T>;
}

describe('Acceptance: Protocol Verification', () => {
  describe('1. Valid frames for all approved streams', () => {
    it.each(VM_STREAMS.filter((stream) => stream !== 'port'))(
      'encodes and decodes valid %s stream envelope',
      (stream) => {
        const frame: VmEnvelope = {
          v: VM_CHANNEL_VERSION,
          s: stream,
          id: `test-${stream}-1`,
          t: 'test-event',
          payload: { ok: true, meta: 'sample' },
        };

        const wire = encodeFrame(frame);
        expect(wire.endsWith('\n')).toBe(true);

        const decoded = decodeFrame(wire.trim());
        expect(decoded.v).toBe(VM_CHANNEL_VERSION);
        expect(decoded.s).toBe(stream);
        expect(decoded.id).toBe(`test-${stream}-1`);
        expect(decoded.t).toBe('test-event');
        expect(decoded['payload']).toEqual({ ok: true, meta: 'sample' });
      },
    );
    it('encodes and decodes bounded port frames, rejecting invalid payloads', () => {
      const valid = { v: 1, s: 'port', id: 'conn', t: 'data', b64: 'eA==' };
      expect(decodeFrame(encodeFrame(valid))).toMatchObject(valid);
      const invalid = { ...valid, b64: 'AAAA'.repeat(87_382) };
      expect(() => encodeFrame(invalid)).toThrow(InvalidEnvelopeError);
      expect(() => decodeFrame(JSON.stringify(invalid))).toThrow(InvalidEnvelopeError);
    });
  });

  describe('2. Version rejection', () => {
    it('rejects missing version on encode', () => {
      const frame = { s: 'sys', t: 'hello' };
      expect(() => encodeFrame(frame)).toThrow(VersionMismatchError);
    });

    it('rejects mismatched version (e.g., v: 2) on encode', () => {
      const frame = { v: 2, s: 'sys', t: 'hello' };
      expect(() => encodeFrame(frame)).toThrow(VersionMismatchError);
    });

    it('rejects missing or wrong version on decode', () => {
      const noV = JSON.stringify({ s: 'sys', t: 'hello' });
      expect(() => decodeFrame(noV)).toThrow(VersionMismatchError);

      const v99 = JSON.stringify({ v: 99, s: 'sys', t: 'hello' });
      expect(() => decodeFrame(v99)).toThrow(VersionMismatchError);
    });
  });

  describe('3. Malformed, truncated, and oversized frames', () => {
    it('rejects malformed non-JSON frame strings', () => {
      expect(() => decodeFrame('not a json')).toThrow(MalformedFrameError);
      expect(() => decodeFrame('{"v":1, broken')).toThrow(MalformedFrameError);
    });

    it('rejects frames with missing required envelope keys', () => {
      const missingT = JSON.stringify({ v: 1, s: 'sys' });
      expect(() => decodeFrame(missingT)).toThrow(InvalidEnvelopeError);
    });

    it('detects truncated frame at EOF', () => {
      const decoder = new StreamingFrameDecoder();
      decoder.push('{"v":1,"s":"sys","t":"hel');
      expect(() => decoder.end()).toThrow(MalformedFrameError);
    });

    it('rejects oversized single frame (> 512 KiB) on encode and decode', () => {
      const oversizedPayload = 'a'.repeat(MAX_VM_FRAME_BYTES + 50);
      const frame: VmEnvelope = {
        v: 1,
        s: 'fs',
        t: 'write',
        path: 'big.txt',
        data: oversizedPayload,
      };

      expect(() => encodeFrame(frame)).toThrow(FrameTooLargeError);

      const hugeRaw = JSON.stringify(frame);
      expect(() => decodeFrame(hugeRaw)).toThrow(FrameTooLargeError);
    });

    it('enforces streaming buffer bound without newline (never buffers without bound)', () => {
      const decoder = new StreamingFrameDecoder({ maxFrameBytes: 2048 });
      // Send 3000 bytes without any newline
      expect(() => decoder.push('z'.repeat(3000))).toThrow(FrameTooLargeError);
      // Verify buffer was discarded/reset to prevent memory leak
      expect(decoder.bufferedByteLength).toBe(0);
    });
  });

  describe('4. Stream allowlist (DSK-037 fail-closed)', () => {
    it('rejects unknown stream on encode and decode', () => {
      expect(() => encodeFrame({ v: 1, s: 'exec', t: 'run' })).toThrow(UnknownStreamError);
      expect(() => decodeFrame('{"v":1,"s":"docker","t":"pull"}')).toThrow(UnknownStreamError);
    });
  });

  describe('5. Quotas and limits', () => {
    it('enforces 5 MiB file size limit on fs write text', () => {
      const valid: VmEnvelope = {
        v: 1,
        s: 'fs',
        t: 'write',
        path: 'ok.txt',
        text: 'hello',
      };
      expect(() => {
        validateFsQuota(valid);
      }).not.toThrow();

      const invalid: VmEnvelope = {
        v: 1,
        s: 'fs',
        t: 'write',
        path: 'too-big.txt',
        text: 'x'.repeat(MAX_VM_FS_FILE_BYTES + 1),
      };
      expect(() => {
        validateFsQuota(invalid);
      }).toThrow(QuotaExceededError);
    });

    it('enforces in-flight concurrency quota', () => {
      const limiter = new ConcurrencyLimiter(2);
      limiter.acquire('req-1');
      limiter.acquire('req-2');
      expect(() => {
        limiter.acquire('req-3');
      }).toThrow(QuotaExceededError);

      limiter.release('req-1');
      expect(() => {
        limiter.acquire('req-3');
      }).not.toThrow();
    });

    it('enforces sliding window rate limit', () => {
      const limiter = new RateLimiter(2, 500);
      limiter.consume(10, 100);
      limiter.consume(10, 200);
      expect(() => {
        limiter.consume(10, 300);
      }).toThrow(QuotaExceededError);
    });
  });

  describe('6. Backpressure behavior', () => {
    it('applies backpressure when downstream buffer is full and drains cleanly', async () => {
      let drained = false;
      let resumeCallback: (() => void) | null = null;

      const slowConsumer = new Writable({
        highWaterMark: 16,
        write(_chunk, _encoding, callback) {
          resumeCallback = () => {
            drained = true;
            callback();
          };
        },
      });

      const writer = new BackpressureWriter(slowConsumer, { maxBufferedBytes: 1024 });

      // First write exceeds highWaterMark
      const writePromise = writer.write('chunk-exceeding-16-bytes');
      expect(writer.draining).toBe(true);

      requireCallback<() => void>(resumeCallback)();
      await writePromise;

      expect(drained).toBe(true);
      expect(writer.draining).toBe(false);
    });

    it('rejects with BackpressureError when memory ceiling is exceeded', async () => {
      const frozenStream = new Writable({
        highWaterMark: 20,
        write() {
          // Never calls callback
        },
      });

      const writer = new BackpressureWriter(frozenStream, { maxBufferedBytes: 50 });
      frozenStream.write('x'.repeat(45));

      // Attempting to write more than remaining headroom
      await expect(writer.write('y'.repeat(10))).rejects.toThrow(BackpressureError);
    });
  });

  describe('7. End-to-end VmChannel interaction', () => {
    it('conducts bidirectional request-response and gracefully terminates', async () => {
      const hostToGuest = new PassThrough();
      const guestToHost = new PassThrough();

      hostToGuest.on('error', () => {});
      guestToHost.on('error', () => {});

      class TestPairedDuplex extends Duplex {
        constructor(
          private readonly inStream: PassThrough,
          private readonly outStream: PassThrough,
        ) {
          super();
          this.inStream.on('data', (c) => {
            if (!this.push(c)) this.inStream.pause();
          });
          this.inStream.on('end', () => this.push(null));
          this.inStream.on('error', (e) => this.destroy(e));
        }
        override _read(): void {
          this.inStream.resume();
        }
        override _write(c: unknown, enc: BufferEncoding, cb: (e?: Error | null) => void): void {
          this.outStream.write(c, enc, cb);
        }
        override _final(cb: (e?: Error | null) => void): void {
          this.outStream.end(cb);
        }
      }

      const hostDuplex = new TestPairedDuplex(guestToHost, hostToGuest);
      const guestDuplex = new TestPairedDuplex(hostToGuest, guestToHost);

      hostDuplex.on('error', () => {});
      guestDuplex.on('error', () => {});

      const host = new VmChannel(hostDuplex);
      const guest = new VmChannel(guestDuplex);

      // Guest responds to sys health check
      guest.onStream('sys', async (frame) => {
        if (frame.t === 'health') {
          await guest.send({
            v: 1,
            s: 'sys',
            id: frame.id,
            t: 'health-ack',
            status: 'healthy',
            uptimeMs: 5000,
          });
        }
      });

      const response = await host.request({
        v: 1,
        s: 'sys',
        t: 'health',
      });

      expect(response.t).toBe('health-ack');
      expect(response['status']).toBe('healthy');

      await host.closeGracefully();
      await guest.closeGracefully();

      expect(host.alive).toBe(false);
      expect(guest.alive).toBe(false);
    });
  });
});
