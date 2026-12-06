import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon, GenericItemIcon, GenericProgress } from '@2026-p4-fe/ui';

import {
  AttemptItemsView,
  LifeOutcome,
  itemsNoteKey,
  itemsWaitExpired,
  lifeOutcomeWithItems,
} from '../../data-access/attempt-summary';
import { ResultSummaryComponent } from '../../../practical-review/ui/result-summary/result-summary.component';
import { MotorExperienceBreakdown } from '../../../practical-review/data-access/attempt-feedback.models';
import { ItemArt, itemArt } from '../../../../accounting/data-access/item-art';
import {
  EconomicAccountNow,
  EconomicBlockStatus,
  EconomicItemSummary,
  spentBreakdownItems,
} from '../../../data-access/attempt-economic-breakdown.models';
import { AttemptSettlementStep } from '../../data-access/attempt-settlement.service';
import { ItemRow, itemRowsOf, noGainOf } from '../../data-access/item-rows';
import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  ExperienceLine,
  experienceBreakdownLines,
} from '../../../data-access/experience-breakdown-lines';

let nextBreakdownId = 0;

/** How long the XP bar takes to fill from end to end. */
const XP_BAR_FILL_MS = 900;

/** Most lives drawn one heart each; more than this is written as a number (100 hearts overflow the card). */
const MAX_DRAWN_HEARTS = 8;

/** One part of the XP bar: its share of the total, when it fills and what it stands for. */
interface XpBarPart {
  width: number;
  delay: number;
  duration: number;
  kind: ExperienceLine['kind'];
}

/** What the breakdown shows once the settlement has answered. */
interface RewardView {
  /** Null when the coins are unknown: the line says so instead of an amount. */
  coins: number | null;
  /** Null when Motor did not say yet: the line says so. */
  xp: number | null;
  adjusted: boolean;
  /** Where the XP comes from: the base row always, then each boost and bonus that moved it. */
  xpLines: ExperienceLine[];
  /** The parts of the XP bar, each with its share of the total and the kind that sets its colour. */
  xpBar: XpBarPart[];
  lifeOutcome: LifeOutcome;
  livesNow: number | null;
  maxLives: number | null;
  /** The coins ledger could not be read: the line says so instead of an amount. */
  coinsUnavailable: boolean;
  /**
   * Accounting answered that the account does not exist (404): the coins will not arrive by
   * waiting, so the line says they could not be confirmed instead of "not confirmed yet".
   */
  coinsUnconfirmed: boolean;
  coinsStatus?: EconomicBlockStatus;
  livesStatus?: EconomicBlockStatus;
  livesDelta?: number | null;
  itemsStatus?: EconomicBlockStatus;
  breakdownItems?: readonly EconomicItemSummary[];
  accountNow?: EconomicAccountNow | null;
}

/**
 * What the delivery earned or cost the student: coins, XP, lives and the items it consumed, or
 * the reason there is nothing to show yet (correction pending, a delay). It is the right-hand
 * column of the summary of the challenge and it looks like the inventory: the same icons in the
 * same tinted boxes, the amounts in the color of each resource, and the hearts full or empty.
 * Presentational: the page runs the settlement and reads the items of the attempt (Motor's
 * summary, drawn with the inventory), and passes both. Nothing is ever a lone "0":
 * coins and XP gained show as a signed number, and none gained is said in words; an attempt never
 * takes them away (a lower net after a rectification is told by the adjustment note). The text is
 * announced politely and the motion stops under reduced motion.
 */
@Component({
  selector: 'app-attempt-reward',
  imports: [GenericIcon, GenericItemIcon, GenericProgress, ResultSummaryComponent, TPipe],
  template: `
    @if (step(); as current) {
      <section
        class="reward"
        [attr.aria-label]="'attemptResult.reward.title' | t"
        [attr.aria-busy]="busy()"
        aria-live="polite"
      >
        <!-- Without the result card above it, the reward opens its own level under the page's h1. -->
        @if (standalone()) {
          <h2 class="tpi-sr-only">{{ 'attemptResult.reward.title' | t }}</h2>
        }
        @switch (current.kind) {
          @case ('correcting') {
            <p class="status">{{ 'attemptResult.reward.correcting' | t }}</p>
          }
          @case ('settling') {
            <p class="status">{{ 'attemptResult.reward.settling' | t }}</p>
          }
          @case ('pending-manual') {
            <p class="status">{{ 'attemptResult.reward.pendingManual' | t }}</p>
          }
          @case ('timeout') {
            <p class="status">{{ timeoutStatus() | t }}</p>
          }
        }
        @if (view(); as v) {
          <div class="groups">
            <dl class="lines resources">
              <div class="res lives">
                <dt class="res-k">
                  <span class="res-ico" aria-hidden="true">
                    <generic-item-icon kind="heart" [size]="26" />
                  </span>
                  {{ 'attemptResult.reward.livesLabel' | t }}
                </dt>
                @if (v.livesStatus === 'UNKNOWN') {
                  <dd class="hint">{{ 'attemptResult.reward.notVerifiable' | t }}</dd>
                } @else if (v.livesStatus === 'PENDING') {
                  <dd class="hint">{{ 'attemptResult.reward.confirming' | t }}</dd>
                } @else {
                  @if (
                    v.livesStatus === 'CONFIRMED' &&
                    v.livesDelta !== null &&
                    v.livesDelta !== undefined
                  ) {
                    <dd class="res-num">{{ signed(v.livesDelta) }}</dd>
                  }
                  @if (v.livesNow !== null) {
                    <dd class="res-v">
                      @if (v.accountNow) {
                        <span class="hint">{{ 'attemptResult.reward.accountNowLabel' | t }}</span>
                      }
                      @if (v.maxLives !== null && v.maxLives <= MAX_DRAWN_HEARTS) {
                        <generic-progress
                          [hearts]="true"
                          [value]="v.livesNow"
                          [max]="v.maxLives"
                          [label]="'attemptResult.reward.livesLabel' | t"
                          size="sm"
                        />
                        <span class="res-num">{{ v.livesNow }}/{{ v.maxLives }}</span>
                      } @else if (v.maxLives !== null) {
                        <!-- Too many to draw one heart each: the number alone, so the row stays in its card. -->
                        <span class="res-num">{{ v.livesNow }}/{{ v.maxLives }}</span>
                      } @else {
                        <span class="res-num">{{ v.livesNow }}</span>
                      }
                    </dd>
                  }
                  <dd class="hint lives-hint">
                    {{
                      'attemptResult.reward.lives.' +
                        (v.lifeOutcome === 'shielded' ? 'unchanged' : v.lifeOutcome) | t
                    }}
                  </dd>
                }
              </div>
              <div class="res coins">
                <dt class="res-k">
                  <span class="res-ico" aria-hidden="true">
                    <generic-item-icon kind="coin" [size]="26" />
                  </span>
                  {{ 'attemptResult.reward.coinsLabel' | t }}
                </dt>
                @if (v.coinsStatus === 'UNKNOWN') {
                  <dd class="hint">{{ 'attemptResult.reward.coins.unavailable' | t }}</dd>
                } @else if (v.coinsStatus === 'PENDING') {
                  <dd class="hint">{{ 'attemptResult.reward.confirming' | t }}</dd>
                } @else if (v.coinsStatus === 'CONFIRMED' && v.coins !== null) {
                  <dd class="res-num amount-coins">{{ signed(v.coins) }}</dd>
                } @else if (v.coinsUnavailable) {
                  <!-- Coins that could not be read are final: never "not confirmed yet". -->
                  <dd class="hint">{{ 'attemptResult.reward.coins.unavailable' | t }}</dd>
                } @else if (v.coins === null) {
                  <dd class="hint">
                    {{
                      (v.coinsUnconfirmed
                        ? 'attemptResult.reward.coins.unconfirmed'
                        : 'attemptResult.reward.notConfirmed'
                      ) | t
                    }}
                  </dd>
                } @else if (v.coins > 0) {
                  <dd class="res-num amount-coins">{{ signed(v.coins) }}</dd>
                } @else {
                  <dd class="hint">{{ 'attemptResult.reward.coins.none' | t }}</dd>
                }
                @if (v.accountNow && v.accountNow.totalBalance !== null) {
                  <dd class="hint">
                    {{
                      'attemptResult.reward.accountNowBalance'
                        | t: { balance: v.accountNow.totalBalance }
                    }}
                  </dd>
                }
                @if (coinBoost(); as boost) {
                  <dd class="hint">{{ 'attemptResult.reward.coinBoost' | t: boost }}</dd>
                }
              </div>
              <div class="res xp">
                <dt class="res-k">
                  <span class="res-ico" aria-hidden="true">
                    <generic-icon name="star" [size]="22" />
                  </span>
                  {{ 'attemptResult.reward.xpLabel' | t }}
                </dt>
                @if (v.xp === null) {
                  <dd class="hint">{{ 'attemptResult.reward.notConfirmed' | t }}</dd>
                } @else if (v.xp > 0) {
                  <dd class="res-num amount-xp">{{ signed(v.xp) }}</dd>
                  @if (v.xpLines.length > 0) {
                    <dd class="breakdown">
                      @if (
                        showSharedBar() &&
                        current.kind === 'settled' &&
                        current.experienceBreakdown &&
                        canUseSharedBar(current.experienceBreakdown)
                      ) {
                        <app-result-summary
                          [barOnly]="true"
                          [experience]="v.xp"
                          [experienceBreakdown]="current.experienceBreakdown"
                          [textAnimationActive]="true"
                          [textAnimationKey]="breakdownId"
                        />
                      } @else {
                        <p class="hint breakdown-title" [id]="breakdownId">
                          {{ 'attemptResult.reward.xpBreakdown' | t }}
                        </p>
                        <!-- Filled in order: each part of the XP takes its share of the total, in the colour of what it is. -->
                        <div class="xp-bar" aria-hidden="true">
                          @for (part of v.xpBar; track $index) {
                            <span
                              class="xp-bar-part"
                              [attr.data-kind]="part.kind"
                              [style.--xp-width.%]="part.width"
                              [style.--part-delay.ms]="part.delay"
                              [style.--part-duration.ms]="part.duration"
                            ></span>
                          }
                        </div>
                        <ul class="lines xp-lines" [attr.aria-labelledby]="breakdownId">
                          @for (line of v.xpLines; track $index) {
                            <li class="xp-line" [attr.data-kind]="line.kind">
                              <span class="xp-line-swatch" aria-hidden="true"></span>
                              <span class="xp-line-label">{{ line.label }}</span>
                              <span class="xp-line-value">{{ signed(line.xp) }}</span>
                            </li>
                          }
                        </ul>
                      }
                    </dd>
                  }
                } @else {
                  <dd class="hint">{{ 'attemptResult.reward.xp.none' | t }}</dd>
                }
              </div>
            </dl>
            <div class="items-col">
              <h3 class="items-heading">{{ 'attemptResult.reward.items.heading' | t }}</h3>
              @if (v.itemsStatus === 'UNKNOWN') {
                <p class="status">{{ 'attemptResult.reward.notVerifiable' | t }}</p>
              } @else if (v.itemsStatus === 'PENDING') {
                <p class="status">{{ 'attemptResult.reward.items.pending' | t }}</p>
              } @else if (v.itemsStatus === 'CONFIRMED') {
                @if ((v.breakdownItems ?? []).length === 0) {
                  <p class="status items-none">{{ 'attemptResult.reward.items.none' | t }}</p>
                } @else {
                  <ul class="lines items">
                    @for (item of v.breakdownItems ?? []; track item.itemInstanceId) {
                      @let art = breakdownItemArt(item);
                      <li class="res item">
                        <span class="res-ico" aria-hidden="true">
                          <generic-item-icon
                            [kind]="art.kind"
                            [tier]="art.tier"
                            [variant]="art.variant ?? 'default'"
                            [size]="26"
                          />
                        </span>
                        <span class="item-name">
                          {{ item.itemName ?? item.itemType ?? item.itemInstanceId }}
                        </span>
                        <p class="hint">
                          {{
                            'attemptResult.reward.items.netSpent'
                              | t: { count: item.netChargesSpent }
                          }}
                        </p>
                      </li>
                    }
                  </ul>
                }
              } @else if (itemsLoading()) {
                <p class="status">{{ 'attemptResult.reward.items.loading' | t }}</p>
              } @else if (!items()) {
                <p class="status">{{ 'attemptResult.reward.items.unavailable' | t }}</p>
              } @else if (itemRows().length === 0) {
                <p class="status items-none">
                  {{ pendingNote() ?? 'attemptResult.reward.items.noneEntered' | t }}
                </p>
              } @else {
                <ul class="lines items">
                  @for (row of itemRows(); track row.item.id) {
                    <li class="res item">
                      <span class="res-ico" aria-hidden="true">
                        <generic-item-icon
                          [kind]="row.item.art.kind"
                          [tier]="row.item.art.tier"
                          [variant]="row.item.art.variant ?? 'default'"
                          [size]="26"
                        />
                      </span>
                      <span class="item-name">{{ row.item.name ?? (row.nameKey | t) }}</span>
                      <p class="hint">
                        {{
                          row.hintKey
                            | t
                              : { left: row.item.remainingUses ?? 0, max: row.item.maxCharges ?? 0 }
                        }}
                      </p>
                    </li>
                  }
                </ul>
                @if (pendingNote(); as note) {
                  <p class="status">{{ note | t }}</p>
                }
              }
            </div>
          </div>
          @if (v.adjusted) {
            <p class="note">{{ 'attemptResult.reward.adjusted' | t }}</p>
          }
        }
      </section>
    }
  `,
  styles: [
    `
      .reward {
        display: grid;
        gap: var(--space-3);
        align-content: start;
        min-width: 0;
      }

      .items-heading {
        margin: 0;
        font-size: var(--fs-body);
      }

      .status,
      .note {
        margin: 0;
      }

      .note {
        font-size: var(--fs-ui);
      }

      .lines {
        display: grid;
        gap: var(--space-2);
        margin: 0;
        padding: 0;
        list-style: none;
      }

      /* The colors of the inventory: gold coins, red lives, blue XP. */
      .coins {
        --c: var(--accent-gold);
        --cf: var(--accent-gold-fill);
      }

      .lives {
        --c: var(--accent-danger);
        --cf: var(--accent-danger-fill);
      }

      .xp {
        --c: var(--accent-primary);
        --cf: var(--accent-primary-fill);
      }

      /* The same tinted box the inventory draws around each resource. */
      .res-ico {
        position: absolute;
        inset-inline-start: 0;
        inset-block-start: 50%;
        transform: translateY(-50%);
        display: flex;
        align-items: center;
        justify-content: center;
        width: var(--res-ico-size);
        height: var(--res-ico-size);
        color: var(--c);
        background: color-mix(in srgb, var(--cf) 16%, transparent);
        border: var(--border-width) solid color-mix(in srgb, var(--cf) 45%, transparent);
        border-radius: var(--radius-control);
      }

      .res-num {
        color: var(--c);
        font-size: var(--fs-body);
        font-variant-numeric: tabular-nums;
        line-height: 1.3;
      }

      /*
       * One resource, as in the inventory: the icon on the left, its name and its value beside it.
       * A description list only holds terms and values, so the icon sits inside the term and the
       * row places it, centered against the lines of text.
       */
      .res {
        --res-ico-size: 2.75rem;
        position: relative;
        display: grid;
        align-content: center;
        min-block-size: var(--res-ico-size);
        padding-inline-start: calc(var(--res-ico-size) + var(--space-3));
        min-width: 0;
      }

      .res-k {
        margin: 0;
        color: var(--text-muted);
        font-size: var(--fs-body);
        font-weight: 600;
        letter-spacing: 0.06em;
        text-transform: uppercase;
      }

      .res-num,
      .res-v,
      .hint,
      .item-name {
        display: block;
        margin: 0;
      }

      /* The resources (lives, coins, XP) one under the other, and the consumed items in a column beside them. */
      .groups {
        display: grid;
        grid-template-columns: repeat(2, minmax(0, 1fr));
        align-items: start;
        /* 3.4rem: the scale ends at space-7, so two tokens are added (3.5rem). */
        gap: var(--space-7);
      }

      /* Room between the lives, the coins and the XP. */
      .lines.resources {
        /* 2.25rem: no token between space-6 and space-7, so they are added. */
        gap: calc(var(--space-6) + var(--space-1));
        /* Against the items: the resources hug the block on their right, which keeps its place. */
        justify-self: start;
        /* A fixed width too, so the gap to the items looks the same whatever the sentences say. */
        inline-size: min(100%, 15rem);
      }

      .items-col {
        /* On the right, with a fixed width: a long name breaks into two lines instead of widening the block. */
        justify-self: start;
        inline-size: 100%;
        margin-block-start: 0;
        display: grid;
        gap: calc(var(--space-4) + var(--space-1));
        align-content: start;
        min-width: 0;
      }

      /*
       * Beside the attempt in the summary card (side by side from 60rem, the card's own breakpoint),
       * the resources start about half a centimetre (1.25rem) above the grade's line. Stacked under
       * the attempt, or on their own, they keep their place so they never crowd the text above.
       */
      @media (width <= 40rem) {
        .groups {
          grid-template-columns: minmax(0, 1fr);
        }

        .lines.resources,
        .items-col {
          justify-self: start;
        }

        .items-col {
          margin-block-start: 0;
        }
      }

      /* Narrow on purpose: the sentence breaks into two lines. */
      .items-none {
        max-inline-size: 13rem;
      }

      .item-name {
        font-size: var(--fs-body);
        font-weight: 600;
      }

      .breakdown {
        display: grid;
        gap: var(--space-1);
        margin: 0;
      }

      .xp-lines {
        gap: var(--space-1);
      }

      /* The bar of the practical summary: a dark groove the parts fill from left to right, one
         after the other, each taking its share of the total. Each part wears the colour of its
         kind (see below). */
      .xp-bar {
        display: flex;
        height: 0.75rem;
        overflow: hidden;
        border-radius: var(--radius-pill, 999px);
        background: var(--tpi-bg);
        box-shadow: inset 0 0 0 1px var(--tpi-border);
      }

      .xp-bar-part {
        flex: 0 0 var(--xp-width);
        min-width: 0;
        height: 100%;
        background: var(--xp-part-color, var(--c, var(--tpi-primary)));
        border-inline-start: 1px solid var(--tpi-surface);
      }

      /* What the part stands for: the base keeps the XP colour, a market boost is purple and a
         streak boost or bonus is gold. The list below wears the same colours. */
      .xp-bar-part[data-kind='item'],
      .xp-line[data-kind='item'] {
        --xp-part-color: var(--accent-secondary-fill);
      }

      .xp-bar-part[data-kind='streak-boost'],
      .xp-bar-part[data-kind='streak-bonus'],
      .xp-line[data-kind='streak-boost'],
      .xp-line[data-kind='streak-bonus'] {
        --xp-part-color: var(--category-4);
      }

      .xp-bar-part:first-child {
        border-inline-start: 0;
      }

      @media (prefers-reduced-motion: no-preference) {
        .xp-bar-part {
          animation: xp-bar-fill var(--part-duration, 900ms) ease-out both;
          animation-delay: var(--part-delay, 0ms);
        }

        @keyframes xp-bar-fill {
          from {
            flex-basis: 0;
          }
          to {
            flex-basis: var(--xp-width);
          }
        }
      }

      .xp-line {
        display: flex;
        justify-content: space-between;
        gap: var(--space-3);
        color: var(--text-muted);
        font-size: var(--fs-micro);
      }

      .xp-line-swatch {
        flex: none;
        align-self: center;
        width: 0.5rem;
        height: 0.5rem;
        border-radius: var(--radius-pill, 999px);
        background: var(--xp-part-color, var(--c, var(--tpi-primary)));
      }

      .xp-line-label {
        flex: 1;
      }

      .xp-line-value {
        color: var(--xp-part-color, inherit);
        font-variant-numeric: tabular-nums;
        white-space: nowrap;
      }

      .res-v {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2) var(--space-3);
        min-width: 0;
      }

      /* The sentence says what happened; it is small because the number and the hearts show it. */
      .hint {
        color: var(--text-muted);
        font-size: var(--fs-micro);
      }

      /* Each resource and item appears with a short rise; under reduced motion it is simply there. */
      @media (prefers-reduced-motion: no-preference) {
        .res {
          animation: reward-pop 400ms ease-out both;
        }
      }

      @keyframes reward-pop {
        from {
          opacity: 0;
          transform: translateY(0.25rem);
        }

        to {
          opacity: 1;
          transform: translateY(0);
        }
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptRewardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  protected readonly MAX_DRAWN_HEARTS = MAX_DRAWN_HEARTS;
  readonly coinBoost = computed(() => {
    const step = this.step();
    const modifier =
      step?.kind === 'settled'
        ? step.experienceBreakdown?.modifiers.find(item => item.type === 'ITEM_COINS_BOOST')
        : null;
    return modifier?.type === 'ITEM_COINS_BOOST'
      ? {
          multiplier: this.regional.number(modifier.multiplier, '1.0-2'),
          bonus: this.regional.number(modifier.bonusCoins, '1.0-2'),
        }
      : null;
  });
  readonly showSharedBar = input(true);

  /** The shared bar covers the row and boost types it can represent exactly. */
  protected canUseSharedBar(breakdown: MotorExperienceBreakdown): boolean {
    return (
      breakdown.rows.some(row => row.xpAwarded > 0) &&
      breakdown.modifiers.every(
        modifier =>
          modifier.bonusXp === 0 ||
          modifier.type === 'ITEM_XP_BOOST' ||
          modifier.type === 'DAILY_STREAK_BOOST' ||
          modifier.type === 'CHALLENGE_STREAK_BOOST',
      )
    );
  }

  /** Names the title of the breakdown for the list under it. */
  protected readonly breakdownId = `xp-breakdown-${nextBreakdownId++}`;

  /** The settlement step to show; null while there is nothing to show. */
  readonly step = input<AttemptSettlementStep | null>(null);

  /**
   * The items the attempt consumed, from Motor's summary of the attempt; null when that summary
   * could not be read, so the column says the items are unknown.
   */
  readonly items = input<AttemptItemsView | null>(null);

  /** The summary of the items is still being read. */
  readonly itemsLoading = input(false);

  /** Shown without the result card around it, so it carries its own h2 for the page outline. */
  readonly standalone = input(false);

  /** Whether the settlement is still running, so assistive technology waits for the answer. */
  readonly busy = computed(() => {
    const kind = this.step()?.kind;
    return kind === 'correcting' || kind === 'settling';
  });

  /** The wait for the items ran out: the note stops saying they are being confirmed. */
  private readonly waitExpired = itemsWaitExpired(this.busy);

  /**
   * The note under the items while Accounting has not settled them: "still confirming" only while
   * the attempt has no final result and for a short time; then a neutral line.
   */
  protected readonly pendingNote = computed(() =>
    itemsNoteKey(this.items(), this.busy(), this.waitExpired()),
  );

  /**
   * The breakdown of a settled, unchanged or late attempt; null for the steps that only have a
   * status. A late one keeps the same lines and marks only what is not known yet.
   */
  readonly view = computed<RewardView | null>(() => {
    const step = this.step();
    if (step?.kind === 'timeout') {
      return {
        coins: step.coins ?? null,
        xp: step.xp ?? null,
        xpLines: [],
        xpBar: [],
        adjusted: false,
        lifeOutcome: lifeOutcomeWithItems(
          step.lifeOutcome ?? 'unknown',
          step.verdict ?? 'unknown',
          this.items()?.consumed ?? [],
        ),
        livesNow: step.livesNow ?? null,
        maxLives: step.maxLives ?? null,
        coinsUnavailable: false,
        coinsUnconfirmed: step.reason === 'unconfirmed',
        coinsStatus: step.coinsStatus,
        livesStatus: step.livesStatus,
        livesDelta: step.livesDelta,
        itemsStatus: step.itemsStatus,
        breakdownItems: spentBreakdownItems(step.breakdownItems),
        accountNow: step.accountNow,
      };
    }
    if (step?.kind !== 'settled' && step?.kind !== 'nothing') return null;
    // A shield Motor named only after the settlement's last read still explains the kept life.
    const lifeOutcome = lifeOutcomeWithItems(
      step.lifeOutcome,
      step.verdict,
      this.items()?.consumed ?? [],
    );
    // Experience Motor did not report (it hides it with the grade) is unconfirmed, never "no XP".
    return step.kind === 'settled'
      ? {
          coins: step.coins,
          xp: step.xp ?? null,
          ...this.xpParts(step.experienceBreakdown, step.xp ?? 0),
          adjusted: step.adjusted,
          lifeOutcome,
          livesNow: step.livesNow,
          maxLives: step.maxLives,
          coinsUnavailable: step.coinsUnavailable === true,
          coinsUnconfirmed: false,
          coinsStatus: step.coinsStatus,
          livesStatus: step.livesStatus,
          livesDelta: step.livesDelta,
          itemsStatus: step.itemsStatus,
          breakdownItems: spentBreakdownItems(step.breakdownItems),
          accountNow: step.accountNow,
        }
      : {
          coins: 0,
          xp: step.xp ?? null,
          xpLines: [],
          xpBar: [],
          adjusted: false,
          lifeOutcome,
          livesNow: step.livesNow,
          maxLives: step.maxLives,
          coinsUnavailable: step.coinsUnavailable === true,
          coinsUnconfirmed: false,
          coinsStatus: step.coinsStatus,
          livesStatus: step.livesStatus,
          livesDelta: step.livesDelta,
          itemsStatus: step.itemsStatus,
          breakdownItems: spentBreakdownItems(step.breakdownItems),
          accountNow: step.accountNow,
        };
  });

  /**
   * The status of a late answer, naming only what is missing: the coins are never confirmed then,
   * and the lives only when their line cannot say what happened. A 404 (`unconfirmed`) will not
   * heal by waiting, so it says they could not be confirmed instead of "not arrived yet"; an
   * attempt from before lives tracking (`unverified`) is final, so it says so instead.
   */
  readonly timeoutStatus = computed(() => {
    const step = this.step();
    if (step?.kind === 'timeout' && step.reason === 'unverified') {
      return 'attemptResult.reward.unverified';
    }
    const base =
      step?.kind === 'timeout' && step.reason === 'unconfirmed' ? 'unconfirmed' : 'timeout';
    const livesKnown = this.view()?.lifeOutcome !== 'unknown';
    return `attemptResult.reward.${base}${livesKnown ? 'Coins' : ''}`;
  });

  /**
   * The lines that tell where the XP comes from, always (the base row alone included), and the
   * bar that fills with them. Without a breakdown from Motor, the XP is one "by the grade" part.
   */
  private xpParts(
    breakdown: MotorExperienceBreakdown | null | undefined,
    total: number,
  ): { xpLines: ExperienceLine[]; xpBar: XpBarPart[] } {
    this.i18n.lang();
    let lines = experienceBreakdownLines(breakdown, this.i18n, this.regional, {
      baseLabelKey: 'attemptResult.reward.xpBase',
    });
    if (lines.length === 0 && total > 0) {
      lines = [
        {
          id: 'base',
          kind: 'base',
          label: this.i18n.t('attemptResult.reward.xpBase'),
          xp: total,
        },
      ];
    }
    // Only the parts that add XP take room in the bar; a part that takes some away does not.
    const added = lines.filter(line => line.xp > 0);
    const sum = added.reduce((acc, line) => acc + line.xp, 0);
    // One continuous fill from left to right: each part starts where the one before ended.
    let before = 0;
    const xpBar =
      sum > 0
        ? added.map(line => {
            const width = (line.xp / sum) * 100;
            const part = {
              width,
              delay: Math.round((before / 100) * XP_BAR_FILL_MS),
              duration: Math.max(Math.round((width / 100) * XP_BAR_FILL_MS), 150),
              kind: line.kind,
            };
            before += width;
            return part;
          })
        : [];
    return { xpLines: lines, xpBar };
  }

  /** The consumed items, each with its name to fall back on and the sentence of what it did. */
  readonly itemRows = computed<ItemRow[]>(() => {
    const step = this.step();
    return itemRowsOf(
      this.items()?.consumed ?? [],
      this.view()?.lifeOutcome === 'shielded',
      step ? noGainOf(step) : undefined,
    );
  });

  protected breakdownItemArt(item: EconomicItemSummary): ItemArt {
    return itemArt(item.itemType ?? undefined, item.maxCharges ?? undefined, {
      shape: item.iconShape ?? undefined,
      variant: item.iconVariant ?? undefined,
    });
  }

  /**
   * Formats a gain with its sign, e.g. "+50".
   * @param value the gain
   * @returns the gain with an explicit sign
   */
  signed(value: number): string {
    return value > 0 ? `+${value}` : `${value}`;
  }
}
