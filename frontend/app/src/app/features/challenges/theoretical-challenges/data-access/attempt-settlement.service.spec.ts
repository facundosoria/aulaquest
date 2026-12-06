import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { NEVER, Observable, defer, map, of, throwError, timer } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http/http-generic.service';
import {
  BackendCoinsMovement,
  BackendHistoryPage,
  BackendLivesMovement,
} from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { MotorAttemptResult } from '../../practical-review/data-access/attempt-feedback.models';
import {
  SETTLEMENT_ASKS,
  SETTLEMENT_READ_TIMEOUT_MS,
  SETTLEMENT_RETRY_MS,
  SETTLEMENT_WINDOW_MS,
  pollUntil,
} from '../../data-access/settlement-polling';
import {
  AttemptSettlementService,
  AttemptSettlementStep,
  LEDGER_MAX_PAGES,
  LEDGER_READ_TIMEOUT_MS,
  LEDGER_PAGE_SIZE,
  REWARD_ANIMATION_MS,
  SettleOptions,
  deliveryInstant,
  ledgerFrom,
  ledgerTo,
  motorDateTime,
  submittedInstant,
  summarizeMovements,
  verdictOf,
} from './attempt-settlement.service';

const COURSE = 'course-1';
const CHALLENGE = 'challenge-1';
const ATTEMPT = 'attempt-1';
const MOTOR_PATH = `/engine-challenge/challenges/${CHALLENGE}/intentos/${ATTEMPT}`;
const BREAKDOWN_PATH = `/engine-challenge/attempts/${ATTEMPT}/economic-breakdown`;
const COINS_PATH = `/accounting/courses/${COURSE}/accounts/me/coins-movements`;
const LIVES_PATH = `/accounting/courses/${COURSE}/accounts/me/lives-movements`;
const ACCOUNT_PATH = `/accounting/courses/${COURSE}/accounts/me`;
const ITEMS_PATH = `/accounting/courses/${COURSE}/accounts/me/items`;

/** A Motor answer for the attempt; only the fields the settlement reads matter. */
const motor = (
  status: string,
  experience: number | null = null,
  extra: Partial<MotorAttemptResult> = {},
): MotorAttemptResult =>
  ({
    attemptId: ATTEMPT,
    challengeId: CHALLENGE,
    status,
    experience,
    verdict: 'PASSED',
    ...extra,
  }) as MotorAttemptResult;

const coin = (
  sourceReferenceId: string | null,
  amount: number,
  movementType: BackendCoinsMovement['movementType'] = 'CHALLENGE_CREDIT',
): BackendCoinsMovement => ({
  id: `coin-${amount}-${sourceReferenceId}`,
  amount,
  balanceAfter: 0,
  movementType,
  sourceReferenceId,
  description: null,
  createdDatetime: '2026-10-27T10:00:00Z',
  reversionOfId: null,
  reversedByEntryId: null,
});

const life = (
  sourceReferenceId: string | null,
  quantity: number,
  movementType: BackendLivesMovement['movementType'] = 'CHALLENGE_DEDUCT',
): BackendLivesMovement => ({
  id: `life-${quantity}-${sourceReferenceId}`,
  quantity,
  livesAfter: 0,
  movementType,
  sourceReferenceId,
  description: null,
  createdDatetime: '2026-10-27T10:00:00Z',
  reversionOfId: null,
  reversedByEntryId: null,
});

const page = <T>(content: T[]): BackendHistoryPage<T> => ({
  content,
  page: 0,
  size: content.length,
  totalElements: content.length,
  totalPages: 1,
});

/** Answers each call of a route in turn, repeating the last answer once they run out. */
function sequence<T>(...values: T[]): () => Observable<T> {
  let index = 0;
  return () => of(values[Math.min(index++, values.length - 1)]);
}

/** The options of a request, as the settlement passes them. */
type RequestOptions = { params?: Record<string, unknown> } | undefined;

describe('AttemptSettlementService', () => {
  let routes: Record<string, (options?: RequestOptions) => Observable<unknown>>;
  let get: ReturnType<typeof vi.fn>;
  let reload: ReturnType<typeof vi.fn>;
  let service: AttemptSettlementService;

  /** Every step the settlement emitted, in order. */
  const run = (
    steps: AttemptSettlementStep[],
    options?: SettleOptions,
    course: string | null = COURSE,
  ): void => {
    service.settle(course, CHALLENGE, ATTEMPT, options).subscribe(step => steps.push(step));
  };

  const calls = (path: string): number => get.mock.calls.filter(([url]) => url === path).length;

  /** The query of the last request to a path. */
  const paramsOf = (path: string): Record<string, unknown> | undefined =>
    (
      get.mock.calls.filter(([url]) => url === path).at(-1)?.[1] as
        { params?: Record<string, unknown> } | undefined
    )?.params;

  beforeEach(() => {
    vi.useFakeTimers();
    routes = {
      [MOTOR_PATH]: sequence(motor('COMPLETED', 12)),
      [BREAKDOWN_PATH]: (): Observable<unknown> =>
        of({
          attempt_id: ATTEMPT,
          source: 'DISABLED',
          result_revision: null,
          settlement_status: null,
          reversed: null,
          lives: null,
          coins: null,
          items: null,
          account_now: null,
        }),
      [COINS_PATH]: (): Observable<unknown> => of(page<BackendCoinsMovement>([])),
      [LIVES_PATH]: (): Observable<unknown> => of(page<BackendLivesMovement>([])),
    };
    get = vi.fn((path: string, options?: RequestOptions) => {
      const route = routes[path];
      return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
    });
    reload = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: { get } },
        { provide: AccountingService, useValue: { userAccounting: { reload } } },
      ],
    });
    service = TestBed.inject(AttemptSettlementService);
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('retries Motor every second until the correction is COMPLETED, then reads the coins', async () => {
    routes[MOTOR_PATH] = sequence(motor('STARTED'), motor('EVALUATING'), motor('COMPLETED', 12));
    routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
    routes[LIVES_PATH] = (): Observable<unknown> => of(page<BackendLivesMovement>([]));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(0);
    expect(steps).toEqual([{ kind: 'correcting' }]);

    await vi.advanceTimersByTimeAsync(2 * SETTLEMENT_RETRY_MS + 1);
    // Three asks for the correction; a passed attempt does not read Motor again while it waits.
    expect(calls(MOTOR_PATH)).toBe(3);
    expect(steps).toMatchObject([
      { kind: 'correcting' },
      { kind: 'settling' },
      {
        kind: 'settled',
        coins: 50,
        lives: 0,
        xp: 12,
        adjusted: false,
        passed: true,
        verdict: 'passed',
      },
    ]);
  });

  it('gives up with timeout when Motor never completes the correction within the window', async () => {
    routes[MOTOR_PATH] = sequence(motor('STARTED'));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

    expect(calls(MOTOR_PATH)).toBe(SETTLEMENT_ASKS);
    expect(steps.at(-1)).toEqual({ kind: 'timeout' });
    expect(calls(COINS_PATH)).toBe(0);
    expect(reload).not.toHaveBeenCalled();
  });

  it('gives up with timeout when the ledger still has no movement of the attempt at the end of the window', async () => {
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0));
    routes[COINS_PATH] = (): Observable<unknown> => of(page([coin('another-attempt', 30)]));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

    // Motor did answer, so the timeout keeps its facts, its verdict and what else is known.
    expect(steps.at(-1)).toEqual({
      kind: 'timeout',
      legacyFallback: true,
      facts: {
        attemptNumber: null,
        submittedAt: null,
        durationSeconds: null,
        limitSeconds: null,
        courseId: null,
      },
      verdict: 'passed',
      lifeOutcome: 'unchanged',
      livesNow: null,
      maxLives: null,
      xp: 0,
    });
    expect(reload).not.toHaveBeenCalled();
  });

  it('reports nothing when the attempt movements net to zero and Motor gives no experience', async () => {
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0));
    routes[COINS_PATH] = (): Observable<unknown> =>
      of(page([coin(ATTEMPT, 30), coin(ATTEMPT, -30, 'COINS_REVERSAL')]));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(1);

    expect(steps.at(-1)).toMatchObject({ kind: 'nothing', verdict: 'passed', adjusted: true });
    expect(reload).not.toHaveBeenCalled();
  });

  describe('experience Motor does not report (it hides it with the grade)', () => {
    /** The XP of the last step: absent means "not confirmed", never "no XP". */
    const lastXp = (steps: AttemptSettlementStep[]): number | undefined =>
      (steps.at(-1) as { xp?: number } | undefined)?.xp;

    it('leaves the XP of a timeout unconfirmed when Motor hides the grade and the ledger is empty', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', null, { verdict: null }));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(steps.at(-1)).toMatchObject({ kind: 'timeout', verdict: 'unknown' });
      expect(lastXp(steps)).toBeUndefined();
    });

    it('leaves the XP of a settled attempt unconfirmed', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', null));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
      expect(lastXp(steps)).toBeUndefined();
    });

    it('leaves the XP of an attempt with no change unconfirmed, and keeps an explicit 0', async () => {
      const netZero = (): Observable<unknown> =>
        of(page([coin(ATTEMPT, 30), coin(ATTEMPT, -30, 'COINS_REVERSAL')]));
      routes[COINS_PATH] = netZero;
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', null));
      const hidden: AttemptSettlementStep[] = [];
      run(hidden);
      await vi.advanceTimersByTimeAsync(1);

      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0));
      const none: AttemptSettlementStep[] = [];
      run(none);
      await vi.advanceTimersByTimeAsync(1);

      expect(hidden.at(-1)).toMatchObject({ kind: 'nothing' });
      expect(lastXp(hidden)).toBeUndefined();
      expect(none.at(-1)).toMatchObject({ kind: 'nothing', xp: 0 });
    });
  });

  describe('a ledger that does not answer', () => {
    it('keeps the coins that answered when the lives ledger hangs', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      routes[LIVES_PATH] = (): Observable<unknown> => NEVER;
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      // The lives read gives up on its own, before the ask that reads both ledgers does.
      expect(LEDGER_READ_TIMEOUT_MS).toBeLessThan(SETTLEMENT_READ_TIMEOUT_MS);
      await vi.advanceTimersByTimeAsync(LEDGER_READ_TIMEOUT_MS + 1);

      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50, xp: 12, verdict: 'passed' });
    });

    it('keeps the life that answered when the coins ledger hangs, and marks only the coins', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { verdict: 'FAILED' }));
      routes[COINS_PATH] = (): Observable<unknown> => NEVER;
      routes[LIVES_PATH] = (): Observable<unknown> => of(page([life(ATTEMPT, -1)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(
        SETTLEMENT_WINDOW_MS + SETTLEMENT_READ_TIMEOUT_MS + SETTLEMENT_RETRY_MS,
      );

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        lives: -1,
        coinsUnavailable: true,
        lifeOutcome: 'lost',
        verdict: 'failed',
      });
    });
  });

  it('accepts a read slower than a retry interval when it answers within the read timeout', async () => {
    const slowMs = SETTLEMENT_RETRY_MS + 500;
    expect(slowMs).toBeLessThan(SETTLEMENT_READ_TIMEOUT_MS);
    routes[MOTOR_PATH] = (): Observable<unknown> =>
      timer(slowMs).pipe(map(() => motor('COMPLETED', 12)));
    routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    // The correction's read; the movements' read does not ask Motor again.
    await vi.advanceTimersByTimeAsync(slowMs + 1);

    expect(calls(MOTOR_PATH)).toBe(1);
    expect(steps.at(-1)).toMatchObject({
      kind: 'settled',
      coins: 50,
      lives: 0,
      xp: 12,
      adjusted: false,
      passed: true,
      verdict: 'passed',
    });
  });

  it('reads the coins of a passed attempt and reloads the account after the animation', async () => {
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12));
    routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(1);
    expect(steps.at(-1)).toMatchObject({
      kind: 'settled',
      coins: 50,
      lives: 0,
      xp: 12,
      adjusted: false,
      passed: true,
      verdict: 'passed',
    });
    expect(reload).not.toHaveBeenCalled();

    await vi.advanceTimersByTimeAsync(REWARD_ANIMATION_MS);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  // A failed attempt waits for the evidence of its life, so that case gets its lives entry.
  it.each([
    ['PASSED', true, 'passed', 0],
    ['FAILED', false, 'failed', -1],
    [null, false, 'unknown', 0],
    ['PENDING', false, 'unknown', 0],
  ] as const)(
    'marks the settlement passed only for a PASSED verdict and keeps unknown apart from failed, here %s',
    async (verdict, passed, told, lives) => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict }));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      routes[LIVES_PATH] = (): Observable<unknown> =>
        of(page(lives < 0 ? [life(ATTEMPT, lives)] : []));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        coins: 50,
        lives,
        xp: 12,
        adjusted: false,
        passed,
        verdict: told,
      });
    },
  );

  it('reads the life lost by a failed attempt', async () => {
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { verdict: 'FAILED' }));
    routes[LIVES_PATH] = (): Observable<unknown> => of(page([life(ATTEMPT, -1)]));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(1);

    expect(steps.at(-1)).toMatchObject({
      kind: 'settled',
      coins: 0,
      lives: -1,
      xp: 0,
      adjusted: false,
      passed: false,
      verdict: 'failed',
    });
  });

  it('flags a grade change reversal as an adjustment', async () => {
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0));
    routes[COINS_PATH] = (): Observable<unknown> =>
      of(page([coin(ATTEMPT, -50, 'COINS_REVERSAL'), coin(ATTEMPT, 80)]));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(1);

    expect(steps.at(-1)).toMatchObject({
      kind: 'settled',
      coins: 30,
      lives: 0,
      xp: 0,
      adjusted: true,
      passed: true,
      verdict: 'passed',
    });
  });

  it('reports pending-manual at once when a professor corrects the attempt', async () => {
    routes[MOTOR_PATH] = sequence(motor('PENDING_MANUAL'));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(1);

    expect(steps).toEqual([{ kind: 'correcting' }, { kind: 'pending-manual' }]);
    expect(calls(COINS_PATH)).toBe(0);
  });

  it('cuts off a request that never answers so the window does not stretch', async () => {
    routes[MOTOR_PATH] = (): Observable<unknown> => NEVER;
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(
      SETTLEMENT_WINDOW_MS + SETTLEMENT_READ_TIMEOUT_MS + SETTLEMENT_RETRY_MS,
    );

    expect(steps.at(-1)).toEqual({ kind: 'timeout' });
    expect(calls(MOTOR_PATH)).toBeGreaterThan(1);
  });

  it('reports the experience when Motor sends it but there are no coins or lives to move', async () => {
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 40));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

    expect(steps.at(-1)).toMatchObject({
      kind: 'settled',
      coins: 0,
      lives: 0,
      xp: 40,
      adjusted: false,
      passed: true,
      verdict: 'passed',
    });
  });

  it('carries the experience breakdown Motor sends into the settled step', async () => {
    const experienceBreakdown = {
      totalAwarded: 89,
      rows: [{ rowId: 'base', xpAwarded: 85 }],
      modifiers: [{ type: 'DAILY_STREAK_BOOST', bonusXp: 4, streakLength: 10, boostPercent: 5 }],
    } as MotorAttemptResult['experienceBreakdown'];
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 89, { experienceBreakdown }));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

    expect(steps.at(-1)).toMatchObject({ kind: 'settled', xp: 89, experienceBreakdown });
  });

  it('leaves the experience breakdown empty when Motor sends none', async () => {
    routes[MOTOR_PATH] = sequence(motor('COMPLETED', 40));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

    const last = steps.at(-1);
    expect(last).toMatchObject({ kind: 'settled', xp: 40 });
    expect((last as { experienceBreakdown?: unknown }).experienceBreakdown ?? null).toBeNull();
  });

  it('keeps asking when a request fails and times out if none answers', async () => {
    routes[MOTOR_PATH] = (): Observable<unknown> => throwError(() => new Error('gateway down'));
    const steps: AttemptSettlementStep[] = [];

    run(steps);
    await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

    expect(calls(MOTOR_PATH)).toBe(SETTLEMENT_ASKS);
    expect(steps.at(-1)).toEqual({ kind: 'timeout' });
  });

  describe('summary of the challenge', () => {
    const MOTOR_FACTS = {
      verdict: 'PASSED',
      attemptNumber: 2,
      submittedAt: '2026-10-27T09:58:00Z',
      resolutionDurationSeconds: 754,
    };

    it('keeps what Motor says: verdict, attempt number, delivery time and duration', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, MOTOR_FACTS));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        verdict: 'passed',
        facts: {
          attemptNumber: 2,
          submittedAt: '2026-10-27T09:58:00Z',
          durationSeconds: 754,
        },
        lifeOutcome: 'unchanged',
      });
    });

    it('tolerates a null attempt number (recovery and LLM attempts)', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, { ...MOTOR_FACTS, attemptNumber: null }),
      );
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({ facts: { attemptNumber: null } });
    });

    it('keeps the time the attempt allowed, from the limit Motor froze on it', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, { ...MOTOR_FACTS, timeLimitMinutes: 20 }),
      );
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({ facts: { durationSeconds: 754, limitSeconds: 1200 } });
    });

    // Motor does not send the limit yet: without it the summary shows the duration alone.
    it.each([
      ['Motor sends no limit', {}],
      ['Motor sends a null limit', { timeLimitMinutes: null }],
      ['Motor sends a zero limit', { timeLimitMinutes: 0 }],
      ['Motor sends a negative limit', { timeLimitMinutes: -5 }],
    ])('has no time limit when %s', async (_, limit) => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { ...MOTOR_FACTS, ...limit }));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({ facts: { durationSeconds: 754, limitSeconds: null } });
    });

    it('keeps the cohort Motor names, so the page can read the inventory of that account', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { ...MOTOR_FACTS, courseId: COURSE }));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({ facts: { courseId: COURSE } });
    });

    it('reads a failed attempt that cost a life, with the lives left now', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { ...MOTOR_FACTS, verdict: 'FAILED' }));
      routes[LIVES_PATH] = (): Observable<unknown> =>
        of(page([{ ...life(ATTEMPT, -1), livesAfter: 2 }]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        lives: -1,
        lifeOutcome: 'lost',
        livesNow: 2,
      });
    });

    it('leaves the life unknown for a failed attempt that left no entry once the window ends', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { ...MOTOR_FACTS, verdict: 'FAILED' }));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      // Accounting may still be writing the deduction: never "no life at stake" without evidence.
      expect(calls(LIVES_PATH)).toBe(SETTLEMENT_ASKS);
      expect(steps.at(-1)).toMatchObject({ kind: 'nothing', lifeOutcome: 'unknown' });
    });

    it('reads the most lives from the account, and survives the account failing', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, MOTOR_FACTS));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      routes[ACCOUNT_PATH] = (): Observable<unknown> => of({ currentLives: 3, maxLives: 5 });
      const withAccount: AttemptSettlementStep[] = [];

      run(withAccount);
      await vi.advanceTimersByTimeAsync(1);

      expect(withAccount.at(-1)).toMatchObject({ maxLives: 5, livesNow: 3 });

      routes[ACCOUNT_PATH] = (): Observable<unknown> => throwError(() => new Error('500'));
      const withoutAccount: AttemptSettlementStep[] = [];
      run(withoutAccount);
      await vi.advanceTimersByTimeAsync(1);

      expect(withoutAccount.at(-1)).toMatchObject({ kind: 'settled', maxLives: null });
    });

    it('takes the lives now from the account, and from the newest entry only without it', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { ...MOTOR_FACTS, verdict: 'FAILED' }));
      routes[LIVES_PATH] = (): Observable<unknown> =>
        of(page([{ ...life(ATTEMPT, -1), livesAfter: 2 }]));
      // Lives regenerate without leaving an entry: the account is ahead of the ledger.
      routes[ACCOUNT_PATH] = (): Observable<unknown> => of({ currentLives: 4, maxLives: 5 });
      const withAccount: AttemptSettlementStep[] = [];

      run(withAccount);
      await vi.advanceTimersByTimeAsync(1);

      expect(withAccount.at(-1)).toMatchObject({ lifeOutcome: 'lost', livesNow: 4 });

      routes[ACCOUNT_PATH] = (): Observable<unknown> => throwError(() => new Error('500'));
      const withoutAccount: AttemptSettlementStep[] = [];
      run(withoutAccount);
      await vi.advanceTimersByTimeAsync(1);

      expect(withoutAccount.at(-1)).toMatchObject({ lifeOutcome: 'lost', livesNow: 2 });
    });

    it('keeps the facts when the ledgers never answer', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, MOTOR_FACTS));
      routes[COINS_PATH] = (): Observable<unknown> => throwError(() => new Error('500'));
      routes[LIVES_PATH] = (): Observable<unknown> => throwError(() => new Error('500'));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        verdict: 'passed',
        facts: { attemptNumber: 2 },
      });
      expect(steps.at(-1)).not.toHaveProperty('reason');
    });

    it('keeps what is known on a timeout: the lives of the account, the life and the XP', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { ...MOTOR_FACTS, coins: 50 }));
      routes[ACCOUNT_PATH] = (): Observable<unknown> => of({ currentLives: 3, maxLives: 5 });
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      // The coins Motor announced never arrived: only they are unconfirmed.
      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        verdict: 'passed',
        lifeOutcome: 'unchanged',
        livesNow: 3,
        maxLives: 5,
        xp: 12,
      });
    });

    it('reads the account once, when the wait for the ledgers is over', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { ...MOTOR_FACTS, coins: 50 }));
      routes[COINS_PATH] = sequence(
        page<BackendCoinsMovement>([]),
        page<BackendCoinsMovement>([]),
        page([coin(ATTEMPT, 50)]),
      );
      routes[ACCOUNT_PATH] = (): Observable<unknown> => of({ currentLives: 3, maxLives: 5 });
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(2 * SETTLEMENT_RETRY_MS + 1);

      expect(calls(COINS_PATH)).toBe(3);
      expect(calls(ACCOUNT_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50, livesNow: 3 });
    });

    it('never reads the item ledger: the items come from Motor’s summary of the attempt', async () => {
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(get.mock.calls.some(([url]) => String(url).includes('items-movements'))).toBe(false);
      expect(steps.at(-1)).not.toHaveProperty('items');
    });
  });

  describe('the cohort whose account is read', () => {
    it('reads the cohort Motor names when the page was opened without one', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, { verdict: 'PASSED', courseId: COURSE }),
      );
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps, undefined, null);
      await vi.advanceTimersByTimeAsync(1);

      expect(calls(COINS_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
    });

    it('says it cannot confirm, without reading Accounting, when no cohort is known', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', courseId: null }));
      const steps: AttemptSettlementStep[] = [];

      run(steps, undefined, null);
      await vi.advanceTimersByTimeAsync(1);

      expect(get.mock.calls.filter(([url]) => String(url).startsWith('/accounting'))).toHaveLength(
        0,
      );
      // The XP comes from Motor, so it is known even when Accounting cannot be read.
      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        verdict: 'passed',
        facts: { courseId: null },
        xp: 12,
      });
    });
  });

  describe('a ledger that fails on its own', () => {
    const notFound = (): Observable<unknown> =>
      throwError(() => new HttpErrorResponse({ status: 404, statusText: 'Not Found' }));
    const serverError = (): Observable<unknown> =>
      throwError(() => new HttpErrorResponse({ status: 500, statusText: 'Server Error' }));

    it('stops asking at once when Accounting answers 404 (a wrong course, or no account)', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50 }));
      routes[COINS_PATH] = notFound;
      routes[LIVES_PATH] = notFound;
      routes[ACCOUNT_PATH] = notFound;
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(calls(COINS_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        verdict: 'passed',
      });
    });

    it('stops asking at once on 404 even when consumed items would otherwise await liquidation', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, {
          verdict: 'PASSED',
          coins: 50,
          consumedItemIds: ['inst-1'],
          reservedItems: [{ itemInstanceId: 'inst-1', itemEffect: 'BOOST_COINS' }],
        }),
      );
      routes[COINS_PATH] = notFound;
      routes[LIVES_PATH] = notFound;
      routes[ACCOUNT_PATH] = notFound;
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(calls(COINS_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        verdict: 'passed',
      });
    });

    it('keeps waiting for the coins when only the lives ledger is missing on a passed attempt', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50 }));
      routes[COINS_PATH] = sequence(page<BackendCoinsMovement>([]), page([coin(ATTEMPT, 50)]));
      routes[LIVES_PATH] = notFound;
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);
      expect(steps.at(-1)).toEqual({ kind: 'settling' });

      await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS);
      expect(calls(COINS_PATH)).toBe(2);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
    });

    it('stops at once when the coins ledger is missing and Motor announced coins', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50 }));
      routes[COINS_PATH] = notFound;
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(calls(COINS_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coinsUnavailable: true, xp: 12 });
    });

    it('stops at once when the lives ledger is missing on a failed attempt', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { verdict: 'FAILED', coins: 0 }));
      routes[LIVES_PATH] = notFound;
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(calls(LIVES_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({ kind: 'nothing', lifeOutcome: 'unknown' });
    });

    it('still reads the coins and the account when only the lives ledger fails', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50 }));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      routes[LIVES_PATH] = serverError;
      routes[ACCOUNT_PATH] = (): Observable<unknown> => of({ currentLives: 3, maxLives: 3 });
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      // forkJoin would have cancelled the siblings of the failed read: here each one completes.
      expect(calls(ACCOUNT_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        coins: 50,
        lifeOutcome: 'unchanged',
        livesNow: 3,
      });
    });

    it('shows the life lost and says the coins are unknown when only the coins ledger fails', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { verdict: 'FAILED' }));
      routes[COINS_PATH] = serverError;
      routes[LIVES_PATH] = (): Observable<unknown> => of(page([life(ATTEMPT, -1)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        lives: -1,
        lifeOutcome: 'lost',
        coinsUnavailable: true,
      });
    });
  });

  describe('waiting for the evidence of the attempt', () => {
    const FAILED = { verdict: 'FAILED', submittedAt: '2026-10-27T09:58:00Z' };

    it('keeps waiting while a failed attempt has no lives entry and reads the life one ask later', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, FAILED));
      routes[LIVES_PATH] = sequence(page<BackendLivesMovement>([]), page([life(ATTEMPT, -1)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);
      expect(steps.at(-1)).toEqual({ kind: 'settling' });

      await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', lives: -1, lifeOutcome: 'lost' });
      expect(calls(LIVES_PATH)).toBe(2);
    });

    it('keeps waiting for the coins Motor announced and shows them when they arrive', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50, submittedAt: FAILED.submittedAt }),
      );
      routes[COINS_PATH] = sequence(page<BackendCoinsMovement>([]), page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);
      expect(steps.at(-1)).toEqual({ kind: 'settling' });

      await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50, xp: 12 });
    });

    it('never shows 0 coins while the coins Motor awarded are missing from the ledger', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50 }));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(steps.at(-1)).toMatchObject({ kind: 'timeout', verdict: 'passed' });
    });

    it('ends the wait at once when Motor awarded no coins on a passed attempt', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 0 }));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(calls(COINS_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 0, xp: 12 });
    });

    it('reads the ledgers of the attempt window only: from before the delivery to after Motor', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { submittedAt: '2026-10-27T09:58:00' }));
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 30)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      for (const path of [COINS_PATH, LIVES_PATH]) {
        expect(paramsOf(path)).toEqual({
          page: 0,
          size: LEDGER_PAGE_SIZE,
          // From: the delivery read as UTC, the earliest reading, minus two minutes.
          from: '2026-10-27T09:56:00.000Z',
          // To: the delivery read as Buenos Aires time, the latest, plus the window and the margin.
          to: '2026-10-27T13:00:15.000Z',
        });
      }
    });

    it('finds an old attempt in a busy ledger, since the later attempts are left out', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, {
          verdict: 'PASSED',
          coins: 50,
          submittedAt: '2026-10-27T09:58:00',
        }),
      );
      // Without an upper bound the later attempts fill every page the cap allows.
      routes[COINS_PATH] = (options?: RequestOptions): Observable<unknown> =>
        of(
          options?.params?.['to']
            ? page([coin('next-attempt', 10), coin(ATTEMPT, 50)])
            : {
                ...page([coin('later-attempt', 10)]),
                totalElements: 10 * LEDGER_PAGE_SIZE,
                totalPages: 10,
              },
        );
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(calls(COINS_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
    });

    it('reads up to the rectification, so a rectified attempt shows its net', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, {
          verdict: 'PASSED',
          coins: 80,
          submittedAt: '2026-10-27T09:58:00',
          completedAt: '2026-10-27T09:58:05',
          rectification: { rectifiedAt: '2026-10-29T15:00:00' },
        }),
      );
      // The reversal of the rectification is days after the delivery: only a bound past it reads it.
      routes[COINS_PATH] = (options?: RequestOptions): Observable<unknown> =>
        of(
          String(options?.params?.['to']) > '2026-10-29T18:00:00Z'
            ? page([coin(ATTEMPT, -50, 'COINS_REVERSAL'), coin(ATTEMPT, 80), coin(ATTEMPT, 50)])
            : page([coin(ATTEMPT, 50)]),
        );
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      expect(paramsOf(COINS_PATH)).toMatchObject({ to: '2026-10-29T18:02:15.000Z' });
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 80, adjusted: true });
    });

    it('stops waiting at once when a ledger is cut by the page cap: it never heals', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50 }));
      routes[COINS_PATH] = (): Observable<unknown> =>
        of({
          ...page([coin('newer-attempt', 10)]),
          totalElements: 10 * LEDGER_PAGE_SIZE,
          totalPages: 10,
        });
      const steps: AttemptSettlementStep[] = [];

      run(steps);
      await vi.advanceTimersByTimeAsync(1);

      // One ask of the wait, which reads the pages up to the cap.
      expect(calls(COINS_PATH)).toBe(LEDGER_MAX_PAGES);
      expect(steps.at(-1)).toMatchObject({ kind: 'timeout', verdict: 'passed' });
    });

    it('stops at the page cap and leaves a cut ledger unconfirmed', async () => {
      routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, FAILED));
      routes[COINS_PATH] = (): Observable<unknown> =>
        of({
          ...page([coin('newer-attempt', 10)]),
          totalElements: 10 * LEDGER_PAGE_SIZE,
          totalPages: 10,
        });
      const steps: AttemptSettlementStep[] = [];

      run(steps, { reopened: true });
      await vi.advanceTimersByTimeAsync(1);

      expect(calls(COINS_PATH)).toBe(LEDGER_MAX_PAGES);
      expect(steps.at(-1)).toMatchObject({ kind: 'timeout', verdict: 'failed' });
    });

    describe('with the items Motor reports', () => {
      const withItems = (consumedItemIds: string[]): Partial<MotorAttemptResult> => ({
        ...FAILED,
        reservedItems: [
          { itemInstanceId: 'inst-1', itemEffect: 'ABSORB_FAILURE' },
          { itemInstanceId: 'inst-2', itemEffect: 'BOOST_XP' },
        ],
        consumedItemIds,
      });

      it('takes the shield from Motor and ends the wait without a lives entry', async () => {
        routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, withItems(['inst-1'])));
        routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 0)]));
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);

        expect(steps.at(-1)).toMatchObject({ kind: 'nothing', lifeOutcome: 'shielded' });
      });

      it('reads the inventory only once Accounting answered the liquidation, so the charges are the new ones', async () => {
        const unanswered = { accountingSettlement: null, accountingRejection: null };
        const settled = {
          accountingSettlement: { receivedAt: '2026-10-27T10:00:05' },
          accountingRejection: null,
        };
        routes[MOTOR_PATH] = sequence(
          motor('COMPLETED', 0, { ...withItems(['inst-1']), ...unanswered }),
          motor('COMPLETED', 0, { ...withItems(['inst-1']), ...unanswered }),
          motor('COMPLETED', 0, { ...withItems(['inst-1']), ...settled }),
        );
        routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 0)]));
        // The shield keeps its two charges until Accounting spends one with the liquidation.
        const shield = (remainingUses: number): unknown => ({
          items: [
            {
              itemInstanceId: 'inst-1',
              itemName: 'Escudo',
              itemType: 'ABSORB_FAILURE',
              status: 'EQUIPPED',
              createdDatetime: '2026-10-27T09:00:00Z',
              applicableChallengeScope: 'ALL',
              usableInExams: true,
              maxCharges: 2,
              remainingUses,
            },
          ],
        });
        let liquidated = false;
        routes[ITEMS_PATH] = (): Observable<unknown> => of(shield(liquidated ? 1 : 2));
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);
        // The ledgers and the shield are in, but Accounting has not spent the charge yet.
        expect(steps.at(-1)).toEqual({ kind: 'settling' });

        liquidated = true;
        await vi.advanceTimersByTimeAsync(2 * SETTLEMENT_RETRY_MS);

        expect(calls(MOTOR_PATH)).toBe(3);
        expect(steps.at(-1)).toMatchObject({
          kind: 'nothing',
          lifeOutcome: 'shielded',
          legacyItems: { consumed: [{ id: 'inst-1', remainingUses: 1, maxCharges: 2 }] },
        });
      });

      it('crosses consumed items with the Accounting inventory on the legacy path', async () => {
        routes[MOTOR_PATH] = sequence(motor('COMPLETED', 20, withItems(['inst-1', 'inst-2'])));
        routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 10)]));
        routes[ITEMS_PATH] = (): Observable<unknown> =>
          of({
            items: [
              {
                itemInstanceId: 'inst-2',
                itemName: 'Amuleto XP',
                itemType: 'BOOST_XP',
                status: 'EQUIPPED',
                createdDatetime: '2026-10-27T09:00:00Z',
                applicableChallengeScope: 'ALL',
                usableInExams: true,
                maxCharges: 3,
                remainingUses: 2,
                iconShape: 2,
                iconVariant: 'amber',
              },
            ],
          });
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);

        expect(steps.at(-1)).toMatchObject({
          kind: 'settled',
          legacyFallback: true,
          legacyItems: {
            pending: false,
            consumed: [
              {
                id: 'inst-1',
                effect: 'ABSORB_FAILURE',
                name: null,
                art: { kind: 'shield', tier: 1 },
                remainingUses: 0,
                maxCharges: null,
              },
              {
                id: 'inst-2',
                effect: 'BOOST_XP',
                name: 'Amuleto XP',
                art: { kind: 'xp-boost', tier: 2, variant: 'amber' },
                remainingUses: 2,
                maxCharges: 3,
              },
            ],
          },
        });
      });

      it('drops ABSORB_FAILURE from the consumed legacyItems on a PASSED attempt and lists it as kept', async () => {
        routes[MOTOR_PATH] = sequence(
          motor('COMPLETED', 15, {
            verdict: 'PASSED',
            reservedItems: [
              { itemInstanceId: 'inst-1', itemEffect: 'ABSORB_FAILURE' },
              { itemInstanceId: 'inst-2', itemEffect: 'BOOST_XP' },
            ],
            consumedItemIds: ['inst-1', 'inst-2'],
          }),
        );
        routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 10)]));
        routes[ITEMS_PATH] = (): Observable<unknown> =>
          of({
            items: [
              {
                itemInstanceId: 'inst-2',
                itemName: 'Amuleto XP',
                itemType: 'BOOST_XP',
                status: 'EQUIPPED',
                createdDatetime: '2026-10-27T09:00:00Z',
                applicableChallengeScope: 'ALL',
                usableInExams: true,
                maxCharges: 2,
                remainingUses: 1,
                iconShape: 1,
                iconVariant: 'amber',
              },
            ],
          });
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);

        expect(steps.at(-1)).toMatchObject({
          kind: 'settled',
          legacyItems: {
            pending: false,
            consumed: [
              {
                id: 'inst-2',
                effect: 'BOOST_XP',
                name: 'Amuleto XP',
                remainingUses: 1,
                maxCharges: 2,
              },
            ],
            // The shield went in and kept its charge: the recap shows it as kept.
            kept: [
              {
                id: 'inst-1',
                effect: 'ABSORB_FAILURE',
                art: { kind: 'shield', tier: 1 },
                remainingUses: null,
              },
            ],
          },
        });
      });

      it('reads Motor again in a wait of its own: the shield appears once Accounting settles', async () => {
        // Motor names the consumed items only after the settlement: not when the correction ends.
        routes[MOTOR_PATH] = sequence(
          motor('COMPLETED', 0, withItems([])),
          motor('COMPLETED', 0, withItems([])),
          motor('COMPLETED', 0, withItems(['inst-1'])),
        );
        routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 0)]));
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);
        expect(steps.at(-1)).toEqual({ kind: 'settling' });

        await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS);
        expect(steps.at(-1)).toMatchObject({ kind: 'nothing', lifeOutcome: 'shielded' });
        expect(calls(LIVES_PATH)).toBe(2);
      });

      it('never lets a slow Motor fail a ledger ask', async () => {
        let asks = 0;
        // Motor answers the correction and then hangs: its own wait times out apart.
        routes[MOTOR_PATH] = (): Observable<unknown> =>
          asks++ === 0 ? of(motor('COMPLETED', 0, withItems([]))) : NEVER;
        routes[LIVES_PATH] = sequence(page<BackendLivesMovement>([]), page([life(ATTEMPT, -1)]));
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS + 1);

        expect(steps.at(-1)).toMatchObject({ kind: 'settled', lives: -1, lifeOutcome: 'lost' });
      });

      it('does not read Motor again for a passed attempt', async () => {
        routes[MOTOR_PATH] = sequence(motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50 }));
        routes[COINS_PATH] = sequence(page<BackendCoinsMovement>([]), page([coin(ATTEMPT, 50)]));
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS + 1);

        expect(calls(MOTOR_PATH)).toBe(1);
        expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
      });

      it('keeps the answer of the correction when Motor fails in a later ask', async () => {
        let asks = 0;
        routes[MOTOR_PATH] = (): Observable<unknown> =>
          asks++ === 0
            ? of(motor('COMPLETED', 0, withItems(['inst-1'])))
            : throwError(() => new Error('500'));
        routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 0)]));
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);

        expect(steps.at(-1)).toMatchObject({ kind: 'nothing', lifeOutcome: 'shielded' });
      });

      it('does not guess a shield when Motor says it was not consumed', async () => {
        routes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, withItems([])));
        routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 0)]));
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

        expect(steps.at(-1)).toMatchObject({ lifeOutcome: 'unknown' });
      });
    });

    describe('with Accounting’s answer on the liquidation, as Motor reports it (Motor #491)', () => {
      const UNANSWERED: Partial<MotorAttemptResult> = {
        accountingSettlement: null,
        accountingRejection: null,
      };
      const SETTLED: Partial<MotorAttemptResult> = {
        accountingSettlement: { receivedAt: '2026-10-27T10:00:05' },
        accountingRejection: null,
      };
      const REJECTED: Partial<MotorAttemptResult> = {
        accountingSettlement: null,
        accountingRejection: { reason: 'INVALID_PAYLOAD', receivedAt: '2026-10-27T10:00:05' },
      };

      it('ends the wait on the first pass when Motor reports the liquidation, ledgers still empty', async () => {
        routes[MOTOR_PATH] = sequence(
          motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50, ...SETTLED }),
        );
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

        expect(calls(COINS_PATH)).toBe(1);
        expect(calls(MOTOR_PATH)).toBe(1);
        // The outcome still comes from the ledgers: the announced coins are missing, so no 0 coins.
        expect(steps.at(-1)).toMatchObject({ kind: 'timeout', verdict: 'passed', xp: 12 });
        expect(steps.at(-1)).not.toHaveProperty('reason');
      });

      it('reads Motor again for a passed attempt and ends the wait once the liquidation arrives', async () => {
        routes[MOTOR_PATH] = sequence(
          motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50, ...UNANSWERED }),
          motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50, ...UNANSWERED }),
          motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50, ...SETTLED }),
        );
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);
        expect(steps.at(-1)).toEqual({ kind: 'settling' });

        // Well before the window: only Motor's answer can end the wait with the ledger empty.
        await vi.advanceTimersByTimeAsync(2 * SETTLEMENT_RETRY_MS);
        expect(steps.at(-1)).toMatchObject({ kind: 'timeout', verdict: 'passed' });
        expect(calls(MOTOR_PATH)).toBe(3);
      });

      it('ends the wait as unconfirmed when Motor reports a rejection, without waiting for the window', async () => {
        routes[MOTOR_PATH] = sequence(
          motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50, ...REJECTED }),
        );
        const steps: AttemptSettlementStep[] = [];

        run(steps);
        await vi.advanceTimersByTimeAsync(1);

        expect(calls(COINS_PATH)).toBe(1);
        expect(steps.at(-1)).toMatchObject({
          kind: 'timeout',
          reason: 'unconfirmed',
          verdict: 'passed',
          xp: 12,
        });
      });
    });
  });

  describe('a reopened attempt', () => {
    const DELIVERED = '2026-10-27T09:58:00';

    beforeEach(() => vi.setSystemTime(new Date('2026-10-30T12:00:00Z')));

    it('reads Motor and the ledgers once, without waiting, for an old delivery', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, { verdict: 'PASSED', coins: 50, submittedAt: DELIVERED }),
      );
      routes[COINS_PATH] = (): Observable<unknown> => of(page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps, { reopened: true });
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      // One Motor read decides, and its answer serves the movements too.
      expect(calls(MOTOR_PATH)).toBe(1);
      expect(calls(COINS_PATH)).toBe(1);
      expect(paramsOf(COINS_PATH)).toMatchObject({
        from: '2026-10-27T09:56:00.000Z',
        to: '2026-10-27T13:00:15.000Z',
      });
      expect(steps).toMatchObject([
        { kind: 'correcting' },
        { kind: 'settling' },
        { kind: 'settled', coins: 50 },
      ]);
    });

    it('says the life could not be confirmed when an old failed attempt has no trace', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 0, { verdict: 'FAILED', submittedAt: DELIVERED }),
      );
      const steps: AttemptSettlementStep[] = [];

      run(steps, { reopened: true });
      await vi.advanceTimersByTimeAsync(SETTLEMENT_WINDOW_MS + SETTLEMENT_RETRY_MS);

      expect(calls(LIVES_PATH)).toBe(1);
      expect(steps.at(-1)).toMatchObject({ kind: 'nothing', lifeOutcome: 'unknown' });
    });

    it('reports pending-manual from the one Motor read', async () => {
      routes[MOTOR_PATH] = sequence(motor('PENDING_MANUAL', null, { submittedAt: DELIVERED }));
      const steps: AttemptSettlementStep[] = [];

      run(steps, { reopened: true });
      await vi.advanceTimersByTimeAsync(1);

      expect(steps).toEqual([{ kind: 'correcting' }, { kind: 'pending-manual' }]);
      expect(calls(COINS_PATH)).toBe(0);
    });

    // 12:00:00Z is 09:00:00 in Buenos Aires, where Motor stamps its zoneless times.
    const SECONDS_AGO_MOTOR = '2026-10-30T08:59:55';
    const SECONDS_AGO_ZONED = '2026-10-30T11:59:55Z';
    const LONG_AGO_ZONED = '2026-10-27T12:58:00Z';

    const reopenWithMovementsLate = async (
      motorSubmittedAt: string,
      options: SettleOptions,
    ): Promise<AttemptSettlementStep[]> => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, { verdict: 'PASSED', submittedAt: motorSubmittedAt }),
      );
      routes[COINS_PATH] = sequence(page<BackendCoinsMovement>([]), page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps, options);
      await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS + 1);
      return steps;
    };

    it('waits for the rewards when the theoretical service says it was delivered seconds ago', async () => {
      // Motor's own time is far in the past here: the delivery time of the page is the one that counts.
      const steps = await reopenWithMovementsLate(DELIVERED, {
        reopened: true,
        deliveredAt: SECONDS_AGO_ZONED,
      });

      expect(calls(COINS_PATH)).toBe(2);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
    });

    it('waits when only Motor says it, reading its zoneless time as Buenos Aires time', async () => {
      const steps = await reopenWithMovementsLate(SECONDS_AGO_MOTOR, { reopened: true });

      expect(calls(COINS_PATH)).toBe(2);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
    });

    it('falls back to Motor when the page has no delivery time', async () => {
      const steps = await reopenWithMovementsLate(SECONDS_AGO_MOTOR, {
        reopened: true,
        deliveredAt: null,
      });

      expect(calls(COINS_PATH)).toBe(2);
      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 50 });
    });

    it('reads once for an old delivery, whichever service tells the time', async () => {
      // Delivered a minute ago in Buenos Aires: past the window, so no wait (read as UTC it would be 3 h).
      await reopenWithMovementsLate('2026-10-30T08:59:00', { reopened: true });

      expect(calls(COINS_PATH)).toBe(1);
    });

    it('reads once when the page says the delivery was long ago', async () => {
      await reopenWithMovementsLate(SECONDS_AGO_MOTOR, {
        reopened: true,
        deliveredAt: LONG_AGO_ZONED,
      });

      expect(calls(COINS_PATH)).toBe(1);
    });

    it('still waits when the attempt was delivered moments ago (a reload)', async () => {
      routes[MOTOR_PATH] = sequence(
        motor('COMPLETED', 12, { verdict: 'PASSED', submittedAt: '2026-10-30T11:59:55Z' }),
      );
      routes[COINS_PATH] = sequence(page<BackendCoinsMovement>([]), page([coin(ATTEMPT, 50)]));
      const steps: AttemptSettlementStep[] = [];

      run(steps, { reopened: true });
      await vi.advanceTimersByTimeAsync(SETTLEMENT_RETRY_MS + 1);

      expect(calls(COINS_PATH)).toBe(2);
      expect(steps).toMatchObject([
        { kind: 'correcting' },
        { kind: 'settling' },
        { kind: 'settled', coins: 50 },
      ]);
    });
  });
});

describe('verdictOf', () => {
  it('reads PASSED and FAILED, and never guesses a failure from anything else', () => {
    expect(verdictOf('PASSED')).toBe('passed');
    expect(verdictOf('FAILED')).toBe('failed');
    expect(verdictOf('PENDING')).toBe('unknown');
    expect(verdictOf(null)).toBe('unknown');
    expect(verdictOf(undefined)).toBe('unknown');
  });
});

describe('the delivery time of the ledger window', () => {
  it('reads a Motor time without a zone as UTC and keeps one with a zone', () => {
    expect(submittedInstant('2026-10-27T09:58:00')).toBe(Date.parse('2026-10-27T09:58:00Z'));
    expect(submittedInstant('2026-10-27T09:58:00-03:00')).toBe(Date.parse('2026-10-27T12:58:00Z'));
    expect(submittedInstant(null)).toBeNull();
    expect(submittedInstant('not a date')).toBeNull();
  });

  it('starts the reads two minutes before the delivery, or reads the newest pages without it', () => {
    expect(ledgerFrom({ submittedAt: '2026-10-27T09:58:00.250' } as MotorAttemptResult)).toBe(
      '2026-10-27T09:56:00.250Z',
    );
    expect(ledgerFrom({ submittedAt: null } as MotorAttemptResult)).toBeUndefined();
  });

  it('ends the reads after the latest of the delivery, the correction and the rectification', () => {
    // Read as Buenos Aires time (+3 h), plus the 15 s window and the 2 min margin.
    expect(
      ledgerTo({
        submittedAt: '2026-10-27T09:58:00',
        completedAt: '2026-10-27T09:58:05',
      } as MotorAttemptResult),
    ).toBe('2026-10-27T13:00:20.000Z');
    expect(
      ledgerTo({
        submittedAt: '2026-10-27T09:58:00',
        completedAt: null,
        rectification: { rectifiedAt: '2026-10-29T15:00:00' },
      } as MotorAttemptResult),
    ).toBe('2026-10-29T18:02:15.000Z');
    expect(
      ledgerTo({ submittedAt: null, completedAt: 'not a date' } as MotorAttemptResult),
    ).toBeUndefined();
  });
});

describe('motorDateTime', () => {
  it('writes the Buenos Aires zone on a zoneless Motor time and keeps one with a zone', () => {
    expect(motorDateTime('2026-10-27T09:58:00')).toBe('2026-10-27T09:58:00-03:00');
    expect(motorDateTime('2026-10-27T12:58:00Z')).toBe('2026-10-27T12:58:00Z');
    expect(motorDateTime(null)).toBeNull();
  });
});

describe('the delivery time that tells a recent delivery', () => {
  it('keeps the zone of the page time and reads a zoneless Motor time as Buenos Aires time', () => {
    expect(deliveryInstant('2026-10-27T12:58:00Z', null)).toBe(Date.parse('2026-10-27T12:58:00Z'));
    expect(deliveryInstant(null, '2026-10-27T09:58:00')).toBe(Date.parse('2026-10-27T12:58:00Z'));
    expect(deliveryInstant(undefined, '2026-10-27T09:58:00-03:00')).toBe(
      Date.parse('2026-10-27T12:58:00Z'),
    );
  });

  it('prefers the page time, skips one it cannot read, and is null without any', () => {
    expect(deliveryInstant('2026-10-27T12:58:00Z', '2026-01-01T00:00:00')).toBe(
      Date.parse('2026-10-27T12:58:00Z'),
    );
    expect(deliveryInstant('not a date', '2026-10-27T09:58:00')).toBe(
      Date.parse('2026-10-27T12:58:00Z'),
    );
    expect(deliveryInstant(null, null)).toBeNull();
  });
});

describe('pollUntil', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('emits the first accepted answer and stops asking', async () => {
    const read = vi.fn(sequence<number | undefined>(undefined, 1, 2));
    const answers: (number | undefined)[] = [];

    pollUntil(defer(read), value => value === 1).subscribe(value => answers.push(value));
    await vi.advanceTimersByTimeAsync(5 * SETTLEMENT_RETRY_MS);

    expect(answers).toEqual([1]);
    expect(read).toHaveBeenCalledTimes(2);
  });
});

describe('summarizeMovements', () => {
  it('sums only the entries of the attempt and reads its reversals', () => {
    const summary = summarizeMovements(
      [coin(ATTEMPT, 50), coin('other', 99), coin(ATTEMPT, -10, 'COINS_REVERSAL')],
      [life(ATTEMPT, -1, 'LIFE_REVERSAL'), life('other', -1)],
      ATTEMPT,
    );

    expect(summary).toEqual({ coins: 40, lives: -1, count: 3, coinEntries: 2, adjusted: true });
  });

  it('reads a grade rectification as an adjustment, in either ledger', () => {
    const coins = summarizeMovements(
      [coin(ATTEMPT, -10, 'CHALLENGE_ADJUSTMENT_DEBIT')],
      [],
      ATTEMPT,
    );
    const lives = summarizeMovements(
      [],
      [life(ATTEMPT, -1, 'CHALLENGE_LOSS_ADJUSTMENT_DEBIT')],
      ATTEMPT,
    );

    expect(coins.adjusted).toBe(true);
    expect(lives.adjusted).toBe(true);
  });

  describe('economic-breakdown integration', () => {
    it('builds settlement from ACCOUNTING breakdown without calling Accounting ledgers or account', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 25, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          of({
            attempt_id: ATTEMPT,
            source: 'ACCOUNTING',
            result_revision: null,
            settlement_status: 'SETTLED',
            reversed: false,
            lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: 'PASSED' },
            coins: { status: 'CONFIRMED', net_amount: 15 },
            items: {
              status: 'CONFIRMED',
              summary: [
                {
                  item_instance_id: 'it-1',
                  item_name: 'Escudo',
                  item_type: 'SHIELD',
                  item_effect: 'ABSORB_FAILURE',
                  icon_shape: 1,
                  icon_variant: 'gold',
                  net_charges_spent: 1,
                  remaining_uses_after: 1,
                  max_charges: 2,
                },
              ],
              entries: [],
            },
            account_now: {
              observed_at: '2026-11-12T20:00:00Z',
              current_lives: 2,
              reserved_lives: 0,
              max_lives: null,
              total_balance: 95,
            },
          }),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      const localReload = vi.fn();
      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: localReload } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(REWARD_ANIMATION_MS + 1);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        coins: 15,
        lives: 0,
        xp: 25,
        coinsStatus: 'CONFIRMED',
        livesStatus: 'CONFIRMED',
        itemsStatus: 'CONFIRMED',
        livesNow: 2,
        maxLives: null,
        breakdownSource: 'ACCOUNTING',
      });
      expect(localGet.mock.calls.filter(([url]) => url === COINS_PATH).length).toBe(0);
      expect(localGet.mock.calls.filter(([url]) => url === LIVES_PATH).length).toBe(0);
      expect(localGet.mock.calls.filter(([url]) => url === ACCOUNT_PATH).length).toBe(0);
      expect(localReload).toHaveBeenCalledTimes(1);
      vi.useRealTimers();
    });

    it('returns unconfirmed timeout without legacy inference when source is UNAVAILABLE or MISMATCH', async () => {
      for (const source of ['UNAVAILABLE', 'MISMATCH'] as const) {
        const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
          [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
          [BREAKDOWN_PATH]: (): Observable<unknown> =>
            of({
              attempt_id: ATTEMPT,
              source,
              result_revision: 1,
              settlement_status: null,
              reversed: null,
              lives: null,
              coins: null,
              items: null,
              account_now: null,
            }),
        };
        const localGet = vi.fn((path: string, options?: RequestOptions) => {
          const route = localRoutes[path];
          return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
        });

        TestBed.resetTestingModule();
        vi.useFakeTimers();
        TestBed.configureTestingModule({
          providers: [
            { provide: HttpGenericService, useValue: { get: localGet } },
            { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
          ],
        });
        const localService = TestBed.inject(AttemptSettlementService);
        const steps: AttemptSettlementStep[] = [];
        localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
        await vi.advanceTimersByTimeAsync(0);

        expect(steps.at(-1)).toMatchObject({ kind: 'timeout', reason: 'unconfirmed' });
        expect(localGet.mock.calls.filter(([url]) => url === COINS_PATH).length).toBe(0);
        expect(localGet.mock.calls.filter(([url]) => url === LIVES_PATH).length).toBe(0);
        expect(localGet.mock.calls.filter(([url]) => url === ACCOUNT_PATH).length).toBe(0);
        vi.useRealTimers();
      }
    });

    it('falls back to legacy ledgers on 404 from economic-breakdown', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10)),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          throwError(() => new HttpErrorResponse({ status: 404, statusText: 'Not Found' })),
        [COINS_PATH]: () => of(page([coin(ATTEMPT, 30)])),
        [LIVES_PATH]: () => of(page<BackendLivesMovement>([])),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      const localReload = vi.fn();
      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: localReload } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(REWARD_ANIMATION_MS + 1);

      expect(steps.at(-1)).toMatchObject({ kind: 'settled', coins: 30 });
      expect(localGet.mock.calls.filter(([url]) => url === COINS_PATH).length).toBe(1);
      expect(localReload).toHaveBeenCalledTimes(1);
      vi.useRealTimers();
    });

    it('preserves UNKNOWN blocks as null (never 0) and confirmed 0 as 0', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          of({
            attempt_id: ATTEMPT,
            source: 'ACCOUNTING',
            result_revision: null,
            settlement_status: 'SETTLED',
            reversed: false,
            lives: { status: 'UNKNOWN', net_life_delta: null, life_reason: null },
            coins: { status: 'UNKNOWN', net_amount: null },
            items: { status: 'UNKNOWN', summary: null, entries: null },
            account_now: null,
          }),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        coins: null,
        lives: null,
        livesDelta: null,
        lifeOutcome: 'unknown',
        coinsUnavailable: true,
        coinsStatus: 'UNKNOWN',
        livesStatus: 'UNKNOWN',
        itemsStatus: 'UNKNOWN',
      });
      expect((steps.at(-1) as { breakdownItems?: unknown }).breakdownItems).toBeUndefined();

      localRoutes[BREAKDOWN_PATH] = (): Observable<unknown> =>
        of({
          attempt_id: ATTEMPT,
          source: 'ACCOUNTING',
          result_revision: null,
          settlement_status: 'SETTLED',
          reversed: false,
          lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
          coins: { status: 'CONFIRMED', net_amount: 0 },
          items: { status: 'CONFIRMED', summary: [], entries: [] },
          account_now: null,
        });
      localRoutes[MOTOR_PATH] = sequence(motor('COMPLETED', 0, { verdict: 'PASSED' }));

      const zeroSteps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => zeroSteps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(zeroSteps.at(-1)).toMatchObject({
        kind: 'nothing',
        coinsStatus: 'CONFIRMED',
        livesStatus: 'CONFIRMED',
        livesDelta: 0,
        itemsStatus: 'CONFIRMED',
      });
      vi.useRealTimers();
    });

    it('polls PENDING_CLOSURE without calling Accounting ledgers', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: sequence(
          {
            attempt_id: ATTEMPT,
            source: 'PENDING_CLOSURE',
            result_revision: null,
            settlement_status: null,
            reversed: null,
            lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
            coins: { status: 'PENDING', net_amount: null },
            items: { status: 'PENDING', summary: null, entries: null },
            account_now: null,
          },
          {
            attempt_id: ATTEMPT,
            source: 'ACCOUNTING',
            result_revision: null,
            settlement_status: 'SETTLED',
            reversed: false,
            lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
            coins: { status: 'CONFIRMED', net_amount: 20 },
            items: { status: 'CONFIRMED', summary: [], entries: [] },
            account_now: null,
          },
        ),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(500);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        coins: 20,
        lives: 0,
        breakdownSource: 'ACCOUNTING',
      });
      expect(localGet.mock.calls.filter(([url]) => url === COINS_PATH).length).toBe(0);
      expect(localGet.mock.calls.filter(([url]) => url === LIVES_PATH).length).toBe(0);
      expect(localGet.mock.calls.filter(([url]) => url === ACCOUNT_PATH).length).toBe(0);
      vi.useRealTimers();
    });

    it('keeps confirmed lives when the wait ends only on pending coins', async () => {
      const coinsPending = {
        attempt_id: ATTEMPT,
        source: 'ACCOUNTING',
        result_revision: null,
        settlement_status: 'PENDING',
        reversed: false,
        lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: 'PASSED' },
        coins: { status: 'PENDING', net_amount: null },
        items: { status: 'CONFIRMED', summary: [], entries: [] },
        account_now: null,
      };
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> => of(coinsPending),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(10_000);

      const last = steps.at(-1) as { coinsStatus?: string; lifeOutcomeState?: { kind: string } };
      expect(last.coinsStatus).toBe('PENDING');
      // Lives were settled in the last answer: the pending coins do not turn them into a timeout.
      expect(last.lifeOutcomeState?.kind).toBe('confirmed');
      vi.useRealTimers();
    });

    it('marks PENDING_CLOSURE with masked score/verdict as RESULTS_HIDDEN instead of timeout', async () => {
      const pendingClosure = {
        attempt_id: ATTEMPT,
        source: 'PENDING_CLOSURE',
        result_revision: null,
        settlement_status: null,
        reversed: null,
        lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
        coins: { status: 'PENDING', net_amount: null },
        items: { status: 'PENDING', summary: null, entries: null },
        account_now: null,
      };
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', null, { score: null, verdict: null })),
        [BREAKDOWN_PATH]: (): Observable<unknown> => of(pendingClosure),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(10_000);

      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        lifeOutcomeState: {
          kind: 'pending',
          status: 'PENDING',
          pendingReason: 'RESULTS_HIDDEN',
        },
      });
      vi.useRealTimers();
    });

    it('marks adjusted true when settlement_status is RECTIFIED even with reversed false', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          of({
            attempt_id: ATTEMPT,
            source: 'ACCOUNTING',
            result_revision: null,
            settlement_status: 'RECTIFIED',
            reversed: false,
            lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
            coins: { status: 'CONFIRMED', net_amount: 10 },
            items: { status: 'CONFIRMED', summary: [], entries: [] },
            account_now: null,
          }),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });
      const localReload = vi.fn();

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: localReload } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(REWARD_ANIMATION_MS + 1);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        adjusted: true,
        breakdownSource: 'ACCOUNTING',
      });
      expect(localReload).toHaveBeenCalledTimes(1);
      vi.useRealTimers();
    });

    it('settles historical UNKNOWN with result_revision null even when Motor has resultRevision, without polling or fabricating zeros', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED', resultRevision: 2 })),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          of({
            attempt_id: ATTEMPT,
            source: 'ACCOUNTING',
            result_revision: null,
            settlement_status: 'SETTLED',
            reversed: false,
            lives: { status: 'UNKNOWN', net_life_delta: null, life_reason: null },
            coins: { status: 'UNKNOWN', net_amount: null },
            items: { status: 'UNKNOWN', summary: null, entries: null },
            account_now: null,
          }),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(steps.at(-1)).toMatchObject({
        kind: 'settled',
        coins: null,
        lives: null,
        coinsStatus: 'UNKNOWN',
        livesStatus: 'UNKNOWN',
        itemsStatus: 'UNKNOWN',
        breakdownSource: 'ACCOUNTING',
      });
      expect(localGet.mock.calls.filter(([url]) => url === BREAKDOWN_PATH).length).toBe(1);
      vi.useRealTimers();
    });

    it('propagates retryable: false when economic-breakdown is rejected as invalid-payload', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> => of({ invalid: true }),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        lifeOutcomeState: {
          kind: 'rejected',
          reason: 'invalid-payload',
          retryable: false,
        },
      });
      vi.useRealTimers();
    });

    it('keeps retryable: true when economic-breakdown fails with a server error', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          throwError(
            () => new HttpErrorResponse({ status: 503, statusText: 'Service Unavailable' }),
          ),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        lifeOutcomeState: {
          kind: 'error',
          statusCode: 503,
          retryable: true,
        },
      });
      vi.useRealTimers();
    });

    it('propagates unavailable forbidden with retryable: false', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          throwError(() => new HttpErrorResponse({ status: 403, statusText: 'Forbidden' })),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        lifeOutcomeState: {
          kind: 'unavailable',
          reason: 'forbidden',
          retryable: false,
        },
      });
      vi.useRealTimers();
    });

    it('propagates unavailable unimplemented with retryable: true', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence(motor('COMPLETED', 10, { verdict: 'PASSED' })),
        [BREAKDOWN_PATH]: (): Observable<unknown> =>
          throwError(() => new HttpErrorResponse({ status: 501, statusText: 'Not Implemented' })),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService.settle(COURSE, CHALLENGE, ATTEMPT).subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        lifeOutcomeState: {
          kind: 'unavailable',
          reason: 'unimplemented',
          retryable: true,
        },
      });
      vi.useRealTimers();
    });

    it('propagates stale-revision on a single-read reopened attempt', async () => {
      const localRoutes: Record<string, (options?: RequestOptions) => Observable<unknown>> = {
        [MOTOR_PATH]: sequence({
          ...motor('COMPLETED', 10, { verdict: 'PASSED' }),
          resultRevision: 2,
        }),
        [BREAKDOWN_PATH]: sequence({
          attempt_id: ATTEMPT,
          source: 'ACCOUNTING',
          settlement_status: 'SETTLED',
          reversed: false,
          result_revision: 1,
          lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
          coins: { status: 'CONFIRMED', net_amount: 10 },
          items: { status: 'CONFIRMED', summary: [], entries: [] },
          account_now: null,
        }),
      };
      const localGet = vi.fn((path: string, options?: RequestOptions) => {
        const route = localRoutes[path];
        return route ? route(options) : throwError(() => new Error(`unexpected ${path}`));
      });

      TestBed.resetTestingModule();
      vi.useFakeTimers();
      TestBed.configureTestingModule({
        providers: [
          { provide: HttpGenericService, useValue: { get: localGet } },
          { provide: AccountingService, useValue: { userAccounting: { reload: vi.fn() } } },
        ],
      });
      const localService = TestBed.inject(AttemptSettlementService);
      const steps: AttemptSettlementStep[] = [];
      localService
        .settle(COURSE, CHALLENGE, ATTEMPT, {
          reopened: true,
          deliveredAt: '2026-01-01T00:00:00Z',
        })
        .subscribe(step => steps.push(step));
      await vi.advanceTimersByTimeAsync(0);

      expect(steps.at(-1)).toMatchObject({
        kind: 'timeout',
        reason: 'unconfirmed',
        lifeOutcomeState: {
          kind: 'stale-revision',
          attemptId: ATTEMPT,
          expectedRevision: 2,
          actualRevision: 1,
          retryable: true,
        },
      });
      vi.useRealTimers();
    });
  });
});
