import {
  RetestBatch,
  RetestCandidate,
  RetestItem,
  RetestSummary,
  awaitsAiAuthorization,
  canConfirm,
  isInProgress,
  isOutdated,
  outcomesOf,
} from './challenge-retest.models';

const candidate = (overrides: Partial<RetestCandidate> = {}): RetestCandidate => ({
  attemptId: 'attempt-1',
  studentId: 'student-1',
  gradingKind: 'ENGINE',
  courseCohortId: null,
  submittedSha: 'a'.repeat(40),
  testsShaUsed: null,
  currentQuality: 70,
  currentRevision: 1,
  outdated: false,
  eligible: true,
  skipReason: null,
  rubricOutdated: false,
  ...overrides,
});

const summary = (overrides: Partial<RetestSummary> = {}): RetestSummary => ({
  total: 1,
  waiting: 0,
  running: 0,
  ready: 1,
  rising: 1,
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

const item = (overrides: Partial<RetestItem> = {}): RetestItem => ({
  attemptId: 'attempt-1',
  gradingKind: 'ENGINE',
  status: 'DISPATCHED',
  reasonCode: null,
  previousQuality: 50,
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

const batch = (overrides: Partial<RetestBatch> = {}): RetestBatch => ({
  batchId: 'batch-1',
  challengeId: 'challenge-1',
  testsSha: 'c'.repeat(40),
  reason: 'Fixed case 3',
  llmPolicy: 'KEEP',
  rubricMode: 'PINNED',
  requestedByUserId: 'professor-1',
  requestedAt: '2026-10-30T12:00:00Z',
  confirmedByUserId: null,
  confirmedAt: null,
  summary: summary(),
  items: [item()],
  ...overrides,
});

describe('challenge retest models', () => {
  describe('isOutdated', () => {
    it('takes an eligible attempt graded with older tests', () => {
      expect(isOutdated(candidate({ outdated: true }), false)).toBe(true);
    });

    it('takes an attempt with an older rubric only when the current rubric is applied', () => {
      const behind = candidate({ rubricOutdated: true });

      expect(isOutdated(behind, false)).toBe(false);
      expect(isOutdated(behind, true)).toBe(true);
    });

    it('never takes an attempt the backend refuses', () => {
      expect(isOutdated(candidate({ outdated: true, eligible: false }), true)).toBe(false);
    });
  });

  describe('canConfirm', () => {
    it('allows a finished batch that nothing waits for', () => {
      expect(canConfirm(batch())).toBe(true);
    });

    it('allows a finished batch whose absent confirmed_at arrived as undefined', () => {
      const wireOpen = { ...batch(), confirmedAt: undefined } as unknown as RetestBatch;

      expect(canConfirm(wireOpen)).toBe(true);
    });

    it('refuses a batch that is still running, confirmed, or waits for the AI authorization', () => {
      expect(canConfirm(batch({ summary: summary({ finished: false, running: 1 }) }))).toBe(false);
      expect(canConfirm(batch({ confirmedAt: '2026-10-30T13:00:00Z' }))).toBe(false);
      expect(canConfirm(batch({ summary: summary({ awaitingAi: 1, aiCalls: 2 }) }))).toBe(false);
      expect(canConfirm(batch({ summary: null }))).toBe(false);
    });

    it('refuses a finished batch while the AI is still scoring an attempt', () => {
      expect(canConfirm(batch({ items: [item({ aiState: 'RUNNING' })] }))).toBe(false);
    });
  });

  describe('awaitsAiAuthorization', () => {
    it('is true only while an attempt waits for the professor', () => {
      expect(awaitsAiAuthorization(batch({ summary: summary({ awaitingAi: 2 }) }))).toBe(true);
      expect(awaitsAiAuthorization(batch())).toBe(false);
      expect(awaitsAiAuthorization(batch({ summary: null }))).toBe(false);
    });
  });

  describe('isInProgress', () => {
    it('keeps reading while attempts wait or run, or before the summary exists', () => {
      expect(isInProgress(batch({ summary: summary({ waiting: 2, finished: false }) }))).toBe(true);
      expect(isInProgress(batch({ summary: summary({ running: 1, finished: false }) }))).toBe(true);
      expect(isInProgress(batch({ summary: null }))).toBe(true);
    });

    it('keeps reading while the AI scores the authorized attempts', () => {
      expect(isInProgress(batch({ items: [item({ aiState: 'RUNNING' })] }))).toBe(true);
    });

    it('keeps reading an open batch whose absent confirmed_at arrived as undefined', () => {
      const wireOpen = {
        ...batch({ summary: summary({ running: 1, finished: false }) }),
        confirmedAt: undefined,
      } as unknown as RetestBatch;

      expect(isInProgress(wireOpen)).toBe(true);
    });

    it('keeps reading while the AI is about to score, which starts by itself', () => {
      expect(isInProgress(batch({ summary: summary({ awaitingAi: 1, finished: false }) }))).toBe(
        true,
      );
    });

    it('stops when nothing can change by itself', () => {
      expect(isInProgress(batch())).toBe(false);
      expect(isInProgress(batch({ confirmedAt: '2026-10-30T13:00:00Z', summary: null }))).toBe(
        false,
      );
    });
  });

  describe('outcomesOf', () => {
    it('counts the item outcomes of a confirmed batch', () => {
      const confirmed = batch({
        confirmedAt: '2026-10-30T13:00:00Z',
        items: [
          item({ attemptId: 'a1', status: 'UNCHANGED' }),
          item({ attemptId: 'a2', status: 'UNCHANGED' }),
          item({ attemptId: 'a3', status: 'APPLIED' }),
          item({ attemptId: 'a4', status: 'EXCLUDED' }),
          item({ attemptId: 'a5', status: 'SUPERSEDED' }),
          item({ attemptId: 'a6', status: 'CONFLICT' }),
        ],
      });

      expect(outcomesOf(confirmed)).toEqual({
        applied: 1,
        unchanged: 2,
        excluded: 1,
        superseded: 1,
        conflict: 1,
      });
    });

    it('uses the confirmed counters of the summary when the backend sends them', () => {
      const confirmed = batch({
        confirmedAt: '2026-10-30T13:00:00Z',
        summary: summary({
          applied: 2,
          unchangedConfirmed: 3,
          excluded: 1,
          superseded: 0,
          conflict: 0,
        }),
        items: null,
      });

      expect(outcomesOf(confirmed)).toEqual({
        applied: 2,
        unchanged: 3,
        excluded: 1,
        superseded: 0,
        conflict: 0,
      });
    });
  });
});
