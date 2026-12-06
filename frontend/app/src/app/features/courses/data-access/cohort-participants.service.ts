import { HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Observable, of, switchMap, throwError } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { readAllPages } from '../../accounting/data-access/read-all-pages';

import {
  AssignParticipantGroupRequest,
  ChangeParticipantRoleRequest,
  COHORT_PARTICIPANT_GROUP_ENDPOINT,
  COHORT_PARTICIPANT_ROLE_ENDPOINT,
  COHORT_PARTICIPANTS_ENDPOINT,
  COHORT_PROFESSOR_ENDPOINT,
  CohortParticipant,
  CohortParticipantPageResponse,
  CohortParticipantsQuery,
  cohortParticipantsParams,
  UpdateCohortProfessorStatusRequest,
} from './cohort-participant.models';

/** The largest page the participants endpoint serves; the whole roster is read in pages of it. */
const ALL_PARTICIPANTS_PAGE_SIZE = 100;

/** Pages of the export requested at once: the read has no page cap, so it must not fire them all. */
const EXPORT_PAGE_CONCURRENCY = 4;

/**
 * The export read fewer rows than Courses counted: the list changed while it was read (a row
 * shifted past the last page) and a file saved now would be silently incomplete.
 */
export class IncompleteParticipantsReadError extends Error {
  constructor(
    readonly read: number,
    readonly expected: number,
  ) {
    super(`Read ${read} of ${expected} cohort participants`);
    this.name = 'IncompleteParticipantsReadError';
  }
}

/**
 * Reactive data-access service for managing and querying cohort participants.
 * Combines Angular 22's native `httpResource` for declarative queries with
 * Observable mutations for role and group assignments.
 */
@Injectable({ providedIn: 'root' })
export class CohortParticipantsService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Declarative query resource to fetch the unified participants of a cohort.
   * Dynamically tracks signal reads for cohort ID, search term, role filter, page, and size.
   * `quiet` skips the global toast for a screen that shows the load error itself.
   */
  getCohortParticipantsResource(
    cohortId: () => string | null | undefined,
    search: () => string = () => '',
    role: () => string = () => '',
    page: () => number = () => 0,
    size: () => number = () => 100,
    options: { quiet?: boolean } = {},
  ): HttpResourceRef<CohortParticipantPageResponse | undefined> {
    return this.httpService.resource<CohortParticipantPageResponse>(() => {
      const id = cohortId();
      if (!id) {
        return '';
      }

      const params = new URLSearchParams();
      params.set('page', page().toString());
      params.set('size', size().toString());

      const roleFilter = role().trim();
      if (roleFilter) {
        params.set('role', roleFilter);
      }

      const query = search().trim();
      if (query) {
        params.set('search', query);
      }

      const endpoint = COHORT_PARTICIPANTS_ENDPOINT.replace('{cohortId}', encodeURIComponent(id));
      return {
        url: `${endpoint}?${params.toString()}`,
        ...(options.quiet ? { context: skipErrorToast() } : {}),
      };
    });
  }

  /**
   * One page of the participants list, with the search, filters and order applied by Courses
   * before counting: the totals of the answer describe the filtered set. Skips the global toast:
   * the screen shows the load error itself.
   *
   * `refresh` is read with the query: every change of it reads the page again, so a signal bumped
   * elsewhere (the professors assigned from the cohort layout) refreshes the list.
   *
   * @param query filters and order; `undefined` keeps the resource idle.
   * @param page zero-based page to read.
   * @param size rows per page.
   * @param refresh signal whose changes read the page again.
   */
  getCohortParticipantsPageResource(
    query: () => CohortParticipantsQuery | undefined,
    page: () => number,
    size: () => number,
    refresh: () => unknown = () => undefined,
  ): HttpResourceRef<CohortParticipantPageResponse | undefined> {
    return this.httpService.resource<CohortParticipantPageResponse>(() => {
      const current = query();
      refresh();
      if (!current?.cohortId) {
        return undefined;
      }
      const endpoint = COHORT_PARTICIPANTS_ENDPOINT.replace(
        '{cohortId}',
        encodeURIComponent(current.cohortId),
      );
      const params = cohortParticipantsParams(current, page(), size());
      return { url: `${endpoint}?${params.toString()}`, context: skipErrorToast() };
    });
  }

  /**
   * Every participant matching the query, in its order, read page by page (100 per request).
   * Meant for a one-off action over the whole filtered list, such as the export. Reads every page
   * Courses reports, with no page cap, a few at a time. Skips the global toast: the caller tells
   * the failure.
   *
   * Fails with {@link IncompleteParticipantsReadError} when fewer rows arrive than Courses counted,
   * so a cut list is never handed over as the whole one.
   *
   * @param query filters and order of the list.
   */
  readCohortParticipants(query: CohortParticipantsQuery): Observable<CohortParticipant[]> {
    const endpoint = COHORT_PARTICIPANTS_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(query.cohortId),
    );
    return readAllPages(
      page =>
        this.httpService.get<CohortParticipantPageResponse>(
          `${endpoint}?${cohortParticipantsParams(query, page, ALL_PARTICIPANTS_PAGE_SIZE).toString()}`,
          { context: skipErrorToast() },
        ),
      participant => participant.id,
      first => first.totalPages,
      (first, content) => ({ ...first, content }),
      Number.POSITIVE_INFINITY,
      EXPORT_PAGE_CONCURRENCY,
    ).pipe(
      switchMap(answer => {
        const content = answer.content ?? [];
        const expected = answer.totalElements;
        if (typeof expected === 'number' && content.length < expected) {
          return throwError(() => new IncompleteParticipantsReadError(content.length, expected));
        }
        return of(content);
      }),
    );
  }

  /**
   * Every participant of a cohort, read page by page (100 per request, up to
   * `MAX_PAGES_PER_READ` pages). The participants screen filters by group and status, sorts and
   * exports on the client, so it needs the whole roster: reading only the first page left
   * everyone past the 100th out of the list, the export and the withdrawals.
   * The answer is one page envelope whose `content` holds every page, with the totals untouched.
   * Skips the global toast: the screen shows the load error itself.
   *
   * `refresh` is read with the cohort: every change of it reads the roster again, so a signal
   * bumped elsewhere (the professors assigned from the cohort layout) refreshes the list.
   */
  getAllCohortParticipantsResource(
    cohortId: () => string | null | undefined,
    refresh: () => unknown = () => undefined,
  ): ResourceRef<CohortParticipantPageResponse | undefined> {
    return rxResource({
      // No cohort yet (null or empty): nothing is asked. A new object per read, so a change of
      // `refresh` alone asks again even though the id is the same string.
      params: () => {
        const id = cohortId()?.trim() ?? '';
        return id ? { id, refresh: refresh() } : undefined;
      },
      stream: ({ params: { id } }) => {
        const endpoint = COHORT_PARTICIPANTS_ENDPOINT.replace('{cohortId}', encodeURIComponent(id));
        return readAllPages(
          page =>
            this.httpService.get<CohortParticipantPageResponse>(
              `${endpoint}?page=${page}&size=${ALL_PARTICIPANTS_PAGE_SIZE}`,
              { context: skipErrorToast() },
            ),
          participant => participant.id,
          first => first.totalPages,
          (first, content) => ({ ...first, content }),
        );
      },
    });
  }

  /**
   * Updates a participant's role within the cohort.
   * Calls `PATCH /course/course-cohorts/{cohortId}/participants/{participantId}/role`.
   */
  changeParticipantRole(
    cohortId: string,
    participantId: string,
    payload: ChangeParticipantRoleRequest,
  ): Observable<CohortParticipant> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    if (!participantId) {
      return throwError(() => new Error('Falta el identificador del participante.'));
    }

    const endpoint = COHORT_PARTICIPANT_ROLE_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(cohortId),
    ).replace('{participantId}', encodeURIComponent(participantId));

    // A one-off action: the page toasts the failure. The request skips the global toast, which stays silent on validation and access errors.
    return this.httpService.patch<CohortParticipant>(endpoint, payload, {
      context: skipErrorToast(),
    });
  }

  /**
   * Withdraws or reactivates a teaching-staff assignment (professor, read-only professor or
   * manager). Calls `PATCH /course/course-cohorts/{cohortId}/professors/{professorId}`, where
   * `professorId` is the participant `id` of that assignment.
   *
   * The screen shows the failure itself: the withdrawal modal next to the reason, a reactivation
   * in a toast of the page. The request skips the global toast, which stays silent on validation and access errors.
   */
  updateProfessorStatus(
    cohortId: string,
    professorId: string,
    payload: UpdateCohortProfessorStatusRequest,
  ): Observable<CohortParticipant> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    if (!professorId) {
      return throwError(() => new Error('Falta el identificador del participante.'));
    }

    const endpoint = COHORT_PROFESSOR_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(cohortId),
    ).replace('{professorId}', encodeURIComponent(professorId));

    return this.httpService.patch<CohortParticipant>(endpoint, payload, {
      context: skipErrorToast(),
    });
  }

  /**
   * Assigns or clears a student's cohort group.
   * Calls `PUT /course/course-cohorts/{cohortId}/participants/{participantId}/group`.
   */
  assignParticipantGroup(
    cohortId: string,
    participantId: string,
    payload: AssignParticipantGroupRequest,
  ): Observable<CohortParticipant> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    if (!participantId) {
      return throwError(() => new Error('Falta el identificador del participante.'));
    }

    const endpoint = COHORT_PARTICIPANT_GROUP_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(cohortId),
    ).replace('{participantId}', encodeURIComponent(participantId));

    return this.httpService.put<CohortParticipant>(endpoint, payload);
  }
}
