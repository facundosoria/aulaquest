import { describe, expect, it } from 'vitest';
import {
  MAX_FRAME_BYTES,
  createLineSplitter,
  frameSequence,
  signBridgeFrame,
  verifyBridgeFrame,
} from './runner-protocol';

describe('bridge frame signatures', () => {
  const frame = { t: 'cancel', conn: 3 } as const;

  it('verifies a frame signed with the same secret and sequence number', () => {
    const signed = signBridgeFrame('s3cret', 0, frame);
    expect(verifyBridgeFrame('s3cret', JSON.parse(JSON.stringify(signed)), 0)).toEqual(signed);
  });

  it('rejects another secret, another sequence number, a tampered body and junk', () => {
    const signed = signBridgeFrame('s3cret', 5, frame);
    expect(verifyBridgeFrame('other', signed, 5)).toBeUndefined();
    expect(verifyBridgeFrame('s3cret', signed, 6)).toBeUndefined();
    expect(verifyBridgeFrame('s3cret', { ...signed, conn: 4 }, 5)).toBeUndefined();
    expect(verifyBridgeFrame('s3cret', { ...signed, mac: 'zz' }, 5)).toBeUndefined();
    expect(verifyBridgeFrame('s3cret', null, 5)).toBeUndefined();
    expect(verifyBridgeFrame('s3cret', [signed], 5)).toBeUndefined();
    expect(verifyBridgeFrame('s3cret', frame, 5)).toBeUndefined();
  });
});

describe('createLineSplitter', () => {
  it('emits complete lines across chunks and skips blank lines', () => {
    const lines: string[] = [];
    const splitter = createLineSplitter((line) => lines.push(line));
    splitter.push('{"a":1}\n{"b"');
    splitter.push(':2}\n\n');
    splitter.push('tail');
    expect(lines).toEqual(['{"a":1}', '{"b":2}']);
  });

  it('drops an oversized line and recovers on the next one', () => {
    const lines: string[] = [];
    let overflows = 0;
    const splitter = createLineSplitter(
      (line) => lines.push(line),
      () => (overflows += 1),
    );
    splitter.push('x'.repeat(MAX_FRAME_BYTES + 1));
    splitter.push('more\nok\n');
    expect(overflows).toBe(1);
    expect(lines).toEqual(['ok']);

    // Also when the whole oversized line arrives in a single chunk.
    splitter.push(`${'y'.repeat(MAX_FRAME_BYTES + 1)}\nagain\n`);
    expect(overflows).toBe(2);
    expect(lines).toEqual(['ok', 'again']);
  });
});

describe('frameSequence', () => {
  it('reads the sequence number of a frame-shaped value', () => {
    expect(frameSequence({ n: 7 })).toBe(7);
    expect(frameSequence({ n: 0, mac: 'x' })).toBe(0);
  });

  it('is undefined for values without a usable sequence number', () => {
    expect(frameSequence(null)).toBeUndefined();
    expect(frameSequence('n: 1')).toBeUndefined();
    expect(frameSequence([{ n: 1 }])).toBeUndefined();
    expect(frameSequence({ n: 1.5 })).toBeUndefined();
    expect(frameSequence({ n: '1' })).toBeUndefined();
    expect(frameSequence({})).toBeUndefined();
  });
});
