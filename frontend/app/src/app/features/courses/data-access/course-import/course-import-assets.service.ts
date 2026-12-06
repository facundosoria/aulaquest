import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { skipErrorToast } from '../../../../core/http';

/** Languages the course import template and prompt ship in. */
export type CourseImportLanguage = 'es' | 'en' | 'pt';

/**
 * Static assets shipped with the course import dialog.
 *
 * Uses `HttpClient` on purpose (audit #1314, M-04 exception): these files are served by the app
 * itself from `/assets`, not by the backend, while `HttpGenericService` prefixes every path with
 * the API base (`/api`). The dialog that reads them shows its own failure, so they skip the toast.
 */
@Injectable({ providedIn: 'root' })
export class CourseImportAssetsService {
  private readonly http = inject(HttpClient);

  /** JSON template a teacher can fill in and import back, with keys in the chosen language. */
  template(lang: CourseImportLanguage): Observable<string> {
    return this.http.get(`/assets/course-create/plantilla-curso.${lang}.json`, {
      responseType: 'text',
      context: skipErrorToast(),
    });
  }

  /** Markdown instructions to hand to an AI assistant, in the chosen language. */
  prompt(lang: CourseImportLanguage): Observable<string> {
    return this.http.get(`/assets/course-create/prompt-curso.${lang}.md`, {
      responseType: 'text',
      context: skipErrorToast(),
    });
  }
}
