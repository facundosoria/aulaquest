import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRouteSnapshot, Router, UrlTree } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { LoggerService } from '../../../core/logger/logger.service';
import { communityAccessGuard } from './community-access.guard';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import { CohortCommunity, CohortMe, Forum } from './community.models';

describe('communityAccessGuard', () => {
  let communityServiceMock: {
    loadCohortData: ReturnType<typeof vi.fn>;
  };
  let communityStore: CommunityStore;
  let routerMock: { parseUrl: ReturnType<typeof vi.fn> };
  let loggerMock: {
    info: ReturnType<typeof vi.fn>;
    warn: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
  };

  const mockCohortId = '11111111-2222-3333-4444-555555555555';

  const mockMe: CohortMe = {
    userId: 'u-1',
    cohortId: mockCohortId,
    cohortRole: 'STUDENT',
    isCohortModerator: false,
    isReadOnly: false,
    permissions: {
      canCreatePosts: true,
      canReply: true,
      canVote: true,
      canEditTagsAndTitles: false,
      canCloseQuestions: false,
      canMarkDuplicates: false,
      canHideContent: false,
      canManageReports: false,
      canValidateOfficially: false,
      canLockPosts: false,
      canFeaturePosts: false,
      canAssignModerators: false,
      canViewAudit: false,
      canCreateForums: false,
    },
  };

  const mockCommunity: CohortCommunity = {
    id: 'comm-1',
    cohortId: mockCohortId,
    courseBaseId: 'base-1',
    name: 'Comunidad Programación IV',
    status: 'ACTIVE',
    createdAt: '2026-10-19T00:00:00Z',
    archivedAt: null,
  };

  const mockForums: Forum[] = [
    {
      id: 'f-1',
      cohortId: mockCohortId,
      title: 'General',
      description: null,
      displayOrder: 1,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-2',
      cohortId: mockCohortId,
      title: 'Dudas',
      description: null,
      displayOrder: 2,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-archived',
      cohortId: mockCohortId,
      title: 'Archivado',
      description: null,
      displayOrder: 0,
      isOfficial: true,
      isArchived: true,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
  ];

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  beforeEach(() => {
    communityServiceMock = {
      loadCohortData: vi.fn(),
    };

    routerMock = {
      parseUrl: vi.fn((url: string) => ({ url }) as unknown as UrlTree),
    };

    loggerMock = {
      info: vi.fn(),
      warn: vi.fn(),
      error: vi.fn(),
    };

    TestBed.configureTestingModule({
      providers: [
        CommunityStore,
        { provide: CommunityService, useValue: communityServiceMock },
        { provide: Router, useValue: routerMock },
        { provide: LoggerService, useValue: loggerMock },
      ],
    });

    communityStore = TestBed.inject(CommunityStore);
  });

  function executeGuard(routeSnapshot: ActivatedRouteSnapshot): Observable<boolean | UrlTree> {
    return TestBed.runInInjectionContext(() =>
      communityAccessGuard(routeSnapshot, {} as never),
    ) as Observable<boolean | UrlTree>;
  }

  it('allows access and populates store when user is an authorized member', () => {
    communityServiceMock.loadCohortData.mockReturnValue(
      of({ me: mockMe, community: mockCommunity, forums: mockForums }),
    );

    const route = {
      paramMap: {
        get: (param: string) => (param === 'cohortId' ? mockCohortId : null),
      },
      queryParamMap: {
        get: () => null,
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    let allowed: boolean | UrlTree | undefined;
    executeGuard(route).subscribe(result => (allowed = result));

    expect(allowed).toBe(true);
    expect(communityStore.currentCohortId()).toBe(mockCohortId);
    expect(communityStore.community()).toEqual(mockCommunity);
    expect(communityStore.me()).toEqual(mockMe);
    expect(communityStore.forums()).toEqual(mockForums);
    expect(communityStore.selectedForumId()).toBeNull();
  });

  it('reads ?foro= query param on entry and selects that forum if active', () => {
    communityServiceMock.loadCohortData.mockReturnValue(
      of({ me: mockMe, community: mockCommunity, forums: mockForums }),
    );

    const route = {
      paramMap: {
        get: (param: string) => (param === 'cohortId' ? mockCohortId : null),
      },
      queryParamMap: {
        get: (param: string) => (param === 'foro' ? 'f-2' : null),
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    executeGuard(route).subscribe();

    expect(communityStore.selectedForumId()).toBe('f-2');
  });

  it('selects an archived forum when ?foro= points to it, since archived forums are readable', () => {
    communityServiceMock.loadCohortData.mockReturnValue(
      of({ me: mockMe, community: mockCommunity, forums: mockForums }),
    );

    const routeArchived = {
      paramMap: {
        get: (param: string) => (param === 'cohortId' ? mockCohortId : null),
      },
      queryParamMap: {
        get: (param: string) => (param === 'foro' ? 'f-archived' : null),
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    executeGuard(routeArchived).subscribe();

    expect(communityStore.selectedForumId()).toBe('f-archived');
  });

  it('defaults to all forums (null) when ?foro= does not exist', () => {
    communityServiceMock.loadCohortData.mockReturnValue(
      of({ me: mockMe, community: mockCommunity, forums: mockForums }),
    );

    const routeInvalid = {
      paramMap: {
        get: (param: string) => (param === 'cohortId' ? mockCohortId : null),
      },
      queryParamMap: {
        get: (param: string) => (param === 'foro' ? 'unknown-id' : null),
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    executeGuard(routeInvalid).subscribe();

    expect(communityStore.selectedForumId()).toBeNull();
  });

  it('redirects to access-denied when backend returns 403 Forbidden', () => {
    const error403 = new HttpErrorResponse({ status: 403, statusText: 'Forbidden' });
    communityServiceMock.loadCohortData.mockReturnValue(throwError(() => error403));

    const route = {
      paramMap: {
        get: (param: string) => (param === 'cohortId' ? mockCohortId : null),
      },
      queryParamMap: {
        get: () => null,
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    let result: boolean | UrlTree | undefined;
    executeGuard(route).subscribe(res => (result = res));

    expect(routerMock.parseUrl).toHaveBeenCalledWith(
      `/courses/${mockCohortId}/community/access-denied`,
    );
    expect(result).toEqual({ url: `/courses/${mockCohortId}/community/access-denied` });
  });

  it('redirects to /courses when cohortId is missing', () => {
    const route = {
      paramMap: {
        get: () => null,
      },
      queryParamMap: {
        get: () => null,
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    let result: boolean | UrlTree | undefined;
    executeGuard(route).subscribe(res => (result = res));

    expect(routerMock.parseUrl).toHaveBeenCalledWith('/courses');
    expect(result).toEqual({ url: '/courses' });
    expect(loggerMock.warn).toHaveBeenCalled();
  });

  it('resets store when entering a different cohort', () => {
    communityStore.setCohortId('different-cohort');
    communityStore.setSelectedForumId('forum-xyz');

    communityServiceMock.loadCohortData.mockReturnValue(
      of({ me: mockMe, community: mockCommunity, forums: mockForums }),
    );

    const route = {
      paramMap: {
        get: (param: string) => (param === 'cohortId' ? mockCohortId : null),
      },
      queryParamMap: {
        get: () => null,
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    executeGuard(route).subscribe();

    expect(communityStore.currentCohortId()).toBe(mockCohortId);
  });

  it('allows navigation and sets error signal on store when backend returns 500 or network error', () => {
    const error500 = new HttpErrorResponse({ status: 500, statusText: 'Internal Server Error' });
    communityServiceMock.loadCohortData.mockReturnValue(throwError(() => error500));

    const route = {
      paramMap: {
        get: (param: string) => (param === 'cohortId' ? mockCohortId : null),
      },
      queryParamMap: {
        get: () => null,
      },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;

    let allowed: boolean | UrlTree | undefined;
    executeGuard(route).subscribe(res => (allowed = res));

    expect(allowed).toBe(true);
    expect(communityStore.error()).toBe('community.errorState');
  });
});
