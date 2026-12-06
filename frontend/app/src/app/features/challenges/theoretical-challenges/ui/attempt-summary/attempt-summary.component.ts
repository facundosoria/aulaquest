import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericIcon,
  GenericItemIcon,
  GenericStat,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ItemArt, itemArt } from '../../../../accounting/data-access/item-art';
import {
  EconomicItemSummary,
  spentBreakdownItems,
} from '../../../data-access/attempt-economic-breakdown.models';
import { isStreakBonus } from '../../../practical-review/data-access/attempt-feedback.models';
import {
  AttemptSettlementStep,
  AttemptVerdict,
  motorDateTime,
} from '../../data-access/attempt-settlement.service';
import {
  AttemptItemsView,
  durationParts,
  lifeOutcomeWithItems,
} from '../../data-access/attempt-summary';
import { gradeScaleOf, toScaleCents } from '../../data-access/grade-scale';
import { itemRowsOf } from '../../data-access/item-rows';
import { AttemptResult } from '../../data-access/student-attempt.models';
import { ChallengeProgress } from '../../data-access/student-attempt.service';

/** One figure of the result card: a big value with its unit and a small line under it. */
interface SummaryKpi {
  readonly key: 'score' | 'time' | 'attempt' | 'delivered';
  readonly label: string;
  readonly value: string;
  /** Unit or total next to the value ("/ 100", "min", "de 3"); empty when it has none. */
  readonly of: string;
  /** Line under the value; a blank one keeps the height so the four columns stay level. */
  readonly hint: string;
  readonly tone: 'success' | 'danger' | 'neutral';
}

/** An item the attempt consumed, drawn as a chip of the rewards strip. */
interface ConsumedChip {
  readonly id: string;
  readonly name: string;
  readonly art: ItemArt;
}

/** What the strip says about the consumed items when it has no chips to draw. */
type ItemsNote =
  | 'attemptResult.attempt.earned.noItems'
  | 'attemptResult.reward.notVerifiable'
  | 'attemptResult.reward.items.pending'
  | 'attemptResult.reward.items.loading'
  | 'attemptResult.reward.items.unavailable'
  | 'attemptResult.reward.items.noNews'
  | 'attemptResult.reward.items.noneEntered';

/** Blank that keeps the height of a hint line with nothing to say. */
const BLANK = ' ';

/**
 * How the delivered attempt went (HU62), laid out like the summary of a practical review: once it
 * is graded, one card with the verdict (symbol, small label and sentence), the four figures of the
 * attempt (grade, time, attempt and delivery), the strip of what it earned or cost (XP, coins,
 * lives and the items it consumed) and the bar that tells where the XP comes from. Under the card,
 * "Ver revisión" and whatever the page projects. The detail per question is not here: the student
 * asks for it with "Ver revisión". Presentational: the page gives it the result, the settlement
 * step, the items and the attempt's place among the challenge's attempts, all already loaded.
 */
@Component({
  selector: 'app-attempt-summary',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericIcon,
    GenericItemIcon,
    GenericStat,
    GenericStatusIcon,
    TPipe,
  ],
  template: `
    @if (result().status === 'GRADED') {
      <generic-card class="summary-card-shell" padding="md" [fill]="true">
        <div class="summary-card">
          <!-- The same head as the verdict card of the practical review: symbol, small label, big verdict. -->
          <div class="summary-heading">
            @if (verdict(); as current) {
              <span class="summary-status" [class.is-failed]="current === 'failed'">
                <generic-status-icon
                  [tone]="current === 'passed' ? 'success' : 'danger'"
                  [size]="26"
                  appearance="solid"
                />
              </span>
            }
            <div class="summary-heading-copy">
              <h2 class="summary-eyebrow">{{ 'attemptResult.result' | t }}</h2>
              @if (verdict(); as current) {
                <p class="summary-verdict">
                  {{ 'practicalReview.outcome.verdict.' + current | t }}
                </p>
              }
            </div>
          </div>

          <!-- The four figures: big value, its unit, and a small line that keeps its height. -->
          <div
            class="summary-kpis"
            role="group"
            [attr.aria-label]="'attemptResult.attempt.title' | t"
          >
            @for (kpi of kpis(); track kpi.key) {
              <generic-stat
                class="summary-kpi"
                appearance="plain"
                size="display"
                [attr.data-kpi]="kpi.key"
                [label]="kpi.label"
                [value]="kpi.value"
                [of]="kpi.of"
                [hint]="kpi.hint"
                [tone]="kpi.tone"
              />
            }
          </div>
          @if (result().manuallyAdjusted) {
            <p class="summary-note">
              <generic-badge tone="gold" appearance="soft" size="sm">
                {{ 'attemptResult.manuallyAdjusted' | t }}
              </generic-badge>
            </p>
          }

          <!-- What the attempt earned. A value that is zero or does not apply stays, dimmed, so the
               row keeps its shape. -->
          @if (settled(); as step) {
            <div
              class="summary-earned"
              [class.has-items]="(consumedChips()?.length ?? 0) > 0"
              [class.has-lives]="!!lives()"
              role="group"
              [attr.aria-label]="'attemptResult.attempt.earned.label' | t"
            >
              <span class="summary-earned-label">
                {{ 'attemptResult.attempt.earned.label' | t }}
              </span>
              <span class="earned-item earned-xp" [class.is-empty]="!earnedXp()">
                <generic-item-icon kind="xp" [size]="28" aria-hidden="true" />
                @if (earnedXp(); as xp) {
                  <strong class="earned-value">{{ xp }}</strong>
                  <!-- The daily goal or streak bonus, apart from what the challenge gave. -->
                  @if (xpBonus(); as bonus) {
                    <span class="earned-bonus">
                      <strong class="earned-value">{{ bonus }}</strong>
                      <generic-badge tone="gold" appearance="soft" size="sm">
                        {{ 'attemptResult.attempt.earned.bonus' | t }}
                      </generic-badge>
                    </span>
                  }
                } @else if (step.xp === 0) {
                  <span>{{ 'attemptResult.attempt.earned.noXp' | t }}</span>
                } @else {
                  <span>{{ 'attemptResult.reward.notConfirmed' | t }}</span>
                }
              </span>
              <span class="earned-item earned-coins" [class.is-empty]="!earnedCoins()">
                <generic-item-icon kind="coin" [size]="28" aria-hidden="true" />
                @if (earnedCoins(); as amount) {
                  <strong class="earned-value">{{ amount }}</strong>
                  <span class="earned-unit">
                    {{ 'attemptResult.attempt.earned.coinsUnit' | t }}
                  </span>
                  <!-- The daily goal or streak bonus, apart from what the challenge gave. -->
                  @if (coinsBonus(); as bonus) {
                    <span class="earned-bonus">
                      <strong class="earned-value">{{ bonus }}</strong>
                      <generic-badge tone="gold" appearance="soft" size="sm">
                        {{ 'attemptResult.attempt.earned.bonus' | t }}
                      </generic-badge>
                    </span>
                  }
                } @else if (coinsNote(); as note) {
                  <span>{{ note | t }}</span>
                } @else {
                  <span>{{ 'attemptResult.attempt.earned.noCoins' | t }}</span>
                }
              </span>
              @if (lives(); as life) {
                <span class="earned-item earned-lives">
                  <generic-item-icon kind="heart" [size]="28" aria-hidden="true" />
                  <strong class="earned-value">{{ life.value }}</strong>
                  <span class="earned-unit">{{ life.hint | t }}</span>
                </span>
              }
              <div
                class="earned-items"
                [attr.aria-label]="'attemptResult.reward.items.heading' | t"
              >
                @if (consumedChips(); as chips) {
                  <span class="summary-earned-label">
                    {{ 'attemptResult.reward.items.heading' | t }}
                  </span>
                  <ul class="earned-chips">
                    @for (item of chips; track item.id) {
                      <li
                        class="earned-chip"
                        [class.is-xp]="item.art.kind === 'xp-boost'"
                        [class.is-coins]="item.art.kind === 'coins-boost'"
                        [class.is-shield]="item.art.kind === 'shield'"
                      >
                        <generic-item-icon
                          [kind]="item.art.kind"
                          [tier]="item.art.tier"
                          [variant]="item.art.variant ?? 'default'"
                          [size]="26"
                          aria-hidden="true"
                        />
                        {{ item.name }}
                      </li>
                    }
                  </ul>
                } @else {
                  <span class="earned-item is-empty">
                    @if (itemsNote() === 'attemptResult.attempt.earned.noItems') {
                      <generic-icon name="inbox" [size]="24" aria-hidden="true" />
                    }
                    {{ itemsNote() | t }}
                  </span>
                }
              </div>
            </div>
          } @else if (statusKey(); as key) {
            <p class="summary-note" role="status">{{ key | t }}</p>
          }
        </div>
      </generic-card>
    }
    <div class="actions">
      <!-- A graded attempt whose correction is withheld comes without items, and its answers still show. -->
      @if (
        canViewAnswers() && answersVisible() && (result().items.length > 0 || questionCount() > 0)
      ) {
        <generic-button variant="primary" (click)="viewAnswers.emit()">
          {{ 'practicalReview.tabs.openTechnical' | t }}
        </generic-button>
      }
      <ng-content />
    </div>
  `,
  styles: [
    `
      /* The card is the main content: it takes the height the page leaves it. */
      :host {
        display: flex;
        flex-direction: column;
        gap: var(--space-4);
        min-width: 0;
      }

      .summary-card-shell {
        position: relative;
        display: block;
        flex: 1 1 auto;
      }

      .summary-card {
        display: grid;
        gap: var(--space-5);
        padding: var(--space-5) var(--space-6);
        min-width: 0;
      }

      @media (width <= 40rem) {
        .summary-card {
          padding: var(--space-4);
        }
      }

      /* Head: the same as the verdict card of the practical review (symbol, small label, big verdict). */
      .summary-heading {
        display: flex;
        align-items: center;
        gap: var(--space-4);
      }

      .summary-status {
        display: grid;
        flex: none;
        place-items: center;
        width: 3rem;
        height: 3rem;
        color: var(--tpi-success);
        background: color-mix(in srgb, var(--tpi-success) 14%, transparent);
        border: var(--border-width) solid color-mix(in srgb, var(--tpi-success) 40%, transparent);
        border-radius: 50%;
      }

      .summary-status.is-failed {
        color: var(--tpi-danger);
        background: color-mix(in srgb, var(--tpi-danger) 14%, transparent);
        border-color: color-mix(in srgb, var(--tpi-danger) 40%, transparent);
      }

      .summary-heading-copy {
        display: grid;
        gap: var(--space-1);
        min-width: 0;
      }

      .summary-eyebrow {
        margin: 0;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
        font-weight: 600;
        letter-spacing: 0.04em;
        text-transform: uppercase;
      }

      .summary-verdict {
        margin: 0;
        font-family: var(--font-ui);
        font-size: var(--fs-h2);
        font-weight: 700;
        overflow-wrap: anywhere;
      }

      .summary-note {
        margin: 0;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }

      /* The four figures: equal columns with a vertical rule between them, none before the first. */
      .summary-kpis {
        display: grid;
        grid-template-columns: repeat(4, minmax(0, 1fr));
      }

      .summary-kpi {
        min-width: 0;
        padding-inline: var(--space-5);
        border-inline-start: 1px solid var(--tpi-border);
      }

      .summary-kpi:first-child {
        padding-inline-start: 0;
        border-inline-start: 0;
      }

      /*
       * What it earned: one inner box a level below the card, one row that wraps. The figures spread
       * over the whole width (label at the start, items at the end) instead of piling up on one side.
       */
      .summary-earned {
        display: grid;
        grid-template-columns: repeat(3, minmax(0, 1fr));
        align-items: center;
        justify-content: space-between;
        gap: var(--space-4) var(--space-5);
        padding: var(--space-4) var(--space-5);
        background: var(--tpi-bg);
        border: 1px solid var(--tpi-border);
        border-radius: var(--radius-card);
      }

      .summary-earned.has-lives {
        grid-template-columns: repeat(4, minmax(0, 1fr));
      }

      .summary-earned-label {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-ui);
        font-weight: 600;
        letter-spacing: 0.04em;
        text-transform: uppercase;
      }

      .earned-item {
        display: inline-flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-3);
        min-width: 0;
        font-size: var(--fs-h2);
      }

      /* The bonus beside what the challenge gave: smaller, with its "Bono" tag. */
      .earned-bonus {
        display: inline-flex;
        align-items: center;
        gap: var(--space-2);
        font-size: var(--fs-lead);
      }

      .earned-value {
        white-space: nowrap;
        font-family: var(--font-mono);
        font-variant-numeric: tabular-nums;
      }

      .earned-xp .earned-value {
        color: var(--tpi-warning);
      }

      .earned-coins .earned-value {
        color: var(--accent-gold);
      }

      .earned-lives .earned-value {
        color: var(--tpi-danger);
      }

      .earned-unit {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-lead);
        overflow-wrap: break-word;
      }

      /* A zero or a value that does not apply stays in the row, dimmed, so the row keeps its shape. */
      .earned-item.is-empty {
        color: var(--tpi-text-secondary);
      }

      .earned-item.is-empty generic-item-icon,
      .earned-item.is-empty generic-icon {
        opacity: 0.5;
      }

      /* The consumed items go to the right edge, and under the rest when the row wraps. */
      .earned-items {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2);
      }

      /* With consumed items the row re-flows: they take a line of their own under the figures. */
      .summary-earned.has-items .earned-items {
        display: grid;
        grid-column: 1 / -1;
        grid-template-columns: subgrid;
        padding-block-start: var(--space-3);
        border-block-start: 1px solid var(--tpi-border);
      }

      .earned-chips {
        display: grid;
        grid-column: 2 / -1;
        grid-auto-flow: row dense;
        grid-template-columns: subgrid;
        gap: var(--space-4);
        margin: var(--space-3) 0 0;
        padding: 0;
        list-style: none;
      }

      .earned-chip {
        display: inline-flex;
        align-items: center;
        gap: var(--space-2);
        padding: var(--space-2) var(--space-4);
        font-size: var(--fs-lead);
        background: var(--tpi-surface);
        border: 1px solid var(--tpi-border);
        border-radius: var(--radius-card);
        min-width: 0;
        overflow-wrap: anywhere;
      }

      .earned-chip.is-xp {
        grid-column: 1;
      }

      .earned-chip.is-coins {
        grid-column: 2;
      }

      /* The shield sits in the lives column: it protects the life shown right above it. */
      .summary-earned.has-lives .earned-chip.is-shield {
        grid-column: 3;
      }

      /* Around 1024px the figures no longer fit one row: they wrap, the label on a line of its own. */
      @media (width <= 64rem) {
        .summary-earned,
        .summary-earned.has-lives {
          display: flex;
          flex-wrap: wrap;
          gap: var(--space-3) var(--space-5);
        }

        .summary-earned > .summary-earned-label {
          flex: 1 1 100%;
        }

        .summary-earned.has-items .earned-items {
          display: flex;
          flex: 1 1 100%;
          flex-wrap: wrap;
        }

        .earned-chips {
          display: flex;
          flex-wrap: wrap;
          margin-block-start: 0;
        }
      }

      /* Under 768px the rewards stack, one per line. */
      @media (width <= 48rem) {
        .summary-earned,
        .summary-earned.has-lives {
          flex-direction: column;
          flex-wrap: nowrap;
          align-items: stretch;
        }

        .summary-earned > .summary-earned-label {
          flex: none;
        }

        .summary-earned.has-items .earned-items {
          flex: none;
        }

        .earned-item {
          flex-wrap: wrap;
          font-size: var(--fs-lead);
        }
      }

      /* Under 768px the strip is two by two: the rule that was vertical turns horizontal on the second row. */
      @media (width <= 48rem) {
        .summary-kpis {
          grid-template-columns: repeat(2, minmax(0, 1fr));
          row-gap: var(--space-4);
        }

        .summary-kpi:nth-child(odd) {
          padding-inline-start: 0;
          border-inline-start: 0;
        }

        .summary-kpi:nth-child(n + 3) {
          padding-block-start: var(--space-4);
          border-block-start: 1px solid var(--tpi-border);
        }
      }

      /* Under 400px, one column, a horizontal rule between figures. */
      @media (width <= 25rem) {
        .summary-kpis {
          grid-template-columns: minmax(0, 1fr);
        }

        .summary-kpi:nth-child(n) {
          padding-inline: 0;
          border-inline-start: 0;
        }

        .summary-kpi:nth-child(n + 2) {
          padding-block-start: var(--space-4);
          border-block-start: 1px solid var(--tpi-border);
        }
      }

      /*
       * "Ver revisión" under the card, and what the page adds beside it, on the bottom edge
       * when the page leaves the summary more room than it needs.
       */
      .actions {
        margin-block-start: auto;
        display: flex;
        flex-wrap: wrap;
        justify-content: flex-end;
        gap: var(--space-3);
      }

      .actions:empty {
        display: none;
      }

      /* Under 768px the buttons stack and take the whole width. */
      @media (width <= 48rem) {
        .actions {
          flex-direction: column;
          align-items: stretch;
        }

        .actions ::ng-deep generic-button {
          display: block;
        }

        .actions ::ng-deep button.tpi-btn {
          width: 100%;
        }
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptSummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  /** The result of the attempt, as the backend resolved it. */
  readonly result = input.required<AttemptResult>();

  /** What the delivery changed in the account and what Motor said; null shows no rewards area. */
  readonly reward = input<AttemptSettlementStep | null>(null);

  /** The items the attempt consumed; null when their summary could not be read. */
  readonly items = input<AttemptItemsView | null>(null);

  /** The summary of the items is still being read. */
  readonly itemsLoading = input(false);

  /** Whether "Ver revisión" is offered: a practice quiz has no review to show. */
  readonly canViewAnswers = input(true);

  /**
   * How many questions the attempt had. The result of an attempt whose correction is withheld
   * lists no items, so this tells it apart from an attempt without questions.
   */
  readonly questionCount = input(0);

  /** Whether the back lets the student read the answers; false for a challenge that shows the grade alone. */
  readonly answersVisible = input(true);

  /** The attempt's number when the page knows it from the list of attempts and Motor did not say. */
  readonly knownAttemptNumber = input<number | null>(null);

  /** How many attempts the student used and has left on the challenge; null when it is unknown. */
  readonly progress = input<ChallengeProgress | null>(null);

  /** "Ver revisión". */
  readonly viewAnswers = output<void>();

  /** The scale of the content: the grade arrives on 100 (HU71). */
  private readonly scale = computed(() => gradeScaleOf(this.result().gradeScale));

  /**
   * The grade in the scale of the content and the top of that scale: "7,5" of "10", "100" of
   * "100". A whole grade has no decimals and a fractional one keeps up to two, as the practical
   * review writes its score. It is a grade, not points: the points of each question are in
   * "Ver revisión".
   */
  readonly gradeLabel = computed(() => ({
    obtained: this.regional.number(
      toScaleCents(this.result().grade ?? 0, this.scale()) / 100,
      '1.0-2',
    ),
    scale: this.scale(),
  }));

  /** The settlement once it has an answer, with the figures of the attempt; null while it has none. */
  protected readonly settled = computed(() => {
    const step = this.reward();
    return step?.kind === 'settled' || step?.kind === 'nothing' || step?.kind === 'timeout'
      ? step
      : null;
  });

  /** What Motor said about the attempt, when the settlement already knows it. */
  private readonly facts = computed(() => this.settled()?.facts ?? null);

  /**
   * How it ended, from Motor's verdict; null draws no symbol and no sentence. An unknown verdict
   * is told to nobody: it must not read as failed, so the grade speaks alone.
   */
  readonly verdict = computed<Exclude<AttemptVerdict, 'unknown'> | null>(() => {
    const verdict = this.settled()?.verdict;
    return verdict === 'passed' || verdict === 'failed' ? verdict : null;
  });

  /** The line of the settlement that has no figures yet (waiting for the professor, a delay). */
  protected readonly statusKey = computed(() => {
    const step = this.reward();
    switch (step?.kind) {
      case 'correcting':
        return 'attemptResult.reward.correcting';
      case 'settling':
        return 'attemptResult.reward.settling';
      case 'pending-manual':
        return 'attemptResult.reward.pendingManual';
      default:
        return null;
    }
  });

  /** Position among the student's attempts; null for recovery and LLM attempts. */
  readonly attemptNumber = computed(
    () => this.facts()?.attemptNumber ?? this.knownAttemptNumber() ?? null,
  );

  /** The four figures of the result card: grade, time, attempt and delivery. */
  protected readonly kpis = computed<readonly SummaryKpi[]>(() => {
    this.i18n.lang();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`attemptResult.attempt.kpi.${key}`, params);
    const verdict = this.verdict();
    const gradeHint = verdict ? t(verdict) : BLANK;

    const parts = durationParts(this.facts()?.durationSeconds);
    // Hours and minutes are the figure; the seconds go in the line under it.
    let time = { value: '—', unit: '' };
    if (parts) {
      time =
        parts.hours > 0
          ? {
              value: `${parts.hours}:${String(parts.minutes).padStart(2, '0')}`,
              unit: t('unitHours'),
            }
          : parts.minutes > 0
            ? { value: `${parts.minutes}`, unit: t('unitMinutes') }
            : { value: `${parts.seconds}`, unit: t('unitSeconds') };
    }
    const limit = parts ? this.limitLabel(this.facts()?.limitSeconds) : null;
    const limitHint = limit ? this.i18n.t('attemptResult.summary.ofLimit', { limit }) : null;
    // Under a minute the seconds are already the figure, so they are not repeated under it.
    const secondsHint =
      parts && (parts.hours > 0 || parts.minutes > 0)
        ? t('seconds', { seconds: parts.seconds })
        : null;
    const timeHint = [secondsHint, limitHint].filter(part => part !== null).join(' · ') || BLANK;

    const progress = this.progress();
    const used = progress?.attemptsUsed ?? null;
    const left = progress?.attemptsLeft ?? null;
    const total = used !== null && left !== null ? used + left : null;
    const number = this.attemptNumber();

    const submitted = this.deliveredAt();
    const delivery = submitted ? new Date(submitted) : null;
    const delivered = delivery && !Number.isNaN(delivery.getTime()) ? delivery : null;

    return [
      {
        key: 'score',
        label: this.i18n.t('practicalReview.metrics.attempt.label'),
        value: this.gradeLabel().obtained,
        of: this.i18n.t('attemptResult.gradeOutOf', { scale: this.gradeLabel().scale }),
        hint: gradeHint,
        tone: verdict === 'passed' ? 'success' : verdict === 'failed' ? 'danger' : 'neutral',
      },
      {
        key: 'time',
        label: t('time'),
        value: time.value,
        of: time.unit,
        hint: timeHint,
        tone: 'neutral',
      },
      {
        key: 'attempt',
        label: t('attempt'),
        value: number === null ? '—' : String(number),
        of: total === null ? '' : t('ofTotal', { total }),
        hint: left === null ? BLANK : left > 0 ? t('leftCount', { count: left }) : t('noneLeft'),
        tone: 'neutral',
      },
      {
        key: 'delivered',
        label: t('delivered'),
        // The whole date as every other date of the screen; the clock goes in the line under it.
        value: delivered ? this.regional.date(delivered) : '—',
        of: '',
        hint: delivered ? t('clock', { time: this.regional.time(delivered) }) : BLANK,
        tone: 'neutral',
      },
    ];
  });

  /**
   * When the student delivered: the result's time, which carries its zone, or else Motor's, which
   * carries none and is read as Buenos Aires time.
   */
  private readonly deliveredAt = computed(
    () => this.result().submittedAt ?? motorDateTime(this.facts()?.submittedAt),
  );

  /**
   * How long the attempt allowed, written out in the active language: "20 min". Null without a
   * time limit.
   */
  private limitLabel(seconds: number | null | undefined): string | null {
    if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds <= 0) return null;
    const totalMinutes = Math.ceil(seconds / 60);
    return this.i18n.t(
      totalMinutes >= 60
        ? 'attemptResult.attempt.durationFormat.hm'
        : 'attemptResult.attempt.durationFormat.m',
      {
        hours: Math.floor(totalMinutes / 60),
        minutes: totalMinutes % 60,
      },
    );
  }

  /**
   * XP and coins of the daily goal and streak bonuses, as Motor broke them down; zero without a
   * breakdown (a hidden score, or an attempt closed before Motor kept one). The streak boosts are
   * left out: they are a percentage of the challenge's own XP.
   */
  private readonly streakBonus = computed(() => {
    const step = this.settled();
    const modifiers = step?.kind === 'settled' ? (step.experienceBreakdown?.modifiers ?? []) : [];
    return modifiers.filter(isStreakBonus).reduce(
      (sum, bonus) => ({
        xp: sum.xp + Math.max(0, bonus.bonusXp),
        coins: sum.coins + Math.max(0, bonus.bonusCoins),
      }),
      { xp: 0, coins: 0 },
    );
  });

  /**
   * The bonus inside the XP the attempt gave, when it is a part of it: some, and less than the
   * whole. Otherwise zero, and the XP shows whole, as before.
   */
  private readonly xpBonusPart = computed(() => {
    const xp = this.settled()?.xp;
    const bonus = this.streakBonus().xp;
    return typeof xp === 'number' && bonus > 0 && bonus < xp ? bonus : 0;
  });

  /** The same for the coins the ledgers settled, which already include the bonus. */
  private readonly coinsBonusPart = computed(() => {
    const coins = this.coinsDelta();
    const bonus = this.streakBonus().coins;
    return coins !== null && bonus > 0 && bonus < coins ? bonus : 0;
  });

  /**
   * The XP the attempt gave, signed and with its unit, without its bonus; null when there is none
   * (or none confirmed).
   */
  protected readonly earnedXp = computed(() => {
    this.i18n.lang();
    const xp = this.settled()?.xp;
    if (typeof xp !== 'number' || xp <= 0) return null;
    return `+${this.regional.number(xp - this.xpBonusPart(), '1.0-2')} XP`;
  });

  /** The XP of the daily goal or streak bonus, apart; null when there is none to tell apart. */
  protected readonly xpBonus = computed(() => {
    this.i18n.lang();
    const bonus = this.xpBonusPart();
    return bonus > 0 ? `+${this.regional.number(bonus, '1.0-2')} XP` : null;
  });

  /**
   * The coins the attempt moved, signed, without its bonus; null when there are none or they are
   * not confirmed.
   */
  protected readonly earnedCoins = computed(() => {
    this.i18n.lang();
    const total = this.coinsDelta();
    if (total === null || total === 0) return null;
    const coins = total - this.coinsBonusPart();
    const formatted = this.regional.number(Math.abs(coins), '1.0-2');
    return coins > 0 ? `+${formatted}` : `−${formatted}`;
  });

  /** The coins of the daily goal or streak bonus, apart; null when there are none to tell apart. */
  protected readonly coinsBonus = computed(() => {
    this.i18n.lang();
    const bonus = this.coinsBonusPart();
    return bonus > 0 ? `+${this.regional.number(bonus, '1.0-2')}` : null;
  });

  /** The coins as the ledgers settled them; null while they are unknown or not yet confirmed. */
  private readonly coinsDelta = computed(() => {
    const step = this.settled();
    if (!step) return null;
    if (step.kind === 'nothing') return 0;
    const status = step.coinsStatus;
    if (status === 'UNKNOWN' || status === 'PENDING') return null;
    if (step.kind === 'settled' && step.coinsUnavailable === true) return null;
    return step.coins ?? null;
  });

  /** Why the coins show no amount: the key of the sentence, or null when none were gained. */
  protected readonly coinsNote = computed(() => {
    const step = this.settled();
    if (!step || this.coinsDelta() !== null) return null;
    if (step.kind === 'nothing') return null;
    if (step.coinsStatus === 'UNKNOWN') return 'attemptResult.reward.coins.unavailable';
    if (step.coinsStatus === 'PENDING') return 'attemptResult.reward.confirming';
    if (step.kind === 'settled' && step.coinsUnavailable === true) {
      return 'attemptResult.reward.coins.unavailable';
    }
    return step.kind === 'timeout' && step.reason === 'unconfirmed'
      ? 'attemptResult.reward.coins.unconfirmed'
      : 'attemptResult.reward.notConfirmed';
  });

  /**
   * The lives after the attempt and what happened to them, from the settlement: the same line the
   * practical review draws ("3 / 3  No perdiste vidas"). Null when the settlement knows nothing
   * about them, so the strip leaves them out.
   */
  protected readonly lives = computed(() => {
    const step = this.settled();
    if (!step) return null;
    const outcome = lifeOutcomeWithItems(
      step.lifeOutcome ?? 'unknown',
      step.verdict ?? 'unknown',
      this.items()?.consumed ?? [],
    );
    const now = step.livesNow ?? null;
    const max = step.maxLives ?? null;
    if (now === null && outcome === 'unknown' && !step.livesStatus) return null;
    const value = now === null ? '—' : max === null ? String(now) : `${now} / ${max}`;
    const hint =
      step.livesStatus === 'UNKNOWN'
        ? 'attemptResult.reward.notVerifiable'
        : step.livesStatus === 'PENDING'
          ? 'attemptResult.reward.confirming'
          : outcome === 'lost'
            ? 'attemptRewards.lifeLost'
            : outcome === 'shielded'
              ? 'attemptResult.reward.lives.shielded'
              : outcome === 'unchanged'
                ? 'attemptRewards.lifeKept'
                : 'attemptRewards.lifeUnknown';
    return { value, hint };
  });

  /** The items the economic breakdown says were spent. */
  private readonly breakdownItems = computed<readonly EconomicItemSummary[]>(() =>
    spentBreakdownItems(this.settled()?.breakdownItems),
  );

  /**
   * The items the attempt consumed, as chips: from the economic breakdown when Accounting
   * confirmed it, else from Motor's summary of the attempt. Null when there is no list to draw,
   * and {@link itemsNote} says why.
   */
  protected readonly consumedChips = computed<readonly ConsumedChip[] | null>(() => {
    const step = this.settled();
    if (step?.itemsStatus === 'CONFIRMED') {
      const chips = this.breakdownItems().map(item => ({
        id: item.itemInstanceId,
        name: item.itemName ?? item.itemType ?? item.itemInstanceId,
        art: itemArt(item.itemType ?? undefined, item.maxCharges ?? undefined, {
          shape: item.iconShape ?? undefined,
          variant: item.iconVariant ?? undefined,
        }),
      }));
      return chips.length > 0 ? chips : null;
    }
    if (step?.itemsStatus === 'UNKNOWN' || step?.itemsStatus === 'PENDING') return null;
    const consumed = this.items()?.consumed ?? [];
    const rows = itemRowsOf(consumed, false).map(row => ({
      id: row.item.id,
      name: row.item.name ?? this.i18n.t(row.nameKey),
      art: row.item.art,
    }));
    return rows.length > 0 ? rows : null;
  });

  /** What the strip says instead of chips: nothing consumed, or why it cannot tell. */
  protected readonly itemsNote = computed<ItemsNote>(() => {
    const status = this.settled()?.itemsStatus;
    if (status === 'UNKNOWN') return 'attemptResult.reward.notVerifiable';
    if (status === 'PENDING') return 'attemptResult.reward.items.pending';
    if (status !== 'CONFIRMED') {
      if (this.itemsLoading()) return 'attemptResult.reward.items.loading';
      const items = this.items();
      if (!items) return 'attemptResult.reward.items.unavailable';
      if (items.pending) return 'attemptResult.reward.items.noNews';
      // Motor's summary has no item of this attempt: the student entered without items.
      return 'attemptResult.reward.items.noneEntered';
    }
    return 'attemptResult.attempt.earned.noItems';
  });
}
