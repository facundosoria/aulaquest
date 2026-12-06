/**
 * Supported time spans for the Git credentials history filter.
 */
export type HistoryPeriod = 'all' | '24h' | '7d' | '30d' | 'custom';

export interface HistoryPeriodRange {
  from?: string;
  to?: string;
}

const SPAN_MS: Readonly<Record<Exclude<HistoryPeriod, 'all' | 'custom'>, number>> = {
  '24h': 24 * 60 * 60 * 1000,
  '7d': 7 * 24 * 60 * 60 * 1000,
  '30d': 30 * 24 * 60 * 60 * 1000,
};

function parseLocalDate(value: string): { year: number; month: number; day: number } | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(value.trim());
  if (!match) return null;
  return {
    year: Number(match[1]),
    month: Number(match[2]),
    day: Number(match[3]),
  };
}

/**
 * Computes the RFC3339 `from` and `to` query range for a given history period selection.
 *
 * - `all`: no range constraints returned (`{}`).
 * - `24h`, `7d`, `30d`: `from = now - span`, `to = undefined`.
 * - `custom`: `from = start of from day local`, `to = end of to day local`.
 *   Empty or invalid dates are omitted (`undefined`).
 */
export function historyPeriodRange(
  period: HistoryPeriod,
  from?: string | null,
  to?: string | null,
  now: Date = new Date(),
): HistoryPeriodRange {
  if (period === 'all') {
    return {};
  }

  if (period !== 'custom') {
    const span = SPAN_MS[period];
    return {
      from: new Date(now.getTime() - span).toISOString(),
    };
  }

  const result: HistoryPeriodRange = {};

  if (from) {
    const parts = parseLocalDate(from);
    if (parts) {
      result.from = new Date(parts.year, parts.month - 1, parts.day, 0, 0, 0, 0).toISOString();
    }
  }

  if (to) {
    const parts = parseLocalDate(to);
    if (parts) {
      result.to = new Date(parts.year, parts.month - 1, parts.day, 23, 59, 59, 999).toISOString();
    }
  }

  return result;
}
