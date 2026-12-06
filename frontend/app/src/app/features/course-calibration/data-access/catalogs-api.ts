import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { RubricPack } from './catalogs.models';
import { Page } from './calibration.models';
import { CalibrationResource, coursePath, QUIET_WIRE, safe } from './course-calibration-api';

/**
 * Every screen of these catalogs explains its own failures, so none of their requests raises the
 * global error toast (it would show the same failure twice).
 */
const WIRE = QUIET_WIRE;

/** Rubric packs of a course: free dimensions, published together with a Golden Set. */
@Injectable({ providedIn: 'root' })
export class CourseRubricPacksService {
  private readonly http = inject(HttpGenericService);

  private path(courseId: string, versionId?: string): string {
    const base = `${coursePath(courseId)}/rubric-packs`;
    return versionId ? `${base}/${encodeURIComponent(versionId)}` : base;
  }

  packsResource(courseId: () => string | undefined): CalibrationResource<Page<RubricPack>> {
    return safe(
      this.http.resource<Page<RubricPack>>(() => {
        const id = courseId();
        return id ? { url: this.path(id), context: WIRE.context } : undefined;
      }),
    );
  }

  packResource(
    ids: () => { courseId: string; versionId: string } | undefined,
  ): CalibrationResource<RubricPack> {
    return safe(
      this.http.resource<RubricPack>(() => {
        const value = ids();
        return value
          ? { url: this.path(value.courseId, value.versionId), context: WIRE.context }
          : undefined;
      }),
    );
  }

  /**
   * Retires a published pack and the test cases prepared for it (logical delete, OpenAPI 4.56):
   * they leave every list. 409 `LLM_RESOURCE_IN_USE` while it calibrates, is the course's active
   * calibration or is assigned to a challenge.
   */
  retire(courseId: string, versionId: string): Observable<void> {
    return this.http.delete<void>(this.path(courseId, versionId), WIRE);
  }
}
