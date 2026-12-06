import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  ParamMap,
  Router,
  convertToParamMap,
  provideRouter,
} from '@angular/router';

import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { RegionalFormatService } from '../../../../../../core/format';
import { ToastService } from '../../../../../../core/services/toast.service';
import { CohortParticipant } from '../../../../../courses/data-access/cohort-participant.models';
import { CohortRosterService } from '../../../../../courses/data-access/cohort-roster.service';

import {
  CreateRetestRequest,
  RetestBatch,
  RetestCandidate,
  RetestItem,
  RetestSummary,
} from '../../data-access/challenge-retest.models';
import { ChallengeRetestService } from '../../data-access/challenge-retest.service';
import { ChallengeRetestPageComponent } from './challenge-retest-page.component';

const CHALLENGE = 'challenge-1';
const POLL_MS = 3000;
const IDLE_POLL_MS = 20000;

const candidate = (
  attemptId: string,
  overrides: Partial<RetestCandidate> = {},
): RetestCandidate => ({
  attemptId,
  studentId: `student-${attemptId}`,
  gradingKind: 'ENGINE',
  courseCohortId: null,
  submittedSha: 'a'.repeat(40),
  testsShaUsed: null,
  currentQuality: 60,
  currentRevision: 1,
  outdated: false,
  eligible: true,
  skipReason: null,
  rubricOutdated: false,
  ...overrides,
});

const summary = (overrides: Partial<RetestSummary> = {}): RetestSummary => ({
  total: 2,
  waiting: 0,
  running: 0,
  ready: 2,
  rising: 2,
  falling: 0,
  unchanged: 0,
  noLongerCompiling: 0,
  failed: 0,
  skipped: 0,
  firstGraded: 0,
  awaitingAi: 0,
  aiCalls: 0,
  finished: true,
  ...overrides,
});

const batch = (overrides: Partial<RetestBatch> = {}): RetestBatch => ({
  batchId: 'batch-1',
  challengeId: CHALLENGE,
  testsSha: 'c'.repeat(40),
  reason: 'Fixed case 3',
  llmPolicy: 'KEEP',
  rubricMode: 'PINNED',
  requestedByUserId: 'professor-1',
  requestedAt: '2026-10-30T12:00:00Z',
  confirmedByUserId: null,
  confirmedAt: null,
  summary: summary(),
  items: [],
  ...overrides,
});

/**
 * A batch as the deployed backend sends an open one: `confirmed_at` and `confirmed_by_user_id` are absent
 * instead of null, and so is every other nullable field it omits.
 */
const wireOpenBatch = (overrides: Partial<RetestBatch> = {}): RetestBatch => {
  const value = { ...batch(overrides) } as Record<string, unknown>;
  if (value['confirmedAt'] == null) {
    delete value['confirmedAt'];
  }
  if (value['confirmedByUserId'] == null) {
    delete value['confirmedByUserId'];
  }
  return value as unknown as RetestBatch;
};

const item = (overrides: Partial<RetestItem> = {}): RetestItem => ({
  attemptId: 'attempt-1',
  gradingKind: 'ENGINE',
  status: 'DISPATCHED',
  reasonCode: null,
  previousQuality: 60,
  previousRevision: 1,
  runStatus: 'COMPLETED',
  proposedQuality: 80,
  change: 'UP',
  regradeId: null,
  adjustmentId: null,
  aiState: null,
  aiCalls: null,
  failureDetail: null,
  ...overrides,
});

/** The protected members the specs drive, as the template does. */
interface PageInternals {
  readonly reason: { set(value: string): void };
  readonly planText: () => string;
  readonly selected: () => ReadonlySet<string>;
  readonly excluded: { set(value: ReadonlySet<string>): void };
  readonly batch: { set(value: RetestBatch | null): void; (): RetestBatch | null };
  readonly failure: () => string | null;
  readonly pollFailed: () => boolean;
  readonly loadFailed: () => boolean;
  readonly candidates: () => readonly RetestCandidate[];
  readonly confirmResult: () => string;
  readonly selectedCount: () => string;
  readonly liveStatus: () => string;
  readonly batches: () => readonly RetestBatch[];
  loadCandidates(): void;
  selectOutdated(): void;
  clearSelection(): void;
  request(): void;
  retryItem(attemptId: string): void;
  confirm(): void;
  openFromList(batchId: string): void;
  backToCandidates(): void;
}

describe('ChallengeRetestPageComponent', () => {
  let fixture: ComponentFixture<ChallengeRetestPageComponent>;
  let page: PageInternals;
  let service: {
    candidates: ReturnType<typeof vi.fn>;
    batches: ReturnType<typeof vi.fn>;
    request: ReturnType<typeof vi.fn>;
    batch: ReturnType<typeof vi.fn>;
    plan: ReturnType<typeof vi.fn>;
    retry: ReturnType<typeof vi.fn>;
    confirm: ReturnType<typeof vi.fn>;
    gradeReview: ReturnType<typeof vi.fn>;
  };
  let toast: { success: ReturnType<typeof vi.fn> };
  let queryParams: BehaviorSubject<ParamMap>;
  let route: {
    snapshot: { queryParamMap: ParamMap };
    queryParamMap: BehaviorSubject<ParamMap>;
    parent: null;
  };
  let router: Router;

  function setQuery(params: Record<string, string>): void {
    const map = convertToParamMap(params);
    route.snapshot.queryParamMap = map;
    queryParams.next(map);
  }

  function create(): void {
    fixture = TestBed.createComponent(ChallengeRetestPageComponent);
    fixture.componentRef.setInput('challengeId', CHALLENGE);
    fixture.detectChanges();
    page = fixture.componentInstance as unknown as PageInternals;
  }

  beforeEach(() => {
    vi.useFakeTimers();
    toast = { success: vi.fn() };
    const initialQuery = convertToParamMap({});
    queryParams = new BehaviorSubject(initialQuery);
    route = {
      snapshot: { queryParamMap: initialQuery },
      queryParamMap: queryParams,
      parent: null,
    };
    service = {
      candidates: vi.fn(() =>
        of({
          candidates: [
            candidate('a1', { outdated: true }),
            candidate('a2', { rubricOutdated: true }),
            candidate('a3', {
              outdated: true,
              eligible: false,
              skipReason: 'ADJUSTED_BY_PROFESSOR',
            }),
            candidate('a4'),
          ],
        }),
      ),
      batches: vi.fn(() => of({ batches: [] })),
      request: vi.fn(() => of(batch({ summary: null }))),
      batch: vi.fn(() => of(batch())),
      plan: vi.fn(() =>
        of({
          publishedRevision: 3,
          outdated: 2,
          sandboxOnly: 1,
          mayNeedAi: 1,
          maxAiCalls: 2,
          skippedByReason: {},
        }),
      ),
      retry: vi.fn(() => of(batch())),
      confirm: vi.fn(() => of(batch({ confirmedAt: '2026-10-30T13:00:00Z' }))),
      gradeReview: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: ActivatedRoute, useValue: route },
        provideSpanishI18n(),
        { provide: ChallengeRetestService, useValue: service },
        { provide: ToastService, useValue: toast },
        {
          provide: RegionalFormatService,
          useValue: {
            date: (): string => '30/10/2026',
            dateTime: (): string => '30/10/2026 09:00',
            timeWithSeconds: (): string => '09:00:05',
          },
        },
        {
          provide: CohortRosterService,
          useValue: { students: vi.fn((): Observable<CohortParticipant[]> => of([])) },
        },
      ],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
  });

  afterEach(() => {
    fixture?.destroy();
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  it('reads the attempts of the challenge when it opens', () => {
    create();

    expect(service.candidates).toHaveBeenCalledWith(CHALLENGE);
  });

  it('clears the failure of a read that failed when the retry reads the attempts', () => {
    service.candidates.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    create();
    expect(page.failure()).toBe('challengeRetest.candidates.loadFailed');

    page.loadCandidates();

    expect(page.failure()).toBeNull();
    expect(page.loadFailed()).toBe(false);
    expect(page.candidates().length).toBe(4);
  });

  it('selects only the eligible attempts graded with an older version of the tests or of the rubric', () => {
    create();

    page.selectOutdated();
    expect([...page.selected()].sort()).toEqual(['a1', 'a2']);

    page.clearSelection();
    expect(page.selected().size).toBe(0);
  });

  it('counts the selection in the singular and in the plural', () => {
    service.candidates.mockReturnValueOnce(
      of({ candidates: [candidate('a1', { outdated: true })] }),
    );
    create();
    page.selectOutdated();
    expect(page.selectedCount()).toBe('1 elegido');

    page.loadCandidates();
    page.selectOutdated();
    expect(page.selectedCount()).toBe('2 elegidos');
  });

  it('asks for a batch without a reason, which is optional', () => {
    create();

    page.request();

    const [, body] = service.request.mock.calls[0] as [string, CreateRetestRequest, string];
    expect(body.reason).toBeUndefined();
  });

  it('asks for the chosen attempts and the reason the professor wrote', () => {
    create();
    page.selectOutdated();
    page.reason.set('  Fixed case 3  ');

    page.request();

    const [challengeId, body] = service.request.mock.calls[0] as [
      string,
      CreateRetestRequest,
      string,
    ];
    expect(challengeId).toBe(CHALLENGE);
    expect(body).toEqual({ attemptIds: ['a1', 'a2'], reason: 'Fixed case 3' });
  });

  it('asks for every outdated attempt when none is chosen', () => {
    create();
    page.reason.set('Fixed case 3');

    page.request();

    const [, body] = service.request.mock.calls[0] as [string, CreateRetestRequest, string];
    expect(body.attemptIds).toBeUndefined();
    expect(Object.keys(body)).not.toContain('llmPolicy');
    expect(Object.keys(body)).not.toContain('rubricMode');
  });

  it('shows what the system decided, with no switch and no step to authorize the AI', () => {
    create();
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(service.plan).toHaveBeenCalledWith(CHALLENGE);
    expect(page.planText()).toContain('versión 3');
    expect(page.planText()).toContain('sandbox');
    expect(page.planText()).toContain('2 llamadas');
    expect(root.querySelectorAll('generic-switch').length).toBe(0);
    expect(root.textContent).not.toContain('Autorizar');
  });

  it('reuses the idempotency key for a retry of the same intention and takes a new one when it changes', () => {
    create();
    page.reason.set('Fixed case 3');
    service.request
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));

    page.request();
    page.request();
    page.reason.set('Another reason');
    page.request();

    const keys = service.request.mock.calls.map(call => (call as [string, unknown, string])[2]);
    expect(keys[0]).toBe(keys[1]);
    expect(keys[2]).not.toBe(keys[0]);
  });

  it('takes a new idempotency key once a batch was created for the same intention', () => {
    create();
    page.reason.set('Fixed case 3');

    page.request();
    page.batch.set(null);
    page.request();

    const keys = service.request.mock.calls.map(call => (call as [string, unknown, string])[2]);
    expect(keys[1]).not.toBe(keys[0]);
  });

  it('explains a conflict and a missing challenge instead of a generic failure', () => {
    create();
    page.reason.set('Fixed case 3');

    service.request.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));
    page.request();
    expect(page.failure()).toBe('challengeRetest.request.conflict');

    service.request.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
    page.request();
    expect(page.failure()).toBe('challengeRetest.request.notFound');

    service.request.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    page.request();
    expect(page.failure()).toBe('challengeRetest.request.failed');
  });

  it('reads the batch often while it runs, slowly while it waits for the professor', async () => {
    const running = batch({ summary: summary({ running: 1, finished: false }) });
    service.batch
      .mockReturnValueOnce(of(running))
      .mockReturnValueOnce(of(running))
      .mockReturnValue(of(batch()));
    create();
    page.reason.set('Fixed case 3');

    page.request();
    await vi.advanceTimersByTimeAsync(0);
    await vi.advanceTimersByTimeAsync(POLL_MS);
    await vi.advanceTimersByTimeAsync(POLL_MS);
    const readsWhenFinished = service.batch.mock.calls.length;
    await vi.advanceTimersByTimeAsync(POLL_MS * 5);

    expect(readsWhenFinished).toBe(3);
    expect(service.batch.mock.calls.length).toBe(readsWhenFinished);

    await vi.advanceTimersByTimeAsync(IDLE_POLL_MS);
    expect(service.batch.mock.calls.length).toBe(readsWhenFinished + 1);
  });

  it('stops reading a batch once it is confirmed', async () => {
    service.batch.mockReturnValue(of(batch({ confirmedAt: '2026-10-30T13:00:00Z' })));
    create();
    page.reason.set('Fixed case 3');

    page.request();
    await vi.advanceTimersByTimeAsync(0);
    const reads = service.batch.mock.calls.length;
    await vi.advanceTimersByTimeAsync(IDLE_POLL_MS * 3);

    expect(service.batch.mock.calls.length).toBe(reads);
  });

  it('keeps the last batch when a read fails, says so and recovers by itself', async () => {
    const running = batch({ summary: summary({ running: 1, finished: false }) });
    service.batch
      .mockReturnValueOnce(of(running))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 502 })))
      .mockReturnValue(of(running));
    create();
    page.reason.set('Fixed case 3');

    page.request();
    await vi.advanceTimersByTimeAsync(0);
    await vi.advanceTimersByTimeAsync(POLL_MS);

    expect(page.pollFailed()).toBe(true);
    expect(page.batch()?.batchId).toBe('batch-1');
    expect(page.failure()).toBeNull();

    await vi.advanceTimersByTimeAsync(POLL_MS * 2);

    expect(page.pollFailed()).toBe(false);
  });

  it('keeps polling an open batch that arrived without confirmed_at while the AI is scoring', async () => {
    const aiRunning = wireOpenBatch({
      summary: summary({ finished: true }),
      items: [item({ aiState: 'RUNNING' })],
    });
    const finished = wireOpenBatch({ summary: summary({ finished: true }) });
    service.batch.mockReturnValueOnce(of(aiRunning)).mockReturnValue(of(finished));
    create();
    page.reason.set('Fixed case 3');

    page.request();
    await vi.advanceTimersByTimeAsync(0);
    expect(service.batch).toHaveBeenCalledTimes(1);

    await vi.advanceTimersByTimeAsync(POLL_MS);
    expect(service.batch).toHaveBeenCalledTimes(2);
    expect(page.batch()?.summary?.finished).toBe(true);

    await vi.advanceTimersByTimeAsync(POLL_MS * 4);
    expect(service.batch).toHaveBeenCalledTimes(2);
  });

  it('says the grade is coming while the AI scores and shows it when it finishes', async () => {
    const aiRunning = wireOpenBatch({
      summary: summary({ finished: true }),
      items: [
        item({
          attemptId: 'a1',
          aiState: 'RUNNING',
          proposedQuality: null,
          change: 'UNKNOWN',
        }),
      ],
    });
    const scored = wireOpenBatch({
      summary: summary({ finished: true }),
      items: [
        item({
          attemptId: 'a1',
          aiState: 'READY',
          proposedQuality: 33.89,
          change: 'DOWN',
        }),
      ],
    });
    service.batch.mockReturnValueOnce(of(aiRunning)).mockReturnValue(of(scored));
    create();
    page.reason.set('Fixed case 3');

    page.request();
    await vi.advanceTimersByTimeAsync(0);
    fixture.detectChanges();
    const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text()).toContain('Esperando el resultado');
    expect(text()).toContain('La IA está puntuando');

    await vi.advanceTimersByTimeAsync(POLL_MS);
    fixture.detectChanges();

    expect(text()).toContain('33.89');
    expect(text()).not.toContain('Esperando el resultado');
  });

  it('tells a read-only teacher that acting on the batch is up to a professor of the cohort', () => {
    create();
    page.batch.set(batch());
    service.confirm.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403 })));

    page.confirm();

    expect(page.failure()).toBe('challengeRetest.request.forbidden');
  });

  it('does not confirm a finished batch while the AI is still scoring an attempt', () => {
    create();
    page.batch.set(batch({ items: [item({ aiState: 'RUNNING' })] }));

    page.confirm();

    expect(service.confirm).not.toHaveBeenCalled();
  });

  it('retries a failed attempt of the batch and keeps watching it', () => {
    create();
    page.batch.set(batch());

    page.retryItem('a1');

    expect(service.retry).toHaveBeenCalledWith(CHALLENGE, 'batch-1', 'a1');
  });

  it('confirms once, leaving out the attempts the professor excluded, and says so', () => {
    create();
    page.batch.set(batch());
    page.excluded.set(new Set(['a2']));

    page.confirm();

    expect(service.confirm).toHaveBeenCalledWith(CHALLENGE, 'batch-1', {
      excludedAttemptIds: ['a2'],
    });
    expect(page.batch()?.confirmedAt).toBe('2026-10-30T13:00:00Z');
    expect(toast.success).toHaveBeenCalledWith('No hay notas nuevas para aplicar.');
  });

  it('never says that grades were applied when the confirmed batch changed nothing', () => {
    create();
    page.batch.set(
      batch({
        confirmedAt: '2026-10-30T13:00:00Z',
        items: [
          item({ status: 'UNCHANGED' }),
          item({ attemptId: 'attempt-2', status: 'UNCHANGED' }),
        ],
      }),
    );

    expect(page.confirmResult()).toBe('2 intentos quedan sin cambios.');
  });

  it('counts an applied grade in the singular and says that students already see the revision', () => {
    create();
    page.batch.set(
      batch({ confirmedAt: '2026-10-30T13:00:00Z', items: [item({ status: 'APPLIED' })] }),
    );

    expect(page.confirmResult()).toContain('Se aplicó 1 nota nueva.');
    expect(page.confirmResult()).toContain('Los alumnos ya ven que sus notas fueron revisadas.');
  });

  it('uses the confirmed counters of the summary when the backend sends them', () => {
    create();
    page.batch.set(
      batch({
        confirmedAt: '2026-10-30T13:00:00Z',
        summary: summary({
          applied: 2,
          unchangedConfirmed: 1,
          excluded: 0,
          superseded: 0,
          conflict: 0,
        }),
        items: null,
      }),
    );

    expect(page.confirmResult()).toContain('Se aplicaron 2 notas nuevas.');
    expect(page.confirmResult()).toContain('1 intento queda sin cambios.');
  });

  it('shows a failed confirmation without losing the batch', () => {
    create();
    page.batch.set(batch());
    service.confirm.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));

    page.confirm();

    expect(page.failure()).toBe('challengeRetest.confirm.failed');
    expect(page.batch()?.batchId).toBe('batch-1');
  });

  it('opens the batch named in the URL and watches it', () => {
    setQuery({ batch: 'batch-1' });

    create();

    expect(service.batch).toHaveBeenCalledWith(CHALLENGE, 'batch-1');
    expect(page.batch()?.batchId).toBe('batch-1');
  });

  it('recovers the newest open batch when the URL names none', () => {
    service.batches.mockReturnValue(
      of({
        batches: [
          batch({ batchId: 'batch-2' }),
          batch({ batchId: 'batch-1', confirmedAt: '2026-10-30T13:00:00Z' }),
        ],
      }),
    );
    service.batch.mockImplementation((_challenge: string, id: string) =>
      of(batch({ batchId: id })),
    );

    create();

    expect(service.batches).toHaveBeenCalledWith(CHALLENGE);
    expect(service.batch).toHaveBeenCalledWith(CHALLENGE, 'batch-2');
    expect(page.batch()?.batchId).toBe('batch-2');
  });

  it('recovers the newest open batch when the wire omits confirmed_at, as the deployed backend sends it', () => {
    service.batches.mockReturnValue(
      of({
        batches: [
          wireOpenBatch({ batchId: 'batch-2' }),
          batch({ batchId: 'batch-1', confirmedAt: '2026-10-30T13:00:00Z' }),
        ],
      }),
    );
    service.batch.mockImplementation((_challenge: string, id: string) =>
      of(wireOpenBatch({ batchId: id })),
    );

    create();

    expect(service.batch).toHaveBeenCalledWith(CHALLENGE, 'batch-2');
    expect(page.batch()?.batchId).toBe('batch-2');
  });

  it('does not reopen a batch that was already confirmed', () => {
    service.batches.mockReturnValue(
      of({ batches: [batch({ confirmedAt: '2026-10-30T13:00:00Z' })] }),
    );

    create();

    expect(service.batch).not.toHaveBeenCalled();
    expect(page.batch()).toBeNull();
  });

  it('lists the batches of the challenge and goes back to the attempts without losing the open one', () => {
    service.batches.mockReturnValue(
      of({
        batches: [
          batch({ batchId: 'batch-2' }),
          batch({ batchId: 'batch-1', confirmedAt: '2026-10-30T13:00:00Z' }),
        ],
      }),
    );
    service.batch.mockImplementation((_challenge: string, id: string) =>
      of(batch({ batchId: id })),
    );
    create();
    expect(page.batches().length).toBe(2);
    expect(page.batch()?.batchId).toBe('batch-2');

    page.backToCandidates();

    expect(page.batch()).toBeNull();
    expect(page.batches().length).toBe(2);
    expect(router.navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { batch: null },
        queryParamsHandling: 'merge',
      }),
    );
  });

  it('opens another batch of the list and keeps it in the URL', () => {
    service.batches.mockReturnValue(
      of({
        batches: [
          batch({ batchId: 'batch-1' }),
          batch({ batchId: 'batch-2', confirmedAt: '2026-10-30T13:00:00Z' }),
        ],
      }),
    );
    service.batch.mockImplementation((_challenge: string, id: string) =>
      of(batch({ batchId: id })),
    );
    create();

    page.openFromList('batch-2');

    expect(service.batch).toHaveBeenCalledWith(CHALLENGE, 'batch-2');
    expect(page.batch()?.batchId).toBe('batch-2');
    expect(router.navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({ queryParams: { batch: 'batch-2' } }),
    );
  });

  it('announces each phase of the batch in a polite live region, not the polled counts', () => {
    create();
    page.batch.set(batch({ summary: summary({ running: 1, finished: false }) }));
    fixture.detectChanges();
    const region = (fixture.nativeElement as HTMLElement).querySelector(
      'p.tpi-sr-only[role="status"]',
    );

    expect(region).not.toBeNull();
    expect(region?.textContent).toContain('Corriendo los intentos');
    expect(page.liveStatus()).toContain('Corriendo los intentos');

    page.batch.set(batch({ items: [item({ aiState: 'RUNNING' })] }));
    expect(page.liveStatus()).toContain('La IA está puntuando');

    page.batch.set(batch({ summary: summary({ awaitingAi: 1, aiCalls: 1, finished: false }) }));
    expect(page.liveStatus()).toContain('La IA va a puntuar');

    page.batch.set(batch());
    expect(page.liveStatus()).toContain('Listo para confirmar');

    page.batch.set(
      batch({ confirmedAt: '2026-10-30T13:00:00Z', items: [item({ status: 'UNCHANGED' })] }),
    );
    expect(page.liveStatus()).toBe(page.confirmResult());
    expect(page.liveStatus()).toContain('sin cambios');
  });

  it('moves the focus to the batch heading after asking for a batch', async () => {
    create();
    page.reason.set('Fixed case 3');

    page.request();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(document.activeElement?.id).toBe('retest-batch-heading');
  });

  it('moves the focus to the attempts heading after going back from a batch', async () => {
    create();
    page.batch.set(batch());
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    page.backToCandidates();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(document.activeElement?.id).toBe('retest-candidates-heading');
  });

  it('moves the focus to the batch heading after confirming', async () => {
    create();
    page.batch.set(batch());
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    page.confirm();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(document.activeElement?.id).toBe('retest-batch-heading');
  });

  it('keeps the batch in the URL after asking for it', () => {
    create();
    page.reason.set('Fixed case 3');

    page.request();

    expect(router.navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { batch: 'batch-1' },
        queryParamsHandling: 'merge',
      }),
    );
  });
});
