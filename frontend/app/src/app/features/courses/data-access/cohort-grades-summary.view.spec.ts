import { describe, expect, it } from 'vitest';

import { GradebookColumn } from './cohort-grades.models';
import {
  EngineGradesSummaryChallengeDto,
  EngineGradesSummaryDto,
} from './cohort-grades-summary.models';
import {
  approvalRate,
  challengeSubmissionsOf,
  emptySummary,
  summaryFromEngine,
} from './cohort-grades-summary.view';

const challenge = (
  challengeId: string,
  over: Partial<EngineGradesSummaryChallengeDto> = {},
): EngineGradesSummaryChallengeDto => ({
  challengeId,
  title: 'Challenge ' + challengeId,
  mandatory: true,
  approvalRatePct: 50,
  averageAttempts: 1.5,
  avgResolutionSeconds: 60,
  lateSubmissions: 2,
  pendingCorrection: 0,
  annulledAttempts: 1,
  passed: 0,
  failed: 0,
  submitted: 0,
  ...over,
});

const dto = (over: Partial<EngineGradesSummaryDto> = {}): EngineGradesSummaryDto => ({
  courseId: 'cohort-1',
  generatedAt: '2026-10-31T10:00:00Z',
  status: 'AVAILABLE',
  rule: 'AVERAGE_MANDATORY',
  approvalThreshold: 60,
  students: {
    total: 10,
    approved: 4,
    failed: 2,
    inProgress: 3,
    notStarted: 1,
    pendingCorrectionAttempts: 3,
  },
  finalScore: {
    average: 70,
    median: 72,
    distribution: { '0-19': 0, '20-39': 1, '40-59': 2, '60-79': 4, '80-100': 3 },
  },
  challenges: [challenge('c1')],
  ...over,
});

const column = (
  challengeId: string,
  contentType: GradebookColumn['contentType'],
): GradebookColumn => ({
  challengeId,
  title: 'Column ' + challengeId,
  sectionId: 's1',
  sectionName: 'Unit 1',
  mandatory: true,
  approvalThreshold: null,
  contentType,
});

describe('approvalRate', () => {
  it('approvalRate_isPassedOverTheStudentsWithAVerdict', () => {
    expect(approvalRate(3, 1)).toBe(75);
    expect(approvalRate(0, 4)).toBe(0);
  });

  it('approvalRate_nobodyDecidedIsNullNotZero', () => {
    expect(approvalRate(0, 0)).toBeNull();
  });
});

describe('summaryFromEngine', () => {
  it('summaryFromEngine_namesTheEngineAsTheSourceAndKeepsTheCourseNumbers', () => {
    const summary = summaryFromEngine('cohort-1', dto());

    expect(summary).toMatchObject({
      courseId: 'cohort-1',
      source: 'engine',
      status: 'AVAILABLE',
      rule: 'AVERAGE_MANDATORY',
      approvalThreshold: 60,
      generatedAt: '2026-10-31T10:00:00Z',
      students: { total: 10, approved: 4, failed: 2, inProgress: 3, notStarted: 1 },
      finalScore: { average: 70, median: 72 },
    });
    expect(summary.finalScore.distribution['60-79']).toBe(4);
  });

  it('summaryFromEngine_challengeRateComesFromItsPassedAndFailedCounts', () => {
    const summary = summaryFromEngine(
      'cohort-1',
      dto({
        challenges: [
          challenge('c1', { passed: 3, failed: 1, submitted: 6, pendingCorrection: 2 }),
          challenge('c2', { passed: 0, failed: 0 }),
        ],
      }),
    );

    expect(summary.challenges.map(c => c.approvalRatePct)).toEqual([75, null]);
    expect(summary.challenges[0]).toMatchObject({
      submitted: 6,
      passed: 3,
      failed: 1,
      pendingCorrection: 2,
      mandatory: true,
    });
  });

  it('summaryFromEngine_missingFinalScoreAndTitleStayNotKnown', () => {
    const summary = summaryFromEngine(
      'cohort-1',
      dto({
        finalScore: { average: null, median: null, distribution: {} as never },
        challenges: [challenge('c1', { title: null, averageAttempts: null })],
      }),
    );

    expect(summary.finalScore.average).toBeNull();
    expect(summary.finalScore.distribution['0-19']).toBe(0);
    expect(summary.challenges[0]).toMatchObject({ title: '', averageAttempts: null });
  });
});

describe('emptySummary', () => {
  it('emptySummary_aCourseWithoutChallengesIsNoDataAndEveryoneHasNotStarted', () => {
    const summary = emptySummary('cohort-1', 12);

    expect(summary.status).toBe('NO_DATA');
    expect(summary.students).toMatchObject({ total: 12, notStarted: 12, approved: 0 });
    expect(summary.finalScore.average).toBeNull();
  });
});

describe('challengeSubmissionsOf', () => {
  it('challengeSubmissionsOf_putsTheMostPendingFirstAndKeepsRoadmapOrderOnTies', () => {
    const summary = summaryFromEngine(
      'cohort-1',
      dto({
        challenges: [
          challenge('c1', { pendingCorrection: 0, submitted: 5, passed: 4 }),
          challenge('c2', { pendingCorrection: 3, submitted: 7, passed: 1 }),
          challenge('c3', { pendingCorrection: 0 }),
        ],
      }),
    );

    const rows = challengeSubmissionsOf(summary, [
      column('c1', 'PRACTICAL'),
      column('c2', 'THEORETICAL'),
      column('c3', 'PRACTICAL'),
    ]);

    expect(rows.map(row => row.challengeId)).toEqual(['c2', 'c1', 'c3']);
    expect(rows[0]).toEqual({
      challengeId: 'c2',
      title: 'Challenge c2',
      contentType: 'THEORETICAL',
      students: 10,
      submitted: 7,
      passed: 1,
      pendingCorrection: 3,
    });
  });

  it('challengeSubmissionsOf_withoutATitleFromTheEngineUsesTheOneOfTheRoadmap', () => {
    const summary = summaryFromEngine(
      'cohort-1',
      dto({ challenges: [challenge('c1', { title: null })] }),
    );

    expect(challengeSubmissionsOf(summary, [column('c1', 'PRACTICAL')])[0].title).toBe('Column c1');
  });
});
