import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ChallengeIntroService } from './challenge-intro.service';

describe('ChallengeIntroService', () => {
  let http: HttpTestingController;
  let service: ChallengeIntroService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ChallengeIntroService);
  });

  afterEach(() => http.verify());

  const read = (course: string | undefined, challenge: string | undefined) =>
    runInInjectionContext(TestBed.inject(Injector), () =>
      service.intro(
        () => course,
        () => challenge,
      ),
    );

  const flush = (): void => TestBed.inject(ApplicationRef).tick();

  it('reads the introduction of the challenge in its course', () => {
    read('course-1', 'challenge-1');
    flush();

    const request = http.expectOne(req => req.url.endsWith('/intro'));
    expect(request.request.method).toBe('GET');
    expect(request.request.url).toContain(
      '/engine-challenge/courses/course-1/challenges/challenge-1/intro',
    );
    request.flush({});
  });

  it('asks silently, because the page shows its own error', () => {
    read('course-1', 'challenge-1');
    flush();

    const request = http.expectOne(req => req.url.endsWith('/intro'));
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({});
  });

  it('encodes the ids it puts in the path', () => {
    read('course 1', 'a/b');
    flush();

    const request = http.expectOne(req => req.url.endsWith('/intro'));
    expect(request.request.url).toContain('/courses/course%201/challenges/a%2Fb/intro');
    request.flush({});
  });

  it('stays idle while the course is unknown', () => {
    read(undefined, 'challenge-1');
    flush();

    http.expectNone(req => req.url.endsWith('/intro'));
  });

  it('stays idle while the challenge is unknown', () => {
    read('course-1', undefined);
    flush();

    http.expectNone(req => req.url.endsWith('/intro'));
  });

  it('reads again when the challenge changes', () => {
    const challenge = signal('challenge-1');
    runInInjectionContext(TestBed.inject(Injector), () =>
      service.intro(() => 'course-1', challenge),
    );
    flush();
    http.expectOne(req => req.url.includes('challenge-1')).flush({});

    challenge.set('challenge-2');
    flush();

    http.expectOne(req => req.url.includes('challenge-2')).flush({});
  });
  describe('item policy', () => {
    const POLICY = '/engine-challenge/courses/course-1/challenges/challenge-1/item-policy';

    it('reads the item policy of the node the attempt opens from', () => {
      service.itemPolicy('course-1', 'challenge-1', 'node-1').subscribe();

      const request = http.expectOne(req => req.url.includes('/item-policy'));
      expect(request.request.method).toBe('GET');
      expect(request.request.url).toContain(`${POLICY}?node_id=node-1`);
      request.flush({});
    });

    it('reads the version rules alone without a node', () => {
      service.itemPolicy('course-1', 'challenge-1').subscribe();

      const request = http.expectOne(req => req.url.includes('/item-policy'));
      expect(request.request.url).toContain(POLICY);
      expect(request.request.url).not.toContain('node_id');
      request.flush({});
    });

    it('encodes the ids it puts in the path and the query', () => {
      service.itemPolicy('course 1', 'a/b', 'n&1').subscribe();

      const request = http.expectOne(req => req.url.includes('/item-policy'));
      expect(request.request.url).toContain(
        '/courses/course%201/challenges/a%2Fb/item-policy?node_id=n%261',
      );
      request.flush({});
    });

    it('asks silently, because the entry question handles its failure', () => {
      service.itemPolicy('course-1', 'challenge-1', 'node-1').subscribe();

      const request = http.expectOne(req => req.url.includes('/item-policy'));
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({});
    });

    it('hands back the policy as the Motor answers it', () => {
      let answer: unknown;
      service
        .itemPolicy('course-1', 'challenge-1', 'node-1')
        .subscribe(policy => (answer = policy));

      const body = {
        itemsAllowed: true,
        allowedItemEffects: ['COIN_MULTIPLIER'],
        maxItemsPerAttempt: 1,
        exam: false,
      };
      http.expectOne(req => req.url.includes('/item-policy')).flush(body);

      expect(answer).toEqual(body);
    });
  });
});
