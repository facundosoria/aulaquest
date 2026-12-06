import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { firstValueFrom, isObservable, of, throwError } from 'rxjs';
import { describe, expect, it, beforeEach, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { ACCESS_DENIED_PATH } from './cohort-membership.guard';
import { CohortMembershipService } from './cohort-membership.service';
import { courseChatGuard } from './course-chat.guard';

class CohortMembershipServiceStub {
  getMembership = vi.fn().mockReturnValue(
    of({
      courseCohortId: 'cohort-100',
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    }),
  );
}

function routeSnapshotWith(params: Record<string, string>): ActivatedRouteSnapshot {
  return {
    paramMap: {
      get: (key: string) => params[key] ?? null,
    },
  } as unknown as ActivatedRouteSnapshot;
}

describe('courseChatGuard', () => {
  let tokenStore: {
    isAdmin: ReturnType<typeof signal<boolean>>;
    organizationId: ReturnType<typeof signal<string | null>>;
    userId: ReturnType<typeof signal<string | null>>;
    registerRemoteSessionCleanup: ReturnType<typeof vi.fn>;
  };
  let membershipService: CohortMembershipServiceStub;

  beforeEach(() => {
    tokenStore = {
      isAdmin: signal(false),
      organizationId: signal('org-1'),
      userId: signal('user-1'),
      registerRemoteSessionCleanup: vi.fn(),
    };
    membershipService = new CohortMembershipServiceStub();

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: TokenStoreService, useValue: tokenStore },
        { provide: CohortMembershipService, useValue: membershipService },
      ],
    });
  });

  function runGuard(params: Record<string, string>): Promise<unknown> {
    const result = TestBed.runInInjectionContext(() =>
      courseChatGuard(routeSnapshotWith(params), {} as RouterStateSnapshot),
    );
    const result$ = isObservable(result) ? result : of(result);
    return firstValueFrom(result$);
  }

  it('allows access immediately when user is an administrator (even without membership)', async () => {
    tokenStore.isAdmin.set(true);

    const result = await runGuard({ cohortId: 'cohort-any' });

    expect(result).toBe(true);
    expect(membershipService.getMembership).not.toHaveBeenCalled();
  });

  it('delegates to cohortMembershipGuard when user is not an administrator and allows access if user is member', async () => {
    tokenStore.isAdmin.set(false);

    const result = await runGuard({ cohortId: 'cohort-100' });

    expect(result).toBe(true);
    expect(membershipService.getMembership).toHaveBeenCalledWith('cohort-100');
  });

  it('delegates to cohortMembershipGuard and redirects to access-denied when user is not a member', async () => {
    tokenStore.isAdmin.set(false);
    membershipService.getMembership.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 403 })),
    );

    const result = await runGuard({ cohortId: 'cohort-100' });

    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe(ACCESS_DENIED_PATH);
  });
});
