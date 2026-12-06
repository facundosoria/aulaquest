import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, UrlTree } from '@angular/router';

import { canCreatePostGuard } from './can-create-post.guard';
import { CohortMe, CohortPermissions } from './community.models';
import { CommunityStore } from './community.store';

const mockPermissions = (canCreatePosts: boolean): CohortPermissions => ({
  canCreatePosts,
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
});

const mockMe = (cohortId: string, canCreatePosts: boolean, isReadOnly = false): CohortMe => ({
  userId: 'user-1',
  cohortId,
  cohortRole: 'STUDENT',
  isCohortModerator: false,
  isReadOnly,
  permissions: mockPermissions(canCreatePosts),
});

describe('canCreatePostGuard', () => {
  let store: CommunityStore;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [CommunityStore],
    });
    store = TestBed.inject(CommunityStore);
  });

  it('allows access when canCreatePosts is true', () => {
    store.setCohortId('cohort-123');
    store.setMe(mockMe('cohort-123', true));

    const route = new ActivatedRouteSnapshot();
    const result = TestBed.runInInjectionContext(() => canCreatePostGuard(route, {} as never));

    expect(result).toBe(true);
  });

  it('redirects to cohort community when canCreatePosts is false', () => {
    store.setCohortId('cohort-123');
    store.setMe(mockMe('cohort-123', false));

    const route = new ActivatedRouteSnapshot();
    const result = TestBed.runInInjectionContext(() => canCreatePostGuard(route, {} as never));

    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe('/courses/cohort-123/community');
  });

  it('redirects when community is read-only even if permission flag is true', () => {
    store.setCohortId('cohort-456');
    store.setMe(mockMe('cohort-456', true, true));

    const route = new ActivatedRouteSnapshot();
    const result = TestBed.runInInjectionContext(() => canCreatePostGuard(route, {} as never));

    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe('/courses/cohort-456/community');
  });
});
