import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { SETTLEMENT_ASKS, SETTLEMENT_RETRY_MS } from './settlement-polling';
import {
  NodeFeedbackService,
  itemWasUsed,
  itemRecapItems,
  officialScoreOf,
  shownGradeOf,
  type AttemptFeedbackSummary,
} from './node-feedback.service';

describe('officialScoreOf', () => {
  it('takes the grade Motor kept on 100, or with no scale said', () => {
    expect(officialScoreOf({ score: 83, maxScore: 100 })).toBe(83);
    expect(officialScoreOf({ score: 83 })).toBe(83);
  });

  it('gives none while the grade is hidden or on another scale', () => {
    expect(officialScoreOf({ score: null })).toBeNull();
    expect(officialScoreOf(null)).toBeNull();
    expect(officialScoreOf({ score: 8, maxScore: 10 })).toBeNull();
  });
});

describe('shownGradeOf', () => {
  it("takes Motor's grade while it is the rounding of the attempt's own", () => {
    expect(shownGradeOf(83, 83.34)).toBe(83);
    expect(shownGradeOf(84, 83.5)).toBe(84);
  });

  it("keeps the attempt's own grade when Motor's is stale after a rectification", () => {
    expect(shownGradeOf(60, 85)).toBe(85);
    expect(shownGradeOf(85, 84)).toBe(84);
  });

  it('falls back to whichever grade there is', () => {
    expect(shownGradeOf(null, 83.34)).toBe(83.34);
    expect(shownGradeOf(undefined, null)).toBeNull();
    expect(shownGradeOf(83, null)).toBe(83);
  });
});

describe('itemWasUsed', () => {
  const shield = { itemInstanceId: 'shield-1', itemEffect: 'ABSORB_FAILURE' };
  const boost = { itemInstanceId: 'boost-1', itemEffect: 'BOOST_XP' };
  const consumedIds = ['shield-1', 'boost-1'];

  it('keeps the shield of a passed attempt, though Motor lists it as consumed', () => {
    const result = { verdict: 'PASSED', consumedItemIds: consumedIds };
    expect(itemWasUsed(result, shield)).toBe(false);
    expect(itemWasUsed(result, boost)).toBe(true);
  });

  it('keeps a consumed XP boost with zero bonus in the recap', () => {
    const items = itemRecapItems(
      {
        feedbackState: 'AVAILABLE',
        summaryItems: [],
        result: {
          verdict: 'PASSED',
          reservedItems: [boost],
          consumedItemIds: ['boost-1'],
          experienceBreakdown: { modifiers: [{ type: 'ITEM_XP_BOOST', bonusXp: 0 }] },
        },
      },
      null,
    );
    expect(items[0].used).toBe(true);
    expect(items[0].bonusXp).toBe(0);
  });

  it('spends the shield of a failed attempt', () => {
    expect(itemWasUsed({ verdict: 'FAILED', consumedItemIds: consumedIds }, shield)).toBe(true);
  });

  it('never counts an item out of the consumed list', () => {
    expect(itemWasUsed({ verdict: 'FAILED', consumedItemIds: [] }, shield)).toBe(false);
  });
});

/** A summary whose attempt reserved one shield, consumed or not. */
const shieldSummary = (consumed: boolean): Record<string, unknown> => ({
  feedback_state: 'NOT_PRACTICAL',
  summary_items: [],
  result: {
    reserved_items: [{ item_instance_id: 'shield-1', item_effect: 'ABSORB_FAILURE' }],
    consumed_item_ids: consumed ? ['shield-1'] : [],
  },
});

/** The newest own attempts, with the finished one settled by Accounting or not yet. */
const ownAttempts = (settled: boolean): Record<string, unknown> => ({
  content: [
    {
      detail: {
        attempt_id: 'attempt-1',
        accounting_settlement: settled ? { event_id: 'event-1' } : null,
        accounting_rejection: null,
      },
    },
  ],
});

const ATTEMPTS_URL = '/api/engine-challenge/attempts/me?page=0&size=48';
const SUMMARY_URL = '/api/engine-challenge/attempts/attempt-1/summary';

describe('NodeFeedbackService', () => {
  let service: NodeFeedbackService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    });
    service = TestBed.inject(NodeFeedbackService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads a counted attempt and its summary with the active language and no mutations', async () => {
    const countedPromise = new Promise<unknown>(resolve =>
      service.countedAttempt('course-1', 'node-1', 'challenge-1').subscribe(resolve),
    );
    const countedRequest = http.expectOne(
      '/api/engine-challenge/courses/course-1/students/me/nodes/node-1/challenges/challenge-1/counted-attempt',
    );
    expect(countedRequest.request.method).toBe('GET');
    countedRequest.flush({
      state: 'COUNTED',
      counted_attempt_id: 'attempt-1',
      counted_score: 82,
      verdict: 'PASSED',
      attempts_left: 1,
    });
    await expect(countedPromise).resolves.toEqual({
      state: 'COUNTED',
      countedAttemptId: 'attempt-1',
      countedScore: 82,
      verdict: 'PASSED',
      attemptsLeft: 1,
    });

    const summaryPromise = new Promise<unknown>(resolve =>
      service.summary('attempt-1').subscribe(resolve),
    );
    const summaryRequest = http.expectOne('/api/engine-challenge/attempts/attempt-1/summary');
    expect(summaryRequest.request.method).toBe('GET');
    expect(summaryRequest.request.headers.get('Accept-Language')).toBe('es');
    summaryRequest.flush({
      feedback_state: 'AVAILABLE',
      summary_items: [
        { severity: 'warning', message: 'Revisar', code: 'R1', file: 'main.java', line: 4 },
      ],
    });
    await expect(summaryPromise).resolves.toEqual({
      feedbackState: 'AVAILABLE',
      summaryItems: [
        { severity: 'warning', message: 'Revisar', code: 'R1', file: 'main.java', line: 4 },
      ],
    });
  });

  describe('attemptDelivered', () => {
    const page = (status: string): object => ({
      content: [{ detail: { attempt_id: 'attempt-1', status } }],
    });
    const delivered = (
      respond: (request: ReturnType<HttpTestingController['expectOne']>) => void,
    ): Promise<boolean> =>
      new Promise<boolean>(resolve => {
        service.attemptDelivered('attempt-1').subscribe(resolve);
        respond(http.expectOne(ATTEMPTS_URL));
      });

    it('tells a delivered attempt from one the student left open', async () => {
      expect(await delivered(request => request.flush(page('SUBMITTED')))).toBe(true);
      expect(await delivered(request => request.flush(page('COMPLETED')))).toBe(true);
      expect(await delivered(request => request.flush(page('STARTED')))).toBe(false);
      expect(await delivered(request => request.flush(page('PROVISIONING')))).toBe(false);
    });

    it('says no when the attempt is not among the newest or the read fails', async () => {
      expect(await delivered(request => request.flush({ content: [] }))).toBe(false);
      expect(
        await delivered(request =>
          request.flush('down', { status: 503, statusText: 'Unavailable' }),
        ),
      ).toBe(false);
    });
  });

  describe('settledSummary', () => {
    afterEach(() => vi.useRealTimers());

    it('answers the first summary when every reserved item is already in the consumed list', async () => {
      const summary = new Promise<unknown>(resolve =>
        service.settledSummary('attempt-1').subscribe(resolve),
      );
      http.expectOne(SUMMARY_URL).flush(shieldSummary(true));
      const result = (await summary) as AttemptFeedbackSummary;
      expect(result.result?.consumedItemIds).toEqual(['shield-1']);
    });

    it('waits for the settlement of Accounting and reads the summary again: a spent shield is not shown as unused', async () => {
      vi.useFakeTimers();
      let result: AttemptFeedbackSummary | undefined;
      service.settledSummary('attempt-1').subscribe(value => (result = value));
      http.expectOne(SUMMARY_URL).flush(shieldSummary(false));

      await vi.advanceTimersByTimeAsync(0);
      http.expectOne(ATTEMPTS_URL).flush(ownAttempts(false));
      expect(result).toBeUndefined();

      await vi.advanceTimersByTimeAsync(1000);
      http.expectOne(ATTEMPTS_URL).flush(ownAttempts(true));
      http.expectOne(SUMMARY_URL).flush(shieldSummary(true));
      expect(result?.result?.consumedItemIds).toEqual(['shield-1']);
      expect(result?.itemsPending).toBeUndefined();
    });

    it('marks the items as pending when the window ends before Accounting settles the attempt', async () => {
      vi.useFakeTimers();
      let result: AttemptFeedbackSummary | undefined;
      service.settledSummary('attempt-1').subscribe(value => (result = value));
      http.expectOne(SUMMARY_URL).flush(shieldSummary(false));

      for (let ask = 0; ask < SETTLEMENT_ASKS; ask++) {
        await vi.advanceTimersByTimeAsync(ask === 0 ? 0 : SETTLEMENT_RETRY_MS);
        http.expectOne(ATTEMPTS_URL).flush(ownAttempts(false));
      }
      expect(result).toBeUndefined();

      http.expectOne(SUMMARY_URL).flush(shieldSummary(false));
      expect(result?.itemsPending).toBe(true);
      expect(result?.result?.consumedItemIds ?? []).toEqual([]);
    });
  });

  it('reads the summary quietly, keeping the language, for a screen that shows the failure', () => {
    service.summary('attempt-1', { quiet: true }).subscribe();
    service.summary('attempt-2').subscribe();

    const quiet = http.expectOne('/api/engine-challenge/attempts/attempt-1/summary');
    const loud = http.expectOne('/api/engine-challenge/attempts/attempt-2/summary');
    expect(quiet.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(quiet.request.headers.get('Accept-Language')).toBe('es');
    expect(loud.request.context.get(SKIP_ERROR_TOAST)).toBe(false);
    expect(loud.request.headers.get('Accept-Language')).toBe('es');
    quiet.flush({ feedback_state: 'AVAILABLE', summary_items: [] });
    loud.flush({ feedback_state: 'AVAILABLE', summary_items: [] });
  });
});
