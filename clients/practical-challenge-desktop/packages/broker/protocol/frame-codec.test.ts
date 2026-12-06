import { describe, expect, it } from 'vitest';
import { Readable } from 'node:stream';
import { MAX_VM_FRAME_BYTES, VM_STREAMS, type VmEnvelope } from '@tpi/contracts';
import {
  FrameTooLargeError,
  InvalidEnvelopeError,
  MalformedFrameError,
  UnknownStreamError,
  VersionMismatchError,
} from './errors';
import {
  FrameDecoderStream,
  FrameEncoderStream,
  StreamingFrameDecoder,
  decodeFrame,
  encodeFrame,
} from './frame-codec';

describe('encodeFrame', () => {
  it('encodes a valid frame to newline-terminated JSON', () => {
    const frame: VmEnvelope = {
      v: 1,
      s: 'sys',
      t: 'hello',
      secret: 'abcdef1234567890',
    };
    const encoded = encodeFrame(frame);
    expect(encoded.endsWith('\n')).toBe(true);
    expect(JSON.parse(encoded)).toEqual(frame);
  });

  it('rejects missing or wrong protocol version', () => {
    expect(() => encodeFrame({ s: 'sys', t: 'hello' })).toThrow(VersionMismatchError);
    expect(() => encodeFrame({ v: 2, s: 'sys', t: 'hello' })).toThrow(VersionMismatchError);
    expect(() => encodeFrame({ v: 0, s: 'sys', t: 'hello' })).toThrow(VersionMismatchError);
    expect(() => encodeFrame({ v: '1', s: 'sys', t: 'hello' })).toThrow(VersionMismatchError);
  });

  it('rejects unknown or undeclared streams (DSK-037)', () => {
    expect(() => encodeFrame({ v: 1, s: 'exec', t: 'run' })).toThrow(UnknownStreamError);
    expect(() => encodeFrame({ v: 1, s: 'docker', t: 'build' })).toThrow(UnknownStreamError);
    expect(() => encodeFrame({ v: 1, s: '', t: 'test' })).toThrow(UnknownStreamError);
  });

  it('accepts all 7 approved streams', () => {
    for (const stream of VM_STREAMS) {
      const frame: VmEnvelope =
        stream === 'port'
          ? { v: 1, s: 'port', id: 'conn', t: 'close' }
          : { v: 1, s: stream, t: 'test-event' };
      expect(() => encodeFrame(frame)).not.toThrow();
    }
  });

  it('rejects invalid envelope "t" and "id"', () => {
    // Missing t
    expect(() => encodeFrame({ v: 1, s: 'sys' })).toThrow(InvalidEnvelopeError);
    // Empty t
    expect(() => encodeFrame({ v: 1, s: 'sys', t: '' })).toThrow(InvalidEnvelopeError);
    // t too long (> 64 chars)
    expect(() => encodeFrame({ v: 1, s: 'sys', t: 'a'.repeat(65) })).toThrow(InvalidEnvelopeError);
    // id empty
    expect(() => encodeFrame({ v: 1, s: 'sys', t: 'ping', id: '' })).toThrow(InvalidEnvelopeError);
    // id too long (> 128 chars)
    expect(() => encodeFrame({ v: 1, s: 'sys', t: 'ping', id: 'x'.repeat(129) })).toThrow(
      InvalidEnvelopeError,
    );
  });

  it('rejects oversized frame exceeding MAX_VM_FRAME_BYTES', () => {
    const hugePayload = 'x'.repeat(MAX_VM_FRAME_BYTES + 10);
    const hugeFrame = {
      v: 1,
      s: 'fs',
      t: 'write',
      data: hugePayload,
    };
    expect(() => encodeFrame(hugeFrame)).toThrow(FrameTooLargeError);
  });

  it('rejects non-object frame', () => {
    expect(() => encodeFrame(null)).toThrow(MalformedFrameError);
    expect(() => encodeFrame('string')).toThrow(MalformedFrameError);
    expect(() => encodeFrame([1, 2, 3])).toThrow(MalformedFrameError);
  });
});

describe('decodeFrame', () => {
  it('decodes a valid JSON line into VmEnvelope', () => {
    const json = JSON.stringify({ v: 1, s: 'lsp', t: 'publishDiagnostics', params: {} });
    const decoded = decodeFrame(json);
    expect(decoded.v).toBe(1);
    expect(decoded.s).toBe('lsp');
    expect(decoded.t).toBe('publishDiagnostics');
  });

  it('rejects line exceeding MAX_VM_FRAME_BYTES', () => {
    const huge = 'a'.repeat(MAX_VM_FRAME_BYTES + 1);
    expect(() => decodeFrame(huge)).toThrow(FrameTooLargeError);
  });

  it('rejects malformed JSON', () => {
    expect(() => decodeFrame('{ "v": 1, incomplete')).toThrow(MalformedFrameError);
    expect(() => decodeFrame('plain text line')).toThrow(MalformedFrameError);
    expect(() => decodeFrame('12345')).toThrow(MalformedFrameError);
    expect(() => decodeFrame('[1, 2, 3]')).toThrow(MalformedFrameError);
    expect(() => decodeFrame('null')).toThrow(MalformedFrameError);
  });

  it('rejects mismatched version on decode', () => {
    const wrongV = JSON.stringify({ v: 2, s: 'sys', t: 'hello' });
    expect(() => decodeFrame(wrongV)).toThrow(VersionMismatchError);

    const missingV = JSON.stringify({ s: 'sys', t: 'hello' });
    expect(() => decodeFrame(missingV)).toThrow(VersionMismatchError);
  });

  it('rejects unknown stream on decode', () => {
    const wrongS = JSON.stringify({ v: 1, s: 'unknownStream', t: 'hello' });
    expect(() => decodeFrame(wrongS)).toThrow(UnknownStreamError);
  });

  it('rejects invalid envelope structure on decode', () => {
    const missingT = JSON.stringify({ v: 1, s: 'sys' });
    expect(() => decodeFrame(missingT)).toThrow(InvalidEnvelopeError);
  });
});

describe('StreamingFrameDecoder', () => {
  it('parses a single frame delivered in multiple chunks', () => {
    const decoder = new StreamingFrameDecoder();
    const frame: VmEnvelope = { v: 1, s: 'runner', t: 'ready' };
    const wire = encodeFrame(frame);

    const part1 = wire.slice(0, 10);
    const part2 = wire.slice(10, 25);
    const part3 = wire.slice(25);

    expect(decoder.push(part1)).toEqual([]);
    expect(decoder.push(part2)).toEqual([]);
    const result = decoder.push(part3);
    expect(result).toHaveLength(1);
    expect(result[0]).toEqual(frame);
  });

  it('parses multiple frames delivered in a single chunk', () => {
    const decoder = new StreamingFrameDecoder();
    const f1: VmEnvelope = { v: 1, s: 'sys', t: 'health' };
    const f2: VmEnvelope = { v: 1, s: 'fs', t: 'stat', path: 'README.md' };
    const f3: VmEnvelope = { v: 1, s: 'control', t: 'ping' };

    const chunk = `${encodeFrame(f1)}${encodeFrame(f2)}${encodeFrame(f3)}`;
    const parsed = decoder.push(chunk);

    expect(parsed).toHaveLength(3);
    expect(parsed[0]).toEqual(f1);
    expect(parsed[1]).toEqual(f2);
    expect(parsed[2]).toEqual(f3);
  });

  it('handles multi-byte UTF-8 split across chunk boundary without corruption', () => {
    const decoder = new StreamingFrameDecoder();
    const frame: VmEnvelope = {
      v: 1,
      s: 'fs',
      t: 'write',
      path: 'test.txt',
      text: '🚀 ñandú café 🌟',
    };
    const wire = Buffer.from(encodeFrame(frame), 'utf8');

    // Split right in the middle of the 4-byte rocket emoji bytes (bytes 0..4)
    const splitPoint = wire.indexOf(Buffer.from('🚀')) + 2;
    const chunkA = wire.subarray(0, splitPoint);
    const chunkB = wire.subarray(splitPoint);

    expect(decoder.push(chunkA)).toEqual([]);
    const res = decoder.push(chunkB);
    expect(res).toHaveLength(1);
    expect(res[0]?.['text']).toBe('🚀 ñandú café 🌟');
  });

  it('ignores empty lines and whitespace between frames', () => {
    const decoder = new StreamingFrameDecoder();
    const frame: VmEnvelope = { v: 1, s: 'sys', t: 'health' };
    const chunk = `\n   \n\r\n${encodeFrame(frame)}\n\n`;
    const res = decoder.push(chunk);
    expect(res).toHaveLength(1);
    expect(res[0]).toEqual(frame);
  });

  it('throws MalformedFrameError when stream ends with truncated frame (unexpected EOF)', () => {
    const decoder = new StreamingFrameDecoder();
    decoder.push('{"v":1,"s":"sys","t":"hel');
    expect(() => decoder.end()).toThrow(MalformedFrameError);
  });

  it('fails closed with FrameTooLargeError when incoming stream exceeds maxFrameBytes without newline', () => {
    const decoder = new StreamingFrameDecoder({ maxFrameBytes: 1024 });
    const hugeChunk = 'x'.repeat(1025);
    expect(() => decoder.push(hugeChunk)).toThrow(FrameTooLargeError);
  });

  it('fails closed when cumulative partial chunks exceed maxFrameBytes', () => {
    const decoder = new StreamingFrameDecoder({ maxFrameBytes: 500 });
    decoder.push('x'.repeat(300));
    expect(() => decoder.push('x'.repeat(250))).toThrow(FrameTooLargeError);
  });
});

describe('FrameDecoderStream and FrameEncoderStream', () => {
  it('transforms binary stream into VmEnvelope objects', async () => {
    const decoderStream = new FrameDecoderStream();
    const frame1: VmEnvelope = { v: 1, s: 'sys', t: 'hello', secret: '1234567890123456' };
    const frame2: VmEnvelope = { v: 1, s: 'runner', t: 'ready' };

    const received: VmEnvelope[] = [];
    decoderStream.on('data', (f: VmEnvelope) => received.push(f));

    const source = new Readable({
      read() {
        this.push(encodeFrame(frame1));
        this.push(encodeFrame(frame2));
        this.push(null);
      },
    });

    await new Promise<void>((resolve, reject) => {
      decoderStream.on('end', resolve);
      decoderStream.on('error', reject);
      source.pipe(decoderStream);
    });

    expect(received).toHaveLength(2);
    expect(received[0]).toEqual(frame1);
    expect(received[1]).toEqual(frame2);
  });

  it('transforms VmEnvelope stream into encoded wire strings', async () => {
    const encoderStream = new FrameEncoderStream();
    const frame: VmEnvelope = { v: 1, s: 'sys', t: 'health' };

    let output = '';
    encoderStream.on('data', (chunk: string) => {
      output += chunk;
    });

    await new Promise<void>((resolve, reject) => {
      encoderStream.on('finish', resolve);
      encoderStream.on('error', reject);
      encoderStream.write(frame);
      encoderStream.end();
    });

    expect(output).toBe('{"v":1,"s":"sys","t":"health"}\n');
  });

  it('emits error on decoder stream when input frame is malformed', async () => {
    const decoderStream = new FrameDecoderStream();

    const errorPromise = new Promise<Error>((resolve) => {
      decoderStream.on('error', resolve);
    });

    decoderStream.write('invalid json line\n');
    const err = await errorPromise;
    expect(err).toBeInstanceOf(MalformedFrameError);
  });
});
