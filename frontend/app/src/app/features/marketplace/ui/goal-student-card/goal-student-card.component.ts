import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCard,
  GenericItemIcon,
  GenericProgress,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { auctionStage } from '../../data-access/auction-stage';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { GoalMyContribution, GoalSummary } from '../../data-access/course-goals-student.models';
import { goalBenefitArt } from '../../data-access/goal-benefit-art';
import { goalClock } from '../../data-access/goal-clock';
import { goalRemainingMs } from '../../data-access/goal-deadline';
import { GOAL_STATUS_TONE } from '../../data-access/goal-manage-display';
import {
  formatGoalDate,
  goalProgressBarValue,
  goalProgressPercentLabel,
} from '../../data-access/goal-student-display';
import { injectStudentMarketLink } from '../../data-access/student-market-link';
import { AuctionTimeComponent } from '../auction-time/auction-time.component';
import { auctionItemKind } from '../../data-access/auction-manage-view';
import { itemIconOf } from '../../data-access/item-icon';
import { resolveGoalBenefit } from '../../data-access/market-benefit';
import { ItemArtComponent } from '../item-art/item-art.component';
import { MarketBenefitComponent } from '../market-benefit/market-benefit.component';

const STUDENT = 'marketplace.goals.student';

/**
 * Card of one collective goal in the student list, as a card of the grid or a horizontal row of the
 * list: a trophy over a tint of the stage colour, the status, the confirmed progress, the closing
 * time and "Ver meta". It shows the confirmed progress and the time left, never who contributed
 * (D16). A click anywhere on it opens the goal, except on its own link.
 */
@Component({
  selector: 'app-goal-student-card',
  imports: [
    AuctionTimeComponent,
    ItemArtComponent,
    MarketBenefitComponent,
    GenericBadge,
    GenericButtonStyle,
    GenericCard,
    GenericItemIcon,
    GenericProgress,
    RouterLink,
    TPipe,
  ],
  host: { '[attr.data-stage]': 'stage()', '(click)': 'openDetail($event)' },
  template: `
    <generic-card
      [class]="'goal-card' + (layout() === 'row' ? ' is-row' : '')"
      padding="none"
      customTopAccentColor="var(--sem)"
      fill
      stack
    >
      <article
        [class]="'goal' + (layout() === 'row' ? ' is-row' : '')"
        [attr.aria-labelledby]="titleId()"
      >
        <div class="art">
          @if (layout() === 'card') {
            <generic-badge class="shared" size="sm" appearance="soft" tone="primary">
              {{ 'marketplace.goals.student.card.shared' | t }}
            </generic-badge>
          }
          @if (rewardItemArt(); as art) {
            <app-item-art
              [kind]="art.kind"
              [tier]="art.icon.shape"
              [color]="art.icon.variant"
              [size]="layout() === 'row' ? 48 : 64"
            />
          } @else {
            <generic-item-icon kind="trophy" [size]="layout() === 'row' ? 48 : 64" />
          }
        </div>

        <div class="body">
          <div class="badges">
            <generic-badge size="sm" appearance="soft" [tone]="statusTone()">
              {{ 'marketplace.goals.student.status.' + goal().status | t }}
            </generic-badge>
            @if (layout() === 'row') {
              <generic-badge size="sm" appearance="soft" tone="primary">
                {{ 'marketplace.goals.student.benefitType.' + goal().benefitType | t }}
              </generic-badge>
            } @else {
              <span class="people">{{ contributorsText() }}</span>
            }
          </div>

          <h3 class="name" [id]="titleId()" [title]="goal().title">{{ goal().title }}</h3>
          @if (benefit(); as b) {
            <div class="benefit-box">
              <app-market-benefit
                [benefit]="b"
                [layout]="layout() === 'row' ? 'inline' : 'card'"
                [showArt]="false"
              />
            </div>
            @if (rewardText(); as reward) {
              <p class="reward visually-hidden">{{ reward }}</p>
            }
          } @else if (layout() === 'card') {
            @if (rewardText(); as reward) {
              <p class="reward" [title]="reward">{{ reward }}</p>
            }
          }
          @if (layout() === 'row') {
            <p class="meta">{{ contributorsText() }} · {{ modeText() }}</p>
          }

          <div class="progress">
            <div class="progress-head">
              <strong class="percent tpi-num">{{ progressPercentLabel() }}%</strong>
              <span class="amounts tpi-num">
                {{
                  layout() === 'row'
                    ? coins(goal().confirmedAmount) + ' / ' + coins(goal().targetAmount)
                    : ('marketplace.goals.student.card.compactProgress'
                      | t
                        : {
                            confirmed: coins(goal().confirmedAmount),
                            target: coins(goal().targetAmount),
                          })
                }}
              </span>
            </div>
            <generic-progress
              size="sm"
              tone="primary"
              [value]="progressBarValue()"
              [max]="100"
              [label]="'marketplace.goals.student.progressLabel' | t"
              [valueText]="progressValueText()"
            />
            <span class="remaining">{{ remainingText() }}</span>
          </div>

          <app-auction-time
            class="time"
            [showStage]="true"
            [auction]="clock()"
            [now]="now()"
            endedKey="marketplace.goals.student.card.ended"
            elapsedKey="marketplace.goals.student.card.elapsedAria"
          />

          @if (contributionLabel(); as mine) {
            <p class="mine">{{ mine }}</p>
          }

          <div class="footer">
            @if (layout() === 'card') {
              <span class="closes">{{ closesText() }}</span>
            }
            <a
              genericButton
              variant="primary"
              size="sm"
              class="view"
              [routerLink]="detailLink()"
              [attr.aria-label]="
                'marketplace.goals.student.card.viewDetailFor' | t: { title: goal().title }
              "
            >
              {{ 'marketplace.goals.student.card.viewDetail' | t }}
            </a>
          </div>
        </div>
      </article>
    </generic-card>
  `,
  styleUrl: './goal-student-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalStudentCardComponent {
  private readonly marketLink = injectStudentMarketLink();
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly courseId = input.required<string>();
  readonly goal = input.required<GoalSummary>();
  /** Current instant in epoch milliseconds, from the page's single clock. */
  readonly now = input.required<number>();
  readonly layout = input<'card' | 'row'>('card');
  /**
   * The student's own contribution. tpi-market's list (`GoalSummaryDto`) does not send it
   * yet, so the line stays hidden instead of claiming the student never contributed.
   */
  readonly myContribution = input<GoalMyContribution | null>(null);

  protected readonly benefit = computed(() => resolveGoalBenefit(this.i18n, this.goal()));

  protected readonly rewardItemArt = computed(() => {
    const goal = this.goal();
    if (goal.benefitType === 'EXTERNAL') {
      return { kind: goalBenefitArt(goal).kind, icon: { shape: 1, variant: 'default' as const } };
    }
    const item = goal.rewardItem;
    if (!item?.itemType) return null;
    return {
      kind: auctionItemKind(item.itemType),
      icon: itemIconOf(item.itemType, item, item.configuration),
    };
  });

  protected readonly titleId = computed(() => `goal-student-card-${this.goal().goalId}`);
  protected readonly clock = computed(() => goalClock(this.goal()));
  /** How far along the time of the goal is; it tints the card, its strip and its bar. */
  protected readonly stage = computed(() => auctionStage(this.clock(), this.now()).stage);

  /** Open goals read green, as in the prototype; the others keep the status tone. */
  protected readonly statusTone = computed(() =>
    this.goal().status === 'OPEN' ? 'success' : GOAL_STATUS_TONE[this.goal().status],
  );

  protected readonly detailLink = computed(() =>
    this.marketLink(this.courseId(), 'goals', this.goal().goalId),
  );

  protected readonly contributorsText = computed(() => {
    this.i18n.lang();
    const count = this.goal().contributorsCount;
    return this.i18n.t(`${STUDENT}.${count === 1 ? 'contributorsOne' : 'contributors'}`, { count });
  });

  protected readonly modeText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${STUDENT}.mode.${this.goal().contributionMode}`);
  });

  /** The benefit of the goal in one line: the item or the external benefit the list sends. */
  protected readonly rewardText = computed(() => {
    const g = this.goal();
    const text =
      g.benefitType === 'ITEM'
        ? (g.rewardItem?.customDescription ?? g.rewardItem?.customName)
        : (g.externalBenefit?.description ?? g.externalBenefit?.title);
    return text?.trim() ?? '';
  });

  protected readonly remainingText = computed(() => {
    this.i18n.lang();
    const goal = this.goal();
    return this.i18n.t(`${STUDENT}.card.remainingCoins`, {
      amount: this.coins(Math.max(0, goal.targetAmount - goal.confirmedAmount)),
    });
  });

  protected readonly progressPercentLabel = computed(() => {
    const g = this.goal();
    return goalProgressPercentLabel(g.confirmedAmount, g.targetAmount, g.progressPercent);
  });

  protected readonly progressBarValue = computed(() => {
    const g = this.goal();
    return goalProgressBarValue(g.confirmedAmount, g.targetAmount, g.progressPercent);
  });

  protected readonly progressValueText = computed(() => {
    this.i18n.lang();
    const g = this.goal();
    return this.i18n.t(`${STUDENT}.progressValue`, {
      confirmed: this.coins(g.confirmedAmount),
      target: this.coins(g.targetAmount),
      percent: this.progressPercentLabel(),
    });
  });

  protected readonly closesText = computed(() => {
    this.i18n.lang();
    const g = this.goal();
    const date = formatGoalDate(g.closesAt, this.format);
    if (g.status === 'OPEN') return this.i18n.t(`${STUDENT}.closesAt`, { date });
    // A goal cancelled or funded before its date never closed on that day. A cancelled goal
    // never says "closed on": the API sends no cancellation date, and a settling goal can be
    // cancelled after its scheduled date.
    const left = goalRemainingMs(g, new Date(this.now()));
    const early = left !== undefined && left > 0;
    if (g.status === 'CANCELLED') {
      return this.i18n.t(early ? `${STUDENT}.cancelledEarly` : `${STUDENT}.cancelled`);
    }
    return early
      ? this.i18n.t(`${STUDENT}.endedEarly`)
      : this.i18n.t(`${STUDENT}.closedAt`, { date });
  });

  protected readonly contributionLabel = computed(() => {
    this.i18n.lang();
    const mine = this.myContribution();
    if (!mine || (mine.confirmedAmount === 0 && mine.pendingAmount === 0)) return null;
    return mine.pendingAmount > 0
      ? this.i18n.t(`${STUDENT}.card.myContributionPending`, {
          amount: this.coins(mine.confirmedAmount),
          pending: this.coins(mine.pendingAmount),
        })
      : this.i18n.t(`${STUDENT}.card.myContribution`, { amount: this.coins(mine.confirmedAmount) });
  });

  /** A coin amount grouped by thousands in the active language ("10.000"). */
  protected coins(amount: number): string {
    return formatCoinAmount(this.i18n, amount);
  }

  /**
   * A click anywhere on the card opens its goal, except on its own link, which keeps its action.
   * Pointer shortcut only: "Ver meta" stays the keyboard and screen reader control, so the card
   * adds no extra tab stop.
   */
  protected openDetail(event: MouseEvent): void {
    if ((event.target as Element | null)?.closest('a, button')) return;
    void this.router.navigate(this.detailLink());
  }
}
