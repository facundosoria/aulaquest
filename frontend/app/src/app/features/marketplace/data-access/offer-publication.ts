import { I18nPort } from '../../../core/i18n';
import type { RegionalFormatService } from '../../../core/format';

/**
 * Publication state of a managed offer as the professor sees it.
 *
 * tpi-market only reports `active`/`status` (`ACTIVE`/`INACTIVE`): an offer whose
 * `publicationExpiresAt` has passed keeps `active = true` in the database while
 * the storefront hides it (US-2402), so "expired" is derived here from the date.
 */
export type OfferPublicationState = 'ACTIVE' | 'INACTIVE' | 'EXPIRED';

export interface OfferPublicationStatusView {
  readonly state: OfferPublicationState;
  readonly label: string;
  readonly tone: 'success' | 'neutral';
}

const STATUS_TONES: Readonly<Record<OfferPublicationState, OfferPublicationStatusView['tone']>> = {
  ACTIVE: 'success',
  INACTIVE: 'neutral',
  EXPIRED: 'neutral',
};

const LOCAL_DATE_TIME = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?/;
const HAS_OFFSET = /(Z|[+-]\d{2}:?\d{2})$/i;

/**
 * Parses a tpi-market date-time.
 *
 * The backend serializes a `LocalDateTime` (no offset) taken from
 * `Clock.systemDefaultZone()`, and its containers run in UTC with no `TZ` set
 * (the platform also pins its databases to UTC). A value without offset is
 * therefore read as **UTC**, not as the browser's local time; reading it as
 * local time shifts every deadline by the browser's offset (3 h in Argentina).
 * A value with an explicit offset is honoured as such. Seconds are kept: the
 * backend compares the deadline at second precision.
 *
 * @returns the instant, or `undefined` when the value is missing or malformed
 */
export function parseMarketDateTime(value: string | null | undefined): Date | undefined {
  if (!value) {
    return undefined;
  }
  if (HAS_OFFSET.test(value)) {
    const time = Date.parse(value);
    return Number.isNaN(time) ? undefined : new Date(time);
  }
  const match = LOCAL_DATE_TIME.exec(value);
  if (!match) {
    return undefined;
  }
  const [, year, month, day, hours, minutes, seconds = 0] = match.map(part =>
    part === undefined ? undefined : Number(part),
  ) as number[];
  return new Date(Date.UTC(year, month - 1, day, hours, minutes, seconds));
}

/** True when the publication has a deadline and it has already been reached. */
export function isPublicationExpired(
  publicationExpiresAt: string | null | undefined,
  now: Date = new Date(),
): boolean {
  const expiresAt = parseMarketDateTime(publicationExpiresAt);
  return expiresAt !== undefined && expiresAt.getTime() <= now.getTime();
}

/** What the state helpers need from an offer. */
export interface PublicationSnapshot {
  readonly active: boolean;
  readonly publicationExpiresAt?: string;
  readonly publicationExpiredAt?: string;
  /**
   * State already resolved by the container against its ticking clock; when
   * present it wins over a fresh computation with `new Date()`.
   */
  readonly publicationState?: OfferPublicationState;
}

/** Expiry wins over `active`: an expired offer is never visible, whatever its flag says. */
export function publicationState(
  offer: PublicationSnapshot,
  now: Date = new Date(),
): OfferPublicationState {
  if (offer.publicationExpiredAt || isPublicationExpired(offer.publicationExpiresAt, now)) {
    return 'EXPIRED';
  }
  return offer.active ? 'ACTIVE' : 'INACTIVE';
}

/**
 * The label and tone of the publication state of an offer.
 * @param i18n translation port, read in the active language
 * @param offer the offer's publication data
 * @param now the instant to compare the deadline with
 * @returns the state, its label and its tone
 */
export function publicationStatusView(
  i18n: I18nPort,
  offer: PublicationSnapshot,
  now: Date = new Date(),
): OfferPublicationStatusView {
  const state = offer.publicationState ?? publicationState(offer, now);
  return {
    state,
    label: i18n.t(`marketplace.shop.publicationStatus.${state}`),
    tone: STATUS_TONES[state],
  };
}

/**
 * The day and hour of a publication deadline, in the format of the active language.
 * @param locale the locale of the active language
 * @param publicationExpiresAt the deadline as the backend sends it
 * @returns the formatted deadline, or "" when there is none
 */
export function formatPublicationExpiry(
  format: Pick<RegionalFormatService, 'dateTime'>,
  publicationExpiresAt: string | null | undefined,
): string {
  const expiresAt = parseMarketDateTime(publicationExpiresAt);
  return expiresAt ? format.dateTime(expiresAt) : '';
}
