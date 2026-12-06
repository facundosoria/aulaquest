import type { ScatterSeriesOption } from 'echarts';

import { workProfileOptions } from './evidence-work-profile-options';

const labels = {
  lines: 'Lines',
  paste: 'Paste',
  insertion: 'Insertion',
  time: (atMs: number): string => String(atMs),
};

describe('workProfileOptions', () => {
  const points = [
    { atMs: 1000, lines: 5, eventId: 'e1' },
    { atMs: 3000, lines: 900, eventId: 'e2' },
  ];

  it('draws the code as an area and each insertion as a bubble sized by its lines', () => {
    const options = workProfileOptions(
      points,
      [
        { atMs: 3000, eventId: 'e2', type: 'EDITOR_PASTE', file: 'a.html', lines: 900 },
        { atMs: 2000, eventId: 'e3', type: 'EDITOR_INSERTION', file: 'a.html', lines: 9 },
      ],
      labels,
    );
    const series = options.series as { type: string; id: string }[];
    expect(series.map(entry => entry.type)).toEqual(['line', 'scatter']);
    const bubbles = (series[1] as ScatterSeriesOption).data as {
      value: number[];
      eventId: string;
      symbolSize: number;
    }[];
    expect(bubbles[0].value).toEqual([1, 900]);
    expect(bubbles[1].value).toEqual([0, 5]);
    expect(bubbles[0].symbolSize).toBeGreaterThan(bubbles[1].symbolSize);
    expect(bubbles[0].eventId).toBe('e2');
  });

  it('draws no band for the absences and tolerates an insertion without lines', () => {
    const options = workProfileOptions(
      points,
      [{ atMs: 1000, eventId: null, type: 'EDITOR_PASTE', file: null, lines: null }],
      labels,
    );
    const series = options.series as { markArea?: unknown; data: unknown[] }[];
    expect(series[0].markArea).toBeUndefined();
    expect(series[1].data.length).toBe(1);
  });
});
