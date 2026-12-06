import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericDropdown,
  GenericIcon,
  GenericItemIcon,
  GenericMenuItem,
  GenericProgress,
  ItemKind,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { GoalSummary } from '../../data-access/course-goals-manage.models';
import { goalDeadlineState, goalOverTargetPercent } from '../../data-access/goal-deadline';
import {
  GOAL_STATUS_TONE,
  goalActionsFor,
  goalClosingDate,
} from '../../data-access/goal-manage-display';
import { goalBenefitArt } from '../../data-access/goal-benefit-art';
import { goalRemainingTimeText } from '../../data-access/goal-remaining-time';
import { itemIconOf } from '../../data-access/item-icon';
import { resolveGoalBenefit } from '../../data-access/market-benefit';

import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { ItemArtComponent } from '../item-art/item-art.component';
import { MarketBenefitComponent } from '../market-benefit/market-benefit.component';

/** Last stretch before a goal closes, shown in the warning colour. */
const NEAR_DEADLINE_MS = 3 * 24 * 60 * 60 * 1000;

/**
 * Presentational card representing a single collective goal in the course listing (US-9480).
 */
@Component({
  selector: 'app-goal-card',
  standalone: true,
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericDropdown,
    GenericIcon,
    GenericItemIcon,
    GenericProgress,
    TPipe,
    ItemArtComponent,
    MarketBenefitComponent,
  ],
  template: `
    <generic-card [attr.data-status]="goal().status" [topAccent]="cardAccent()">
      <div class="goal-card">
        <div class="card-header">
          <div class="badges">
            <generic-badge size="sm" [tone]="statusTone()">
              {{ 'marketplace.goals.manage.status.' + goal().status | t }}
            </generic-badge>
            @switch (deadlineState()) {
              @case ('CLOSING_SOON') {
                <generic-badge size="sm" tone="gold">
                  {{ 'marketplace.goals.manage.deadline.closingSoon' | t }}
                </generic-badge>
              }
              @case ('CLOSING') {
                <generic-badge
                  size="sm"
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
                tone="success"
                [explanation]="'marketplace.goals.manage.overTarget.hint' | t"
              >
                {{ 'marketplace.goals.manage.overTarget.label' | t }}
              </generic-badge>
            }
            <!-- Seeing, editing and discarding: the "more" menu in the top right corner. -->
            @if (menuItems().length > 0) {
              <div class="card-menu">
                <generic-dropdown
                  iconOnly
                  align="right"
                  [disabled]="busy()"
                  [label]="'marketplace.professor.auctions.moreActions' | t: { name: goal().title }"
                  [items]="menuItems()"
                  (itemSelect)="pick($event)"
                />
              </div>
            }
          </div>

          <a class="goal-title-link" [routerLink]="openLink()">
            @if (rewardKind(); as kind) {
              <app-item-art
                class="goal-icon"
                [kind]="kind"
                [tier]="rewardIcon().shape"
                [color]="rewardIcon().variant"
                [size]="40"
              />
            } @else {
              <generic-icon class="goal-icon" name="bag" [size]="40" />
            }
            <!-- ui-review: a long title is cut to two lines; the hover shows it whole and the heading keeps it for screen readers -->
            <h2 class="goal-title" [attr.title]="goal().title">{{ goal().title }}</h2>
          </a>
          <!-- Benefit and mode are secondary in the preview: one muted line instead of two more chips. -->
          <p class="goal-kind">
            {{ 'marketplace.goals.manage.benefitType.' + goal().benefitType | t }} ·
            {{
              'marketplace.goals.manage.goalDetails.mode' +
                (goal().contributionMode === 'FREE' ? 'Free' : 'Fixed') | t
            }}
          </p>
        </div>

        @if (benefit(); as b) {
          <div class="goal-benefit-box">
            <app-market-benefit [benefit]="b" layout="card" [showArt]="false" />
          </div>
        }

        <div class="progress-block">
          <div class="progress-labels">
            <span class="coins-progress">
              <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
              <strong>{{ coins(goal().confirmedAmount) }}</strong>
              / {{ coins(goal().targetAmount) }}
            </span>
            <span class="percent">{{ displayPercent() }}%</span>
          </div>
          <generic-progress
            [value]="displayPercent()"
            [max]="100"
            [tone]="overTargetPercent() === null ? 'gold' : 'success'"
            [ariaLabel]="'marketplace.goals.progress.label' | t"
            [valueText]="displayPercent() + '%'"
          />
        </div>

        <div class="meta-row">
          <span class="contributors">
            <generic-icon name="users" [size]="14" />
            {{ 'marketplace.goals.manage.facts.contributors' | t }}:
            <strong>{{ goal().contributorsCount }}</strong>
          </span>

          <!-- Coloured by the time left (calm, near, closing); the clock blinks in the last day. -->
          <span class="deadline" [attr.data-tone]="timeTone()">
            <generic-icon name="clock" [size]="14" />
            {{ deadlineDate() }}
            @if (remainingLabel(); as remaining) {
              <span class="deadline-remaining">({{ remaining }})</span>
            }
          </span>
        </div>

        <!-- Only non-destructive primary actions stay in view; destructive ones live in the ⋮ menu. -->
        <div class="card-actions">
          @for (action of visibleActions(); track action) {
            @if (action === 'publish') {
              <generic-button
                variant="primary"
                size="sm"
                [disabled]="busy()"
                (click)="request('publish', goal().goalId)"
              >
                {{
                  (running() === 'publish'
                    ? 'marketplace.goals.manage.actions.publishing'
                    : 'marketplace.goals.manage.actions.publish'
                  ) | t
                }}
              </generic-button>
            }
          }
        </div>
      </div>
    </generic-card>
  `,
  styleUrl: './goal-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  readonly goal = input.required<GoalSummary>();
  readonly readOnly = input(false);
  readonly busy = input(false);
  /** Clock the closing state is resolved against; the page ticks it so the card updates on its own. */
  readonly now = input(new Date());

  readonly viewDetail = output<number>();
  readonly edit = output<number>();
  readonly publish = output<number>();
  readonly cancelGoal = output<number>();
  readonly discard = output<number>();

  /** Last action asked from this card: while the card is busy, its button shows the busy text. */
  private readonly requested = signal<'publish' | 'discard' | 'cancel' | null>(null);
  protected readonly running = computed(() => (this.busy() ? this.requested() : null));
  protected readonly benefit = computed(() => resolveGoalBenefit(this.i18n, this.goal()));

  /** @param action the button pressed @param goalId the goal of this card */
  protected request(action: 'publish' | 'discard' | 'cancel', goalId: number): void {
    this.requested.set(action);
    if (action === 'publish') this.publish.emit(goalId);
    else if (action === 'discard') this.discard.emit(goalId);
    else this.cancelGoal.emit(goalId);
  }

  readonly statusTone = computed(() => GOAL_STATUS_TONE[this.goal().status] ?? 'neutral');

  // Older list responses omit the reward snapshot: the card then shows the generic icon instead
  // of asking for each goal's detail (one request per card).
  private readonly rewardItem = computed(() =>
    this.goal().rewardItem?.itemType ? this.goal().rewardItem : undefined,
  );

  readonly rewardKind = computed<ItemKind | null>(() => {
    // Same art as the list view (goalBenefitArt): an external benefit draws its icon, not a chest.
    if (this.goal().benefitType !== 'ITEM') return goalBenefitArt(this.goal()).kind;
    const type = this.rewardItem()?.itemType;
    switch (type) {
      case 'SHIELD':
        return 'shield';
      case 'LIFE':
        return 'heart';
      case 'BOOST_XP':
        return 'xp-boost';
      case 'BOOST_COINS':
        return 'coins-boost';
      case 'AI_CREDITS':
        return 'ai-token';
      default:
        return null;
    }
  });

  readonly rewardIcon = computed(() => {
    const g = this.goal();
    const item = g.benefitType === 'ITEM' ? this.rewardItem() : undefined;
    return itemIconOf(item?.itemType, item, item?.configuration);
  });

  readonly deadlineState = computed(() => goalDeadlineState(this.goal(), this.now()));

  /**
   * Colour of the deadline of an OPEN goal: calm while more than three days are left, near in the
   * last three, closing in the last day (when the clock also blinks). Other states have none.
   */
  readonly timeTone = computed((): 'success' | 'gold' | 'danger' | null => {
    const state = this.deadlineState();
    if (state === null) return null;
    if (state !== 'RUNNING') return 'danger';
    const left = Date.parse(this.goal().closesAt) - this.now().getTime();
    return Number.isFinite(left) && left <= NEAR_DEADLINE_MS ? 'gold' : 'success';
  });

  /**
   * Strip of colour on top of the card: green once funded, the deadline colour while it closes
   * soon. Decorative: the status badge and the deadline text say the same in words.
   */
  readonly cardAccent = computed((): 'success' | 'gold' | 'danger' | null => {
    if (this.goal().status === 'FUNDED') return 'success';
    const tone = this.timeTone();
    return tone === 'success' ? null : tone;
  });

  readonly overTargetPercent = computed(() => goalOverTargetPercent(this.goal()));

  /** The real percentage once the target is passed; tpi-market caps `progressPercent` at 100. */
  readonly displayPercent = computed(() => this.overTargetPercent() ?? this.goal().progressPercent);

  readonly actions = computed(() => goalActionsFor(this.goal().status, this.readOnly()));

  /** The card opens the editor in the side panel when the goal can be edited, its detail otherwise. */
  protected readonly openLink = computed(() =>
    this.actions().includes('edit')
      ? this.link(this.courseId(), 'goals', this.goal().goalId, 'edit')
      : this.link(this.courseId(), 'goals', this.goal().goalId),
  );

  /** Only non-destructive primary actions stay as buttons (publishing a draft). */
  protected readonly visibleActions = computed(() =>
    this.actions().filter(action => action === 'publish'),
  );

  /** The rest, in the "more" menu: see, edit and, last and in red, cancel or discard a draft. */
  readonly menuItems = computed((): GenericMenuItem[] => {
    this.i18n.lang();
    const items: GenericMenuItem[] = [];
    const actions = this.actions();
    if (actions.includes('viewDetail')) {
      items.push({
        id: 'viewDetail',
        label: this.i18n.t('marketplace.goals.manage.actions.viewDetail'),
      });
    }
    if (actions.includes('edit')) {
      items.push({ id: 'edit', label: this.i18n.t('marketplace.goals.manage.actions.edit') });
    }
    if (actions.includes('cancel')) {
      items.push({
        id: 'cancel',
        label: this.i18n.t('marketplace.goals.manage.actions.cancel'),
        danger: true,
      });
    }
    if (actions.includes('discardDraft')) {
      items.push({
        id: 'discardDraft',
        label: this.i18n.t('marketplace.goals.manage.actions.discardDraft'),
        danger: true,
      });
    }
    return items;
  });

  pick(item: GenericMenuItem): void {
    const id = this.goal().goalId;
    if (item.id === 'viewDetail') this.viewDetail.emit(id);
    else if (item.id === 'edit') this.edit.emit(id);
    else if (item.id === 'cancel') this.request('cancel', id);
    else if (item.id === 'discardDraft') this.request('discard', id);
  }

  coins(amount: number): string {
    return formatCoinAmount(this.i18n, amount);
  }

  readonly deadlineDate = computed(() => {
    this.i18n.lang();
    return goalClosingDate(this.i18n, this.format, this.goal().closesAt);
  });

  /** Time left of an OPEN goal on the page clock, with the same wording as the detail page. */
  readonly remainingLabel = computed(() => {
    this.i18n.lang();
    const remaining = goalRemainingTimeText(this.goal(), this.now());
    return remaining ? this.i18n.t(remaining.key, remaining.params) : null;
  });
}
