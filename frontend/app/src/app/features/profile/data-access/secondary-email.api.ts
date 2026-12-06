import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { skipErrorToast } from '../../../core/http';
import { HttpGenericService } from '../../../core/http/http-generic.service';

export type SecondaryEmailResult = 'code_required' | 'unchanged' | 'verification_resent';

/**
 * Backup-email calls. The card does not use this; the panel does, and it explains every failure
 * itself (a toast, or the notice that asks before unlinking Google), so none is toasted here.
 */
@Injectable({ providedIn: 'root' })
export class SecondaryEmailApi {
  private readonly http = inject(HttpGenericService);

  /** `acceptGoogleUnlink` is sent only when true: it says the person accepted that Google is unlinked. */
  request(email: string, acceptGoogleUnlink = false): Observable<{ result: SecondaryEmailResult }> {
    const body = acceptGoogleUnlink ? { email, acceptGoogleUnlink: true } : { email };
    return this.http.post<{ result: SecondaryEmailResult }>(API.secondaryEmail, body, {
      context: skipErrorToast(),
    });
  }

  confirm(email: string, code: string): Observable<void> {
    return this.http.post<void>(
      `${API.secondaryEmail}/confirm`,
      { email, code },
      { context: skipErrorToast() },
    );
  }

  resend(): Observable<void> {
    return this.http.post<void>(`${API.secondaryEmail}/resend`, {}, { context: skipErrorToast() });
  }

  remove(): Observable<void> {
    return this.http.delete<void>(API.secondaryEmail, { context: skipErrorToast() });
  }
}
