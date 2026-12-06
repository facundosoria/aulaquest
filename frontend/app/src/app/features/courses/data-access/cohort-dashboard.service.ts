import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiResponse } from '../../../core/models/api-response.model';
import { CohortCommunityStats, parseCohortCommunityStats } from './cohort-community-stats.models';
import {
  CohortRiskSummary,
  CohortSummary,
  CohortSummaryWire,
  CohortSurveyKpi,
  SummaryPeriod,
} from './cohort-dashboard.models';
import {
  CohortSurveyCommentsPage,
  SURVEY_COMMENTS_PAGE_SIZE,
  parseCohortSurveyComments,
} from './cohort-survey-comments.models';
import {
  RoadmapCohortProgress,
  RoadmapCohortProgressWire,
  RoadmapXpTimeline,
} from './cohort-progress.models';
import { XpWeekRange } from './cohort-xp-weeks';

/**
 * Path of the counters of one cohort in Courses, relative to `environment.apiUrl`.
 *
 * @param cohortId cohort whose counters are read; it is the id of the URL, not `courseBaseId`.
 * @returns the path of the summary.
 */
export const cohortSummaryEndpoint = (cohortId: string): string =>
  `/course/course-cohorts/${encodeURIComponent(cohortId)}/summary`;

/**
 * Path of the progress summary of one cohort in Roadmap. Roadmap calls the cohort `courseId`, so
 * the id sent is the one of the cohort too, never the roadmap id.
 *
 * @param cohortId cohort whose progress is read.
 * @returns the path of the summary.
 */
export const cohortProgressEndpoint = (cohortId: string): string =>
  `/roadmap/courses/${encodeURIComponent(cohortId)}/progress/summary`;

/**
 * Path of the weekly XP of one cohort in Roadmap.
 *
 * @param cohortId cohort whose XP is read.
 * @returns the path of the series.
 */
export const cohortXpTimelineEndpoint = (cohortId: string): string =>
  `/roadmap/courses/${encodeURIComponent(cohortId)}/xp-timeline`;

/**
 * Path of the community numbers of one cohort, relative to `environment.apiUrl` (the Gateway
 * routes `/api/community` to Community, the same prefix as `CommunityService`).
 *
 * @param cohortId cohort whose community is read.
 * @returns the path of the stats.
 */
export const cohortCommunityStatsEndpoint = (cohortId: string): string =>
  `/community/cohorts/${encodeURIComponent(cohortId)}/stats`;

/**
 * Path of the teacher panel (risk and approval) of one cohort in Backoffice.
 *
 * @param cohortId cohort whose risk is read.
 * @returns the path of the teacher panel.
 */
export const cohortRiskEndpoint = (cohortId: string): string =>
  `/backoffice/reports/courses/${encodeURIComponent(cohortId)}/teacher`;

/**
 * Path of the CSAT/NPS survey KPIs of one cohort in Backoffice.
 *
 * @param cohortId cohort whose survey KPIs are read.
 * @returns the path of the KPIs.
 */
export const cohortSurveyKpiEndpoint = (cohortId: string): string =>
  `/backoffice/reports/courses/${encodeURIComponent(cohortId)}/kpis`;

/**
 * Path of the free-text comments of the survey of one cohort in Courses.
 *
 * @param cohortId cohort whose survey comments are read.
 * @returns the path of the comments.
 */
export const cohortSurveyCommentsEndpoint = (cohortId: string): string =>
  `/course/course-cohorts/${encodeURIComponent(cohortId)}/survey/analytics/comments`;

/** One page of the survey comments of one cohort. */
export interface SurveyCommentsQuery {
  readonly cohortId: string;
  /** Zero-based page. */
  readonly page: number;
}

/**
 * A read whose failure the block of the tab explains by itself, so the global error toast stays
 * quiet (the same criterion as `StudentProgressService`).
 */
function quietRead(url: string, params?: Record<string, string>): HttpResourceRequest {
  return {
    url,
    ...(params ? { params } : {}),
    context: new HttpContext().set(SKIP_ERROR_TOAST, true),
  };
}

const ISO_DAY = /^\d{4}-\d{2}-\d{2}$/;

/** The query parameters of a period, or none when the summary is the cumulative one. */
function periodParams(period: SummaryPeriod | undefined): Record<string, string> | undefined {
  return period ? { from: period.from, to: period.to } : undefined;
}

/**
 * @param from first day the service says it applied
 * @param to last day the service says it applied
 * @returns the period, or `null` unless both days are there as `YYYY-MM-DD`
 */
function periodOf(from: unknown, to: unknown): SummaryPeriod | null {
  return isIsoDay(from) && isIsoDay(to) ? { from, to } : null;
}

/** A `YYYY-MM-DD` day, the only shape the screen can write back as a date. */
function isIsoDay(value: unknown): value is string {
  return typeof value === 'string' && ISO_DAY.test(value);
}

/**
 * Reads the Courses summary, turning its loose `from`/`to` into the period it applied: `null` both
 * when Courses answered the cumulative totals and when it is a version that does not know periods.
 */
function parseSummary(raw: unknown): CohortSummary {
  const { from, to, ...rest } = raw as CohortSummaryWire;
  return { ...rest, period: periodOf(from, to) };
}

/** Roadmap wraps its answers in `ApiResponse<T>`; Courses answers the DTO itself. */
function unwrap<T>(raw: unknown): T {
  return (raw as ApiResponse<T>).data;
}

/**
 * Takes the envelope off the progress summary and settles the key of the active students, which
 * arrives as `activeLast_7Days` today and would arrive as `activeLast7Days` if the case converter
 * learned about digits. A key that is missing stays `null`, never 0. The period Roadmap applied is
 * kept only when both of its days are there.
 */
function parseProgress(raw: unknown): RoadmapCohortProgress {
  const { activeLast_7Days, activeLast7Days, period, ...rest } =
    unwrap<RoadmapCohortProgressWire>(raw);
  const applied =
    typeof period === 'object' && period !== null ? (period as Partial<SummaryPeriod>) : {};
  return {
    ...rest,
    activeLast7Days: activeLast7Days ?? activeLast_7Days ?? null,
    period: periodOf(applied.from, applied.to),
  };
}

/**
 * Reads the counters of a cohort for its summary tab. Every block of the tab owns its request, so
 * one failure leaves the others usable, and each block explains its own failure.
 *
 * Queries are `httpResource`s that send nothing while the cohort id is `undefined`. They must be
 * created in an injection context.
 */
@Injectable({ providedIn: 'root' })
export class CohortDashboardService {
  private readonly http = inject(HttpGenericService);

  /**
   * Enrollments, invitations, groups, team and attendance totals of one cohort (Courses). Courses
   * answers ADMIN, GESTOR and the PROFESSOR with a write assignment; anyone else gets a 403.
   *
   * With a period only the attendance counts the classes of those days; the rest stays the current
   * totals. Courses answers 400 to a half or inverted period, so only a valid one may be given.
   *
   * @param cohortId id of the cohort, or `undefined` while it is not ready to be read.
   * @param period days to count the attendance in, both inclusive; `undefined` for the cumulative.
   */
  summaryResource(
    cohortId: () => string | undefined,
    period: () => SummaryPeriod | undefined = () => undefined,
  ): HttpResourceRef<CohortSummary | undefined> {
    return this.http.resource<CohortSummary>(
      () => {
        const id = cohortId();
        return id ? quietRead(cohortSummaryEndpoint(id), periodParams(period())) : undefined;
      },
      { parse: parseSummary },
    );
  }

  /**
   * Progress, XP and activity of one cohort (Roadmap). Roadmap answers ADMIN, GESTOR and the
   * PROFESSOR who owns the cohort; anyone else gets a 403, and a 503 when Courses cannot confirm
   * the ownership.
   *
   * With a period the XP and the completed nodes count only what happened in it, in the zone of
   * the students; the active students and the average progress stay the current picture. Roadmap
   * answers 400 `timeline.range-invalid` to a period without a start, inverted or over 53 weeks, so
   * only a valid one may be given.
   *
   * @param cohortId id of the cohort, or `undefined` while it is not ready to be read.
   * @param period days the XP is counted in, both inclusive; `undefined` for the cumulative.
   */
  progressResource(
    cohortId: () => string | undefined,
    period: () => SummaryPeriod | undefined = () => undefined,
  ): HttpResourceRef<RoadmapCohortProgress | undefined> {
    return this.http.resource<RoadmapCohortProgress>(
      () => {
        const id = cohortId();
        return id ? quietRead(cohortProgressEndpoint(id), periodParams(period())) : undefined;
      },
      { parse: parseProgress },
    );
  }

  /**
   * XP generated per ISO week by the cohort (Roadmap). The range is sent in full: Roadmap's own
   * default goes back twelve weeks from today, which touches thirteen ISO weeks.
   *
   * @param cohortId id of the cohort, or `undefined` while it is not ready to be read.
   * @param range first and last day to ask, both inclusive.
   */
  xpTimelineResource(
    cohortId: () => string | undefined,
    range: () => XpWeekRange,
  ): HttpResourceRef<RoadmapXpTimeline | undefined> {
    return this.http.resource<RoadmapXpTimeline>(
      () => {
        const id = cohortId();
        if (!id) {
          return undefined;
        }
        const { from, to } = range();
        return quietRead(cohortXpTimelineEndpoint(id), { granularity: 'week', from, to });
      },
      { parse: unwrap<RoadmapXpTimeline> },
    );
  }

  /**
   * Posts, unanswered questions, validated answers, open reports, active participants and the
   * median time to a first answer of one cohort (Community). Community answers ADMIN, GESTOR and
   * the PROFESSOR or PROFESSOR_READ_ONLY of the cohort; anyone else gets a 403. It answers 404
   * while the community of the cohort is not provisioned (the cohort was not activated yet).
   *
   * @param cohortId id of the cohort, or `undefined` while it is not ready to be read.
   */
  communityStatsResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<CohortCommunityStats | undefined> {
    return this.http.resource<CohortCommunityStats>(
      () => {
        const id = cohortId();
        return id ? quietRead(cohortCommunityStatsEndpoint(id)) : undefined;
      },
      { parse: parseCohortCommunityStats },
    );
  }

  /**
   * Risk levels, approval rate and student risk metrics of one cohort (Backoffice).
   *
   * @param cohortId id of the cohort, or `undefined` while it is not ready to be read.
   */
  riskResource(cohortId: () => string | undefined): HttpResourceRef<CohortRiskSummary | undefined> {
    return this.http.resource<CohortRiskSummary>(() => {
      const id = cohortId();
      return id ? quietRead(cohortRiskEndpoint(id)) : undefined;
    });
  }

  /**
   * CSAT / NPS satisfaction metrics and rating distribution of one cohort (Backoffice).
   *
   * @param cohortId id of the cohort, or `undefined` while it is not ready to be read.
   */
  surveyKpiResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<CohortSurveyKpi | undefined> {
    return this.http.resource<CohortSurveyKpi>(() => {
      const id = cohortId();
      return id ? quietRead(cohortSurveyKpiEndpoint(id)) : undefined;
    });
  }

  /**
   * One page of the free-text comments of the survey of one cohort (Courses,
   * `course.surveys.read`). Courses answers ADMIN for any cohort and the staff of the cohort
   * otherwise (403 to a student or an outsider), 404 while the cohort has no active survey, and an
   * empty page while the survey is open or has fewer answers than PAR-18. Without `questionId` it
   * reads the first text question. The answer names no cohort and carries no total.
   *
   * @param query cohort and page to read, or `undefined` while nothing may be read.
   */
  surveyCommentsResource(
    query: () => SurveyCommentsQuery | undefined,
  ): HttpResourceRef<CohortSurveyCommentsPage | undefined> {
    return this.http.resource<CohortSurveyCommentsPage>(
      () => {
        const current = query();
        return current
          ? quietRead(cohortSurveyCommentsEndpoint(current.cohortId), {
              page: String(current.page),
              size: String(SURVEY_COMMENTS_PAGE_SIZE),
            })
          : undefined;
      },
      { parse: parseCohortSurveyComments },
    );
  }
}
