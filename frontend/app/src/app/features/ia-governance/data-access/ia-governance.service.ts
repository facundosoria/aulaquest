import { inject, Injectable } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { CourseCalibration } from './ia-governance.models';

/** Read of a course's projected calibration state. */
const CALIBRATION_PATH = '/notifications/admin/courses';

/**
 * Data access for the AI-governance console (el equipo del módulo HU2/6, T06).
 *
 * Resources are created from the caller's injection context so they are
 * destroyed with the page that owns them; the service itself holds no query
 * state, which keeps a stale filter from surviving a navigation.
 */
@Injectable({ providedIn: 'root' })
export class IaGovernanceService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reactive query over the projected calibration state of one course. The calibration page
   * explains every failure itself (the expected 404 "no data yet" and the 403 included), so the
   * global toast is skipped.
   *
   * @param courseId course to read; a null value leaves the resource idle.
   * @returns the calibration resource.
   */
  calibrationResource(
    courseId: () => string | null,
  ): HttpResourceRef<CourseCalibration | undefined> {
    return this.httpService.resource<CourseCalibration>(() => {
      const id = courseId();
      return id
        ? { url: `${CALIBRATION_PATH}/${id}/calibration-status`, context: skipErrorToast() }
        : undefined;
    });
  }
}
