import { describe, expect, it } from 'vitest';

import { HIDDEN_VALUE, formatCount, formatNps, formatPercent } from './kpi-format.util';

describe('kpi-format.util', () => {
  describe('formatPercent', () => {
    it('shows one decimal and a percent sign', () => {
      expect(formatPercent(81.2)).toBe('81.2 %');
      expect(formatPercent(100)).toBe('100.0 %');
      expect(formatPercent(0)).toBe('0.0 %');
    });

    it('rounds to one decimal', () => {
      expect(formatPercent(76.66)).toBe('76.7 %');
    });

    it('shows a dash for a value the backend hides', () => {
      expect(formatPercent(null)).toBe('–');
      expect(formatPercent(undefined)).toBe('–');
    });
  });

  describe('formatCount', () => {
    it('shows the count as it is, zero included', () => {
      expect(formatCount(15)).toBe('15');
      expect(formatCount(0)).toBe('0');
    });

    it('shows a dash while the count is hidden', () => {
      expect(formatCount(null)).toBe('–');
      expect(formatCount(undefined)).toBe('–');
    });
  });

  describe('formatNps', () => {
    it('shows one decimal', () => {
      expect(formatNps(32.3)).toBe('32.3');
      expect(formatNps(0)).toBe('0.0');
      expect(formatNps(-15.4)).toBe('-15.4');
    });

    it('shows a dash while the score is hidden', () => {
      expect(formatNps(null)).toBe('–');
      expect(formatNps(undefined)).toBe('–');
    });
  });

  it('uses one dash for everything hidden', () => {
    expect(HIDDEN_VALUE).toBe('–');
  });
});
