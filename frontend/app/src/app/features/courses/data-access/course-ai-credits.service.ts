import { HttpContext, type HttpResourceRef } from '@angular/common/http';
import { Injectable, inject, untracked, type Signal } from '@angular/core';

import { map } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import type {
  StudentCreditHistory,
  StudentCreditMovement,
  StudentCreditSummary,
} from '../../../shared/ai-credits/data-access/ai-credit.models';
import type {
  CoursePool,
  CourseCreditScope,
  CourseCreditQuery,
  CourseCreditStudentQuery,
  CourseCreditRosterQuery,
  CourseCreditHistoryQuery,
  MyCreditHistoryQuery,
  ProfessorCreditSummary,
  ProfessorCreditStudent,
  ProfessorCreditStudentPage,
  ProfessorCreditRosterPage,
  ProfessorCreditHistory,
  ProfessorCreditMovement,
} from './course-ai-credit.models';

import {
  createCreditHistory,
  type CreditHistoryRead,
  type CreditHistoryRequest,
} from './course-credit-history';

/** Maximum page size of the legacy /students endpoint. */
const STUDENTS_PAGE_LIMIT = '100';

/** The query of the movement history of the signed-in student: the course and an optional range. */
export type MyCreditMovementHistoryQuery = Omit<MyCreditHistoryQuery, 'cursor' | 'view'>;

/**
 * Read-only credit endpoints: the pool and the four professor projections of a cohort, and the
 * student's own balance and history. Never calls ADMIN or budget mutation APIs.
 */
@Injectable({ providedIn: 'root' })
export class CourseAiCreditsService {
  private readonly http = inject(HttpGenericService);

  poolResource(
    query: () => CourseCreditScope | undefined,
  ): HttpResourceRef<CoursePool | undefined> {
    return this.http.resource<CoursePool>(() => {
      const q = query();
      return q?.subjectId && q.cohortId
        ? {
            url: '/llm/courses/' + encodeURIComponent(q.cohortId) + '/ai-budget/credits',
            context: this.quiet(),
          }
        : undefined;
    });
  }
  /**
   * The signed-in student's own credits in a course (`GET /me/ai-consumption`). The identity comes
   * from the session, so no student id is sent, and the answer has no USD.
   */
  myCreditsResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<StudentCreditSummary | undefined> {
    return this.http.resource<StudentCreditSummary>(() => {
      const id = cohortId();
      return id
        ? {
            url: '/llm/me/ai-consumption',
            params: { course_cohort_id: id },
            context: this.quiet(),
          }
        : undefined;
    });
  }
  /**
   * One page of the signed-in student's own history (`GET /me/ai-consumption/history`): postings or
   * reservation states, by opaque cursor. Like the summary, it carries no student id and no USD.
   */
  myHistoryResource(
    query: () => MyCreditHistoryQuery | undefined,
  ): HttpResourceRef<StudentCreditHistory | undefined> {
    return this.http.resource<StudentCreditHistory>(() => {
      const q = query();
      return q
        ? {
            url: '/llm/me/ai-consumption/history',
            params: {
              course_cohort_id: q.cohortId,
              view: q.view,
              limit: '20',
              ...(q.from ? { from: q.from } : {}),
              ...(q.to ? { to: q.to } : {}),
              ...(q.cursor !== undefined ? { cursor: q.cursor } : {}),
            },
            context: this.quiet(),
          }
        : undefined;
    });
  }
  /** The signed-in student's movement history, by opaque cursor. */
  myMovementsResource(
    query: () => MyCreditMovementHistoryQuery | undefined,
    size: Signal<number>,
  ): CreditHistoryRead<StudentCreditMovement> {
    return this.movementHistory<StudentCreditMovement, StudentCreditHistory>(size, () => {
      const q = query();
      return (
        q && {
          cohortId: q.cohortId,
          url: '/llm/me/ai-consumption/history',
          params: {
            course_cohort_id: q.cohortId,
            view: 'MOVEMENTS',
            ...(q.from ? { from: q.from } : {}),
            ...(q.to ? { to: q.to } : {}),
          },
        }
      );
    });
  }

  /** The movement history of one student, as seen by the teaching team. */
  studentMovementsResource(
    query: () => CourseCreditStudentQuery | undefined,
    size: Signal<number>,
  ): CreditHistoryRead<ProfessorCreditMovement> {
    return this.movementHistory<ProfessorCreditMovement, ProfessorCreditHistory>(size, () => {
      const q = query();
      return (
        q && {
          cohortId: q.cohortId,
          url: this.base(q.cohortId) + '/history',
          params: { ...this.dates(q), view: 'MOVEMENTS', student_id: q.studentId },
        }
      );
    });
  }

  summaryResource(
    query: () => CourseCreditQuery | undefined,
  ): HttpResourceRef<ProfessorCreditSummary | undefined> {
    return this.readResource(query, '', q => ({ ...this.dates(q), granularity: q.granularity }));
  }
  rosterResource(
    query: () => CourseCreditRosterQuery | undefined,
  ): HttpResourceRef<ProfessorCreditRosterPage | undefined> {
    return this.readResource(query, '/roster', q => ({
      ...this.dates(q),
      page: String(q.page),
      size: String(q.size),
      ...(q.search ? { q: q.search } : {}),
      sort: `${q.sort.key},${q.sort.direction}`,
    }));
  }

  studentsResource(
    query: () =>
      | (CourseCreditQuery & { cursor?: string; seenCursors?: readonly (string | undefined)[] })
      | undefined,
  ): HttpResourceRef<ProfessorCreditStudentPage | undefined> {
    return this.readResource<NonNullable<ReturnType<typeof query>>, ProfessorCreditStudentPage>(
      query,
      '/students',
      q => ({
        ...this.dates(q),
        granularity: q.granularity,
        limit: STUDENTS_PAGE_LIMIT,
        ...(q.cursor !== undefined ? { cursor: q.cursor } : {}),
      }),
      page => {
        const current = untracked(query);
        if (
          page.nextCursor !== null &&
          (page.nextCursor === current?.cursor || current?.seenCursors?.includes(page.nextCursor))
        )
          throw new Error('Repeated student credit cursor');
        return page;
      },
    );
  }
  studentResource(
    query: () => CourseCreditStudentQuery | undefined,
  ): HttpResourceRef<ProfessorCreditStudent | undefined> {
    return this.http.resource<ProfessorCreditStudent>(() => {
      const q = query();
      return q?.subjectId && q.cohortId && q.studentId
        ? {
            url: `${this.base(q.cohortId)}/students/${encodeURIComponent(q.studentId)}`,
            params: { ...this.dates(q), granularity: q.granularity },
            context: this.quiet(),
          }
        : undefined;
    });
  }
  historyResource(
    query: () => (CourseCreditHistoryQuery & { cursor?: string }) | undefined,
  ): HttpResourceRef<ProfessorCreditHistory | undefined> {
    return this.readResource(query, '/history', q => ({
      ...this.dates(q),
      view: q.view,
      limit: '20',
      ...(q.studentId ? { student_id: q.studentId } : {}),
      ...(q.cursor !== undefined ? { cursor: q.cursor } : {}),
    }));
  }
  private readResource<Q extends CourseCreditScope, T>(
    query: () => Q | undefined,
    suffix: string,
    params: (q: Q) => Record<string, string>,
    validate?: (value: T) => T,
  ): HttpResourceRef<T | undefined> {
    return this.http.resource<T>(
      () => {
        const q = query();
        return q?.subjectId && q.cohortId
          ? { url: this.base(q.cohortId) + suffix, params: params(q), context: this.quiet() }
          : undefined;
      },
      validate ? { parse: value => validate(value as T) } : undefined,
    );
  }
  private movementHistory<
    T extends { id: string },
    H extends { courseCohortId: string; items: readonly T[]; nextCursor: string | null },
  >(size: Signal<number>, request: () => CreditHistoryRequest | undefined): CreditHistoryRead<T> {
    return createCreditHistory(request, size, (query, limit, cursor) =>
      this.http
        .get<H>(query.url, {
          params: {
            ...query.params,
            limit: String(limit),
            ...(cursor === undefined ? {} : { cursor }),
          },
          context: this.quiet(),
        })
        .pipe(
          map(page => {
            if (page.courseCohortId !== query.cohortId)
              throw new Error('Unexpected cohort in credit history');
            return page;
          }),
        ),
    );
  }

  private dates(q: CourseCreditScope): Record<string, string> {
    return { ...(q.from ? { from: q.from } : {}), ...(q.to ? { to: q.to } : {}) };
  }
  private base(cohortId: string): string {
    return `/llm/courses/${encodeURIComponent(cohortId)}/ai-consumption/credits`;
  }
  private quiet(): HttpContext {
    return new HttpContext().set(SKIP_ERROR_TOAST, true);
  }
}
