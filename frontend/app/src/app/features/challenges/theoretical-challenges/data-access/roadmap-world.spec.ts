import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, type RequestOptions, SKIP_ERROR_TOAST } from '../../../../core/http';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ApiResponse } from '../../../../core/models';

import {
  ChallengeWorldResponse,
  ChallengeWorldService,
  DEFAULT_WORLD,
  ROADMAP_WORLDS,
  challengeWorldEndpoint,
  isRoadmapWorld,
} from './roadmap-world';

describe('ChallengeWorldService (HU74, contract with roadmap)', () => {
  const get = vi.fn();
  /** What roadmap sends: the response wrapped in its envelope. */
  const answer = (world: string): ApiResponse<ChallengeWorldResponse> => ({
    data: { challengeId: 'ch-1', sectionId: 's-1', courseId: 'co-1', world },
    success: true,
    timestamp: '2026-10-17T22:00:00Z',
  });

  const service = (): ChallengeWorldService => TestBed.inject(ChallengeWorldService);

  /** Subscribes like the attempt page and returns the course the world answered with. */
  const resolve = (worlds: ChallengeWorldService, challengeId: string | null): string | null => {
    let course: string | null = 'unset';
    worlds.resolve(challengeId).subscribe(value => (course = value));
    return course;
  };

  beforeEach(() => {
    get.mockReset();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { get } }],
    });
  });

  it('knows exactly the ten biomes roadmap has', () => {
    expect([...ROADMAP_WORLDS].sort()).toEqual(
      [
        'CEMETERY',
        'CYBERPUNK',
        'DESERT',
        'JAPAN',
        'LAVA',
        'MEADOW',
        'PIRATE_ISLAND',
        'SNOW',
        'SPACE',
        'ZOMBIE',
      ].sort(),
    );
    for (const gone of ['WILD_WEST', 'PYRAMIDS', 'MEDIEVAL', 'PLATFORM', 'ZOMBIE_APOCALYPSE']) {
      expect(isRoadmapWorld(gone)).toBe(false);
    }
  });

  it('asks the gateway for the world of the challenge, draws it and returns its course', () => {
    get.mockReturnValue(of(answer('SNOW')));
    const worlds = service();

    const course = resolve(worlds, 'ch-1');

    // A failure draws the meadow: the read raises no toast.
    const [url, options] = get.mock.calls[0] as [string, RequestOptions];
    expect(url).toBe(challengeWorldEndpoint('ch-1'));
    expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(challengeWorldEndpoint('ch-1')).toBe('/roadmap/challenges/ch-1/world');
    expect(worlds.world()).toBe('SNOW');
    expect(course).toBe('co-1');
  });

  it('falls back to the meadow when the challenge is in no node (404)', () => {
    get.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
    const worlds = service();
    worlds.use('LAVA');

    const course = resolve(worlds, 'ch-1');

    expect(worlds.world()).toBe(DEFAULT_WORLD);
    expect(course).toBeNull();
  });

  it('falls back to the meadow on a biome the front has no art for, but still gives its course', () => {
    get.mockReturnValue(of(answer('WILD_WEST')));
    const worlds = service();

    const course = resolve(worlds, 'ch-1');

    expect(worlds.world()).toBe(DEFAULT_WORLD);
    // The student's pet lives in that course, so it is still asked for there.
    expect(course).toBe('co-1');
  });

  it('draws the world whatever the case or the spaces roadmap sent it in', () => {
    get.mockReturnValue(of(answer(' pirate_island ')));
    const worlds = service();

    resolve(worlds, 'ch-1');

    expect(worlds.world()).toBe('PIRATE_ISLAND');
  });

  it('warns when it falls back, so "roadmap said meadow" is told from "roadmap did not answer"', () => {
    const warn = vi.fn();
    TestBed.overrideProvider(LoggerService, { useValue: { warn } });
    get.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
    resolve(service(), 'ch-1');
    expect(warn).toHaveBeenCalledTimes(1);

    get.mockReturnValueOnce(of(answer('WILD_WEST')));
    resolve(service(), 'ch-1');
    expect(warn).toHaveBeenCalledTimes(2);

    get.mockReturnValueOnce(of(answer('SNOW')));
    resolve(service(), 'ch-1');
    expect(warn).toHaveBeenCalledTimes(2);
  });

  it('does not call roadmap for an attempt without a challenge', () => {
    const worlds = service();
    worlds.use('JAPAN');

    const course = resolve(worlds, null);

    expect(get).not.toHaveBeenCalled();
    expect(worlds.world()).toBe(DEFAULT_WORLD);
    expect(course).toBeNull();
  });

  it('does not paint a slow answer once the caller unsubscribed', () => {
    const slow = new Subject<ApiResponse<ChallengeWorldResponse>>();
    get.mockReturnValue(slow);
    const worlds = service();

    worlds.resolve('old').subscribe().unsubscribe();
    slow.next(answer('LAVA'));

    expect(worlds.world()).toBe(DEFAULT_WORLD);
  });

  it('keeps the world a test attempt set, without asking roadmap', () => {
    const worlds = service();

    worlds.use('CEMETERY');

    expect(get).not.toHaveBeenCalled();
    expect(worlds.world()).toBe('CEMETERY');
  });
});
