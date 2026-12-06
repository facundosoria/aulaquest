import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericItemIcon,
  GenericConfirmModal,
  GenericProgress,
  GenericSkeleton,
  GenericTitle,
  ItemKind,
} from '@2026-p4-fe/ui';

import { overlayTrigger } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { GoalProfessorView } from '../../data-access/course-goals-manage.models';
import { CourseGoalsManageService } from '../../data-access/course-goals-manage.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { GOAL_STATUS_TONE } from '../../data-access/goal-manage-display';
import { goalRemainingMs } from '../../data-access/goal-deadline';
import { goalRemainingTimeText } from '../../data-access/goal-remaining-time';
import { isMarketForbidden, marketErrorMessage } from '../../data-access/market-api-error';
import { ItemIcon, itemIconOf } from '../../data-access/item-icon';
import { parseMarketDateTime } from '../../data-access/offer-publication';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { GoalContributorsTableComponent } from '../../ui/goal-contributors-table/goal-contributors-table.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';

import { resolveGoalBenefit } from '../../data-access/market-benefit';
import { MarketBenefitComponent } from '../../ui/market-benefit/market-benefit.component';
import { injectManageMarketLink } from '../../data-access/manage-market-link';

/** How often the time left is refreshed, the same as the goals list. */
const CLOCK_TICK_MS = 30_000;

/**
 * Container page for professor collective goal detail view (US-9480, Taiga #9545).
 */
@Component({
  selector: 'app-goal-detail-manage-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericItemIcon,
    GenericConfirmModal,
    GenericProgress,
    GenericSkeleton,
    GenericTitle,
    BackLinkComponent,
    CourseClosedNoticeComponent,
    GoalContributorsTableComponent,
    ManageForbiddenStateComponent,
    MarketBenefitComponent,
    RouterLink,
    TPipe,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="detail-page" [class.is-embedded]="embedded()">
        <div class="head-block">
          <header class="page-head">
            <div class="head-text">
              <!-- In the side panel the panel's own close button leads back to the list. -->
              @if (!embedded()) {
                <app-back-link
                  [to]="link(courseId(), 'goals')"
                  [label]="'marketplace.professor.goals.backToSection' | t"
                />
              }
              <generic-title #pageHeading [level]="embedded() ? 2 : 1">
                {{ goal()?.title ?? ('marketplace.goals.manage.detail.titleFallback' | t) }}
              </generic-title>
              @if (!embedded()) {
                <p class="subtitle">{{ courseName() ?? '' }}</p>
              }
            </div>
            <div class="head-tools">
              @if (!readOnly() && goal(); as g) {
                @if (g.status === 'DRAFT') {
                  <generic-button
                    variant="primary"
                    [disabled]="actionInFlight()"
                    (click)="openPublishModal()"
                  >
                    {{
                      (isRunning('publish')
                        ? 'marketplace.goals.manage.actions.publishing'
                        : 'marketplace.goals.manage.actions.publish'
                      ) | t
                    }}
                  </generic-button>
                  <a genericButton variant="secondary" [routerLink]="editLink()">
                    {{ 'marketplace.goals.manage.actions.edit' | t }}
                  </a>
                  <generic-button
                    variant="danger"
                    [disabled]="actionInFlight()"
                    (click)="openDiscardModal()"
                  >
                    {{
                      (isRunning('discard')
                        ? 'marketplace.goals.manage.actions.discarding'
                        : 'marketplace.goals.manage.actions.discard'
                      ) | t
                    }}
                  </generic-button>
                } @else if (g.status === 'OPEN') {
                  <a genericButton variant="secondary" [routerLink]="editLink()">
                    {{ 'marketplace.goals.manage.actions.edit' | t }}
                  </a>
                  <generic-button
                    variant="danger"
                    [disabled]="actionInFlight()"
                    (click)="openCancelModal()"
                  >
                    {{
                      (isRunning('cancel')
                        ? 'marketplace.goals.manage.actions.cancelling'
                        : 'marketplace.goals.manage.actions.cancel'
                      ) | t
                    }}
                  </generic-button>
                }
              }
            </div>
          </header>
        </div>

        @if (courseClosed()) {
          <app-course-closed-notice audience="professor" />
        } @else if (contextFailed()) {
          <!-- Without the course the page cannot tell what the user may do, so it offers no action. -->
          <generic-callout
            class="course-failed"
            tone="danger"
            [title]="'marketplace.manage.cohortFailedTitle' | t"
          >
            <p>{{ 'marketplace.goals.manage.cohortFailedEdit' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        }

        @if (goalResource.isLoading() && !goalResource.hasValue()) {
          <div class="loading" aria-busy="true">
            <generic-skeleton variant="card" />
            <generic-skeleton variant="text" [lines]="6" />
            <p class="tpi-sr-only" role="status">
              {{ 'marketplace.goals.manage.loadingDetail' | t }}
            </p>
          </div>
        } @else if (errorMessage(); as message) {
          <generic-callout
            tone="danger"
            [title]="'marketplace.goals.manage.detail.loadFailedTitle' | t"
          >
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="reloadAll()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (!goal()) {
          <generic-empty-state
            [title]="'marketplace.goals.manage.notFoundTitle' | t"
            [description]="'marketplace.goals.manage.notFoundDescription' | t"
          />
        } @else if (goal(); as g) {
          <generic-card class="summary-card">
            <div class="summary-content">
              <div class="badges-row">
                <generic-badge [tone]="statusTone(g.status)">
                  {{ 'marketplace.goals.manage.status.' + g.status | t }}
                </generic-badge>
                <generic-badge appearance="outline" tone="neutral">
                  {{ 'marketplace.goals.manage.benefitType.' + g.benefitType | t }}
                </generic-badge>
                <generic-badge appearance="outline" tone="neutral">
                  {{
                    'marketplace.goals.manage.goalDetails.mode' +
                      (g.contributionMode === 'FREE' ? 'Free' : 'Fixed') | t
                  }}
                </generic-badge>
                <generic-badge appearance="outline" tone="neutral">
                  {{ 'marketplace.goals.manage.goalDetails.onFailure.' + g.onFailure | t }}
                </generic-badge>
              </div>

              @if (g.description) {
                <p class="description">{{ g.description }}</p>
              }

              <div class="benefit-box">
                <h2 class="section-title">{{ 'marketplace.goals.manage.benefit' | t }}</h2>
                @if (benefit(); as b) {
                  <app-market-benefit [benefit]="b" layout="detail" [use3d]="true" />
                  @if (g.rewardItem?.configuration?.charges; as charges) {
                    <span class="reward-meta tpi-sr-only">
                      {{
                        (charges === 1
                          ? 'marketplace.goals.manage.units.chargesCountOne'
                          : 'marketplace.goals.manage.units.chargesCount'
                        ) | t: { count: charges }
                      }}
                    </span>
                  }
                }
              </div>

              @if (g.status === 'FUNDED' && g.benefitType === 'EXTERNAL' && g.externalBenefit) {
                <generic-callout
                  tone="info"
                  [title]="'marketplace.goals.manage.detail.fundedExternalTitle' | t"
                >
                  <p>
                    {{
                      'marketplace.goals.manage.detail.fundedExternalDesc'
                        | t: { title: g.externalBenefit.title }
                    }}
                  </p>
                </generic-callout>
              }

              <div class="financials-box">
                <div class="progress-header">
                  <div class="amounts">
                    <span class="confirmed">
                      <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
                      <strong>{{ coins(g.confirmedAmount) }}</strong>
                      <span class="target">/ {{ coins(g.targetAmount) }}</span>
                    </span>
                    @if (g.committedAmount > 0) {
                      <span class="committed">
                        ({{ coins(g.committedAmount) }}
                        {{ 'marketplace.goals.manage.goalDetails.committed' | t }})
                      </span>
                    }
                  </div>
                  <span class="percent">{{ progressPercent() }}%</span>
                </div>

                <generic-progress
                  [value]="progressPercent()"
                  [max]="100"
                  [label]="'marketplace.goals.progress.label' | t"
                  [valueText]="progressPercent() + '%'"
                />

                <div class="financial-meta">
                  <span>
                    {{
                      (g.contributorsCount === 1
                        ? 'marketplace.goals.manage.contributorsCountOne'
                        : 'marketplace.goals.manage.contributorsCount'
                      ) | t: { count: g.contributorsCount }
                    }}
                  </span>
                  @if (g.contributionMode === 'FREE') {
                    @if (g.minContribution) {
                      <span>
                        {{
                          'marketplace.goals.manage.goalDetails.minContribution'
                            | t: { amount: coins(g.minContribution) }
                        }}
                      </span>
                    }
                    @if (g.maxPerStudent) {
                      <span>
                        {{
                          'marketplace.goals.manage.goalDetails.maxPerStudent'
                            | t: { amount: coins(g.maxPerStudent) }
                        }}
                      </span>
                    }
                  } @else if (g.fixedAmount) {
                    <span>
                      {{
                        'marketplace.goals.manage.goalDetails.fixedAmount'
                          | t: { amount: coins(g.fixedAmount) }
                      }}
                    </span>
                  }
                </div>
              </div>

              <div class="deadline-row">
                <span class="closes-at">
                  {{ closingLabel() }}
                </span>
                @if (remainingLabel(); as remaining) {
                  <span class="remaining-time">{{ remaining }}</span>
                }
              </div>
            </div>
          </generic-card>

          <!-- Contributors and Non-contributors tabs & table -->
          @if (contributorsResource.isLoading() && !contributorsResource.hasValue()) {
            <div class="contributors-loading" aria-busy="true">
              <generic-skeleton variant="card" />
              <p class="tpi-sr-only" role="status">
                {{ 'marketplace.goals.manage.detail.loadingContributors' | t }}
              </p>
            </div>
          } @else if (contributorsForbidden()) {
            <generic-callout
              tone="info"
              [title]="'marketplace.goals.manage.detail.contributorsForbiddenTitle' | t"
            >
              <p>{{ 'marketplace.goals.manage.detail.contributorsForbiddenDesc' | t }}</p>
            </generic-callout>
          } @else if (contributorsError(); as cErr) {
            <generic-callout
              tone="danger"
              [title]="'marketplace.goals.manage.detail.contributorsErrorTitle' | t"
            >
              <p>{{ cErr }}</p>
              <generic-button variant="ghost" size="sm" (click)="contributorsResource.reload()">
                {{ 'marketplace.manage.retry' | t }}
              </generic-button>
            </generic-callout>
          } @else {
            <app-goal-contributors-table
              [contributionMode]="g.contributionMode"
              [contributors]="contributors()"
              [nonContributors]="nonContributors()"
              [nonContributorsAvailable]="nonContributorsAvailable()"
            />
          }
        }
      </section>

      <generic-confirm-modal
        [(open)]="publishModalOpen"
        [title]="'marketplace.goals.manage.modals.publishTitle' | t"
        [message]="'marketplace.goals.manage.modals.publishBody' | t"
        [confirmLabel]="'marketplace.goals.manage.modals.publishConfirm' | t"
        [cancelLabel]="'marketplace.goals.manage.modals.publishKeep' | t"
        (confirmed)="onPublishDraft()"
        (cancelled)="dismissDialog()"
      />

      <!-- Cancel Confirmation Modal -->
      <generic-confirm-modal
        destructive
        [(open)]="cancelModalOpen"
        [title]="'marketplace.goals.manage.modals.cancelTitle' | t"
        [message]="'marketplace.goals.manage.modals.cancelBody' | t"
        [confirmLabel]="'marketplace.goals.manage.modals.cancelConfirm' | t"
        [cancelLabel]="'marketplace.goals.manage.modals.keepGoal' | t"
        (confirmed)="confirmCancel()"
        (cancelled)="dismissDialog()"
      />

      <!-- Discard Confirmation Modal -->
      <generic-confirm-modal
        destructive
        [(open)]="discardModalOpen"
        [title]="'marketplace.goals.manage.modals.discardTitle' | t"
        [message]="'marketplace.goals.manage.modals.discardBody' | t"
        [confirmLabel]="'marketplace.goals.manage.modals.discardConfirm' | t"
        [cancelLabel]="'marketplace.goals.manage.modals.keepDraft' | t"
        (confirmed)="confirmDiscard()"
        (cancelled)="dismissDialog()"
      />
    }
  `,
  styleUrl: './goal-detail-manage-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalDetailManagePageComponent {
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  /** The control that opened the current dialog, to return focus to it if the action fails. */
  private opener: HTMLElement | null = null;
  /** The responses of a mutation may arrive after the user left the page: no focus work then. */
  private destroyed = false;
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly heading = viewChild<unknown, ElementRef<HTMLElement>>('pageHeading', {
    read: ElementRef,
  });
  private readonly goalsService = inject(CourseGoalsManageService);
  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);
  private readonly context = inject(CourseMarketContextService);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  readonly goalId = input.required<string>();
  /** Rendered inside the section's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section to return to after the goal is discarded (`goals`, or empty for catalog). */
  readonly returnTo = input<string | undefined>(undefined);

  /** Where leaving the detail lands: the panel's section, or the goals list. */
  protected returnTarget(): (string | number)[] {
    const section = this.returnTo();
    if (section !== undefined) {
      return section ? this.link(this.courseId(), section) : this.link(this.courseId());
    }
    return this.link(this.courseId(), 'goals');
  }

  readonly numericGoalId = computed(() => Number(this.goalId()));

  coins(amount: number): string {
    return formatCoinAmount(this.i18n, amount);
  }

  readonly courseClosed = this.context.courseClosed(() => this.courseId());
  private readonly canMutate = this.context.canMutate(() => this.courseId());
  readonly readOnly = computed(() => !this.canMutate());
  /** The lookup of the course failed: Publish, Edit, Cancel and Discard are missing for that reason. */
  readonly contextFailed = this.context.courseFailed(() => this.courseId());

  retryContext(): void {
    this.context.retryCourse(this.courseId());
  }
  readonly courseName = this.context.courseName(() => this.courseId());

  readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  readonly goalResource = this.goalsService.get(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => this.numericGoalId(),
  );

  readonly goal = computed<GoalProfessorView | undefined>(() => {
    if (this.goalResource.error()) return undefined;
    return this.goalResource.value();
  });

  /**
   * The contributor list is per-student data: Market answers it with
   * `market.goal-contributors.read` (PROFESSOR and ADMIN), which the GESTOR pack does not hold, so
   * it is not asked for without it.
   */
  readonly canReadContributors = computed(() => this.permissions.can('readGoalContributors'));

  readonly contributorsResource = this.goalsService.getContributors(
    () => (this.canEdit() && this.canReadContributors() ? this.courseId() : undefined),
    () => this.numericGoalId(),
  );

  /** A resource in error state throws on `value()`, so it is only read without one. */
  private readonly contributorsData = computed(() =>
    this.contributorsResource.error() ? undefined : this.contributorsResource.value(),
  );
  readonly contributors = computed(() => this.contributorsData()?.contributors ?? []);
  readonly nonContributors = computed(() => this.contributorsData()?.nonContributors ?? []);
  readonly nonContributorsAvailable = computed(
    () => this.contributorsData()?.nonContributorsAvailable ?? true,
  );

  /**
   * The goal itself may be readable while its contributor list is not (403 only on
   * the contributors query): that is shown in place of the table, not as a page-wide
   * forbidden state, and retrying would not change the answer.
   */
  readonly contributorsForbidden = computed(
    () => !this.canReadContributors() || isMarketForbidden(this.contributorsResource.error()),
  );

  readonly forbidden = computed(
    () => !this.canEdit() || isMarketForbidden(this.goalResource.error()),
  );

  readonly errorMessage = computed(() => {
    const err = this.goalResource.error();
    if (!err || isMarketForbidden(err)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error'));
  });

  readonly contributorsError = computed(() => {
    const err = this.contributorsResource.error();
    if (!err || isMarketForbidden(err)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      err,
      this.i18n.t('marketplace.goals.manage.detail.contributorsErrorDesc'),
    );
  });

  /** The backend's percentage (rounded down), so the student sees the same number. */
  readonly progressPercent = computed(() => {
    const g = this.goal();
    if (!g || g.targetAmount <= 0) return 0;
    return Math.min(100, g.progressPercent);
  });

  readonly formattedDeadline = computed(() => {
    this.i18n.lang();
    const closesAt = this.goal()?.closesAt;
    if (!closesAt) return '';
    // tpi-market sends a LocalDateTime in UTC: read without offset it would shift by the browser's.
    const date = parseMarketDateTime(closesAt);
    return date ? this.format.dateTime(date) : closesAt;
  });

  /**
   * Clock the time left is measured against, like the goal card in the list: the server's
   * `remainingSeconds` is computed once and goes stale on screen.
   */
  readonly now = signal(new Date());

  /**
   * "Closes on" while the goal is not over. Once it is, the date only reads "Closed on" if it
   * already passed: a goal funded before it never closed on that day, and a cancelled goal never
   * reads "Closed on" at all (the API sends no cancellation date).
   */
  readonly closingLabel = computed(() => {
    this.i18n.lang();
    const g = this.goal();
    if (!g) return '';
    const date = this.formattedDeadline();
    if (g.status === 'OPEN' || g.status === 'DRAFT') {
      return this.i18n.t('marketplace.goals.manage.closesAt', { date });
    }
    const left = goalRemainingMs(g, this.now());
    const early = left !== undefined && left > 0;
    if (g.status === 'CANCELLED') {
      return this.i18n.t(
        early ? 'marketplace.goals.manage.cancelledEarly' : 'marketplace.goals.manage.cancelled',
      );
    }
    if (early) {
      return this.i18n.t('marketplace.goals.manage.endedEarly');
    }
    return this.i18n.t('marketplace.goals.manage.closedAt', { date });
  });

  /** Time left of an OPEN goal, with the same wording as its card in the list. */
  readonly remainingLabel = computed(() => {
    this.i18n.lang();
    const g = this.goal();
    const remaining = g ? goalRemainingTimeText(g, this.now()) : null;
    return remaining ? this.i18n.t(remaining.key, remaining.params) : null;
  });

  readonly publishModalOpen = signal(false);
  readonly cancelModalOpen = signal(false);
  readonly discardModalOpen = signal(false);
  readonly actionInFlight = signal(false);
  /** Which action `actionInFlight` is running: the button of that action shows the busy text. */
  private readonly actionKind = signal<'publish' | 'discard' | 'cancel'>('publish');

  /**
   * @param kind the action to look for
   * @returns whether that action is the one running
   */
  isRunning(kind: 'publish' | 'discard' | 'cancel'): boolean {
    return this.actionInFlight() && this.actionKind() === kind;
  }

  constructor() {
    const clock = setInterval(() => this.now.set(new Date()), CLOCK_TICK_MS);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(clock);
      this.destroyed = true;
    });
  }

  statusTone(status: string): 'primary' | 'secondary' | 'success' | 'danger' | 'gold' | 'neutral' {
    return GOAL_STATUS_TONE[status as keyof typeof GOAL_STATUS_TONE] ?? 'neutral';
  }

  protected readonly benefit = computed(() => {
    const g = this.goal();
    return g ? resolveGoalBenefit(this.i18n, g) : null;
  });

  rewardItemKind(itemType?: string): ItemKind {
    if (itemType === 'SHIELD') return 'shield';
    if (itemType === 'BOOST_XP') return 'xp-boost';
    if (itemType === 'BOOST_COINS') return 'coins-boost';
    return 'trophy';
  }

  /** The icon copied from the source offer when the goal was created. */
  readonly rewardItemIcon = computed<ItemIcon>(() => {
    const item = this.goal()?.rewardItem;
    return itemIconOf(item?.itemType, item, item?.configuration);
  });

  /** The goal form; Editar navigates, so it is a link styled as a button. */
  readonly editLink = computed(() => this.link(this.courseId(), 'goals', this.goalId(), 'edit'));

  reloadAll(): void {
    this.goalResource.reload();
    this.contributorsResource.reload();
  }

  /** The dialog was dismissed (button or Esc): nothing was sent, focus goes back to the trigger. */
  dismissDialog(): void {
    this.restoreFocus();
  }

  openPublishModal(): void {
    if (this.readOnly() || this.actionInFlight()) return;
    this.opener = overlayTrigger(this.document);
    this.publishModalOpen.set(true);
  }

  openCancelModal(): void {
    if (this.readOnly() || this.actionInFlight()) return;
    this.opener = overlayTrigger(this.document);
    this.cancelModalOpen.set(true);
  }

  openDiscardModal(): void {
    if (this.readOnly() || this.actionInFlight()) return;
    this.opener = overlayTrigger(this.document);
    this.discardModalOpen.set(true);
  }

  /**
   * The kit removes the focused dialog on confirm and the trigger is disabled while the request
   * runs, so focus would sit on <body> until the response. Focus moves to a stable page target
   * right away and stays there when the request succeeds.
   */
  private focusStableTarget(): void {
    if (this.destroyed) return;
    afterNextRender(
      () => {
        if (!this.destroyed) this.focusHeading();
      },
      { injector: this.injector },
    );
  }

  /** Focuses the title's heading itself, so a screen reader announces it and not the whole header. */
  private focusHeading(): void {
    const title = this.heading()?.nativeElement.querySelector<HTMLElement>('[role="heading"]');
    if (!title) return;
    title.tabIndex = -1;
    title.focus();
  }

  /**
   * Returns focus to the recorded trigger when it is still there and enabled (the dialog was
   * dismissed or the request failed; it re-enables once the in-flight state clears), otherwise to
   * the stable page target.
   */
  private restoreFocus(): void {
    const opener = this.opener;
    this.opener = null;
    if (this.destroyed) return;
    afterNextRender(
      () => {
        if (this.destroyed) return;
        if (opener?.isConnected && !opener.matches(':disabled')) opener.focus();
        else this.focusHeading();
      },
      { injector: this.injector },
    );
  }

  onPublishDraft(): void {
    if (this.readOnly() || this.actionInFlight()) return;
    this.actionInFlight.set(true);
    this.actionKind.set('publish');
    this.focusStableTarget();
    this.goalsService.publish(this.courseId(), this.numericGoalId()).subscribe({
      next: () => {
        this.actionInFlight.set(false);
        this.toast.success(this.i18n.t('marketplace.goals.manage.toasts.published'));
        this.reloadAll();
      },
      error: (err: unknown) => {
        this.actionInFlight.set(false);
        this.restoreFocus();
        this.toast.error(
          marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error')),
        );
      },
    });
  }

  confirmCancel(): void {
    if (this.readOnly() || this.actionInFlight()) return;
    this.actionInFlight.set(true);
    this.actionKind.set('cancel');
    this.focusStableTarget();
    this.goalsService.cancel(this.courseId(), this.numericGoalId()).subscribe({
      next: () => {
        this.actionInFlight.set(false);
        this.cancelModalOpen.set(false);
        this.toast.success(this.i18n.t('marketplace.goals.manage.toasts.cancelled'));
        this.reloadAll();
      },
      error: (err: unknown) => {
        this.actionInFlight.set(false);
        this.restoreFocus();
        this.toast.error(
          marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error')),
        );
      },
    });
  }

  confirmDiscard(): void {
    if (this.readOnly() || this.actionInFlight()) return;
    this.actionInFlight.set(true);
    this.actionKind.set('discard');
    this.focusStableTarget();
    this.goalsService.discard(this.courseId(), this.numericGoalId()).subscribe({
      next: () => {
        this.actionInFlight.set(false);
        this.discardModalOpen.set(false);
        this.toast.success(this.i18n.t('marketplace.goals.manage.toasts.discarded'));
        void this.router.navigate(this.returnTarget());
      },
      error: (err: unknown) => {
        this.actionInFlight.set(false);
        this.restoreFocus();
        this.toast.error(
          marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error')),
        );
      },
    });
  }
}
