import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { toWellbeing } from './wellbeing.mapper';
import type { Wellbeing } from './wellbeing.models';

const WELLBEING_API = '/api/notifications/cursos';

/**
 * Data access of the student wellbeing screen.
 *
 * The endpoint resolves the student from the authenticated session, so the request never
 * carries a student id. The global case converter turns the snake_case wire into camelCase.
 */
@Injectable({ providedIn: 'root' })
export class WellbeingService {
  private readonly http = inject(HttpGenericService);

  /** Reactive read of the wellbeing of the authenticated student in one course. */
  getMyWellbeing(courseId: () => string | undefined): HttpResourceRef<Wellbeing | undefined> {
    return this.http.resource<Wellbeing>(
      () => {
        const id = courseId();
        if (!id) {
          return undefined;
        }
        return {
          url: `${WELLBEING_API}/${encodeURIComponent(id)}/bienestar/me`,
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        };
      },
      { parse: raw => toWellbeing(raw) },
    );
  }
}
