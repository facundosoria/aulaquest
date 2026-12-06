import { describe, expect, it } from 'vitest';

import {
  NO_FILTERS,
  ReportTableFilters,
  activeFilterCount,
  activeRangeCount,
  normalizeText,
  parseBound,
} from './report-table-filter';

const filters = (patch: Partial<ReportTableFilters>): ReportTableFilters => ({
  ...NO_FILTERS,
  ...patch,
});

describe('normalizeText', () => {
  it('lowercasesAndDropsAccents', () => {
    expect(normalizeText('  Programación I ')).toBe('programacion i');
  });
});

describe('parseBound', () => {
  it.each([
    ['', null],
    ['  ', null],
    ['abc', null],
    ['70', 70],
    ['82,5', 82.5],
    [' 3.5 ', 3.5],
    ['0', 0],
  ])('reads "%s" as %s', (text, expected) => {
    expect(parseBound(text)).toBe(expected);
  });
});

describe('activeFilterCount', () => {
  it('nothing_isZero', () => {
    expect(activeFilterCount(NO_FILTERS)).toBe(0);
  });

  it('countsTheSearchEachChosenDimensionAndEachMetricWithABound', () => {
    const active = filters({
      query: 'prog',
      dimensions: { COURSE: 'Bases de Datos', WEEK: '' },
      ranges: {
        APPROVAL_RATE: { min: '10', max: '' },
        FAILURE_RATE: { min: '', max: '' },
      },
    });

    expect(activeFilterCount(active)).toBe(3);
    expect(activeRangeCount(active)).toBe(1);
  });

  it('aSearchOfBlanks_doesNotCount', () => {
    expect(activeFilterCount(filters({ query: '   ' }))).toBe(0);
  });
});
