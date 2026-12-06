import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  provideRouter,
  Router,
  convertToParamMap,
  type ActivatedRouteSnapshot,
  type RouterStateSnapshot,
  type GuardResult,
} from '@angular/router';
import { firstValueFrom, isObservable } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { cohortAiEnabledGuard } from './cohort-ai-enabled.guard';
import { CohortContextFacade } from './cohort-context.facade';
import { ACCESS_DENIED_PATH } from './cohort-membership.guard';

describe('cohortAiEnabledGuard', () => {
  const cohort = signal<{ id: string; aiEnabled?: boolean } | null>(null);
  const error = signal<string | null>(null);
  const loadCohort = vi.fn();
  let router: Router;

  beforeEach(() => {
    cohort.set(null);
    error.set(null);
    loadCohort.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: CohortContextFacade, useValue: { cohort, error, loadCohort } },
      ],
    });
    router = TestBed.inject(Router);
  });

  function run(id: string | null = 'c1', parent = false): ReturnType<typeof cohortAiEnabledGuard> {
    const params = convertToParamMap(id ? { cohortId: id } : {});
    const route = {
      paramMap: parent ? convertToParamMap({}) : params,
      parent: parent ? { paramMap: params } : null,
    } as ActivatedRouteSnapshot;
    return TestBed.runInInjectionContext(() =>
      cohortAiEnabledGuard(route, {} as RouterStateSnapshot),
    );
  }

  it('allows explicitly enabled cohorts already loaded from the parent context', () => {
    cohort.set({ id: 'c1', aiEnabled: true });
    expect(run('c1', true)).toBe(true);
    expect(loadCohort).not.toHaveBeenCalled();
  });

  it.each([false, undefined])('redirects disabled or unspecified AI (%s) to General', aiEnabled => {
    cohort.set({ id: 'c1', aiEnabled });
    expect(run()).toEqual(router.createUrlTree(['/courses', 'c1', 'general']));
  });

  it('rejects a missing cohort id without starting a request', () => {
    expect(run(null)).toEqual(router.parseUrl(ACCESS_DENIED_PATH));
    expect(loadCohort).not.toHaveBeenCalled();
  });

  it.each([true, false])(
    'waits for the requested cohort rather than using the previous cohort (%s)',
    async enabled => {
      cohort.set({ id: 'previous', aiEnabled: !enabled });
      const result = run();
      if (!isObservable(result)) throw new Error('Guard must await the matching cohort');
      let resolved = false;
      const promise = firstValueFrom(result).then(value => {
        resolved = true;
        return value;
      });
      TestBed.tick();
      expect(resolved).toBe(false);
      expect(loadCohort).toHaveBeenCalledWith('c1');
      cohort.set({ id: 'c1', aiEnabled: enabled });
      TestBed.tick();
      expect(await promise).toEqual(
        enabled ? true : router.createUrlTree(['/courses', 'c1', 'general']),
      );
    },
  );

  it('returns an access-denied route when loading fails rather than leaving an empty view', async () => {
    const result = run();
    if (!isObservable(result)) throw new Error('Guard must await the cohort request');
    const promise = firstValueFrom(result);
    error.set('unavailable');
    TestBed.tick();
    const resolved: GuardResult = await promise;
    expect(resolved).toEqual(router.parseUrl(ACCESS_DENIED_PATH));
  });
});
