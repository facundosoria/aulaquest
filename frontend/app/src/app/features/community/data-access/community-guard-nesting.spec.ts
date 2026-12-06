import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { CanActivateFn, Router, RouterOutlet, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { canCreatePostGuard } from './can-create-post.guard';
import { canModerateGuard } from './can-moderate.guard';
import { CohortMe } from './community.models';
import { CommunityStore } from './community.store';

@Component({ template: '<router-outlet />', imports: [RouterOutlet] })
class LayoutStubComponent {}

@Component({ template: '' })
class PageStubComponent {}

/**
 * The community sits under the course layout: `:cohortId` (component) > `community` > page.
 * The cohort id is two levels above the page: the guards must still find it when the store has
 * no current cohort yet (verified to hold with the one-parent lookup they already use, because
 * the componentless `community` route inherits the layout params).
 */
function configure(guard: CanActivateFn): void {
  TestBed.configureTestingModule({
    providers: [
      CommunityStore,
      provideRouter([
        {
          path: ':cohortId',
          component: LayoutStubComponent,
          children: [
            {
              path: 'community',
              children: [
                { path: 'new', canActivate: [guard], component: PageStubComponent },
                { path: 'moderation', canActivate: [guard], component: PageStubComponent },
                { path: '', component: PageStubComponent },
              ],
            },
          ],
        },
        // Redirect targets of the guards: they only have to resolve.
        { path: '**', component: PageStubComponent },
      ]),
    ],
  });
}

const meWithoutPermissions = {
  userId: 'user-1',
  cohortId: 'c-7',
  cohortRole: 'STUDENT',
  isCohortModerator: false,
  isReadOnly: false,
  permissions: { canCreatePosts: false, canManageReports: false, canViewAudit: false },
} as unknown as CohortMe;

describe('community guards under the course layout', () => {
  it('canCreatePostGuard resolves the cohort of the layout when nested under it', async () => {
    configure(canCreatePostGuard);
    TestBed.inject(CommunityStore).setMe(meWithoutPermissions);
    // The store holds no current cohort id: the guard has to read it from the route chain.

    await RouterTestingHarness.create('/c-7/community/new');

    expect(TestBed.inject(Router).url).toBe('/courses/c-7/community');
  });

  it('canModerateGuard resolves the cohort of the layout when nested under it', async () => {
    configure(canModerateGuard);
    TestBed.inject(CommunityStore).setMe(meWithoutPermissions);

    await RouterTestingHarness.create('/c-7/community/moderation');

    expect(TestBed.inject(Router).url).toBe('/courses/c-7/community/access-denied');
  });
});
