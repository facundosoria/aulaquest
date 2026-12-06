import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericIcon,
  GenericItemIcon,
  GenericProgress,
  ItemKind,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { GoalStatus, GoalSummary } from '../../data-access/course-goals-manage.models';
import { goalBenefitArt } from '../../data-access/goal-benefit-art';
import { goalDeadlineState, goalOverTargetPercent } from '../../data-access/goal-deadline';
import {
  GOAL_STATUS_TONE,
  goalActionsFor,
  goalClosingDate,
} from '../../data-access/goal-manage-display';
import { goalRemainingTimeText } from '../../data-access/goal-remaining-time';
import { resolveGoalBenefit } from '../../data-access/market-benefit';
import { MarketBenefitComponent } from '../market-benefit/market-benefit.component';
import { itemIconOf } from '../../data-access/item-icon';
import { TYPE_KINDS } from '../catalog-offer/catalog-offer-view';
import { ItemArtComponent } from '../item-art/item-art.component';

import { injectManageMarketLink } from '../../data-access/manage-market-link';

/**
 * Goals that ended without granting their benefit: their art is dimmed like a paused offer.
 * A funded goal ended well, and the settling ones are still moving, so they keep their colour.
 */
const INACTIVE_STATUSES: ReadonlySet<GoalStatus> = new Set<GoalStatus>(['CANCELLED', 'FAILED']);

/**
 * One collective goal in the list view of the goals management page (Taiga #11466), drawn
 * like a row of the offers grid: benefit art, chips and title, facts and actions.
 * Presentational: the page handles the confirmations and the backend.
 *
 * The four tracks belong to the list that holds the rows (`.goals-list` of the page): each
 * row is a subgrid of it, so the facts and the actions take the width of the widest row of
 * the page and every row lines up.
 */
@Component({
  selector: 'app-goal-row',
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericIcon,
    GenericItemIcon,
    GenericProgress,
    MarketBenefitComponent,
    ItemArtComponent,
    TPipe,
  ],
  template: `
    <article class="row tpi-card tpi-studs" [class]="toneClass()" [class.is-inactive]="inactive()">
      <!-- The same art as the goal card: the reward item with its picked shape and colour. -->
      <div class="art">
        <app-item-art
          [kind]="rewardKind()"
          [tier]="rewardIcon().shape"
          [color]="rewardIcon().variant"
          [size]="36"
        />
      </div>

      <div class="main">
        <div class="meta">
          <generic-badge size="sm" appearance="solid" [tone]="statusTone()">
            {{ 'marketplace.goals.manage.status.' + goal().status | t }}
          </generic-badge>
          @switch (deadlineState()) {
            @case ('CLOSING_SOON') {
              <generic-badge size="sm" appearance="soft" tone="gold">
                {{ 'marketplace.goals.manage.deadline.closingSoon' | t }}
              </generic-badge>
            }
            @case ('CLOSING') {
              <generic-badge
                size="sm"
                appearance="soft"
                tone="gold"
                [explanation]="'marketplace.goals.manage.deadline.closingHint' | t"
              >
                {{ 'marketplace.goals.manage.deadline.closing' | t }}
              </generic-badge>
            }
          }
          @if (overTargetPercent() !== null) {
            <generic-badge
              size="sm"
              appearance="soft"
              tone="success"
              [explanation]="'marketplace.goals.manage.overTarget.hint' | t"
            >
              {{ 'marketplace.goals.manage.overTarget.label' | t }}
            </generic-badge>
          }
          <generic-badge size="sm" appearance="outline" tone="neutral">
            {{ 'marketplace.goals.manage.benefitType.' + goal().benefitType | t }}
          </generic-badge>
          <generic-badge size="sm" appearance="outline" tone="neutral">
            {{
              'marketplace.goals.manage.goalDetails.mode' +
                (goal().contributionMode === 'FREE' ? 'Free' : 'Fixed') | t
            }}
          </generic-badge>
        </div>
        <!-- ui-review: a long title is cut to one line; the hover shows it whole and the heading keeps it for screen readers -->
        <h2 class="name tpi-offer-name" [attr.title]="goal().title">{{ goal().title }}</h2>
        @if (benefit(); as b) {
          <div class="goal-benefit-row">
            <app-market-benefit [benefit]="b" layout="row" [showArt]="false" />
          </div>
        }
      </div>

      <dl class="facts">
        <div class="progress">
          <dt class="visually-hidden">{{ 'marketplace.goals.progress.label' | t }}</dt>
          <dd>
            <span class="amounts">
              <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
              <strong>{{ confirmedAmount() }}</strong>
              / {{ targetAmount() }} ({{ displayPercent() }}%)
            </span>
            <generic-progress
              size="sm"
              [value]="displayPercent()"
              [max]="100"
              [tone]="overTargetPercent() === null ? 'gold' : 'success'"
              [label]="'marketplace.goals.progress.label' | t"
              [valueText]="displayPercent() + '%'"
            />
          </dd>
        </div>
        <div>
          <dt class="visually-hidden">{{ 'marketplace.goals.manage.facts.contributors' | t }}</dt>
          <dd class="contributors">
            <generic-icon name="users" [size]="14" />
            {{ contributorsText() }}
          </dd>
        </div>
        <div>
          <dt class="visually-hidden">{{ 'marketplace.goals.manage.facts.closesAt' | t }}</dt>
          <dd class="closing">
            <generic-icon name="clock" [size]="14" />
            <span class="date">{{ deadline().date }}</span>
            @if (deadline().remaining; as remaining) {
              <span class="remaining">{{ remaining }}</span>
            }
          </dd>
        </div>
      </dl>

      <div class="actions">
        @for (item of actions(); track item.action) {
          @switch (item.action) {
            @case ('viewDetail') {
              <a
                genericButton
                variant="ghost"
                size="sm"
                [attr.aria-label]="item.label"
                [routerLink]="link(courseId(), 'goals', goal().goalId)"
              >
                {{ 'marketplace.goals.manage.actions.viewDetail' | t }}
              </a>
            }
            @case ('edit') {
              <a
                genericButton
                variant="secondary"
                size="sm"
                [attr.aria-label]="item.label"
                [routerLink]="link(courseId(), 'goals', goal().goalId, 'edit')"
              >
                <generic-icon name="edit" [size]="16" />
                {{ 'marketplace.goals.manage.actions.edit' | t }}
              </a>
            }
            @case ('publish') {
              <generic-button
                variant="primary"
                size="sm"
                [disabled]="busy()"
                [ariaLabel]="item.label"
                (click)="publish.emit(goal().goalId)"
              >
                {{ 'marketplace.goals.manage.actions.publish' | t }}
              </generic-button>
            }
            @case ('discardDraft') {
              <generic-button
                variant="danger"
                size="sm"
                [disabled]="busy()"
                [ariaLabel]="item.label"
                (click)="discard.emit(goal().goalId)"
              >
                {{ 'marketplace.goals.manage.actions.discardDraft' | t }}
              </generic-button>
            }
            @case ('cancel') {
              <!-- ui-review: cancelling a goal cannot be undone and opens a confirmation first -->
              <generic-button
                variant="danger"
                size="sm"
                [disabled]="busy()"
                [ariaLabel]="item.label"
                (click)="cancelGoal.emit(goal().goalId)"
              >
                {{ 'marketplace.goals.manage.actions.cancel' | t }}
              </generic-button>
            }
          }
        }
      </div>
    </article>
  `,
  styleUrl: './goal-row.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalRowComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  readonly goal = input.required<GoalSummary>();
  readonly readOnly = input(false);
  /** A change is in flight: the mutations wait for it. */
  readonly busy = input(false);
  /** Clock the closing state is resolved against; the page ticks it. */
  readonly now = input(new Date());

  readonly publish = output<number>();
  readonly cancelGoal = output<number>();
  readonly discard = output<number>();

  protected readonly benefit = computed(() => resolveGoalBenefit(this.i18n, this.goal()));
  protected readonly art = computed(() => goalBenefitArt(this.goal()));
  /** The reward item's art, as the goal card draws it; the benefit's generic art without one. */
  private readonly rewardItem = computed(() => {
    const goal = this.goal();
    return goal.benefitType === 'ITEM' && goal.rewardItem?.itemType ? goal.rewardItem : undefined;
  });
  protected readonly rewardKind = computed((): ItemKind => {
    const type = this.rewardItem()?.itemType;
    return type ? TYPE_KINDS[type] : this.art().kind;
  });
  protected readonly rewardIcon = computed(() => {
    const item = this.rewardItem();
    return itemIconOf(item?.itemType, item, item?.configuration);
  });
  protected readonly toneClass = computed(() => `tone-${this.art().tone}`);
  protected readonly statusTone = computed(() => GOAL_STATUS_TONE[this.goal().status]);
  protected readonly inactive = computed(() => INACTIVE_STATUSES.has(this.goal().status));
  protected readonly deadlineState = computed(() => goalDeadlineState(this.goal(), this.now()));
  protected readonly overTargetPercent = computed(() => goalOverTargetPercent(this.goal()));
  /** The real percentage once the target is passed; tpi-market caps `progressPercent` at 100. */
  protected readonly displayPercent = computed(
    () => this.overTargetPercent() ?? this.goal().progressPercent,
  );

  protected readonly confirmedAmount = computed(() =>
    formatCoinAmount(this.i18n, this.goal().confirmedAmount),
  );

  protected readonly targetAmount = computed(() =>
    formatCoinAmount(this.i18n, this.goal().targetAmount),
  );

  protected readonly contributorsText = computed(() => {
    this.i18n.lang();
    const count = this.goal().contributorsCount;
    return this.i18n.t(
      count === 1
        ? 'marketplace.goals.manage.contributorsCountOne'
        : 'marketplace.goals.manage.contributorsCount',
      { count },
    );
  });

  /** Closing date and, while the goal is OPEN, the time left worded like the card and the detail. */
  protected readonly deadline = computed(() => {
    this.i18n.lang();
    const goal = this.goal();
    const remaining = goalRemainingTimeText(goal, this.now());
    return {
      date: goalClosingDate(this.i18n, this.format, goal.closesAt),
      remaining: remaining ? this.i18n.t(remaining.key, remaining.params) : null,
    };
  });

  /** Each action repeats its label on every row; the goal title tells them apart. */
  protected readonly actions = computed(() => {
    this.i18n.lang();
    const title = this.goal().title;
    return goalActionsFor(this.goal().status, this.readOnly()).map(action => ({
      action,
      label: this.i18n.t('marketplace.goals.manage.actions.rowLabel', {
        action: this.i18n.t(`marketplace.goals.manage.actions.${action}`),
        title,
      }),
    }));
  });
}
