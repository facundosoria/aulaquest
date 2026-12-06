import type { GenericMenuItem, ItemKind } from '@2026-p4-fe/ui';

import type { RegionalFormatService } from '../../../core/format';
import { I18nParams, I18nPort } from '../../../core/i18n';
import { StatusFamily } from '../../../core/ui/status/status-tone';
import { ItemType } from './catalog-manage.models';
import {
  AuctionDetail,
  AuctionListItem,
  AuctionLot,
  AuctionResponse,
  AuctionStatus,
} from './auction-manage.models';
import { ItemIcon, itemIconOf } from './item-icon';
import { parseMarketDateTime } from './offer-publication';

/**
 * Whether the screens offer to open a draft right away (`POST /auctions/{id}/open`). Turning it
 * off hides every "Open now" entry point at once, without touching the screens.
 */
export const AUCTION_OPEN_NOW_AVAILABLE = true;

/** The five groups the professor filters auctions by. */
export type AuctionStatusGroup = 'DRAFT' | 'SCHEDULED' | 'OPEN' | 'ENDED' | 'CANCELLED';

export const AUCTION_STATUS_GROUPS: readonly AuctionStatusGroup[] = [
  'OPEN',
  'SCHEDULED',
  'DRAFT',
  'ENDED',
  'CANCELLED',
];

/** The settlement steps, the closed, deserted and failed auctions all count as ended. */
export function auctionStatusGroup(status: AuctionStatus): AuctionStatusGroup {
  switch (status) {
    case 'DRAFT':
    case 'SCHEDULED':
    case 'OPEN':
    case 'CANCELLED':
      return status;
    default:
      return 'ENDED';
  }
}

/**
 * Ended (closed, deserted, settling or failed) and cancelled auctions take no more bids and
 * no more changes: the list dims their lot, like a paused offer.
 */
export function auctionIsOver(group: AuctionStatusGroup): boolean {
  return group === 'ENDED' || group === 'CANCELLED';
}

/** Shared status family of each state (see `core/ui/status/status-tone.ts`). */
export function auctionStatusFamily(status: AuctionStatus): StatusFamily {
  switch (status) {
    case 'OPEN':
      return 'running';
    case 'CLOSED':
      return 'done';
    case 'EVALUATING_WINNER':
    case 'CREDITING_ITEM':
    case 'CONFIRMING_LEDGER':
    case 'RELEASING_LOSERS':
      return 'attention';
    case 'CANCELLED':
    case 'FAILED_SETTLEMENT':
      return 'failed';
    default:
      return 'idle';
  }
}

/** Sprite of each item type; a lot of an unknown type shows the chest. */
export function auctionItemKind(type: ItemType | undefined): ItemKind {
  switch (type) {
    case 'SHIELD':
      return 'shield';
    case 'BOOST_XP':
      return 'xp-boost';
    case 'BOOST_COINS':
      return 'coins-boost';
    case 'LIFE':
      return 'heart';
    case 'AI_CREDITS':
      return 'ai-token';
    default:
      return 'chest';
  }
}

/** Rank of each group in the default order: running first, the ended ones last. */
const SCHEDULE_RANK: Readonly<Record<AuctionStatusGroup, number>> = {
  OPEN: 0,
  SCHEDULED: 1,
  DRAFT: 2,
  ENDED: 3,
  CANCELLED: 3,
};

/**
 * Default order of the list ("Próxima a abrir o cerrar"): open auctions by nearest close,
 * scheduled ones by nearest opening, drafts, then the ended and cancelled ones, latest first.
 * ISO-8601 local date-times compare as strings.
 */
export function compareAuctionsBySchedule(a: AuctionResponse, b: AuctionResponse): number {
  const groupA = auctionStatusGroup(a.status);
  const groupB = auctionStatusGroup(b.status);
  const rank = SCHEDULE_RANK[groupA] - SCHEDULE_RANK[groupB];
  if (rank !== 0) return rank;
  const keyOf = (auction: AuctionResponse): string =>
    (auctionStatusGroup(auction.status) === 'SCHEDULED'
      ? auction.scheduledStartAt
      : auction.endsAt) ?? '';
  const ascending = keyOf(a).localeCompare(keyOf(b));
  return SCHEDULE_RANK[groupA] === 3 ? -ascending : ascending;
}

/** Splits a duration in whole days and the hours left. */
export function partsFromMinutes(minutes: number): { days: number; hours: number } {
  return { days: Math.floor(minutes / 1440), hours: Math.floor((minutes % 1440) / 60) };
}

/**
 * One line with the mechanics of a lot, e.g. "Cargas: 2 · Solo teóricos" or
 * "x1,5 · Por tiempo: 120 min". Empty when the lot carries no configuration.
 */
export function auctionLotSummary(
  i18n: I18nPort,
  lot: Pick<AuctionLot, 'itemType' | 'configuration'> | null | undefined,
): string {
  const config = lot?.configuration;
  if (!config) return '';
  const number = new Intl.NumberFormat(i18n.locale(), { maximumFractionDigits: 2 });
  const parts: string[] = [];
  if (lot?.itemType === 'SHIELD') {
    if (config.charges != null) {
      parts.push(i18n.t('marketplace.professor.auctions.lot.charges', { n: config.charges }));
    }
    parts.push(...scopeParts(i18n, config));
    return parts.join(' · ');
  }
  if (lot?.itemType === 'AI_CREDITS') {
    return config.creditsQuantity == null
      ? ''
      : i18n.t('marketplace.professor.auctions.lot.aiCredits', {
          n: number.format(config.creditsQuantity),
        });
  }
  if (lot?.itemType === 'LIFE') {
    if (config.livesGranted != null) {
      parts.push(
        config.livesGranted === 1
          ? i18n.t('marketplace.effect.livesOne', { n: 1 })
          : i18n.t('marketplace.effect.livesMany', { n: config.livesGranted }),
      );
    }
    return parts.join(' · ');
  }
  if (config.multiplier != null) {
    parts.push(`x${number.format(config.multiplier)}`);
  }
  if (config.boostMode === 'TTL' && config.durationMinutes != null) {
    parts.push(
      i18n.t('marketplace.professor.auctions.lot.byTime', {
        minutes: number.format(config.durationMinutes),
      }),
    );
  }
  if (config.boostMode === 'PER_EXAM') {
    parts.push(i18n.t('marketplace.professor.auctions.lot.perExam', { n: config.attempts ?? 1 }));
    if (config.consumptionRule === 'CONSUME_ON_PASS_ONLY') {
      parts.push(i18n.t('marketplace.professor.auctions.lot.onPassOnly'));
    }
  }
  parts.push(...scopeParts(i18n, config));
  return parts.join(' · ');
}

/** Where a shield or boost lot applies and whether it works in exams, as stored. */
function scopeParts(
  i18n: I18nPort,
  config: Pick<NonNullable<AuctionLot['configuration']>, 'applicableChallenges' | 'usableInExams'>,
): string[] {
  const parts: string[] = [];
  if (config.applicableChallenges) {
    parts.push(i18n.t(`marketplace.professor.auctions.lot.applies.${config.applicableChallenges}`));
  }
  // A missing flag is shown as nothing, never guessed: it depends on the item and its template.
  if (config.usableInExams != null) {
    parts.push(i18n.t(`marketplace.effect.usableInExams.${config.usableInExams ? 'yes' : 'no'}`));
  }
  return parts;
}

/**
 * A tpi-market date-time with the system settings (SYS-02 zone, SYS-03 pattern). tpi-market sends
 * them in UTC without offset (`2026-10-28T12:00:00` is 09:00 in Argentina; see
 * `parseMarketDateTime`), so showing the digits as they come would be three hours ahead.
 */
export function formatAuctionDateTime(
  iso: string | null | undefined,
  format: Pick<RegionalFormatService, 'dateTime'>,
): string {
  const date = parseMarketDateTime(iso);
  return date ? format.dateTime(date) : '';
}

/**
 * A tpi-market date-time as an ISO instant with its zone (`…Z`), for the countdown: read without
 * a zone, the browser would take the UTC digits as local time.
 */
export function auctionInstant(iso: string | null | undefined): string | null {
  return parseMarketDateTime(iso)?.toISOString() ?? null;
}

/** "3 días", "1 día", "5 h", "1 día y 4 h" for a duration in minutes. */
export function formatAuctionDuration(i18n: I18nPort, minutes: number | null | undefined): string {
  if (!minutes) return '';
  const { days, hours } = partsFromMinutes(minutes);
  const dayText = days
    ? days === 1
      ? i18n.t('marketplace.professor.auctions.duration.oneDay')
      : i18n.t('marketplace.professor.auctions.duration.days', { n: days })
    : '';
  const hourText = hours
    ? i18n.t('marketplace.professor.auctions.duration.hours', { n: hours })
    : '';
  return dayText && hourText
    ? i18n.t('marketplace.professor.auctions.duration.dayHours', { days: dayText, hours: hourText })
    : dayText || hourText;
}

/** What one auction card (and list row) shows, already translated. */
export interface AuctionCardView {
  readonly id: string;
  readonly name: string;
  readonly description?: string | null;
  readonly itemKind: ItemKind;
  /** Icon frozen in the lot: shape (the kit `tier`) and colour. */
  readonly itemIcon: ItemIcon;
  readonly typeLabel: string;
  readonly lotSummary: string;
  readonly status: AuctionStatus;
  readonly group: AuctionStatusGroup;
  readonly family: StatusFamily;
  readonly statusLabel: string;
  readonly modeLabel: string;
  readonly blind: boolean;
  /** Visible auction in its final blind phase while open. */
  readonly inFinalPhase: boolean;
  readonly bidLabel: string;
  /** Best or winning bid when it can be shown; otherwise `bidText` says why not. */
  readonly bidAmount: number | null;
  /** A blind auction that has not finished: its bid is kept from the screen. */
  readonly bidHidden: boolean;
  readonly bidText: string;
  /** Starting price of the auction; null if no base was set. */
  readonly baseAmount: number | null;
  /** Minimum raise per bid in visible auctions; null in blind or when not set. */
  readonly minIncrement: number | null;
  readonly baseText: string;
  readonly incrementText: string;
  /** Whether a student who withdraws may bid again; blind auctions only, empty otherwise. */
  readonly rebidText: string;
  /** Close of an open auction, for the countdown. */
  readonly endsAt: string | null;
  readonly durationMinutes?: number | null;
  /** Opening, closing or cancellation line for the auctions that are not running. */
  readonly timeText: string;
  readonly canOpenNow: boolean;
  readonly canSchedule: boolean;
  readonly canEdit: boolean;
  readonly canDiscard: boolean;
  readonly canCancel: boolean;
  readonly canClose: boolean;
  readonly version: number | undefined;
}

/**
 * Name shown for an auction's lot: its own name, else the item type label, else "unnamed lot".
 * A blank name (whitespace only) falls back too, and the internal template id is never shown.
 */
export function auctionLotName(i18n: I18nPort, lot: AuctionListItem['lot']): string {
  if (lot?.name?.trim()) return lot.name;
  const typeLabel = lot?.itemType ? i18n.t(`marketplace.professor.itemType.${lot.itemType}`) : '';
  return typeLabel || i18n.t('marketplace.professor.auctions.lot.unnamed');
}

/**
 * Builds the card of one auction; the actions follow its state.
 * @param now the present, to tell an auction the staff closed before its planned end
 */
export function toAuctionCardView(
  i18n: I18nPort,
  format: Pick<RegionalFormatService, 'dateTime'>,
  auction: AuctionListItem | AuctionDetail,
  now = Date.now(),
): AuctionCardView {
  const t = (key: string, params?: I18nParams): string =>
    i18n.t(`marketplace.professor.auctions.${key}`, params);
  const number = new Intl.NumberFormat(i18n.locale());
  const group = auctionStatusGroup(auction.status);
  const open = auction.status === 'OPEN';
  const itemType = auction.lot?.itemType;
  const typeLabel = itemType ? i18n.t(`marketplace.professor.itemType.${itemType}`) : '';
  const blind = auction.mode === 'BLIND';
  // Staff always receive the best bid; a blind one is only kept back while it can still run.
  const bidHidden = blind && group !== 'ENDED' && group !== 'CANCELLED';
  const closed = auction.status === 'CLOSED';
  // The list does not carry the best bid of a closed auction; the detail carries its result.
  const result = 'result' in auction ? auction.result : null;
  const bidValue = auction.bestBid ?? (closed ? (result?.finalAmount ?? null) : null);
  const bidShown = !bidHidden && bidValue != null;
  const bidLabel =
    auction.status === 'CLOSED'
      ? t('bid.winning')
      : open && auction.inFinalPhase
        ? t('bid.lastVisible')
        : t('bid.best');
  const bidText = bidHidden
    ? t('bid.hidden')
    : auction.status === 'MARKED_DESERTED'
      ? t('bid.deserted')
      : closed
        ? t('bid.closedNoAmount')
        : t('bid.none');
  const timeText =
    group === 'SCHEDULED'
      ? t('opensAt', { date: formatAuctionDateTime(auction.scheduledStartAt, format) })
      : group === 'DRAFT'
        ? t('notScheduled')
        : group === 'CANCELLED'
          ? t('cancelled')
          : !auction.endsAt
            ? ''
            : // `endsAt` stays the planned end when the staff closes early, and tpi-market does not
              // send the real closing moment: an end still ahead means it closed before its time.
              (parseMarketDateTime(auction.endsAt)?.getTime() ?? 0) > now
              ? t('closedEarly')
              : t('closedAt', { date: formatAuctionDateTime(auction.endsAt, format) });
  return {
    id: auction.id,
    name: auctionLotName(i18n, auction.lot),
    description: auction.lot?.description ?? null,
    itemKind: auctionItemKind(itemType),
    itemIcon: itemIconOf(itemType, auction.lot, auction.lot?.configuration),
    typeLabel,
    lotSummary: auctionLotSummary(i18n, auction.lot),
    status: auction.status,
    group,
    family: auctionStatusFamily(auction.status),
    statusLabel: t(`status.${auction.status}`),
    modeLabel: t(`mode.${auction.mode}`),
    blind,
    inFinalPhase: open && auction.inFinalPhase === true,
    bidLabel,
    bidAmount: bidShown ? bidValue : null,
    bidHidden,
    bidText,
    baseAmount: auction.baseAmount ?? null,
    minIncrement: auction.mode === 'VISIBLE' && auction.minIncrement ? auction.minIncrement : null,
    baseText:
      auction.baseAmount != null
        ? t('base', { amount: number.format(auction.baseAmount) })
        : t('noBase'),
    incrementText:
      auction.mode === 'VISIBLE' && auction.minIncrement
        ? t('increment', { amount: number.format(auction.minIncrement) })
        : '',
    rebidText: blind
      ? t(auction.allowRebidAfterWithdrawal === true ? 'rebid.allowed' : 'rebid.final')
      : '',
    endsAt: open ? auctionInstant(auction.endsAt) : null,
    durationMinutes: auction.durationMinutes,
    timeText,
    canOpenNow: AUCTION_OPEN_NOW_AVAILABLE && auction.status === 'DRAFT',
    canSchedule: auction.status === 'DRAFT',
    canEdit: auction.status === 'DRAFT' || auction.status === 'SCHEDULED',
    canDiscard: auction.status === 'DRAFT',
    canCancel: auction.status === 'SCHEDULED' || auction.status === 'OPEN',
    canClose: auction.status === 'OPEN',
    version: auction.version,
  };
}

/** What a card or a row asks its page to do with an auction. */
export type AuctionAction = 'openNow' | 'schedule' | 'edit' | 'discard' | 'cancel';

/** A visible control of an auction; `detail` is the link to its detail page. */
export type AuctionButton = 'openNow' | 'schedule' | 'detail' | 'cancel';

/** An entry of the "more actions" menu of a draft. */
export type AuctionMenuAction = 'edit' | 'discard';

export interface AuctionActions {
  readonly buttons: readonly AuctionButton[];
  readonly menu: readonly AuctionMenuAction[];
}

/**
 * Actions of one auction, shared by its card and its row: a draft is scheduled (or opened now,
 * once tpi-market can) and keeps edit and discard in a menu; any other auction opens its detail,
 * and a scheduled or open one can be cancelled too. A read-only professor only opens the detail.
 */
export function auctionActionsFor(
  auction: Pick<AuctionCardView, 'canOpenNow' | 'canSchedule' | 'canCancel'>,
  readOnly: boolean,
): AuctionActions {
  if (!readOnly && auction.canSchedule) {
    return {
      buttons: auction.canOpenNow ? ['openNow', 'schedule'] : ['schedule'],
      menu: ['edit', 'discard'],
    };
  }
  return { buttons: !readOnly && auction.canCancel ? ['detail', 'cancel'] : ['detail'], menu: [] };
}

/** Entries of the "more actions" menu; discarding a draft is destructive. */
export function auctionMenuItems(
  i18n: I18nPort,
  menu: readonly AuctionMenuAction[],
): GenericMenuItem[] {
  return menu.map(id => {
    const label = i18n.t(`marketplace.professor.auctions.actions.${id}`);
    return id === 'discard' ? { id, label, danger: true } : { id, label };
  });
}

/** The menu action an entry picked from the menu stands for, if any. */
export function auctionMenuAction(item: GenericMenuItem): AuctionMenuAction | null {
  return item.id === 'edit' || item.id === 'discard' ? item.id : null;
}

/** Route of the editor of an auction, from the route of its detail: the editor is its `edit` child. */
export function auctionEditLink(
  detailLink: readonly unknown[] | string,
): readonly unknown[] | string {
  return typeof detailLink === 'string' ? `${detailLink}/edit` : [...detailLink, 'edit'];
}
