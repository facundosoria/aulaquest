import { describe, expect, it } from 'vitest';
import { createLineDeduper } from './egress-proxy-channel';

const line = (t: string, message: string): string => `{"t":"${t}","msg":"${message}"}\n`;

function setup() {
  const out: string[] = [];
  return { out, deduper: createLineDeduper((l) => out.push(l)) };
}

describe('createLineDeduper', () => {
  it('buffers a partial line until its newline arrives', () => {
    const { out, deduper } = setup();
    deduper.push('abc');
    expect(out).toEqual([]);
    deduper.push('def\n');
    expect(out).toEqual(['abcdef\n']);
  });

  it('forwards every complete line of one chunk, ignoring empty lines', () => {
    const { out, deduper } = setup();
    deduper.push('a\n\nb\n');
    expect(out).toEqual(['a\n', 'b\n']);
  });

  it('forwards lines without a timestamp and tracks the newest timestamp seen', () => {
    const { out, deduper } = setup();
    expect(deduper.lastSeen()).toBeUndefined();
    deduper.push('no timestamp here\n');
    deduper.push(line('2026-10-03T12:00:00.000Z', 'a'));
    deduper.push(line('2026-10-03T12:00:01.000Z', 'b'));
    expect(out).toHaveLength(3);
    expect(deduper.lastSeen()).toBe('2026-10-03T12:00:01.000Z');
  });

  it('drops the replayed prefix and keeps the same-millisecond lines after it', () => {
    const t = '2026-10-03T12:00:00.000Z';
    const { out, deduper } = setup();
    deduper.push(line(t, 'a'));
    deduper.push(line(t, 'b'));
    expect(out).toHaveLength(2);

    deduper.beginReplay();
    deduper.push(line(t, 'a'));
    deduper.push(line(t, 'b'));
    expect(out).toHaveLength(2);

    deduper.push(line(t, 'c'));
    expect(out).toHaveLength(3);
    expect(out[2]).toContain('"c"');
  });

  it('drops older lines during a replay and resumes on a newer timestamp', () => {
    const { out, deduper } = setup();
    deduper.push(line('2026-10-03T12:00:01.000Z', 'a'));

    deduper.beginReplay();
    deduper.push(line('2026-10-03T12:00:00.000Z', 'old'));
    expect(out).toHaveLength(1);

    deduper.push(line('2026-10-03T12:00:02.000Z', 'new'));
    expect(out).toHaveLength(2);

    deduper.push(line('2026-10-03T12:00:01.500Z', 'older'));
    expect(out).toHaveLength(3);
  });

  it('does not drop anything when there is nothing to replay', () => {
    const { out, deduper } = setup();
    deduper.beginReplay();
    deduper.push(line('2026-10-03T12:00:00.000Z', 'a'));
    expect(out).toHaveLength(1);
  });
});
