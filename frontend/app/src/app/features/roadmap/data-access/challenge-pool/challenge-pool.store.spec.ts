import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { RoadmapStore } from '../roadmap/roadmap.store';
import type { BackendChallengePoolItem } from './backend-challenge-pool.dto';
import type { ChallengePoolType } from './challenge-pool.models';
import { ChallengePoolStore } from './challenge-pool.store';

const item = (challengeId: string, type: ChallengePoolType): BackendChallengePoolItem => ({
  challengeId,
  type,
  title: `Desafío ${challengeId}`,
  difficulty: 'MEDIUM',
  authorId: 'a-1',
});

const envelope = (data: BackendChallengePoolItem[]): object => ({
  data,
  success: true,
  timestamp: '2026-10-11T00:00:00Z',
});

const poolUrl = (courseId: string, type: ChallengePoolType): string =>
  `/api/roadmap/courses/${courseId}/challenge-pool?type=${type}`;

describe('ChallengePoolStore', () => {
  let http: HttpTestingController;
  const roadmap = signal<object | null>(null);
  const courseCohortId = signal('c-1');
  const canReadPool = signal(true);
  const reloadRoadmap = vi.fn(() => undefined);

  const settle = async (): Promise<void> => {
    TestBed.tick();
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
  };

  const store = (): ChallengePoolStore => TestBed.inject(ChallengePoolStore);
  /** Store already enabled, which is what the node dialog and the wizard do on open. */
  const openStore = (): ChallengePoolStore => {
    const instance = store();
    instance.enable();
    return instance;
  };

  const answer = (
    courseId: string,
    type: ChallengePoolType,
    data: BackendChallengePoolItem[],
  ): void => http.expectOne(poolUrl(courseId, type)).flush(envelope(data));

  beforeEach(() => {
    roadmap.set(null);
    courseCohortId.set('c-1');
    canReadPool.set(true);
    TestBed.configureTestingModule({
      providers: [
        // The real interceptor, so the specs read the snake_case wire like production does.
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        ChallengePoolStore,
        {
          provide: RoadmapStore,
          useValue: { roadmap, courseCohortId, reload: reloadRoadmap },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'readChallengePool' && canReadPool(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('does not read the pool until a screen that offers challenges asks for it', async () => {
    roadmap.set({});
    const instance = store();
    await settle();
    // Mounting a course screen is not asking for the challenges of the course.
    http.expectNone(() => true);
    // Nobody asked for the pool, so «empty» is right here.
    expect(instance.catalog().PRACTICAL.status).toBe('empty');

    instance.enable();
    await settle();

    // Once enabled, both modalities are read for the open course.
    http.expectOne(poolUrl('c-1', 'PRACTICAL')).flush(envelope([]));
    http.expectOne(poolUrl('c-1', 'THEORETICAL')).flush(envelope([]));
  });

  it('reads the pool as soon as the course is open, without waiting for the roadmap', async () => {
    openStore();
    await settle();

    // The pool does not depend on the roadmap read: the course id is enough.
    http.expectOne(poolUrl('c-1', 'PRACTICAL')).flush(envelope([]));
    http.expectOne(poolUrl('c-1', 'THEORETICAL')).flush(envelope([]));
  });

  it('reads the pool when the screen asks for a retry, even if it never enabled it', async () => {
    // A screen that shows the picker without calling `enable()` used to leave «Volver a buscar»
    // doing nothing at all: the person pressed it and no request left.
    store().reload();
    await settle();

    http.expectOne(poolUrl('c-1', 'PRACTICAL')).flush(envelope([]));
    http.expectOne(poolUrl('c-1', 'THEORETICAL')).flush(envelope([]));
  });

  it('asks a student for nothing, not even the roadmap, on a retry', async () => {
    canReadPool.set(false);
    reloadRoadmap.mockClear();

    store().reload();
    await settle();

    http.expectNone(() => true);
    expect(reloadRoadmap).not.toHaveBeenCalled();
  });

  it('reports the pool as unreadable, not empty, when the course never loaded', async () => {
    courseCohortId.set('');
    openStore();
    await settle();
    http.expectNone(() => true);
    // The screen asked for challenges but there is no course: saying «no challenges» hides the
    // real failure, and the picker would offer nothing to retry.
    expect(store().catalog().PRACTICAL.status).toBe('error');
    expect(store().catalog().THEORETICAL.status).toBe('error');
  });

  it('reads the roadmap again on reload when the course never loaded', async () => {
    courseCohortId.set('');
    reloadRoadmap.mockClear();
    openStore();
    await settle();

    store().reload();

    expect(reloadRoadmap).toHaveBeenCalled();
    http.expectNone(() => true);
  });

  it('does not read anything until a course is open', async () => {
    courseCohortId.set('');
    openStore();
    await settle();
    http.expectNone(() => true);
    // With no course, «empty» would hide that the course is what failed to load.
    expect(store().catalog().PRACTICAL.status).toBe('error');
  });

  it('never asks for the staff-only pool without the permission to read it (a student)', async () => {
    canReadPool.set(false);
    roadmap.set({});
    openStore();
    await settle();
    http.expectNone(() => true);
  });

  it('reads both modalities of the open course', async () => {
    roadmap.set({});
    openStore();
    await settle();
    answer('c-1', 'PRACTICAL', [item('p-1', 'PRACTICAL')]);
    answer('c-1', 'THEORETICAL', []);
    await settle();

    const catalog = store().catalog();
    expect(catalog.PRACTICAL.status).toBe('ready');
    expect(catalog.PRACTICAL.challenges.map(c => c.challengeId)).toEqual(['p-1']);
    expect(catalog.THEORETICAL.status).toBe('empty');
  });

  it('reads the snake_case wire of tpi-roadmap through the case converter', async () => {
    roadmap.set({});
    openStore();
    await settle();
    http.expectOne(poolUrl('c-1', 'PRACTICAL')).flush({
      data: [
        {
          challenge_id: 'p-1',
          type: 'PRACTICAL',
          title: 'Práctica',
          difficulty: 'BASIC',
          author_id: 'a-1',
        },
      ],
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });
    answer('c-1', 'THEORETICAL', []);
    await settle();

    expect(store().catalog().PRACTICAL.challenges).toEqual([
      {
        challengeId: 'p-1',
        type: 'PRACTICAL',
        title: 'Práctica',
        difficulty: 'BASIC',
        authorId: 'a-1',
      },
    ]);
  });

  it('treats an empty body as an empty catalog instead of failing', async () => {
    roadmap.set({});
    openStore();
    await settle();
    http.expectOne(poolUrl('c-1', 'PRACTICAL')).flush(null);
    answer('c-1', 'THEORETICAL', []);
    await settle();

    expect(store().catalog().PRACTICAL.status).toBe('empty');
  });

  it('drops challenges of the other modality when the backend ignores the filter', async () => {
    roadmap.set({});
    openStore();
    await settle();
    answer('c-1', 'PRACTICAL', [item('p-1', 'PRACTICAL'), item('t-1', 'THEORETICAL')]);
    answer('c-1', 'THEORETICAL', [item('p-1', 'PRACTICAL')]);
    await settle();

    expect(
      store()
        .catalog()
        .PRACTICAL.challenges.map(c => c.challengeId),
    ).toEqual(['p-1']);
    expect(store().catalog().THEORETICAL.status).toBe('empty');
  });

  it('reports a failure and reads again on reload', async () => {
    roadmap.set({});
    openStore();
    await settle();
    http
      .expectOne(poolUrl('c-1', 'PRACTICAL'))
      .flush(null, { status: 503, statusText: 'Unavailable' });
    answer('c-1', 'THEORETICAL', []);
    await settle();
    expect(store().catalog().PRACTICAL.status).toBe('error');

    store().reload();
    await settle();
    answer('c-1', 'PRACTICAL', [item('p-1', 'PRACTICAL')]);
    answer('c-1', 'THEORETICAL', [item('t-1', 'THEORETICAL')]);
    await settle();

    expect(store().catalog().PRACTICAL.status).toBe('ready');
    expect(store().catalog().THEORETICAL.status).toBe('ready');
  });

  it.each(['PRACTICAL', 'THEORETICAL'] as const)(
    'settles a %s retry as an error again if the new request fails',
    async type => {
      roadmap.set({});
      openStore();
      await settle();
      const other = type === 'PRACTICAL' ? 'THEORETICAL' : 'PRACTICAL';
      http.expectOne(poolUrl('c-1', type)).flush(null, {
        status: 503,
        statusText: 'Unavailable',
      });
      answer('c-1', other, []);
      await settle();
      expect(store().catalog()[type].status).toBe('error');

      store().reload();
      await settle();
      expect(store().catalog()[type]).toEqual({ status: 'loading', challenges: [] });
      answer('c-1', other, [item('other', other)]);
      await settle();
      expect(store().catalog()[other].status).toBe('ready');
      expect(store().catalog()[type].status).toBe('loading');

      http.expectOne(poolUrl('c-1', type)).flush(null, {
        status: 503,
        statusText: 'Unavailable',
      });
      await settle();
      expect(store().catalog()[type]).toEqual({ status: 'error', challenges: [] });
      expect(store().catalog()[other].status).toBe('ready');
    },
  );

  it('cancels the read of the previous course, so a late answer never lands', async () => {
    roadmap.set({});
    openStore();
    await settle();
    const stale = http.expectOne(poolUrl('c-1', 'PRACTICAL'));
    http.expectOne(poolUrl('c-1', 'THEORETICAL'));

    courseCohortId.set('c-2');
    await settle();

    expect(stale.cancelled).toBe(true);
    answer('c-2', 'PRACTICAL', [item('p-2', 'PRACTICAL')]);
    answer('c-2', 'THEORETICAL', []);
    await settle();
    expect(
      store()
        .catalog()
        .PRACTICAL.challenges.map(c => c.challengeId),
    ).toEqual(['p-2']);
  });

  it.each(['PRACTICAL', 'THEORETICAL'] as const)(
    'shows loading instead of the previous %s error until its retry finishes',
    async type => {
      roadmap.set({});
      openStore();
      await settle();
      const other = type === 'PRACTICAL' ? 'THEORETICAL' : 'PRACTICAL';
      http.expectOne(poolUrl('c-1', type)).flush(null, {
        status: 503,
        statusText: 'Unavailable',
      });
      answer('c-1', other, [item('other', other)]);
      await settle();
      expect(store().catalog()[type]).toEqual({ status: 'error', challenges: [] });
      expect(store().catalog()[other].status).toBe('ready');

      store().reload();
      await settle();
      expect(store().catalog()[type]).toEqual({ status: 'loading', challenges: [] });
      expect(store().catalog()[other]).toEqual({ status: 'loading', challenges: [] });

      answer('c-1', type, [item('recovered', type)]);
      answer('c-1', other, []);
      await settle();
      expect(store().catalog()[type].status).toBe('ready');
      expect(
        store()
          .catalog()
          [type].challenges.map(challenge => challenge.challengeId),
      ).toEqual(['recovered']);
      expect(store().catalog()[other]).toEqual({ status: 'empty', challenges: [] });
    },
  );
});
