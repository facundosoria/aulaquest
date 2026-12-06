import type { HttpResourceRequest } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';

beforeEach(() =>
  TestBed.configureTestingModule({
    providers: [
      { provide: CohortContextFacade, useValue: { cohort: () => null, isLoading: () => false } },
    ],
  }),
);

import {
  APPEALS_COUNT_PATH,
  APPEALS_PATH,
  AppealQueueService,
  resolveAppealEndpoint,
} from './appeal-queue.service';

/** The request the resource sends: its URL, and whether it skips the global toast. */
function requestOf(
  resource: ReturnType<typeof vi.fn>,
): { url: string; quiet: boolean } | undefined {
  const request = (resource.mock.calls[0]?.[0] as () => HttpResourceRequest | undefined)();
  return request && { url: request.url, quiet: request.context?.get(SKIP_ERROR_TOAST) ?? false };
}

describe('AppealQueueService (HU122)', () => {
  const setup = (): {
    service: AppealQueueService;
    post: ReturnType<typeof vi.fn>;
    resource: ReturnType<typeof vi.fn>;
  } => {
    const post = vi.fn().mockReturnValue(of({}));
    const resource = vi.fn().mockReturnValue({ reload: vi.fn() });
    TestBed.configureTestingModule({
      providers: [
        AppealQueueService,
        { provide: HttpGenericService, useValue: { post, resource } },
      ],
    });
    return { service: TestBed.inject(AppealQueueService), post, resource };
  };

  it('builds the professor paths under the corrections', () => {
    expect(APPEALS_PATH).toBe('/theoretical-challenge/corrections/appeals');
    expect(APPEALS_COUNT_PATH).toBe('/theoretical-challenge/corrections/appeals/count');
    expect(resolveAppealEndpoint('ap-1')).toBe(
      '/theoretical-challenge/corrections/appeals/ap-1/resolve',
    );
  });

  it('reads the pending appeals', () => {
    const { service, resource } = setup();
    service.pending();

    // The queue shows a failed read in its own error state: no global toast.
    expect(requestOf(resource)).toEqual({ url: APPEALS_PATH, quiet: true });
  });

  it('filtra la cola por cohorte', () => {
    TestBed.overrideProvider(CohortContextFacade, {
      useValue: { cohort: () => ({ id: 'cohort-1' }), isLoading: () => false },
    });
    const { service, resource } = setup();
    service.pending();
    expect(requestOf(resource)?.url).toBe(`${APPEALS_PATH}?cohortId=cohort-1`);
  });

  it('pide al back las apelaciones de todas las versiones de un desafío', () => {
    TestBed.overrideProvider(CohortContextFacade, {
      useValue: { cohort: () => ({ id: 'cohort-1' }), isLoading: () => false },
    });
    const { service, resource } = setup();
    service.pending(() => 'challenge-1');
    expect(requestOf(resource)?.url).toBe(
      `${APPEALS_PATH}?cohortId=cohort-1&challenge_id=challenge-1`,
    );
  });

  it('no pide la cola mientras carga el curso', () => {
    TestBed.overrideProvider(CohortContextFacade, {
      useValue: { cohort: () => null, isLoading: () => true },
    });
    const { service, resource } = setup();
    service.pending();
    expect((resource.mock.calls[0]?.[0] as () => string | undefined)()).toBeUndefined();
  });

  it('resolves an appeal with the decision, the new grade and the answer, without a toast', () => {
    const { service, post } = setup();

    service
      .resolve('ap-1', { decision: 'MODIFIED', points: 20, teacherResponse: 'Tenés razón' })
      .subscribe();

    expect(post).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/appeals/ap-1/resolve',
      { decision: 'MODIFIED', points: 20, teacherResponse: 'Tenés razón' },
      expect.anything(),
    );
    const options = post.mock.calls[0][2] as { context: { get: (token: unknown) => unknown } };
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});
