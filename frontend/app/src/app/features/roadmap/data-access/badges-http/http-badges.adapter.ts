import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject, type ResourceRef } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { skipErrorToast } from '../../../../core/http';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { ApiResponse } from '../../../../core/models/api-response.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import { BadgesDataPort } from '../badges/badges-data.port';
import type { BadgeCatalog, BadgeStat, NewBadge, StudentBadges } from '../badges/badges.models';
import type {
  BackendBadgeResponse,
  BackendBadgeStat,
  BackendStudentBadges,
} from './backend-badges.dto';
import {
  backendBadgeToBadgeCatalog,
  backendStudentBadgeToStudentBadge,
  toBackendBadgeRequest,
} from './badges-mapper';

/**
 * Roadmap microservice route prefix under `environment.apiUrl`.
 */
const ROADMAP_API_PREFIX = '/roadmap';

/**
 * Error thrown by the HTTP badges adapter when API requests fail.
 */
export class BadgesApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(operation: string, status: number, code: string, message: string) {
    super(`Badges ${operation} failed: ${message}`);
    this.name = 'BadgesApiError';
    this.status = status;
    this.code = code;
  }
}

const PROBLEM_TYPE_PREFIX = 'https://tpi.utn.frc/errors/';

function problemBody(
  error: unknown,
): { type?: unknown; title?: unknown; detail?: unknown; code?: unknown } | undefined {
  if (error instanceof ApiError) return error.problem;
  if (error instanceof HttpErrorResponse) {
    const body: unknown = error.error;
    if (typeof body === 'object' && body !== null) {
      return body;
    }
  }
  return undefined;
}

function toBadgesApiError(operation: string, error: unknown): BadgesApiError {
  const status =
    error instanceof HttpErrorResponse
      ? error.status
      : error instanceof ApiError
        ? error.problem.status
        : 0;
  const body = problemBody(error);
  const rawType = typeof body?.type === 'string' ? body.type : '';
  const code = rawType.startsWith(PROBLEM_TYPE_PREFIX)
    ? rawType.slice(PROBLEM_TYPE_PREFIX.length)
    : typeof body?.code === 'string' && body.code
      ? body.code
      : rawType && rawType !== 'about:blank'
        ? rawType
        : status === 409
          ? 'badge.duplicate-name'
          : status === 403
            ? 'course.not-owner'
            : status === 400
              ? 'badge.invalid'
              : 'unknown';
  const message = 'The badge request could not be completed';
  return new BadgesApiError(operation, status, code, message);
}

/**
 * The part of `GET /courses/{id}/effective-parameters` this adapter reads. The wire is snake_case
 * (`level_curve`) but `caseConverterInterceptor` hands it over in camelCase, like every other body.
 */
interface EffectiveParametersBody {
  levelCurve?: { level: number; xpRequired: number }[];
}

/**
 * HTTP implementation of `BadgesDataPort` against `tpi-roadmap` endpoints.
 */
@Injectable()
export class HttpBadgesAdapter extends BadgesDataPort {
  private readonly http = inject(HttpGenericService);

  private fail<T>(operation: string): (source: Observable<T>) => Observable<T> {
    return (source: Observable<T>): Observable<T> =>
      source.pipe(
        catchError((error: unknown) => throwError(() => toBadgesApiError(operation, error))),
      );
  }

  /** Quiet on failure: the catalog page shows a failed read as its own error state. */
  override catalogResource(
    courseId: () => string | undefined,
  ): ResourceRef<BadgeCatalog[] | undefined> {
    return this.http.resource<BadgeCatalog[]>(
      () => {
        const id = courseId();
        if (!id) return undefined;
        return {
          url: `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(id)}/badges`,
          context: skipErrorToast(),
        };
      },
      {
        parse: body =>
          ((body as ApiResponse<BackendBadgeResponse[]>).data ?? []).map(
            backendBadgeToBadgeCatalog,
          ),
      },
    );
  }

  override getCatalog(courseCohortId: string): Observable<BadgeCatalog[]> {
    return this.http
      .get<ApiResponse<BackendBadgeResponse[]>>(
        `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/badges`,
      )
      .pipe(
        map((response: ApiResponse<BackendBadgeResponse[]>) =>
          (response.data ?? []).map(backendBadgeToBadgeCatalog),
        ),
        this.fail('getCatalog'),
      );
  }

  /** Quiet on failure: its readers (the ranking drawer, the badges page) show their own error. */
  override getStudentBadges(courseCohortId: string, studentId: string): Observable<StudentBadges> {
    return this.http
      .get<ApiResponse<BackendStudentBadges>>(
        `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/students/${studentId}/badges`,
        { context: skipErrorToast() },
      )
      .pipe(
        map((response: ApiResponse<BackendStudentBadges>) => {
          const data = response.data;
          return {
            earned: (data?.earned ?? []).map(backendStudentBadgeToStudentBadge),
            pending: (data?.pending ?? []).map(backendStudentBadgeToStudentBadge),
          };
        }),
        this.fail('getStudentBadges'),
      );
  }

  /** Quiet on failure, like {@link update} and {@link remove}: the catalog page explains it. */
  override create(courseCohortId: string, dto: NewBadge): Observable<BadgeCatalog> {
    const body = toBackendBadgeRequest(dto);
    return this.http
      .post<ApiResponse<BackendBadgeResponse>>(
        `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/badges`,
        body,
        { context: skipErrorToast() },
      )
      .pipe(
        map((response: ApiResponse<BackendBadgeResponse>) =>
          backendBadgeToBadgeCatalog(response.data),
        ),
        this.fail('create'),
      );
  }

  override update(
    courseCohortId: string,
    badgeId: string,
    dto: NewBadge,
  ): Observable<BadgeCatalog> {
    const body = toBackendBadgeRequest(dto);
    return this.http
      .put<ApiResponse<BackendBadgeResponse>>(
        `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/badges/${badgeId}`,
        body,
        { context: skipErrorToast() },
      )
      .pipe(
        map((response: ApiResponse<BackendBadgeResponse>) =>
          backendBadgeToBadgeCatalog(response.data),
        ),
        this.fail('update'),
      );
  }

  /** The course's effective parameters carry its level curve (`levelCurve`, one item per level). */
  override getLevelCount(courseCohortId: string): Observable<number | null> {
    return this.http
      .get<EffectiveParametersBody | ApiResponse<EffectiveParametersBody>>(
        `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseCohortId)}/effective-parameters`,
      )
      .pipe(
        map(response => {
          // The route may answer the bare object or the `{ data }` envelope of the other routes.
          const wrapped = (response as Partial<ApiResponse<EffectiveParametersBody>>).data;
          const curve = (wrapped ?? (response as EffectiveParametersBody)).levelCurve;
          return Array.isArray(curve) && curve.length > 0 ? curve.length : null;
        }),
        this.fail('getLevelCount'),
      );
  }

  override setHidden(
    courseCohortId: string,
    badgeId: string,
    hidden: boolean,
  ): Observable<BadgeCatalog> {
    return this.http
      .put<ApiResponse<BackendBadgeResponse>>(
        `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/badges/${badgeId}/hidden`,
        { hidden },
      )
      .pipe(
        map((response: ApiResponse<BackendBadgeResponse>) =>
          backendBadgeToBadgeCatalog(response.data),
        ),
        this.fail('setHidden'),
      );
  }

  override getStats(courseCohortId: string): Observable<BadgeStat[]> {
    return this.http
      .get<ApiResponse<BackendBadgeStat[]>>(
        `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseCohortId)}/badges/stats`,
      )
      .pipe(
        map((response: ApiResponse<BackendBadgeStat[]>) =>
          (response.data ?? []).map(s => ({
            badgeId: s.badgeId,
            earned: s.earned,
            totalStudents: s.totalStudents,
          })),
        ),
        this.fail('getStats'),
      );
  }

  override remove(courseCohortId: string, badgeId: string): Observable<void> {
    return this.http
      .delete<void>(`${ROADMAP_API_PREFIX}/courses/${courseCohortId}/badges/${badgeId}`, {
        context: skipErrorToast(),
      })
      .pipe(this.fail('remove'));
  }
}
