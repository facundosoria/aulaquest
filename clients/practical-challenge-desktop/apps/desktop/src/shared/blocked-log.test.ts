import type { EgressBlockedPayload } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import { mergeBlocked } from './blocked-log';

const blocked = (extra: Partial<EgressBlockedPayload> = {}): EgressBlockedPayload => ({
  origin: 'RUNNER',
  runId: 'r-1',
  destinationHost: 'example.com',
  destinationPort: 443,
  protocol: 'tcp',
  count: 3,
  ...extra,
});

describe('mergeBlocked', () => {
  it('keeps one row per destination and run, growing its count, newest first', () => {
    let list: readonly EgressBlockedPayload[] = [];
    list = mergeBlocked(list, blocked());
    list = mergeBlocked(list, blocked({ destinationHost: 'other.example.org', count: 1 }));
    list = mergeBlocked(list, blocked({ count: 2 }));
    expect(list.map((b) => [b.destinationHost, b.count])).toEqual([
      ['example.com', 5],
      ['other.example.org', 1],
    ]);
  });

  it('does not merge different runs, ports or protocols', () => {
    let list: readonly EgressBlockedPayload[] = [];
    for (const extra of [
      {},
      { runId: 'r-2' },
      { destinationPort: 80 },
      { protocol: 'http' as const },
    ]) {
      list = mergeBlocked(list, blocked(extra));
    }
    expect(list).toHaveLength(4);
  });

  it('keeps the attempts of the IDE apart from those of a run', () => {
    const unattributed: EgressBlockedPayload = {
      origin: 'RUNNER',
      destinationHost: 'example.com',
      destinationPort: 443,
      protocol: 'tcp',
      count: 3,
    };
    let list: readonly EgressBlockedPayload[] = [];
    list = mergeBlocked(list, unattributed);
    list = mergeBlocked(list, { ...unattributed, origin: 'IDE' });
    expect(list).toHaveLength(2);
  });

  it('caps the list, dropping the oldest', () => {
    let list: readonly EgressBlockedPayload[] = [];
    for (const host of ['a', 'b', 'c']) {
      list = mergeBlocked(list, blocked({ destinationHost: `${host}.example.com` }), 2);
    }
    expect(list.map((b) => b.destinationHost)).toEqual(['c.example.com', 'b.example.com']);
  });
});
