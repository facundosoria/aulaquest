import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { skipErrorToast } from '../../../core/http';
import { HttpGenericService } from '../../../core/http/http-generic.service';

/** The only answer to a link request: the code went to the institutional mailbox. */
export interface GoogleLinkResponse {
  result: 'code_required';
}

/**
 * Google account calls of the signed-in person. The card does not use this; the panel does, and it
 * explains every failure itself (a toast, or the notice that asks first), so none is toasted here.
 */
@Injectable({ providedIn: 'root' })
export class GoogleLinkApi {
  private readonly http = inject(HttpGenericService);

  /** Asks to link; nothing is saved until the institutional code is confirmed. */
  request(credential: string, acceptReplacement: boolean): Observable<GoogleLinkResponse> {
    return this.http.post<GoogleLinkResponse>(
      API.googleLink,
      { credential, acceptReplacement },
      { context: skipErrorToast() },
    );
  }

  confirm(code: string): Observable<void> {
    return this.http.post<void>(
      `${API.googleLink}/confirm`,
      { code },
      { context: skipErrorToast() },
    );
  }

  unlink(): Observable<void> {
    return this.http.delete<void>(API.googleLink, { context: skipErrorToast() });
  }
}
