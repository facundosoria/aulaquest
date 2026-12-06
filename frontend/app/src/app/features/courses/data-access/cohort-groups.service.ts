import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, Signal, effect, inject, signal } from '@angular/core';

import { EMPTY, Observable, expand, map, reduce } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/http/http-context-tokens';

import {
  AssignParticipantGroupRequest,
  CohortGroup,
  CohortParticipant,
  CohortParticipantPageResponse,
  CreateCohortGroupRequest,
  UpdateCohortGroupRequest,
} from './cohort-groups.models';

/** Participants requested per page; the groups page hands it to the pager. */
export const PARTICIPANTS_PAGE_SIZE = 100;

/** Skips the global toast. A new context per request, because the interceptor writes to it. */
function quietContext(quiet = true): { context?: HttpContext } {
  return quiet ? { context: skipErrorToast() } : {};
}

/** Every student of a cohort, read page by page until the last one. */
export interface CohortStudentsRead {
  /** Students read so far; the whole roster once loading is false and error is null. */
  students: Signal<CohortParticipant[]>;
  loading: Signal<boolean>;
  /** The failure of any page, or null: a partial roster is never shown as complete. */
  error: Signal<unknown>;
}

/**
 * Data-access boundary for group administration inside a course cohort. The mutations are shown
 * by the screen that sent it (a modal, the summary of a bulk change or a toast of the page), so
 * they skip the global toast. The reads are shared with other features: a caller passes `quiet`
 * only when it shows or absorbs the failure itself.
 */
@Injectable({ providedIn: 'root' })
export class CohortGroupsService {
  private readonly httpService = inject(HttpGenericService);

  /** Lists the active groups of the selected cohort. */
  listGroups(
    cohortId: () => string | undefined,
    options: { quiet?: boolean } = {},
  ): HttpResourceRef<CohortGroup[] | undefined> {
    return this.httpService.resource<CohortGroup[]>(() => {
      const id = cohortId();
      return id
        ? {
            url: `/course/course-cohorts/${encodeURIComponent(id)}/groups`,
            ...quietContext(options.quiet === true),
          }
        : undefined;
    });
  }

  /** Lists one role of the cohort. Professors and students both come from this endpoint. */
  listByRole(
    cohortId: () => string | undefined,
    role: () => 'STUDENT' | 'PROFESSOR',
    search: () => string,
  ): HttpResourceRef<CohortParticipantPageResponse | undefined> {
    return this.httpService.resource<CohortParticipantPageResponse>(() => {
      const id = cohortId();
      if (!id) return undefined;

      const params = new URLSearchParams({
        role: role(),
        page: '0',
        size: PARTICIPANTS_PAGE_SIZE.toString(),
      });
      const query = search().trim();
      if (query) params.set('search', query);

      return `/course/course-cohorts/${encodeURIComponent(id)}/participants?${params.toString()}`;
    });
  }

  /** Lists students and their complete group memberships for the current page. */
  listStudents(
    cohortId: () => string | undefined,
    page: () => number,
    search: () => string,
    options: { quiet?: boolean; size?: () => number } = {},
  ): HttpResourceRef<CohortParticipantPageResponse | undefined> {
    return this.httpService.resource<CohortParticipantPageResponse>(() => {
      const id = cohortId();
      if (!id) return undefined;

      const size = options.size ? options.size() : PARTICIPANTS_PAGE_SIZE;
      const params = new URLSearchParams({
        role: 'STUDENT',
        page: page().toString(),
        size: size.toString(),
      });
      const query = search().trim();
      if (query) params.set('search', query);

      return {
        url: `/course/course-cohorts/${encodeURIComponent(id)}/participants?${params.toString()}`,
        ...quietContext(options.quiet === true),
      };
    });
  }

  /**
   * Reads every student of the cohort, following the pages until the last one, and re-reads when
   * the cohort changes. It registers an effect: call it from an injection context (a field
   * initializer). Use it when the whole roster matters (picking by group, naming a saved pick).
   */
  listAllStudents(
    cohortId: () => string | undefined,
    options: { quiet?: boolean } = {},
  ): CohortStudentsRead {
    const students = signal<CohortParticipant[]>([]);
    const loading = signal(false);
    const error = signal<unknown>(null);
    const quiet = options.quiet === true;

    effect(onCleanup => {
      const id = cohortId();
      students.set([]);
      error.set(null);
      if (!id) {
        loading.set(false);
        return;
      }
      loading.set(true);
      const subscription = this.fetchStudentsPage(id, 0, quiet)
        .pipe(
          expand(response =>
            response.page + 1 < (response.totalPages ?? 1)
              ? this.fetchStudentsPage(id, response.page + 1, quiet)
              : EMPTY,
          ),
          map(response => response.content ?? []),
          reduce((all, content) => [...all, ...content], [] as CohortParticipant[]),
        )
        .subscribe({
          next: all => {
            students.set(all);
            loading.set(false);
          },
          error: (failure: unknown) => {
            error.set(failure);
            loading.set(false);
          },
        });
      onCleanup(() => subscription.unsubscribe());
    });

    return { students, loading, error };
  }

  private fetchStudentsPage(
    cohortId: string,
    page: number,
    quiet: boolean,
  ): Observable<CohortParticipantPageResponse & { page: number }> {
    const params = new URLSearchParams({
      role: 'STUDENT',
      page: page.toString(),
      size: PARTICIPANTS_PAGE_SIZE.toString(),
    });
    return this.httpService
      .get<CohortParticipantPageResponse>(
        `/course/course-cohorts/${encodeURIComponent(cohortId)}/participants?${params.toString()}`,
        quietContext(quiet),
      )
      .pipe(map(response => ({ ...response, page })));
  }

  createGroup(cohortId: string, request: CreateCohortGroupRequest): Observable<CohortGroup> {
    return this.httpService.post<CohortGroup, CreateCohortGroupRequest>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/groups`,
      request,
      quietContext(),
    );
  }

  updateGroup(
    cohortId: string,
    groupId: string,
    request: UpdateCohortGroupRequest,
  ): Observable<CohortGroup> {
    return this.httpService.put<CohortGroup, UpdateCohortGroupRequest>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/groups/${encodeURIComponent(groupId)}`,
      request,
      quietContext(),
    );
  }

  deleteGroup(cohortId: string, groupId: string): Observable<void> {
    return this.httpService.delete<void>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/groups/${encodeURIComponent(groupId)}`,
      quietContext(),
    );
  }

  addStudentToGroup(
    cohortId: string,
    participantId: string,
    cohortGroupId: string,
  ): Observable<CohortParticipant> {
    const request: AssignParticipantGroupRequest = { cohortGroupId };
    return this.httpService.put<CohortParticipant, AssignParticipantGroupRequest>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/participants/${encodeURIComponent(participantId)}/group`,
      request,
      quietContext(),
    );
  }

  moveStudentToGroup(
    cohortId: string,
    participantId: string,
    cohortGroupId: string,
  ): Observable<CohortParticipant> {
    const request: AssignParticipantGroupRequest = { cohortGroupId };
    return this.httpService.patch<CohortParticipant, AssignParticipantGroupRequest>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/participants/${encodeURIComponent(participantId)}/group`,
      request,
      quietContext(),
    );
  }

  removeStudentFromGroup(
    cohortId: string,
    participantId: string,
    cohortGroupId: string,
  ): Observable<CohortParticipant> {
    return this.httpService.delete<CohortParticipant>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/participants/${encodeURIComponent(participantId)}/groups/${encodeURIComponent(cohortGroupId)}`,
      quietContext(),
    );
  }
}
