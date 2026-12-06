import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import {
  catchError,
  EMPTY,
  expand,
  forkJoin,
  map,
  Observable,
  of,
  reduce,
  startWith,
  switchMap,
  throwError,
} from 'rxjs';

import {
  HttpGenericService,
  MAX_DIRECTORY_PAGE_SIZE,
  SafeResource,
  errorStatus,
  fetchAllPages,
  safeResource,
} from '../../../core/http';
import { mapBlobProblem } from '../../../core/http/blob-problem';
import { I18nPort } from '../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';

import {
  CourseBasePageResponse,
  CourseBaseResponse,
  CreateCourseBaseRequest,
  InstitutionResponse,
} from './course-base.models';
import { CohortGitConfigResponse, CohortGitInstallationStartResponse } from './cohort-git.models';
import {
  CohortParticipant,
  CohortParticipantPageResponse,
  isParticipantInactive,
} from './cohort-participant.models';
import {
  CohortTeachingStaff,
  cohortTeachingTeam,
  participantToTutorEntry,
} from './cohort-tutors.util';
import { CourseCohortDetail } from './cohort-detail.models';
import { UpdateCohortConfigurationRequest } from './cohort-settings.models';
import {
  CohortParametersConfiguration,
  CohortParametersPatchRequest,
} from './cohort-parameters.models';
import {
  CloneCourseCohortRequest,
  CloneCourseCohortResponse,
  CloneCourseCohortResult,
  CohortStatus,
  CourseCohortItem,
  CourseCohortPageResponse,
  CourseCohortResponse,
  CreateCourseCohortRequest,
  MyCohortSummary,
  SetInvitationCodeRequest,
} from './course-cohort.models';
import {
  EnrollmentPageResponse,
  EnrollmentResponse,
  FinalAcademicStatusBatchRequest,
  FinalAcademicStatusBatchResponse,
  FinalAcademicStatusItem,
} from './enrollment.models';
import {
  CourseCohortProfessorItem,
  CourseCohortProfessorPageResponse,
  InviteProfessorRequest,
} from './professor-assignment.models';
import {
  COHORT_ROSTER_ENDPOINT,
  COHORT_ROSTER_EXPORT_ENDPOINT,
  CohortRosterPageResponse,
} from './roster.models';
import {
  InvitationRosterPageResponse,
  InvitationStatus,
  InvitationSummary,
  ResendInvitationsResponse,
  SendInvitationsResponse,
} from './cohort-invitations.models';

/**
 * Options for a request whose failure the screen shows next to the form: the auth interceptor
 * skips its generic toast. A new context per request, because the interceptor writes to it.
 */
function inlineErrorOptions(): { context: HttpContext } {
  return { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };
}

/** Page size used to read every enrollment of a cohort (the size other screens already use). */
const ENROLLMENT_PAGE_SIZE = 100;

/**
 * Options for a call shared with other features: only the screens that show the failure
 * themselves pass `quiet`, the rest keep the global toast.
 */
function quietOptions(quiet: boolean | undefined): { context?: HttpContext } {
  return quiet ? inlineErrorOptions() : {};
}

/**
 * Example data-access service for the Courses feature.
 *
 * This is intentionally a minimal scaffolding example. Replace the
 * placeholder endpoint and add real typed models once the actual API
 * contract for this feature is defined.
 */
interface ProfessorDirectoryRow {
  id: string;
  firstNames?: string;
  lastNames?: string;
  name?: string;
  email?: string;
  role?: string;
  accountStatus?: string;
}

@Injectable({ providedIn: 'root' })
export class CoursesService {
  private readonly httpService = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort, { optional: true });

  /** Retrieves the active Institution used to create Course Bases. */
  getInstitutionByName(
    name: string,
    options: { quiet?: boolean } = {},
  ): Observable<InstitutionResponse> {
    return this.httpService.get<InstitutionResponse>('/course/institution', {
      params: { name },
      ...(options.quiet ? inlineErrorOptions() : {}),
    });
  }

  /**
   * Retrieves the list of active Course Bases for a given institution.
   * Traverses all available pages concurrently (up to a safety cap of 50 pages / 5,000 course bases).
   */
  getCourseBasesByInstitution(
    institutionId: string,
    options: { quiet?: boolean } = {},
  ): Observable<CourseBaseResponse[]> {
    const pageSizeAll = 100;
    const maxPages = 50;
    const fetchPage = (page: number): Observable<CourseBasePageResponse> =>
      this.httpService.get<CourseBasePageResponse>(
        `/course/course-base/institution/${encodeURIComponent(institutionId)}`,
        {
          params: { page, size: pageSizeAll },
          ...(options.quiet ? inlineErrorOptions() : {}),
        },
      );

    return fetchPage(0).pipe(
      switchMap((first: CourseBasePageResponse): Observable<CourseBaseResponse[]> => {
        const total = first.totalPages ?? first.total_pages ?? 1;
        if (total <= 1) {
          return of(first.content ?? []);
        }
        const pagesToFetch = Math.min(total, maxPages);
        const rest = Array.from({ length: pagesToFetch - 1 }, (_, index) => fetchPage(index + 1));
        return forkJoin(rest).pipe(
          map((others: CourseBasePageResponse[]): CourseBaseResponse[] =>
            [first, ...others].flatMap(p => p.content ?? []),
          ),
        );
      }),
    );
  }

  /** Creates a Course Base in the courses microservice. */
  createCourseBase(payload: CreateCourseBaseRequest): Observable<CourseBaseResponse> {
    return this.httpService.post<CourseBaseResponse, CreateCourseBaseRequest>(
      '/course/course-base',
      payload,
      inlineErrorOptions(),
    );
  }

  /** Creates a Course Cohort in the courses microservice. */
  createCourseCohort(payload: CreateCourseCohortRequest): Observable<CourseCohortResponse> {
    const cleanPayload: CreateCourseCohortRequest = {
      courseBaseId: payload.courseBaseId,
      startDate: payload.startDate,
      endDate: payload.endDate,
      ...(payload.professorId ? { professorId: payload.professorId } : {}),
      ...(payload.professorIds && payload.professorIds.length > 0
        ? { professorIds: payload.professorIds }
        : {}),
      ...(payload.professors && payload.professors.length > 0
        ? { professors: payload.professors }
        : {}),
      ...(payload.organization ? { organization: payload.organization } : {}),
      ...(payload.settings ? { settings: payload.settings } : {}),
      ...(payload.aiEnabled !== undefined ? { aiEnabled: payload.aiEnabled } : {}),
    };
    return this.httpService.post<CourseCohortResponse, CreateCourseCohortRequest>(
      '/course/course-cohorts',
      cleanPayload,
      inlineErrorOptions(),
    );
  }

  /** Clones an existing Course Cohort in the courses microservice. */
  cloneCourseCohort(
    originCohortId: string,
    payload: CloneCourseCohortRequest,
  ): Observable<CloneCourseCohortResult> {
    return this.httpService
      .post<CloneCourseCohortResponse, CloneCourseCohortRequest>(
        `/course/course-cohorts/${originCohortId}/clone`,
        payload,
        inlineErrorOptions(),
      )
      .pipe(
        map(response => ({
          ...response.cohort,
          ...response,
        })),
      );
  }

  /** Regenerates the invitation code for an active or draft Course Cohort. */
  regenerateInvitationCode(cohortId: string): Observable<CourseCohortResponse> {
    return this.httpService.post<CourseCohortResponse, Record<string, never>>(
      `/course/course-cohorts/${cohortId}/invitation-code`,
      {},
    );
  }

  /**
   * Replaces the invitation code with a custom one chosen by the professor or manager.
   * The code modal explains the failure next to the field, so no global toast.
   */
  setInvitationCode(cohortId: string, invitationCode: string): Observable<CourseCohortResponse> {
    return this.httpService.put<CourseCohortResponse, SetInvitationCodeRequest>(
      `/course/course-cohorts/${cohortId}/invitation-code`,
      { invitationCode },
      inlineErrorOptions(),
    );
  }

  /**
   * Activates a draft Course Cohort after backend readiness validations succeed.
   * When `aiEnabled` is omitted the cohort keeps its current AI setting. The settings
   * page explains every failure inline (and re-reads the cohort when the Gateway timed
   * out, since the activation may have finished anyway), so no global toast.
   */
  activateCourseCohort(cohortId: string, aiEnabled?: boolean): Observable<CourseCohortResponse> {
    return this.httpService.patch<CourseCohortResponse>(
      `/course/course-cohorts/${cohortId}/activate`,
      aiEnabled === undefined ? {} : { aiEnabled },
      inlineErrorOptions(),
    );
  }

  /**
   * Archives an active Course Cohort. Rejected with 409 (reason in `code`) while
   * something academic is pending, including attempts still waiting for a grade
   * in the evaluator, or 502/503 when Motor de Desafíos or the evaluator cannot
   * confirm. The settings page explains every failure inline, so no global toast.
   */
  archiveCourseCohort(cohortId: string): Observable<CourseCohortResponse> {
    return this.httpService.post<CourseCohortResponse, Record<string, never>>(
      `/course/course-cohorts/${cohortId}/archive`,
      {},
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /** Logically deactivates a Course Cohort. */
  deactivateCourseCohort(cohortId: string): Observable<void> {
    return this.httpService.patch<void>(
      `/course/course-cohorts/${cohortId}/deactivate`,
      {},
      inlineErrorOptions(),
    );
  }

  /** Retrieves the safe Git configuration of a Course Cohort. */
  getCohortGitConfig(cohortId: string): Observable<CohortGitConfigResponse> {
    return this.httpService.get<CohortGitConfigResponse>(`/course/course-cohorts/${cohortId}/git`);
  }

  /**
   * Declarative query resource with the safe Git configuration of a cohort.
   * A 409 means "not linked yet" and is a valid initial state, so the request
   * skips the generic error toast and lets the screen explain it inline.
   */
  getCohortGitConfigResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<CohortGitConfigResponse | undefined> {
    return this.httpService.resource<CohortGitConfigResponse>(() => {
      const id = cohortId();
      if (!id) {
        return undefined;
      }
      return {
        url: `/course/course-cohorts/${encodeURIComponent(id)}/git`,
        ...inlineErrorOptions(),
      };
    });
  }

  /**
   * Starts the GitHub App installation flow for a cohort. The caller navigates
   * to the returned `redirectUrl` in the same tab; GitHub returns to the
   * backend callback, which redirects back to the cohort settings screen.
   */
  startCohortGithubInstallation(cohortId: string): Observable<CohortGitInstallationStartResponse> {
    return this.httpService.post<CohortGitInstallationStartResponse, Record<string, never>>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/git/installations/github/start`,
      {},
      inlineErrorOptions(),
    );
  }

  /**
   * Retrieves available professors for cohort assignment.
   * Queries GET /api/users on the User/Identity microservice via the API gateway.
   * The staff directory (`users.directory.read`) is enough; account administration is not needed.
   * Every caller shows the failure next to its form, so the global toast is skipped.
   */
  getProfessors(
    options: { quiet?: boolean } = {},
  ): Observable<{ id: string; name: string; email?: string; role?: string }[]> {
    // The directory answers `{ items, totalPages }` (max 100 per page): the modal slices and
    // searches the list in memory, so every page is read.
    const context = options.quiet !== false ? inlineErrorOptions() : undefined;
    return fetchAllPages<ProfessorDirectoryRow>(page =>
      this.httpService.get<{ items: ProfessorDirectoryRow[]; totalPages: number }>('/users', {
        ...context,
        params: { page, size: MAX_DIRECTORY_PAGE_SIZE },
      }),
    ).pipe(
      map(users =>
        users
          // users-service already lists ACTIVE accounts only; kept as a guard.
          .filter(u => u.accountStatus !== 'DEACTIVATED')
          .map(u => {
            const fullName = `${u.firstNames ?? ''} ${u.lastNames ?? ''}`.trim();
            const displayName =
              u.name ?? (fullName.length > 0 ? fullName : undefined) ?? u.email ?? 'Profesor';
            return {
              id: u.id,
              name: displayName,
              email: u.email,
              role: u.role,
            };
          }),
      ),
    );
  }

  /**
   * Professors the cohort form can offer. GET /api/users is the ADMIN/GESTOR directory, so a
   * professor is refused it by design (403) and can only assign themselves: that answer is an
   * empty list, not a failure. Any other error still reaches the caller, which must show it.
   */
  getAssignableProfessors(): Observable<
    { id: string; name: string; email?: string; role?: string }[]
  > {
    return this.getProfessors().pipe(
      catchError((error: unknown) =>
        errorStatus(error) === 403 ? of([]) : throwError(() => error),
      ),
    );
  }

  /**
   * Cohorts of the authenticated user, whatever their role: GET /course/course-cohorts/me
   * answers students too (their enrolled cohorts), not only professors and managers.
   * A student's cohorts come without `professorRole`, `settings` or `invitationCode`.
   * Returns the first page, up to `size` cohorts, optionally filtered by `status`.
   * `quiet` skips the global toast for a caller that shows the failure itself.
   */
  getMyCohorts(
    status?: CohortStatus,
    size = 100,
    options: { quiet?: boolean } = {},
  ): Observable<MyCohortSummary[]> {
    const params = new URLSearchParams({ page: '0', size: size.toString() });
    if (status) {
      params.set('status', status);
    }
    return this.httpService
      .get<CourseCohortPageResponse>(
        `/course/course-cohorts/me?${params.toString()}`,
        options.quiet ? inlineErrorOptions() : undefined,
      )
      .pipe(map(page => page.content ?? []));
  }

  /** Retrieves every page of the authenticated user's cohorts, without filtering by lifecycle. */
  getAllMyCohorts(options: { quiet?: boolean } = {}, size = 100): Observable<CourseCohortItem[]> {
    return this.getMyCohortPage(0, size, options.quiet).pipe(
      expand(page =>
        page.page + 1 < page.totalPages
          ? this.getMyCohortPage(page.page + 1, size, options.quiet)
          : EMPTY,
      ),
      reduce((cohorts, page) => [...cohorts, ...(page.content ?? [])], [] as CourseCohortItem[]),
    );
  }

  private getMyCohortPage(
    page: number,
    size: number,
    quiet?: boolean,
  ): Observable<CourseCohortPageResponse> {
    const params = new URLSearchParams({ page: page.toString(), size: size.toString() });
    return this.httpService.get<CourseCohortPageResponse>(
      `/course/course-cohorts/me?${params.toString()}`,
      quietOptions(quiet),
    );
  }

  /**
   * Declarative query resource to fetch the cohorts of the authenticated user
   * (any role, see {@link getMyCohorts}).
   * Dynamically tracks signal reads for status, page, size, and server-side search.
   * `quiet` skips the global toast for a screen that shows the load error itself.
   */
  getMyCohortsResource(
    statusSignal?: () => CohortStatus | 'ALL' | null | undefined,
    pageSignal?: () => number,
    sizeSignal?: () => number,
    searchOrOptions?: (() => string) | { quiet?: boolean },
    options: { quiet?: boolean } = {},
  ): HttpResourceRef<CourseCohortPageResponse | undefined> {
    const searchSignal = typeof searchOrOptions === 'function' ? searchOrOptions : undefined;
    const effectiveOptions =
      typeof searchOrOptions === 'object' && searchOrOptions !== null ? searchOrOptions : options;

    return this.httpService.resource<CourseCohortPageResponse>(() => {
      const status = statusSignal?.();
      const page = pageSignal?.() ?? 0;
      const size = sizeSignal?.() ?? 10;
      const params = new URLSearchParams();
      params.set('page', page.toString());
      params.set('size', size.toString());
      if (status && status !== 'ALL') {
        params.set('status', status);
      }
      const search = searchSignal?.().trim();
      if (search && search.length >= 3) params.set('search', search);
      return {
        url: `/course/course-cohorts/me?${params.toString()}`,
        ...quietOptions(effectiveOptions.quiet),
      };
    });
  }

  /**
   * Active cohorts of the authenticated user for the shell's course switcher. It loads only
   * while `enabled` answers true, and a failure stays silent: `value()` stays undefined instead of
   * throwing, so the rest of the shell keeps working without the courses.
   */
  getMyActiveCohortsResource(enabled: () => boolean): SafeResource<CourseCohortPageResponse> {
    return safeResource(
      this.httpService.resource<CourseCohortPageResponse>(() =>
        enabled()
          ? {
              url: '/course/course-cohorts/me?page=0&size=100&status=ACTIVE',
              context: new HttpContext().set(SKIP_ERROR_TOAST, true),
            }
          : undefined,
      ),
    );
  }

  /**
   * Declarative query resource to fetch the official roster of a cohort.
   * Dynamically tracks signal reads for cohort id, search term, page, and size.
   * The search term is matched against the institutional email, the
   * principal identifier of the student in the unified padron (BE-2),
   * sourced from the unified ENROLLMENT_REQUESTS entity.
   * Its callers show the failure (or absorb it), so no global toast.
   */
  getCohortRosterResource(
    cohortId: () => string | null | undefined,
    search: () => string,
    page: () => number,
    size: () => number,
  ): HttpResourceRef<CohortRosterPageResponse | undefined> {
    return this.httpService.resource<CohortRosterPageResponse>(() => {
      const id = cohortId();
      if (!id) {
        return '';
      }
      const params = new URLSearchParams();
      params.set('page', page().toString());
      params.set('size', size().toString());
      const query = search().trim();
      if (query) {
        params.set('search', query);
      }
      return {
        url: `${COHORT_ROSTER_ENDPOINT.replace('{cohortId}', encodeURIComponent(id))}?${params.toString()}`,
        ...inlineErrorOptions(),
      };
    });
  }

  /**
   * Downloads the full official roster as a CSV file.
   * The backend generates the CSV payload from a dedicated export endpoint,
   * so no client-side pagination or serialization is required.
   */
  exportCohortRosterCsv(cohortId: string): Observable<Blob> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    return this.httpService.getBlob(
      COHORT_ROSTER_EXPORT_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId)),
      inlineErrorOptions(),
    );
  }

  /**
   * Retrieves detailed information of a course cohort by its ID.
   * Includes fallback to /course-cohorts/me if the direct /course-cohorts/{id} endpoint
   * is not yet available in the backend environment, and recovers course base name
   * when the backend returns it empty, and completes the professors with the staff
   * assigned after the cohort was created.
   * `quiet` skips the global toast for a screen that shows the load error itself. When the
   * fallback does not find the cohort either, the original error (403, 404...) reaches the caller.
   */
  getCohortById(id: string, options: { quiet?: boolean } = {}): Observable<CourseCohortDetail> {
    return this.fetchCohortById(id, options, false);
  }

  /** Emits the base cohort immediately, followed by its enriched detail when available. */
  getCohortByIdProgressively(
    id: string,
    options: { quiet?: boolean } = {},
  ): Observable<CourseCohortDetail> {
    return this.fetchCohortById(id, options, true);
  }

  private fetchCohortById(
    id: string,
    options: { quiet?: boolean },
    progressive: boolean,
  ): Observable<CourseCohortDetail> {
    return this.httpService
      .get<CourseCohortDetail>(`/course/course-cohorts/${id}`, quietOptions(options.quiet))
      .pipe(
        switchMap(cohort => {
          const needsCourseBaseName = !cohort.courseBaseName && !cohort.settings?.['displayName'];

          // Every page of /me: a teacher with more than one page of cohorts keeps the name too.
          const nameObs$ = needsCourseBaseName
            ? fetchAllPages(page =>
                this.httpService
                  .get<CourseCohortPageResponse>(
                    `/course/course-cohorts/me?page=${page}&size=100`,
                    inlineErrorOptions(),
                  )
                  .pipe(map(result => ({ items: result.content, totalPages: result.totalPages }))),
              ).pipe(
                map(cohorts => cohorts.find(c => c.id === id)?.courseBaseName ?? ''),
                catchError(() => of('')),
              )
            : of(cohort.courseBaseName);

          // The settings only hold the professors chosen when the cohort was created:
          // the participants endpoint also lists the ones assigned afterwards.
          const enriched$ = forkJoin({
            name: nameObs$,
            staff: this.getCohortTeachingStaff(id),
          }).pipe(
            map(({ name, staff }) => {
              const profs = cohortTeachingTeam(cohort.settings, staff);
              const staffChanged = staff.active.length > 0 || staff.withdrawn.length > 0;
              if (!staffChanged && (cohort.courseBaseName || !name)) {
                return cohort;
              }
              const updatedSettings = cohort.settings ? { ...cohort.settings } : {};
              if (staffChanged) {
                updatedSettings['professors'] = profs;
              }
              return {
                ...cohort,
                courseBaseName: cohort.courseBaseName || name,
                ...(cohort.settings !== undefined || staffChanged
                  ? { settings: updatedSettings }
                  : {}),
              };
            }),
          );
          return progressive
            ? enriched$.pipe(
                catchError(() => EMPTY),
                startWith(cohort),
              )
            : enriched$;
        }),
        catchError((originalError: unknown) => {
          // Fallback for tpi-course environments where GET /course-cohorts/{id} (US-07)
          // is not yet merged: look up within professor's cohorts (/me).
          return this.httpService
            .get<CourseCohortPageResponse>(
              `/course/course-cohorts/me?size=100`,
              inlineErrorOptions(),
            )
            .pipe(
              map(page => {
                const match = page.content.find(c => c.id === id);
                if (!match) {
                  throw originalError;
                }
                return {
                  id: match.id,
                  courseBaseId: '',
                  courseBaseName: match.courseBaseName,
                  status: match.status,
                  startDate: match.startDate,
                  endDate: match.endDate,
                  professorRole: match.professorRole,
                  invitationCode: match.invitationCode,
                  settings: match.settings,
                  aiEnabled: match.aiEnabled,
                  authoringEnabled: match.authoringEnabled,
                  calibrationStatus: match.calibrationStatus,
                  shortDescription: match.shortDescription ?? match.courseBaseShortDescription,
                  longDescription: match.longDescription ?? match.courseBaseLongDescription,
                  courseBaseShortDescription: match.courseBaseShortDescription,
                  courseBaseLongDescription: match.courseBaseLongDescription,
                } satisfies CourseCohortDetail;
              }),
              catchError(() => throwError(() => originalError)),
            );
        }),
      );
  }

  /**
   * Professors of a cohort (titular and read-only), split into active and withdrawn.
   * Students may read it, so it backs the teaching team shown in their views.
   * A failed request yields no staff, leaving the settings as the only source.
   */
  getCohortTeachingStaff(cohortId: string): Observable<CohortTeachingStaff> {
    const byRole = (role: string): Observable<CohortParticipant[]> =>
      this.httpService
        .get<CohortParticipantPageResponse>(
          `/course/course-cohorts/${cohortId}/participants?role=${role}&size=50`,
          { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
        )
        .pipe(
          map(page => page?.content ?? []),
          catchError(() => of([] as CohortParticipant[])),
        );
    return forkJoin([byRole('PROFESSOR'), byRole('PROFESSOR_READ_ONLY')]).pipe(
      map(([titular, readOnly]) => {
        const participants = [...titular, ...readOnly];
        return {
          active: participants
            .filter(p => !isParticipantInactive(p.status))
            .map(participantToTutorEntry),
          withdrawn: participants
            .filter(p => isParticipantInactive(p.status))
            .map(participantToTutorEntry),
        };
      }),
    );
  }

  /**
   * Declarative resource with the teaching staff of several cohorts, keyed by cohort id.
   * Re-fetches when the id list changes; an empty list makes no request.
   */
  getCohortsTeachingStaffResource(
    cohortIds: () => readonly string[],
  ): ResourceRef<ReadonlyMap<string, CohortTeachingStaff> | undefined> {
    return rxResource({
      params: () => {
        const ids = cohortIds();
        return ids.length > 0 ? { ids } : undefined;
      },
      stream: ({ params }) =>
        forkJoin(params.ids.map(id => this.getCohortTeachingStaff(id))).pipe(
          map(staff => new Map(params.ids.map((id, index) => [id, staff[index]]))),
        ),
    });
  }

  /**
   * Declarative query resource listing the professors already assigned to a
   * course cohort. The cohort id signal drives automatic re-fetches on navigation.
   * The layout shows the failure in the assignment modal, so no global toast.
   * @param courseCohortId Signal returning the cohort identifier (or undefined).
   */
  listCourseCohortProfessors(
    courseCohortId: () => string | undefined,
  ): HttpResourceRef<CourseCohortProfessorPageResponse | undefined> {
    return this.httpService.resource<CourseCohortProfessorPageResponse>(() => {
      const id = courseCohortId?.();
      if (!id) {
        return undefined;
      }
      return {
        url: `/course/course-cohorts/${id}/professors?page=0&size=20&sort=professorId,asc`,
        ...inlineErrorOptions(),
      };
    });
  }

  /**
   * Assigns a user as professor (write or read-only) to a course cohort. The assignment modal
   * sends one per professor and sums up the failures itself, so no global toast.
   * @param courseCohortId Identifier of the course cohort to assign the professor to.
   * @param payload Contains the user id and the professor role to grant.
   */
  inviteProfessor(
    courseCohortId: string,
    payload: InviteProfessorRequest,
  ): Observable<CourseCohortProfessorItem> {
    return this.httpService.post<CourseCohortProfessorItem, InviteProfessorRequest>(
      `/course/course-cohorts/${courseCohortId}/professors`,
      payload,
      inlineErrorOptions(),
    );
  }

  /**
   * Every active VALIDATED enrollment of a cohort, all pages read: the archive needs a final
   * academic status on each one, so the screen must see them all. The screen shows the failure
   * itself, so no global toast.
   * @param cohortId cohort whose enrollments are read
   */
  getValidatedEnrollments(cohortId: string): Observable<EnrollmentResponse[]> {
    const url = `/course/course-cohorts/${encodeURIComponent(cohortId)}/enrollments`;
    return fetchAllPages<EnrollmentResponse>(page =>
      this.httpService
        .get<EnrollmentPageResponse>(url, {
          ...inlineErrorOptions(),
          params: { status: 'VALIDATED', page, size: ENROLLMENT_PAGE_SIZE },
        })
        .pipe(map(result => ({ items: result.content, totalPages: result.totalPages }))),
    ).pipe(map(rows => rows.filter(row => row.active && row.status === 'VALIDATED')));
  }

  /**
   * Sets the final academic status of validated enrollments of an ACTIVE cohort, so it can be
   * archived (`PUT /course-cohorts/{id}/final-academic-statuses`). The batch is atomic and can be
   * sent again to correct a value. The screen shows the failure next to the list.
   * @param cohortId cohort the enrollments belong to
   * @param items one status per enrollment
   */
  setFinalAcademicStatuses(
    cohortId: string,
    items: FinalAcademicStatusItem[],
  ): Observable<EnrollmentResponse[]> {
    return this.httpService
      .put<FinalAcademicStatusBatchResponse, FinalAcademicStatusBatchRequest>(
        `/course/course-cohorts/${encodeURIComponent(cohortId)}/final-academic-statuses`,
        { items },
        inlineErrorOptions(),
      )
      .pipe(map(result => result.items));
  }

  /** Approves a pending enrollment by professor exception, with a mandatory reason. */
  approveEnrollmentException(enrollmentId: string, reason: string): Observable<EnrollmentResponse> {
    return this.httpService.post<EnrollmentResponse, { reason: string }>(
      `/course/enrollments/${enrollmentId}/approve-exception`,
      { reason },
      inlineErrorOptions(),
    );
  }

  /** Rejects a pending enrollment request, with a mandatory reason. */
  rejectEnrollment(enrollmentId: string, reason: string): Observable<EnrollmentResponse> {
    return this.httpService.post<EnrollmentResponse, { reason: string }>(
      `/course/enrollments/${enrollmentId}/reject`,
      { reason },
      inlineErrorOptions(),
    );
  }

  /** Withdraws an active, validated enrollment, with a mandatory reason (audited). */
  withdrawEnrollment(enrollmentId: string, reason: string): Observable<EnrollmentResponse> {
    return this.httpService.post<EnrollmentResponse, { reason: string }>(
      `/course/enrollments/${enrollmentId}/withdraw`,
      { reason },
      inlineErrorOptions(),
    );
  }

  /**
   * Reactivates a previously withdrawn enrollment or pending roster participant. A one-off
   * action: the page toasts the failure. The request skips the global toast, which stays silent on validation and access errors.
   */
  reactivateEnrollment(enrollmentId: string): Observable<EnrollmentResponse> {
    return this.httpService.post<EnrollmentResponse, Record<string, never>>(
      `/course/enrollments/${enrollmentId}/reactivate`,
      {},
      inlineErrorOptions(),
    );
  }

  /**
   * Updates the configurable data of a course cohort (display name, description,
   * color and dates). Only the fields present in the payload change.
   * @param courseCohortId Identifier of the course cohort to update.
   * @param payload Fields to update; an empty text clears that setting.
   */
  updateCohortConfiguration(
    courseCohortId: string,
    payload: UpdateCohortConfigurationRequest,
  ): Observable<CourseCohortDetail> {
    return this.httpService.patch<CourseCohortDetail, UpdateCohortConfigurationRequest>(
      `/course/course-cohorts/${courseCohortId}`,
      payload,
      inlineErrorOptions(),
    );
  }

  /**
   * Reads the effective Courses parameters for one cohort, including its revision.
   * The parameters page shows the load error itself, so no global toast.
   */
  getCohortParametersResource(
    cohortId: () => string | null | undefined,
  ): HttpResourceRef<CohortParametersConfiguration | undefined> {
    return this.httpService.resource<CohortParametersConfiguration>(() => {
      const id = cohortId();
      return id
        ? {
            url: `/course/course-cohorts/${encodeURIComponent(id)}/configuration`,
            ...inlineErrorOptions(),
          }
        : undefined;
    });
  }

  /**
   * Creates or updates only the cohort parameter overrides supplied by the editor.
   * The editor shows the failure next to the form, so no global toast.
   */
  patchCohortParameters(
    cohortId: string,
    revision: number,
    payload: CohortParametersPatchRequest,
  ): Observable<CohortParametersConfiguration> {
    return this.httpService.patch<CohortParametersConfiguration, CohortParametersPatchRequest>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/configuration`,
      payload,
      {
        headers: { 'Content-Type': 'application/json', 'If-Match': `"${revision}"` },
        ...inlineErrorOptions(),
      },
    );
  }

  /**
   * Removes a cohort override so Courses resolves the current global default again.
   * The editor shows the failure next to the form, so no global toast.
   */
  restoreCohortParameter(
    cohortId: string,
    key: string,
    revision: number,
  ): Observable<CohortParametersConfiguration> {
    return this.httpService.delete<CohortParametersConfiguration>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/configuration/${encodeURIComponent(key)}`,
      { headers: { 'If-Match': `"${revision}"` }, ...inlineErrorOptions() },
    );
  }

  /**
   * Declarative query resource for the roster annotated with the invitation
   * state, optionally filtered by `invitationStatus` (the students endpoint).
   *
   * The filter keeps its camelCase name on purpose: query parameters are not
   * converted by `caseConverterInterceptor`, and Courses keeps them camelCase
   * (its snake_case migration renamed HTTP bodies only).
   * The invitations page shows the load error itself, so no global toast.
   */
  getCohortInvitationRosterResource(
    cohortId: () => string | null | undefined,
    search: () => string,
    page: () => number,
    size: () => number,
    status: () => InvitationStatus | 'ALL' | null | undefined,
  ): HttpResourceRef<InvitationRosterPageResponse | undefined> {
    return this.httpService.resource<InvitationRosterPageResponse>(() => {
      const id = cohortId();
      if (!id) {
        return '';
      }
      const params = new URLSearchParams();
      params.set('page', page().toString());
      params.set('size', size().toString());
      const query = search().trim();
      if (query) {
        params.set('search', query);
      }
      const invitationStatus = status();
      if (invitationStatus && invitationStatus !== 'ALL') {
        params.set('invitationStatus', invitationStatus);
      }
      return {
        url: `${COHORT_ROSTER_ENDPOINT.replace('{cohortId}', encodeURIComponent(id))}?${params.toString()}`,
        ...inlineErrorOptions(),
      };
    });
  }

  /** Counters of every invitation status for one cohort; the page shows the load error itself. */
  getInvitationSummaryResource(
    cohortId: () => string | null | undefined,
  ): HttpResourceRef<InvitationSummary | undefined> {
    return this.httpService.resource<InvitationSummary>(() => {
      const id = cohortId();
      return id
        ? {
            url: `/course/course-cohorts/${encodeURIComponent(id)}/invitations/summary`,
            ...inlineErrorOptions(),
          }
        : '';
    });
  }

  /**
   * Asks Courses to invite every entry nobody invited yet. A one-off action: its failure is the
   * global toast.
   */
  sendPendingInvitations(cohortId: string): Observable<SendInvitationsResponse> {
    return this.httpService.post<SendInvitationsResponse, Record<string, never>>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/invitations/send`,
      {},
    );
  }

  /**
   * Invites the given entries again, rotating their links. The page shows which entries were
   * refused; a failed request is the global toast.
   */
  resendInvitations(
    cohortId: string,
    rosterEntryIds: string[],
  ): Observable<ResendInvitationsResponse> {
    return this.httpService.post<ResendInvitationsResponse, { rosterEntryIds: string[] }>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/invitations/resend`,
      { rosterEntryIds },
    );
  }

  /**
   * Downloads the "did not reach the student" report as a CSV. Until
   * Notificaciones reports real bounces, FAILED and BOUNCED mean "not
   * delivered".
   */
  exportInvitationReportCsv(
    cohortId: string,
    statuses: readonly InvitationStatus[] = ['FAILED', 'BOUNCED'],
  ): Observable<Blob> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    const params = new URLSearchParams();
    if (statuses.length > 0) {
      params.set('status', statuses.join(','));
    }
    const query = params.toString();
    return mapBlobProblem(
      this.httpService.getBlob(
        `/course/course-cohorts/${encodeURIComponent(cohortId)}/invitations/report/csv${query ? `?${query}` : ''}`,
        inlineErrorOptions(),
      ),
      this.i18n,
    );
  }
}
