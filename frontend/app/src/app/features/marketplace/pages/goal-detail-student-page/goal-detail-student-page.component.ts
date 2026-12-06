import {
  ChangeDetectionStrategy,
  ChangeDetectorRef,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDataItem,
  GenericDataList,
  GenericEmptyState,
  GenericItemIcon,
  GenericProgress,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { pollEvery } from '../../../../core/utils/poll-every';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { auctionStage } from '../../data-access/auction-stage';
import { goalClock } from '../../data-access/goal-clock';
import { goalRemainingMs } from '../../data-access/goal-deadline';
import { injectStudentMarketLink } from '../../data-access/student-market-link';
import { GoalStudentView } from '../../data-access/course-goals-student.models';
import { GoalStatus } from '../../data-access/course-goals-manage.models';
import { goalDetailPollInterval, goalIsTerminal } from '../../data-access/goal-live-refresh';
import { CourseGoalsStudentService } from '../../data-access/course-goals-student.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  ContributionTarget,
  GoalContributionSubmissionService,
} from '../../data-access/goal-contribution-submission.service';
import { GOAL_STATUS_TONE } from '../../data-access/goal-manage-display';
import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import {
  formatGoalDate,
  goalOutcomeText,
  goalProgressBarValue,
  goalProgressPercentLabel,
} from '../../data-access/goal-student-display';
import {
  GOAL_ERROR_SLUGS,
  extractMarketSlug,
  marketErrorMessage,
} from '../../data-access/market-api-error';
import { GoalContributionConfirmComponent } from '../../ui/goal-contribution-confirm/goal-contribution-confirm.component';
import { GoalContributionFormComponent } from '../../ui/goal-contribution-form/goal-contribution-form.component';
import { GoalContributionStatusComponent } from '../../ui/goal-contribution-status/goal-contribution-status.component';
import { AuctionTimeComponent } from '../../ui/auction-time/auction-time.component';
import { GoalContributorsComponent } from '../../ui/goal-contributors/goal-contributors.component';
import { MarketHeaderComponent } from '../market-header/market-header.component';
import { resolveGoalBenefit } from '../../data-access/market-benefit';
import { MarketBenefitComponent } from '../../ui/market-benefit/market-benefit.component';

const STUDENT = 'marketplace.goals.student';

/**
 * One collective goal as an enrolled student sees it (US-9481, Taiga #9567): benefit, confirmed
 * progress, contribution rules, the student's own contribution and every classmate who contributed
 * (DEC-048).
 */
@Component({
  selector: 'app-goal-detail-student-page',
  host: { 'data-market-viewport': '' },
  providers: [GoalContributionSubmissionService],
  imports: [
    AuctionTimeComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDataList,
    GenericEmptyState,
    GenericItemIcon,
    GenericProgress,
    GenericSkeleton,
    GoalContributionConfirmComponent,
    GoalContributionFormComponent,
    GoalContributionStatusComponent,
    GoalContributorsComponent,
    MarketBenefitComponent,
    MarketHeaderComponent,
    PageComponent,
    TPipe,
  ],
  template: `
    <app-market-header
      [courseId]="courseId()"
      [courseName]="courseName()"
      [showInventory]="showInventory()"
    />

    <app-page
      [title]="pageTitle()"
      [titleLevel]="2"
      titleHidden
      [backLink]="listLink()"
      [backLabel]="'marketplace.goals.student.detail.back' | t"
    >
      <div class="detail-page">
        @if (goalResource.isLoading() && !goalResource.hasValue()) {
          <div aria-busy="true">
            <div class="loading" aria-hidden="true">
              <generic-skeleton variant="card" />
              <generic-skeleton variant="text" [lines]="6" />
            </div>
          </div>
          <p class="tpi-sr-only" role="status">
            {{ 'marketplace.goals.student.loadingDetail' | t }}
          </p>
        } @else if (notFound()) {
          <generic-empty-state
            [title]="'marketplace.goals.student.notFoundTitle' | t"
            [description]="'marketplace.goals.student.notFoundDescription' | t"
          />
        } @else if (errorMessage(); as message) {
          <generic-callout
            tone="danger"
            [title]="'marketplace.goals.student.loadFailedDetailTitle' | t"
          >
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="goalResource.reload()">
              {{ 'marketplace.goals.student.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (goal(); as g) {
          @if (reloadFailed()) {
            <generic-callout
              tone="warning"
              density="compact"
              [title]="'marketplace.goals.student.reloadFailedTitle' | t"
            >
              <p>{{ 'marketplace.goals.student.reloadFailedDescription' | t }}</p>
              <generic-button variant="ghost" size="sm" (click)="goalResource.reload()">
                {{ 'marketplace.goals.student.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          @if (outcome(); as o) {
            <generic-callout [tone]="o.tone" [title]="o.titleKey | t">
              <p>{{ o.descriptionKey | t: o.params }}</p>
            </generic-callout>
          }

          <div class="detail" [attr.data-stage]="stage()">
            <div class="main-col">
              <generic-card class="info-card" padding="md" customTopAccentColor="var(--sem)">
                <div class="info-stack">
                  @if (benefit(); as b) {
                    <div class="benefit-section">
                      <app-market-benefit [benefit]="b" layout="detail" [use3d]="true" />
                    </div>
                  }
                  <div class="progress-head">
                    <strong class="percent tpi-num">{{ progressPercentLabel() }}%</strong>
                    <span class="amounts tpi-num">
                      <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
                      {{
                        'marketplace.goals.student.card.compactProgress'
                          | t
                            : { confirmed: coins(g.confirmedAmount), target: coins(g.targetAmount) }
                      }}
                    </span>
                  </div>
                  <generic-progress
                    tone="primary"
                    [value]="progressBarValue()"
                    [max]="100"
                    [label]="'marketplace.goals.student.progressLabel' | t"
                    [valueText]="progressValueText()"
                  />
                  <p class="remaining">{{ remainingLine() }}</p>
                  <generic-data-list [items]="facts()" [columns]="2" />
                </div>
              </generic-card>

              <generic-card class="people-card" padding="md">
                <app-goal-contributors
                  [count]="g.contributorsCount"
                  [mine]="g.myContribution"
                  [contributors]="contributors()"
                />
              </generic-card>
            </div>

            <div class="side-col">
              <generic-card class="clock-card" padding="md" customTopAccentColor="var(--sem)" stack>
                <app-auction-time
                  variant="clock"
                  [showStage]="true"
                  [auction]="clock()"
                  [now]="now()"
                  endedKey="marketplace.goals.student.card.ended"
                  elapsedKey="marketplace.goals.student.card.elapsedAria"
                >
                  <p class="span">{{ closesLine() }}</p>
                </app-auction-time>
              </generic-card>

              <generic-card class="contribute-card" padding="md">
                <section class="contribute" aria-labelledby="goal-contribute-title">
                  <h3 id="goal-contribute-title" class="eyebrow">
                    {{ 'marketplace.goals.student.contribute.title' | t }}
                  </h3>
                  @if (g.status === 'OPEN') {
                    <dl class="tiles">
                      <div class="tile">
                        <dt>{{ 'marketplace.goals.student.contribute.missingTile' | t }}</dt>
                        <dd class="tpi-num">
                          <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
                          {{ coins(missing()) }}
                        </dd>
                      </div>
                      <div class="tile">
                        <dt>{{ 'marketplace.goals.student.contribute.balanceTile' | t }}</dt>
                        <dd class="tpi-num">
                          <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
                          {{ balanceText() }}
                        </dd>
                      </div>
                    </dl>
                  }
                  <!-- Keep the form mounted while hidden so a dismissed error restores its draft. -->
                  @if (contributionState(); as state) {
                    <app-goal-contribution-status
                      [state]="state"
                      (retry)="retryContribution()"
                      (refresh)="goalResource.reload()"
                      (dismiss)="dismissContribution()"
                    />
                  }
                  @if (g.status === 'OPEN') {
                    <app-goal-contribution-form
                      [goal]="g"
                      [busy]="submission.busy()"
                      [available]="available()"
                      [hidden]="!!contributionState()"
                      (contributeRequested)="askConfirmation($event)"
                    />
                  } @else {
                    <p class="note">{{ 'marketplace.goals.student.contribute.closedNote' | t }}</p>
                  }
                </section>
              </generic-card>
            </div>
          </div>
        }
      </div>
    </app-page>

    @if (goal(); as g) {
      @if (pendingAmount(); as amount) {
        <app-goal-contribution-confirm
          [(open)]="confirmOpen"
          [goal]="g"
          [amount]="amount"
          [busy]="submission.busy()"
          (confirmed)="onContributionConfirmed($event)"
        />
      }
    }
  `,
  styleUrl: './goal-detail-student-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalDetailStudentPageComponent {
  private readonly goalsService = inject(CourseGoalsStudentService);
  private readonly context = inject(CourseMarketContextService);
  private readonly header = inject(MarketHeaderDataService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  readonly submission = inject(GoalContributionSubmissionService);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly marketLink = injectStudentMarketLink();
  private readonly cdr = inject(ChangeDetectorRef);

  readonly courseId = input.required<string>();
  readonly goalId = input.required<string>();

  readonly courseName = this.context.courseName(() => this.courseId());
  readonly showInventory = this.context.canSeeOwnInventory;

  /** Goals use positive integer ids; non-numeric params show not-found without calling the API. */
  readonly isValidGoalId = computed(() => /^[1-9]\d*$/.test(this.goalId().trim()));

  readonly goalResource = this.goalsService.get(
    () => this.courseId(),
    () => (this.isValidGoalId() ? this.goalId() : undefined),
  );

  /**
   * Who contributed and how much (DEC-048). It asks again whenever the goal's figures change, so
   * a contribution confirmed while the page is open shows up in the list too.
   */
  private readonly contributorsResource = this.goalsService.contributorsSummary(
    () => this.courseId(),
    () => (this.goal() ? this.goalId() : undefined),
    () => {
      const g = this.goal();
      return g ? `${g.contributorsCount}|${g.confirmedAmount}` : '';
    },
  );

  /** The list of contributors; `null` while it loads or when it failed (the page shows less). */
  readonly contributors = computed(() =>
    this.contributorsResource.error()
      ? null
      : (this.contributorsResource.value()?.contributors ?? null),
  );

  /** Coins the header shows as available; `undefined` while loading or when the account failed. */
  readonly available = computed(() => this.header.walletOf(this.courseId())?.available);

  /**
   * The last goal that loaded without error. While a contribution is followed the goal reloads
   * every few seconds: a failed reload keeps showing this one instead of replacing the page by
   * an error, which would hide the state of the contribution in flight. Another goal starts clean.
   */
  private readonly lastGoal = linkedSignal<readonly unknown[], GoalStudentView | undefined>({
    source: () => [this.courseId(), this.goalId()],
    computation: () => undefined,
  });

  readonly goal = computed<GoalStudentView | undefined>(() =>
    this.goalResource.error() ? this.lastGoal() : this.goalResource.value(),
  );

  protected readonly pageTitle = computed(() => {
    this.i18n.lang();
    return this.goal()?.title ?? this.i18n.t(`${STUDENT}.title`);
  });

  readonly notFound = computed(() => {
    if (!this.isValidGoalId()) return true;
    const err = this.goalResource.error();
    if (err) {
      return extractMarketSlug(err) === GOAL_ERROR_SLUGS.NOT_FOUND || httpStatusOf(err) === 404;
    }
    return !this.goalResource.isLoading() && this.goalResource.hasValue() && !this.goal();
  });

  /** A reload failed while a goal is on screen: the figures shown may be out of date. */
  readonly reloadFailed = computed(
    () => !!this.goalResource.error() && !!this.goal() && !this.notFound(),
  );

  readonly errorMessage = computed(() => {
    const err = this.goalResource.error();
    // With a goal on screen a failed reload is not worth replacing the page for.
    if (!err || this.goal()) return undefined;
    this.i18n.lang();
    return marketErrorMessage(this.i18n, err, this.i18n.t(`${STUDENT}.loadFailed`));
  });

  readonly statusTone = computed(() => {
    const status = this.goal()?.status;
    return status ? GOAL_STATUS_TONE[status] : 'neutral';
  });

  readonly outcome = computed(() => {
    const g = this.goal();
    return g ? goalOutcomeText(g) : null;
  });

  /** Amount the student asked to contribute, kept while the confirmation is shown. */
  readonly pendingAmount = signal<number | null>(null);
  readonly confirmOpen = signal(false);

  /** Status of the last contribution, only for the goal on screen. */
  readonly contributionState = computed(() => {
    const state = this.submission.state();
    return state && state.goalId === this.goal()?.goalId ? state : null;
  });

  private readonly contributionForm = viewChild(GoalContributionFormComponent);
  private readonly contributionStatus = viewChild(GoalContributionStatusComponent, {
    read: ElementRef,
  });

  private readonly contributionTarget: ContributionTarget = {
    reload: () => this.goalResource.reload(),
    isLoading: () => this.goalResource.isLoading(),
  };

  private readonly pollIntervalMs = computed(() => goalDetailPollInterval(this.goal()?.status));

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    this.destroyRef.onDestroy(() => clearInterval(timer));

    effect(() => {
      if (this.goalResource.error() || !this.goalResource.hasValue()) return;
      const loaded = this.goalResource.value();
      if (loaded) this.lastGoal.set(loaded);
    });

    // Reload OPEN goals every 5000 ms (DEFAULT_POLL_MS) so any viewer sees the goal advance to
    // settlement, and reload SETTLING/FORFEITING goals every 2000 ms until reaching terminal status
    // (FUNDED / FAILED / CANCELLED). Stops polling when terminal or destroyed.
    effect(onCleanup => {
      const intervalMs = this.pollIntervalMs();
      if (!intervalMs) return;

      const stop = pollEvery(
        () => {
          this.goalResource.reload();
        },
        {
          intervalMs,
          isBusy: () => this.goalResource.isLoading() || goalIsTerminal(this.goal()?.status),
          injector: this.injector,
        },
      );
      onCleanup(stop);
    });

    // When a goal the user is viewing reaches a terminal state, trigger an immediate balance refresh
    // instead of waiting up to 15 s for the silent header poll (audit 2026-11-18).
    let previousGoalStatus: GoalStatus | undefined;
    let lastSettledGoalId: string | number | null = null;
    let lastTrackedGoalId: string | number | null = null;
    effect(() => {
      const current = this.goal();
      const currentId = this.goalId();
      const currentStatus = current?.status;
      if (lastTrackedGoalId !== currentId) {
        lastTrackedGoalId = currentId;
        previousGoalStatus = currentStatus;
        return;
      }
      if (
        current &&
        currentStatus &&
        goalIsTerminal(currentStatus) &&
        previousGoalStatus &&
        !goalIsTerminal(previousGoalStatus) &&
        lastSettledGoalId !== currentId
      ) {
        lastSettledGoalId = currentId;
        untracked(() => this.header.reloadAccount());
      }
      previousGoalStatus = currentStatus;
    });

    // Every freshly loaded goal tells whether Accounting confirmed or rejected the hold.
    effect(() => this.submission.observe(this.goal()));
    // Another goal in the same page instance starts without the previous result.
    effect(() => {
      this.goalId();
      untracked(() => this.submission.reset());
    });
  }

  /** Every contribution goes through the mandatory confirmation first (D7, CA1). */
  askConfirmation(amount: number): void {
    if (this.submission.busy()) return;
    this.pendingAmount.set(amount);
    this.confirmOpen.set(true);
  }

  /** The student accepted the confirmation: send it with a new idempotency key (CA2). */
  onContributionConfirmed(amount: number): void {
    const goal = this.goal();
    if (!goal || this.submission.busy()) return;
    this.submission.submit(this.courseId(), goal, amount, this.contributionTarget);
    // Flush synchronously so the form and confirm buttons disable on the first click under zoneless CD.
    this.cdr.detectChanges();
    // The form that had the focus is gone: the status that replaced it takes it.
    afterNextRender(
      () => (this.contributionStatus()?.nativeElement as HTMLElement | undefined)?.focus(),
      { injector: this.injector },
    );
  }

  /** Closes the status: the form comes back in its place and its amount field takes the focus. */
  dismissContribution(): void {
    const phase = this.submission.state()?.phase;
    this.submission.reset();
    if (phase !== 'failed' && phase !== 'rejected') this.contributionForm()?.clearAmount();
    afterNextRender(() => this.contributionForm()?.focusAmount(), { injector: this.injector });
  }

  /** Sends the failed attempt again with its idempotency key: it is never charged twice. */
  retryContribution(): void {
    const goal = this.goal();
    if (goal) this.submission.retry(goal, this.contributionTarget);
  }

  /** A coin amount grouped by thousands in the active language ("10.000"). */
  coins(amount: number): string {
    return formatCoinAmount(this.i18n, amount);
  }

  protected readonly progressPercentLabel = computed(() => {
    const g = this.goal();
    return g ? goalProgressPercentLabel(g.confirmedAmount, g.targetAmount, g.progressPercent) : '0';
  });

  protected readonly progressBarValue = computed(() => {
    const g = this.goal();
    return g ? goalProgressBarValue(g.confirmedAmount, g.targetAmount, g.progressPercent) : 0;
  });

  readonly progressValueText = computed(() => {
    this.i18n.lang();
    const g = this.goal();
    if (!g) return '';
    return this.i18n.t(`${STUDENT}.progressValue`, {
      confirmed: this.coins(g.confirmedAmount),
      target: this.coins(g.targetAmount),
      percent: this.progressPercentLabel(),
    });
  });

  protected readonly benefit = computed(() => {
    const g = this.goal();
    return g ? resolveGoalBenefit(this.i18n, g) : null;
  });

  protected readonly listLink = computed(() => this.marketLink(this.courseId(), 'goals'));

  /** The single clock of the page: the countdown ticks from it, once a second. */
  protected readonly now = signal(Date.now());
  protected readonly clock = computed(() => {
    const g = this.goal();
    return g ? goalClock(g) : {};
  });
  /** How far along the time of the goal is; it tints the cards and the clock. */
  protected readonly stage = computed(() => auctionStage(this.clock(), this.now()).stage);

  /** Coins the goal still lacks. */
  protected readonly missing = computed(() => {
    const g = this.goal();
    return g ? Math.max(0, g.targetAmount - g.confirmedAmount) : 0;
  });

  /** The balance of the student, or a dash while the header has not loaded it. */
  protected readonly balanceText = computed(() => {
    const available = this.available();
    return available == null ? '—' : this.coins(Math.floor(available));
  });

  /** "Faltan 750 monedas para desbloquearla · 5 aportantes". */
  protected readonly remainingLine = computed(() => {
    this.i18n.lang();
    const g = this.goal();
    if (!g) return '';
    const people = this.i18n.t(
      `${STUDENT}.${g.contributorsCount === 1 ? 'contributorsOne' : 'contributors'}`,
      { count: g.contributorsCount },
    );
    const missing = this.missing();
    if (missing === 0) return people;
    return `${this.i18n.t(`${STUDENT}.detail.missingToUnlock`, { amount: this.coins(missing) })} · ${people}`;
  });

  /** "Cierra el …", or "Cerró el …" once it is no longer open. */
  protected readonly closesLine = computed(() => {
    this.i18n.lang();
    const g = this.goal();
    if (!g) return '';
    const date = formatGoalDate(g.closesAt, this.format);
    if (g.status !== 'OPEN') {
      // A goal cancelled or funded before its date never closed on that day. A cancelled goal
      // never says "closed on": the API sends no cancellation date, and a settling goal can be
      // cancelled after its scheduled date.
      const left = goalRemainingMs(g);
      const early = left !== undefined && left > 0;
      if (g.status === 'CANCELLED') {
        return this.i18n.t(early ? `${STUDENT}.cancelledEarly` : `${STUDENT}.cancelled`);
      }
      if (early) {
        return this.i18n.t(`${STUDENT}.endedEarly`);
      }
      return this.i18n.t(`${STUDENT}.closedAt`, { date });
    }
    // The time left is the clock card's: this line only says the date.
    return this.i18n.t(`${STUDENT}.closesAt`, { date });
  });

  /** What the goal gives and asks, in plain language, in the order a student needs it. */
  protected readonly facts = computed((): GenericDataItem[] => {
    this.i18n.lang();
    const g = this.goal();
    if (!g) return [];
    const key = `${STUDENT}.detail.facts`;
    const coins = (amount: number): string =>
      this.i18n.t(`${key}.coins`, { amount: this.coins(amount) });
    let contribution: string;
    if (g.contributionMode === 'FIXED') {
      contribution = this.i18n.t(`${key}.contributionFixed`, {
        amount: this.coins(g.fixedAmount ?? 0),
      });
    } else {
      contribution = g.minContribution
        ? this.i18n.t(`${key}.contributionFrom`, { amount: this.coins(g.minContribution) })
        : this.i18n.t(`${key}.contributionFree`);
      if (g.maxPerStudent) {
        contribution += ` · ${this.i18n.t(`${key}.contributionMax`, { amount: this.coins(g.maxPerStudent) })}`;
      }
    }
    const reward = g.benefitType === 'ITEM' ? g.rewardItem?.customName : g.externalBenefit?.title;
    return [
      {
        label: this.i18n.t(`${key}.benefit`),
        value: this.i18n.t(`${key}.benefitValue.${g.benefitType}`),
      },
      ...(reward ? [{ label: this.i18n.t(`${key}.reward`), value: reward }] : []),
      { label: this.i18n.t(`${key}.target`), value: coins(g.targetAmount) },
      { label: this.i18n.t(`${key}.contribution`), value: contribution },
      { label: this.i18n.t(`${key}.closes`), value: formatGoalDate(g.closesAt, this.format) },
      {
        label: this.i18n.t(`${key}.onFailure`),
        value: this.i18n.t(`${key}.onFailure${g.onFailure === 'FORFEIT' ? 'Forfeit' : 'Refund'}`),
      },
    ];
  });
}
