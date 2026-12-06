import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { GenericCountdownTimer } from '../countdown-timer/countdown-timer';
import { GenericIcon } from '../icon/icon';
import { GenericItemIcon } from '../item-icon/item-icon';
import { GenericProgress } from '../progress/progress';
import { Tone } from '../types';
import {
  closingText,
  formatAmount,
  mergeNestedLabels,
  ShopCardArtTone,
  toAmount,
  toDate,
  toOptionalAmount,
} from '../shop-card/shop-card.utils';

/** Lifecycle of a collaborative goal. */
export type GenericGoalStatus = 'open' | 'reached' | 'missed' | 'paused';

/** Texts of the goal card. Every visible or announced text can be overridden. */
export interface GenericGoalCardLabels {
  statuses: Record<GenericGoalStatus, string>;
  /** Receives the amount already formatted with `locale`. */
  myContribution: (amount: string) => string;
  closedOn: (date: string) => string;
  timeLeft: string;
  /** Accessible name of the bar; receives the amounts already formatted with `locale`. */
  progress: (raised: string, target: string) => string;
}

const DEFAULT_GOAL_LABELS: GenericGoalCardLabels = {
  statuses: { open: 'ABIERTA', reached: 'CUMPLIDA', missed: 'NO ALCANZADA', paused: 'PAUSADA' },
  myContribution: amount => `Tu aporte: ${amount}`,
  closedOn: date => `Cerró ${date}`,
  timeLeft: 'Tiempo restante',
  progress: (raised, target) => `${raised} de ${target} monedas`,
};

const STATUS_ART: Record<GenericGoalStatus, ShopCardArtTone> = {
  open: 'success',
  reached: 'gold',
  missed: 'neutral',
  paused: 'neutral',
};

/** Progress bar tone; closed or paused goals keep a quiet primary bar. */
const STATUS_TONE: Record<GenericGoalStatus, Exclude<Tone, 'neutral'>> = {
  open: 'success',
  reached: 'gold',
  missed: 'primary',
  paused: 'primary',
};

/**
 * Student shop card for a collaborative goal: reward, coins raised over the target, the student's
 * own contribution and the time left. Presentational: the action («Ver meta») is projected.
 */
@Component({
  selector: 'generic-goal-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericCountdownTimer, GenericIcon, GenericItemIcon, GenericProgress],
  templateUrl: './goal-card.html',
  styleUrls: ['../shop-card/shop-card.css', './goal-card.css'],
})
export class GenericGoalCard {
  /** Goal name. */
  readonly name = input.required<string>();
  /** Lifecycle: picks the header colour, the badge and the timer or closing date. */
  readonly status = input<GenericGoalStatus>('open');
  /** Who gets the reward and how many take part, already written. */
  readonly rewardLabel = input('');
  /** Coins raised so far. */
  readonly raised = input.required<number>();
  /** Coins needed. */
  readonly target = input.required<number>();
  /** Progress line under the amount, already written («70 % · Faltan 120 monedas»). */
  readonly progressLabel = input('');
  /** The student's contribution; `null` or `0` hides the pill. */
  readonly myContribution = input<number | null, number | null | undefined>(null, {
    transform: toOptionalAmount,
  });
  /** Closing date of the goal (ISO string or Date). */
  readonly endsAt = input<Date | string | null>(null);
  /** BCP 47 locale for the amounts and the closing date; an invalid tag falls back to es-AR. */
  readonly locale = input('es-AR');
  /** Overrides for the default Spanish texts. */
  readonly labels = input<Partial<GenericGoalCardLabels> | null>({});

  protected readonly text = computed(() =>
    mergeNestedLabels(DEFAULT_GOAL_LABELS, this.labels(), 'statuses'),
  );

  protected readonly artTone = computed(() => STATUS_ART[this.status()]);
  protected readonly tone = computed(() => STATUS_TONE[this.status()]);
  protected readonly end = computed(() => toDate(this.endsAt()));
  protected readonly isClosed = computed(
    () => this.status() === 'reached' || this.status() === 'missed',
  );
  protected readonly badgeTone = computed<Tone>(() => {
    if (this.status() === 'open') return 'success';
    return this.status() === 'reached' ? 'gold' : 'neutral';
  });
  protected readonly closedOn = computed(() =>
    closingText(this.end(), this.locale(), this.text().closedOn),
  );
  /** Target and raised amount as whole numbers >= 0. */
  protected readonly safeTarget = computed(() => toAmount(this.target()));
  protected readonly safeRaised = computed(() => toAmount(this.raised()));
  protected readonly showContribution = computed(() => (this.myContribution() ?? 0) > 0);
  /** Amounts with the locale's digit grouping. */
  protected readonly raisedText = computed(() => formatAmount(this.safeRaised(), this.locale()));
  protected readonly targetText = computed(() => formatAmount(this.safeTarget(), this.locale()));
  protected readonly contributionText = computed(() =>
    this.text().myContribution(formatAmount(this.myContribution() ?? 0, this.locale())),
  );
}
