import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import {
  Observable,
  catchError,
  concatMap,
  forkJoin,
  map,
  of,
  range,
  shareReplay,
  switchMap,
  tap,
  throwError,
  toArray,
} from 'rxjs';

import { AuthService } from '../../../../core/auth/auth.service';
import { API } from '../../../../core/config/api.config';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ApiResponse } from '../../../../core/models/api-response.model';
import type { PublicProfile } from '../../../../core/models/auth.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ACCOUNTING_ENDPOINTS } from '../../../accounting/data-access/accounting-http/accounting-endpoints';
import type { BackendAccountState } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import type { CohortParticipant as GroupParticipant } from '../../../courses/data-access/cohort-groups.models';
import type { CohortParticipantPageResponse } from '../../../courses/data-access/cohort-participant.models';
import { AvatarService } from '../../../roadmap/data-access/avatar/avatar.service';
import {
  RankingAccount,
  RankingDataPort,
  RankingFailure,
  RankingLoadError,
  RankingQuery,
  RoadmapRankingOptions,
} from '../ranking-data.port';
import { RankingGroupMembers, RankingView, StaffRankingView } from '../ranking.models';
import { BackendStaffRankingView, BackendRankingView } from './backend-ranking.dto';
import { SelfProfile, StudentIdentity, toRankingView } from './ranking-mapper';

/**
 * Name, last name and file number of a participant. Courses may send the names on the participant
 * or nested in `user`, and as `firstName` or `firstNames` (see `cohortParticipantName`).
 */
function identityOf(p: GroupParticipant & { studentNumber?: string | null }): StudentIdentity {
  const name = p.firstName ?? p.firstNames ?? p.user?.firstName ?? p.user?.firstNames;
  const lastName = p.lastName ?? p.lastNames ?? p.user?.lastName ?? p.user?.lastNames;
  const full = p.fullName ?? p.user?.fullName;
  return {
    name: name ?? (lastName ? '' : (full ?? p.email ?? p.user?.email ?? '')),
    lastName: lastName ?? '',
    fileNumber: p.studentNumber ?? '',
  };
}

/**
 * Identity of each staff row: Courses first, then the Users profile for what is missing and for
 * the photo, which only Users has. The participant already carries the file number of the
 * enrolment (`student_number`, a COALESCE over the enrolment and the roster), so there is no
 * second read of Courses to fill it in.
 */
function merge(
  people: ReadonlyMap<string, StudentIdentity>,
  profiles: ReadonlyMap<string, PublicProfile>,
): ReadonlyMap<string, StudentIdentity> {
  const ids = new Set([...people.keys(), ...profiles.keys()]);
  const all = new Map<string, StudentIdentity>();
  for (const id of ids) {
    const known = people.get(id);
    const profile = profiles.get(id);
    all.set(id, {
      name: firstFilled(known?.name, profile?.firstNames),
      lastName: firstFilled(known?.lastName, profile?.lastNames),
      fileNumber: firstFilled(known?.fileNumber, profile?.legajo),
      photoUrl: profile?.avatarUrl ?? null,
    });
  }
  return all;
}

/** First non-empty text: an empty string from one service still falls back to the other. */
function firstFilled(...values: (string | null | undefined)[]): string {
  return values.find(value => !!value?.trim()) ?? '';
}

/** API prefix under `environment.apiUrl`: the gateway routes `/api/roadmap/**` to tpi-roadmap. */
const ROADMAP_API_PREFIX = '/roadmap';

/** Page size Courses accepts for the participants list (same as `cohort-groups.service.ts`). */
const PARTICIPANTS_PAGE_SIZE = 100;

/**
 * How long the roster of a course (names, file numbers, groups) is kept. It does not depend on the
 * page, the order or the search, so a table change reuses it instead of reading every page of
 * Courses again; a minute is short enough to see a new enrolment.
 */
const ROSTER_TTL_MS = 60_000;

/** The students of a cohort by user id, and who is in each group (`students()`). */
interface CohortStudents {
  people: ReadonlyMap<string, StudentIdentity>;
  groups: RankingGroupMembers[];
  failed: boolean;
}

/** What Courses says about a course, read together. */
interface CohortRoster {
  students: CohortStudents;
}

/**
 * Every call here explains or absorbs its own error, so none raises the global error toast: the
 * ranking page shows the cause, and the staff data and the lives fall back to what they have.
 */
function quiet(): { context: HttpContext } {
  return { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };
}

const FAILURE_BY_STATUS: Partial<Record<number, RankingFailure>> = {
  0: 'network',
  403: 'forbidden',
  404: 'notFound',
  502: 'unavailable',
  503: 'unavailable',
  504: 'unavailable',
};

/**
 * Cause of a failed ranking read. A problem+json answer arrives as the `ApiError` of the auth
 * interceptor; a request with no answer (status 0) or a body that is not problem+json, as the raw
 * `HttpErrorResponse`. Anything else, such as an answer the mapper cannot read, is `unknown`.
 */
export function rankingFailureOf(error: unknown): RankingFailure {
  const status =
    error instanceof ApiError
      ? error.problem.status
      : error instanceof HttpErrorResponse
        ? error.status
        : undefined;
  return (status === undefined ? undefined : FAILURE_BY_STATUS[status]) ?? 'unknown';
}

function isStaffRanking(view: BackendRankingView): view is BackendStaffRankingView {
  return view.role === 'STAFF';
}

function appendStaffPages(
  first: BackendRankingView,
  pages: readonly BackendRankingView[],
): BackendRankingView {
  if (!isStaffRanking(first)) return first;
  return {
    ...first,
    rows: [...first.rows, ...pages.filter(isStaffRanking).flatMap(page => page.rows)],
  };
}

/**
 * HTTP implementation of {@link RankingDataPort} against `tpi-roadmap` (HU-24, T-24.4). The
 * server decides the view by the session role and enforces anonymity (RF-RNK-03): this adapter
 * never trims rows, it only maps them (`ranking-mapper.ts`). A failed read becomes a
 * {@link RankingLoadError} with its cause, which the page explains.
 */
@Injectable()
export class HttpRankingAdapter extends RankingDataPort {
  private readonly http = inject(HttpGenericService);
  private readonly auth = inject(AuthService);
  private readonly avatars = inject(AvatarService);
  /** The roster of each course read so far; the adapter lives as long as the ranking page. */
  private readonly rosters = new Map<string, { readAt: number; read: Observable<CohortRoster> }>();

  override getRanking(
    courseCohortId: string,
    groupId?: string | null,
    query?: RankingQuery,
  ): Observable<RankingView> {
    const url = `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseCohortId)}/ranking`;
    return this.readRanking(url, groupId, query, courseCohortId);
  }

  private readRanking(
    url: string,
    groupId?: string | null,
    query?: RankingQuery,
    courseCohortId?: string,
  ): Observable<RankingView> {
    return this.rankingPage(url, groupId, query).pipe(
      switchMap(view => {
        if (!isStaffRanking(view)) return of(view);
        const pages =
          query?.allPages && view.page != null && (view.totalPages ?? 1) > 1
            ? this.remainingStaffPages(url, groupId, query, view)
            : of(view);
        return pages.pipe(switchMap(staff => this.numberStaffRows(staff, url, groupId, query)));
      }),
      switchMap(view =>
        isStaffRanking(view) && courseCohortId
          ? this.mapStaffRanking(view, courseCohortId)
          : of(toRankingView(view, this.self())),
      ),
      catchError((error: unknown) =>
        throwError(() => new RankingLoadError(rankingFailureOf(error), { cause: error })),
      ),
    );
  }

  /** Older servers supply the shared rank only. Recover row numbers from the official order. */
  private numberStaffRows(
    view: BackendStaffRankingView,
    url: string,
    groupId?: string | null,
    query?: RankingQuery,
  ): Observable<BackendStaffRankingView> {
    if (view.rows.every(row => row.displayPosition != null)) return of(view);
    const page = view.page;
    const official = !query?.q?.trim() && !query?.zone && (query?.sort ?? 'pos,asc') === 'pos,asc';
    if (page == null || official) {
      if (page == null && view.rows.length !== view.totalEnrolled) return of(view);
      const offset = (page ?? 0) * (view.size ?? query?.size ?? 0);
      return of({
        ...view,
        rows: view.rows.map((row, index) => ({
          ...row,
          displayPosition: row.displayPosition ?? offset + index + 1,
        })),
      });
    }
    if (!view.rows.some(row => row.displayPosition == null && row.stats.tiebreak === 'shared')) {
      return of(view);
    }
    return this.rankingPage(url, groupId).pipe(
      map(full => {
        if (!isStaffRanking(full) || full.rows.length !== full.totalEnrolled) return view;
        const officialRows = new Map(
          full.rows.map((row, index) => [
            row.studentId,
            { position: row.position, displayPosition: row.displayPosition ?? index + 1 },
          ]),
        );
        return {
          ...view,
          rows: view.rows.map(row => {
            if (!row.studentId || row.displayPosition != null) return row;
            const officialRow = officialRows.get(row.studentId);
            return officialRow?.position === row.position
              ? { ...row, displayPosition: officialRow.displayPosition }
              : row;
          }),
        };
      }),
      catchError(() => of(view)),
    );
  }

  private mapStaffRanking(
    view: BackendStaffRankingView,
    courseCohortId: string,
  ): Observable<StaffRankingView> {
    const ids = view.rows.map(row => row.studentId).filter((id): id is string => !!id);
    return forkJoin([this.roster(courseCohortId), this.profiles(ids, courseCohortId)]).pipe(
      map(([{ students }, profiles]): StaffRankingView => {
        const identities = merge(students.people, profiles);
        return {
          ...(toRankingView(view, this.self(), identities) as StaffRankingView),
          groupMembers: students.groups,
          // A failed read only matters when some row ended up without its name or file number.
          identityIncomplete:
            students.failed &&
            ids.some(id => {
              const identity = identities.get(id);
              return !identity?.name || !identity.fileNumber;
            }),
        };
      }),
    );
  }

  /**
   * The roster of a course, read once per {@link ROSTER_TTL_MS} however many times the table changes
   * (search, order, page, filters). A read that failed is not kept, so the next change or a retry
   * asks Courses again. The read is shared, so a change that cancels a request still leaves it
   * going and the answer is reused.
   */
  private roster(courseCohortId: string): Observable<CohortRoster> {
    const cached = this.rosters.get(courseCohortId);
    if (cached && Date.now() - cached.readAt < ROSTER_TTL_MS) return cached.read;
    const read: Observable<CohortRoster> = this.students(courseCohortId).pipe(
      tap(students => {
        if (students.failed && this.rosters.get(courseCohortId)?.read === read) {
          this.rosters.delete(courseCohortId);
        }
      }),
      map(students => ({ students })),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.rosters.set(courseCohortId, { readAt: Date.now(), read });
    return read;
  }

  /** Sequential paging is used only by exports and the whole-course group comparison. */
  private remainingStaffPages(
    url: string,
    groupId: string | null | undefined,
    query: RankingQuery,
    first: BackendStaffRankingView,
  ): Observable<BackendStaffRankingView> {
    const pages = first.totalPages ?? 1;
    if (pages <= 1) return of(first);
    return range(1, pages - 1).pipe(
      concatMap(page => this.rankingPage(url, groupId, { ...query, page, allPages: false })),
      toArray(),
      map(rest => appendStaffPages(first, rest) as BackendStaffRankingView),
    );
  }

  private rankingPage(
    url: string,
    groupId?: string | null,
    query?: RankingQuery,
  ): Observable<BackendRankingView> {
    const params = new URLSearchParams();
    if (groupId?.trim()) params.set('group_id', groupId.trim());
    if (query) {
      params.set('page', String(query.page));
      params.set('size', String(query.size));
      if (query.sort) params.set('sort', query.sort);
      if (query.q?.trim()) params.set('q', query.q.trim());
      if (query.zone) params.set('zone', query.zone);
    }
    const suffix = params.size ? `?${params.toString()}` : '';
    return this.http
      .get<ApiResponse<BackendRankingView>>(`${url}${suffix}`, quiet())
      .pipe(map(response => response.data));
  }

  override getRoadmapRanking(
    roadmapId: string,
    groupId?: string | null,
    options?: RoadmapRankingOptions,
  ): Observable<RankingView> {
    const url = `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(roadmapId)}/ranking`;
    return this.readRanking(url, groupId, options?.query, options?.courseCohortId);
  }

  /**
   * Name and file number of each student of the cohort, by user id, from Courses
   * (`GET /course/course-cohorts/{id}/participants?role=STUDENT`). The ranking endpoint only
   * brings ids; staff may see who each row is (RF-RNK-03). Each participant also brings its
   * groups, so the same pages give who is in each group, for the ranking of groups. If Courses
   * fails the table still shows, with the short id in place of the name and no groups.
   */
  private students(courseCohortId: string): Observable<CohortStudents> {
    return this.studentsPage(courseCohortId, 0).pipe(
      // Every page of the cohort, so no row of a big course is left without its name.
      switchMap(first => {
        const pages = Math.max(first.totalPages ?? 1, 1);
        const rest = Array.from({ length: pages - 1 }, (_, i) =>
          this.studentsPage(courseCohortId, i + 1),
        );
        return rest.length ? forkJoin(rest).pipe(map(more => [first, ...more])) : of([first]);
      }),
      map(pages => {
        const people = new Map<string, StudentIdentity>();
        const groups = new Map<string, { id: string; name: string; memberIds: string[] }>();
        for (const p of pages.flatMap(page => page?.content ?? [])) {
          if (!p.userId) continue;
          people.set(p.userId, identityOf(p));
          for (const g of p.groups ?? []) {
            const group = groups.get(g.id) ?? { id: g.id, name: g.name, memberIds: [] };
            group.memberIds.push(p.userId);
            groups.set(g.id, group);
          }
        }
        return { people, groups: [...groups.values()], failed: false };
      }),
      catchError(() =>
        of({
          people: new Map<string, StudentIdentity>(),
          groups: [] as RankingGroupMembers[],
          failed: true,
        }),
      ),
    );
  }

  private studentsPage(
    courseCohortId: string,
    page: number,
  ): Observable<{
    content?: (GroupParticipant & { studentNumber?: string | null })[];
    totalPages?: number;
  }> {
    const params = new URLSearchParams({
      role: 'STUDENT',
      page: String(page),
      size: String(PARTICIPANTS_PAGE_SIZE),
    });
    return this.http.get<CohortParticipantPageResponse & { content: GroupParticipant[] }>(
      `/course/course-cohorts/${encodeURIComponent(courseCohortId)}/participants?${params.toString()}`,
      quiet(),
    );
  }

  /**
   * Public profile of each student (`GET /api/users/profile/{id}`, the same one the profile page
   * reads): photo, and the file number and names when Courses did not bring them. A profile that
   * fails is skipped, so one missing user never hides the table.
   */
  private profiles(
    ids: string[],
    cohortId: string,
  ): Observable<ReadonlyMap<string, PublicProfile>> {
    if (ids.length === 0) return of(new Map<string, PublicProfile>());
    return forkJoin(
      ids.map(id =>
        this.http
          .get<PublicProfile>(this.profileUrl(id, cohortId), quiet())
          .pipe(catchError(() => of(null))),
      ),
    ).pipe(
      map(list => {
        const byId = new Map<string, PublicProfile>();
        list.forEach((profile, i) => {
          if (profile) byId.set(ids[i], profile);
        });
        return byId;
      }),
    );
  }

  /**
   * Current lives from the student's progress (`GET /courses/{id}/students/{id}/progress`, the
   * same source as the world HUD). The backend lets ADMIN and the course professor read any
   * student and a student only their own (`ProgressController.CAN_VIEW`).
   */
  override getCurrentLives(courseCohortId: string, studentId: string): Observable<number | null> {
    return this.http
      .get<ApiResponse<{ currentLives?: number | null }>>(
        `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/students/${studentId}/progress`,
        quiet(),
      )
      .pipe(map(response => response.data?.currentLives ?? null));
  }

  /** PAR-12 of the course and the coins, from the student's Accounting account (raw body). */
  override getAccount(
    courseCohortId: string,
    studentId: string,
    isOwn: boolean,
  ): Observable<RankingAccount | null> {
    const url = isOwn
      ? ACCOUNTING_ENDPOINTS.myAccount(courseCohortId)
      : ACCOUNTING_ENDPOINTS.studentAccount(courseCohortId, studentId);
    return this.http
      .get<Partial<Pick<BackendAccountState, 'maxLives' | 'availableBalance'>> | null>(url, quiet())
      .pipe(
        map(account =>
          account
            ? {
                maxLives: account.maxLives && account.maxLives > 0 ? account.maxLives : null,
                coins:
                  typeof account.availableBalance === 'number' ? account.availableBalance : null,
              }
            : null,
        ),
        catchError(() => of(null)),
      );
  }

  /**
   * A professor may not read the general profile (403): the cohort endpoint answers for the
   * students of a cohort they teach. Every other staff role keeps the general profile.
   */
  private profileUrl(id: string, cohortId: string): string {
    return this.isProfessor() ? API.profileInCohort(id, cohortId) : API.profile(id);
  }

  /** The session stores a professor with the legacy role `teacher`. */
  private isProfessor(): boolean {
    const role = this.auth.currentUser()?.role?.toLowerCase();
    return role === 'teacher' || role === 'professor';
  }

  /** The own row shows the session's name and the "My character" avatar. */
  private self(): SelfProfile {
    const user = this.auth.currentUser();
    return {
      id: user?.id ?? null,
      name: user?.firstName ?? '',
      lastName: user?.lastName ?? '',
      fileNumber: user?.legajo ?? '',
      avatar: this.avatars.avatar(),
      photoUrl: user?.avatarUrl ?? null,
    };
  }
}
