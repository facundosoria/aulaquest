import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { PLATFORM_OVERVIEW_ENDPOINT, PlatformOverview } from './platform-overview.models';

/**
 * Data access of the platform overview: the aggregates of every course together, which the
 * Backoffice home shows when the admin picks "the whole platform" instead of one course.
 */
@Injectable({ providedIn: 'root' })
export class PlatformOverviewService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Snapshot of the platform. It stays idle until `enabled` says the overview needs it, so nothing
   * is requested while a course is on screen. Resources must be created from an injection context
   * (e.g. a component field initializer). The risk block shows its own failure, so a failed read
   * raises no global toast (`SKIP_ERROR_TOAST`) on every poll of the home.
   *
   * @param enabled reactive switch: true while the whole platform is the picked scope
   */
  overviewResource(enabled: () => boolean): HttpResourceRef<PlatformOverview | undefined> {
    return this.httpService.resource<PlatformOverview>(() =>
      enabled()
        ? {
            url: PLATFORM_OVERVIEW_ENDPOINT,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined,
    );
  }
}
