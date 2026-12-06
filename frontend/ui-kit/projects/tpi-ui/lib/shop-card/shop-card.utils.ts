import { ItemKind } from '../item-icon/item-icon.models';
import { mergeLabels } from '../labels';

/** Header colour family of a shop card. */
export type ShopCardArtTone = 'primary' | 'secondary' | 'danger' | 'gold' | 'success' | 'neutral';

/** Fixed header colour per item kind: shield blue, XP violet, lives red, coins gold. */
export function artToneForKind(kind: ItemKind | null): ShopCardArtTone {
  switch (kind) {
    case 'shield':
      return 'primary';
    case 'xp':
    case 'xp-boost':
      return 'secondary';
    case 'heart':
    case 'chest-hearts':
      return 'danger';
    case 'coin':
    case 'coins-boost':
    case 'chest-coins':
      return 'gold';
    default:
      return 'neutral';
  }
}

/** Parses an ISO string or Date; returns `null` for missing or invalid values. */
export function toDate(value: Date | string | null | undefined): Date | null {
  if (value == null || value === '') return null;
  const date = value instanceof Date ? value : new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** Share of the period already elapsed, clamped to 0–1; `null` when the period is unknown. */
export function elapsedShare(start: Date | null, end: Date | null, now: number): number | null {
  if (!start || !end) return null;
  const total = end.getTime() - start.getTime();
  if (total <= 0) return 1;
  return Math.min(1, Math.max(0, (now - start.getTime()) / total));
}

/** Locale used when the given one is not a valid BCP 47 tag (for example `es_AR`). */
const FALLBACK_LOCALE = 'es-AR';

/** `locale` when the runtime accepts it, otherwise the fallback; never throws. */
function safeLocale(locale: string): string {
  try {
    return Intl.NumberFormat.supportedLocalesOf(locale).length ? locale : FALLBACK_LOCALE;
  } catch {
    return FALLBACK_LOCALE;
  }
}

/** «dd/mm» in the given locale; an invalid locale falls back instead of throwing. */
export function dayMonth(date: Date, locale: string): string {
  return new Intl.DateTimeFormat(safeLocale(locale), { day: '2-digit', month: '2-digit' }).format(
    date,
  );
}

/** Amount with the locale's digit grouping («1.200.000» in es-AR); never throws. */
export function formatAmount(value: number, locale: string): string {
  return value.toLocaleString(safeLocale(locale));
}

/**
 * The kit's `mergeLabels`, also applied inside one nested record (`stages`, `statuses`), and
 * ignoring `null` keys as well as `undefined` ones.
 */
export function mergeNestedLabels<T extends object, K extends keyof T>(
  defaults: T,
  overrides: Partial<T> | null | undefined,
  nested: K,
): T {
  const top = withoutEmpty(overrides);
  const inner = withoutEmpty(top[nested] as Partial<T[K] & object> | undefined);
  return {
    ...mergeLabels(defaults, top),
    [nested]: mergeLabels(defaults[nested] as T[K] & object, inner),
  } as T;
}

/** «Cerró dd/mm» built with `closedOn`, or `''` when there is no valid end date. */
export function closingText(
  end: Date | null,
  locale: string,
  closedOn: (date: string) => string,
): string {
  return end ? closedOn(dayMonth(end, locale)) : '';
}

/** Copy of `obj` without the keys whose value is `null` or `undefined`. */
export function withoutEmpty<T extends object>(obj: T | null | undefined): Partial<T> {
  return Object.fromEntries(
    Object.entries(obj ?? {}).filter(([, value]) => value != null),
  ) as Partial<T>;
}

/** Whole number >= 0; `null`, `undefined`, `NaN` and `Infinity` become 0. */
export function toAmount(value: number | null | undefined): number {
  return value != null && Number.isFinite(value) ? Math.max(0, Math.trunc(value)) : 0;
}

/** Like `toAmount`, but keeps «no value» as `null`: `null`, `undefined`, `NaN` and `Infinity` → `null`. */
export function toOptionalAmount(value: number | null | undefined): number | null {
  return value != null && Number.isFinite(value) ? Math.max(0, Math.trunc(value)) : null;
}
