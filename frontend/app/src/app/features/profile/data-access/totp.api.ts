import { HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';

/** Where the signed-in person stands with the authenticator app. */
export interface TotpStatus {
  enabled: boolean;
  /** A setup was started and is waiting for its first code. */
  pending: boolean;
  recoveryCodesRemaining: number;
}

/** What the person needs to add the account to the app. */
export interface TotpSetup {
  /** The shared key, to type into the app by hand. */
  secret: string;
  /** The `otpauth://` link a QR code would carry. */
  otpauthUri: string;
}

export interface RecoveryCodes {
  recoveryCodes: string[];
}

/**
 * Authenticator-app calls. The card does not use this; the panel does, and it shows every failed
 * command inside its drawer or modal, so none is toasted here.
 */
@Injectable({ providedIn: 'root' })
export class TotpApi {
  private readonly http = inject(HttpGenericService);

  /**
   * The status as a resource, read when created and again on `reload()`. Must be called in an
   * injection context. The panel shows a failed read itself (a retry, or what it already knows),
   * so the global error toast is skipped.
   */
  statusResource(): HttpResourceRef<TotpStatus | undefined> {
    return this.http.resource<TotpStatus>(() => ({ url: API.totp, context: skipErrorToast() }));
  }

  /** Starts (or restarts) the enrolment. The password proves it is the owner at the keyboard. */
  setup(password: string): Observable<TotpSetup> {
    return this.http.post<TotpSetup>(
      `${API.totp}/setup`,
      { password },
      { context: skipErrorToast() },
    );
  }

  /** The first code from the app turns TOTP on and returns the recovery codes, once. */
  confirm(code: string): Observable<RecoveryCodes> {
    return this.http.post<RecoveryCodes>(
      `${API.totp}/confirm`,
      { code },
      { context: skipErrorToast() },
    );
  }

  /** Needs the password and a current code. DELETE carries a body here, so it goes through `deleteWithBody`. */
  disable(password: string, code: string): Observable<void> {
    return this.http.deleteWithBody<void>(
      API.totp,
      { password, code },
      { context: skipErrorToast() },
    );
  }

  /** Replaces all the recovery codes; the old ones stop working. Needs a code from the app. */
  regenerateRecoveryCodes(code: string): Observable<RecoveryCodes> {
    return this.http.post<RecoveryCodes>(
      `${API.totp}/recovery-codes`,
      { code },
      { context: skipErrorToast() },
    );
  }
}
