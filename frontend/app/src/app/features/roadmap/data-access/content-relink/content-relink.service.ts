import { Injectable, inject } from '@angular/core';

import { Observable, catchError, concatMap, forkJoin, from, map, of, toArray } from 'rxjs';

import { skipErrorToast } from '../../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import type { CourseRoadmap } from '../course-roadmaps/course-roadmaps.models';
import type {
  BackendContentLinkRequest,
  BackendRoadmapResponse,
} from '../roadmap-http/backend-roadmap.dto';
import { backendRoadmapToRoadmap } from '../roadmap-http/roadmap-mapper';
import { activitiesOf } from '../roadmap/roadmap.models';

/** Same prefix as `HttpRoadmapAdapter`: the gateway routes `/api/roadmap/**` without rewriting. */
const ROADMAP_API_PREFIX = '/roadmap';

/** A reading node that links a Courses content. */
export interface LinkedNode {
  readonly nodeId: string;
  readonly name: string;
}

/**
 * Moves the reading nodes of a course from one Courses content to another, for a material that
 * is replaced by a new upload (an edited HTML page). Listed roadmaps include nested subsections;
 * a list failure retains the existing primary-route fallback until caller cleanup is revised.
 */
@Injectable({ providedIn: 'root' })
export class ContentRelinkService {
  private readonly http = inject(HttpGenericService);

  /** Readers in the listed roadmaps, or in the existing primary-route fallback, including subsections. */
  nodesLinking(courseCohortId: string, contentId: string): Observable<LinkedNode[]> {
    return this.roadmapPaths(courseCohortId).pipe(
      concatMap(paths =>
        forkJoin(
          paths.map(path =>
            // Content replacement callers render the failure themselves; keep discovery quiet.
            this.http
              .get<ApiResponse<BackendRoadmapResponse>>(path, { context: skipErrorToast() })
              .pipe(map(response => backendRoadmapToRoadmap(courseCohortId, response.data))),
          ),
        ),
      ),
      map(roadmaps =>
        roadmaps.flatMap(roadmap =>
          activitiesOf(roadmap.sections)
            .filter(activity => activity.contentId === contentId)
            .map(activity => ({ nodeId: activity.id, name: activity.name })),
        ),
      ),
    );
  }

  /**
   * Points the nodes at another content, one after the other (`PATCH /nodes/{id}/content`). The
   * backend only accepts a content already published in the unit's section, so call it once the
   * new one is confirmed.
   */
  link(nodes: readonly LinkedNode[], contentId: string): Observable<LinkedNode[]> {
    if (!nodes.length) return of([]);
    return from(nodes).pipe(
      concatMap(node => {
        const body: BackendContentLinkRequest = { contentId };
        return this.http
          .patch<unknown, BackendContentLinkRequest>(
            `${ROADMAP_API_PREFIX}/nodes/${node.nodeId}/content`,
            body,
            { context: skipErrorToast() },
          )
          .pipe(map(() => node));
      }),
      toArray(),
    );
  }

  /** Every roadmap of the course, retaining the existing primary-route fallback on list failure. */
  private roadmapPaths(courseCohortId: string): Observable<string[]> {
    const course = `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseCohortId)}`;
    // Roadmap discovery precedes publishing in HTML replacement to avoid leaving orphaned content.
    return this.http
      .get<ApiResponse<CourseRoadmap[]> | null>(`${course}/roadmaps`, { context: skipErrorToast() })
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
        catchError(() => of([course])),
      );
  }
}
