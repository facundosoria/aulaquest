import type {
  ConsumptionPeriod,
  DomainsConsumption,
} from '../../admin/slices/17-ai-consumption/data-access/ai-consumption.models';
import type { CohortParticipant } from './cohort-participant.models';
import type { DecimalUsd } from '../../admin/slices/17-ai-consumption/data-access/decimal-usd';

/** Physical usage totals; amounts remain exact decimal strings. */
export interface CourseAiUsage {
  calls: number;
  tokensIn: number;
  tokensOut: number;
  costUsd: DecimalUsd;
}

/** Cohort summary, deliberately separate from the ADMIN summary and its financial balances. */
export interface CourseAiSummary extends CourseAiUsage {
  courseCohortId: string;
  period: ConsumptionPeriod;
  includeNonAi: boolean;
  estimated: boolean;
  providers: (CourseAiUsage & { provider: string })[];
}

/** A progressively collected roster, not a fabricated single backend page. */
export interface CourseAiRoster {
  students: readonly CohortParticipant[];
  expectedCount: number;
  pendingPages: number;
  failedPages: readonly number[];
  complete: boolean;
}

/** Immutable snapshot used by reactive cohort queries. */
export interface CourseAiQuery {
  cohortId: string;
  from: string;
  to: string;
  includeNonAi: boolean;
}

export type CourseAiDomains = DomainsConsumption;
export type CourseAiRangeError = 'invalidDate' | 'reversedRange' | 'rangeTooLong';

/** Default range uses UTC, matching the backend rather than the browser's timezone. */
export function courseAiDefaultRange(now = new Date()): { from: string; to: string } {
  const to = now.toISOString().slice(0, 10);
  return { from: `${to.slice(0, 7)}-01`, to };
}

/** Validate calendar dates without clamping an invalid range or issuing a request. */
export function courseAiRangeError(from: string, to: string): CourseAiRangeError | null {
  const first = isoDay(from);
  const last = isoDay(to);
  if (first === null || last === null) return 'invalidDate';
  if (first > last) return 'reversedRange';
  return (last - first) / 86_400_000 >= 366 ? 'rangeTooLong' : null;
}

function isoDay(value: string): number | null {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const year = Number(value.slice(0, 4));
  if (year < 2000 || year > 2100) return null;
  const date = new Date(`${value}T00:00:00.000Z`);
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value
    ? date.getTime()
    : null;
}
