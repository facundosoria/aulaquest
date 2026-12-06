import type { StatusFamily } from '../../../core/ui/status/status-tone';
import { CreditAvailability, CreditDirection } from './ai-credit.models';

/** Visual status family of an availability: only a real block reads as failed. */
export function availabilityStatusTone(status: CreditAvailability['status']): StatusFamily {
  switch (status) {
    case 'INSUFFICIENT_BUDGET':
      return 'failed';
    case 'NOT_ENFORCED':
      return 'idle';
    case 'CHECK_ON_REQUEST':
      return 'running';
    default:
      return 'attention';
  }
}

/** Presentation only: preserve every reported digit, including fractional and negative zero. */
export function formatCreditDecimal(
  value: string,
  locale: string,
  direction?: CreditDirection,
): string {
  const match = /^(-?)(\d+)(?:\.(\d+))?$/.exec(value);
  if (!match) return value;
  const [, sign, integer, fraction] = match;
  const parts = new Intl.NumberFormat(locale).formatToParts(1000.1);
  const group = parts.find(part => part.type === 'group')?.value ?? ',';
  const decimal = parts.find(part => part.type === 'decimal')?.value ?? '.';
  const grouped = integer.replace(/\B(?=(\d{3})+(?!\d))/g, group);
  const prefix = sign || (direction === 'DEBIT' ? '-' : direction === 'CREDIT' ? '+' : '');
  return `${prefix}${grouped}${fraction === undefined ? '' : decimal + fraction}`;
}

/** Decide visibility only, without calculating, adding or rounding monetary values. */
export function hasCreditValue(value: string): boolean {
  return /[1-9]/.test(value);
}

/** Whether a reported decimal has a nonzero fraction; reads the text, never calculates. */
export function hasCreditFraction(value: string): boolean {
  return /\.\d*[1-9]/.test(value);
}

/** The wire leaves kind/quality open to future values. Unknown values have a safe label. */
export function creditLabelKey(
  group: 'kinds' | 'qualities' | 'reservationStates',
  value: string | null,
): string {
  const known: Record<typeof group, readonly string[]> = {
    kinds: [
      'INITIAL_ALLOCATION',
      'TOP_UP',
      'ALLOCATION',
      'CONSUMPTION',
      'ADJUSTMENT',
      'RECONCILIATION',
      'SETTLEMENT',
      'REQUEST_ENVELOPE',
      'HISTORICAL_CONSUMPTION',
      'ATTEMPT_RETENTION',
      'FIXED_RESERVATION',
    ],
    qualities: [
      'CALCULATED',
      'ESTIMATED',
      'PARTIAL',
      'UNKNOWN',
      'RECORDED',
      'CURRENT_STATE',
      'PENDING',
    ],
    reservationStates: [
      'OPEN',
      'CLOSED',
      'HELD',
      'NO_RETAINED_BALANCE',
      'EXPOSED',
      'CONFIRMED',
      'RELEASED',
    ],
  };
  return `aiCredits.${group}.${value !== null && known[group].includes(value) ? value : 'unknown'}`;
}

/** Inclusive UTC date range from the credit contract, without an invented year restriction. */
export function creditRangeIsValid(from: string, to: string): boolean {
  if (!from && !to) return true;
  const day = (value: string): number | null => {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
    const date = new Date(`${value}T00:00:00.000Z`);
    return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value
      ? date.getTime()
      : null;
  };
  const first = day(from);
  const last = day(to);
  return first !== null && last !== null && first <= last && (last - first) / 86_400_000 < 366;
}
