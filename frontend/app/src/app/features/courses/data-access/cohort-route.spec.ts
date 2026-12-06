import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TestBed } from '@angular/core/testing';
import { BehaviorSubject, of } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { cohortIdFromRoute, cohortIdSignal } from './cohort-route';

describe('cohortIdFromRoute', () => {
  it('finds cohortId from root path hierarchy', () => {
    const route = {
      pathFromRoot: [
        { snapshot: { paramMap: convertToParamMap({}) } },
        { snapshot: { paramMap: convertToParamMap({ cohortId: 'cohort-42' }) } },
        { snapshot: { paramMap: convertToParamMap({}) } },
      ],
    } as unknown as ActivatedRoute;

    expect(cohortIdFromRoute(route)).toBe('cohort-42');
  });

  it('returns null when cohortId is not present in route ancestors', () => {
    const route = {
      pathFromRoot: [
        { snapshot: { paramMap: convertToParamMap({}) } },
        { snapshot: { paramMap: convertToParamMap({ other: 'val' }) } },
      ],
    } as unknown as ActivatedRoute;

    expect(cohortIdFromRoute(route)).toBeNull();
  });
});

describe('cohortIdSignal', () => {
  it('follows the cohort id when the route is reused for another course', () => {
    const params = new BehaviorSubject(convertToParamMap({ cohortId: 'a' }));
    const route = {
      pathFromRoot: [
        { snapshot: { paramMap: convertToParamMap({}) }, paramMap: of(convertToParamMap({})) },
        { snapshot: { paramMap: params.value }, paramMap: params },
      ],
    } as unknown as ActivatedRoute;
    const id = TestBed.runInInjectionContext(() => cohortIdSignal(route));
    expect(id()).toBe('a');
    params.next(convertToParamMap({ cohortId: 'b' }));
    expect(id()).toBe('b');
  });
});
