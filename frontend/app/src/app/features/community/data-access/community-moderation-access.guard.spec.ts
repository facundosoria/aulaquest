import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, DefaultUrlSerializer, Router, UrlTree } from '@angular/router';
import { Observable, firstValueFrom, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { LoggerService } from '../../../core/logger/logger.service';
import { communityModerationAccessGuard } from './community-moderation-access.guard';
import { CohortCommunity, CohortMe, CohortPermissions } from './community.models';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';

const COHORT_ID = '11111111-2222-3333-4444-555555555555';

const me = (granted: Partial<CohortPermissions>): CohortMe => ({
  userId: 'u-1',
  cohortId: COHORT_ID,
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
    ...granted,
  },
});

const community: CohortCommunity = {
  id: 'comm-1',
  cohortId: COHORT_ID,
  courseBaseId: 'base-1',
  name: 'Comunidad',
  status: 'ACTIVE',
  createdAt: '2026-10-19T00:00:00Z',
  archivedAt: null,
};

describe('communityModerationAccessGuard', () => {
  let loadCohortData: ReturnType<typeof vi.fn>;

  const route = {
    paramMap: { get: (param: string) => (param === 'cohortId' ? COHORT_ID : null) },
    queryParamMap: { get: () => null },
    parent: null,
  } as unknown as ActivatedRouteSnapshot;

  const run = (): Observable<boolean | UrlTree> =>
    TestBed.runInInjectionContext(() =>
      communityModerationAccessGuard(route, {} as never),
    ) as Observable<boolean | UrlTree>;

  beforeEach(() => {
    loadCohortData = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        CommunityStore,
        { provide: CommunityService, useValue: { loadCohortData } },
        {
          provide: Router,
          useValue: { parseUrl: (url: string): UrlTree => new DefaultUrlSerializer().parse(url) },
        },
        { provide: LoggerService, useValue: { info: vi.fn(), warn: vi.fn(), error: vi.fn() } },
      ],
    });
  });

  it('opens for a caller who can manage reports', async () => {
    loadCohortData.mockReturnValue(
      of({ me: me({ canManageReports: true }), community, forums: [] }),
    );

    expect(await firstValueFrom(run())).toBe(true);
  });

  it('sends a plain student to the access-denied view marked as a moderation denial', async () => {
    loadCohortData.mockReturnValue(of({ me: me({}), community, forums: [] }));

    const result = (await firstValueFrom(run())) as UrlTree;

    expect(new DefaultUrlSerializer().serialize(result)).toBe(
      `/courses/${COHORT_ID}/community/access-denied?reason=moderation`,
    );
  });

  it('keeps the generic access-denied redirect unmarked when the cohort access is forbidden', async () => {
    loadCohortData.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

    const result = (await firstValueFrom(run())) as UrlTree;

    expect(new DefaultUrlSerializer().serialize(result)).toBe(
      `/courses/${COHORT_ID}/community/access-denied`,
    );
  });
});
