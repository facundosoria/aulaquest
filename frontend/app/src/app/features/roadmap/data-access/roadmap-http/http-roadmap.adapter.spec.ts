import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { NEVER, Observable, defer, map, of, throwError, timer } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST, authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ApiResponse } from '../../../../core/models/api-response.model';
import { ApiError, type ProblemDetails } from '../../../../core/models/problem-details.model';
import {
  BackendCourseMaterials,
  BackendNodeDetail,
  BackendRoadmapResponse,
  BackendSectionRequest,
  BackendSectionResponse,
  BackendStudentLevel,
  BackendStudentProgress,
  BackendSyncJobResponse,
} from './backend-roadmap.dto';
import type { BackendTypedRelationResponse } from './backend-graph-view.dto';
import { HttpRoadmapAdapter, RoadmapApiError } from './http-roadmap.adapter';
import { CONTENT_LINK_FAILED } from '../roadmap/roadmap.models';
import type {
  Activity,
  CatalogRelationType,
  CourseMaterials,
  NodeDetail,
  Progress,
  RuleGroup,
  Section,
  StudentLevel,
} from '../roadmap/roadmap.models';

const ROADMAP: BackendRoadmapResponse = {
  id: 'r-1',
  courseId: 'c-1',
  archived: false,
  sections: [
    {
      id: 's-1',
      name: 'Unit',
      sortOrder: 1,
      nodes: [
        { id: 'n-1', type: 'CONTENT', name: 'Intro', sortOrder: 1, mandatory: false },
        {
          id: 'n-2',
          type: 'EXAM',
          name: 'Final',
          sortOrder: 2,
          mandatory: true,
          prerequisiteMode: 'OR',
          prerequisiteNodeIds: ['n-1'],
        },
      ],
    },
  ],
};

function envelope(): ApiResponse<BackendRoadmapResponse> {
  return { data: ROADMAP, success: true, timestamp: '2026-09-24T00:00:00Z' };
}

/** Job of the asynchronous sync, already finished. */
const DONE_SYNC_JOB: BackendSyncJobResponse = {
  id: 'job-1',
  courseCohortId: 'c-1',
  status: 'DONE',
  requestedAt: '2026-09-24T00:00:00Z',
  attempts: 1,
  summary: { created: 1, renamed: 0, reordered: 0, removed: 0, remote: 1 },
};

/** Wraps a single entity the way the backend's ApiEnvelopeAdvice does for every controller. */
function wrap<T>(data: T): ApiResponse<T> {
  return { data, success: true, timestamp: '2026-09-24T00:00:00Z' };
}

const PROGRESS: BackendStudentProgress = {
  studentId: 'stu-1',
  courseId: 'c-1',
  xpTotal: 120,
  currentLives: 2,
  currentStreak: 3,
  maxStreak: 5,
  nodes: [
    { nodeId: 'n-1', status: 'completed' },
    { nodeId: 'n-2', status: 'enabled' },
    { nodeId: 'n-3', status: 'locked', blockReason: 'prerequisite_pending' },
    { nodeId: 'n-4', status: 'locked', blockReason: 'something_new' },
  ],
};

const UNLOCKED_DETAIL: BackendNodeDetail = {
  id: 'n-1',
  status: 'UNLOCKED',
  title: 'Intro',
  type: 'CONTENT',
  mandatory: true,
  readByMe: false,
};

const LEVEL: BackendStudentLevel = {
  level: 1,
  totalXp: 450,
  currentLevelXp: 0,
  nextLevelXp: 500,
  xpToNextLevel: 50,
  maxLevel: false,
};

const MATERIALS: BackendCourseMaterials = {
  courseId: 'c-1',
  units: [
    {
      sectionId: 's-1',
      name: 'Unidad 1',
      materials: [
        {
          nodeId: 'n-1',
          contentId: 'c-1',
          title: 'Guía',
          type: 'FILE',
          status: 'PUBLISHED',
          accessUrl: 'https://files.example/guide',
          accessUrlExpiresAt: '2026-12-31T23:59:59Z',
        },
        { nodeId: 'n-2', contentId: 'c-2', status: 'LOCKED' },
      ],
    },
  ],
};

class HttpGenericServiceStub {
  levelHandler: (() => Observable<unknown>) | undefined;
  lastEndpoint = '';
  lastBody: unknown;
  lastOptions: RequestOptions | undefined;
  readonly putCalls: { endpoint: string; body: unknown }[] = [];
  patchHandler: ((endpoint: string, body: unknown) => Observable<never>) | undefined;
  putHandler: ((endpoint: string, body: unknown) => Observable<unknown>) | undefined;
  readonly writeEndpoints: string[] = [];
  /** Failure the next POST answers, e.g. a problem+json the API returned. */
  postHandler: ((endpoint: string, body: unknown) => Observable<never>) | undefined;
  /** Entity the next POST answers instead of the default created section. */
  postResult: unknown;
  nodeDetail: BackendNodeDetail = UNLOCKED_DETAIL;
  materialsHandler: (endpoint: string) => Observable<unknown> = () => of(wrap(MATERIALS));
  getHandler: ((endpoint: string) => Observable<unknown>) | undefined;
  readonly getEndpoints: string[] = [];
  readonly getOptions: (RequestOptions | undefined)[] = [];

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.lastEndpoint = endpoint;
    this.getEndpoints.push(endpoint);
    this.getOptions.push(options);
    if (this.getHandler) {
      return this.getHandler(endpoint) as Observable<T>;
    }
    if (endpoint.endsWith('/materials')) {
      return this.materialsHandler(endpoint) as Observable<T>;
    }
    if (endpoint.endsWith('/progress')) {
      return of(wrap(PROGRESS) as T);
    }
    if (endpoint.endsWith('/students/me/level')) {
      return (this.levelHandler?.() ?? of(wrap(LEVEL))) as Observable<T>;
    }
    if (endpoint.includes('/nodes/')) {
      return of(wrap(this.nodeDetail) as T);
    }
    return of(envelope() as T);
  }

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.lastEndpoint = endpoint;
    this.lastBody = body;
    this.lastOptions = options;
    if (this.postHandler) {
      return this.postHandler(endpoint, body);
    }
    if (this.postResult) {
      return of(wrap(this.postResult) as T);
    }
    // POST /sections returns the created section itself, not the whole roadmap.
    const parsed = body as BackendSectionRequest;
    const created: BackendSectionResponse = {
      id: 's-2',
      name: parsed.name,
      sortOrder: parsed.sortOrder,
      biome: parsed.biome,
      nodes: [],
    };
    return of(wrap(created) as T);
  }

  put<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.lastEndpoint = endpoint;
    this.lastBody = body;
    this.lastOptions = options;
    if (endpoint.includes('/nodes/')) this.writeEndpoints.push(endpoint);
    if (this.putHandler) return this.putHandler(endpoint, body) as Observable<T>;
    if (endpoint.includes('/nodes/')) {
      const node = ROADMAP.sections[0].nodes.find(entry => endpoint.endsWith(`/${entry.id}`));
      return of(wrap({ ...node, ...(body as object) }) as T);
    }
    this.putCalls.push({ endpoint, body });
    // PUT /sections/{id} and PUT /nodes/{id} return the updated entity itself.
    const sent = body as Partial<BackendSectionRequest>;
    return of(
      wrap({
        ...ROADMAP.sections[0],
        biome: sent.biome ?? null,
        availableFrom: sent.availableFrom ?? null,
        availableUntil: sent.availableUntil ?? null,
      }) as T,
    );
  }

  patch<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.writeEndpoints.push(endpoint);
    this.lastEndpoint = endpoint;
    this.lastBody = body;
    this.lastOptions = options;
    if (this.patchHandler) {
      return this.patchHandler(endpoint, body);
    }
    return of(wrap({ mode: 'OR', prerequisiteNodeIds: ['n-1'] }) as T);
  }

  delete<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.lastEndpoint = endpoint;
    this.lastOptions = options;
    return of(undefined as T);
  }
}

describe('HttpRoadmapAdapter', () => {
  let adapter: HttpRoadmapAdapter;
  let httpService: HttpGenericServiceStub;

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [HttpRoadmapAdapter, { provide: HttpGenericService, useValue: httpService }],
    });
    adapter = TestBed.inject(HttpRoadmapAdapter);
  });

  it('maps the backend roadmap to front sections and connections', () => {
    let roadmapId = '';
    let roadmapName = '';
    let connectionId = '';
    adapter.getRoadmap('c-1').subscribe(roadmap => {
      roadmapId = roadmap.courseCohortId;
      roadmapName = roadmap.name;
      connectionId = roadmap.connections[0]?.id ?? '';
    });

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1');
    expect(roadmapId).toBe('c-1');
    expect(roadmapName).toBe('c-1');
    expect(connectionId).toBe('n-1->n-2');
  });

  it('creates sections with the next sort order starting at 1 and a plain object body', () => {
    adapter
      .addSection('c-1', { name: 'Unit 2', xpThreshold: 100 })
      .subscribe(section => expect(section.order).toBe(2));

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1/sections');
    // No biome chosen: null, which the backend stores as meadow
    expect(httpService.lastBody).toEqual({ name: 'Unit 2', sortOrder: 2, biome: null });
  });

  it('saves the chosen biome and shows the one the backend stored', () => {
    let biome: string | undefined;
    adapter
      .addSection('c-1', { name: 'Moon', xpThreshold: 0, biome: 'Space' })
      .subscribe(section => (biome = section.biome));

    expect(httpService.lastBody).toEqual({ name: 'Moon', sortOrder: 2, biome: 'SPACE' });
    expect(biome).toBe('Space');
  });

  it('reads the rule of each unit from the roadmap, with its min_xp, next to the flat fields', () => {
    const withRules: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [
        ROADMAP.sections[0],
        {
          id: 's-2',
          name: 'Unit 2',
          sortOrder: 2,
          nodes: [],
          rule: { op: 'AND', operands: [{ elementId: 's-1' }], minXp: 500 },
        },
        {
          id: 's-3',
          name: 'Unit 3',
          sortOrder: 3,
          nodes: [],
          rule: { op: 'OR', operands: [{ elementId: 's-1' }, { elementId: 's-2' }] },
        },
      ],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(withRules) as T);
    let sections: Section[] = [];
    adapter.getRoadmap('c-1').subscribe(roadmap => (sections = roadmap.sections));

    expect(sections[0].rule).toBeUndefined();
    expect(sections[1].rule).toEqual({ op: 'AND', operands: [{ elementId: 's-1' }], minXp: 500 });
    expect(sections[1].prerequisiteSectionIds).toEqual(['s-1']);
    expect(sections[2].rule).toBeUndefined();
    expect(sections[2]).toMatchObject({
      prerequisiteMode: 'OR',
      prerequisiteSectionIds: ['s-1', 's-2'],
    });
  });

  it('reads each section biome from the roadmap (none = meadow)', () => {
    const withBiome: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [{ ...ROADMAP.sections[0], biome: 'LAVA' }],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(withBiome) as T);
    let biome: string | undefined = 'unset';
    adapter.getRoadmap('c-1').subscribe(roadmap => (biome = roadmap.sections[0].biome));

    expect(biome).toBe('Nether');
  });

  it('keeps the biome of a section when an edit does not choose one (PUT is a full replacement)', () => {
    const withBiome: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [{ ...ROADMAP.sections[0], biome: 'SNOW' }],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(withBiome) as T);
    let biome: string | undefined;
    adapter
      .updateSection('c-1', 's-1', { name: 'Renamed', xpThreshold: 0 })
      .subscribe(section => (biome = section.biome));

    expect(httpService.lastBody).toEqual({ name: 'Renamed', sortOrder: 1, biome: 'SNOW' });
    expect(biome).toBe('Snow');
  });

  it('sends the biome when moving a section, so the move does not reset it', () => {
    const twoSections: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [
        { ...ROADMAP.sections[0], biome: 'SPACE' },
        { id: 's-2', name: 'Next', sortOrder: 2, nodes: [] },
      ],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(twoSections) as T);
    adapter.moveSection('c-1', 's-1', 'down').subscribe();

    expect(httpService.lastEndpoint).toBe('/roadmap/sections/s-1');
    expect(httpService.lastBody).toEqual({ name: 'Unit', sortOrder: 2, biome: 'SPACE' });
  });

  it.each(['up', 'down'] as const)(
    'moves a deep zone %s among siblings while preserving its metadata',
    direction => {
      const nested: BackendRoadmapResponse = {
        ...ROADMAP,
        sections: [
          {
            ...ROADMAP.sections[0],
            subsections: [
              {
                id: 'outer',
                name: 'Outer',
                sortOrder: 1,
                parentSectionId: 's-1',
                nodes: [],
                subsections: [
                  { id: 'z-1', name: 'First', sortOrder: 1, parentSectionId: 'outer', nodes: [] },
                  {
                    id: 'z-2',
                    name: 'Middle',
                    sortOrder: 2,
                    parentSectionId: 'outer',
                    nodes: [],
                    biome: 'SPACE',
                    availableFrom: '2026-01-10T10:00:00Z',
                  },
                  { id: 'z-3', name: 'Last', sortOrder: 3, parentSectionId: 'outer', nodes: [] },
                ],
              },
            ],
          },
        ],
      };
      httpService.get = <T>(): Observable<T> => of(wrap(nested) as T);

      adapter.moveSection('c-1', 'z-2', direction).subscribe();

      expect(httpService.lastEndpoint).toBe('/roadmap/sections/z-2');
      expect(httpService.lastBody).toEqual({
        name: 'Middle',
        sortOrder: direction === 'up' ? 1 : 3,
        biome: 'SPACE',
        availableFrom: '2026-01-10T10:00:00Z',
      });
    },
  );

  it('keeps the availability window when moving a section, so the move does not reset it', () => {
    const twoSections: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [
        { ...ROADMAP.sections[0], availableFrom: '2026-01-10T10:00:00Z' },
        { id: 's-2', name: 'Next', sortOrder: 2, nodes: [] },
      ],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(twoSections) as T);
    adapter.moveSection('c-1', 's-1', 'down').subscribe();

    expect(httpService.lastBody).toEqual({
      name: 'Unit',
      sortOrder: 2,
      biome: null,
      availableFrom: '2026-01-10T10:00:00Z',
    });
  });

  it('keeps the availability window of a section when an edit does not change it (PUT is a full replacement)', () => {
    const withWindow: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [
        {
          ...ROADMAP.sections[0],
          availableFrom: '2026-01-10T10:00:00Z',
          availableUntil: '2026-02-01T00:00:00Z',
        },
      ],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(withWindow) as T);
    let saved: Section | undefined;
    adapter
      .updateSection('c-1', 's-1', { name: 'Renamed', xpThreshold: 0 })
      .subscribe(section => (saved = section));

    expect(httpService.lastBody).toEqual({
      name: 'Renamed',
      sortOrder: 1,
      biome: null,
      availableFrom: '2026-01-10T10:00:00Z',
      availableUntil: '2026-02-01T00:00:00Z',
    });
    expect(saved).toMatchObject({
      availableFrom: '2026-01-10T10:00:00Z',
      availableUntil: '2026-02-01T00:00:00Z',
    });
  });

  it('reorders a root section swap with a single PATCH, preserving other fields (T-23a)', () => {
    const sections: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [
        { ...ROADMAP.sections[0], id: 's-1', name: 'Unit 1', sortOrder: 1, biome: 'SNOW' },
        { id: 's-2', name: 'Unit 2', sortOrder: 2, biome: 'DESERT', nodes: [] },
        { id: 's-3', name: 'Unit 3', sortOrder: 3, nodes: [] },
      ],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(sections) as T);
    let done = false;

    adapter.reorderSections('c-1', ['s-2', 's-1', 's-3']).subscribe(() => (done = true));

    expect(done).toBe(true);
    expect(httpService.writeEndpoints).toEqual(['/roadmap/sections/s-2']);
    expect(httpService.lastBody).toEqual({ sortOrder: 1 });
    expect(httpService.putCalls).toEqual([]);
  });

  it('reorderSections sends no requests when order is unchanged (T-62.5)', () => {
    const sections: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [
        { ...ROADMAP.sections[0], id: 's-1', name: 'Unit 1', sortOrder: 1 },
        { id: 's-2', name: 'Unit 2', sortOrder: 2, nodes: [] },
      ],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(sections) as T);
    let done = false;

    adapter.reorderSections('c-1', ['s-1', 's-2']).subscribe(() => (done = true));

    expect(done).toBe(true);
    expect(httpService.putCalls).toEqual([]);
  });

  it('maps reorderSections errors through fail(reorderSections) (T-62.5)', () => {
    const sections: BackendRoadmapResponse = {
      ...ROADMAP,
      sections: [{ ...ROADMAP.sections[0], id: 's-1', sortOrder: 1 }],
    };
    httpService.get = <T>(): Observable<T> => of(wrap(sections) as T);
    httpService.put = <T>(): Observable<T> =>
      throwError(() => new HttpErrorResponse({ status: 500 }));
    let failure: unknown;

    adapter
      .reorderSections('c-1', ['other', 's-1'])
      .subscribe({ error: (err: unknown) => (failure = err) });

    expect(failure).toBeInstanceOf(RoadmapApiError);
  });

  it('queues the sync, polls the job and reads the reconciled roadmap (T-37.2)', () => {
    httpService.postResult = DONE_SYNC_JOB;
    let names: string[] = [];
    adapter.syncSections('c-1').subscribe(roadmap => (names = roadmap.sections.map(s => s.name)));

    expect(httpService.lastBody).toEqual({});
    expect(httpService.getEndpoints).toContain('/roadmap/courses/c-1');
    expect(names).toEqual(['Unit']);
  });

  it('polls a running job until it finishes', async () => {
    vi.useFakeTimers();
    const running: BackendSyncJobResponse = { ...DONE_SYNC_JOB, status: 'RUNNING' };
    httpService.postResult = running;
    let polls = 0;
    httpService.getHandler = endpoint => {
      if (endpoint.includes('/sections/sync/job-1')) {
        polls += 1;
        return of(wrap(polls < 2 ? running : DONE_SYNC_JOB));
      }
      return of(envelope());
    };
    let names: string[] = [];

    adapter.syncSections('c-1').subscribe(roadmap => (names = roadmap.sections.map(s => s.name)));
    await vi.advanceTimersByTimeAsync(2000);
    vi.useRealTimers();

    expect(polls).toBe(2);
    expect(names).toEqual(['Unit']);
  });

  it('does not cancel a slow poll with the next tick', async () => {
    vi.useFakeTimers();
    const queued: BackendSyncJobResponse = { ...DONE_SYNC_JOB, status: 'QUEUED' };
    httpService.postResult = queued;
    let polls = 0;
    httpService.getHandler = endpoint => {
      if (!endpoint.includes('/sections/sync/job-1')) return of(envelope());
      polls += 1;
      // The first poll takes 1.5 s: the tick at 2 s must not cancel it.
      return polls === 1
        ? timer(1500).pipe(map(() => wrap(DONE_SYNC_JOB)))
        : of(wrap(DONE_SYNC_JOB));
    };
    let names: string[] = [];

    adapter.syncSections('c-1').subscribe(roadmap => (names = roadmap.sections.map(s => s.name)));
    await vi.advanceTimersByTimeAsync(2600);
    vi.useRealTimers();

    expect(polls).toBe(1);
    expect(names).toEqual(['Unit']);
  });

  it('retries a failed poll instead of aborting a job that is still running', async () => {
    vi.useFakeTimers();
    const queued: BackendSyncJobResponse = { ...DONE_SYNC_JOB, status: 'QUEUED' };
    httpService.postResult = queued;
    let polls = 0;
    httpService.getHandler = endpoint => {
      if (!endpoint.includes('/sections/sync/job-1')) return of(envelope());
      // defer so a retry subscribes again, like HttpClient re-issuing the request.
      return defer(() => {
        polls += 1;
        // A 503 of one poll is transient: the job keeps running on the server.
        return polls === 1
          ? throwError(() => new HttpErrorResponse({ status: 503 }))
          : of(wrap(DONE_SYNC_JOB));
      });
    };
    let names: string[] = [];

    adapter.syncSections('c-1').subscribe(roadmap => (names = roadmap.sections.map(s => s.name)));
    await vi.advanceTimersByTimeAsync(2600);
    vi.useRealTimers();

    expect(polls).toBe(2);
    expect(names).toEqual(['Unit']);
  });

  it('reports a failed job with its status and code, so the editor can explain it', async () => {
    vi.useFakeTimers();
    const queued: BackendSyncJobResponse = { ...DONE_SYNC_JOB, status: 'QUEUED' };
    httpService.postResult = queued;
    httpService.getHandler = endpoint =>
      endpoint.includes('/sections/sync/job-1')
        ? of(
            wrap({
              ...DONE_SYNC_JOB,
              status: 'FAILED',
              lastErrorStatus: 400,
              lastErrorCode: 'ROADMAP_COURSES_SECTION_ORDER_INVALID',
            }),
          )
        : of(envelope());
    let failure: RoadmapApiError | undefined;

    adapter.syncSections('c-1').subscribe({ error: (err: RoadmapApiError) => (failure = err) });
    await vi.advanceTimersByTimeAsync(1000);
    vi.useRealTimers();

    expect(failure?.status).toBe(400);
    expect(failure?.code).toBe('ROADMAP_COURSES_SECTION_ORDER_INVALID');
  });

  it('ends the sync with a timeout when the poll never answers', async () => {
    vi.useFakeTimers();
    const queued: BackendSyncJobResponse = { ...DONE_SYNC_JOB, status: 'QUEUED' };
    httpService.postResult = queued;
    httpService.getHandler = endpoint =>
      endpoint.includes('/sections/sync/job-1') ? NEVER : of(envelope());
    let failure: RoadmapApiError | undefined;

    adapter.syncSections('c-1').subscribe({ error: (err: RoadmapApiError) => (failure = err) });
    await vi.advanceTimersByTimeAsync(31_000);
    vi.useRealTimers();

    expect(failure?.status).toBe(504);
    expect(failure?.code).toBe('SYNC_TIMEOUT');
  });

  it('keeps the status of a failed sync, so the editor knows whether to offer a retry', () => {
    httpService.post = <T>(): Observable<T> =>
      throwError(() => new HttpErrorResponse({ status: 503 }));
    let failure: unknown;
    adapter.syncSections('c-1').subscribe({ error: (err: unknown) => (failure = err) });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect((failure as RoadmapApiError).status).toBe(503);
  });

  it('never copies the transport text of a non-problem failure into the error message', () => {
    httpService.post = <T>(): Observable<T> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 0,
            url: 'http://internal-host/api/roadmap/courses/c-1/sections/sync',
          }),
      );
    let failure: unknown;
    adapter.syncSections('c-1').subscribe({ error: (err: unknown) => (failure = err) });

    const message = (failure as RoadmapApiError).message;
    expect(message).not.toContain('Http failure');
    expect(message).not.toContain('internal-host');
    expect(message).toContain('The roadmap request could not be completed');
  });

  it('carries the backend trace_id of a rejected sync, to correlate it with support', () => {
    httpService.post = <T>(): Observable<T> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              title: 'Invalid catalog',
              detail:
                'Courses devolvió la unidad Unidad II en la posición 1, que está inválida o repetida.',
              code: 'ROADMAP_COURSES_SECTION_ORDER_INVALID',
              traceId: '9f5c0b7527da15548cc678675730acd1',
            },
          }),
      );
    let failure: RoadmapApiError | undefined;
    adapter.syncSections('c-1').subscribe({ error: (err: RoadmapApiError) => (failure = err) });

    expect(failure?.status).toBe(400);
    expect(failure?.traceId).toBe('9f5c0b7527da15548cc678675730acd1');
    expect(failure?.code).toBe('ROADMAP_COURSES_SECTION_ORDER_INVALID');
  });

  it('carries the named params of a rejected sync, so the screen can explain it', () => {
    const params = { name: 'Unidad II', position: 1 };
    httpService.post = <T>(): Observable<T> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              title: 'Bad Request',
              detail:
                'Courses devolvió la unidad Unidad II en la posición 1, que está inválida o repetida.',
              code: 'ROADMAP_COURSES_SECTION_ORDER_INVALID',
              params,
            },
          }),
      );
    let failure: RoadmapApiError | undefined;
    adapter.syncSections('c-1').subscribe({ error: (err: RoadmapApiError) => (failure = err) });

    expect(failure?.status).toBe(400);
    expect(failure?.code).toBe('ROADMAP_COURSES_SECTION_ORDER_INVALID');
    expect(failure?.params).toEqual(params);
  });

  it('saves rules through PATCH /rules as a one-level tree', () => {
    adapter.updateRules('c-1', 'n-2', 'OR', ['n-1']).subscribe(rules => {
      expect(rules).toEqual({ nodeId: 'n-2', mode: 'OR', prerequisiteNodeIds: ['n-1'] });
    });

    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-2/rules');
    expect(httpService.lastBody).toEqual({ rule: { op: 'OR', operands: [{ elementId: 'n-1' }] } });
  });

  it('saves a rule with groups through PATCH /rules with { rule } and reads the tree back', () => {
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'n-1' },
        { op: 'OR', operands: [{ elementId: 'n-3' }, { elementId: 'n-4' }] },
      ],
    };
    httpService.patchHandler = (): Observable<never> =>
      of(
        wrap({ nodeId: 'n-5', mode: 'AND', prerequisiteNodeIds: ['n-1', 'n-3', 'n-4'], rule }),
      ) as Observable<never>;
    let saved: unknown;
    adapter.updateRuleTree('c-1', 'n-5', rule).subscribe(rules => (saved = rules));

    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-5/rules');
    expect(httpService.lastBody).toEqual({ rule });
    expect(saved).toEqual({
      nodeId: 'n-5',
      mode: 'AND',
      prerequisiteNodeIds: ['n-1', 'n-3', 'n-4'],
      rule,
    });
  });

  it('surfaces the 400 of a rule tree the backend rejects', () => {
    httpService.patchHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              type: 'https://tpi.utn.frc/errors/node.rule-invalid',
              title: 'Invalid rule',
              detail: 'Empty group',
              status: 400,
            },
          }),
      );
    let failure: RoadmapApiError | undefined;
    adapter
      .updateRuleTree('c-1', 'n-5', { op: 'AND', operands: [{ op: 'OR', operands: [] }] })
      .subscribe({ error: (error: RoadmapApiError) => (failure = error) });

    expect(failure?.status).toBe(400);
    expect(failure?.code).toBe('node.rule-invalid');
  });

  it('does not rewrite the groups of a node when an edge is added or removed', () => {
    httpService.getHandler = (): Observable<unknown> =>
      of(
        wrap({
          ...ROADMAP,
          sections: [
            {
              ...ROADMAP.sections[0],
              nodes: [
                ...ROADMAP.sections[0].nodes,
                {
                  id: 'n-3',
                  type: 'EXAM',
                  name: 'Combined',
                  sortOrder: 3,
                  mandatory: true,
                  prerequisiteNodeIds: ['n-1', 'n-2'],
                  rule: {
                    op: 'AND',
                    operands: [
                      { elementId: 'n-1' },
                      { op: 'OR', operands: [{ elementId: 'n-2' }, { elementId: 'n-1' }] },
                    ],
                  },
                },
              ],
            },
          ],
        }),
      );
    const failures: RoadmapApiError[] = [];
    adapter
      .addConnection('c-1', 'n-2', 'n-3')
      .subscribe({ error: (error: RoadmapApiError) => failures.push(error) });
    adapter
      .removeConnection('c-1', 'n-1->n-3')
      .subscribe({ error: (error: RoadmapApiError) => failures.push(error) });

    expect(failures.map(failure => [failure.status, failure.code])).toEqual([
      [409, 'node.rule-combined'],
      [409, 'node.rule-combined'],
    ]);
    expect(httpService.writeEndpoints).toEqual([]);
  });

  it('saves unit rules through PATCH /sections/{id}/rules with mode and unit ids', () => {
    let done = false;
    adapter.updateSectionRules('c-1', 's-2', 'AND', ['s-1']).subscribe(() => (done = true));

    expect(httpService.lastEndpoint).toBe('/roadmap/sections/s-2/rules');
    expect(httpService.lastBody).toEqual({ mode: 'AND', prerequisiteSectionIds: ['s-1'] });
    expect(done).toBe(true);
  });

  it('saves a unit rule with a minimum XP as { rule } on the same PATCH, with min_xp on the group', () => {
    const rule: RuleGroup = { op: 'AND', operands: [{ elementId: 's-2' }], minXp: 500 };
    let done = false;
    adapter.updateSectionRuleTree('c-1', 's-4', rule).subscribe(() => (done = true));

    expect(httpService.lastEndpoint).toBe('/roadmap/sections/s-4/rules');
    expect(httpService.lastBody).toEqual({ rule });
    expect(done).toBe(true);
  });

  it('surfaces the 400 of a unit rule the backend rejects, such as a minimum XP it does not enforce yet', () => {
    httpService.patchHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              type: 'https://tpi.utn.frc/errors/rule.min-xp-not-enforced',
              title: 'Not enforced',
              detail: 'min_xp is not enforced yet',
              status: 400,
            },
          }),
      );
    let failure: RoadmapApiError | undefined;
    adapter
      .updateSectionRuleTree('c-1', 's-4', { op: 'AND', operands: [], minXp: 100 })
      .subscribe({ error: (error: RoadmapApiError) => (failure = error) });

    expect(failure?.status).toBe(400);
    expect(failure?.code).toBe('rule.min-xp-not-enforced');
  });

  it('updates availability through PATCH /nodes/{id}/availability (T-41.3)', () => {
    httpService.patchHandler = (endpoint: string, body: unknown): Observable<never> => {
      void endpoint;
      const parsed = body as Record<string, unknown>;
      const updated = {
        id: 'n-2',
        type: 'EXAM',
        name: 'Final',
        sortOrder: 2,
        mandatory: true,
        available: parsed['available'],
      };
      return of(wrap(updated) as never) as unknown as Observable<never>;
    };

    let available: boolean | undefined;
    adapter.updateAvailability('c-1', 'n-2', false).subscribe(activity => {
      available = activity.available;
    });

    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-2/availability');
    expect(httpService.lastBody).toEqual({ available: false });
    expect(available).toBe(false);
  });

  it('turns the AI of a node on through PATCH /nodes/{id}/ai', () => {
    httpService.patchHandler = (endpoint: string, body: unknown): Observable<never> => {
      void endpoint;
      const parsed = body as Record<string, unknown>;
      const updated = {
        id: 'n-2',
        type: 'CONTENT',
        name: 'Lectura',
        sortOrder: 1,
        mandatory: true,
        usesAi: parsed['usesAi'],
      };
      return of(wrap(updated) as never) as unknown as Observable<never>;
    };

    let usesAi: boolean | undefined;
    adapter.updateAiUsage('c-1', 'n-2', true).subscribe(activity => {
      usesAi = activity.usesAi;
    });

    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-2/ai');
    expect(httpService.lastBody).toEqual({ usesAi: true, aiMode: null, agentLevel: null });
    expect(usesAi).toBe(true);
  });

  it('sends the contract 02 bodies of PATCH /nodes/{id}/ai', () => {
    const bodies: unknown[] = [];
    httpService.patchHandler = (endpoint: string, body: unknown): Observable<never> => {
      void endpoint;
      bodies.push(body);
      const parsed = body as Record<string, unknown>;
      return of(
        wrap({
          id: 'n-2',
          type: 'CONTENT',
          name: 'Lectura',
          sortOrder: 1,
          mandatory: true,
          usesAi: parsed['usesAi'],
          aiMode: parsed['aiMode'],
          agentLevel: parsed['agentLevel'],
        }) as never,
      ) as unknown as Observable<never>;
    };

    adapter.updateAiUsage('c-1', 'n-2', true, { aiMode: 'TUTOR', agentLevel: null }).subscribe();
    adapter
      .updateAiUsage('c-1', 'n-2', true, { aiMode: 'AGENT', agentLevel: 'ASSISTED' })
      .subscribe();
    adapter
      .updateAiUsage('c-1', 'n-2', false, { aiMode: 'AGENT', agentLevel: 'AGENTIC' })
      .subscribe();
    let inherited: unknown;
    adapter.updateAiUsage('c-1', 'n-2', null).subscribe(activity => (inherited = activity.usesAi));

    expect(bodies).toEqual([
      { usesAi: true, aiMode: 'TUTOR', agentLevel: null },
      { usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' },
      { usesAi: false, aiMode: null, agentLevel: null },
      { usesAi: null, aiMode: null, agentLevel: null },
    ]);
    expect(inherited).toBeUndefined();
  });

  it('lists files and links as materials for each roadmap unit, including roadmap-owned units', () => {
    httpService.getHandler = (): Observable<unknown> =>
      of([
        { id: 'm-1', type: 'FILE', title: 'Guía' },
        { id: 'm-2', type: 'LINK', title: 'Sitio' },
      ]);

    let materials: unknown;
    adapter
      .listSectionMaterials('c-1', [
        { id: 's-1', name: 'Unit' },
        { id: 's-2', name: 'Not in Courses' },
      ])
      .subscribe(result => (materials = result));

    expect(httpService.getEndpoints).toEqual([
      '/course/course-cohorts/c-1/contents?include_sections=true',
    ]);
    expect(materials).toEqual({
      's-1': {
        matched: true,
        materials: [
          { contentId: 'm-1', title: 'Guía' },
          { contentId: 'm-2', title: 'Sitio' },
        ],
      },
      's-2': {
        matched: true,
        materials: [
          { contentId: 'm-1', title: 'Guía' },
          { contentId: 'm-2', title: 'Sitio' },
        ],
      },
    });
  });

  it('PATCHes visibility for an OWN section using isVisible and maps the updated state', () => {
    httpService.patchHandler = (endpoint: string, body: unknown): Observable<never> => {
      expect(endpoint).toBe('/roadmap/sections/s-1');
      expect(body).toEqual({ isVisible: false });
      return of(
        wrap({
          id: 's-1',
          name: 'Own unit',
          sortOrder: 1,
          isVisible: false,
          nodes: [],
        }),
      ) as Observable<never>;
    };
    let saved: Section | undefined;
    adapter.updateSectionVisibility('c-1', 's-1', false).subscribe(section => (saved = section));

    expect(saved?.visible).toBe(false);
  });

  it('reports a Courses failure while listing materials as a RoadmapApiError', () => {
    httpService.getHandler = (): Observable<unknown> =>
      throwError(() => new HttpErrorResponse({ status: 503 }));

    let failure: unknown;
    adapter
      .listSectionMaterials('c-1', [{ id: 's-1', name: 'Unit' }])
      .subscribe({ error: (err: unknown) => (failure = err) });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect((failure as RoadmapApiError).status).toBe(503);
  });

  it('patches only the fields that changed, leaving the saved window and limits alone', () => {
    httpService.patchHandler = (endpoint: string, body: unknown): Observable<never> => {
      void endpoint;
      const parsed = body as Record<string, unknown>;
      const updated = {
        id: 'n-2',
        type: 'EXAM',
        name: (parsed['name'] as string) ?? 'Final',
        sortOrder: 2,
        mandatory: true,
        livesPolicy: (parsed['livesPolicy'] as string) ?? 'RECOVERY',
      };
      return of(wrap(updated) as never) as unknown as Observable<never>;
    };

    let activityId = '';
    let livesPolicy: string | undefined;
    adapter
      .updateActivity('c-1', 's-1', 'n-2', {
        name: 'Final v2',
        type: 'boss',
        isMandatory: true,
        livesPolicy: 'RECOVERY',
      })
      .subscribe(activity => {
        activityId = activity.id;
        livesPolicy = activity.livesPolicy;
      });

    const body = httpService.lastBody as Record<string, unknown>;
    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-2');
    // A partial update carries only what changed: the window and the limits are not patchable,
    // and an exam has no lives policy (T-41.3), so the one the caller passed never travels.
    expect(body).toEqual({ name: 'Final v2' });
    expect(body['lifeRecovery']).toBeUndefined();
    expect(httpService.writeEndpoints).toEqual(['/roadmap/nodes/n-2']);
    expect(activityId).toBe('n-2');
    expect(livesPolicy).toBe('RECOVERY');
  });

  it('replaces the window and the challenge limits through the full PUT', () => {
    const dto = {
      name: 'Challenge',
      type: 'practical-challenge' as const,
      isMandatory: true,
      challengeId: 'challenge-1',
      availableFrom: '2026-10-23T10:00:00Z',
      availableUntil: '2026-10-24T10:00:00Z',
      allowedRetries: 2,
      timeLimitMinutes: 45,
      replaceBoundaries: true,
    };
    adapter.updateActivity('c-1', 's-1', 'n-2', dto).subscribe();
    expect(httpService.lastBody).toMatchObject({
      sortOrder: 2,
      availableFrom: dto.availableFrom,
      availableUntil: dto.availableUntil,
      allowedRetries: 2,
      timeLimitMinutes: 45,
    });

    // Emptying the fields is the full replacement saying «no bound / no limit»: they travel absent.
    adapter
      .updateActivity('c-1', 's-1', 'n-2', {
        name: dto.name,
        type: dto.type,
        isMandatory: true,
        challengeId: dto.challengeId,
        replaceBoundaries: true,
      })
      .subscribe();
    expect(httpService.lastBody).not.toHaveProperty('availableFrom');
    expect(httpService.lastBody).not.toHaveProperty('availableUntil');
    expect(httpService.lastBody).not.toHaveProperty('timeLimitMinutes');
  });

  it('keeps the saved window and limits when the edit only renames the node', () => {
    const existing = structuredClone(ROADMAP);
    existing.sections[0].nodes[1] = {
      ...existing.sections[0].nodes[1],
      availableFrom: '2026-10-23T10:00:00Z',
      availableUntil: '2026-10-24T10:00:00Z',
      allowedRetries: 3,
      timeLimitMinutes: 30,
    };
    httpService.getHandler = (): Observable<unknown> => of(wrap(existing));

    adapter
      .updateActivity('c-1', 's-1', 'n-2', {
        name: 'Renamed',
        type: 'boss',
        isMandatory: true,
      })
      .subscribe();

    // A PATCH cannot touch them, so the window and the limits stay exactly as they were.
    expect(httpService.lastBody).toEqual({ name: 'Renamed' });
    for (const key of ['availableFrom', 'availableUntil', 'allowedRetries', 'timeLimitMinutes']) {
      expect(httpService.lastBody).not.toHaveProperty(key);
    }
  });

  it('does not write the node when the edit changes nothing', () => {
    adapter
      .updateActivity('c-1', 's-1', 'n-2', { name: 'Final', type: 'boss', isMandatory: true })
      .subscribe();

    expect(httpService.writeEndpoints).toEqual([]);
  });

  it('edits nodes inside a subsection without treating them as missing', () => {
    const roadmap = structuredClone(ROADMAP);
    roadmap.sections[0].subsections = [
      {
        id: 'sub-1',
        name: 'Subsection',
        sortOrder: 1,
        nodes: [{ ...ROADMAP.sections[0].nodes[0], id: 'sub-node', sortOrder: 7 }],
      },
    ];
    httpService.getHandler = (): Observable<unknown> => of(wrap(roadmap));
    let failed = false;
    adapter
      .updateActivity('c-1', 'sub-1', 'sub-node', {
        name: 'Renamed',
        type: 'theory',
        isMandatory: false,
      })
      .subscribe({
        error: () => {
          failed = true;
        },
      });
    expect(failed).toBe(false);
    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/sub-node');
    expect(httpService.lastBody).toEqual({ name: 'Renamed' });
  });

  it('renames a zone inside a zone, not only a unit (HU-58)', () => {
    const roadmap = structuredClone(ROADMAP);
    roadmap.sections[0].subsections = [
      {
        id: 'sub-1',
        name: 'Subsection',
        sortOrder: 1,
        nodes: [],
        subsections: [{ id: 'sub-1a', name: 'Inner', sortOrder: 3, biome: 'SNOW', nodes: [] }],
      },
    ];
    httpService.getHandler = (): Observable<unknown> => of(wrap(roadmap));
    let failed = false;
    adapter
      .updateSection('c-1', 'sub-1a', { name: 'Inner renamed', xpThreshold: 0 })
      .subscribe({ error: () => (failed = true) });

    expect(failed).toBe(false);
    expect(httpService.lastEndpoint).toBe('/roadmap/sections/sub-1a');
    expect(httpService.lastBody).toEqual({ name: 'Inner renamed', sortOrder: 3, biome: 'SNOW' });
  });

  describe('linking a Courses material (T-04.3)', () => {
    const theory = {
      name: 'Intro',
      type: 'theory',
      isMandatory: false,
      allowedRetries: 0,
    } as const;

    beforeEach(() => {
      // Every PATCH answers the content node, linked to whatever the body asked for.
      httpService.patchHandler = (endpoint: string, body: unknown): Observable<never> => {
        const sent = body as { contentId?: string | null };
        const node = { ...ROADMAP.sections[0].nodes[0], contentId: sent.contentId ?? null };
        void endpoint;
        return of(wrap(node) as never) as unknown as Observable<never>;
      };
    });

    it('links the chosen material once the node is resolved', () => {
      let contentId: string | undefined;
      adapter
        .updateActivity('c-1', 's-1', 'n-1', { ...theory, contentId: 'mat-1' })
        .subscribe(activity => (contentId = activity.contentId));

      // The node body itself did not change, so only the material endpoint is written.
      expect(httpService.writeEndpoints).toEqual(['/roadmap/nodes/n-1/content']);
      expect(httpService.lastBody).toEqual({ contentId: 'mat-1' });
      expect(contentId).toBe('mat-1');
    });

    it('unlinks the material when the teacher clears it', () => {
      const linked = structuredClone(ROADMAP);
      linked.sections[0].nodes[0].contentId = 'mat-1';
      httpService.getHandler = (): Observable<unknown> => of(wrap(linked));

      adapter.updateActivity('c-1', 's-1', 'n-1', { ...theory, contentId: null }).subscribe();

      expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-1/content');
      expect(httpService.lastBody).toEqual({ contentId: null });
    });

    it('does not call the content endpoint when the material did not change', () => {
      adapter.updateActivity('c-1', 's-1', 'n-1', theory).subscribe();
      adapter.updateActivity('c-1', 's-1', 'n-1', { ...theory, contentId: null }).subscribe();

      // Nothing of the node body changed and the material is the same: no write at all.
      expect(httpService.writeEndpoints).toEqual([]);
    });

    it('links the material of a new node once it is created', () => {
      httpService.postResult = { ...ROADMAP.sections[0].nodes[0], id: 'n-9' };

      adapter.addActivity('c-1', 's-1', { ...theory, contentId: 'mat-1' }).subscribe();

      // The node is enabled right after its material, so the enable is the last write.
      expect(httpService.writeEndpoints).toEqual([
        '/roadmap/nodes/n-9/content',
        '/roadmap/nodes/n-9/availability',
      ]);
      expect(httpService.lastBody).toEqual({ available: true });
    });

    describe('creating a content node with its material (ROADMAP_CONTENT_REQUIRED)', () => {
      /** The node the backend answers for the create: not startable, no material yet. */
      const CREATED = { ...ROADMAP.sections[0].nodes[0], id: 'n-9', available: false };

      /** Captures the body of the POST and answers the created node. */
      function captureCreate(): { posted: () => unknown } {
        let posted: unknown;
        httpService.postHandler = (_endpoint: string, body: unknown): Observable<never> => {
          posted = body;
          return of(wrap(CREATED) as never) as unknown as Observable<never>;
        };
        return { posted: (): unknown => posted };
      }

      /** Answers each PATCH like the backend: the node comes back with what was sent. */
      function answerPatches(): void {
        httpService.patchHandler = (endpoint: string, body: unknown): Observable<never> => {
          const sent = body as { available?: boolean; contentId?: string | null };
          const node = endpoint.endsWith('/availability')
            ? { ...CREATED, available: sent.available }
            : { ...CREATED, contentId: sent.contentId ?? null };
          return of(wrap(node) as never) as unknown as Observable<never>;
        };
      }

      it('creates the node not startable, links the material, then enables it', () => {
        answerPatches();
        const { posted } = captureCreate();
        let created: Activity | undefined;

        adapter
          .addActivity('c-1', 's-1', { ...theory, contentId: 'mat-1', available: true })
          .subscribe(activity => (created = activity));

        expect(posted()).toMatchObject({ available: false });
        expect(httpService.writeEndpoints).toEqual([
          '/roadmap/nodes/n-9/content',
          '/roadmap/nodes/n-9/availability',
        ]);
        expect(httpService.lastBody).toEqual({ available: true });
        expect(created).toMatchObject({ id: 'n-9', available: true, sectionId: 's-1' });
      });

      it('keeps the node waiting when the teacher asked it not available: no enable', () => {
        answerPatches();
        const { posted } = captureCreate();

        adapter
          .addActivity('c-1', 's-1', { ...theory, contentId: 'mat-1', available: false })
          .subscribe();

        expect(posted()).toMatchObject({ available: false });
        expect(httpService.writeEndpoints).toEqual(['/roadmap/nodes/n-9/content']);
      });

      it('treats a missing availability as available: posts false, then enables', () => {
        answerPatches();
        const { posted } = captureCreate();

        adapter.addActivity('c-1', 's-1', { ...theory, contentId: 'mat-1' }).subscribe();

        expect(posted()).toMatchObject({ available: false });
        expect(httpService.writeEndpoints).toEqual([
          '/roadmap/nodes/n-9/content',
          '/roadmap/nodes/n-9/availability',
        ]);
      });

      it('leaves a challenge node unchanged: no availability in the body, no extra write', () => {
        const { posted } = captureCreate();

        adapter
          .addActivity('c-1', 's-1', {
            name: 'Recursión',
            type: 'theoretical-challenge',
            isMandatory: false,
            challengeId: 'ch-1',
          })
          .subscribe();

        expect(posted()).not.toHaveProperty('available');
        expect(httpService.writeEndpoints).toEqual([]);
      });

      it('reports a failed enable as CONTENT_LINK_FAILED, with the node that was saved', () => {
        httpService.patchHandler = (endpoint: string): Observable<never> =>
          endpoint.endsWith('/availability')
            ? throwError(() => new HttpErrorResponse({ status: 500 }))
            : (of(wrap(CREATED)) as unknown as Observable<never>);
        captureCreate();
        let failure: (RoadmapApiError & { createdActivity?: Activity }) | undefined;

        adapter.addActivity('c-1', 's-1', { ...theory, contentId: 'mat-1' }).subscribe({
          error: (error: RoadmapApiError & { createdActivity?: Activity }) => (failure = error),
        });

        expect(failure?.code).toBe(CONTENT_LINK_FAILED);
        expect(failure?.createdActivity).toMatchObject({ id: 'n-9', sectionId: 's-1' });
      });
    });

    /** The node is saved, and only the content endpoint rejects the material. */
    function rejectTheLink(): void {
      httpService.patchHandler = (endpoint: string): Observable<never> =>
        endpoint.endsWith('/content')
          ? throwError(() => new HttpErrorResponse({ status: 409, error: { detail: 'Draft' } }))
          : (of(wrap(ROADMAP.sections[0].nodes[0])) as unknown as Observable<never>);
    }

    it('tells a rejected material apart from a node that was not created', () => {
      httpService.postResult = { ...ROADMAP.sections[0].nodes[0], id: 'n-9' };
      rejectTheLink();
      let failure: RoadmapApiError | undefined;

      adapter
        .addActivity('c-1', 's-1', { ...theory, contentId: 'mat-1' })
        .subscribe({ error: (error: RoadmapApiError) => (failure = error) });

      expect(failure?.code).toBe(CONTENT_LINK_FAILED);
      expect(failure?.status).toBe(409);
    });

    it('tells a rejected material apart from an edit that was not saved', () => {
      rejectTheLink();
      let failure: RoadmapApiError | undefined;

      adapter
        .updateActivity('c-1', 's-1', 'n-1', { ...theory, contentId: 'mat-1' })
        .subscribe({ error: (error: RoadmapApiError) => (failure = error) });

      expect(failure?.code).toBe(CONTENT_LINK_FAILED);
    });

    it('does not report a material problem when it is the node that fails to save', () => {
      httpService.patchHandler = (): Observable<never> =>
        throwError(() => new HttpErrorResponse({ status: 500 }));
      let failure: RoadmapApiError | undefined;

      adapter
        .updateActivity('c-1', 's-1', 'n-1', { ...theory, name: 'Intro v2', contentId: 'mat-1' })
        .subscribe({ error: (error: RoadmapApiError) => (failure = error) });

      expect(failure?.code).not.toBe(CONTENT_LINK_FAILED);
      expect(httpService.writeEndpoints).toEqual(['/roadmap/nodes/n-1']);
    });
  });

  describe('start and end of a unit (HU-64)', () => {
    it('saves only the name and text of a start through PATCH /nodes/{id} and maps it back', () => {
      httpService.patchHandler = (): Observable<never> =>
        of(
          wrap({
            id: 'start-1',
            type: 'START',
            name: 'Arranque',
            description: 'Empezamos acá',
            sortOrder: 0,
            mandatory: true,
          }),
        ) as Observable<never>;
      let saved: Activity | undefined;

      adapter
        .updateBoundaryText('c-1', 's-1', 'start-1', {
          name: 'Arranque',
          description: 'Empezamos acá',
        })
        .subscribe(activity => (saved = activity));

      expect(httpService.lastEndpoint).toBe('/roadmap/nodes/start-1');
      expect(httpService.lastBody).toEqual({ name: 'Arranque', description: 'Empezamos acá' });
      // The screen tells the failure next to the form, so the request does not toast it.
      expect(httpService.lastOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(saved).toMatchObject({
        id: 'start-1',
        name: 'Arranque',
        description: 'Empezamos acá',
        boundary: 'start',
      });
    });

    it('clears the text of a start with an empty description', () => {
      httpService.patchHandler = (): Observable<never> =>
        of(
          wrap({ id: 'end-1', type: 'END', name: 'Fin', sortOrder: 9, mandatory: true }),
        ) as Observable<never>;

      adapter
        .updateBoundaryText('c-1', 's-1', 'end-1', { name: 'Fin', description: '' })
        .subscribe();

      expect(httpService.lastBody).toEqual({ name: 'Fin', description: '' });
    });

    it('restores the start and end through POST /sections/{id}/boundaries and maps the nodes', () => {
      httpService.postResult = [
        { id: 'start-2', type: 'START', name: 'Bienvenidos', sortOrder: 0, mandatory: true },
        { id: 'end-2', type: 'END', name: 'Felicitaciones', sortOrder: 9, mandatory: true },
      ];
      let restored: Activity[] = [];

      adapter.restoreBoundaries('c-1', 's-1').subscribe(nodes => (restored = nodes));

      expect(httpService.lastEndpoint).toBe('/roadmap/sections/s-1/boundaries');
      expect(httpService.lastBody).toEqual({});
      expect(httpService.lastOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(restored.map(node => [node.id, node.boundary])).toEqual([
        ['start-2', 'start'],
        ['end-2', 'end'],
      ]);
    });

    it('turns a failed restore into a RoadmapApiError with its status', () => {
      httpService.postHandler = (): Observable<never> =>
        throwError(() => new HttpErrorResponse({ status: 400, statusText: 'Bad Request' }));
      let failure: unknown;

      adapter
        .restoreBoundaries('c-1', 'zone-1')
        .subscribe({ error: (error: unknown) => (failure = error) });

      expect(failure).toBeInstanceOf(RoadmapApiError);
      expect((failure as RoadmapApiError).status).toBe(400);
    });
  });

  it('moves an activity through PATCH with only sortOrder (T-41.1)', () => {
    adapter.moveActivity('c-1', 's-1', 'n-2', 'up').subscribe();

    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-2');
    expect(httpService.lastBody).toEqual({ sortOrder: 1 });
  });

  it('reorders a node before/after another by their own sortOrder', () => {
    // n-1 is sortOrder 1 and n-2 is 2: dropping n-2 before n-1 targets order 1.
    adapter.reorderActivity('c-1', 's-1', 'n-2', 'n-1', true).subscribe();
    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-2');
    expect(httpService.lastBody).toEqual({ sortOrder: 1 });

    // Dropping n-1 after n-2 targets order 2.
    adapter.reorderActivity('c-1', 's-1', 'n-1', 'n-2', false).subscribe();
    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-1');
    expect(httpService.lastBody).toEqual({ sortOrder: 2 });
  });

  it('rejects moving the first activity up without calling the backend', () => {
    let failure: RoadmapApiError | undefined;
    adapter.moveActivity('c-1', 's-1', 'n-1', 'up').subscribe({
      error: (error: RoadmapApiError) => (failure = error),
    });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    // Only the roadmap read happens; no PATCH reaches the backend.
    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1');
  });

  it('moves a node one step inside its own unit, even with gaps in sortOrder', () => {
    // The node to move lives in the second unit, and the orders have gaps (5, 9). Resolving it in a
    // global list would target the index of another unit (order 3); it must use its own unit.
    httpService.getHandler = (): Observable<unknown> =>
      of(
        wrap<BackendRoadmapResponse>({
          ...ROADMAP,
          sections: [
            {
              id: 's-1',
              name: 'Unit',
              sortOrder: 1,
              nodes: [
                { id: 'a-1', type: 'CONTENT', name: 'A1', sortOrder: 1, mandatory: false },
                { id: 'a-2', type: 'CONTENT', name: 'A2', sortOrder: 2, mandatory: false },
              ],
            },
            {
              id: 's-2',
              name: 'Next',
              sortOrder: 2,
              nodes: [
                { id: 'b-1', type: 'CONTENT', name: 'B1', sortOrder: 5, mandatory: false },
                { id: 'b-2', type: 'CONTENT', name: 'B2', sortOrder: 9, mandatory: false },
              ],
            },
          ],
        }),
      );

    adapter.moveActivity('c-1', 's-2', 'b-2', 'up').subscribe();

    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/b-2');
    expect(httpService.lastBody).toEqual({ sortOrder: 5 });
  });

  it('reads my level from the backend and maps it (HU-38)', () => {
    let level: StudentLevel | undefined;
    adapter.getMyLevel('c-1').subscribe(l => (level = l));

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1/students/me/level');
    expect(level).toEqual({
      level: 1,
      totalXp: 450,
      currentLevelXp: 0,
      nextLevelXp: 500,
      xpToNextLevel: 50,
      maxLevel: false,
    });
  });

  it('maps the omitted next-level fields of the max level to null (HU-38)', () => {
    httpService.levelHandler = (): Observable<unknown> =>
      of(wrap({ level: 10, totalXp: 12500, currentLevelXp: 12000, maxLevel: true }));

    let level: StudentLevel | undefined;
    adapter.getMyLevel('c-1').subscribe(l => (level = l));

    expect(level).toEqual({
      level: 10,
      totalXp: 12500,
      currentLevelXp: 12000,
      nextLevelXp: null,
      xpToNextLevel: null,
      maxLevel: true,
    });
  });

  it('maps the 403 of a not enrolled student to RoadmapApiError (HU-38)', () => {
    httpService.levelHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: {
              type: 'https://tpi.utn.frc/errors/student.not-enrolled',
              title: 'Forbidden',
              detail: 'Not enrolled',
              status: 403,
            },
          }),
      );

    let failure: RoadmapApiError | undefined;
    adapter.getMyLevel('c-1').subscribe({ error: (error: RoadmapApiError) => (failure = error) });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect(failure?.status).toBe(403);
    expect(failure?.code).toBe('student.not-enrolled');
  });

  it('maps a 409 cycle rejection to RoadmapApiError reading the problem type', () => {
    httpService.patchHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              type: 'https://tpi.utn.frc/errors/node.prerequisite-cycle',
              title: 'Prerequisite cycle',
              detail: 'Cycle detected',
              status: 409,
            },
          }),
      );

    let failure: RoadmapApiError | undefined;
    adapter.updateRules('c-1', 'n-1', 'AND', ['n-2']).subscribe({
      error: (error: RoadmapApiError) => (failure = error),
    });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect(failure?.status).toBe(409);
    expect(failure?.code).toBe('node.prerequisite-cycle');
    expect(failure?.message).not.toContain('Cycle detected');
  });

  it('passes gateway types through untouched for the global handler', () => {
    httpService.patchHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: {
              type: 'https://tpi.utn.frc/errors/access-denied',
              title: 'Access denied',
              status: 403,
            },
          }),
      );

    let failure: RoadmapApiError | undefined;
    adapter.updateRules('c-1', 'n-1', 'AND', []).subscribe({
      error: (error: RoadmapApiError) => (failure = error),
    });

    expect(failure?.status).toBe(403);
    expect(failure?.code).toBe('access-denied');
  });

  it('reads the service code when the problem+json carries no gateway type', () => {
    httpService.patchHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              type: 'about:blank',
              title: 'Bad Request',
              detail: 'Courses devolvió una posición inválida o duplicada (1).',
              code: 'ROADMAP_COURSES_SECTION_ORDER_INVALID',
            },
          }),
      );

    let failure: RoadmapApiError | undefined;
    adapter.updateRules('c-1', 'n-1', 'AND', []).subscribe({
      error: (error: RoadmapApiError) => (failure = error),
    });

    expect(failure?.status).toBe(400);
    expect(failure?.code).toBe('ROADMAP_COURSES_SECTION_ORDER_INVALID');
  });

  it('removes connections by replacing the destination rules', () => {
    let completed = false;
    adapter.removeConnection('c-1', 'n-1->n-2').subscribe(() => {
      completed = true;
    });

    expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-2/rules');
    expect(httpService.lastBody).toEqual({ rule: { op: 'OR', operands: [] } });
    expect(completed).toBe(true);
  });

  it('rejects malformed connection ids without calling the backend', () => {
    let failure: RoadmapApiError | undefined;
    adapter.removeConnection('c-1', 'no-separator').subscribe({
      error: (error: RoadmapApiError) => (failure = error),
    });

    expect(failure?.code).toBe('connection.invalid-id');
    expect(httpService.lastEndpoint).toBe('');
  });

  it('marks unowned endpoints with explicit 501 errors', () => {
    const codes: string[] = [];
    adapter.listCourses().subscribe({ error: (error: RoadmapApiError) => codes.push(error.code) });
    adapter
      .createCourse('Nuevo')
      .subscribe({ error: (error: RoadmapApiError) => codes.push(error.code) });
    adapter
      .removeCourse('c-1')
      .subscribe({ error: (error: RoadmapApiError) => codes.push(error.code) });
    adapter
      .registerProgress('stu-1', 'c-1', 100)
      .subscribe({ error: (error: RoadmapApiError) => codes.push(error.code) });
    adapter
      .getStudents('c-1')
      .subscribe({ error: (error: RoadmapApiError) => codes.push(error.code) });

    expect(codes).toEqual([
      'courses.not-owned-by-roadmap',
      'courses.not-owned-by-roadmap',
      'courses.not-owned-by-roadmap',
      'progress.not-owned-by-roadmap',
      'students.not-owned-by-roadmap',
    ]);
    expect(httpService.lastEndpoint).toBe('');
  });

  it('reads student progress from the courses/{id}/students/{id}/progress endpoint', () => {
    let progress: Progress | undefined;
    adapter.getProgress('stu-1', 'c-1').subscribe(p => (progress = p));

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1/students/stu-1/progress');
    expect(progress).toEqual({
      studentId: 'stu-1',
      courseCohortId: 'c-1',
      xpTotal: 120,
      currentLives: 2,
      currentStreak: 3,
      maxStreak: 5,
      nodes: [
        { nodeId: 'n-1', status: 'completed' },
        { nodeId: 'n-2', status: 'enabled' },
        { nodeId: 'n-3', status: 'locked', blockReason: 'prerequisite_pending' },
        { nodeId: 'n-4', status: 'locked', blockReason: 'unknown' },
      ],
    });
  });

  it('silences the global toast of the reading-progress lookup the page absorbs', () => {
    httpService.getHandler = (): Observable<unknown> =>
      of(wrap({ sectionId: 's-1', mandatoryTotal: 0, readCount: 0, complete: true }));
    adapter.getSectionReadingProgress('stu-1', 'c-1', 's-1').subscribe();

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1/sections/s-1/reading-progress');
    expect(httpService.getOptions.at(-1)?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads an unlocked node detail from courses/{id}/nodes/{id} with front names', () => {
    let detail: NodeDetail | undefined;
    adapter.getNodeDetail('c-1', 'n-1').subscribe(d => (detail = d));

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1/nodes/n-1');
    // The reading panel says a 403 is not the student's content: no global toast on top.
    expect(httpService.getOptions.at(-1)?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(detail).toEqual({
      id: 'n-1',
      status: 'unlocked',
      title: 'Intro',
      type: 'theory',
      isMandatory: true,
      readByMe: false,
    });
  });

  it('reads the course materials from courses/{id}/materials with front names (T-46.2)', () => {
    let result: CourseMaterials | undefined;
    adapter.getUnitMaterials('c-1').subscribe(materials => (result = materials));

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1/materials');
    expect(result?.courseCohortId).toBe('c-1');
    const [published, locked] = result?.units[0].materials ?? [];
    expect(published).toMatchObject({
      nodeId: 'n-1',
      status: 'published',
      title: 'Guía',
      accessUrl: 'https://files.example/guide',
    });
    expect(locked).toEqual({ nodeId: 'n-2', contentId: 'c-2', status: 'locked' });
  });

  it('maps a 403 student.not-enrolled on materials to RoadmapApiError with its code', () => {
    httpService.materialsHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: {
              type: 'https://tpi.utn.frc/errors/student.not-enrolled',
              title: 'Not enrolled',
              status: 403,
            },
          }),
      );

    let failure: RoadmapApiError | undefined;
    adapter.getUnitMaterials('c-1').subscribe({
      error: (error: RoadmapApiError) => (failure = error),
    });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect(failure?.status).toBe(403);
    expect(failure?.code).toBe('student.not-enrolled');
  });

  it('maps the material block of an unlocked node detail (T-42.3)', () => {
    httpService.nodeDetail = {
      ...UNLOCKED_DETAIL,
      material: {
        contentId: 'c-1',
        status: 'PUBLISHED',
        title: 'Guía',
        type: 'FILE',
        accessUrl: 'https://files.example/guide',
        accessUrlExpiresAt: '2099-01-01T00:00:00Z',
      },
    };
    let detail: NodeDetail | undefined;
    adapter.getNodeDetail('c-1', 'n-1').subscribe(d => (detail = d));

    expect(detail?.status === 'unlocked' && detail.material).toEqual({
      contentId: 'c-1',
      status: 'published',
      title: 'Guía',
      type: 'FILE',
      accessUrl: 'https://files.example/guide',
      accessUrlExpiresAt: '2099-01-01T00:00:00Z',
    });
  });

  it('keeps only id and status for a locked node detail', () => {
    httpService.nodeDetail = { id: 'n-1', status: 'LOCKED' };
    let detail: NodeDetail | undefined;
    adapter.getNodeDetail('c-1', 'n-1').subscribe(d => (detail = d));

    expect(detail).toEqual({ id: 'n-1', status: 'locked' });
  });

  it('treats a date-restricted node detail as locked instead of failing the 3D content list', () => {
    httpService.getHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            statusText: 'Forbidden',
            error: {
              type: 'about:blank',
              title: 'Forbidden',
              status: 403,
              code: 'ROADMAP_DATE_RESTRICTED',
              params: { nodeId: 'n-1' },
            },
          }),
      );

    let detail: NodeDetail | undefined;
    let failure: unknown;
    adapter.getNodeDetail('c-1', 'n-1').subscribe({
      next: value => (detail = value),
      error: (error: unknown) => (failure = error),
    });

    expect(failure).toBeUndefined();
    expect(detail).toEqual({ id: 'n-1', status: 'locked' });
  });

  it('keeps a real out-of-course 403 as an error', () => {
    httpService.getHandler = (): Observable<never> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            statusText: 'Forbidden',
            error: {
              type: 'about:blank',
              title: 'Forbidden',
              status: 403,
              code: 'ROADMAP_NODE_OUT_OF_COURSE',
            },
          }),
      );

    let failure: RoadmapApiError | undefined;
    adapter.getNodeDetail('c-1', 'n-1').subscribe({
      error: (error: RoadmapApiError) => (failure = error),
    });

    expect(failure).toMatchObject({
      status: 403,
      code: 'ROADMAP_NODE_OUT_OF_COURSE',
      backendCode: 'ROADMAP_NODE_OUT_OF_COURSE',
    });
  });

  it('marks a node as read, then refetches progress (the endpoint only confirms the reading)', () => {
    let progress: Progress | undefined;
    adapter.markContentRead('stu-1', 'c-1', 'n-1').subscribe(p => (progress = p));

    expect(httpService.lastEndpoint).toBe('/roadmap/courses/c-1/students/stu-1/progress');
    expect(progress?.xpTotal).toBe(120);
  });
  describe('group of the student (HU-44, T-33.1)', () => {
    const GROUPS = [
      { id: 'g-1', name: '2W1' },
      { id: 'g-2', name: '2W2' },
    ];

    it('asks the roadmap and the progress with the chosen group', () => {
      adapter.getRoadmap('c-1', 'g-2').subscribe();
      adapter.getProgress('stu-1', 'c-1', 'g-2').subscribe();

      const [roadmapOptions, progressOptions] = httpService.getOptions;
      expect(roadmapOptions).toEqual({ params: { group_id: 'g-2' } });
      expect(progressOptions?.params).toEqual({ group_id: 'g-2' });
    });

    it('sends no group when none was chosen', () => {
      adapter.getRoadmap('c-1').subscribe();

      expect(httpService.getOptions).toEqual([undefined]);
    });

    it('skips the global error toast for quiet roadmap reads and for the progress', () => {
      adapter.getRoadmap('c-1').subscribe();
      adapter.getRoadmap('c-1', undefined, { quiet: true }).subscribe();
      adapter.getProgress('stu-1', 'c-1').subscribe();

      const [teacherRead, studentRead, progress] = httpService.getOptions;
      // A student asked to pick a group already sees the picker: a red toast would contradict it.
      expect(teacherRead).toBeUndefined();
      expect(studentRead?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(progress?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('keeps the groups of the student and the one the roadmap was read with', () => {
      httpService.getHandler = (): Observable<unknown> =>
        of(
          wrap({ ...ROADMAP, groupSelection: { availableGroups: GROUPS, selectedGroupId: 'g-1' } }),
        );
      let selection: unknown;

      adapter.getRoadmap('c-1').subscribe(roadmap => (selection = roadmap.groupSelection));

      expect(selection).toEqual({ availableGroups: GROUPS, selectedGroupId: 'g-1' });
    });

    it('reads the groups also when the global interceptor already turned the 400 into ApiError', () => {
      httpService.getHandler = (): Observable<unknown> =>
        throwError(
          () =>
            new ApiError(
              {
                type: 'about:blank',
                title: 'Bad Request',
                status: 400,
                availableGroups: GROUPS,
              } as unknown as ProblemDetails,
              null,
            ),
        );
      let error: unknown;

      adapter.getRoadmap('c-1').subscribe({ error: (err: unknown) => (error = err) });

      expect(error).toMatchObject({ status: 400, availableGroups: GROUPS });
    });

    it('reads the groups to pick from in the 400 that asks the student to choose', () => {
      httpService.getHandler = (): Observable<unknown> =>
        throwError(
          () =>
            new HttpErrorResponse({
              status: 400,
              error: { type: 'about:blank', title: 'Bad Request', available_groups: GROUPS },
            }),
        );
      let error: unknown;

      adapter.getRoadmap('c-1').subscribe({ error: (err: unknown) => (error = err) });

      expect(error).toBeInstanceOf(RoadmapApiError);
      expect(error).toMatchObject({ status: 400, availableGroups: GROUPS });
    });
  });

  describe('typed relations (HU-65)', () => {
    const RELATION: BackendTypedRelationResponse = {
      id: 'rel-1',
      element: 'node',
      sourceId: 'n-1',
      targetId: 'n-2',
      relationType: 'recommends',
      label: null,
      visible: true,
      affectsUnlock: false,
    };

    /** Typed relations are roadmap-scoped: the adapter needs the roadmap id `getRoadmap` answered. */
    function readRoadmapFirst(): void {
      adapter.getRoadmap('c-1').subscribe();
    }

    it('creates each informative relation on the roadmap endpoint of the course', () => {
      const relations: {
        wire: BackendTypedRelationResponse['relationType'];
        catalog: CatalogRelationType;
      }[] = [
        { wire: 'recommends', catalog: 'RECOMMENDS' },
        { wire: 'belongs_to', catalog: 'BELONGS_TO' },
        { wire: 'part_of', catalog: 'PART_OF' },
        { wire: 'related_to', catalog: 'RELATED_TO' },
      ];
      readRoadmapFirst();
      const created: string[] = [];

      for (const relation of relations) {
        httpService.postResult = { ...RELATION, relationType: relation.wire };
        adapter
          .addRelation('c-1', {
            sourceId: 'n-1',
            targetId: 'n-2',
            relationType: relation.catalog,
          })
          .subscribe(relation_ => created.push(relation_.relationType));
      }

      expect(httpService.lastEndpoint).toBe('/roadmap/roadmaps/r-1/relations');
      expect(httpService.lastBody).toEqual({
        sourceId: 'n-1',
        targetId: 'n-2',
        relationType: 'related_to',
      });
      expect(created).toEqual(['RECOMMENDS', 'BELONGS_TO', 'PART_OF', 'RELATED_TO']);
    });

    it('maps the relation the API answers, keeping its id and the own name of the edge', () => {
      httpService.postResult = { ...RELATION, id: 'rel-9', label: 'Lectura previa' };
      readRoadmapFirst();
      let created: { id?: string; label?: string | null } = {};

      adapter
        .addRelation('c-1', { sourceId: 'n-1', targetId: 'n-2', relationType: 'RECOMMENDS' })
        .subscribe(relation => (created = relation));

      expect(created).toMatchObject({ id: 'rel-9', label: 'Lectura previa' });
    });

    it('removes a relation with DELETE on its own endpoint', () => {
      readRoadmapFirst();
      let done = false;

      adapter.removeRelation('c-1', 'rel-1').subscribe(() => (done = true));

      expect(httpService.lastEndpoint).toBe('/roadmap/roadmaps/r-1/relations/rel-1');
      expect(done).toBe(true);
    });

    it('replaces the hidden relation types with PUT, in the wire values', () => {
      readRoadmapFirst();
      let done = false;

      adapter
        .setHiddenRelationTypes('c-1', ['REQUIRES', 'RELATED_TO'])
        .subscribe(() => (done = true));

      expect(httpService.lastEndpoint).toBe('/roadmap/roadmaps/r-1/hidden-relation-types');
      expect(httpService.lastBody).toEqual({ hiddenTypes: ['requires', 'related_to'] });
      // The store tells the failure in its own toast.
      expect(httpService.lastOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(done).toBe(true);
    });

    it('reads the edit log of a node from its own endpoint', () => {
      const entries = [
        {
          nodeId: 'n-1',
          editedBy: 'u-1',
          editedAt: '2026-10-30T10:00:00Z',
          changedFields: ['name'],
          affectedStudents: 3,
        },
      ];
      httpService.getHandler = (): Observable<unknown> => of(wrap(entries));
      let read: unknown;

      adapter.getNodeEditLog('n-1').subscribe(value => (read = value));

      expect(httpService.lastEndpoint).toBe('/roadmap/nodes/n-1/edit-log');
      expect(read).toEqual(entries);
    });

    it('refuses requires before calling the API: it comes from the rules', () => {
      readRoadmapFirst();
      let error: unknown;

      adapter
        .addRelation('c-1', { sourceId: 'n-1', targetId: 'n-2', relationType: 'REQUIRES' })
        .subscribe({ error: (err: unknown) => (error = err) });

      expect(error).toBeInstanceOf(RoadmapApiError);
      expect(error).toMatchObject({ status: 400, code: 'relation.requires-uses-rules' });
      expect(httpService.lastEndpoint).not.toContain('/relations');
    });

    it('refuses a type outside the catalog before calling the API', () => {
      readRoadmapFirst();
      let error: unknown;

      adapter
        .addRelation('c-1', {
          sourceId: 'n-1',
          targetId: 'n-2',
          relationType: 'depends_on' as never,
        })
        .subscribe({ error: (err: unknown) => (error = err) });

      expect(error).toMatchObject({ status: 400, code: 'relation.type-unknown' });
    });

    it('answers 404 when the roadmap of the course was never read', () => {
      let error: unknown;

      adapter
        .addRelation('c-404', { sourceId: 'n-1', targetId: 'n-2', relationType: 'RECOMMENDS' })
        .subscribe({ error: (err: unknown) => (error = err) });

      expect(error).toMatchObject({ status: 404, code: 'roadmap.not-found-by-id' });
    });

    it('keeps the problem+json code when the API refuses the relation', () => {
      readRoadmapFirst();
      httpService.postHandler = (): Observable<never> =>
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { type: 'about:blank', title: 'Conflict', code: 'relation.duplicate' },
            }),
        );
      let error: unknown;

      adapter
        .addRelation('c-1', { sourceId: 'n-1', targetId: 'n-2', relationType: 'RECOMMENDS' })
        .subscribe({ error: (err: unknown) => (error = err) });

      expect(error).toMatchObject({ status: 409, code: 'relation.duplicate' });
    });
  });

  describe('one message per failure (audit 2026-10-27, theme 01)', () => {
    const quiet = (options: RequestOptions | undefined): boolean | undefined =>
      options?.context?.get(SKIP_ERROR_TOAST);

    it('sends every write without the global toast: the store says what failed', () => {
      adapter.removeActivity('c-1', 's-1', 'n-1').subscribe();
      expect(quiet(httpService.lastOptions)).toBe(true);
      adapter.updateRules('c-1', 'n-2', 'OR', ['n-1']).subscribe();
      expect(quiet(httpService.lastOptions)).toBe(true);
      adapter.updateSection('c-1', 's-1', { name: 'Unit', xpThreshold: 0 }).subscribe();
      expect(quiet(httpService.lastOptions)).toBe(true);
    });

    it('reads the roadmap a write needs without the toast too: its failure is the write failing', () => {
      adapter.addSection('c-1', { name: 'Unit 2', xpThreshold: 0 }).subscribe();

      expect(httpService.getOptions.map(quiet)).toEqual([true]);
      expect(quiet(httpService.lastOptions)).toBe(true);
    });

    it('syncs the units and lists the materials quietly: the editor shows those failures', () => {
      httpService.postResult = DONE_SYNC_JOB;
      adapter.syncSections('c-1').subscribe();
      expect(quiet(httpService.lastOptions)).toBe(true);

      adapter.listSectionMaterials('c-1', []).subscribe();
      expect(quiet(httpService.getOptions.at(-1))).toBe(true);
    });
  });
});

describe('HttpRoadmapAdapter reading progress through the HTTP interceptor', () => {
  let adapter: HttpRoadmapAdapter;
  let http: HttpTestingController;
  let toast: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        HttpRoadmapAdapter,
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: { navigate: vi.fn(), navigateByUrl: vi.fn(), url: '/roadmap' },
        },
        { provide: ToastService, useValue: toast },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        provideFakeI18n(),
      ],
    });
    adapter = TestBed.inject(HttpRoadmapAdapter);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  it('does not toast the expected 403 student.not-enrolled, but still fails the caller', () => {
    let failure: RoadmapApiError | undefined;
    adapter
      .getSectionReadingProgress('stu-1', 'c-1', 's-1')
      .subscribe({ error: (error: RoadmapApiError) => (failure = error) });

    http.expectOne('/api/roadmap/courses/c-1/sections/s-1/reading-progress').flush(
      {
        type: 'https://tpi.utn.frc/errors/student.not-enrolled',
        title: 'Not enrolled',
        status: 403,
      },
      { status: 403, statusText: 'Forbidden' },
    );

    expect(toast.error).not.toHaveBeenCalled();
    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect(failure?.status).toBe(403);
    expect(failure?.code).toBe('student.not-enrolled');
  });

  it('does not toast a failed write: the store reports it once, in its own words', () => {
    let failure: RoadmapApiError | undefined;
    adapter
      .removeActivity('c-1', 's-1', 'n-1')
      .subscribe({ error: (error: RoadmapApiError) => (failure = error) });

    http
      .expectOne('/api/roadmap/nodes/n-1')
      .flush(
        { type: 'about:blank', title: 'Server error', status: 500, code: 'INTERNAL_ERROR' },
        { status: 500, statusText: 'Server Error' },
      );

    expect(toast.error).not.toHaveBeenCalled();
    expect(failure?.status).toBe(500);
  });
});
