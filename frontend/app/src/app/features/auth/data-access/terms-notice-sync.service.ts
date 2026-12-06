import { Injectable, inject, signal } from '@angular/core';

import { AuthService } from '../../../core/auth/auth.service';
import { MeResponse } from '../../../core/models/auth.model';
import { TokenStoreService } from '../../../core/services/token-store.service';

/** Options of {@link TermsNoticeSyncService.check}. */
export interface TermsCheckOptions {
  /**
   * The caller itself just changed the terms state (dismissed, accepted, withdrew) and already
   * updated its own screen: align the dots with the server, but do not tell screens to reload.
   */
  own?: boolean;
}

/**
 * Keeps the "there is news in the terms" notice fresh while the app stays open.
 *
 * The flag lives in the session claims, which are only read at login / refresh, so an admin
 * scheduling a version would otherwise reach nobody until they reload. The shell calls
 * {@link check} when it starts, when the live notifications stream (re)connects and when a terms
 * notice arrives on it. Each answer is reduced to a snapshot of what the notice is about
 * (the announced version and its revision, a pending cancellation, what the account dismissed or
 * pre-accepted). The revision matters because an admin can cancel, edit and schedule the same code
 * again between two reads, which changes nothing else for an account that dismissed nothing:
 * the flag alone is not enough, because a cancelled launch that is relaunched under the same
 * code leaves it at `true` while everything behind it changed. When the snapshot changes, the
 * claim is aligned (the dots follow) and {@link serverChanges} ticks, so a screen showing the
 * terms can read its own data again.
 */
@Injectable({ providedIn: 'root' })
export class TermsNoticeSyncService {
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);

  private readonly changes = signal(0);
  /** Counts the times the server's terms state changed behind the user; screens react, never reset. */
  readonly serverChanges = this.changes.asReadonly();

  private baseline: string | null = null;
  /** The part of the snapshot only an admin can move: the announced version and its revision. */
  private baselineAdmin: string | null = null;
  /** Whose answers the baseline is made of: a different account starts from scratch. */
  private baselineUser: string | null = null;
  private checking = false;
  /** A check asked for while another one ran; `own` stays true only if every request was own. */
  private queued: { own: boolean } | null = null;

  /**
   * Reads `/me` and aligns the terms notice with it. A failed read changes nothing (and shows no
   * error toast: it runs in the background). A request that arrives while a read is running is
   * served right after it, so an answer that predates the caller's own change is never the last.
   */
  check(options: TermsCheckOptions = {}): void {
    const own = options.own ?? false;
    if (this.checking) {
      this.queued = { own: this.queued ? this.queued.own && own : own };
      return;
    }
    this.checking = true;
    const requestedFor = this.tokenStore.userId();
    // error-toast-exempt: a background read; a failure changes nothing, the next check retries.
    this.auth.me({ silent: true }).subscribe({
      next: me => {
        // The session changed hands while the read was in flight: that answer is not for this one.
        if (requestedFor === this.tokenStore.userId()) this.apply(me, own);
        this.finish();
      },
      error: () => this.finish(),
    });
  }

  private apply(me: MeResponse, own: boolean): void {
    const user = this.tokenStore.userId();
    if (user !== this.baselineUser) {
      this.baseline = null;
      this.baselineAdmin = null;
      this.baselineUser = user;
    }
    // The re-acceptance requirement also comes from the server, not from what a button assumed.
    const required = me.termsReacceptanceRequired ?? false;
    if (required !== this.tokenStore.termsReacceptanceRequired()) {
      this.tokenStore.patchClaims({ termsReacceptanceRequired: required });
    }
    const next = me.newerTermsAvailable ?? false;
    const flagChanged = next !== this.tokenStore.newerTermsAvailable();
    if (flagChanged) this.tokenStore.patchClaims({ newerTermsAvailable: next });

    const snapshot = JSON.stringify([
      next,
      me.scheduledTermsVersion ?? null,
      me.scheduledTermsRevision ?? null,
      me.cancelledTermsVersion ?? null,
      me.termsLastSeenVersion ?? null,
      me.preAcceptedTermsVersion ?? null,
      me.currentTermsVersion ?? null,
    ]);
    // What the caller's own action can move (dismissal, pre-acceptance, the flag) is told apart
    // from what only an admin moves: a relaunch landing during the caller's action still counts.
    const adminPart = JSON.stringify([
      me.scheduledTermsVersion ?? null,
      me.scheduledTermsRevision ?? null,
      me.currentTermsVersion ?? null,
    ]);
    const known = this.baseline !== null;
    const changed = snapshot !== this.baseline;
    const adminChanged = adminPart !== this.baselineAdmin;
    this.baseline = snapshot;
    this.baselineAdmin = adminPart;
    // The first read only records where things stand; the claim may still need aligning.
    const reload = known ? (own ? adminChanged : changed) : !own && flagChanged;
    if (reload) this.changes.update(count => count + 1);
  }

  private finish(): void {
    this.checking = false;
    const next = this.queued;
    this.queued = null;
    if (next) this.check(next);
  }
}
