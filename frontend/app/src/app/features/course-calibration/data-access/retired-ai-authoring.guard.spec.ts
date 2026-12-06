import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  convertToParamMap,
  provideRouter,
  Router,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';
import { describe, expect, it } from 'vitest';

import { retiredAiAuthoringGuard } from './retired-ai-authoring.guard';

const BASE = '/courses/c1/ai-consumption/calibration';

function run(url: string): boolean | UrlTree {
  const query = new URLSearchParams(url.split('?')[1] ?? '');
  const route = {
    queryParamMap: convertToParamMap(Object.fromEntries(query.entries())),
  } as ActivatedRouteSnapshot;
  return TestBed.runInInjectionContext(
    () => retiredAiAuthoringGuard(route, { url } as RouterStateSnapshot) as boolean | UrlTree,
  );
}

describe('retiredAiAuthoringGuard', () => {
  it.each(['manual', 'external', 'scores'])('lets mode=%s open as always', mode => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    expect(run(`${BASE}/create?mode=${mode}&from=r1`)).toBe(true);
  });

  it.each([
    `${BASE}/create?mode=ai`,
    `${BASE}/create?mode=ai&resume=1`,
    `${BASE}/create`,
    `${BASE}/create?mode=nope`,
    `${BASE}/create/?mode=ai`,
  ])('sends %s to the assistant of the same course', url => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const result = run(url);
    expect(result).toBeInstanceOf(UrlTree);
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe(`${BASE}/assistant`);
  });
});
