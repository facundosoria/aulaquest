import { HttpErrorResponse } from '@angular/common/http';

import { describe, expect, it } from 'vitest';

import { ApiError, ErrorTypeSlug } from '../../../../core/models/problem-details.model';

import { MyAttempt } from '../../data-access/my-attempts.models';
import {
  Correction,
  DimensionResult,
  FeedbackItem,
  MotorAttemptResult,
  MotorAttemptReview,
  NodeCountedAttempt,
  RefactoringEvidence,
} from './attempt-feedback.models';
import {
  allFindings,
  attemptsOfChallenge,
  BreakdownRow,
  correctionOfReview,
  correctionErrorOf,
  countedAttemptView,
  dimensionRows,
  feedbackKind,
  formatDuration,
  groupFindings,
  qualityOf,
  readFailure,
  refactoringEvidenceView,
  resultBreakdown,
  resultGate,
  rubricView,
  technicalFailureOf,
  technicalState,
  telemetryOf,
  toNumber,
} from './attempt-feedback.rules';

const result = (patch: Partial<MotorAttemptResult> = {}): MotorAttemptResult => ({
  attemptId: 'a1',
  challengeId: 'c1',
  courseId: 'course',
  studentId: 'student-1',
  attemptNumber: 1,
  status: 'COMPLETED',
  startedAt: null,
  submittedAt: null,
  completedAt: null,
  resolutionDurationSeconds: null,
  score: 8,
  verdict: 'PASSED',
  closureReason: null,
  ...patch,
});

const correction = (patch: Partial<Correction> = {}): Correction => ({
  attemptId: 'a1',
  status: 'COMPLETED',
  quality: 80,
  ...patch,
});

const item = (patch: Partial<FeedbackItem>): FeedbackItem => ({
  severity: 'INFO',
  dimension: 'STYLE',
  message: 'm',
  ...patch,
});

describe('resultGate', () => {
  it('shows the technical feedback only when Motor shows score and verdict', () => {
    expect(resultGate(result())).toBe('visible');
    expect(resultGate(result({ score: null, verdict: null }))).toBe('hidden');
    expect(resultGate(result({ status: 'STARTED' }))).toBe('notCorrected');
    expect(resultGate(undefined)).toBe('notCorrected');
  });

  it('keeps a score of zero visible', () => {
    expect(resultGate(result({ score: 0, verdict: 'FAILED' }))).toBe('visible');
  });

  it('tells a corrected attempt that waits for its AI-use evaluation from one not corrected', () => {
    expect(resultGate(result({ status: 'SUBMITTED', correctionId: 'c-1' }))).toBe('awaitingAi');
    expect(resultGate(result({ status: 'SUBMITTED', correctionId: null }))).toBe('notCorrected');
  });
});

describe('technical state and quality', () => {
  it('maps each engine status and keeps quality zero as a real score', () => {
    expect(technicalState(correction())).toBe('completed');
    expect(technicalState(correction({ status: 'NO_COMPILE' }))).toBe('noCompile');
    expect(technicalState(correction({ status: 'ERROR' }))).toBe('error');
    expect(technicalState(correction({ status: 'PARTIAL_PENDING' }))).toBe('pending');
    expect(technicalState(correction({ status: 'NEW' }))).toBe('unknown');
    expect(qualityOf(correction({ quality: 0 }))).toBe(0);
    expect(qualityOf(correction({ quality: null }))).toBeNull();
    expect(qualityOf(correction({ quality: '91.50' }))).toBe(91.5);
  });

  it('reads numbers sent as strings and rejects the rest', () => {
    expect(toNumber('3')).toBe(3);
    expect(toNumber('')).toBeNull();
    expect(toNumber(undefined)).toBeNull();
  });
});

describe('findings', () => {
  it('groups by dimension then severity and drops repeats between feedback and evidence', () => {
    const repeated = item({
      severity: 'WARNING',
      dimension: 'COMPLEXITY',
      file: 'A.java',
      line: 3,
    });
    const groups = groupFindings(
      correction({
        feedbackItems: [
          repeated,
          item({ severity: 'ERROR', dimension: 'CORRECTNESS' }),
          item({ dimension: null }),
        ],
        dimensions: [
          {
            dimension: 'COMPLEXITY',
            state: 'COMPLETED',
            subScore: 50,
            weight: 20,
            contribution: 10,
            evidence: { issues: [{ ...repeated }] },
          },
        ],
      }),
    );
    expect(groups.map(group => group.dimension)).toEqual(['CORRECTNESS', 'COMPLEXITY', 'GENERAL']);
    expect(groups[1].total).toBe(1);
    expect(groups[1].buckets[0].severity).toBe('WARNING');
  });

  it('distinguishes structured, legacy text and no feedback', () => {
    expect(feedbackKind(correction({ feedbackItems: [item({})] }))).toBe('items');
    expect(feedbackKind(correction({ feedback: ['texto'] }))).toBe('legacy');
    expect(feedbackKind(correction({ feedback: [' '], feedbackItems: [] }))).toBe('none');
  });

  it('deduplicates coded findings across feedbackItems and evidence.issues regardless of params key order or extra evidence fields', () => {
    const data = correction({
      feedbackItems: [
        item({
          source: 'CASE',
          category: 'CASE_FAILED',
          severity: 'ERROR',
          dimension: 'CORRECTNESS',
          message: 'No pasó el caso «A».',
          code: 'PRACTICAL_FEEDBACK_CASE_FAILED',
          params: { caseName: 'A' },
        }),
        item({
          source: 'CASE',
          category: 'BUG_FIX',
          severity: 'ERROR',
          dimension: 'CORRECTNESS',
          message: 'Todavía no arreglaste el bug.',
          code: 'PRACTICAL_FEEDBACK_BUG_NOT_FIXED',
          params: { fixed: 0, required: 2 },
        }),
      ],
      dimensions: [
        {
          dimension: 'CORRECTNESS',
          state: 'COMPLETED',
          subScore: 50,
          weight: 100,
          contribution: 50,
          evidence: {
            issues: [
              item({
                source: 'CASE',
                category: 'CASE_FAILED',
                severity: 'ERROR',
                dimension: 'CORRECTNESS',
                caseName: 'A',
                messageKey: 'feedback.case_failed',
                messageArgs: ['A'],
                message: 'No pasó el caso «A».',
                code: 'PRACTICAL_FEEDBACK_CASE_FAILED',
                params: { caseName: 'A' },
              }),
              item({
                source: 'CASE',
                category: 'BUG_FIX',
                severity: 'ERROR',
                dimension: 'CORRECTNESS',
                messageKey: 'feedback.bug_not_fixed',
                messageArgs: [0, 2],
                message: 'Todavía no arreglaste el bug.',
                code: 'PRACTICAL_FEEDBACK_BUG_NOT_FIXED',
                params: { required: 2, fixed: 0 },
              }),
            ],
          },
        },
      ],
    });
    expect(allFindings(data)).toHaveLength(2);
  });

  it('keeps coded findings with no params when file, method, line or column differ', () => {
    const data = correction({
      feedbackItems: [
        item({
          dimension: 'COMPLEXITY',
          file: 'A.java',
          method: 'solve',
          line: 10,
          code: 'STATIC_NESTING',
        }),
        item({
          dimension: 'COMPLEXITY',
          file: 'A.java',
          method: 'solve',
          line: 40,
          code: 'STATIC_NESTING',
        }),
      ],
    });
    expect(allFindings(data)).toHaveLength(2);
  });

  it('drops CORRECTNESS CASE_FAILED findings covered by failedCases from the row and groupFindings, keeping BUG_FIX and uncovered cases', () => {
    const coveredByParam = item({
      source: 'CASE',
      category: 'CASE_FAILED',
      severity: 'ERROR',
      dimension: 'CORRECTNESS',
      message: 'No pasó el caso «A».',
      code: 'PRACTICAL_FEEDBACK_CASE_FAILED',
      params: { caseName: 'A' },
    });
    const coveredByCaseName = item({
      source: 'CASE',
      category: 'CASE_FAILED',
      severity: 'ERROR',
      dimension: 'CORRECTNESS',
      caseName: 'B',
      message: 'No pasó el caso «B».',
      code: 'PRACTICAL_FEEDBACK_CASE_FAILED',
      params: { caseName: 'B' },
    });
    const uncoveredCase = item({
      source: 'CASE',
      category: 'CASE_FAILED',
      severity: 'ERROR',
      dimension: 'CORRECTNESS',
      caseName: 'C',
      message: 'No pasó el caso «C».',
      code: 'PRACTICAL_FEEDBACK_CASE_FAILED',
      params: { caseName: 'C' },
    });
    const bugFix = item({
      source: 'CASE',
      category: 'BUG_FIX',
      severity: 'ERROR',
      dimension: 'CORRECTNESS',
      message: 'Todavía no arreglaste el bug.',
      code: 'PRACTICAL_FEEDBACK_BUG_NOT_FIXED',
      params: { fixed: 0, required: 2 },
    });
    const data = correction({
      feedbackItems: [coveredByParam, coveredByCaseName, uncoveredCase, bugFix],
      dimensions: [
        {
          dimension: 'CORRECTNESS',
          state: 'COMPLETED',
          subScore: 50,
          weight: 100,
          contribution: 50,
          evidence: { failedCases: ['A', 'B'] },
        },
      ],
    });

    const row = resultBreakdown(data, result())?.rows.find(r => r.id === 'CORRECTNESS');
    expect(row?.findings).toEqual([uncoveredCase, bugFix]);

    expect(groupFindings(data, row?.findings)).toEqual([]);
    expect(groupFindings(data).flatMap(g => g.buckets.flatMap(b => b.items))).toEqual([
      uncoveredCase,
      bugFix,
    ]);
  });
});

describe('dimensions, telemetry and rubric', () => {
  const full = correction({
    dimensions: [
      {
        dimension: 'PERFORMANCE',
        state: 'COMPLETED',
        subScore: '40',
        weight: 20,
        contribution: 8,
        evidence: { avgExecutionTimeMs: 12.5, avgRamKb: 2048, timedOutCount: 1 },
      },
      {
        dimension: 'CORRECTNESS',
        state: 'COMPLETED',
        subScore: 60,
        weight: 50,
        contribution: 30,
        evidence: { testsPassed: 6, testsTotal: 10, failedCases: ['x'] },
      },
    ],
  });

  it('orders dimensions canonically', () => {
    expect(dimensionRows(full).map(row => row.dimension)).toEqual(['CORRECTNESS', 'PERFORMANCE']);
    expect(dimensionRows(full)[1].subScore).toBe(40);
  });

  it('collects telemetry and returns null when there is none', () => {
    expect(telemetryOf(full)).toEqual({
      testsPassed: 6,
      testsTotal: 10,
      failedCases: ['x'],
      avgExecutionTimeMs: 12.5,
      avgRamKb: 2048,
      timedOutCount: 1,
    });
    expect(telemetryOf(correction())).toBeNull();
  });

  it('normalizes the rubric and accepts null', () => {
    expect(rubricView(null)).toBeNull();
    const view = rubricView({
      mode: 'custom',
      presetName: 'Base',
      presetVersion: 2,
      profileName: 'Mine',
      profileVersion: 1,
      correctnessThreshold: '60',
      weights: { correctness: 40, performance: 20, complexity: 20, style: 20 },
      styleChecks: ['NAMING'],
    });
    expect(view?.mode).toBe('custom');
    expect(view?.correctnessThreshold).toBe(60);
    expect(view?.weights.map(w => w.dimension)).toEqual([
      'CORRECTNESS',
      'PERFORMANCE',
      'COMPLEXITY',
      'STYLE',
    ]);
    expect(view?.weights[0].weight).toBe(40);
  });
});

describe('failures', () => {
  it('treats 404 and 403 alike and names the code read failures', () => {
    const status = (code: number): ReturnType<typeof readFailure> =>
      readFailure(new HttpErrorResponse({ status: code }));
    expect(status(404)).toBe('unavailable');
    expect(status(403)).toBe('unavailable');
    expect(status(409)).toBe('conflict');
    expect(status(413)).toBe('tooLarge');
    expect(status(503)).toBe('serviceDown');
    expect(status(500)).toBe('generic');
  });

  it('reads the status of the ApiError the interceptor makes of a problem+json answer', () => {
    const problem = (status: number, slug: ErrorTypeSlug): ApiError =>
      new ApiError(
        {
          type: `/problems/${slug}`,
          title: 'Problem',
          status,
          detail: 'Backend detail.',
          instance: '/practical-challenge/attempts/a1',
          requestId: 'request-1',
        },
        slug,
      );
    expect(readFailure(problem(404, 'attempt-not-found'))).toBe('unavailable');
    expect(readFailure(problem(403, 'attempt-ownership-forbidden'))).toBe('unavailable');
    expect(readFailure(problem(409, 'conflict'))).toBe('conflict');
    expect(readFailure(problem(503, 'service-unavailable'))).toBe('serviceDown');
    // A resource in error wraps the ApiError as its cause.
    expect(readFailure({ cause: problem(404, 'resource-not-found') })).toBe('unavailable');
    expect(readFailure(new Error('network'))).toBe('generic');
  });
});

describe('attempt list helpers', () => {
  const own = (
    id: string,
    challengeId: string,
    number: number | null,
    effective: number | null,
    courseId = 'course',
  ): MyAttempt => ({
    challengeId,
    courseId,
    title: 'T',
    type: 'PRACTICAL',
    detail: {
      attemptId: id,
      attemptNumber: number,
      status: 'COMPLETED',
      startedAt: null,
      submittedAt: null,
      completedAt: null,
      durationMinutes: null,
      score: effective,
      effectiveScore: effective,
      verdict: null,
      closureReason: null,
      late: false,
    },
  });

  it('keeps the attempts of one challenge in attempt order', () => {
    const list = attemptsOfChallenge(
      [own('b', 'c1', 2, 6), own('x', 'c2', 1, 1), own('a', 'c1', 1, 4)],
      'c1',
      'course',
    );
    expect(list?.attempts.map(a => a.attemptId)).toEqual(['a', 'b']);
    expect(list?.courseId).toBe('course');
    expect(attemptsOfChallenge([], 'c1', 'course')).toBeNull();
  });

  it('keeps apart the same challenge taken in two courses', () => {
    const all = [
      own('b1', 'c1', 1, 3, 'course-b'),
      own('a1', 'c1', 1, 7, 'course-a'),
      own('a2', 'c1', 2, 9, 'course-a'),
    ];
    const list = attemptsOfChallenge(all, 'c1', 'course-a');
    expect(list?.courseId).toBe('course-a');
    expect(list?.attempts.map(a => a.attemptId)).toEqual(['a1', 'a2']);
    expect(attemptsOfChallenge(all, 'c1', 'course-b')?.attempts.map(a => a.attemptId)).toEqual([
      'b1',
    ]);
    expect(attemptsOfChallenge(all, 'c1', 'course-z')).toBeNull();
  });

  it('formats the time between creation and submission', () => {
    expect(formatDuration(42_000)).toBe('42 s');
    expect(formatDuration(125_000)).toBe('2 min 05 s');
    expect(formatDuration(3_900_000)).toBe('1 h 05 min');
  });
});

const review = (patch: Partial<MotorAttemptReview> = {}): MotorAttemptReview => ({
  attemptId: 'a1',
  challengeId: 'c1',
  correctionId: 'corr-1',
  feedbackState: 'AVAILABLE',
  result: result(),
  correction: {
    status: 'COMPLETED',
    technicalVerdict: 'PASSED',
    technicalQuality: 90,
    scoreMax: 100,
    reason: null,
    feedback: ['ok'],
    feedbackItems: [{ severity: 'WARNING', code: 'STATIC_NESTING', message: 'Too nested' }],
    dimensions: [
      {
        dimension: 'CORRECTNESS',
        state: 'COMPLETED',
        subScore: 100,
        weight: 100,
        contribution: 100,
      },
    ],
    rubric: null,
    submittedSha: 'abc123',
    evaluatedAt: '2026-10-20T10:00:00Z',
  },
  ...patch,
});

const refactoringEvidence = (patch: Partial<RefactoringEvidence> = {}): RefactoringEvidence => ({
  behavior: { preserved: true, testsPassed: 8, testsTotal: 8 },
  maintainability: {
    baseline: {
      complexityScore: 40,
      styleScore: 60,
      cyclomaticComplexity: 12,
      maxNestingDepth: 4,
      complexityIssueCount: 3,
      styleIssueCount: 1,
    },
    submitted: {
      complexityScore: 50,
      styleScore: 58,
      cyclomaticComplexity: 9,
      maxNestingDepth: 3,
      complexityIssueCount: 2,
      styleIssueCount: 0,
    },
    delta: { complexityImprovementPct: 25, styleRegressionPct: 3.33 },
    thresholds: { minComplexityImprovementPct: 10, maxStyleRegressionPct: 5 },
    improved: true,
  },
  policyVersion: 1,
  testsSha: 'abcdef1234567890',
  ...patch,
});

const counted = (patch: Partial<NodeCountedAttempt> = {}): NodeCountedAttempt => ({
  state: 'COUNTED',
  countedAttemptId: 'a1',
  countedScore: 85,
  verdict: 'PASSED',
  countedAttemptRule: 'BEST',
  attemptsUsed: 2,
  attemptsLeft: 1,
  ...patch,
});

describe('refactoringEvidenceView', () => {
  it('keeps the gates and the measurements of the correction', () => {
    const view = refactoringEvidenceView(refactoringEvidence());
    expect(view).not.toBeNull();
    expect(view?.behavior).toEqual({ preserved: true, testsPassed: 8, testsTotal: 8 });
    expect(view?.maintainability?.improved).toBe(true);
    expect(view?.maintainability?.rows).toEqual([
      { key: 'complexityScore', baseline: 40, submitted: 50 },
      { key: 'styleScore', baseline: 60, submitted: 58 },
      { key: 'cyclomaticComplexity', baseline: 12, submitted: 9 },
      { key: 'maxNestingDepth', baseline: 4, submitted: 3 },
      { key: 'complexityIssueCount', baseline: 3, submitted: 2 },
      { key: 'styleIssueCount', baseline: 1, submitted: 0 },
    ]);
    expect(view?.maintainability?.complexityImprovementPct).toBe(25);
    expect(view?.maintainability?.styleRegressionPct).toBe(3.33);
    expect(view?.maintainability?.minComplexityImprovementPct).toBe(10);
    expect(view?.maintainability?.maxStyleRegressionPct).toBe(5);
    expect(view?.hasMetrics).toBe(true);
    expect(view?.policyVersion).toBe(1);
    expect(view?.testsSha).toBe('abcdef1234567890');
  });

  it('keeps a zero issue count apart from a missing one', () => {
    const evidence = refactoringEvidence();
    const maintainability = evidence.maintainability ?? {};
    const view = refactoringEvidenceView({
      ...evidence,
      maintainability: {
        ...maintainability,
        baseline: {
          ...(maintainability.baseline ?? {}),
          complexityIssueCount: 0,
          styleIssueCount: null,
        },
        submitted: {
          ...(maintainability.submitted ?? {}),
          complexityIssueCount: null,
          styleIssueCount: 0,
        },
      },
    });

    const rows = view?.maintainability?.rows ?? [];
    expect(rows).toContainEqual({ key: 'complexityIssueCount', baseline: 0, submitted: null });
    expect(rows).toContainEqual({ key: 'styleIssueCount', baseline: null, submitted: 0 });
  });

  it('keeps an unreported behavior as unknown instead of a failure', () => {
    const view = refactoringEvidenceView(
      refactoringEvidence({ behavior: { testsPassed: 3, testsTotal: 4 } }),
    );

    expect(view?.behavior).toEqual({ preserved: null, testsPassed: 3, testsTotal: 4 });
  });

  it('reads numbers sent as decimal strings', () => {
    const view = refactoringEvidenceView(
      refactoringEvidence({
        maintainability: {
          ...refactoringEvidence().maintainability,
          delta: { complexityImprovementPct: '25.00', styleRegressionPct: '6.00' },
        },
      }),
    );
    expect(view?.maintainability?.complexityImprovementPct).toBe(25);
    expect(view?.maintainability?.styleRegressionPct).toBe(6);
  });

  it('does not invent metrics when the correction sends none', () => {
    const view = refactoringEvidenceView(
      refactoringEvidence({
        maintainability: {
          baseline: {},
          submitted: {},
          delta: {},
          thresholds: {},
          improved: false,
        },
      }),
    );
    expect(view?.hasMetrics).toBe(false);
    expect(view?.maintainability?.rows).toEqual([]);
    expect(view?.maintainability?.complexityImprovementPct).toBeNull();
    expect(view?.maintainability?.styleRegressionPct).toBeNull();
  });

  it('returns null without evidence', () => {
    expect(refactoringEvidenceView(null)).toBeNull();
  });
});

describe('correctionOfReview', () => {
  it('reads the technical detail Motor composed as the correction the screen already shows', () => {
    const correction = correctionOfReview(review());
    expect(correction?.attemptId).toBe('a1');
    expect(correction?.challengeId).toBe('c1');
    expect(correction?.correctionId).toBe('corr-1');
    expect(correction?.status).toBe('COMPLETED');
    expect(correction?.submittedSha).toBe('abc123');
    expect(correction?.evaluatedAt).toBe('2026-10-20T10:00:00Z');
  });

  it('keeps the technical quality apart from the academic grade', () => {
    const correction = correctionOfReview(review({ result: result({ score: 40 }) }));
    expect(correction?.quality).toBe(90);
    expect(correction && qualityOf(correction)).toBe(90);
  });

  it('maps the technical verdict, not the academic one', () => {
    const base = review();
    const failed = review({
      result: result({ verdict: 'PASSED' }),
      correction: { ...base.correction!, technicalVerdict: 'FAILED' },
    });
    expect(correctionOfReview(failed)?.verdict).toBe('FAILED');
  });

  it('passes the findings through so they group like a Practical correction', () => {
    const correction = correctionOfReview(review())!;
    expect(correction.feedbackItems).toHaveLength(1);
    expect(feedbackKind(correction)).toBe('items');
    expect(groupFindings(correction).length).toBeGreaterThan(0);
  });

  it('keeps legacy feedback lines when there are no structured findings', () => {
    const base = review();
    const legacy = review({
      correction: { ...base.correction!, feedbackItems: null, feedback: ['Line one'] },
    });
    const correction = correctionOfReview(legacy)!;
    expect(feedbackKind(correction)).toBe('legacy');
  });

  it('passes not applicable dimensions of a JavaScript challenge without breaking the breakdown', () => {
    const base = review();
    const javascript = review({
      correction: {
        ...base.correction!,
        dimensions: [
          {
            dimension: 'CORRECTNESS',
            state: 'COMPLETED',
            subScore: 80,
            weight: 100,
            contribution: 80,
          },
          {
            dimension: 'PERFORMANCE',
            state: 'NOT_APPLICABLE',
            subScore: null,
            weight: 0,
            contribution: null,
          },
          {
            dimension: 'COMPLEXITY',
            state: 'NOT_APPLICABLE',
            subScore: null,
            weight: 0,
            contribution: null,
          },
          {
            dimension: 'STYLE',
            state: 'NOT_APPLICABLE',
            subScore: null,
            weight: 0,
            contribution: null,
          },
        ],
      },
    });
    const correction = correctionOfReview(javascript)!;
    expect(correction.dimensions).toHaveLength(4);
    expect(() => dimensionRows(correction)).not.toThrow();
    expect(correction.dimensions?.filter(row => row.state === 'NOT_APPLICABLE')).toHaveLength(3);
  });

  it('turns absent optional fields into null', () => {
    const correction = correctionOfReview(
      review({
        correctionId: undefined,
        correction: { status: 'NO_COMPILE', technicalQuality: 0 },
      }),
    )!;
    expect(correction.correctionId).toBeNull();
    expect(correction.verdict).toBeNull();
    expect(correction.feedbackItems).toBeNull();
    expect(correction.dimensions).toBeNull();
    expect(correction.rubric).toBeNull();
    expect(technicalState(correction)).toBe('noCompile');
  });

  for (const state of [
    'WITHHELD_BY_POLICY',
    'NOT_CORRECTED',
    'NO_HISTORICAL_REFERENCE',
    'TEMPORARILY_UNAVAILABLE',
    'NOT_PRACTICAL',
  ]) {
    it(`has no correction while the review is ${state}`, () => {
      expect(correctionOfReview(review({ feedbackState: state }))).toBeUndefined();
    });
  }

  it('has no correction when Motor sends AVAILABLE without its detail', () => {
    expect(correctionOfReview(review({ correction: null }))).toBeUndefined();
  });

  it('has no correction without a review', () => {
    expect(correctionOfReview(undefined)).toBeUndefined();
  });
});

describe('technicalFailureOf', () => {
  it('lets the student retry when Practical is temporarily unavailable', () => {
    expect(technicalFailureOf('TEMPORARILY_UNAVAILABLE')).toBe('serviceDown');
  });

  it('says there is no feedback for an attempt without a correction reference', () => {
    expect(technicalFailureOf('NO_HISTORICAL_REFERENCE')).toBe('unavailable');
  });

  it('says there is no feedback for a challenge that is not practical', () => {
    expect(technicalFailureOf('NOT_PRACTICAL')).toBe('unavailable');
  });

  it('treats a state it does not know as unavailable, never as a crash', () => {
    expect(technicalFailureOf('SOMETHING_NEW')).toBe('unavailable');
  });

  for (const state of ['AVAILABLE', 'WITHHELD_BY_POLICY', 'NOT_CORRECTED', undefined]) {
    it(`reports no technical failure for ${String(state)}`, () => {
      expect(technicalFailureOf(state)).toBeNull();
    });
  }
});

describe('countedAttemptView', () => {
  it('says the reviewed attempt is the one that counts', () => {
    const view = countedAttemptView(counted(), 'a1');
    expect(view?.isThisAttempt).toBe(true);
    expect(view?.otherAttemptId).toBeNull();
  });

  it('points to the other attempt when another one counts', () => {
    const view = countedAttemptView(counted({ countedAttemptId: 'a3' }), 'a1');
    expect(view?.isThisAttempt).toBe(false);
    expect(view?.otherAttemptId).toBe('a3');
  });

  it('reads a counted score sent as a decimal string', () => {
    expect(countedAttemptView(counted({ countedScore: '76.50' }), 'a1')?.countedScore).toBe(76.5);
  });

  it('keeps the attempts left Motor resolved for the node', () => {
    expect(countedAttemptView(counted({ attemptsLeft: 0 }), 'a1')?.attemptsLeft).toBe(0);
  });

  for (const rule of ['BEST', 'LAST', 'FIRST_PASSED']) {
    it(`keeps the ${rule} rule`, () => {
      expect(countedAttemptView(counted({ countedAttemptRule: rule }), 'a1')?.rule).toBe(rule);
    });
  }

  it('drops a rule it does not know instead of showing a raw code', () => {
    expect(countedAttemptView(counted({ countedAttemptRule: 'AVERAGE' }), 'a1')?.rule).toBeNull();
  });

  for (const state of ['IN_PROGRESS', 'PENDING_CORRECTION', 'NO_RESULT', 'NO_ATTEMPTS']) {
    it(`says nothing while the node is ${state}`, () => {
      expect(countedAttemptView(counted({ state, countedAttemptId: null }), 'a1')).toBeNull();
    });
  }

  it('says nothing when COUNTED comes without an attempt id', () => {
    expect(countedAttemptView(counted({ countedAttemptId: null }), 'a1')).toBeNull();
  });

  it('says nothing before Motor answers', () => {
    expect(countedAttemptView(undefined, 'a1')).toBeNull();
    expect(countedAttemptView(null, 'a1')).toBeNull();
  });

  it('never marks an attempt as counted when the route has no attempt', () => {
    expect(countedAttemptView(counted(), null)?.isThisAttempt).toBe(false);
  });
});

describe('resultBreakdown', () => {
  const dimensions = correction({
    quality: 42,
    rubric: {
      mode: 'preset',
      correctnessThreshold: 60,
      weights: { correctness: 50, performance: 20, complexity: 10, style: 20 },
      styleChecks: ['NAMING'],
    },
    feedbackItems: [
      item({ severity: 'INFO', dimension: 'STYLE', message: 'info' }),
      item({ severity: 'ERROR', dimension: 'STYLE', message: 'error' }),
      item({ severity: 'WARNING', dimension: 'OTHER', message: 'general' }),
    ],
    dimensions: [
      {
        dimension: 'STYLE',
        source: 'STATIC',
        state: 'COMPLETED',
        subScore: 70,
        weight: 20,
        contribution: 0,
      },
      {
        dimension: 'CORRECTNESS',
        source: 'SANDBOX',
        state: 'COMPLETED',
        subScore: 50,
        weight: 50,
        contribution: 25,
        evidence: {
          testsPassed: 7,
          testsTotal: 14,
          failedCases: ['overweight'],
          suites: [{ id: 'base', approved: false, earned: '3', max: 6 }],
        },
      },
      {
        dimension: 'PERFORMANCE',
        state: 'PENDING_SANDBOX',
        subScore: null,
        weight: 20,
        contribution: null,
      },
    ],
  });

  it('builds the dimension rows in canonical order with the numbers of the back', () => {
    const view = resultBreakdown(dimensions, result());
    expect(view?.kind).toBe('dimensions');
    expect(view?.total).toBe(42);
    expect(view?.rows.map(row => row.id)).toEqual(['CORRECTNESS', 'PERFORMANCE', 'STYLE']);
    const [correctness, performance, style] = view?.rows ?? [];
    expect(correctness.minimum).toBe(60);
    expect(correctness.belowMinimum).toBe(true);
    expect(correctness.measuredBy).toBe('SANDBOX');
    expect(correctness.testsPassed).toBe(7);
    expect(correctness.suites).toEqual([{ id: 'base', approved: false, earned: 3, max: 6 }]);
    expect(performance.state).toBe('pending');
    expect(performance.score).toBeNull();
    expect(style.cappedByCorrectness).toBe(true);
    expect(style.styleChecks).toEqual(['NAMING']);
    expect(view?.minimumsMet).toBe(false);
  });

  it('attaches the findings to their dimension, errors first', () => {
    const style = resultBreakdown(dimensions, result())?.rows.find(row => row.id === 'STYLE');
    expect(style?.findings.map(finding => finding.message)).toEqual(['error', 'info']);
  });

  it('keeps findings without a displayed dimension and excludes only those already in rows', () => {
    const data = correction({
      ...dimensions,
      feedbackItems: [
        ...(dimensions.feedbackItems ?? []),
        item({ dimension: null, severity: 'ERROR', message: 'no dimension' }),
        item({ dimension: 'GENERAL', message: 'explicit general' }),
        item({ dimension: 'COMPLEXITY', message: 'no row' }),
      ],
    });
    const displayed = resultBreakdown(data, result())?.rows.flatMap(row => row.findings);
    const groups = groupFindings(data, displayed);
    expect(groups.map(group => group.dimension)).toEqual(['COMPLEXITY', 'GENERAL']);
    expect(
      groups.flatMap(group =>
        group.buckets.flatMap(bucket => bucket.items.map(finding => finding.message)),
      ),
    ).toEqual(['no row', 'no dimension', 'general', 'explicit general']);
    expect(groups.map(group => group.total)).toEqual([1, 3]);
  });

  it('keeps all structured findings when named criteria do not display them', () => {
    const view = resultBreakdown(
      dimensions,
      result({ criteria: [{ criterionId: 'design', label: 'Design', score: 80 }] }),
    );
    expect(view?.kind).toBe('criteria');
    const remaining = groupFindings(
      dimensions,
      view?.rows.flatMap(row => row.findings),
    );
    expect(remaining).toEqual(groupFindings(dimensions));
  });

  it('preserves the academic threshold and its inclusivity without criteria', () => {
    const view = resultBreakdown(
      dimensions,
      result({ approvalThreshold: '6', maxScore: '10', thresholdInclusive: true, criteria: [] }),
    );
    expect(view?.kind).toBe('dimensions');
    expect(view?.passingThreshold).toBe(60);
    expect(view?.thresholdInclusive).toBe(true);
    expect(view?.total).toBe(42);
  });

  it('prefers the named criteria Motor keeps, with their minimums and the threshold', () => {
    const view = resultBreakdown(
      dimensions,
      result({
        approvalThreshold: 6,
        maxScore: 10,
        thresholdInclusive: true,
        requiredMinimumsMet: false,
        criteria: [
          {
            criterionId: 'tests',
            label: 'Tests',
            description: 'Automatic tests',
            source: 'DETERMINISTIC',
            weight: 40,
            effectiveWeight: 50,
            minimum: 60,
            minimumMet: false,
            score: 50,
            contribution: 25,
            feedback: '7 of 14',
          },
          { criterionId: 'design', label: 'Design', source: 'NON_DETERMINISTIC', score: null },
        ],
      }),
    );
    expect(view?.kind).toBe('criteria');
    expect(view?.passingThreshold).toBe(60);
    expect(view?.thresholdInclusive).toBe(true);
    expect(view?.minimumsMet).toBe(false);
    const [tests, design] = view?.rows ?? [];
    expect(tests).toMatchObject({
      label: 'Tests',
      grader: 'automatic',
      weight: 50,
      configuredWeight: 40,
      belowMinimum: true,
      feedback: '7 of 14',
    });
    expect(design).toMatchObject({ grader: 'ai', state: 'unavailable' });
  });

  it('keeps criteria even when a label is absent', () => {
    const view = resultBreakdown(
      dimensions,
      result({ criteria: [{ criterionId: 'tests', label: null, score: 50 }] }),
    );
    expect(view?.kind).toBe('criteria');
    expect(view?.rows[0]).toMatchObject({ label: 'tests', score: 50 });
  });

  it('joins pinned names by id and preserves incomplete mixed results without calculating numbers', () => {
    const view = resultBreakdown(
      undefined,
      result({
        criteria: [
          {
            criterionId: 'tests',
            label: 'Tests',
            source: 'DETERMINISTIC',
            score: 0,
            contribution: 0,
          },
          { criterionId: 'design', label: ' ', source: 'NON_DETERMINISTIC', score: null },
        ],
      }),
      [
        {
          criterionId: 'design',
          label: 'Pinned design',
          description: 'Original expectations',
          weight: '35',
        },
      ],
    );
    expect(view?.rows).toHaveLength(2);
    expect(view?.rows[0]).toMatchObject({
      score: 0,
      contribution: 0,
      weight: null,
      grader: 'automatic',
    });
    expect(view?.rows[1]).toMatchObject({
      label: 'Pinned design',
      description: 'Original expectations',
      weight: 35,
      score: null,
      contribution: null,
      minimum: null,
      grader: 'ai',
    });
  });

  it('uses only published criterion identities and pinned weights when numeric results are absent', () => {
    const view = resultBreakdown(
      undefined,
      result(),
      [
        { criterionId: 'design', label: 'Pinned design', description: 'Original', weight: 35 },
        { criterionId: 'unused', label: 'Not evaluated', description: '', weight: 65 },
      ],
      {
        grade: 85,
        content: {
          summary: 'Published',
          criteria: [{ criterionId: 'design', feedback: 'Score 90 in prose' }],
          comments: [],
        },
      },
    );
    expect(view?.rows).toHaveLength(1);
    expect(view?.rows[0]).toMatchObject({
      label: 'Pinned design',
      weight: 35,
      score: null,
      contribution: null,
      minimum: null,
      state: 'unavailable',
      feedback: 'Score 90 in prose',
      testsTotal: null,
    });
    expect(view?.total).toBeNull();
  });

  it('does not create result rows from a pinned rubric alone', () => {
    expect(
      resultBreakdown(undefined, result(), [
        { criterionId: 'design', label: 'Design', description: '', weight: 100 },
      ]),
    ).toBeNull();
  });

  it('returns null when no source can be shown', () => {
    expect(resultBreakdown(undefined, result())).toBeNull();
    expect(resultBreakdown(correction(), undefined)).toBeNull();
  });

  it('keeps the criteria block weight only when the rubric configures it', () => {
    const base = {
      mode: 'preset',
      weights: { correctness: 40, performance: 20, complexity: 20, style: 20 },
    };
    expect(rubricView(base)?.weights.map(w => w.dimension)).not.toContain('CUSTOM_CRITERIA');
    const withBlock = rubricView({ ...base, weights: { ...base.weights, customCriteria: 10 } });
    expect(withBlock?.weights.at(-1)).toEqual({ dimension: 'CUSTOM_CRITERIA', weight: 10 });
  });
});

describe('resultBreakdown static evidence, descriptions and reasons', () => {
  const staticRow = (
    overrides: Partial<DimensionResult> & { dimension: string },
  ): DimensionResult => ({
    source: 'STATIC',
    state: 'COMPLETED',
    subScore: 84.02,
    weight: 30,
    contribution: 25.2,
    ...overrides,
  });

  it('keeps the metrics and a zero issue count of clean code, which is not "not measured"', () => {
    const data = correction({
      dimensions: [
        staticRow({
          dimension: 'COMPLEXITY',
          description: 'Complejidad estructural de tu código.',
          evidence: { cyclomaticComplexity: 6, maxNestingDepth: 2, issueCount: 0 },
        }),
        staticRow({ dimension: 'STYLE', subScore: 100, evidence: { issueCount: 0 } }),
      ],
    });
    const [complexity, style] = resultBreakdown(data, result())?.rows ?? [];
    expect(complexity.cyclomaticComplexity).toBe(6);
    expect(complexity.maxNestingDepth).toBe(2);
    expect(complexity.issueCount).toBe(0);
    expect(complexity.description).toBe('Complejidad estructural de tu código.');
    expect(style.issueCount).toBe(0);
    expect(style.cyclomaticComplexity).toBeNull();
    expect(style.description).toBeNull();
  });

  it('reads a correction written before these fields as not measured, without inventing zeros', () => {
    const data = correction({
      dimensions: [staticRow({ dimension: 'COMPLEXITY' }), staticRow({ dimension: 'STYLE' })],
    });
    for (const row of resultBreakdown(data, result())?.rows ?? []) {
      expect(row.cyclomaticComplexity).toBeNull();
      expect(row.maxNestingDepth).toBeNull();
      expect(row.issueCount).toBeNull();
      expect(row.reason).toBeNull();
      expect(row.description).toBeNull();
    }
  });

  it('keeps a reason it knows and ignores a code of a newer back', () => {
    const data = correction({
      dimensions: [
        staticRow({
          dimension: 'COMPLEXITY',
          state: 'NOT_APPLICABLE',
          subScore: null,
          reason: 'NO_STATIC_ANALYZER',
        }),
        staticRow({
          dimension: 'STYLE',
          state: 'NOT_APPLICABLE',
          subScore: null,
          reason: 'SOMETHING_NEW',
        }),
      ],
    });
    const [complexity, style] = resultBreakdown(data, result())?.rows ?? [];
    expect(complexity.reason).toBe('NO_STATIC_ANALYZER');
    expect(style.reason).toBeNull();
  });

  it('treats a blank description as absent so the dictionary text can take over', () => {
    const data = correction({
      dimensions: [staticRow({ dimension: 'STYLE', description: '   ' })],
    });
    expect(resultBreakdown(data, result())?.rows[0].description).toBeNull();
  });
});

describe('resultBreakdown with the minimums of the grading plan', () => {
  const criteria = [
    { criterionId: 'correctness', score: 100, weight: 40 },
    { criterionId: 'quiero_queque', score: 67, weight: 60 },
  ];
  const plan = (
    patch: Partial<NonNullable<Correction['gradingPlan']>> = {},
  ): NonNullable<Correction['gradingPlan']> => ({
    failedMinimumItemIds: ['quiero_queque'],
    items: [
      { itemId: 'correctness' },
      { itemId: 'quiero_queque', minimum: 70, label: 'Cumple lo pedido' },
    ],
    ...patch,
  });

  it('names the criterion under its minimum when Motor sent no minimum for it', () => {
    const view = resultBreakdown(correction(), result({ criteria }), [], null, plan());
    const named = view?.rows.find(row => row.id === 'quiero_queque');

    expect(named).toMatchObject({ minimum: 70, belowMinimum: true, label: 'Cumple lo pedido' });
    expect(view?.rows.find(row => row.id === 'correctness')).toMatchObject({
      minimum: null,
      belowMinimum: false,
      label: 'correctness',
    });
  });

  it('keeps what Motor sent for a criterion and adds nothing without a plan', () => {
    const withMinimum = resultBreakdown(
      correction(),
      result({
        criteria: [{ criterionId: 'quiero_queque', score: 90, minimum: 80, minimumMet: true }],
      }),
    );
    expect(withMinimum?.rows[0]).toMatchObject({ minimum: 80, belowMinimum: false });

    const bare = resultBreakdown(correction(), result({ criteria }));
    expect(bare?.rows.every(row => row.minimum === null && !row.belowMinimum)).toBe(true);
  });

  it('reads the plan of the correction itself when no other plan is given', () => {
    const view = resultBreakdown(correction({ gradingPlan: plan() }), result({ criteria }));

    expect(view?.rows.find(row => row.id === 'quiero_queque')?.belowMinimum).toBe(true);
  });

  it('does not mark a criterion the plan did not fail', () => {
    const view = resultBreakdown(
      correction(),
      result({ criteria }),
      [],
      null,
      plan({ failedMinimumItemIds: [] }),
    );

    expect(view?.rows.find(row => row.id === 'quiero_queque')).toMatchObject({
      minimum: 70,
      belowMinimum: false,
    });
  });
});

describe('resultBreakdown explanations', () => {
  const published = {
    feedbackId: 'f1',
    grade: 80,
    origin: 'AUTOMATIC',
    teacherModified: true,
    revision: 2,
    publishedAt: '2026-10-20T12:00:00Z',
    content: {
      summary: 'Resumen.',
      criteria: [{ criterionId: 'design', feedback: 'Texto editado por el docente.' }],
      comments: [],
    },
  };

  it('shows the published explanation when the teacher edited the one Motor kept', () => {
    const view = resultBreakdown(
      correction(),
      result({
        criteria: [{ criterionId: 'design', score: 80, feedback: 'Texto original de Motor.' }],
      }),
      [],
      published,
    );

    expect(view?.rows[0].feedback).toBe('Texto editado por el docente.');
  });

  it('keeps what Motor sent when nothing was published for the criterion', () => {
    const view = resultBreakdown(
      correction(),
      result({
        criteria: [{ criterionId: 'design', score: 80, feedback: 'Texto original de Motor.' }],
      }),
      [],
      { ...published, content: { ...published.content, criteria: [] } },
    );

    expect(view?.rows[0].feedback).toBe('Texto original de Motor.');
  });

  it('reads scoringGuidance and feedbackLanguage for LLM and deterministic criteria', () => {
    const view = resultBreakdown(
      correction(),
      result({
        criteria: [
          {
            criterionId: 'tests',
            source: 'DETERMINISTIC',
            score: 80,
            description: 'Ejecuta casos ocultos.',
            scoringGuidance: 'Cubrí los casos borde de entradas vacías.',
            feedbackLanguage: 'en',
          },
          {
            criterionId: 'design',
            source: 'NON_DETERMINISTIC',
            score: 70,
            description: 'Modularidad y cohesión.',
            scoringGuidance: 'Separá la validación de la persistencia.',
            feedback: 'Good structure overall.',
            feedbackLanguage: 'en',
          },
        ],
      }),
      [],
      {
        ...published,
        content: {
          ...published.content,
          language: 'en',
          criteria: [{ criterionId: 'design', feedback: 'Good structure overall.' }],
        },
      },
    );

    expect(view?.rows[0].scoringGuidance).toBe('Cubrí los casos borde de entradas vacías.');
    expect(view?.rows[0].feedbackLanguage).toBeNull();
    expect(view?.rows[1].scoringGuidance).toBe('Separá la validación de la persistencia.');
    expect(view?.rows[1].feedbackLanguage).toBe('en');
  });
});

describe('components of a multi-component run', () => {
  const run = (evidence: NonNullable<Correction['dimensions']>[number]['evidence']): Correction =>
    correction({
      dimensions: [
        {
          dimension: 'CORRECTNESS',
          source: 'SANDBOX',
          state: 'COMPLETED',
          subScore: 60,
          weight: 100,
          contribution: 60,
          evidence,
        },
      ],
    });

  const correctness = (data: Correction): BreakdownRow | undefined =>
    resultBreakdown(data, result())?.rows.find(row => row.id === 'CORRECTNESS');

  it('groups each suite under its component with the points of that component', () => {
    const row = correctness(
      run({
        suites: [
          { id: 'api-basic', componentId: 'api', approved: true, earned: 10, max: 10 },
          { id: 'worker-tests', componentId: 'worker', approved: false, earned: '2', max: '5' },
          { id: 'smoke', approved: true, earned: 1, max: 1 },
        ],
        components: [
          { componentId: 'api', status: 'COMPLETED', compilationStatus: 'OK', earned: 10, max: 10 },
          {
            componentId: 'worker',
            status: 'COMPLETED',
            compilationStatus: 'OK',
            earned: '2',
            max: '5',
          },
        ],
      }),
    );

    expect(row?.components.map(part => [part.id, part.earned, part.max])).toEqual([
      ['api', 10, 10],
      ['worker', 2, 5],
    ]);
    expect(row?.components.map(part => part.suites.map(suite => suite.id))).toEqual([
      ['api-basic'],
      ['worker-tests'],
    ]);
    // A suite the map does not name is not lost: it stays in the flat list of the row, and the
    // suites of a component are shown with it.
    expect(row?.suites.map(suite => suite.id)).toEqual(['smoke']);
  });

  it('reads a component without amounts as zero and never crashes on a state it does not know', () => {
    const row = correctness(
      run({
        suites: [],
        components: [
          { componentId: 'web', status: 'COMPLETED', compilationStatus: 'NO_HIDDEN_TESTS' },
          { componentId: 'odd', status: 'SOMETHING_NEW', compilationStatus: 'UNHEARD_OF' },
        ],
      }),
    );

    expect(row?.components.map(part => [part.id, part.earned, part.max])).toEqual([
      ['web', 0, 0],
      ['odd', 0, 0],
    ]);
    expect(row?.components.map(part => part.state)).toEqual(['doesNotScore', 'unknown']);
  });

  it('keeps a component that timed out or ran out of memory in its own state', () => {
    const row = correctness(
      run({
        suites: [],
        components: [
          { componentId: 'slow', status: 'TIMEOUT', earned: 0, max: 0 },
          { componentId: 'heavy', status: 'OOM', earned: 0, max: 0 },
        ],
      }),
    );

    expect(row?.components.map(part => part.state)).toEqual(['timedOut', 'outOfMemory']);
  });

  it('keeps a component that did not compile apart from the ones that scored', () => {
    const mixed = correction({
      status: 'NO_COMPILE',
      dimensions: [
        {
          dimension: 'CORRECTNESS',
          state: 'COMPLETED',
          subScore: 60,
          weight: 100,
          contribution: 60,
          evidence: {
            suites: [],
            components: [
              {
                componentId: 'api',
                status: 'COMPLETED',
                compilationStatus: 'OK',
                earned: 10,
                max: 10,
              },
              {
                componentId: 'worker',
                status: 'COMPLETED',
                compilationStatus: 'FAILED',
                compilationReason: 'compilation_failed',
                earned: 0,
                max: 5,
              },
            ],
          },
        },
      ],
    });

    expect(correctness(mixed)?.components.map(part => [part.id, part.state])).toEqual([
      ['api', 'scored'],
      ['worker', 'failedCompile'],
    ]);
    // The attempt no longer claims that the whole delivery failed to compile.
    expect(technicalState(mixed)).not.toBe('noCompile');
  });

  it('says the run does not score when no component has hidden tests', () => {
    const noHiddenTests = correction({
      status: 'NO_COMPILE',
      dimensions: [
        {
          dimension: 'CORRECTNESS',
          state: 'COMPLETED',
          subScore: 0,
          weight: 100,
          contribution: 0,
          evidence: {
            components: [
              {
                componentId: 'api',
                status: 'COMPLETED',
                compilationStatus: 'NO_HIDDEN_TESTS',
                compilationReason: 'no_hidden_tests',
                earned: 0,
                max: 0,
              },
              {
                componentId: 'web',
                status: 'COMPLETED',
                compilationStatus: 'NO_HIDDEN_TESTS',
                earned: 0,
                max: 0,
              },
            ],
          },
        },
      ],
    });

    expect(technicalState(noHiddenTests)).toBe('notScored');
    // A delivery that really did not compile still says so.
    expect(
      technicalState(
        correction({
          status: 'NO_COMPILE',
          dimensions: [
            {
              dimension: 'CORRECTNESS',
              state: 'COMPLETED',
              subScore: 0,
              weight: 100,
              contribution: 0,
              evidence: {
                components: [
                  { componentId: 'api', compilationStatus: 'FAILED', earned: 0, max: 5 },
                ],
              },
            },
          ],
        }),
      ),
    ).toBe('noCompile');
  });
});

describe('correctionErrorOf', () => {
  it('anErrorCorrectionShowsItsReasonInsteadOfNoReview', () => {
    expect(
      correctionErrorOf(correction({ status: 'ERROR', reason: 'ENVIRONMENT_UNEXPECTED_EXIT' })),
    ).toEqual({ reason: 'ENVIRONMENT_UNEXPECTED_EXIT' });
  });

  it('says a failed correction without a reason as failed anyway', () => {
    expect(correctionErrorOf(correction({ status: 'ERROR', reason: ' ' }))).toEqual({
      reason: null,
    });
  });

  it('has nothing to say about a correction that did not fail or is missing', () => {
    expect(correctionErrorOf(correction({ status: 'COMPLETED' }))).toBeUndefined();
    expect(correctionErrorOf(undefined)).toBeUndefined();
  });
});

describe('resultBreakdown with a provisional grade', () => {
  const criteria = [
    { criterionId: 'correctness', score: 100, weight: 60, source: 'DETERMINISTIC' },
  ];
  const plan = (
    patch: Partial<NonNullable<Correction['gradingPlan']>> = {},
  ): NonNullable<Correction['gradingPlan']> => ({
    provisional: true,
    items: [
      { itemId: 'correctness', source: 'DETERMINISTIC' },
      {
        itemId: 'design',
        source: 'NON_DETERMINISTIC',
        label: 'Design',
        weight: 40,
        effectiveWeight: 40,
        aiPending: true,
        nextAttemptAt: '2026-11-17T15:00:00Z',
      },
    ],
    ...patch,
  });

  it('adds the AI criterion from Practical when the Motor result lacks it', () => {
    const view = resultBreakdown(correction(), result({ criteria }), [], null, plan());
    const pending = view?.rows.find(row => row.id === 'design');

    expect(view?.provisional).toBe(true);
    expect(pending).toMatchObject({
      label: 'Design',
      grader: 'ai',
      state: 'aiPending',
      score: null,
      weight: 40,
      nextAttemptAt: '2026-11-17T15:00:00Z',
    });
  });

  it('shows the rectified AI criterion as graded once the plan carries its score', () => {
    const rectified = plan({
      provisional: false,
      items: [
        { itemId: 'correctness', source: 'DETERMINISTIC' },
        { itemId: 'design', source: 'NON_DETERMINISTIC', score: 72, aiPending: false },
      ],
    });
    const view = resultBreakdown(correction(), result({ criteria }), [], null, rectified);

    expect(view?.provisional).toBe(false);
    expect(view?.rows.find(row => row.id === 'design')).toMatchObject({
      state: 'graded',
      score: 72,
      nextAttemptAt: null,
    });
  });

  it('shows a rectified AI criterion with its score', () => {
    // After a late AI answer Practical's plan item is applicable again and carries the score.
    const rectified = plan({
      provisional: false,
      items: [
        { itemId: 'correctness', source: 'DETERMINISTIC' },
        {
          itemId: 'design',
          source: 'NON_DETERMINISTIC',
          notApplicable: false,
          aiPending: false,
          score: 85,
        },
      ],
    });
    const view = resultBreakdown(correction(), result({ criteria }), [], null, rectified);
    const rows = view?.rows.filter(row => row.id === 'design');

    expect(rows).toHaveLength(1);
    expect(rows?.[0]).toMatchObject({ state: 'graded', grader: 'ai', score: 85 });
  });

  it('marks a criterion Motor carries without score as pending when the plan says so', () => {
    const view = resultBreakdown(
      correction(),
      result({ criteria: [...criteria, { criterionId: 'design', source: 'NON_DETERMINISTIC' }] }),
      [],
      null,
      plan(),
    );

    expect(view?.rows.filter(row => row.id === 'design')).toHaveLength(1);
    expect(view?.rows.find(row => row.id === 'design')?.state).toBe('aiPending');
  });

  it('is not provisional without a plan', () => {
    const view = resultBreakdown(correction(), result({ criteria }));

    expect(view?.provisional).toBe(false);
    expect(view?.rows.some(row => row.state === 'aiPending')).toBe(false);
  });

  it('reads one or two strengths and improvements of a criterion from the publication', () => {
    const view = resultBreakdown(
      correction(),
      result({
        criteria: [{ criterionId: 'design', source: 'NON_DETERMINISTIC', score: 70 }],
      }),
      [],
      {
        feedbackId: 'f1',
        content: {
          summary: null,
          criteria: [
            {
              criterionId: 'design',
              feedback: 'Good structure.',
              strengths: ['Clear names', '  '],
              improvements: ['Extract the inner loop'],
            },
          ],
          comments: [],
        },
      },
    );

    expect(view?.rows[0].strengths).toEqual(['Clear names']);
    expect(view?.rows[0].improvements).toEqual(['Extract the inner loop']);
  });
});

describe('resultBreakdown with Motor rectification criteria', () => {
  it('falls back to original criteria/dimensions when rectification has no criteria rows (old backend, null, or empty)', () => {
    const originalCriteria = [
      { criterionId: 'c1', label: 'Crit 1', score: 60, weight: 100, contribution: 60 },
    ];
    const noRect = resultBreakdown(
      correction({ quality: 60 }),
      result({ criteria: originalCriteria }),
    );
    const nullRect = resultBreakdown(
      correction({ quality: 60 }),
      result({
        criteria: originalCriteria,
        rectification: { resultRevision: 2, sourceQuality: 80, criteria: null },
      }),
    );
    const emptyRect = resultBreakdown(
      correction({ quality: 60 }),
      result({
        criteria: originalCriteria,
        rectification: { resultRevision: 2, sourceQuality: 80, criteria: [] },
      }),
    );

    expect(noRect?.rows[0].score).toBe(60);
    expect(nullRect?.rows[0].score).toBe(60);
    expect(emptyRect?.rows[0].score).toBe(60);
    // Global rectification without criteria rows preserves correction.quality as total.
    expect(emptyRect?.total).toBe(60);
  });

  it('uses rectification.criteria over original criteria, enriches text, and attaches originalScore/originalContribution only when changed', () => {
    const view = resultBreakdown(
      correction({
        quality: 55,
        gradingPlan: {
          provisional: false,
          failedMinimumItemIds: ['req-1'],
          items: [
            { itemId: 'req-1', source: 'DETERMINISTIC', minimum: 60, score: 50, contribution: 30 },
            { itemId: 'req-2', source: 'NON_DETERMINISTIC', score: 62.5, contribution: 25 },
          ],
        },
      }),
      result({
        requiredMinimumsMet: false,
        criteria: [
          {
            criterionId: 'req-1',
            label: 'Requirement 1',
            description: 'Original desc 1',
            source: 'DETERMINISTIC',
            weight: 60,
            effectiveWeight: 60,
            minimum: 60,
            minimumMet: false,
            score: 50,
            contribution: 30,
          },
          {
            criterionId: 'req-2',
            label: 'Requirement 2',
            description: 'Original desc 2',
            source: 'NON_DETERMINISTIC',
            weight: 40,
            effectiveWeight: 40,
            score: 62.5,
            contribution: 25,
          },
        ],
        rectification: {
          resultRevision: 2,
          sourceRevision: 2,
          sourceQuality: 73,
          status: 'APPLIED',
          requiredMinimumsMet: true,
          criteria: [
            {
              kind: 'CRITERION',
              criterionId: 'req-1',
              weight: 60,
              effectiveWeight: 60,
              minimum: 60,
              minimumMet: true,
              score: 80,
              contribution: 48,
            },
            {
              kind: 'CRITERION',
              criterionId: 'req-2',
              weight: 40,
              effectiveWeight: 40,
              score: 62.5,
              contribution: 25,
            },
          ],
        },
      }),
    );

    expect(view?.kind).toBe('criteria');
    expect(view?.total).toBe(73);
    expect(view?.minimumsMet).toBe(true);

    const row1 = view?.rows.find(r => r.id === 'req-1');
    expect(row1?.label).toBe('Requirement 1');
    expect(row1?.description).toBe('Original desc 1');
    expect(row1?.score).toBe(80);
    expect(row1?.contribution).toBe(48);
    expect(row1?.originalScore).toBe(50);
    expect(row1?.originalContribution).toBe(30);
    // Old plan's failedMinimumItemIds must not mark req-1 as belowMinimum when rectified row meets minimum.
    expect(row1?.belowMinimum).toBe(false);

    const row2 = view?.rows.find(r => r.id === 'req-2');
    expect(row2?.score).toBe(62.5);
    expect(row2?.originalScore).toBeUndefined();
    expect(row2?.originalContribution).toBeUndefined();
  });

  it('overrides minimumsMet with rectification.requiredMinimumsMet false->true and true->false, falling back when null', () => {
    const baseCriteria = [{ kind: 'CRITERION', criterionId: 'c1', score: 50, contribution: 50 }];

    const overriddenFalse = resultBreakdown(
      correction(),
      result({
        requiredMinimumsMet: true,
        rectification: {
          sourceQuality: 50,
          requiredMinimumsMet: false,
          criteria: baseCriteria,
        },
      }),
    );
    expect(overriddenFalse?.minimumsMet).toBe(false);

    const fallbackToResult = resultBreakdown(
      correction(),
      result({
        requiredMinimumsMet: false,
        rectification: {
          sourceQuality: 50,
          requiredMinimumsMet: null,
          criteria: baseCriteria,
        },
      }),
    );
    expect(fallbackToResult?.minimumsMet).toBe(false);
  });

  it('overrides minimumsMet with rectification.requiredMinimumsMet even when rectification.criteria is empty, null, or absent', () => {
    const originalCriteria = [
      { criterionId: 'c1', label: 'Crit 1', score: 60, weight: 100, contribution: 60 },
    ];

    const emptyCriteriaTrue = resultBreakdown(
      correction({ quality: 85 }),
      result({
        requiredMinimumsMet: false,
        criteria: originalCriteria,
        rectification: {
          sourceQuality: 85,
          requiredMinimumsMet: true,
          criteria: [],
        },
      }),
    );
    expect(emptyCriteriaTrue?.minimumsMet).toBe(true);
    expect(emptyCriteriaTrue?.rows[0].score).toBe(60);
    expect(emptyCriteriaTrue?.total).toBe(85);

    const nullCriteriaFalse = resultBreakdown(
      correction({ quality: 70 }),
      result({
        requiredMinimumsMet: true,
        criteria: originalCriteria,
        rectification: {
          sourceQuality: 70,
          requiredMinimumsMet: false,
          criteria: null,
        },
      }),
    );
    expect(nullCriteriaFalse?.minimumsMet).toBe(false);
    expect(nullCriteriaFalse?.rows[0].score).toBe(60);

    const absentCriteriaTrue = resultBreakdown(
      correction({ quality: 90 }),
      result({
        requiredMinimumsMet: false,
        criteria: originalCriteria,
        rectification: {
          sourceQuality: 90,
          requiredMinimumsMet: true,
        },
      }),
    );
    expect(absentCriteriaTrue?.minimumsMet).toBe(true);
  });

  it('keeps PENDING or CONFLICT rectification status when criteria from last APPLIED revision are present', () => {
    for (const status of ['PENDING', 'CONFLICT'] as const) {
      const view = resultBreakdown(
        correction({ quality: 50 }),
        result({
          criteria: [{ criterionId: 'c1', score: 50, weight: 100, contribution: 50 }],
          rectification: {
            resultRevision: 2,
            sourceQuality: 85,
            status,
            criteria: [
              { kind: 'CRITERION', criterionId: 'c1', score: 85, weight: 100, contribution: 85 },
            ],
          },
        }),
      );
      expect(view?.total).toBe(85);
      expect(view?.rows[0].score).toBe(85);
      expect(view?.rows[0].originalScore).toBe(50);
    }
  });

  it('handles DIMENSION rectifications: preserves kind, correctnessThreshold, cappedByCorrectness, CUSTOM_CRITERIA, and evidence', () => {
    const baseCorrection = correction({
      quality: 68,
      rubric: { mode: 'custom', correctnessThreshold: 50, styleChecks: ['CHECKSTYLE'] },
      dimensions: [
        {
          dimension: 'CORRECTNESS',
          source: 'SANDBOX',
          state: 'COMPLETED',
          subScore: 60,
          weight: 80,
          contribution: 48,
          evidence: { testsPassed: 6, testsTotal: 10 },
        },
        {
          dimension: 'STYLE',
          source: 'STATIC',
          state: 'COMPLETED',
          subScore: 100,
          weight: 20,
          contribution: 20,
        },
      ],
    });

    // Score 49 (< 50): Style is capped, contribution 0, total 39.2.
    const cappedView = resultBreakdown(
      baseCorrection,
      result({
        rectification: {
          sourceQuality: 39.2,
          status: 'APPLIED',
          criteria: [
            {
              kind: 'DIMENSION',
              criterionId: 'CORRECTNESS',
              weight: 80,
              effectiveWeight: 80,
              score: 49,
              contribution: 39.2,
              capped: false,
            },
            {
              kind: 'DIMENSION',
              criterionId: 'STYLE',
              weight: 20,
              effectiveWeight: 20,
              score: 100,
              contribution: 0,
              capped: true,
            },
            {
              kind: 'DIMENSION',
              criterionId: 'CUSTOM_CRITERIA',
              weight: 0,
              effectiveWeight: 0,
              score: 80,
              contribution: 0,
              capped: false,
              notApplicable: true,
            },
          ],
        },
      }),
    );

    expect(cappedView?.kind).toBe('dimensions');
    expect(cappedView?.total).toBe(39.2);
    expect(cappedView?.minimumsMet).toBeNull();

    const correctnessRow = cappedView?.rows.find(r => r.id === 'CORRECTNESS');
    expect(correctnessRow?.dimension).toBe('CORRECTNESS');
    expect(correctnessRow?.minimum).toBe(50);
    expect(correctnessRow?.belowMinimum).toBe(true);
    expect(correctnessRow?.testsPassed).toBe(6);
    expect(correctnessRow?.originalScore).toBe(60);
    expect(correctnessRow?.originalContribution).toBe(48);

    const styleRow = cappedView?.rows.find(r => r.id === 'STYLE');
    expect(styleRow?.dimension).toBe('STYLE');
    expect(styleRow?.cappedByCorrectness).toBe(true);
    expect(styleRow?.styleChecks).toEqual(['CHECKSTYLE']);
    expect(styleRow?.originalScore).toBeUndefined();
    expect(styleRow?.originalContribution).toBe(20);

    const customRow = cappedView?.rows.find(r => r.id === 'CUSTOM_CRITERIA');
    expect(customRow?.dimension).toBe('CUSTOM_CRITERIA');
    expect(customRow?.state).toBe('notApplicable');

    // Exact threshold 50: not capped.
    const atThresholdView = resultBreakdown(
      baseCorrection,
      result({
        rectification: {
          sourceQuality: 60,
          status: 'APPLIED',
          criteria: [
            {
              kind: 'DIMENSION',
              criterionId: 'CORRECTNESS',
              weight: 80,
              effectiveWeight: 80,
              score: 50,
              contribution: 40,
              capped: false,
            },
            {
              kind: 'DIMENSION',
              criterionId: 'STYLE',
              weight: 20,
              effectiveWeight: 20,
              score: 100,
              contribution: 20,
              capped: false,
            },
          ],
        },
      }),
    );

    expect(atThresholdView?.minimumsMet).toBeNull();
    expect(atThresholdView?.rows.find(r => r.id === 'CORRECTNESS')?.belowMinimum).toBe(false);
    expect(atThresholdView?.rows.find(r => r.id === 'STYLE')?.cappedByCorrectness).toBe(false);
  });
});
