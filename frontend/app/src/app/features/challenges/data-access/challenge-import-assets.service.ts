import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { skipErrorToast } from '../../../core/http';

/**
 * Static assets shipped with the challenge import and export dialog.
 *
 * Uses `HttpClient` on purpose (audit #1314, M-04 exception): these files are served by the app
 * itself from `/assets`, not by the backend, while `HttpGenericService` prefixes every path with
 * the API base (`/api`). The drawer that reads them shows its own failure, so they skip the toast.
 */
@Injectable({ providedIn: 'root' })
export class ChallengeImportAssetsService {
  private readonly http = inject(HttpClient);

  /** JSON template a teacher can fill in and import back. */
  template(): Observable<string> {
    return this.http.get('/assets/challenge-create/plantilla-desafio-practico.json', {
      responseType: 'text',
      context: skipErrorToast(),
    });
  }

  /** Markdown instructions to hand to an AI assistant. */
  prompt(): Observable<string> {
    return this.http.get('/assets/challenge-create/prompt-desafio-practico.md', {
      responseType: 'text',
      context: skipErrorToast(),
    });
  }
}
