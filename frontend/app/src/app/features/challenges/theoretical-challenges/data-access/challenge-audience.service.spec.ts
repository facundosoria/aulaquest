import { HttpContext, HttpErrorResponse, HttpResourceRequest } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';

import {
  ChallengeAudience,
  EVERYONE_AUDIENCE,
  audienceToSelection,
  hasPicks,
  isRestricted,
} from './challenge-audience.models';
import { ChallengeAudienceService } from './challenge-audience.service';

const CHALLENGE = 'c-1';
const AUDIENCE_PATH = '/theoretical-challenge/contents/by-challenge/c-1/audience';
const ELIGIBILITY_PATH = '/theoretical-challenge/contents/by-challenge/c-1/eligibility';
const BATCH_PATH = '/theoretical-challenge/contents/eligibility';

describe('ChallengeAudienceService', () => {
  const resourceCallbacks: (() => string | HttpResourceRequest | undefined)[] = [];
  const httpStub = {
    resource: (fn: () => string | HttpResourceRequest | undefined): object => {
      resourceCallbacks.push(fn);
      return {};
    },
    get: vi.fn().mockReturnValue(of({ mode: 'ALL' })),
    put: vi.fn().mockReturnValue(of({ mode: 'ALL' })),
    post: vi.fn().mockReturnValue(of({ items: [] })),
  };

  const service = (): ChallengeAudienceService => {
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
    return TestBed.inject(ChallengeAudienceService);
  };

  beforeEach(() => {
    resourceCallbacks.length = 0;
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  it('sends RESTRICTED with groups and students as uuid lists on save, with no extra fields', () => {
    service()
      .saveAudience(CHALLENGE, { mode: 'RESTRICTED', groups: ['g-1'], students: ['s-1'] })
      .subscribe();
    expect(httpStub.put).toHaveBeenCalledWith(
      AUDIENCE_PATH,
      { mode: 'RESTRICTED', groups: ['g-1'], students: ['s-1'] },
      undefined,
    );
  });

  it('sends ALL with empty lists, which means every student', () => {
    service().saveAudience(CHALLENGE, { mode: 'ALL', groups: [], students: [] }).subscribe();
    expect(httpStub.put).toHaveBeenCalledWith(
      AUDIENCE_PATH,
      { mode: 'ALL', groups: [], students: [] },
      undefined,
    );
  });

  it('refuses RESTRICTED with nobody picked before any request: it never becomes ALL', () => {
    const onError = vi.fn();
    service()
      .saveAudience(CHALLENGE, { mode: 'RESTRICTED', groups: [], students: [] })
      .subscribe({ error: onError });
    expect(httpStub.put).not.toHaveBeenCalled();
    expect(onError).toHaveBeenCalledWith(expect.any(Error));
  });

  it('skips the global toast on a quiet save, because the caller shows the failure', () => {
    service().saveAudience(CHALLENGE, { mode: 'ALL', groups: [], students: [] }, true).subscribe();
    const options = httpStub.put.mock.calls[0][2] as { context: HttpContext };
    expect(options.context.has(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads eligibility quietly and only while there is a challenge id', () => {
    const current = signal<string | undefined>(undefined);
    const resource = service().getEligibility(() => current());
    TestBed.tick();
    expect(httpStub.get).not.toHaveBeenCalled();
    current.set(CHALLENGE);
    TestBed.tick();
    const [path, options] = httpStub.get.mock.calls[0] as [string, { context: HttpContext }];
    expect(path).toBe(ELIGIBILITY_PATH);
    expect(options.context.has(SKIP_ERROR_TOAST)).toBe(true);
    resource.destroy();
  });

  it('treats a failed eligibility read as no restriction', () => {
    httpStub.get.mockReturnValueOnce(throwError(() => ({ status: 404 })));
    const resource = service().getEligibility(() => CHALLENGE);
    TestBed.tick();
    expect(resource.value()).toEqual({ eligible: true, reason: null });
    expect(resource.error()).toBeUndefined();
    resource.destroy();
  });

  it('asks the batch eligibility of a screen with one POST and the challenge ids', () => {
    service().getEligibilityBatch(['c-1', 'c-2']).subscribe();
    expect(httpStub.post.mock.calls[0][0]).toBe(BATCH_PATH);
    expect(httpStub.post.mock.calls[0][1]).toEqual({ challengeIds: ['c-1', 'c-2'] });
    const options = httpStub.post.mock.calls[0][2] as { context: HttpContext };
    expect(options.context.has(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads the restricted challenges of a screen once while the list of ids does not change', () => {
    httpStub.post.mockReturnValueOnce(
      of({
        items: [
          { challengeId: 'c-1', eligible: false, reason: 'NOT_IN_AUDIENCE' },
          { challengeId: 'c-2', eligible: true, reason: null },
          // Missing or not the student's: refused without a reason, and not shown as a lock.
          { challengeId: 'c-3', eligible: false, reason: null },
        ],
      }),
    );
    const ids = signal(['c-1', 'c-2', 'c-3']);
    const svc = service();
    const restricted = TestBed.runInInjectionContext(() => svc.restrictedChallenges(() => ids()));
    TestBed.flushEffects();
    ids.set(['c-1', 'c-2', 'c-3']);
    TestBed.flushEffects();

    expect(httpStub.post).toHaveBeenCalledTimes(1);
    expect([...restricted()]).toEqual(['c-1']);
  });

  it('asks each challenge by itself when the service has no batch route', () => {
    httpStub.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 405 })));
    // The ids are asked in order: c-1, then c-2.
    httpStub.get
      .mockReturnValueOnce(of({ eligible: false, reason: 'NOT_IN_AUDIENCE' }))
      .mockReturnValueOnce(of({ eligible: true, reason: null }));
    const svc = service();
    const restricted = TestBed.runInInjectionContext(() =>
      svc.restrictedChallenges(() => ['c-1', 'c-2']),
    );
    TestBed.flushEffects();

    expect(httpStub.post).toHaveBeenCalledTimes(1);
    expect(httpStub.get).toHaveBeenCalledTimes(2);
    expect(httpStub.get.mock.calls[0][0]).toBe(ELIGIBILITY_PATH);
    expect([...restricted()]).toEqual(['c-1']);
  });

  it('leaves open a challenge whose own read also fails', () => {
    httpStub.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
    httpStub.get.mockReturnValueOnce(throwError(() => new Error('down')));
    const svc = service();
    const restricted = TestBed.runInInjectionContext(() => svc.restrictedChallenges(() => ['c-1']));
    TestBed.flushEffects();

    expect(httpStub.get).toHaveBeenCalledTimes(1);
    expect(restricted().size).toBe(0);
  });

  it.each([401, 500, 503, 0])(
    'does not ask each challenge when the batch fails with %i: the service itself is failing',
    status => {
      httpStub.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status })));
      const svc = service();
      const restricted = TestBed.runInInjectionContext(() =>
        svc.restrictedChallenges(() => ['c-1', 'c-2']),
      );
      TestBed.flushEffects();

      expect(httpStub.get).not.toHaveBeenCalled();
      expect(restricted().size).toBe(0);
    },
  );

  it('asks nothing for an empty list, which is how a teacher is left unchecked', () => {
    const svc = service();
    const restricted = TestBed.runInInjectionContext(() => svc.restrictedChallenges(() => []));
    TestBed.flushEffects();

    expect(httpStub.post).not.toHaveBeenCalled();
    expect(restricted().size).toBe(0);
  });

  it('reads the audience as a resource only while the drawer has a challenge id', () => {
    const current = { id: undefined as string | undefined };
    service().audienceResource(() => current.id);
    const fn = resourceCallbacks[resourceCallbacks.length - 1];
    expect(fn()).toBeUndefined();
    current.id = CHALLENGE;
    expect(fn()).toMatchObject({ url: AUDIENCE_PATH });
  });

  it('cannot be polluted: the shared "everyone" audience is frozen', () => {
    expect(Object.isFrozen(EVERYONE_AUDIENCE)).toBe(true);
    expect(Object.isFrozen(EVERYONE_AUDIENCE.groups)).toBe(true);
    expect(() => EVERYONE_AUDIENCE.groups.push('g-1')).toThrow();
  });

  it('maps an audience to the picker selection, and "all" to an empty one', () => {
    const restricted: ChallengeAudience = {
      mode: 'RESTRICTED',
      groups: [{ id: 'g-1', name: 'A' }],
      students: [{ id: 's-1' }],
      updatedBy: null,
      updatedAt: null,
    };
    expect(audienceToSelection(restricted)).toEqual({
      mode: 'RESTRICTED',
      groups: ['g-1'],
      students: ['s-1'],
    });
    expect(audienceToSelection({ ...restricted, mode: 'ALL' })).toEqual({
      mode: 'ALL',
      groups: [],
      students: [],
    });
  });

  it('reads the restriction from the mode, and "has picks" from the lists', () => {
    expect(isRestricted({ mode: 'ALL', groups: [], students: [] })).toBe(false);
    expect(isRestricted({ mode: 'RESTRICTED', groups: [], students: [] })).toBe(true);
    expect(hasPicks({ mode: 'RESTRICTED', groups: [], students: [] })).toBe(false);
    expect(hasPicks({ mode: 'RESTRICTED', groups: ['g-1'], students: [] })).toBe(true);
  });
});
