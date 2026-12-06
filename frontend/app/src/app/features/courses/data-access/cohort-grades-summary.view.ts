import { ChallengeSubmissions, GradebookColumn } from './cohort-grades.models';
import {
  CourseGradesSummaryView,
  EngineGradesSummaryDto,
  FINAL_SCORE_BUCKETS,
  FinalScoreBucket,
} from './cohort-grades-summary.models';

/** Students the compact heatmap of the summary draws; the whole list lives in the gradebook. */
export const HEATMAP_PAGE_SIZE = 10;

/**
 * Percentage of the students with a verdict that passed.
 * @returns null when nobody has a verdict yet: "not known" is never drawn as 0
 */
export function approvalRate(passed: number, failed: number): number | null {
  const decided = passed + failed;
  return decided > 0 ? (passed / decided) * 100 : null;
}

/**
 * Motor's summary in the shape the components read. The approval rate of a challenge is computed
 * here from `passed` and `failed`, so it always agrees with the counts shown next to it.
 *
 * @param courseId the cohort the summary was asked for
 * @param dto Motor's answer
 * @returns the view of the grades summary
 */
export function summaryFromEngine(
  courseId: string,
  dto: EngineGradesSummaryDto,
): CourseGradesSummaryView {
  const distribution = Object.fromEntries(
    FINAL_SCORE_BUCKETS.map(bucket => [bucket, dto.finalScore?.distribution?.[bucket] ?? 0]),
  ) as Record<FinalScoreBucket, number>;
  return {
    courseId,
    generatedAt: dto.generatedAt ?? null,
    status: dto.status,
    source: 'engine',
    rule: dto.rule ?? null,
    approvalThreshold: dto.approvalThreshold ?? null,
    students: dto.students,
    finalScore: {
      average: dto.finalScore?.average ?? null,
      median: dto.finalScore?.median ?? null,
      distribution,
    },
    challenges: (dto.challenges ?? []).map(challenge => ({
      challengeId: challenge.challengeId,
      title: challenge.title ?? '',
      mandatory: challenge.mandatory === true,
      approvalRatePct: approvalRate(challenge.passed, challenge.failed),
      averageAttempts: challenge.averageAttempts ?? null,
      avgResolutionSeconds: challenge.avgResolutionSeconds ?? null,
      lateSubmissions: challenge.lateSubmissions ?? null,
      pendingCorrection: challenge.pendingCorrection,
      submitted: challenge.submitted,
      passed: challenge.passed,
      failed: challenge.failed,
      annulledAttempts: challenge.annulledAttempts ?? null,
    })),
  };
}

/** The summary of a course whose roadmap has no challenges: nothing to grade, so Motor is not asked. */
export function emptySummary(courseId: string, enrolled: number): CourseGradesSummaryView {
  const distribution = Object.fromEntries(FINAL_SCORE_BUCKETS.map(bucket => [bucket, 0])) as Record<
    FinalScoreBucket,
    number
  >;
  return {
    courseId,
    generatedAt: null,
    status: 'NO_DATA',
    source: 'engine',
    rule: null,
    approvalThreshold: null,
    students: {
      total: enrolled,
      approved: 0,
      failed: 0,
      inProgress: 0,
      notStarted: enrolled,
      pendingCorrectionAttempts: 0,
    },
    finalScore: { average: null, median: null, distribution },
    challenges: [],
  };
}

/**
 * One entry per challenge with how many students submitted, passed and wait for a correction, read
 * from Motor's summary; the type of each comes from the roadmap columns. The ones with the most
 * pending corrections come first; ties keep the roadmap order.
 */
export function challengeSubmissionsOf(
  summary: CourseGradesSummaryView,
  columns: readonly GradebookColumn[],
): ChallengeSubmissions[] {
  const byId = new Map(columns.map(column => [column.challengeId, column]));
  return summary.challenges
    .map(challenge => ({
      challengeId: challenge.challengeId,
      title: challenge.title || (byId.get(challenge.challengeId)?.title ?? ''),
      contentType: byId.get(challenge.challengeId)?.contentType ?? null,
      students: summary.students.total,
      submitted: challenge.submitted,
      passed: challenge.passed,
      pendingCorrection: challenge.pendingCorrection,
    }))
    .sort((a, b) => b.pendingCorrection - a.pendingCorrection);
}
