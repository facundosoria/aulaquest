import { Injectable, signal } from '@angular/core';

import { InvitationPeek } from './invitation.models';

/**
 * In-memory bridge between the invitation steps (acceptance, registration,
 * OTP, cohort code).
 *
 * The token is deliberately kept here and nowhere else: it lives in the URL
 * fragment only during the first load, is wiped right after being read, and
 * must never reach localStorage, sessionStorage or a query parameter. Because
 * this state is in memory, reloading a step page sends the student back to
 * the invitation link in their mailbox, which is the intended behaviour.
 */
@Injectable({ providedIn: 'root' })
export class InvitationFlowState {
  private readonly _token = signal<string | null>(null);
  private readonly _peek = signal<InvitationPeek | null>(null);

  /** Invitation token read from the fragment; never persisted. */
  readonly token = this._token.asReadonly();

  /** Last non-consuming `peek` answer, used to branch and to show the email. */
  readonly peek = this._peek.asReadonly();

  setToken(token: string): void {
    this._token.set(token);
  }

  setPeek(peek: InvitationPeek | null): void {
    this._peek.set(peek);
  }

  clear(): void {
    this._token.set(null);
    this._peek.set(null);
  }
}
