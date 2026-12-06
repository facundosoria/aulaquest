import { describe, expect, it } from 'vitest';

import { TimeseriesPoint } from './ai-consumption.models';
import {
  formatUtcDate,
  hasNoConsumption,
  isZeroUsd,
  periodLabel,
  toChartValue,
} from './timeseries-format';

function point(overrides: Partial<TimeseriesPoint> = {}): TimeseriesPoint {
  return {
    periodStart: '2026-10-01',
    periodEnd: '2026-10-01',
    costUsd: '0.0000',
    calls: 0,
    tokensIn: 0,
    tokensOut: 0,
    isPartial: false,
    ...overrides,
  };
}

describe('isZeroUsd', () => {
  it('reads zero from the text', () => {
    expect(isZeroUsd('0.0000')).toBe(true);
    expect(isZeroUsd('0')).toBe(true);
    expect(isZeroUsd('0.0001')).toBe(false);
  });
});

describe('toChartValue', () => {
  it('turns the amount into a number only for the bar', () => {
    expect(toChartValue('3.2000')).toBe(3.2);
    expect(toChartValue('n/a')).toBe(0);
  });
});

describe('formatUtcDate', () => {
  it('shows the date the server sent, without shifting it to the browser time zone', () => {
    // new Date('2026-10-01') read in UTC-3 would be the 30th of September.
    expect(formatUtcDate('2026-10-01', 'es-AR')).toBe('01/10/2026');
    expect(formatUtcDate('2026-01-01', 'es-AR')).toBe('01/01/2026');
  });

  it('shows a day that does not exist as it came, instead of moving it to the next month', () => {
    expect(formatUtcDate('2026-02-30', 'es-AR')).toBe('2026-02-30');
  });

  it('shows an unexpected text as it came', () => {
    expect(formatUtcDate('pronto', 'es-AR')).toBe('pronto');
  });
});

describe('periodLabel', () => {
  it('labels a day or a week by its first day', () => {
    expect(periodLabel(point({ periodStart: '2026-09-28' }), 'week', 'es-AR')).toBe('28/09');
    expect(periodLabel(point({ periodStart: '2026-10-01' }), 'day', 'es-AR')).toBe('01/10');
  });

  it('labels a month by its name and year, in UTC', () => {
    const label = periodLabel(point({ periodStart: '2026-10-01' }), 'month', 'es-AR');
    expect(label).toMatch(/oct/i);
    expect(label).toContain('2026');
  });
});

describe('hasNoConsumption', () => {
  it('is true when every period is zero', () => {
    expect(hasNoConsumption([point(), point({ periodStart: '2026-10-02' })])).toBe(true);
  });

  it('is true for an empty list', () => {
    expect(hasNoConsumption([])).toBe(true);
  });

  it('is false as soon as one period has calls or cost', () => {
    expect(hasNoConsumption([point(), point({ calls: 1 })])).toBe(false);
    expect(hasNoConsumption([point(), point({ costUsd: '0.0001' })])).toBe(false);
  });
});
