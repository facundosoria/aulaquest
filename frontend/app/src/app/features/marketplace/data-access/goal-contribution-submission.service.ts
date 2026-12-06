import { DestroyRef, Injectable, Injector, computed, inject, signal } from '@angular/core';

import { Subscription } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { LoggerService } from '../../../core/logger/logger.service';
import { pollEvery } from '../../../core/utils/poll-every';
import { GoalStudentView } from './course-goals-student.models';
import { CourseGoalsStudentService } from './course-goals-student.service';
import { MarketHeaderDataService } from './market-header-data.service';
import {
  contributionErrorMessage,
  contributionErrorRefreshesGoal,
  contributionOutcome,
  isUncertainContributionFailure,
} from './goal-contribution-outcome';
import { purchaseFailureDetails } from './orders.errors';

/** Pause between two reloads of the goal while Accounting confirms the hold. */
export const CONTRIBUTION_POLL_INTERVAL_MS = 2000;
/** Reloads before telling the student the contribution is taking longer than usual. */
export const CONTRIBUTION_POLL_LIMIT = 15;

/** Where the student's last confirmed contribution stands. */
export type ContributionPhase =
  'sending' | 'tracking' | 'slow' | 'confirmed' | 'rejected' | 'released' | 'failed';

export interface ContributionState {
  phase: ContributionPhase;
  goalId: number;
  /** Amount the student confirmed. */
  requestedAmount: number;
  /** Real amount after the backend clamp (D13), once the `202` arrived. */
  effectiveAmount?: number;
  /** Error message of a `failed` attempt. */
  message?: string;
  /** True when a `failed` attempt may have reached the backend: it is retried with its key. */
  retryable?: boolean;
}

/** One confirmed attempt: its key is reused only to retry this same attempt. */
interface ContributionIntent {
  courseId: string;
  goalId: number;
  amount: number;
  idempotencyKey: string;
}

/** Hooks of the page that shows the goal. */
export interface ContributionTarget {
  /** Reloads the goal detail. */
  reload: () => void;
  /** Whether a reload is still running; while it is, a polling tick is skipped. */
  isLoading?: () => boolean;
}

/**
 * Sends a confirmed contribution and follows it until Accounting answers (US-9481, Taiga #9569).
 * Each confirmed attempt gets a new idempotency key, reused only when that attempt is retried
 * after a network failure; only one request is in flight at a time (CA2). Provide it in the
 * component that shows the goal: it stops polling when that component is destroyed.
 */
@Injectable()
export class GoalContributionSubmissionService {
  private readonly goals = inject(CourseGoalsStudentService);
  private readonly i18n = inject(I18nPort);
  private readonly logger = inject(LoggerService);
  private readonly header = inject(MarketHeaderDataService);
  private readonly injector = inject(Injector);

  readonly state = signal<ContributionState | null>(null);
  /** True while a request is in flight or Accounting has not answered yet. */
  readonly busy = computed(() => {
    const phase = this.state()?.phase;
    return phase === 'sending' || phase === 'tracking';
  });

  private intent: ContributionIntent | null = null;
  private request?: Subscription;
  private cancelPolling?: () => void;
  private attempts = 0;
  private target: ContributionTarget | null = null;
  /** The goal shown when the `202` arrived: an outdated view says nothing about the outcome. */
  private staleGoal: GoalStudentView | undefined;
  private expectedTotal = 0;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  /**
   * Sends a contribution the student just confirmed, with a new idempotency key.
   * @param courseId the course-cohort id
   * @param goal the goal as shown when the student confirmed
   * @param amount the confirmed amount
   * @param target hooks of the page that shows the goal
   */
  submit(
    courseId: string,
    goal: GoalStudentView,
    amount: number,
    target: ContributionTarget,
  ): void {
    if (this.busy()) return;
    this.intent = { courseId, goalId: goal.goalId, amount, idempotencyKey: crypto.randomUUID() };
    this.send(goal, target);
  }

  /**
   * Sends the failed attempt again with the same idempotency key, so a request that did reach
   * the backend is not charged twice.
   * @param goal the goal as shown now
   * @param target hooks of the page that shows the goal
   */
  retry(goal: GoalStudentView, target: ContributionTarget): void {
    if (this.busy() || this.intent?.goalId !== goal.goalId) return;
    this.send(goal, target);
  }

  /**
   * Checks a freshly loaded goal while the contribution is being tracked. When Accounting
   * settles it (confirmed, rejected or released) the header wallet is read again once, so the
   * available and reserved coins match the real account without reloading the page.
   * @param goal the goal as the page shows it now
   */
  observe(goal: GoalStudentView | undefined): void {
    const current = this.state();
    if (!goal || goal === this.staleGoal || !current) return;
    if (current.phase !== 'tracking' && current.phase !== 'slow') return;
    if (goal.goalId !== current.goalId) return;
    const outcome = contributionOutcome(this.expectedTotal, goal.myContribution);
    if (outcome === 'pending') return;
    this.stopPolling();
    this.state.set({ ...current, phase: outcome });
    this.header.reloadAccount();
  }

  /** Forgets the last result, e.g. when the student leaves the goal. */
  reset(): void {
    this.stop();
    this.intent = null;
    this.state.set(null);
  }

  private send(goal: GoalStudentView, target: ContributionTarget): void {
    const intent = this.intent;
    if (!intent) return;
    this.stop();
    this.target = target;
    this.state.set({ phase: 'sending', goalId: intent.goalId, requestedAmount: intent.amount });
    this.request = this.goals
      .contribute(intent.courseId, intent.goalId, {
        amount: intent.amount,
        idempotencyKey: intent.idempotencyKey,
      })
      .subscribe({
        next: response => {
          this.intent = null;
          this.expectedTotal = response.myTotalAmount;
          this.staleGoal = goal;
          this.state.set({
            phase: 'tracking',
            goalId: intent.goalId,
            requestedAmount: intent.amount,
            effectiveAmount: response.effectiveAmount,
          });
          this.startPolling();
        },
        error: (error: unknown) => {
          const retryable = isUncertainContributionFailure(error);
          // A warning, not an error: production only emits errors, so the backend text and ids
          // below stay out of the user's console.
          this.logger.warn('Goal contribution request failed', {
            goalId: intent.goalId,
            courseId: intent.courseId,
            idempotencyKey: intent.idempotencyKey,
            ...purchaseFailureDetails(error),
          });
          if (!retryable) this.intent = null;
          this.state.set({
            phase: 'failed',
            goalId: intent.goalId,
            requestedAmount: intent.amount,
            message: contributionErrorMessage(this.i18n, error),
            retryable,
          });
          if (contributionErrorRefreshesGoal(error)) target.reload();
        },
      });
  }

  private startPolling(): void {
    this.attempts = 0;
    this.target?.reload();
    // Paused while the tab is hidden, and a tick is skipped while the goal is still loading, so
    // only reloads that actually ran count towards the limit.
    this.cancelPolling = pollEvery(
      () => {
        if (++this.attempts >= CONTRIBUTION_POLL_LIMIT) {
          this.stopPolling();
          const current = this.state();
          if (current?.phase === 'tracking') this.state.set({ ...current, phase: 'slow' });
          return;
        }
        this.target?.reload();
      },
      {
        intervalMs: CONTRIBUTION_POLL_INTERVAL_MS,
        isBusy: () => this.target?.isLoading?.() ?? false,
        injector: this.injector,
      },
    );
  }

  private stopPolling(): void {
    this.cancelPolling?.();
    this.cancelPolling = undefined;
  }

  private stop(): void {
    this.request?.unsubscribe();
    this.request = undefined;
    this.stopPolling();
  }
}
