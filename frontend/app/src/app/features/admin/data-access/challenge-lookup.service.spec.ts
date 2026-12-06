import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { EnvironmentInjector, createEnvironmentInjector } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  CHALLENGE_LOOKUP_CONCURRENCY,
  ChallengeLookupService,
  challengePreviewEndpoint,
} from './challenge-lookup.service';

const CHALLENGE_ID = '9b2f0d6e-3c1a-4f8e-a2b4-6d7c8e9f0a1b';
const OTHER_ID = '1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d';

/** One id more than the lookups allowed in flight at once. */
const QUEUED_IDS: readonly string[] = [
  CHALLENGE_ID,
  OTHER_ID,
  'c3d4e5f6-a7b8-4c9d-8e0f-1a2b3c4d5e6f',
  'd4e5f6a7-b8c9-4d0e-9f1a-2b3c4d5e6f7a',
  'e5f6a7b8-c9d0-4e1f-8a2b-3c4d5e6f7a8b',
];

/** The preview endpoint as it goes out: the HTTP service puts the `/api` base in front. */
const wireUrl = (id: string): string => `/api${challengePreviewEndpoint(id)}`;

describe('ChallengeLookupService', () => {
  let service: ChallengeLookupService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        ChallengeLookupService,
      ],
    });
    service = TestBed.inject(ChallengeLookupService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('request_oneId_asksT03ForItsPreviewAsAnOptionalLookupWithoutAToast', () => {
    // GIVEN / WHEN
    service.request([CHALLENGE_ID]);

    // THEN
    const request = controller.expectOne(wireUrl(CHALLENGE_ID));
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ challenge_id: CHALLENGE_ID, title: 'Recursión' });
  });

  it('request_previewAnswers_keepsTheTrimmedTitleUnderTheId', () => {
    // GIVEN
    service.request([CHALLENGE_ID]);

    // WHEN
    controller.expectOne(wireUrl(CHALLENGE_ID)).flush({ title: '  Recursión  ' });

    // THEN
    expect(service.names().get(CHALLENGE_ID)).toBe('Recursión');
  });

  it('request_previewWithoutTitle_leavesTheChallengeUnnamed', () => {
    // GIVEN
    service.request([CHALLENGE_ID, OTHER_ID]);

    // WHEN
    controller.expectOne(wireUrl(CHALLENGE_ID)).flush({ title: '   ' });
    controller.expectOne(wireUrl(OTHER_ID)).flush({ title: null });

    // THEN
    expect(service.names().has(CHALLENGE_ID)).toBe(false);
    expect(service.names().has(OTHER_ID)).toBe(false);
  });

  it('request_unknownSentinelAndBlankIds_asksForNothing', () => {
    // GIVEN / WHEN
    service.request(['UNKNOWN', ' unknown ', '', '   ']);

    // THEN
    controller.expectNone(() => true);
    expect(service.names().size).toBe(0);
  });

  it('request_repeatedIds_asksOnceWhilePendingAndOnceResolved', () => {
    // GIVEN
    service.request([CHALLENGE_ID, CHALLENGE_ID, ` ${CHALLENGE_ID} `]);
    controller.expectOne(wireUrl(CHALLENGE_ID)).flush({ title: 'Recursión' });

    // WHEN
    service.request([CHALLENGE_ID]);

    // THEN
    controller.expectNone(wireUrl(CHALLENGE_ID));
    expect(service.names().get(CHALLENGE_ID)).toBe('Recursión');
  });

  it('request_oneLookupFails_keepsThatChallengeUnnamedAndTheOthersNamed', () => {
    // GIVEN
    service.request([CHALLENGE_ID, OTHER_ID]);

    // WHEN
    controller
      .expectOne(wireUrl(CHALLENGE_ID))
      .flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    controller.expectOne(wireUrl(OTHER_ID)).flush({ title: 'Punteros' });

    // THEN
    expect(service.names().has(CHALLENGE_ID)).toBe(false);
    expect(service.names().get(OTHER_ID)).toBe('Punteros');
  });

  for (const status of [400, 403, 404]) {
    it(`request_afterAFinalAnswer${status}_doesNotAskAgain`, () => {
      // GIVEN
      service.request([CHALLENGE_ID]);
      controller.expectOne(wireUrl(CHALLENGE_ID)).flush(null, { status, statusText: 'Final' });

      // WHEN
      service.request([CHALLENGE_ID]);

      // THEN
      controller.expectNone(wireUrl(CHALLENGE_ID));
    });
  }

  for (const status of [500, 503, 401, 408, 429, 0]) {
    it(`request_afterATransientFailure${status}_asksAgainSoTheTitleCanArrive`, () => {
      // GIVEN
      service.request([CHALLENGE_ID]);
      controller.expectOne(wireUrl(CHALLENGE_ID)).flush(null, { status, statusText: 'Transient' });
      expect(service.names().has(CHALLENGE_ID)).toBe(false);

      // WHEN
      service.request([CHALLENGE_ID]);
      controller.expectOne(wireUrl(CHALLENGE_ID)).flush({ title: 'Recursión' });

      // THEN
      expect(service.names().get(CHALLENGE_ID)).toBe('Recursión');
    });
  }

  it('request_previewTakesTooLong_givesUpAndAsksAgainLater', () => {
    vi.useFakeTimers();
    try {
      // GIVEN
      service.request([CHALLENGE_ID]);
      const pending = controller.expectOne(wireUrl(CHALLENGE_ID));

      // WHEN
      vi.advanceTimersByTime(5000);

      // THEN
      expect(pending.cancelled).toBe(true);
      expect(service.names().has(CHALLENGE_ID)).toBe(false);
      service.request([CHALLENGE_ID]);
      controller.expectOne(wireUrl(CHALLENGE_ID)).flush({ title: 'Recursión' });
      expect(service.names().get(CHALLENGE_ID)).toBe('Recursión');
    } finally {
      vi.useRealTimers();
    }
  });

  it('request_moreIdsThanTheConcurrency_startsTheNextOneWhenAnActiveLookupEnds', () => {
    // GIVEN
    const first = QUEUED_IDS[0];
    const fifth = QUEUED_IDS[CHALLENGE_LOOKUP_CONCURRENCY];
    service.request(QUEUED_IDS);

    // WHEN: an id in flight and the queued one are asked for again before any answer
    service.request([first, fifth]);

    // THEN: only the first four are in flight, each once
    const active = controller.match(() => true);
    expect(active.map(request => request.request.url)).toEqual(
      QUEUED_IDS.slice(0, CHALLENGE_LOOKUP_CONCURRENCY).map(wireUrl),
    );
    active[0].flush({ title: 'Recursión' });
    const next = controller.match(() => true);
    expect(next.map(request => request.request.url)).toEqual([wireUrl(fifth)]);
    next[0].flush({ title: 'Punteros' });
    for (const request of active.slice(1)) {
      request.flush({ title: 'Listas' });
    }
    expect(service.names().get(first)).toBe('Recursión');
    expect(service.names().get(fifth)).toBe('Punteros');
    expect(service.names().size).toBe(QUEUED_IDS.length);
  });

  it('ownerDestroyed_withLookupsInFlightAndQueued_cancelsTheActiveAndNeverStartsTheQueued', () => {
    // GIVEN: a lookup owned by a page injector, with four ids in flight and one queued
    const owner = createEnvironmentInjector(
      [ChallengeLookupService],
      TestBed.inject(EnvironmentInjector),
    );
    const lookup = owner.get(ChallengeLookupService);
    lookup.request(QUEUED_IDS);
    const active = controller.match(() => true);
    expect(active.length).toBe(CHALLENGE_LOOKUP_CONCURRENCY);

    // WHEN: the user leaves the page
    owner.destroy();

    // THEN
    expect(active.every(request => request.cancelled)).toBe(true);
    controller.expectNone(() => true);
    expect(lookup.names().size).toBe(0);
  });

  it('request_idWithReservedCharacters_goesEncodedIntoThePath', () => {
    // GIVEN / WHEN
    service.request(['a/b']);

    // THEN
    controller.expectOne('/api/engine-challenge/challenges/a%2Fb/preview').flush({ title: 'X' });
  });
});
