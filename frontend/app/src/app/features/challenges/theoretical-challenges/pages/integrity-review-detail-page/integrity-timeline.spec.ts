import { describe, expect, it } from 'vitest';

import { TimelineEvent, collapseTimeline, orderTimeline } from './integrity-timeline';

const ev = (seq: number, type: string, clientTs: string): TimelineEvent => ({
  seq,
  type,
  clientTs,
});

describe('orderTimeline', () => {
  it('orders by the time the browser recorded, not by the server sequence', () => {
    const resent = [
      ev(53, 'KEYSTROKE_BURST', '2026-11-12T01:26:22Z'),
      ev(54, 'PASTE', '2026-11-12T01:26:20Z'),
      ev(55, 'WINDOW_FOCUS', '2026-11-12T01:24:08Z'),
    ];

    expect(orderTimeline(resent).map(event => event.seq)).toEqual([55, 54, 53]);
  });

  it('breaks a tie in time with the sequence', () => {
    const same = '2026-11-12T01:00:00Z';
    expect(orderTimeline([ev(9, 'PASTE', same), ev(2, 'PASTE', same)]).map(e => e.seq)).toEqual([
      2, 9,
    ]);
  });

  it('sends the events whose time does not parse to the end, by sequence', () => {
    const mixed = [
      ev(7, 'PASTE', 'not-a-date'),
      ev(9, 'PASTE', '2026-11-12T03:00:00Z'),
      ev(3, 'PASTE', ''),
      ev(8, 'PASTE', '2026-11-12T01:00:00Z'),
    ];

    expect(orderTimeline(mixed).map(e => e.seq)).toEqual([8, 9, 3, 7]);
  });

  it('does not change the events it is given', () => {
    const input = [ev(2, 'PASTE', '2026-11-12T01:00:00Z'), ev(1, 'PASTE', '2026-11-12T00:00:00Z')];
    orderTimeline(input);
    expect(input.map(e => e.seq)).toEqual([2, 1]);
  });
});

describe('collapseTimeline', () => {
  it('collapses a burst of window focus changes into one row with its count and range', () => {
    const burst = Array.from({ length: 230 }, (_, i) =>
      ev(100 + i, 'WINDOW_FOCUS', `2026-11-12T01:00:${String(i % 60).padStart(2, '0')}Z`),
    );
    const rows = collapseTimeline(burst);

    expect(rows).toHaveLength(1);
    expect(rows[0].count).toBe(230);
    expect(rows[0].first.seq).toBe(100);
    expect(rows[0].last.seq).toBe(329);
    expect(rows[0].events).toHaveLength(230);
  });

  it('keeps every other event on its own row and only merges consecutive focus changes', () => {
    const rows = collapseTimeline([
      ev(1, 'PASTE', '2026-11-12T01:00:00Z'),
      ev(2, 'WINDOW_FOCUS', '2026-11-12T01:00:01Z'),
      ev(3, 'WINDOW_FOCUS', '2026-11-12T01:00:02Z'),
      ev(4, 'PASTE', '2026-11-12T01:00:03Z'),
      ev(5, 'WINDOW_FOCUS', '2026-11-12T01:00:04Z'),
    ]);

    expect(rows.map(row => [row.first.type, row.count])).toEqual([
      ['PASTE', 1],
      ['WINDOW_FOCUS', 2],
      ['PASTE', 1],
      ['WINDOW_FOCUS', 1],
    ]);
  });

  it('returns no rows for no events', () => {
    expect(collapseTimeline([])).toEqual([]);
  });
});
