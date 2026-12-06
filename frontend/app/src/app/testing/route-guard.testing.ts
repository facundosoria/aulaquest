import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { CanMatchFn, GuardResult, MaybeAsync, PartialMatchRouteSnapshot } from '@angular/router';

import { Role } from '../core/models/auth.model';

/** Test helper: a `TokenStoreService` stand-in whose role and session the spec sets. */
export interface FakeTokenStore {
  readonly role: WritableSignal<Role | undefined>;
  readonly authenticated: WritableSignal<boolean>;
  isAuthenticated(): boolean;
  hasAnyRole(allowed: Role[]): boolean;
  /** An organization session: platform sessions (null) are denied every organization capability. */
  organizationId(): string | null;
}

/** Test helper: builds a token store with no role and no session, inside an organization. */
export function fakeTokenStore(): FakeTokenStore {
  const role = signal<Role | undefined>(undefined);
  const authenticated = signal(false);
  return {
    role,
    authenticated,
    isAuthenticated: (): boolean => authenticated(),
    hasAnyRole: (allowed: Role[]): boolean => {
      const current = role();
      return current !== undefined && allowed.includes(current);
    },
    organizationId: (): string | null => 'org-1',
  };
}

/** Test helper: runs a functional `canMatch` guard of a route inside the TestBed injector. */
export function runCanMatchGuard(candidate: unknown): MaybeAsync<GuardResult> {
  if (typeof candidate !== 'function') throw new Error('Expected a functional canMatch guard');
  const guard = candidate as CanMatchFn;
  return TestBed.runInInjectionContext(() => guard({}, [], {} as PartialMatchRouteSnapshot));
}
