import { Injectable, signal } from '@angular/core';

/** Why a person's session was lost when the app started. */
export type SessionLossReason = 'session-expired' | 'session-restore-failed' | 'account-suspended';

/**
 * Carries the loss of a session at app boot to the screen that can explain it. `AuthService` sets
 * it, `authGuard` puts it in the `reason` of the login redirect and the login page shows it as a
 * banner, so the person gets one message instead of a toast followed by a banner.
 */
@Injectable({ providedIn: 'root' })
export class SessionNoticeService {
  readonly lossReason = signal<SessionLossReason | null>(null);
}
