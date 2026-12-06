import {
  computed,
  DestroyRef,
  effect,
  inject,
  Injectable,
  Injector,
  linkedSignal,
  signal,
} from '@angular/core';
import { HttpContext } from '@angular/common/http';

import { Observable, finalize, of, shareReplay } from 'rxjs';

import { HttpGenericService } from '../http/http-generic.service';
import { API } from '../config/api.config';
import { REQUEST_SESSION_NAMESPACE } from '../interceptors/auth-context.tokens';
import { TokenStoreService } from './token-store.service';

export type CapabilityLoadState = 'loading' | 'ready' | 'error';

export interface UserCapabilities {
  userId: string;
  organizationId: string | null;
  version: number;
  permissions: readonly string[];
}

interface SessionIdentity {
  key: string;
  userId: string;
  organizationId: string | null;
}

const CAPABILITIES_TTL_MS = 55_000;
const FORBIDDEN_REFRESH_DEDUPE_MS = 2_000;

function record(value: unknown): Record<string, unknown> | null {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

function field(value: Record<string, unknown>, camel: string, snake: string): unknown {
  return camel in value ? value[camel] : value[snake];
}

/** Parses the endpoint's direct contract and the standard `{ data }` API envelope. */
export function parseUserCapabilities(value: unknown): UserCapabilities {
  const outer = record(value);
  const body = record(outer?.['data']) ?? outer;
  if (!body) throw new Error('Capabilities response must be an object.');

  const userId = field(body, 'userId', 'user_id');
  const organizationId = field(body, 'organizationId', 'organization_id');
  const version = body['version'];
  const permissions = body['permissions'];

  if (
    typeof userId !== 'string' ||
    (organizationId !== null && typeof organizationId !== 'string') ||
    !Number.isSafeInteger(version) ||
    (version as number) < 0 ||
    !Array.isArray(permissions) ||
    !permissions.every(permission => typeof permission === 'string')
  ) {
    throw new Error('Capabilities response does not match the Users contract.');
  }

  return {
    userId,
    organizationId,
    version: version as number,
    permissions,
  };
}

/** Keeps effective permissions in memory and refreshes them when the account scope changes. */
@Injectable({ providedIn: 'root' })
export class UserCapabilitiesService {
  private readonly http = inject(HttpGenericService);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly sessionTrackingEnabled = signal(false);
  private readonly refreshGeneration = signal(0);
  private readonly requestedIdentity = signal<SessionIdentity | null>(null);
  private readonly loadedGeneration = signal(-1);
  private readonly failedGeneration = signal(-1);

  private readonly identity = computed<SessionIdentity | null>(() => {
    if (!this.sessionTrackingEnabled()) return null;
    if (!this.tokenStore.isAuthenticated()) return null;
    const userId = this.tokenStore.userId();
    if (!userId) return null;
    const organizationId = this.tokenStore.organizationId() ?? null;
    return {
      userId,
      organizationId,
      key: `${organizationId ?? 'platform'}:${userId}`,
    };
  });

  // The guards read a failed snapshot as a denial and redirect without a word, and `can()` hides
  // what it guards. error-toast-exempt: the global toast is the one notice of that failure.
  private readonly resource = this.http.resource<UserCapabilities>(
    () => {
      this.refreshGeneration();
      const identity = this.requestedIdentity();
      // Session restoration can finish while the router still shows the other namespace.
      return identity
        ? {
            url: API.meCapabilities,
            context: new HttpContext().set(
              REQUEST_SESSION_NAMESPACE,
              identity.organizationId === null ? 'platform' : 'organization',
            ),
          }
        : undefined;
    },
    { parse: parseUserCapabilities },
  );

  private readonly currentValue = linkedSignal<SessionIdentity | null, UserCapabilities | null>({
    source: () => this.identity(),
    computation: (identity, previous) => {
      if (!identity) return null;
      const matches = (value: UserCapabilities | null | undefined): value is UserCapabilities =>
        value?.userId === identity.userId && value.organizationId === identity.organizationId;
      if (this.resource.hasValue()) {
        const value = this.resource.value();
        return matches(value) ? value : null;
      }
      // Keep the snapshot only while a request is in flight; a failed or idle resource must
      // not keep granting permissions that the server may have revoked.
      const status = this.resource.status();
      return (status === 'loading' || status === 'reloading') && matches(previous?.value)
        ? previous.value
        : null;
    },
  });

  readonly state = computed<CapabilityLoadState>(() => {
    const identity = this.identity();
    if (!identity) return 'error';
    if (
      this.resource.status() === 'error' &&
      this.failedGeneration() === this.refreshGeneration()
    ) {
      return 'error';
    }
    return this.currentValue() ? 'ready' : 'loading';
  });

  readonly permissions = computed<ReadonlySet<string>>(
    () => new Set(this.state() === 'ready' ? (this.currentValue()?.permissions ?? []) : []),
  );

  private activeRefresh$: Observable<CapabilityLoadState> | null = null;
  private activeRefreshIdentity: string | null = null;
  private loadedAt = 0;
  private observedIdentity: string | null = null;
  private observedGeneration = -1;
  private requestStartedIdentity: string | null = null;
  private requestStartedGeneration = -1;
  private expiryTimer: ReturnType<typeof setTimeout> | null = null;
  private mutationTimer: ReturnType<typeof setTimeout> | null = null;
  private lastForbiddenIdentity: string | null = null;
  private lastForbiddenAt = 0;

  constructor() {
    effect(
      () => {
        const identity = this.identity();
        const state = this.state();
        if (identity?.key !== this.observedIdentity) {
          this.observedIdentity = identity?.key ?? null;
          this.loadedAt = 0;
          this.observedGeneration = -1;
          this.requestStartedIdentity = null;
          this.requestStartedGeneration = -1;
          this.loadedGeneration.set(-1);
          this.failedGeneration.set(-1);
          this.clearExpiryTimer();
          this.requestedIdentity.set(identity);
        }
        const generation = this.refreshGeneration();
        const resourceStatus = this.resource.status();
        if (resourceStatus === 'loading' || resourceStatus === 'reloading') {
          this.requestStartedIdentity = identity?.key ?? null;
          this.requestStartedGeneration = generation;
          this.loadedGeneration.set(-1);
          this.failedGeneration.set(-1);
        } else if (
          resourceStatus === 'error' &&
          identity?.key === this.requestStartedIdentity &&
          generation === this.requestStartedGeneration
        ) {
          this.failedGeneration.set(generation);
        } else if (identity && this.currentValue()) {
          this.loadedGeneration.set(generation);
        }
        if (!identity || state !== 'ready' || generation === this.observedGeneration) return;
        this.observedGeneration = generation;
        this.loadedAt = Date.now();
        this.scheduleExpiry(identity.key);
      },
      { injector: this.injector },
    );

    if (typeof window !== 'undefined') {
      window.addEventListener('focus', this.handleFocus);
    }
    this.destroyRef.onDestroy(() => {
      if (typeof window !== 'undefined') {
        window.removeEventListener('focus', this.handleFocus);
      }
      this.clearExpiryTimer();
      if (this.mutationTimer) clearTimeout(this.mutationTimer);
      this.mutationTimer = null;
    });
  }

  /** Begins capability refreshes after authentication has populated the session claims. */
  sessionEstablished(): void {
    this.sessionTrackingEnabled.set(true);
    this.ensureLoaded().subscribe();
  }

  /** Drops the snapshot and stops session refreshes as authentication ends. */
  clearSession(): void {
    this.sessionTrackingEnabled.set(false);
    this.requestedIdentity.set(null);
    this.refreshGeneration.update(generation => generation + 1);
    this.loadedGeneration.set(-1);
    this.failedGeneration.set(-1);
    this.observedIdentity = null;
    this.observedGeneration = -1;
    this.loadedAt = 0;
    this.lastForbiddenIdentity = null;
    this.lastForbiddenAt = 0;
    this.clearExpiryTimer();
    if (this.mutationTimer) clearTimeout(this.mutationTimer);
    this.mutationTimer = null;
  }

  /** Resolves after the first load, or reuses an in-flight request shared by all guards. */
  ensureLoaded(): Observable<CapabilityLoadState> {
    return this.refresh(false);
  }

  /** Starts one request when needed; simultaneous refresh triggers share its result. */
  refresh(force: boolean): Observable<CapabilityLoadState> {
    const identity = this.identity();
    if (!identity) return of('error');
    if (!force && this.state() === 'ready' && !this.isStale()) return of('ready');
    if (this.activeRefresh$ && this.activeRefreshIdentity === identity.key) {
      return this.activeRefresh$;
    }

    const request$ = new Observable<CapabilityLoadState>(subscriber => {
      const requestStarted = {
        value: this.resource.status() === 'loading' || this.resource.status() === 'reloading',
      };
      const generation = this.refreshGeneration();
      if (!requestStarted.value) {
        this.failedGeneration.set(-1);
        this.requestStartedIdentity = identity.key;
        this.requestStartedGeneration = generation + 1;
        this.refreshGeneration.set(generation + 1);
        requestStarted.value = true;
      } else {
        this.requestStartedIdentity = identity.key;
        this.requestStartedGeneration = generation;
      }

      const stateEffect = effect(
        () => {
          if (this.identity()?.key !== identity.key) {
            subscriber.next('error');
            subscriber.complete();
            return;
          }
          const resourceStatus = this.resource.status();
          if (resourceStatus === 'loading' || resourceStatus === 'reloading') {
            requestStarted.value = true;
          }
          if (!requestStarted.value) return;
          const generation = this.refreshGeneration();
          if (
            resourceStatus === 'error' &&
            identity.key === this.requestStartedIdentity &&
            generation === this.requestStartedGeneration
          ) {
            this.failedGeneration.set(generation);
          }
          const state = this.state();
          if (
            (state === 'ready' && this.loadedGeneration() === generation) ||
            (state === 'error' && this.failedGeneration() === generation)
          ) {
            subscriber.next(state);
            subscriber.complete();
          }
        },
        { injector: this.injector },
      );

      return (): void => stateEffect.destroy();
    }).pipe(
      finalize(() => {
        if (this.activeRefresh$ === request$) {
          this.activeRefresh$ = null;
          this.activeRefreshIdentity = null;
        }
      }),
      shareReplay({ bufferSize: 1, refCount: true }),
    );
    this.activeRefresh$ = request$;
    this.activeRefreshIdentity = identity.key;
    return request$;
  }

  /** Checks the short cache on focus and after the expiration timer fires. */
  refreshIfStale(): void {
    if (this.state() !== 'ready' || this.isStale()) {
      this.refresh(true).subscribe();
    }
  }

  /** Refreshes after a Users mutation without replaying or changing that mutation. */
  refreshAfterMutation(): void {
    if (!this.identity()) return;
    if (this.mutationTimer) clearTimeout(this.mutationTimer);
    this.mutationTimer = setTimeout(() => {
      this.mutationTimer = null;
      this.refresh(true).subscribe();
    }, 0);
  }

  /** A 403 refreshes the capability snapshot once and leaves the original request untouched. */
  refreshAfterForbidden(): void {
    const identity = this.identity();
    if (!identity) return;
    const now = Date.now();
    if (
      this.lastForbiddenIdentity === identity.key &&
      now - this.lastForbiddenAt < FORBIDDEN_REFRESH_DEDUPE_MS
    ) {
      return;
    }
    this.lastForbiddenIdentity = identity.key;
    this.lastForbiddenAt = now;
    this.refresh(true).subscribe();
  }

  has(permission: string): boolean {
    return this.state() === 'ready' && this.permissions().has(permission);
  }

  private readonly handleFocus = (): void => this.refreshIfStale();

  private isStale(): boolean {
    return this.loadedAt === 0 || Date.now() - this.loadedAt >= CAPABILITIES_TTL_MS;
  }

  private scheduleExpiry(identityKey: string): void {
    this.clearExpiryTimer();
    this.expiryTimer = setTimeout(() => {
      this.expiryTimer = null;
      if (this.identity()?.key === identityKey) this.refresh(true).subscribe();
    }, CAPABILITIES_TTL_MS);
  }

  private clearExpiryTimer(): void {
    if (this.expiryTimer) clearTimeout(this.expiryTimer);
    this.expiryTimer = null;
  }
}
