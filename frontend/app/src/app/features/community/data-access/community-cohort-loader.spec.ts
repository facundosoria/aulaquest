import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { LoggerService } from '../../../core/logger/logger.service';
import { ApiError } from '../../../core/models/problem-details.model';
import { CohortLoadOutcome, CommunityCohortLoader } from './community-cohort-loader';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import { CohortCommunity, CohortMe, Forum } from './community.models';

describe('CommunityCohortLoader', () => {
  let loadCohortData: ReturnType<typeof vi.fn>;
  let routerMock: { navigate: ReturnType<typeof vi.fn> };
  let store: CommunityStore;
  let loader: CommunityCohortLoader;
  let setLoadingSpy: MockInstance<CommunityStore['setLoading']>;

  const me = { userId: 'u-1', cohortId: 'c1', cohortRole: 'STUDENT' } as unknown as CohortMe;
  const community = { id: 'comm-1', cohortId: 'c1' } as unknown as CohortCommunity;
  const forums = [{ id: 'f-1' }, { id: 'f-2' }] as unknown as Forum[];
  const data = { me, community, forums };

  function run(outcome$: ReturnType<CommunityCohortLoader['ensure']>): CohortLoadOutcome {
    let result: CohortLoadOutcome | undefined;
    outcome$.subscribe(value => (result = value));
    return result!;
  }

  beforeEach(() => {
    loadCohortData = vi.fn(() => of(data));
    routerMock = { navigate: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        CommunityStore,
        { provide: CommunityService, useValue: { loadCohortData } },
        { provide: Router, useValue: routerMock },
        {
          provide: LoggerService,
          useValue: { info: vi.fn(), warn: vi.fn(), error: vi.fn() },
        },
      ],
    });
    store = TestBed.inject(CommunityStore);
    loader = TestBed.inject(CommunityCohortLoader);
    setLoadingSpy = vi.spyOn(store, 'setLoading');
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('ensure reuses the loaded cohort without requesting or toggling loading', () => {
    expect(run(loader.ensure('c1', null))).toBe('loaded');
    setLoadingSpy.mockClear();

    expect(run(loader.ensure('c1', null))).toBe('loaded');

    expect(loadCohortData).toHaveBeenCalledTimes(1);
    expect(setLoadingSpy).not.toHaveBeenCalled();
  });

  it('ensure requests again after a failed load', () => {
    loadCohortData.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500, statusText: 'Server Error' })),
    );
    expect(run(loader.ensure('c1', null))).toBe('failed');
    expect(store.error()).toBe('community.errorState');

    expect(run(loader.ensure('c1', null))).toBe('loaded');

    expect(loadCohortData).toHaveBeenCalledTimes(2);
    expect(store.error()).toBeNull();
  });

  it('ensure applies the requested forum on a cache hit', () => {
    run(loader.ensure('c1', 'f-1'));
    expect(store.selectedForumId()).toBe('f-1');

    run(loader.ensure('c1', 'f-2'));
    expect(store.selectedForumId()).toBe('f-2');

    run(loader.ensure('c1', null));
    expect(store.selectedForumId()).toBe('f-2');

    run(loader.ensure('c1', 'no-existe'));
    expect(store.selectedForumId()).toBeNull();

    expect(loadCohortData).toHaveBeenCalledTimes(1);
  });

  it('ensure requests again for another cohort', () => {
    run(loader.ensure('c1', null));
    run(loader.ensure('c2', null));

    expect(loadCohortData).toHaveBeenCalledTimes(2);
    expect(store.currentCohortId()).toBe('c2');
  });

  it('requests again while a load is in progress', () => {
    loadCohortData.mockReturnValue(new Subject());

    loader.ensure('c1', null).subscribe();
    loader.ensure('c1', null).subscribe();

    expect(loadCohortData).toHaveBeenCalledTimes(2);
  });

  it('retry always requests the cohort again', () => {
    run(loader.ensure('c1', null));
    setLoadingSpy.mockClear();

    run(loader.reload('c1', null));

    expect(loadCohortData).toHaveBeenCalledTimes(2);
    expect(setLoadingSpy).toHaveBeenCalledWith(true);
  });

  it('retry reloads through the network', () => {
    run(loader.ensure('c1', null));

    loader.retry('c1', null);

    expect(loadCohortData).toHaveBeenCalledTimes(2);
    expect(routerMock.navigate).not.toHaveBeenCalled();
  });

  it('reload maps 403 to forbidden for HttpErrorResponse', () => {
    loadCohortData.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 403, statusText: 'Forbidden' })),
    );

    expect(run(loader.reload('c1', null))).toBe('forbidden');
    expect(store.isLoading()).toBe(false);
  });

  it('reload maps 403 to forbidden for ApiError', () => {
    loadCohortData.mockReturnValue(
      throwError(
        () => new ApiError({ type: 'about:blank', title: 'Forbidden', status: 403 } as never, null),
      ),
    );

    expect(run(loader.reload('c1', null))).toBe('forbidden');
  });

  it('retry navigates to access-denied on 403', () => {
    loadCohortData.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 403, statusText: 'Forbidden' })),
    );

    loader.retry('c1', null);

    expect(routerMock.navigate).toHaveBeenCalledWith([
      '/courses',
      'c1',
      'community',
      'access-denied',
    ]);
  });
});
