import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it } from 'vitest';

import { MARKET_RETURN_PARAM, MarketReturnService, worldReturnUrl } from './market-return.service';

@Component({ template: '' })
class BlankComponent {}

const WORLD = '/roadmap/play/COURSE_1/u1';

describe('worldReturnUrl', () => {
  it.each([
    [WORLD, WORLD],
    ['/roadmap/play/COURSE_1', '/roadmap/play/COURSE_1'],
    ['/roadmap/play/COURSE_1?unit=u2', '/roadmap/play/COURSE_1?unit=u2'],
    // An anchor of the world URL is dropped, not a reason to offer no way back.
    [`${WORLD}#npc`, WORLD],
    ['/roadmap/play/COURSE_1?unit=u2#npc', '/roadmap/play/COURSE_1?unit=u2'],
  ])('accepts the 3D world unit %s', (raw, expected) => {
    expect(worldReturnUrl(raw)).toBe(expected);
  });

  it.each([
    [null],
    [''],
    ['https://evil.example/roadmap/play/COURSE_1/u1'],
    ['//evil.example/roadmap/play/COURSE_1/u1'],
    ['/\\evil.example/roadmap/play/COURSE_1'],
    ['/courses/COURSE_1'],
    ['/roadmap/play/COURSE_1/u1/extra'],
    ['/roadmap/play/'],
  ])('rejects %s, which is not a local world unit', raw => {
    expect(worldReturnUrl(raw)).toBeNull();
  });

  it.each([
    ['/o/tup/roadmap/play/COURSE_1/u1', '/o/tup', '/o/tup/roadmap/play/COURSE_1/u1'],
    ['/roadmap/play/COURSE_1/u1', '/o/tup', '/o/tup/roadmap/play/COURSE_1/u1'],
    ['/o/other/roadmap/play/COURSE_1?unit=u2', '/o/tup', '/o/tup/roadmap/play/COURSE_1?unit=u2'],
    ['/o/tup/roadmap/play/COURSE_1/u1', '', '/roadmap/play/COURSE_1/u1'],
  ])(
    'keeps the way back from %s in the organization of the market (%s)',
    (raw, prefix, expected) => {
      expect(worldReturnUrl(raw, prefix)).toBe(expected);
    },
  );

  it('rejects an organization route that is not a world unit', () => {
    expect(worldReturnUrl('/o/tup/courses/COURSE_1', '/o/tup')).toBeNull();
    expect(worldReturnUrl('/o/tup', '/o/tup')).toBeNull();
  });
});

describe('MarketReturnService', () => {
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: '**', component: BlankComponent }])],
    });
    router = TestBed.inject(Router);
  });

  async function go(url: string): Promise<void> {
    await router.navigateByUrl(url);
  }

  it('remembers the world unit across the tabs of the same course market', async () => {
    await go(`/courses/COURSE_1/market?returnTo=${encodeURIComponent(WORLD)}`);
    const service = TestBed.inject(MarketReturnService);

    expect(service.returnUrlFor('COURSE_1')).toBe(WORLD);

    await go('/courses/COURSE_1/market/catalog');
    await go('/courses/COURSE_1/market/offers/7');
    expect(service.returnUrlFor('COURSE_1')).toBe(WORLD);
    expect(service.returnUrlFor('COURSE_2')).toBeNull();
  });

  it('forgets it once the student leaves the market or switches course', async () => {
    const service = TestBed.inject(MarketReturnService);
    await go(`/courses/COURSE_1/market?returnTo=${encodeURIComponent(WORLD)}`);

    await go('/courses/COURSE_2/market');
    await go('/courses/COURSE_1/market');
    expect(service.returnUrlFor('COURSE_1')).toBeNull();

    await go(`/courses/COURSE_1/market?returnTo=${encodeURIComponent(WORLD)}`);
    await go('/courses/COURSE_1');
    await go('/courses/COURSE_1/market');
    expect(service.returnUrlFor('COURSE_1')).toBeNull();
  });

  it('forgets it when the student leaves the market even if nothing asks meanwhile', async () => {
    const service = TestBed.inject(MarketReturnService);
    await go(`/courses/COURSE_1/market?returnTo=${encodeURIComponent(WORLD)}`);
    expect(service.returnUrlFor('COURSE_1')).toBe(WORLD);

    // Nothing reads the way back outside the market.
    await go('/dashboard');
    await go('/courses/COURSE_1/market');
    expect(service.returnUrlFor('COURSE_1')).toBeNull();
  });

  it('remembers it in a market scoped to the organization of the student', async () => {
    const scopedWorld = `/o/tup${WORLD}`;
    const service = TestBed.inject(MarketReturnService);

    await go(`/o/tup/courses/COURSE_1/market?returnTo=${encodeURIComponent(scopedWorld)}`);
    expect(service.returnUrlFor('COURSE_1')).toBe(scopedWorld);

    await go('/o/tup/courses/COURSE_1/market/catalog');
    expect(service.returnUrlFor('COURSE_1')).toBe(scopedWorld);

    await go('/o/tup/courses/COURSE_1');
    expect(service.returnUrlFor('COURSE_1')).toBeNull();
  });

  it.each([
    ['', '/courses'],
    ['/o/tup', '/o/tup/courses'],
  ])(
    'remembers the world unit when the world opens the market (organization "%s")',
    async (prefix, courses) => {
      const service = TestBed.inject(MarketReturnService);
      const world = `${prefix}${WORLD}`;

      // Same navigation as HexWorldPageComponent.goToMarket.
      await router.navigate([courses, 'COURSE_1', 'market'], {
        queryParams: { [MARKET_RETURN_PARAM]: world },
      });

      expect(service.returnUrlFor('COURSE_1')).toBe(world);
    },
  );

  it('matches a course id that the router keeps percent-encoded in the URL', async () => {
    const service = TestBed.inject(MarketReturnService);

    await go(`/courses/COURSE%201/market?returnTo=${encodeURIComponent(WORLD)}`);

    expect(service.returnUrlFor('COURSE 1')).toBe(WORLD);
  });

  it('offers no way back when the market was entered without a world unit', async () => {
    const service = TestBed.inject(MarketReturnService);

    await go('/courses/COURSE_1/market');
    expect(service.returnUrlFor('COURSE_1')).toBeNull();

    await go('/courses/COURSE_1/market?returnTo=https%3A%2F%2Fevil.example');
    expect(service.returnUrlFor('COURSE_1')).toBeNull();
  });
});
