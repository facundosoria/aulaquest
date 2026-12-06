import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiResponse } from '../../../core/models/api-response.model';
import { roadmapProgressEndpoint } from '../../accounting/data-access/roadmap-http/roadmap-progress-api.service';
import type {
  BackendStudentLevel,
  BackendStudentProgress,
} from '../../roadmap/data-access/roadmap-http/backend-roadmap.dto';
import {
  backendLevelToStudentLevel,
  backendProgressToProgress,
} from '../../roadmap/data-access/roadmap-http/roadmap-mapper';
import type { Progress, StudentLevel } from '../../roadmap/data-access/roadmap/roadmap.models';

/** Gateway prefix of the Roadmap microservice (`/api/roadmap`, no version segment). */
const ROADMAP_API_PREFIX = '/roadmap';

/** One student in one course, as the dashboards identify whose progress they show. */
export interface StudentCourseRef {
  courseId: string;
  studentId: string;
  /**
   * Group the student picked. Roadmap answers `400 group.selection-required` to a student with
   * more than one group who sends none, so a dashboard of such a student must pass it.
   */
  groupId?: string;
}

/**
 * Level path of the authenticated student in one course (`/students/me/level`, STUDENT only).
 *
 * @param courseId course of the level.
 * @returns the path, relative to `environment.apiUrl`.
 */
export const ownLevelEndpoint = (courseId: string): string =>
  `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseId)}/students/me/level`;

/**
 * Level path of another student in one course (`/students/{id}/level`). Roadmap only lets ADMIN
 * and the COURSE_PROFESSOR of the course read it: a student asking for their own id this way gets
 * a 403, so a student reads `ownLevelEndpoint` instead.
 *
 * @param courseId course of the level.
 * @param studentId student whose level is read.
 * @returns the path, relative to `environment.apiUrl`.
 */
export const studentLevelEndpoint = (courseId: string, studentId: string): string =>
  `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseId)}/students/${encodeURIComponent(studentId)}/level`;

/**
 * Request of a read that every dashboard block explains itself: the failure shows in the block, so
 * the global error toast stays quiet (the same criterion as `ai-balance.service.ts`). That also
 * covers the expected 400 `group.selection-required`, 403 `student.not-enrolled` and 503.
 *
 * @param url path of the read.
 * @param groupId group the student picked, when there is one (only the progress read takes it).
 * @returns the request for `HttpGenericService.resource`.
 */
function quietRead(url: string, groupId?: string): HttpResourceRequest {
  return {
    url,
    ...(groupId ? { params: { group_id: groupId } } : {}),
    context: new HttpContext().set(SKIP_ERROR_TOAST, true),
  };
}

/**
 * Reads the progress and the level of a student in a course for the dashboards. Roadmap (Tema
 * 10) owns both, and the level already comes resolved against PAR-09: the front never computes it.
 *
 * Roadmap wraps both answers in `ApiResponse<T>` (unlike the llm-service, which sends a bare
 * body). The progress path is the one `roadmapProgressEndpoint` already exports, so a change of
 * that contract is fixed in one place; the DTOs and mappers are the Roadmap feature's.
 *
 * Queries are `httpResource`s that skip the request while `ref` returns `undefined`. They must be
 * created in an injection context.
 */
@Injectable({ providedIn: 'root' })
export class StudentProgressService {
  private readonly http = inject(HttpGenericService);

  /** XP, lives, streak and node statuses of one student in one course. */
  progressResource(ref: () => StudentCourseRef | undefined): HttpResourceRef<Progress | undefined> {
    return this.http.resource<Progress>(
      () => {
        const value = ref();
        return value?.courseId && value.studentId
          ? quietRead(roadmapProgressEndpoint(value.courseId, value.studentId), value.groupId)
          : undefined;
      },
      {
        parse: raw => backendProgressToProgress((raw as ApiResponse<BackendStudentProgress>).data),
      },
    );
  }

  /**
   * Level of the authenticated student (`/students/me/level`, STUDENT only) and the XP still
   * missing for the next one. A student's dashboard reads the level here, never with
   * {@link studentLevelResource}, which Roadmap restricts to staff.
   */
  ownLevelResource(courseId: () => string | undefined): HttpResourceRef<StudentLevel | undefined> {
    return this.http.resource<StudentLevel>(
      () => {
        const id = courseId();
        return id ? quietRead(ownLevelEndpoint(id)) : undefined;
      },
      { parse: parseLevel },
    );
  }

  /**
   * Level of another student, for the staff view (`/students/{id}/level`, ADMIN or the professor of
   * the course). The group of the reference is not sent: the level read does not take one.
   */
  studentLevelResource(
    ref: () => StudentCourseRef | undefined,
  ): HttpResourceRef<StudentLevel | undefined> {
    return this.http.resource<StudentLevel>(
      () => {
        const value = ref();
        return value?.courseId && value.studentId
          ? quietRead(studentLevelEndpoint(value.courseId, value.studentId))
          : undefined;
      },
      { parse: parseLevel },
    );
  }
}

/** Translates the Roadmap level answer, wrapped in `ApiResponse`, into the model the front uses. */
function parseLevel(raw: unknown): StudentLevel {
  return backendLevelToStudentLevel((raw as ApiResponse<BackendStudentLevel>).data);
}
