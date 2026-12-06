import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import type { MascotKind } from '../mascot/mascot.models';
import { SessionNamespace, sessionNamespaceFromLocation } from '../auth/auth-navigation.util';
import { MeResponse, Role, SessionClaims } from '../models/auth.model';
import { organizationLoginTree } from '../organization/organization-route.util';

const BROADCAST_CHANNEL_NAME = 'fu-auth';
const SESSION_CLEARED = 'session-cleared';
const SESSION_CHANGED = 'session-changed';
/**
 * Browser-local hint about whether the HttpOnly session cookies are worth trying at boot. It is not
 * a credential and carries no data: '1' = a session was established here, '0' = the server said
 * there is none (or the user signed out), absent = never decided (fresh browser, or a session
 * created before the hint existed). It is the one reviewed exception to FORBIDDEN #10 (AGENTS.md),
 * allowed only because it is a data-less flag. Do not store anything else auth-related here.
 *
 * There is one hint per namespace (`:platform`, `:organization`): a browser can hold a platform
 * session in one tab and an organization session in another, and signing out of one must not make
 * the boot of the other skip `GET /me`. The old single key is never read (it cannot say which
 * namespace answered) and is deleted as soon as a namespaced hint is written.
 *
 * MIGRATION: everything that depends on where this lives is `sessionHint()` and
 * `writeSessionHint()`. If the gateway ever sends a presence cookie (non-HttpOnly, same expiry as
 * the refresh cookie), read it in `sessionHint()`, delete `writeSessionHint()` and its callers,
 * and drop the eslint-disable in it plus the exception in AGENTS.md #10.
 */
const SESSION_HINT_KEY = 'fu-session-hint';
const SESSION_HINT_KEYS: Readonly<Record<SessionNamespace, string>> = {
  platform: `${SESSION_HINT_KEY}:platform`,
  organization: `${SESSION_HINT_KEY}:organization`,
};

/** What the browser knows before asking the server: see SESSION_HINT_KEY. */
export type SessionHint = 'signed-in' | 'signed-out' | 'unknown';

function claimsFromMe(me: MeResponse): SessionClaims {
  return {
    sub: me.id,
    roles: [me.role],
    est: me.accountStatus,
    pwd: me.mustChangePassword,
    onb: me.firstLogin,
    organizationId: me.organizationId,
    organizationSlug: me.organizationSlug ?? null,
    // An account that never accepted any version (the bootstrap and recovered ADMIN, DEC-T08) has
    // `termsVersion: null`. The backend blocks it on every route but the terms one, while it
    // reports no re-acceptance: without this it would reach the onboarding first, whose last
    // step is refused (terms-pending) and has to be done twice. With no active version there is
    // nothing to accept, so the flag stays down instead of trapping the account on the terms page.
    // The claim also covers a first acceptance: read it as "owes the terms", not only "re-accept".
    termsReacceptanceRequired:
      (me.termsReacceptanceRequired ?? false) ||
      (me.termsVersion === null && me.currentTermsVersion != null),
    newerTermsAvailable: me.newerTermsAvailable ?? false,
    termsEnforcementDate: me.currentTermsEnforcementDate ?? null,
    gitLinkRequired: me.gitLinkRequired ?? true,
    mascot: me.mascot ?? 'NONE',
  };
}

/**
 * In-memory session state — never persisted (the only thing kept in the browser is the
 * SESSION_HINT_KEY flag, which is not a credential). Tokens travel in HttpOnly
 * cookies (fu_at/fu_rt): the browser attaches them on every request and JS
 * can't read, write or delete them. There's nothing to store here and no JWT
 * to decode.
 *
 * Consequence: on page reload there's no synchronous way to know whether
 * there's a session — the server has to be asked (GET /api/users/me).
 * AuthService.restoreSessionOnBoot() does that on app boot (see app.config.ts), skipping the
 * request only when sessionHint() says the server already answered "no session" here.
 *
 * Gate claims (est/pwd/onb) reflect the state as of the last call to /me
 * (login, refresh, or the bootstrap), not necessarily the current instant —
 * the backend is what actually enforces it on every request. patchClaims()
 * still exists for the same optimistic shortcut as always: reflect in the UI
 * that onboarding finished without waiting for a round-trip.
 *
 * With no more localStorage there's no `storage` event to sync tabs: without
 * this, logging out in tab A leaves tab B showing the logged-in UI until it
 * fires a request and gets a 401 back. clear() notifies the other tabs of the
 * same origin over BroadcastChannel so they find out immediately — see
 * clearRemote().
 */
@Injectable({ providedIn: 'root' })
export class TokenStoreService {
  private readonly router = inject(Router, { optional: true });
  private readonly channel =
    typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel(BROADCAST_CHANNEL_NAME) : null;

  private readonly _claims = signal<SessionClaims | null>(null);
  private readonly _authenticated = signal(false);
  private readonly _scopeRevision = signal(0);
  private remoteSessionCleanup: (() => void) | null = null;
  private lastOrganizationSlug: string | null = null;

  readonly claims = this._claims.asReadonly();
  readonly isAuthenticated = this._authenticated.asReadonly();
  readonly scopeRevision = this._scopeRevision.asReadonly();

  readonly roles = computed<Role[]>(() => this._claims()?.roles ?? []);
  readonly isAdmin = computed(() => this.roles().includes('ADMIN'));
  readonly accountStatus = computed(() => this._claims()?.est ?? null);
  readonly mustChangePassword = computed(() => this._claims()?.pwd ?? false);
  readonly onboardingPending = computed(() => this._claims()?.onb ?? false);
  readonly gitLinkRequired = computed(() => this._claims()?.gitLinkRequired ?? true);
  readonly mascot = computed<MascotKind>(() => this._claims()?.mascot ?? 'NONE');
  readonly userId = computed(() => this._claims()?.sub ?? null);
  readonly organizationId = computed(() => this._claims()?.organizationId);
  readonly organizationSlug = computed(() => this._claims()?.organizationSlug ?? null);
  readonly termsReacceptanceRequired = computed(
    () => this._claims()?.termsReacceptanceRequired ?? false,
  );
  readonly newerTermsAvailable = computed(() => this._claims()?.newerTermsAvailable ?? false);
  /**
   * A newer terms version is waiting that this account neither accepted nor dismissed, and
   * nothing blocks it yet (a blocked account is sent to the gate instead). Drives the dots.
   */
  readonly termsNoticePending = computed(
    () => this.newerTermsAvailable() && !this.termsReacceptanceRequired(),
  );
  readonly termsEnforcementDate = computed(() => this._claims()?.termsEnforcementDate ?? null);

  constructor() {
    this.channel?.addEventListener('message', (event: MessageEvent) => {
      if (this.isSessionClearedMessage(event.data)) this.clearRemote();
      if (this.isSessionChangedMessage(event.data)) this.handleRemoteSessionChange(event.data);
    });
    // The root injector lives as long as the tab, so this only matters for injectors that are
    // destroyed (TestBed): a leaked channel keeps receiving the logouts of unrelated instances.
    inject(DestroyRef).onDestroy(() => this.channel?.close());
  }

  /** Registers auth-layer cleanup for remote session changes, including timers. */
  registerRemoteSessionCleanup(cleanup: () => void): void {
    this.remoteSessionCleanup = cleanup;
  }

  /** Single place where role arithmetic happens — see PermissionsService. */
  hasAnyRole(allowed: Role[]): boolean {
    return this.roles().some(role => allowed.includes(role));
  }

  /** After login, refresh, or the app bootstrap: populates the session from /me. */
  setFromMe(me: MeResponse): void {
    const claims = claimsFromMe(me);
    const namespace = namespaceOfClaims(claims);
    if (this.identityKey(this._claims()) !== this.identityKey(claims)) {
      this._scopeRevision.update(revision => revision + 1);
    }
    this._claims.set(claims);
    this._authenticated.set(true);
    this.lastOrganizationSlug = claims.organizationSlug ?? null;
    this.channel?.postMessage({
      type: SESSION_CHANGED,
      namespace,
      userId: me.id,
      organizationId: me.organizationId ?? null,
      organizationSlug: me.organizationSlug ?? null,
    });
    this.writeSessionHint(namespace, true);
  }

  /**
   * The organization slug of the last session this tab held, which survives clear(). A second
   * 401 that lands after the first one cleared the session still needs it to find the login of
   * that organization, instead of falling to the platform login on a URL with no slug.
   */
  rememberedOrganizationSlug(): string | null {
    return this.lastOrganizationSlug;
  }

  /**
   * What this browser remembers about the session of `namespace`. Only 'signed-out' lets the boot
   * skip the server: 'unknown' covers fresh browsers and sessions that predate the hint, and both
   * must ask. The legacy, namespace-less key always answers 'unknown': it cannot say which session
   * it described, and guessing would hide a valid session of the other namespace.
   */
  sessionHint(namespace: SessionNamespace): SessionHint {
    try {
      const stored = localStorage.getItem(SESSION_HINT_KEYS[namespace]);
      if (stored === '1') return 'signed-in';
      if (stored === '0') return 'signed-out';
      return 'unknown';
    } catch {
      // Storage blocked: ask the server, as before the hint existed.
      return 'unknown';
    }
  }

  /** The server answered that there is no session here: the next boot won't ask again. */
  rememberSignedOut(namespace: SessionNamespace = this.currentNamespace()): void {
    this.writeSessionHint(namespace, false);
  }

  /**
   * Marks a session as present WITHOUT waiting for /me. Needed because /me
   * can fail with a 403 gate (pending account, onboarding) for a perfectly
   * authenticated account — and authGuard, which only looks at
   * isAuthenticated(), has to let it through to /account-pending or
   * /onboarding in that case. Without this, the interceptor redirects there
   * and authGuard bounces straight back to /login, because setFromMe() was
   * never called.
   */
  markSessionEstablished(namespace: SessionNamespace = this.currentNamespace()): void {
    this._authenticated.set(true);
    this.writeSessionHint(namespace, true);
  }

  /** Partial merge with no network call — optimistic shortcut after finishing onboarding. */
  patchClaims(partial: Partial<SessionClaims>): void {
    const current = this._claims();
    if (current) {
      this._claims.set({ ...current, ...partial });
    }
  }

  /**
   * Every caller of clear() (logout, the interceptor on session-closed/
   * -superseded/not-authenticated, reLogin from account-pending, the password
   * change) already navigates to /login on its own in ITS tab — see
   * app-shell.logout(), auth.interceptor.ts, account-pending.ts,
   * change-password.ts. That's why clear() doesn't navigate: it only notifies
   * the other tabs, and clearRemote() is what does it for them.
   */
  clear(
    options: { broadcast?: boolean; keepHint?: boolean; namespace?: SessionNamespace } = {},
  ): void {
    const namespace = options.namespace ?? this.currentNamespace();
    if (this._claims() || this._authenticated()) {
      this._scopeRevision.update(revision => revision + 1);
    }
    this._claims.set(null);
    this._authenticated.set(false);
    if (!options.keepHint) this.writeSessionHint(namespace, false);
    if (options.broadcast ?? true) {
      this.channel?.postMessage({ type: SESSION_CLEARED, namespace });
    }
  }

  /** Reacts to another tab's notification: clears local state and, unlike
   * clear(), navigates — there was no request here that already sent it. */
  private clearRemote(): void {
    const currentUrl = this.router?.url ?? '';
    const slug = this.organizationSlug();
    if (this.remoteSessionCleanup) this.remoteSessionCleanup();
    else this.clear({ broadcast: false });
    if (this.router && !currentUrl.includes('/login')) {
      void this.router.navigateByUrl(
        organizationLoginTree(this.router, currentUrl, slug, 'session-closed'),
      );
    }
  }

  private isSessionClearedMessage(value: unknown): boolean {
    // A string is what a tab running the previous bundle still sends: handle it as before.
    if (value === SESSION_CLEARED) return true;
    if (typeof value !== 'object' || value === null) return false;
    const message = value as Record<string, unknown>;
    return message['type'] === SESSION_CLEARED && this.isOwnNamespace(message['namespace']);
  }

  private isSessionChangedMessage(value: unknown): value is {
    type: typeof SESSION_CHANGED;
    namespace?: SessionNamespace;
    userId: string;
    organizationId: string | null;
    organizationSlug: string | null;
  } {
    if (typeof value !== 'object' || value === null) return false;
    const message = value as Record<string, unknown>;
    return (
      message['type'] === SESSION_CHANGED &&
      typeof message['userId'] === 'string' &&
      this.isOwnNamespace(message['namespace'])
    );
  }

  /**
   * A message without a namespace predates the platform/organization split: treat it as before.
   * One that names another namespace belongs to a tab whose session is independent from this one.
   */
  private isOwnNamespace(namespace: unknown): boolean {
    if (namespace === undefined || namespace === null) return true;
    return namespace === this.currentNamespace();
  }

  /** The namespace of this tab's session; before any claims, the one named by the browser URL. */
  private currentNamespace(): SessionNamespace {
    const claims = this._claims();
    if (!claims) return sessionNamespaceFromLocation();
    return namespaceOfClaims(claims);
  }

  private handleRemoteSessionChange(message: {
    userId: string;
    organizationId: string | null;
    organizationSlug: string | null;
  }): void {
    const current = this._claims();
    if (!current && !this._authenticated()) return;
    if (
      current?.sub === message.userId &&
      (current.organizationId ?? null) === (message.organizationId ?? null) &&
      (current.organizationSlug ?? null) === (message.organizationSlug ?? null)
    ) {
      return;
    }
    if (current || this._authenticated()) {
      this._scopeRevision.update(revision => revision + 1);
      this._claims.set(null);
      this._authenticated.set(false);
    }
    if (typeof location !== 'undefined') location.reload();
  }

  private identityKey(claims: SessionClaims | null): string | null {
    return claims ? `${claims.organizationId ?? 'platform'}:${claims.sub}` : null;
  }

  private writeSessionHint(namespace: SessionNamespace, signedIn: boolean): void {
    try {
      // FORBIDDEN #10 reviewed exception (AGENTS.md): a data-less flag, no token/role/claim.
      localStorage.setItem(SESSION_HINT_KEYS[namespace], signedIn ? '1' : '0');
      // The old shared key cannot say which session it described: drop it now that both
      // namespaces are recorded separately, so no code reads it again.
      localStorage.removeItem(SESSION_HINT_KEY);
    } catch {
      /* storage blocked: the boot falls back to asking the server */
    }
  }
}

function namespaceOfClaims(claims: SessionClaims): SessionNamespace {
  return (claims.organizationId ?? null) === null ? 'platform' : 'organization';
}
