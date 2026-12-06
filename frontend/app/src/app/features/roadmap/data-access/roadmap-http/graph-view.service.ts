import { Injectable, inject } from '@angular/core';
import { HttpContext, type HttpResourceRef } from '@angular/common/http';

import { catchError, map, type Observable, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { I18nPort } from '../../../../core/i18n/i18n.port';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import type { RoadmapGraphView } from '../roadmap/generic-graph.models';
import type { BackendGraphView } from './backend-graph-view.dto';
import { backendGraphViewToRoadmapGraphView } from './graph-view.mapper';
import { toRoadmapApiError } from './http-roadmap.adapter';

/** Same prefix as `HttpRoadmapAdapter`: the gateway routes `/api/roadmap/**` without rewriting. */
const ROADMAP_API_PREFIX = '/roadmap';

/**
 * The roadmap drawn as a graph, in one call (HT-18, T-18.5).
 *
 * Both endpoints answer everything the map needs: nodes with their saved position, the five types
 * of relation, the units and the relation types the caller cannot see. The map must not compose
 * this from the section DTOs, because that path loses the typed relations and the positions.
 *
 * The view is already resolved for the caller's role: the student read filters the units and the
 * relations it cannot see, and the teacher read carries them with their flags.
 */
@Injectable({ providedIn: 'root' })
export class RoadmapGraphViewService {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);

  /** Signal-native graph query; the request callback is reevaluated whenever its inputs change. */
  graphResource(
    request: () => {
      courseCohortId: string | null;
      roadmapId: string | null;
      groupId: string | null;
      revision: string;
    },
  ): HttpResourceRef<RoadmapGraphView | undefined> {
    return this.http.resource<RoadmapGraphView>(
      () => {
        const current = request();
        if (!current.courseCohortId) return undefined;
        const graphId = current.roadmapId ?? current.courseCohortId;
        const path = current.roadmapId
          ? `/roadmaps/${encodeURIComponent(graphId)}/graph`
          : `/courses/${encodeURIComponent(graphId)}/graph`;
        return {
          url: `${ROADMAP_API_PREFIX}${path}`,
          params: current.groupId ? { group_id: current.groupId } : undefined,
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        };
      },
      {
        parse: (raw: unknown) => {
          try {
            const response = raw as ApiResponse<BackendGraphView>;
            return backendGraphViewToRoadmapGraphView(response.data, key => this.i18n.t(key));
          } catch (error: unknown) {
            throw toRoadmapApiError('readGraphView', error);
          }
        },
        debugName: 'roadmapGraphView',
      },
    );
  }

  /** Graph of one roadmap. `groupId` is optional when the student belongs to a single commission. */
  readRoadmapGraph(roadmapId: string, groupId?: string | null): Observable<RoadmapGraphView> {
    return this.read(
      `/roadmaps/${encodeURIComponent(roadmapId)}/graph`,
      groupId,
      'readRoadmapGraph',
    );
  }

  /** Graph of the roadmap the course shows to the student, by course-cohort id. */
  readCourseGraph(courseId: string, groupId?: string | null): Observable<RoadmapGraphView> {
    return this.read(`/courses/${encodeURIComponent(courseId)}/graph`, groupId, 'readCourseGraph');
  }

  private read(
    path: string,
    groupId: string | null | undefined,
    operation: string,
  ): Observable<RoadmapGraphView> {
    return this.http
      .get<ApiResponse<BackendGraphView>>(`${ROADMAP_API_PREFIX}${path}`, {
        params: groupId ? { group_id: groupId } : undefined,
        // Its only reader, the graph editor, absorbs a failure (no hidden relation types): no toast.
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        map(response => backendGraphViewToRoadmapGraphView(response.data, key => this.i18n.t(key))),
        catchError((error: unknown) => throwError(() => toRoadmapApiError(operation, error))),
      );
  }
}
