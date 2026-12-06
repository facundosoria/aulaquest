import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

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

@Component({ selector: 'app-stub-feed', template: 'feed' })
class StubFeedComponent {}

@Component({ selector: 'app-stub-thread', template: 'thread' })
class StubThreadComponent {}

describe('communityAccessGuard navigation', () => {
  let loadCohortData: ReturnType<typeof vi.fn>;
  let store: CommunityStore;
  let setLoadingSpy: MockInstance<CommunityStore['setLoading']>;

  const data = {
    me: { userId: 'u-1', cohortId: 'c1' } as unknown as CohortMe,
    community: { id: 'comm-1', cohortId: 'c1' } as unknown as CohortCommunity,
    forums: [] as Forum[],
  };

  beforeEach(() => {
    loadCohortData = vi.fn(() => of(data));
    TestBed.configureTestingModule({
      providers: [
        { provide: CommunityService, useValue: { loadCohortData } },
        { provide: LoggerService, useValue: { info: vi.fn(), warn: vi.fn(), error: vi.fn() } },
        provideRouter([
          {
            path: 'courses/:cohortId/community',
            children: [
              { path: '', component: StubFeedComponent, canActivate: [communityAccessGuard] },
              {
                path: 'posts/:postId',
                component: StubThreadComponent,
                canActivate: [communityAccessGuard],
              },
            ],
          },
        ]),
      ],
    });
    store = TestBed.inject(CommunityStore);
    setLoadingSpy = vi.spyOn(store, 'setLoading');
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('navigating from the feed to a thread neither reloads the cohort nor shows the loading state', async () => {
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/courses/c1/community');
    expect(loadCohortData).toHaveBeenCalledTimes(1);
    setLoadingSpy.mockClear();

    await harness.navigateByUrl('/courses/c1/community/posts/p1');

    expect(loadCohortData).toHaveBeenCalledTimes(1);
    expect(setLoadingSpy).not.toHaveBeenCalledWith(true);
  });
});
