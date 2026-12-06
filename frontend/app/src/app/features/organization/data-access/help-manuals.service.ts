import { HttpErrorResponse, HttpHeaders, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Router } from '@angular/router';
import { Observable } from 'rxjs';

import { isPlatformNamespace } from '../../../core/auth/auth-navigation.util';
import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { SESSION_NAMESPACE_HEADER } from '../../../core/interceptors/session-namespace.interceptor';
import { snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import {
  HelpManual,
  HelpManualDto,
  toHelpManual,
  UploadHelpManualRequest,
} from './help-manuals.models';

/**
 * The help manuals of the chatbot: one PDF per audience in a global catalog.
 * Every request goes through the gateway (`environment.apiUrl`) under `/api/llm/v1/help`.
 *
 * Reads and mutations are silent (`skipErrorToast`): the screen shows each failure itself (the
 * error state of the list or the error mapped in the upload dialog), so the interceptor must
 * not toast what the operator already sees.
 */
@Injectable({ providedIn: 'root' })
export class HelpManualsService {
  private readonly http = inject(HttpGenericService);
  private readonly router = inject(Router);

  /** Manuals of the global catalog, one per audience. Read again after every change. */
  manuals(): HttpResourceRef<HelpManual[] | undefined> {
    return this.http.resource<HelpManual[]>(
      () => ({
        url: API.helpManuals,
        context: skipErrorToast(),
      }),
      { parse: raw => (raw as HelpManualDto[]).map(toHelpManual) },
    );
  }

  /**
   * Uploads a new version (multipart: `file` + `audience`). The backend indexes and activates it.
   * `file` is the PDF, or the ZIP package the importer built; the backend tells them apart by
   * their bytes.
   *
   * A standalone XHR is used because the app's HTTP client runs on `fetch`, which reports no upload
   * progress (same reason as `CommunityService.uploadAttachmentBytes`). The session cookie goes
   * and the platform session namespace header go with the request (`withCredentials`); the answer is converted to camelCase here and a failure
   * is raised as an `HttpErrorResponse` carrying the problem body, so the screen maps it as any
   * other. Silent for the interceptor: the dialog shows the failure itself.
   *
   * @param onProgress Receives the percentage sent (0-99 while sending, 100 once answered).
   */
  upload(
    request: UploadHelpManualRequest,
    onProgress?: (percent: number) => void,
  ): Observable<HelpManual> {
    return new Observable<HelpManual>(subscriber => {
      const body = new FormData();
      body.append('file', request.file);
      body.append('audience', request.audience);

      const xhr = new XMLHttpRequest();
      let settled = false;
      xhr.open('POST', API.helpManuals, true);
      xhr.withCredentials = true;
      xhr.setRequestHeader('Accept', 'application/json');
      // Same header `sessionNamespaceInterceptor` adds: the platform session answers this route.
      if (isPlatformNamespace(this.router))
        xhr.setRequestHeader(SESSION_NAMESPACE_HEADER, 'platform');
      xhr.upload.onprogress = (event): void => {
        if (event.lengthComputable && event.total > 0) {
          onProgress?.(Math.min(99, Math.round((event.loaded / event.total) * 100)));
        }
      };
      const fail = (status: number): void => {
        settled = true;
        subscriber.error(
          new HttpErrorResponse({
            status,
            url: API.helpManuals,
            error: parseBody(xhr.responseText),
            headers: new HttpHeaders(),
          }),
        );
      };
      xhr.onload = (): void => {
        if (xhr.status === 401) this.recheckSession();
        if (xhr.status < 200 || xhr.status >= 300) return fail(xhr.status);
        settled = true;
        onProgress?.(100);
        const dto = transformKeys(parseBody(xhr.responseText), snakeToCamel) as HelpManualDto;
        subscriber.next(toHelpManual(dto));
        subscriber.complete();
      };
      xhr.onerror = (): void => fail(0);
      xhr.onabort = (): void => fail(0);
      xhr.send(body);

      return () => {
        if (!settled) xhr.abort();
      };
    });
  }

  /**
   * The original PDF of a manual, in any state. Requested as a `blob` through the HTTP client
   * (it carries the gateway session, which a browser navigation does not send) and shown through
   * an object URL. Silent: the preview shows its own failure.
   */
  file(id: string): Observable<Blob> {
    return this.http.getBlob(API.helpManualFile(id), { context: skipErrorToast() });
  }

  /** Discards a `FAILED` attempt. An active manual is not deleted: the backend answers 409. */
  discard(id: string): Observable<void> {
    return this.http.delete<void>(API.helpManual(id), { context: skipErrorToast() });
  }

  /**
   * The upload XHR does not go through the interceptors, so a 401 there would leave a dead session
   * in memory. Asking for the profile through the HTTP client lets the auth interceptor run its
   * usual flow: it clears the session and goes to the login only if the session is really gone.
   */
  private recheckSession(): void {
    // error-toast-exempt: the upload dialog already tells the 401; this call only lets the auth interceptor react
    this.http.get(API.me, { context: skipErrorToast() }).subscribe({ error: () => undefined });
  }
}

/** Parses a response body that should be JSON; anything else is kept as text. */
function parseBody(text: string): unknown {
  if (!text) return null;
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}
