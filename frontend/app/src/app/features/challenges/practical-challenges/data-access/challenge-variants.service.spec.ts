import { TestBed } from '@angular/core/testing';

import { Observable, of, throwError } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { ApiError } from '../../../../core/models/problem-details.model';
import {
  provisioningRetryEndpoint,
  provisioningStatusEndpoint,
} from './challenge-authoring.service';
import { ChallengeProvisioningStatusResponse } from './challenge-authoring.models';
import { ChallengeVariant } from './challenge-variants.models';
import { ChallengeVariantsService, variantsEndpoint } from './challenge-variants.service';
import { PROVISIONING_MAX_POLLS, provisioningPollDelayMs } from './challenge-variants.rules';

const BASE_ID = 'challenge-1';

const row = (
  id: string,
  status: ChallengeVariant['provisioningStatus'] = 'READY',
): ChallengeVariant => ({
  id,
  challengeId: BASE_ID,
  provisioningStatus: status,
  creationDatetime: '2026-10-30T12:00:00Z',
});

const POOL: ChallengeVariant[] = [row(BASE_ID), row('variant-a'), row('variant-b', 'FAILED')];

const statusBody = (
  challengeId: string,
  status: ChallengeProvisioningStatusResponse['status'],
  retryable = false,
): ChallengeProvisioningStatusResponse => ({
  challengeId,
  status,
  retryable,
  errorCode: status === 'FAILED' ? 'git-unavailable' : null,
  baselineMatches: null,
  updatedAt: '2026-10-30T12:00:00Z',
});

const apiError = (status: number, code?: string): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: 'title',
      status,
      detail: 'detail',
      instance: '',
      requestId: 'request',
      ...(code ? { code } : {}),
    },
    null,
  );

describe('ChallengeVariantsService', () => {
  interface Call {
    readonly method: 'GET' | 'POST' | 'DELETE';
    readonly path: string;
    readonly body?: unknown;
  }

  let calls: Call[];
  let listed: ChallengeVariant[] | undefined;
  let getReply: (path: string) => Observable<unknown>;
  let postReply: () => Observable<unknown>;
  let deleteReply: () => Observable<unknown>;
  const reloadSpy = vi.fn();

  const httpStub = {
    resource: () => ({
      hasValue: (): boolean => listed !== undefined,
      value: (): ChallengeVariant[] | undefined => listed,
      error: (): undefined => undefined,
      reload: reloadSpy,
    }),
    get: (path: string): Observable<unknown> => {
      calls.push({ method: 'GET', path });
      return getReply(path);
    },
    post: (path: string, body: unknown): Observable<unknown> => {
      calls.push({ method: 'POST', path, body });
      return postReply();
    },
    delete: (path: string): Observable<unknown> => {
      calls.push({ method: 'DELETE', path });
      return deleteReply();
    },
  };

  const service = (): ChallengeVariantsService => {
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
    return TestBed.inject(ChallengeVariantsService);
  };

  beforeEach(() => {
    vi.useFakeTimers();
    calls = [];
    listed = POOL;
    reloadSpy.mockReset();
    getReply = () => of(statusBody('variant-new', 'READY'));
    postReply = () => of({ id: 'variant-new', challengeId: BASE_ID });
    deleteReply = () => of(undefined);
  });

  afterEach(() => {
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  describe('reading the pool', () => {
    it('lists the rows of the selected challenge, base first, and reports the base as selected', () => {
      const variants = service();
      variants.select(BASE_ID);

      expect(variants.loadState()).toBe('ready');
      expect(variants.isBaseSelected()).toBe(true);
      expect(variants.rows().map(item => item.id)).toEqual([BASE_ID, 'variant-a', 'variant-b']);
      expect(variants.rows()[1].label).toEqual({ kind: 'variant', number: 1 });
    });

    it('does not report a variant editor as the base', () => {
      const variants = service();
      variants.select('variant-a');

      expect(variants.isBaseSelected()).toBe(false);
      expect(variants.isVariantSelected()).toBe(true);
    });

    it('reports the base and an unselected editor as not being a variant', () => {
      const variants = service();
      expect(variants.isVariantSelected()).toBe(false);

      variants.select(BASE_ID);

      expect(variants.isVariantSelected()).toBe(false);
    });

    it('is idle until a challenge is selected, and sends no request', () => {
      const variants = service();

      expect(variants.loadState()).toBe('idle');
      expect(variants.rows()).toEqual([]);
      expect(calls).toEqual([]);
    });

    it('stops reporting a previous selection when another one is chosen', () => {
      const variants = service();
      variants.select(BASE_ID);
      variants.select('other-challenge');

      expect(variants.isBaseSelected()).toBe(false);
      expect(variants.focusRowId()).toBeNull();
    });
  });

  describe('adding a variant', () => {
    it('posts to the pool endpoint without a body and shows the new row in PROVISIONING', () => {
      const variants = service();
      variants.select(BASE_ID);
      getReply = () => of(statusBody('variant-new', 'PROVISIONING'));

      variants.createVariant();

      expect(calls[0]).toEqual({ method: 'POST', path: variantsEndpoint(BASE_ID), body: null });
      const created = variants.rows().find(item => item.id === 'variant-new');
      expect(created?.provisioningStatus).toBe('PROVISIONING');
      expect(variants.focusRowId()).toBe('variant-new');
      expect(variants.creating()).toBe(false);
    });

    it('sends the trimmed name in the body and keeps it on the new row', () => {
      const variants = service();
      variants.select(BASE_ID);
      getReply = () => of(statusBody('variant-new', 'PROVISIONING'));

      variants.createVariant('  Con recursión ');

      expect(calls[0]).toEqual({
        method: 'POST',
        path: variantsEndpoint(BASE_ID),
        body: { name: 'Con recursión' },
      });
      expect(variants.rows().find(item => item.id === 'variant-new')?.name).toBe('Con recursión');
    });

    it('sends no body for a blank name', () => {
      const variants = service();
      variants.select(BASE_ID);
      getReply = () => of(statusBody('variant-new', 'PROVISIONING'));

      variants.createVariant('   ');

      expect(calls[0].body).toBeNull();
      expect(variants.rows().find(item => item.id === 'variant-new')?.name).toBeNull();
    });

    it('maps a refused add to its kind and adds no row', () => {
      const variants = service();
      variants.select(BASE_ID);
      postReply = () => throwError(() => apiError(422, 'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED'));

      variants.createVariant();

      expect(variants.actionError()).toBe('not-allowed');
      expect(variants.creating()).toBe(false);
      expect(variants.rows().map(item => item.id)).toEqual([BASE_ID, 'variant-a', 'variant-b']);
    });

    it('maps a forbidden add to the forbidden kind', () => {
      const variants = service();
      variants.select(BASE_ID);
      postReply = () => throwError(() => apiError(403));

      variants.createVariant();

      expect(variants.actionError()).toBe('forbidden');
    });
  });

  describe('following the provisioning of a variant', () => {
    it('polls the status with backoff and reloads the list once it is READY', () => {
      const variants = service();
      variants.select(BASE_ID);
      let reads = 0;
      getReply = path => {
        // The listed FAILED row is read once too; only the created variant's reads are counted here.
        if (path !== provisioningStatusEndpoint('variant-new')) {
          return of(statusBody('variant-b', 'FAILED'));
        }
        reads += 1;
        return of(statusBody('variant-new', reads < 3 ? 'PROVISIONING' : 'READY'));
      };

      variants.createVariant();
      vi.advanceTimersByTime(provisioningPollDelayMs(0) - 1);
      expect(reads).toBe(0);
      vi.advanceTimersByTime(1);
      expect(reads).toBe(1);
      vi.advanceTimersByTime(provisioningPollDelayMs(1));
      expect(reads).toBe(2);
      vi.advanceTimersByTime(provisioningPollDelayMs(2));
      expect(reads).toBe(3);
      vi.advanceTimersByTime(provisioningPollDelayMs(3) * 2);
      expect(reads).toBe(3);

      expect(
        calls.filter(
          call => call.method === 'GET' && call.path === provisioningStatusEndpoint('variant-new'),
        ),
      ).toEqual(
        Array.from({ length: 3 }, () => ({
          method: 'GET',
          path: provisioningStatusEndpoint('variant-new'),
        })),
      );
      expect(reloadSpy).toHaveBeenCalled();
    });

    it('gives up on a row that stays PROVISIONING after the most reads', () => {
      const variants = service();
      variants.select(BASE_ID);
      let reads = 0;
      getReply = path => {
        if (path !== provisioningStatusEndpoint('variant-new')) {
          return of(statusBody('variant-b', 'FAILED'));
        }
        reads += 1;
        return of(statusBody('variant-new', 'PROVISIONING'));
      };

      variants.createVariant();
      vi.advanceTimersByTime(
        PROVISIONING_MAX_POLLS * provisioningPollDelayMs(PROVISIONING_MAX_POLLS),
      );
      expect(reads).toBe(PROVISIONING_MAX_POLLS);

      vi.advanceTimersByTime(60_000);
      expect(reads).toBe(PROVISIONING_MAX_POLLS);
    });

    it('stops polling when the selection is cleared', () => {
      const variants = service();
      variants.select(BASE_ID);
      getReply = () => of(statusBody('variant-new', 'PROVISIONING'));

      variants.createVariant();
      vi.advanceTimersByTime(provisioningPollDelayMs(0));
      const callsBefore = calls.length;
      variants.select(undefined);
      vi.advanceTimersByTime(60_000);

      expect(calls.length).toBe(callsBefore);
    });

    it('keeps waiting through a transient failure of the status read', () => {
      const variants = service();
      variants.select(BASE_ID);
      let reads = 0;
      getReply = path => {
        if (path !== provisioningStatusEndpoint('variant-new')) {
          return of(statusBody('variant-b', 'FAILED'));
        }
        reads += 1;
        return reads === 1
          ? throwError(() => apiError(500))
          : of(statusBody('variant-new', 'READY'));
      };

      variants.createVariant();
      vi.advanceTimersByTime(provisioningPollDelayMs(0));
      expect(reads).toBe(1);
      vi.advanceTimersByTime(provisioningPollDelayMs(1));
      expect(reads).toBe(2);

      expect(reloadSpy).toHaveBeenCalled();
    });

    it('ends as FAILED without retry when the status cannot be read (404)', () => {
      const variants = service();
      variants.select(BASE_ID);
      getReply = () => throwError(() => apiError(404));

      variants.createVariant();
      vi.advanceTimersByTime(provisioningPollDelayMs(0));

      const failed = variants.rows().find(item => item.id === 'variant-new');
      expect(failed?.provisioningStatus).toBe('FAILED');
      expect(failed?.retryable).toBe(false);
    });
  });

  describe('retrying a failed variant', () => {
    it('posts to the retry endpoint and starts following a PROVISIONING answer', () => {
      const variants = service();
      variants.select(BASE_ID);
      postReply = () => of(statusBody('variant-b', 'PROVISIONING', true));
      getReply = () => of(statusBody('variant-b', 'READY'));

      variants.retryVariant('variant-b');
      expect(variants.retryingId()).toBeNull();
      vi.advanceTimersByTime(provisioningPollDelayMs(0));

      expect(calls[0]).toEqual({
        method: 'POST',
        path: provisioningRetryEndpoint('variant-b'),
        body: null,
      });
      expect(calls[1]).toEqual({ method: 'GET', path: provisioningStatusEndpoint('variant-b') });
      expect(reloadSpy).toHaveBeenCalled();
    });

    it('reads the real state when the retry answers 409 (it already moved on)', () => {
      const variants = service();
      variants.select(BASE_ID);
      postReply = () => throwError(() => apiError(409));

      variants.retryVariant('variant-b');
      expect(variants.actionError()).toBeNull();
      vi.advanceTimersByTime(provisioningPollDelayMs(0));

      expect(calls.at(-1)).toEqual({
        method: 'GET',
        path: provisioningStatusEndpoint('variant-b'),
      });
    });

    it('shows the kind of a refused retry', () => {
      const variants = service();
      variants.select(BASE_ID);
      postReply = () => throwError(() => apiError(403));

      variants.retryVariant('variant-b');

      expect(variants.actionError()).toBe('forbidden');
      expect(variants.retryingId()).toBeNull();
    });
  });

  describe('removing a failed variant', () => {
    it('deletes it and reloads the pool', () => {
      const variants = service();
      variants.select(BASE_ID);

      variants.removeVariant('variant-b');

      expect(calls.at(-1)).toEqual({
        method: 'DELETE',
        path: `${variantsEndpoint(BASE_ID)}/variant-b`,
      });
      expect(reloadSpy).toHaveBeenCalled();
      expect(variants.removingId()).toBeNull();
    });

    it('shows the kind of a refused removal', () => {
      const variants = service();
      variants.select(BASE_ID);
      deleteReply = () => throwError(() => apiError(422));

      variants.removeVariant('variant-b');

      expect(variants.actionError()).toBe('not-allowed');
      expect(variants.removingId()).toBeNull();
    });
  });
});
