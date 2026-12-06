import { HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { Observable } from 'rxjs';

import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { CohortStreakSettings, CourseStreakProgress } from './course-streaks.models';

/** Reads use resources; complete settings updates are explicit commands. Errors stay in the section. */
@Injectable({ providedIn: 'root' })
export class CourseStreaksService {
  private readonly http = inject(HttpGenericService);

  settingsResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<CohortStreakSettings | undefined> {
    return this.http.resource<CohortStreakSettings>(() => {
      const id = cohortId();
      return id ? { url: this.settingsUrl(id), context: skipErrorToast() } : undefined;
    });
  }

  saveSettings(cohortId: string, settings: CohortStreakSettings): Observable<CohortStreakSettings> {
    // The contract has no revision/If-Match: Courses keeps the last complete write.
    return this.http.put<CohortStreakSettings>(this.settingsUrl(cohortId), settings, {
      context: skipErrorToast(),
    });
  }

  progressResource(
    courseId: () => string | undefined,
  ): HttpResourceRef<CourseStreakProgress | undefined> {
    return this.http.resource<CourseStreakProgress>(() => {
      const id = courseId();
      return id
        ? {
            url: `/engine-challenge/courses/${encodeURIComponent(id)}/streaks/me`,
            context: skipErrorToast(),
          }
        : undefined;
    });
  }

  private settingsUrl(id: string): string {
    return `/course/course-cohorts/${encodeURIComponent(id)}/streak-settings`;
  }
}
