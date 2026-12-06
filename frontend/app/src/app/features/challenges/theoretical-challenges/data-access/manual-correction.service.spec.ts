import { TestBed } from '@angular/core/testing';
import { HttpContext, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { of } from 'rxjs';
import { Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';

beforeEach(() =>
  TestBed.configureTestingModule({
    providers: [{ provide: CohortContextFacade, useValue: { cohort: () => null } }],
  }),
);
import {
  ManualCorrectionService,
  PENDING_BY_CONTENT_PATH,
  PENDING_CORRECTIONS_PATH,
  QUEUE_WITH_GRADED_PATH,
  acceptSuggestionEndpoint,
  correctionHistoryEndpoint,
  reanalyzeEndpoint,
  settleCorrectionEndpoint,
} from './manual-correction.service';
import { OWN_THEORETICAL_CHALLENGES_PATH } from './integrity-review.service';

/**
 * Builds the service over a fake HTTP whose `post` answers a settled grade.
 * @returns the service and the `post` spy
 */
const serviceWithPost = (): { service: ManualCorrectionService; postSpy: Mock } => {
  const postSpy = vi
    .fn()
    .mockReturnValue(of({ correctionId: 'c-1', pointsObtained: 25, challengeGraded: false }));
  TestBed.configureTestingModule({
    providers: [
      ManualCorrectionService,
      { provide: HttpGenericService, useValue: { post: postSpy, resource: vi.fn() } },
    ],
  });
  return { service: TestBed.inject(ManualCorrectionService), postSpy };
};

describe('manual correction endpoints (HU36)', () => {
  it('filtra la cola y su conteo por cohorte', () => {
    TestBed.overrideProvider(CohortContextFacade, {
      useValue: { cohort: () => ({ id: 'cohort-1' }) },
    });
    const resource = vi.fn((_request?: () => { url: string }) => ({ reload: vi.fn() }));
    TestBed.configureTestingModule({
      providers: [ManualCorrectionService, { provide: HttpGenericService, useValue: { resource } }],
    });
    TestBed.inject(ManualCorrectionService);
    expect(resource.mock.calls[0]?.[0]?.().url).toContain('cohortId=cohort-1');
    expect(resource.mock.calls[1]?.[0]?.().url).toBe(
      `${PENDING_BY_CONTENT_PATH}?cohortId=cohort-1`,
    );
  });
  it('lee la cola y el conteo del curso que recibe, sin depender del curso abierto', () => {
    const resource = vi.fn(
      (_request?: () => { url: string; context: HttpContext } | undefined) => ({ reload: vi.fn() }),
    );
    TestBed.configureTestingModule({
      providers: [ManualCorrectionService, { provide: HttpGenericService, useValue: { resource } }],
    });
    const service = TestBed.inject(ManualCorrectionService);
    const course = { id: 'cohort 7' as string | undefined };
    const before = resource.mock.calls.length;

    service.courseCorrections(() => course.id);
    const [queue, count] = resource.mock.calls.slice(before).map(call => call[0]!);

    expect(queue()!.url).toBe(`${QUEUE_WITH_GRADED_PATH}&cohortId=cohort%207`);
    expect(count()!.url).toBe(`${PENDING_BY_CONTENT_PATH}?cohortId=cohort%207`);
    expect(queue()!.context.get(SKIP_ERROR_TOAST)).toBe(true);
    course.id = undefined;
    expect(queue()).toBeUndefined();
    expect(count()).toBeUndefined();
  });

  it('reads only the queue of a course for a screen that needs its answers (#2428)', () => {
    const resource = vi.fn(
      (_request?: () => { url: string; context: HttpContext } | undefined) => ({ reload: vi.fn() }),
    );
    TestBed.configureTestingModule({
      providers: [ManualCorrectionService, { provide: HttpGenericService, useValue: { resource } }],
    });
    const service = TestBed.inject(ManualCorrectionService);
    const course = { id: 'cohort 7' as string | undefined };
    const before = resource.mock.calls.length;

    service.courseQueue(() => course.id);
    const reads = resource.mock.calls.slice(before).map(call => call[0]!);

    // One read, the queue with the graded answers and their suggestions; not the counts.
    expect(reads).toHaveLength(1);
    expect(reads[0]()!.url).toBe(`${QUEUE_WITH_GRADED_PATH}&cohortId=cohort%207`);
    expect(reads[0]()!.context.get(SKIP_ERROR_TOAST)).toBe(true);
    course.id = undefined;
    expect(reads[0]()).toBeUndefined();
  });

  it('reads the queue and the counts from the professor-only paths', () => {
    expect(PENDING_CORRECTIONS_PATH).toBe('/theoretical-challenge/corrections/pending');
    expect(PENDING_BY_CONTENT_PATH).toBe('/theoretical-challenge/corrections/pending/count');
  });

  it('asks the queue with the graded answers, so each keeps its place after a reload (HU123)', () => {
    expect(QUEUE_WITH_GRADED_PATH).toBe(
      '/theoretical-challenge/corrections/pending?include_graded=true',
    );
  });

  it('settles an answer by its correctionId alone, with nothing about the student (HU56 CA2)', () => {
    expect(settleCorrectionEndpoint('5b1f0c2e')).toBe(
      '/theoretical-challenge/corrections/5b1f0c2e',
    );
  });

  it('accepts the suggestion of an answer by its correctionId alone (HU123)', () => {
    expect(acceptSuggestionEndpoint('5b1f0c2e')).toBe(
      '/theoretical-challenge/corrections/5b1f0c2e/accept-suggestion',
    );
  });

  it('builds the history endpoint for a given correctionId (HU34)', () => {
    expect(correctionHistoryEndpoint('5b1f0c2e')).toBe(
      '/theoretical-challenge/corrections/5b1f0c2e/history',
    );
  });
});

describe('ManualCorrectionService.settle (HU34)', () => {
  it('posts only points when reason is omitted', () => {
    const postSpy = vi
      .fn()
      .mockReturnValue(of({ correctionId: 'c-1', pointsObtained: 80, challengeGraded: false }));
    const mockHttp = { post: postSpy, resource: vi.fn() };

    TestBed.configureTestingModule({
      providers: [ManualCorrectionService, { provide: HttpGenericService, useValue: mockHttp }],
    });

    const service = TestBed.inject(ManualCorrectionService);
    service.settle('c-1', 80).subscribe();

    expect(postSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/c-1',
      { points: 80 },
      expect.anything(),
    );
  });

  it('posts points and trimmed reason when modifying an already settled grade', () => {
    const postSpy = vi
      .fn()
      .mockReturnValue(of({ correctionId: 'c-1', pointsObtained: 75, challengeGraded: true }));
    const mockHttp = { post: postSpy, resource: vi.fn() };

    TestBed.configureTestingModule({
      providers: [ManualCorrectionService, { provide: HttpGenericService, useValue: mockHttp }],
    });

    const service = TestBed.inject(ManualCorrectionService);
    service.settle('c-1', 75, '   se contempló el punto 3   ').subscribe();

    expect(postSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/c-1',
      { points: 75, reason: 'se contempló el punto 3' },
      expect.anything(),
    );
  });

  it('keeps the global toast quiet on a failed grade: the page shows its own error', () => {
    const postSpy = vi
      .fn()
      .mockReturnValue(of({ correctionId: 'c-1', pointsObtained: 80, challengeGraded: false }));
    TestBed.configureTestingModule({
      providers: [
        ManualCorrectionService,
        { provide: HttpGenericService, useValue: { post: postSpy, resource: vi.fn() } },
      ],
    });

    TestBed.inject(ManualCorrectionService).settle('c-1', 80).subscribe();

    const options = postSpy.mock.calls[0][2] as { context: HttpContext } | undefined;
    expect(options?.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});

describe('ManualCorrectionService teacher feedback (HU123)', () => {
  it('sends the trimmed feedback along with the grade', () => {
    const { service, postSpy } = serviceWithPost();

    service.settle('c-1', 25, null, '  Muy bien explicado.  ').subscribe();

    expect(postSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/c-1',
      { points: 25, teacherFeedback: 'Muy bien explicado.' },
      expect.anything(),
    );
  });

  it('sends the feedback together with the reason of a re-grade', () => {
    const { service, postSpy } = serviceWithPost();

    service.settle('c-1', 25, 'otro criterio', 'Revisá el punto 2.').subscribe();

    expect(postSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/c-1',
      { points: 25, reason: 'otro criterio', teacherFeedback: 'Revisá el punto 2.' },
      expect.anything(),
    );
  });

  it('leaves out a blank feedback, so a re-grade keeps the previous one', () => {
    const { service, postSpy } = serviceWithPost();

    service.settle('c-1', 25, null, '   ').subscribe();

    expect(postSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/c-1',
      { points: 25 },
      expect.anything(),
    );
  });
});

describe('ManualCorrectionService.acceptSuggestion (HU123)', () => {
  it('accepts the suggestion with the trimmed feedback', () => {
    const { service, postSpy } = serviceWithPost();
    let settled: unknown;

    service
      .acceptSuggestion('c-1', '  Bien, faltó un ejemplo.  ')
      .subscribe(res => (settled = res));

    expect(postSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/c-1/accept-suggestion',
      { teacherFeedback: 'Bien, faltó un ejemplo.' },
      expect.anything(),
    );
    expect(settled).toEqual({ correctionId: 'c-1', pointsObtained: 25, challengeGraded: false });
  });

  it('accepts it with an empty body when there is no feedback: the student sees no text', () => {
    const { service, postSpy } = serviceWithPost();

    service.acceptSuggestion('c-1').subscribe();
    service.acceptSuggestion('c-1', '  ').subscribe();

    expect(postSpy).toHaveBeenNthCalledWith(
      1,
      '/theoretical-challenge/corrections/c-1/accept-suggestion',
      {},
      expect.anything(),
    );
    expect(postSpy).toHaveBeenNthCalledWith(
      2,
      '/theoretical-challenge/corrections/c-1/accept-suggestion',
      {},
      expect.anything(),
    );
  });

  it('keeps the global toast quiet when accepting fails: the page shows its own error', () => {
    const { service, postSpy } = serviceWithPost();

    service.acceptSuggestion('c-1').subscribe();

    const options = postSpy.mock.calls[0][2] as { context: HttpContext } | undefined;
    expect(options?.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});

describe('ManualCorrectionService.reanalyze', () => {
  const ENDPOINT = '/theoretical-challenge/corrections/c-1/reanalyze';

  it('asks for a new analysis by the correctionId alone', () => {
    expect(reanalyzeEndpoint('5b1f0c2e')).toBe(
      '/theoretical-challenge/corrections/5b1f0c2e/reanalyze',
    );
  });

  it('sends the trimmed context for the AI and returns the registered analysis', () => {
    const { service, postSpy } = serviceWithPost();
    const registered = {
      status: 'REQUESTED',
      count: 1,
      max: 3,
      available: false,
      unavailableReason: 'IN_PROGRESS',
    };
    postSpy.mockReturnValue(of(registered));
    let result: unknown;

    service.reanalyze('c-1', '  Pedía solo dos ejemplos.  ').subscribe(res => (result = res));

    expect(postSpy).toHaveBeenCalledWith(
      ENDPOINT,
      { teacherContext: 'Pedía solo dos ejemplos.' },
      expect.anything(),
    );
    expect(result).toEqual(registered);
  });

  it('sends an empty body without a context, or with a blank one', () => {
    const { service, postSpy } = serviceWithPost();

    service.reanalyze('c-1').subscribe();
    service.reanalyze('c-1', '   ').subscribe();
    service.reanalyze('c-1', null).subscribe();

    for (const call of postSpy.mock.calls) {
      expect(call[0]).toBe(ENDPOINT);
      expect(call[1]).toEqual({});
    }
    expect(postSpy).toHaveBeenCalledTimes(3);
  });

  it('keeps the global toast quiet when the request fails: the page shows its own error', () => {
    const { service, postSpy } = serviceWithPost();

    service.reanalyze('c-1').subscribe();

    const options = postSpy.mock.calls[0][2] as { context: HttpContext } | undefined;
    expect(options?.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});

describe('ManualCorrectionService.history (HU34)', () => {
  it('requests the history endpoint via GET', () => {
    const historyEntries = [
      {
        correctionId: 'c-1',
        previousScore: null,
        newScore: 60,
        reason: null,
        professorId: 'prof-1',
        createdAt: '2026-10-04T12:00:00Z',
      },
    ];
    const getSpy = vi.fn().mockReturnValue(of(historyEntries));
    const mockHttp = { get: getSpy, post: vi.fn(), resource: vi.fn() };

    TestBed.configureTestingModule({
      providers: [ManualCorrectionService, { provide: HttpGenericService, useValue: mockHttp }],
    });

    const service = TestBed.inject(ManualCorrectionService);
    let result: unknown;
    service.history('c-1').subscribe(res => (result = res));

    expect(getSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/c-1/history',
      expect.anything(),
    );
    const options = getSpy.mock.calls[0][1] as { context: HttpContext };
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result).toEqual(historyEntries);
  });
});

describe('ManualCorrectionService challenge titles (HU123)', () => {
  let service: ManualCorrectionService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [ManualCorrectionService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ManualCorrectionService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  /** Answers the queue with one graded answer of a challenge, so the titles are asked. */
  const queueWithChallenge = async (): Promise<void> => {
    TestBed.tick();
    http
      .expectOne(`/api${QUEUE_WITH_GRADED_PATH}`)
      .flush([{ correctionId: 'c-1', challengeId: 'challenge-1' }]);
    http.match(`/api${PENDING_BY_CONTENT_PATH}`).forEach(request => request.flush([]));
    TestBed.tick();
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
  };

  it('pide los títulos con el contexto que silencia el cartel global', async () => {
    await queueWithChallenge();

    const titles = http.expectOne(`/api${OWN_THEORETICAL_CHALLENGES_PATH}`);
    expect(titles.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    titles.flush({ content: [{ id: 'challenge-1', title: 'Parcial de Java' }] });
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();

    expect(service.challengesById().get('challenge-1')?.title).toBe('Parcial de Java');
  });

  it('no rompe el render cuando el motor falla al dar los títulos', async () => {
    await queueWithChallenge();

    http
      .expectOne(`/api${OWN_THEORETICAL_CHALLENGES_PATH}`)
      .flush({ title: 'Unavailable' }, { status: 503, statusText: 'Service Unavailable' });
    TestBed.tick();

    expect(() => service.challengesById()).not.toThrow();
    expect(service.challengesById().size).toBe(0);
  });
});
