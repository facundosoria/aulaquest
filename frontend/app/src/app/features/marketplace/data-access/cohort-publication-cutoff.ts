import { parseMarketDateTime } from './offer-publication';

/** Exclusive midnight after the cohort's calendar endDate, in Buenos Aires (UTC-03). */
export function cohortPublicationCutoff(endDate: string | null | undefined): Date | undefined {
  const match = /^(\d{4})-(\d{2})-(\d{2})(?:$|T)/.exec(endDate ?? '');
  if (!match) return undefined;
  const [, year, month, day] = match.map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  if (
    date.getUTCFullYear() !== year ||
    date.getUTCMonth() !== month - 1 ||
    date.getUTCDate() !== day
  )
    return undefined;
  return new Date(date.getTime() + 27 * 60 * 60 * 1000);
}

/** Only whole minutes fit before the exclusive cutoff; missing context fails closed. */
export function remainingPublicationMinutes(
  endDate: string | null | undefined,
  now = new Date(),
): number {
  const cutoff = cohortPublicationCutoff(endDate);
  return cutoff ? Math.max(0, Math.floor((cutoff.getTime() - now.getTime()) / 60000)) : 0;
}

/**
 * The instant to show for a publication deadline.
 *
 * The cohort's cutoff is exclusive, so a deadline at or past it reads as the last
 * minute the offer is on sale (cutoff - 1 min); an earlier, own deadline is shown
 * as it is. Without a known cutoff the deadline is left untouched.
 *
 * @param publicationExpiresAt the deadline as tpi-market sends it, or an instant
 * @param cohortEndDate the cohort's calendar end date
 * @returns the instant to display, or `undefined` when there is no valid deadline
 */
export function publicationExpiryForDisplay(
  publicationExpiresAt: string | Date | null | undefined,
  cohortEndDate: string | null | undefined,
): Date | undefined {
  const expiresAt =
    publicationExpiresAt instanceof Date
      ? publicationExpiresAt
      : parseMarketDateTime(publicationExpiresAt);
  if (!expiresAt || Number.isNaN(expiresAt.getTime())) return undefined;
  const cutoff = cohortPublicationCutoff(cohortEndDate);
  return cutoff && expiresAt.getTime() >= cutoff.getTime()
    ? new Date(cutoff.getTime() - 60000)
    : expiresAt;
}
