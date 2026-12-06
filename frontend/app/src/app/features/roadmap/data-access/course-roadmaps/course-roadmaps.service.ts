import type { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { catchError, map, type Observable, throwError } from 'rxjs';

import { skipErrorToast } from '../../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import { toRoadmapApiError } from '../roadmap-http/http-roadmap.adapter';
import type {
  ClonedRoadmap,
  CourseRoadmap,
  CourseRoadmapPatch,
  CourseRoadmapSettings,
} from './course-roadmaps.models';

/** Same prefix as `HttpRoadmapAdapter`: the gateway routes `/api/roadmap/**` without rewriting. */
const ROADMAP_API_PREFIX = '/roadmap';

/**
 * Roadmaps of a course for the teacher (HU-57, T-57.3) against `tpi-roadmap` (T-57.1/T-57.2).
 * Reads are `httpResource`s the page reloads after each mutation; mutations are Observables that
 * fail with `RoadmapApiError`, whose `code` is the problem+json `type` suffix.
 *
 * The `*Resource` factories wrap `httpResource`, so they must be called in an injection context
 * (a field initializer of the page). Every mutation skips the global toast: each screen that calls
 * them (the roadmaps tab, the setup page, the group assignment modal) explains the failure itself.
 */
@Injectable({ providedIn: 'root' })
export class CourseRoadmapsService {
  private readonly http = inject(HttpGenericService);

  /**
   * Live roadmaps of the course, the primary first. Skips the call while the id is empty.
   * @param options.quiet the caller renders the failure and the missing roadmap itself, so the
   *   global toast would only repeat it; screens without their own error state keep the toast.
   */
  listResource(
    courseId: () => string,
    options: { quiet?: boolean } = {},
  ): HttpResourceRef<CourseRoadmap[] | undefined> {
    return this.http.resource<CourseRoadmap[]>(
      () => {
        const id = courseId();
        if (!id) return undefined;
        const url = `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(id)}/roadmaps`;
        return options.quiet ? { url, context: skipErrorToast() } : url;
      },
      { parse: raw => (raw as ApiResponse<CourseRoadmap[]> | null)?.data ?? [] },
    );
  }

  /**
   * Settings of the course (`multiple_roadmaps_allowed`). A course without settings reads `false`.
   * `quiet` skips the global toast, for a screen that shows the failure itself.
   */
  settingsResource(
    courseId: () => string,
    options: { quiet?: boolean } = {},
  ): HttpResourceRef<CourseRoadmapSettings | undefined> {
    return this.http.resource<CourseRoadmapSettings>(
      () => {
        const id = courseId();
        if (!id) return undefined;
        const url = `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(id)}/settings`;
        return options.quiet ? { url, context: skipErrorToast() } : url;
      },
      { parse: raw => (raw as ApiResponse<CourseRoadmapSettings>).data },
    );
  }

  /** Allows or forbids more than one roadmap. Turning it off keeps the roadmaps already created. */
  updateSettings(
    courseId: string,
    multipleRoadmapsAllowed: boolean,
  ): Observable<CourseRoadmapSettings> {
    return this.http
      .put<ApiResponse<CourseRoadmapSettings>>(
        `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseId)}/settings`,
        { multipleRoadmapsAllowed },
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => response.data),
        catchError((error: unknown) =>
          throwError(() => toRoadmapApiError('updateSettings', error)),
        ),
      );
  }

  /** Creates a roadmap. The first one of a course becomes the primary one. */
  create(
    courseId: string,
    name: string,
    sectionSource?: 'COURSE' | 'OWN',
  ): Observable<CourseRoadmap> {
    return this.http
      .post<ApiResponse<CourseRoadmap>>(
        `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseId)}/roadmaps`,
        { name, ...(sectionSource ? { sectionSource } : {}) },
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => response.data),
        catchError((error: unknown) => throwError(() => toRoadmapApiError('createRoadmap', error))),
      );
  }

  /** Renames it, makes it the primary one, changes its XP mode or hides/shows it to students. */
  update(roadmapId: string, patch: CourseRoadmapPatch): Observable<CourseRoadmap> {
    return this.http
      .patch<ApiResponse<CourseRoadmap>>(
        `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(roadmapId)}`,
        patch,
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => response.data),
        catchError((error: unknown) => throwError(() => toRoadmapApiError('updateRoadmap', error))),
      );
  }

  /** Archives it (soft delete with its units and nodes, no undo; the progress is kept). */
  archive(roadmapId: string): Observable<void> {
    return (
      this.http
        // Like every mutation here, the roadmaps tab explains a failed archive itself.
        .post<void>(
          `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(roadmapId)}/archive`,
          {},
          { context: skipErrorToast() },
        )
        .pipe(
          map(() => undefined),
          catchError((error: unknown) =>
            throwError(() => toRoadmapApiError('archiveRoadmap', error)),
          ),
        )
    );
  }

  /**
   * Who sees it (HU-61, T-61.1): every student of the course (`all`), or only those of
   * `groupIds`. Replaces the whole assignment, so it also removes groups.
   */
  assignGroups(
    roadmapId: string,
    all: boolean,
    groupIds: readonly string[],
  ): Observable<CourseRoadmap> {
    return this.http
      .put<ApiResponse<CourseRoadmap>>(
        `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(roadmapId)}/groups`,
        { all, groupIds: all ? [] : groupIds },
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => response.data),
        catchError((error: unknown) => throwError(() => toRoadmapApiError('assignGroups', error))),
      );
  }

  /**
   * Copies it, with its structure and rules and without the progress of the students, into
   * another course of the teacher (or this one) under a new name (T-71.3). The answer lists what
   * lost its anchor to Courses when the target is another course.
   */
  clone(
    roadmapId: string,
    targetCourseId: string,
    name: string,
    sectionSource?: 'COURSE' | 'OWN',
  ): Observable<ClonedRoadmap> {
    return this.http
      .post<ApiResponse<ClonedRoadmap>>(
        `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(roadmapId)}/clone`,
        { targetCourseId, name, ...(sectionSource ? { sectionSource } : {}) },
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => response.data),
        catchError((error: unknown) => throwError(() => toRoadmapApiError('cloneRoadmap', error))),
      );
  }
}
