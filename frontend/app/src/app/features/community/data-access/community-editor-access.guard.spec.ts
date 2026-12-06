import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { Subject } from 'rxjs';
import { vi } from 'vitest';

import { LoggerService } from '../../../core/logger/logger.service';
import { COMMUNITY_ROUTES } from '../community.routes';
import { CohortCommunity, CohortMe, Forum } from './community.models';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';

@Component({
  selector: 'app-editor-route-test',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class EditorRouteComponent {}

@Component({
  selector: 'app-feed-route-test',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class FeedRouteComponent {}

@Component({
  selector: 'app-denied-route-test',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class DeniedRouteComponent {}

interface CohortData {
  community: CohortCommunity;
  me: CohortMe;
  forums: Forum[];
}

function cohortData(cohortId: string, canCreatePosts = true): CohortData {
  return {
    community: {
      id: `community-${cohortId}`,
      cohortId,
      courseBaseId: 'course-1',
      name: 'Community',
      status: 'ACTIVE',
      createdAt: '2026-10-22T12:00:00Z',
      archivedAt: null,
    },
    me: {
      userId: 'student-1',
      cohortId,
      cohortRole: 'STUDENT',
      isCohortModerator: false,
      isReadOnly: false,
      permissions: {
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
      },
    },
    forums: [],
  };
}

describe('community editor access through the Router', () => {
  let load: Subject<CohortData>;
  let loadCohortData: ReturnType<typeof vi.fn>;
  let store: CommunityStore;
  let router: Router;
  let harness: RouterTestingHarness;

  beforeEach(async () => {
    load = new Subject<CohortData>();
    loadCohortData = vi.fn(() => load);
    const editorRoutes: Routes = COMMUNITY_ROUTES.filter(
      route => route.path === 'new' || route.path === 'posts/:postId/edit',
    ).map(route => ({
      ...route,
      component: EditorRouteComponent,
      loadComponent: undefined,
      title: undefined,
      canDeactivate: undefined,
    }));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'courses/:cohortId/community',
            children: [
              ...editorRoutes,
              { path: 'access-denied', component: DeniedRouteComponent },
              { path: '', component: FeedRouteComponent },
            ],
          },
          { path: 'courses', component: FeedRouteComponent },
        ]),
        { provide: CommunityService, useValue: { loadCohortData } },
        { provide: LoggerService, useValue: { info: vi.fn(), warn: vi.fn(), error: vi.fn() } },
      ],
    });
    store = TestBed.inject(CommunityStore);
    router = TestBed.inject(Router);
    harness = await RouterTestingHarness.create();
  });

  it('waits for permissions before opening a cold new-post deep link', async () => {
    const url = '/courses/cohort-1/community/new?tipo=RESOLUTION&challengeId=challenge-1';
    const navigation = harness.navigateByUrl(url);
    await vi.waitFor(() => expect(loadCohortData).toHaveBeenCalledWith('cohort-1'));
    expect(router.url).toBe('/');
    expect(store.isLoading()).toBe(true);
    load.next(cohortData('cohort-1'));
    load.complete();
    expect(await navigation).toBeInstanceOf(EditorRouteComponent);
    expect(router.url).toBe(url);
    expect(store.canCreatePosts()).toBe(true);
  });

  it('opens the edit link of a person who cannot post, once permissions are loaded', async () => {
    const url = '/courses/cohort-1/community/posts/post-1/edit';
    const navigation = harness.navigateByUrl(url);
    await vi.waitFor(() => expect(loadCohortData).toHaveBeenCalledWith('cohort-1'));
    expect(router.url).toBe('/');
    load.next(cohortData('cohort-1', false));
    load.complete();
    expect(await navigation).toBeInstanceOf(EditorRouteComponent);
    expect(router.url).toBe(url);
    expect(store.canCreatePosts()).toBe(false);
  });

  it('uses freshly loaded permissions when a warm editor link targets another cohort', async () => {
    store.setCohortId('cohort-1');
    store.applyCohortData(cohortData('cohort-1'));
    const navigation = harness.navigateByUrl('/courses/cohort-2/community/new');
    await vi.waitFor(() => expect(loadCohortData).toHaveBeenCalledWith('cohort-2'));
    load.next(cohortData('cohort-2', false));
    load.complete();
    expect(await navigation).toBeInstanceOf(FeedRouteComponent);
    expect(router.url).toBe('/courses/cohort-2/community');
    expect(store.currentCohortId()).toBe('cohort-2');
    expect(store.canCreatePosts()).toBe(false);
  });

  it('revokes stale posting permission after refreshing access in the same cohort', async () => {
    store.setCohortId('cohort-1');
    store.applyCohortData(cohortData('cohort-1'));
    const navigation = harness.navigateByUrl('/courses/cohort-1/community/new');
    await vi.waitFor(() => expect(loadCohortData).toHaveBeenCalled());
    load.next(cohortData('cohort-1', false));
    load.complete();
    expect(await navigation).toBeInstanceOf(FeedRouteComponent);
    expect(router.url).toBe('/courses/cohort-1/community');
  });

  it('preserves an access-denied redirect from the access loader', async () => {
    const navigation = harness.navigateByUrl('/courses/cohort-1/community/new');
    await vi.waitFor(() => expect(loadCohortData).toHaveBeenCalled());
    load.error(new HttpErrorResponse({ status: 403 }));
    expect(await navigation).toBeInstanceOf(DeniedRouteComponent);
    expect(router.url).toBe('/courses/cohort-1/community/access-denied');
  });

  it('opens the editor error state after a loading failure and permits a later access retry', async () => {
    const url = '/courses/cohort-1/community/new';
    const navigation = harness.navigateByUrl(url);
    await vi.waitFor(() => expect(loadCohortData).toHaveBeenCalled());
    load.error(new HttpErrorResponse({ status: 503 }));
    expect(await navigation).toBeInstanceOf(EditorRouteComponent);
    expect(router.url).toBe(url);
    expect(store.error()).toBe('community.errorState');
    expect(store.canCreatePosts()).toBe(false);

    await harness.navigateByUrl('/courses/cohort-1/community');
    load = new Subject<CohortData>();
    const retry = harness.navigateByUrl(url);
    await vi.waitFor(() => expect(loadCohortData).toHaveBeenCalledTimes(2));
    load.next(cohortData('cohort-1'));
    load.complete();
    expect(await retry).toBeInstanceOf(EditorRouteComponent);
    expect(store.error()).toBeNull();
    expect(store.canCreatePosts()).toBe(true);
  });
});
