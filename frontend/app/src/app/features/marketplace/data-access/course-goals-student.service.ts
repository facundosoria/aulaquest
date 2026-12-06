import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpResourceRef } from '@angular/common/http';

import { Observable, timeout } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { GoalPageResponse } from './course-goals-manage.models';
import {
  GoalContributionRequest,
  GoalContributionResponse,
  GoalContributorsSummary,
  GoalStudentView,
  GoalStatus,
  GoalBenefitType,
  GoalContributionMode,
} from './course-goals-student.models';

/** Zero-based page requested by the student list. */
export interface StudentGoalsPageQuery {
  page: number;
  size: number;
  statuses?: readonly GoalStatus[];
  benefitType?: GoalBenefitType;
  contributionModes?: readonly GoalContributionMode[];
  search?: string;
  sort?: 'CLOSES_AT' | 'PROGRESS' | 'NAME';
}

/**
 * Longest wait for tpi-market to accept a contribution (`202`). A timed out request may still
 * have been processed: the retry must reuse the same idempotency key.
 */
export const CONTRIBUTION_REQUEST_TIMEOUT_MS = 30_000;

/**
 * Student queries and commands for the collective goals of a course (US-9478, US-9481).
 * Never calls the contributors endpoint: students do not see who contributed nor how much (D16).
 */
@Injectable({ providedIn: 'root' })
export class CourseGoalsStudentService {
  private readonly httpService = inject(HttpGenericService);

  private goalsBasePath(courseId: string): string {
    return `/api/market/courses/${courseId}/goals`;
  }

  /**
   * Reactive query for the goals of a course, newest first. The backend leaves out drafts
   * for students.
   * @param courseId the course-cohort id; no request while it is undefined
   * @param query reactive page and size; changing either cancels the previous request
   * @returns one server page with the totals needed to navigate beyond it
   */
  list(
    courseId: () => string | undefined,
    query: () => StudentGoalsPageQuery = () => ({ page: 0, size: 20 }),
  ): HttpResourceRef<GoalPageResponse | undefined> {
    return this.httpService.resource<GoalPageResponse>(() => {
      const id = courseId();
      if (!id) return undefined;
      const current = query();
      return {
        url: this.goalsBasePath(id),
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        params: {
          page: String(current.page),
          size: String(current.size),
          ...(current.statuses?.length ? { statuses: current.statuses.join(',') } : {}),
          ...(current.benefitType ? { benefit_type: current.benefitType } : {}),
          ...(current.contributionModes?.length
            ? { contribution_mode: current.contributionModes.join(',') }
            : {}),
          ...(current.search?.trim() ? { q: current.search.trim() } : {}),
          ...(current.sort ? { sort: current.sort } : {}),
        },
      };
    });
  }

  /**
   * Reactive query for one goal as the calling student sees it, with their own contribution.
   * Quiet on failure: the goal page shows its own "not found" or "could not load" callout, and
   * the contribution tracker polls it in the background.
   * @param courseId the course-cohort id
   * @param goalId the goal id
   * @returns the student view of the goal
   */
  get(
    courseId: () => string | undefined,
    goalId: () => number | string | undefined,
  ): HttpResourceRef<GoalStudentView | undefined> {
    return this.httpService.resource<GoalStudentView>(() => {
      const id = courseId();
      const gid = goalId();
      return id && gid
        ? {
            url: `${this.goalsBasePath(id)}/${gid}`,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * Reactive query for who contributed to a goal and how much (DEC-048). It asks again whenever
   * `version` changes, so the list follows the goal's own figures after a contribution.
   * @param courseId the course-cohort id
   * @param goalId the goal id
   * @param version anything that changes when the contributors may have changed
   * @returns the contributors, oldest first, with the student's own row marked
   */
  contributorsSummary(
    courseId: () => string | undefined,
    goalId: () => number | string | undefined,
    version: () => unknown = () => 0,
  ): HttpResourceRef<GoalContributorsSummary | undefined> {
    return this.httpService.resource<GoalContributorsSummary>(() => {
      const id = courseId();
      const gid = goalId();
      version();
      return id && gid !== undefined && gid !== ''
        ? {
            url: `${this.goalsBasePath(id)}/${gid}/contributors/summary`,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * Contributes to an open goal (US-9473). Accounting confirms the hold later, so the `202`
   * carries a contribution still in flight. Fails with an RxJS `TimeoutError` after
   * {@link CONTRIBUTION_REQUEST_TIMEOUT_MS}; a retry must reuse the same idempotency key. Quiet
   * on failure: the contribution status explains the refusal next to the form.
   * @param courseId the course-cohort id
   * @param goalId the goal id
   * @param request the amount and the idempotency key of this attempt
   * @returns the accepted contribution with its real amount
   */
  contribute(
    courseId: string,
    goalId: number,
    request: GoalContributionRequest,
  ): Observable<GoalContributionResponse> {
    return this.httpService
      .post<GoalContributionResponse, GoalContributionRequest>(
        `${this.goalsBasePath(courseId)}/${goalId}/contributions`,
        request,
        { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
      )
      .pipe(timeout(CONTRIBUTION_REQUEST_TIMEOUT_MS));
  }
}
