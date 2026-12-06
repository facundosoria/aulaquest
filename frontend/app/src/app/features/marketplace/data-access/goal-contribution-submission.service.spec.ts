import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { Subject, TimeoutError } from 'rxjs';
import { Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { LoggerService } from '../../../core/logger/logger.service';
import { provideMarketHeaderTesting } from '../../../testing/market-header.testing';
import {
  GoalContributionRequest,
  GoalContributionResponse,
  GoalMyContribution,
  GoalStudentView,
} from './course-goals-student.models';
import { CourseGoalsStudentService } from './course-goals-student.service';
import {
  CONTRIBUTION_POLL_INTERVAL_MS,
  CONTRIBUTION_POLL_LIMIT,
  GoalContributionSubmissionService,
} from './goal-contribution-submission.service';

const goal: GoalStudentView = {
  goalId: 10,
  title: 'Meta',
  status: 'OPEN',
  benefitType: 'ITEM',
  contributionMode: 'FREE',
  onFailure: 'REFUND',
  targetAmount: 1000,
  confirmedAmount: 400,
  progressPercent: 40,
  contributorsCount: 4,
  closesAt: '2026-11-20T12:00:00',
  remainingSeconds: 7200,
  myContribution: {
    confirmedAmount: 30,
    pendingAmount: 0,
    status: 'HELD',
    remainingAllowance: 170,
  },
};

const accepted: GoalContributionResponse = {
  contributionId: 5,
  requestedAmount: 100,
  effectiveAmount: 60,
  status: 'INCREASE_REQUESTED',
  myTotalAmount: 90,
  goalConfirmedAmount: 400,
  goalTargetAmount: 1000,
};

function withMine(mine: Partial<GoalMyContribution>): GoalStudentView {
  return { ...goal, myContribution: { ...goal.myContribution, ...mine } };
}

describe('GoalContributionSubmissionService', () => {
  let service: GoalContributionSubmissionService;
  let contribute: Mock<
    (
      courseId: string,
      goalId: number,
      request: GoalContributionRequest,
    ) => Subject<GoalContributionResponse>
  >;
  let responses: Subject<GoalContributionResponse>[];
  let reload: Mock<() => void>;
  let reloadAccount: Mock<() => void>;

  const lastRequest = (): GoalContributionRequest => {
    const call = contribute.mock.calls.at(-1);
    if (!call) throw new Error('no request');
    return call[2];
  };

  beforeEach(() => {
    vi.useFakeTimers();
    responses = [];
    contribute = vi.fn((_courseId: string, _goalId: number, _request: GoalContributionRequest) => {
      const response = new Subject<GoalContributionResponse>();
      responses.push(response);
      return response;
    });
    reload = vi.fn<() => void>();
    reloadAccount = vi.fn<() => void>();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        GoalContributionSubmissionService,
        provideMarketHeaderTesting(undefined, reloadAccount),
        { provide: CourseGoalsStudentService, useValue: { contribute } },
        { provide: LoggerService, useValue: { error: vi.fn(), warn: vi.fn() } },
      ],
    });
    service = TestBed.inject(GoalContributionSubmissionService);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('sends the confirmed amount with a new idempotency key per attempt (CA2)', () => {
    service.submit('C1', goal, 100, { reload });
    expect(contribute).toHaveBeenCalledOnce();
    expect(contribute.mock.calls[0].slice(0, 2)).toEqual(['C1', 10]);
    expect(lastRequest().amount).toBe(100);
    const firstKey = lastRequest().idempotencyKey;
    expect(firstKey).toMatch(/^[0-9a-f-]{36}$/);
    responses[0].next(accepted);

    service.observe(withMine({ confirmedAmount: 90, pendingAmount: 0 }));
    service.submit('C1', goal, 100, { reload });
    expect(lastRequest().idempotencyKey).not.toBe(firstKey);
  });

  it('allows a single request in flight (no double contribution)', () => {
    service.submit('C1', goal, 100, { reload });
    service.submit('C1', goal, 100, { reload });
    expect(contribute).toHaveBeenCalledOnce();
    expect(service.busy()).toBe(true);
  });

  it('shows the real amount and polls the goal after the 202 (BDD 2)', () => {
    service.submit('C1', goal, 100, { reload });
    responses[0].next(accepted);

    expect(service.state()).toMatchObject({
      phase: 'tracking',
      requestedAmount: 100,
      effectiveAmount: 60,
    });
    expect(reload).toHaveBeenCalledOnce();
    vi.advanceTimersByTime(CONTRIBUTION_POLL_INTERVAL_MS * 2);
    expect(reload).toHaveBeenCalledTimes(3);
  });

  it('skips a polling tick while the goal is still loading', () => {
    let loading = false;
    service.submit('C1', goal, 100, { reload, isLoading: () => loading });
    responses[0].next(accepted);
    expect(reload).toHaveBeenCalledOnce();

    loading = true;
    vi.advanceTimersByTime(CONTRIBUTION_POLL_INTERVAL_MS * 3);
    expect(reload).toHaveBeenCalledOnce();

    loading = false;
    vi.advanceTimersByTime(CONTRIBUTION_POLL_INTERVAL_MS);
    expect(reload).toHaveBeenCalledTimes(2);
  });

  it('does not poll nor give up while the tab is hidden', () => {
    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    service.submit('C1', goal, 100, { reload });
    responses[0].next(accepted);

    vi.advanceTimersByTime(CONTRIBUTION_POLL_INTERVAL_MS * CONTRIBUTION_POLL_LIMIT * 2);
    expect(reload).toHaveBeenCalledOnce();
    expect(service.state()?.phase).toBe('tracking');
    visibility.mockRestore();
  });

  it('ignores the outdated goal shown when the 202 arrived', () => {
    service.submit('C1', goal, 100, { reload });
    responses[0].next(accepted);
    service.observe(goal);
    expect(service.state()?.phase).toBe('tracking');
  });

  it('keeps polling while the hold is in flight and stops once it is confirmed', () => {
    service.submit('C1', goal, 100, { reload });
    responses[0].next(accepted);

    service.observe(withMine({ pendingAmount: 60, status: 'INCREASE_REQUESTED' }));
    expect(service.state()?.phase).toBe('tracking');

    service.observe(withMine({ confirmedAmount: 90, pendingAmount: 0, status: 'HELD' }));
    expect(service.state()?.phase).toBe('confirmed');
    expect(service.busy()).toBe(false);

    reload.mockClear();
    vi.advanceTimersByTime(CONTRIBUTION_POLL_INTERVAL_MS * 3);
    expect(reload).not.toHaveBeenCalled();
  });

  it('detects a rejected increase that went back to the previous total', () => {
    service.submit('C1', goal, 100, { reload });
    responses[0].next(accepted);
    service.observe(withMine({ confirmedAmount: 30, pendingAmount: 0, status: 'HELD' }));
    expect(service.state()?.phase).toBe('rejected');
  });

  it('detects a rejected first contribution', () => {
    service.submit('C1', goal, 60, { reload });
    responses[0].next({
      ...accepted,
      requestedAmount: 60,
      status: 'HOLD_REQUESTED',
      myTotalAmount: 60,
    });
    service.observe(withMine({ confirmedAmount: 0, status: 'REJECTED' }));
    expect(service.state()?.phase).toBe('rejected');
  });

  it('tells the student when Accounting takes too long', () => {
    service.submit('C1', goal, 100, { reload });
    responses[0].next(accepted);
    vi.advanceTimersByTime(CONTRIBUTION_POLL_INTERVAL_MS * CONTRIBUTION_POLL_LIMIT);
    expect(service.state()?.phase).toBe('slow');
    expect(service.busy()).toBe(false);

    service.observe(withMine({ confirmedAmount: 90, pendingAmount: 0 }));
    expect(service.state()?.phase).toBe('confirmed');
  });

  it('retries a network failure with the same idempotency key', () => {
    service.submit('C1', goal, 100, { reload });
    const key = lastRequest().idempotencyKey;
    responses[0].error(new TimeoutError());

    expect(service.state()).toMatchObject({ phase: 'failed', retryable: true });
    service.retry(goal, { reload });
    expect(contribute).toHaveBeenCalledTimes(2);
    expect(lastRequest()).toEqual({ amount: 100, idempotencyKey: key });
  });

  it('does not retry a rejection and reloads a goal whose state changed', () => {
    service.submit('C1', goal, 100, { reload });
    responses[0].error(
      new HttpErrorResponse({
        status: 409,
        error: { type: 'https://tpi.example/problems/goal-already-funded', status: 409 },
      }),
    );

    expect(service.state()).toMatchObject({
      phase: 'failed',
      retryable: false,
      message: 'La meta ya se completó, así que no hace falta que aportes.',
    });
    expect(reload).toHaveBeenCalledOnce();
    service.retry(goal, { reload });
    expect(contribute).toHaveBeenCalledOnce();
  });

  it('forgets the result on reset', () => {
    service.submit('C1', goal, 100, { reload });
    service.reset();
    expect(service.state()).toBeNull();
    expect(service.busy()).toBe(false);
  });

  describe('header wallet', () => {
    const track = (): void => {
      service.submit('C1', goal, 100, { reload });
      responses[0].next(accepted);
    };

    it('reads the account once when the contribution is confirmed', () => {
      track();
      service.observe(withMine({ confirmedAmount: 90, pendingAmount: 0, status: 'HELD' }));
      expect(service.state()?.phase).toBe('confirmed');
      expect(reloadAccount).toHaveBeenCalledOnce();
    });

    it('reads the account once when the contribution is rejected', () => {
      track();
      service.observe(withMine({ confirmedAmount: 30, pendingAmount: 0, status: 'REJECTED' }));
      expect(service.state()?.phase).toBe('rejected');
      expect(reloadAccount).toHaveBeenCalledOnce();
    });

    it('reads the account once when the contribution is released', () => {
      track();
      service.observe(withMine({ confirmedAmount: 30, pendingAmount: 0, status: 'RELEASED' }));
      expect(service.state()?.phase).toBe('released');
      expect(reloadAccount).toHaveBeenCalledOnce();
    });

    it('does not read the account while Accounting has not answered', () => {
      track();
      service.observe(withMine({ pendingAmount: 60, status: 'INCREASE_REQUESTED' }));
      vi.advanceTimersByTime(CONTRIBUTION_POLL_INTERVAL_MS * 3);
      expect(service.state()?.phase).toBe('tracking');
      expect(reloadAccount).not.toHaveBeenCalled();
    });

    it('does not read the account again when a settled contribution is observed again', () => {
      track();
      service.observe(withMine({ confirmedAmount: 90, pendingAmount: 0, status: 'HELD' }));
      service.observe(withMine({ confirmedAmount: 90, pendingAmount: 0, status: 'HELD' }));
      expect(reloadAccount).toHaveBeenCalledOnce();
    });

    it('does not read the account when the request fails', () => {
      service.submit('C1', goal, 100, { reload });
      responses[0].error(new TimeoutError());
      expect(service.state()?.phase).toBe('failed');
      expect(reloadAccount).not.toHaveBeenCalled();
    });
  });
});
