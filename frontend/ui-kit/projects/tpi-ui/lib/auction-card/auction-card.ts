import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { GenericCountdownTimer } from '../countdown-timer/countdown-timer';
import { GenericItemIcon } from '../item-icon/item-icon';
import { ItemKind } from '../item-icon/item-icon.models';
import { GenericProgress } from '../progress/progress';
import { Tone } from '../types';
import {
  artToneForKind,
  closingText,
  elapsedShare,
  formatAmount,
  mergeNestedLabels,
  toDate,
  toOptionalAmount,
} from '../shop-card/shop-card.utils';

/** Stage of an auction while it is open. */
export type GenericAuctionStage = 'running' | 'advanced' | 'closing';
/** Lifecycle of an auction. */
export type GenericAuctionStatus = 'open' | 'paused' | 'closed';

/** Texts of the auction card. Every visible or announced text can be overridden. */
export interface GenericAuctionCardLabels {
  stages: Record<GenericAuctionStage, string>;
  paused: string;
  closed: string;
  visibleMode: string;
  blindMode: string;
  leadingBid: string;
  hiddenBid: string;
  hiddenBidSpoken: string;
  winning: string;
  /** Receives the amount already formatted with `locale`. */
  myBid: (amount: string) => string;
  closedOn: (date: string) => string;
  timeLeft: string;
  elapsed: string;
}

const DEFAULT_AUCTION_LABELS: GenericAuctionCardLabels = {
  stages: { running: 'EN CURSO', advanced: 'AVANZADA', closing: 'POR CERRAR' },
  paused: 'PAUSADA',
  closed: 'CERRADA',
  visibleMode: 'Puja visible',
  blindMode: 'Ciega',
  leadingBid: 'Oferta líder',
  hiddenBid: 'Oculta',
  hiddenBidSpoken: 'Oferta líder oculta',
  winning: 'VA GANANDO',
  myBid: amount => `Tu oferta: ${amount}`,
  closedOn: date => `Cerró ${date}`,
  timeLeft: 'Tiempo restante',
  elapsed: 'Tiempo transcurrido de la subasta',
};

const STAGE_TONE: Record<GenericAuctionStage, Exclude<Tone, 'neutral'>> = {
  running: 'success',
  advanced: 'gold',
  closing: 'danger',
};

/**
 * Student shop card for an auction: item, stage, bid mode, leading bid, the student's own bid and
 * the time left. Presentational: the actions («Ver reglas», «Ver subasta») are projected.
 */
@Component({
  selector: 'generic-auction-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericCountdownTimer, GenericItemIcon, GenericProgress],
  templateUrl: './auction-card.html',
  styleUrls: ['../shop-card/shop-card.css', './auction-card.css'],
})
export class GenericAuctionCard {
  /** Item name. */
  readonly name = input.required<string>();
  /** Item kind: picks the icon and the fixed header colour. */
  readonly kind = input<ItemKind | null>(null);
  /** Strength tier of the item sprite (for example, shield 2 is the white and light-blue shield). */
  readonly tier = input<number | undefined>(1);
  /** Stage while open; drives the stage badge and the colour of the time bar. */
  readonly stage = input<GenericAuctionStage>('running');
  /** Lifecycle: `paused` stops the countdown, `closed` shows the closing date. */
  readonly status = input<GenericAuctionStatus>('open');
  /** Blind auction: the leading bid is hidden. */
  readonly blind = input(false);
  /** Current leading bid; `null` shows it as hidden. */
  readonly leadingBid = input<number | null, number | null | undefined>(null, {
    transform: toOptionalAmount,
  });
  /** The student's own bid, if any. */
  readonly myBid = input<number | null, number | null | undefined>(null, {
    transform: toOptionalAmount,
  });
  /** Whether the student's bid is the leading one. */
  readonly winning = input(false);
  /** Start of the auction (ISO string or Date). */
  readonly startsAt = input<Date | string | null>(null);
  /** End of the auction (ISO string or Date). */
  readonly endsAt = input<Date | string | null>(null);
  /** BCP 47 locale for the amounts and the closing date; an invalid tag falls back to es-AR. */
  readonly locale = input('es-AR');
  /** Overrides for the default Spanish texts. */
  readonly labels = input<Partial<GenericAuctionCardLabels> | null>({});

  /** Current time, refreshed by the countdown ticks. */
  protected readonly now = signal(Date.now());

  protected readonly text = computed(() =>
    mergeNestedLabels(DEFAULT_AUCTION_LABELS, this.labels(), 'stages'),
  );

  protected readonly artTone = computed(() =>
    this.status() === 'open' ? artToneForKind(this.kind()) : 'neutral',
  );
  protected readonly start = computed(() => toDate(this.startsAt()));
  protected readonly end = computed(() => toDate(this.endsAt()));

  /** Elapsed share of the auction, 0–100; `null` hides the bar (no dates, or closed). */
  protected readonly elapsed = computed(() => {
    if (this.status() === 'closed') return null;
    const share = elapsedShare(this.start(), this.end(), this.now());
    return share === null ? null : Math.round(share * 100);
  });

  protected readonly barTone = computed(() => STAGE_TONE[this.stage()]);

  protected readonly badge = computed<{ label: string; tone: Tone }>(() => {
    const t = this.text();
    if (this.status() === 'closed') return { label: t.closed, tone: 'neutral' };
    if (this.status() === 'paused') return { label: t.paused, tone: 'neutral' };
    return { label: t.stages[this.stage()], tone: STAGE_TONE[this.stage()] };
  });

  protected readonly closedOn = computed(() =>
    closingText(this.end(), this.locale(), this.text().closedOn),
  );

  protected readonly bidHidden = computed(() => this.blind() || this.leadingBid() === null);

  /** Leading bid with the locale's digit grouping. */
  protected readonly leadingBidText = computed(() => {
    const bid = this.leadingBid();
    return bid === null ? '' : formatAmount(bid, this.locale());
  });

  /** Corner pill: live states only, so a closed auction never shows «VA GANANDO» or a 0 bid. */
  protected readonly cornerPill = computed<'winning' | 'own' | null>(() => {
    if (this.status() === 'closed') return null;
    if (this.winning()) return 'winning';
    return (this.myBid() ?? 0) > 0 ? 'own' : null;
  });

  protected readonly myBidText = computed(() => {
    const bid = this.myBid();
    return bid === null ? '' : this.text().myBid(formatAmount(bid, this.locale()));
  });

  protected onTick(): void {
    this.now.set(Date.now());
  }
}
