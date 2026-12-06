import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import {
  NotebookCoursePdfSettings,
  NotebookCoursePdfValues,
  NotebookCourseSettings,
  NotebookCourseSettingsChange,
} from './notebook-course-settings.models';

const settingsUrl = (courseId: string): string =>
  `/llm/courses/${encodeURIComponent(courseId)}/agent/notebook/settings`;

/**
 * llm-service API of what the teacher sets of the student notebook in a course. `courseId` is the
 * cohort id. The screen tells every failure, so the requests skip the global toast.
 */
@Injectable({ providedIn: 'root' })
export class NotebookCourseSettingsService {
  private readonly http = inject(HttpGenericService);

  get(courseId: string): Observable<NotebookCourseSettings> {
    return this.http.get<NotebookCourseSettings>(settingsUrl(courseId), {
      context: skipErrorToast(),
    });
  }

  save(courseId: string, change: NotebookCourseSettingsChange): Observable<NotebookCourseSettings> {
    return this.http.put<NotebookCourseSettings>(settingsUrl(courseId), change, {
      context: skipErrorToast(),
    });
  }

  /** Back to the institution values. */
  reset(courseId: string): Observable<void> {
    return this.http.delete<void>(settingsUrl(courseId), { context: skipErrorToast() });
  }

  /** The PDF limits of the course (SDD 22, D14). */
  getPdf(courseId: string): Observable<NotebookCoursePdfSettings> {
    return this.http.get<NotebookCoursePdfSettings>(`${settingsUrl(courseId)}/pdf`, {
      context: skipErrorToast(),
    });
  }

  /** Replaces the PDF limits of the course; a `null` takes the organization's. */
  savePdf(
    courseId: string,
    values: NotebookCoursePdfValues,
  ): Observable<NotebookCoursePdfSettings> {
    return this.http.put<NotebookCoursePdfSettings>(`${settingsUrl(courseId)}/pdf`, values, {
      context: skipErrorToast(),
    });
  }
}
