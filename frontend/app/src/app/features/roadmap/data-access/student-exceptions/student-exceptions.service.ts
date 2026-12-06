import { Injectable, inject } from '@angular/core';

import { Observable, concatMap, forkJoin, map } from 'rxjs';

import { skipErrorToast } from '../../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import type { CourseRoadmap } from '../course-roadmaps/course-roadmaps.models';
import type { BackendRoadmapResponse } from '../roadmap-http/backend-roadmap.dto';
import { backendRoadmapToRoadmap } from '../roadmap-http/roadmap-mapper';
import { activitiesOf } from '../roadmap/roadmap.models';

import { StudentException, StudentExceptionRequest } from './student-exception.models';

/** Same prefix as the other Roadmap services: the gateway routes `/api/roadmap/**` without rewriting. */
const ROADMAP_API_PREFIX = '/roadmap';

/**
 * Per-student exceptions of a roadmap node: a professor reopens a node for one student (own
 * closing instant, total attempts, note) without touching the rest of the cohort. Every call goes
 * through the gateway. Roadmap wraps every successful body in `{ data }` (its ApiEnvelopeAdvice),
 * except the 204 of a removal.
 */
@Injectable({ providedIn: 'root' })
export class StudentExceptionsService {
  private readonly http = inject(HttpGenericService);

  /**
   * Lists the live exceptions of one node.
   * @param nodeId the roadmap node
   * @returns the exceptions; the caller shows a failure itself, so the global toast stays silent
   */
  listStudentExceptions(nodeId: string): Observable<StudentException[]> {
    return this.http
      .get<ApiResponse<StudentException[]>>(exceptionsPath(nodeId), {
        context: skipErrorToast(),
      })
      .pipe(map(response => response.data ?? []));
  }

  /**
   * Creates or replaces the exception of one student on one node.
   * @param nodeId the roadmap node
   * @param studentId the student the exception is for (user id)
   * @param body the values to keep; an empty one is refused by the backend
   * @returns the exception as the backend stored it
   */
  putStudentException(
    nodeId: string,
    studentId: string,
    body: StudentExceptionRequest,
  ): Observable<StudentException> {
    return this.http
      .put<ApiResponse<StudentException>, StudentExceptionRequest>(
        exceptionPath(nodeId, studentId),
        body,
        { context: skipErrorToast() },
      )
      .pipe(map(response => response.data));
  }

  /**
   * Removes the exception of one student on one node. Idempotent on the backend.
   * @param nodeId the roadmap node
   * @param studentId the student (user id)
   * @returns completes when the backend answers 204
   */
  deleteStudentException(nodeId: string, studentId: string): Observable<void> {
    return this.http.delete<void>(exceptionPath(nodeId, studentId), {
      context: skipErrorToast(),
    });
  }

  /**
   * Finds the roadmap nodes that hold a challenge in a course, so the exceptions can be read and
   * written by node. A challenge placed in several nodes returns all of them.
   * @param courseCohortId the course (cohort) the professor is in
   * @param challengeId the theoretical challenge
   * @returns the node ids; empty when the challenge is not on the course map
   */
  nodesOfChallenge(courseCohortId: string, challengeId: string): Observable<string[]> {
    const course = `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseCohortId)}`;
    return this.http
      .get<ApiResponse<CourseRoadmap[]> | null>(`${course}/roadmaps`, {
        context: skipErrorToast(),
      })
      .pipe(
        map(response => response?.data ?? []),
        map(roadmaps =>
          roadmaps.length
            ? roadmaps.map(
                roadmap =>
                  `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(roadmap.roadmapId)}`,
              )
            : [course],
        ),
        concatMap(paths =>
          forkJoin(
            paths.map(path =>
              this.http
                .get<ApiResponse<BackendRoadmapResponse>>(path, { context: skipErrorToast() })
                .pipe(map(response => backendRoadmapToRoadmap(courseCohortId, response.data))),
            ),
          ),
        ),
        map(roadmaps =>
          roadmaps.flatMap(roadmap =>
            activitiesOf(roadmap.sections)
              .filter(activity => activity.challengeId === challengeId)
              .map(activity => activity.id),
          ),
        ),
      );
  }
}

/**
 * Path of the exceptions of one node.
 * @param nodeId the roadmap node
 * @returns the path below the API base
 */
function exceptionsPath(nodeId: string): string {
  return `${ROADMAP_API_PREFIX}/nodes/${encodeURIComponent(nodeId)}/student-exceptions`;
}

/**
 * Path of the exception of one student on one node.
 * @param nodeId the roadmap node
 * @param studentId the student (user id)
 * @returns the path below the API base
 */
function exceptionPath(nodeId: string, studentId: string): string {
  return `${exceptionsPath(nodeId)}/${encodeURIComponent(studentId)}`;
}
