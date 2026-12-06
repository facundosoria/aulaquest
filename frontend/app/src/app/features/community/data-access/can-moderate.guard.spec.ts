import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, UrlTree } from '@angular/router';

import { canModerateGuard } from './can-moderate.guard';
import { CohortMe, CohortPermissions } from './community.models';
import { CommunityStore } from './community.store';

const permissions = (granted: Partial<CohortPermissions>): CohortPermissions => ({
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
});

const me = (granted: Partial<CohortPermissions>): CohortMe => ({
  userId: 'user-1',
  cohortId: 'cohort-123',
  cohortRole: 'STUDENT',
  isCohortModerator: false,
  isReadOnly: false,
  permissions: permissions(granted),
});

describe('canModerateGuard', () => {
  let store: CommunityStore;

  const run = () =>
    TestBed.runInInjectionContext(() =>
      canModerateGuard(new ActivatedRouteSnapshot(), {} as never),
    );

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [CommunityStore] });
    store = TestBed.inject(CommunityStore);
    store.setCohortId('cohort-123');
  });

  it('opens for whoever manages reports', () => {
    store.setMe(me({ canManageReports: true }));

    expect(run()).toBe(true);
  });

  it('opens for whoever reads the audit', () => {
    store.setMe(me({ canViewAudit: true }));

    expect(run()).toBe(true);
  });

  it('sends a plain student to the access-denied view', () => {
    store.setMe(me({}));

    const result = run();

    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe('/courses/cohort-123/community/access-denied');
  });

  it('denies while the permissions are unknown', () => {
    expect(run()).toBeInstanceOf(UrlTree);
  });
});
