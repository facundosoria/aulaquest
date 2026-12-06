import { provideHttpClient, type HttpHeaders, type HttpRequest } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import type { Observable } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { API_BASE_URL } from '../../../../core/http';
import { ChallengeType } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';

import type {
  CourseImportCreateRequest,
  CourseImportPayload,
  CourseImportStepRecord,
} from './course-import.api.models';
import {
  buildCourseImportRequest,
  buildExpectedSteps,
  documentOfPayload,
} from './course-import.mapper';
import { composeTemplateFiles } from './course-import.template';
import {
  CourseImportOrchestrator,
  RECOVERY_ARCHIVE_FAILED_CODE,
  RECOVERY_SYSTEM_MANAGED_CODE,
  reduceCourseImportState,
  type CourseImportElementState,
  type CourseImportRunState,
} from './course-import.orchestrator';
import {
  COURSE_IMPORT_FORMAT,
  type CourseImportDocument,
  type ImportPracticalChallenge,
  type ImportPracticalTemplate,
} from './course-import.schema';

const IMPORT_ID = '3f2b8d6e-6c1a-4f5e-9d0a-1b2c3d4e5f60';
const COHORT_ID = 'coh-1';
const COURSE_ID = 'base-1';
const PREFIX = `/course/course-imports/${IMPORT_ID}`;

/** A full document: a unit with a GitHub material, a theoretical challenge with two questions, a practical and the AI block. */
const FULL_DOC: CourseImportDocument = {
  format: COURSE_IMPORT_FORMAT,
  subject: { name: 'Programacion IV' },
  cohort: {
    displayName: 'Cohorte 2027',
    startDate: '2027-03-01',
    endDate: '2027-07-15',
    modality: 'VIRTUAL',
    tags: [],
    visibility: 'PRIVATE',
    aiEnabled: true,
    professors: [],
  },
  units: [
    {
      ref: 'u1',
      name: 'Unidad uno',
      isVisible: true,
      materials: [],
      pendingFiles: [],
      sections: [
        {
          ref: 'u1s1',
          name: 'Componentes',
          isVisible: true,
          materials: [
            { ref: 'g1', type: 'GITHUB_REPO', title: 'Repo', url: 'https://github.com/a/b' },
          ],
          quizzes: [],
          pendingFiles: [],
        },
      ],
      challenges: [
        {
          ref: 'd1',
          type: 'THEORETICAL',
          title: 'Teorico',
          difficulty: 'BASIC',
          retries: 2,
          approvalThreshold: 60,
          questions: [
            { ref: 'q1', type: 'TRUE_FALSE', statement: 'Angular es un framework', answer: true },
            { ref: 'q2', type: 'SHORT_ANSWER', statement: 'Lenguaje?', answer: 'TypeScript' },
          ],
        },
        {
          ref: 'p1',
          type: 'PRACTICAL',
          title: 'Practico',
          difficulty: 'MEDIUM',
          retries: 3,
          approvalThreshold: 70,
          statement: 'Implemente un CRUD.',
          practicalType: ChallengeType.SqlQuery,
          language: 'JAVA',
          technologies: ['java'],
          stack: 'spring-boot',
          frontend: 'angular',
          persistence: 'h2',
        },
      ],
    },
  ],
};

/** The smallest useful document: one GitHub material and nothing else but the roadmap sync. */
const MATERIAL_DOC: CourseImportDocument = {
  ...FULL_DOC,
  units: [
    {
      ref: 'u1',
      name: 'Unidad uno',
      isVisible: true,
      materials: [],
      pendingFiles: [],
      challenges: [],
      sections: [
        {
          ref: 'u1s1',
          name: 'Componentes',
          isVisible: true,
          materials: [
            { ref: 'g1', type: 'GITHUB_REPO', title: 'Repo', url: 'https://github.com/a/b' },
          ],
          quizzes: [],
          pendingFiles: [],
        },
      ],
    },
  ],
};

/** Only a unit: the plan is the roadmap sync. */
const EMPTY_DOC: CourseImportDocument = {
  ...FULL_DOC,
  units: [
    {
      ref: 'u1',
      name: 'Unidad uno',
      isVisible: true,
      materials: [],
      pendingFiles: [],
      challenges: [],
      sections: [
        {
          ref: 'u1s1',
          name: 'Componentes',
          isVisible: true,
          materials: [],
          quizzes: [],
          pendingFiles: [],
        },
      ],
    },
  ],
};

/**
 * A document stored by an import started before the roadmap took over life recovery nodes: it
 * still carries a recovery challenge, which the validator refuses in new documents.
 */
const RECOVERY_DOC: CourseImportDocument = {
  ...FULL_DOC,
  units: [
    {
      ...FULL_DOC.units[0],
      challenges: [
        ...FULL_DOC.units[0].challenges,
        {
          ref: 'dr1',
          type: 'THEORETICAL',
          title: 'Recuperacion',
          difficulty: 'BASIC',
          retries: 2,
          approvalThreshold: 60,
          livesPolicy: 'RECOVERY',
          questions: [{ ref: 'rq1', type: 'TRUE_FALSE', statement: 'Recupera', answer: true }],
        },
      ],
    },
  ],
};

interface Reply {
  /** HTTP status; 0 is a network failure. */
  readonly status: number;
  readonly body?: unknown;
  readonly headers?: Record<string, string>;
}

type Route = (request: HttpRequest<unknown>) => Reply;

interface LogEntry {
  readonly line: string;
  readonly body: unknown;
  readonly headers: HttpHeaders;
}

const ok = (body: unknown = {}): Reply => ({ status: 200, body });
const refused = (status: number, body: unknown = {}): Reply => ({ status, body });
const NETWORK: Reply = { status: 0 };

/** Path of a request, without the API base and with its query, as the test reads it. */
const pathOf = (request: HttpRequest<unknown>): string =>
  request.urlWithParams.replace(/^\/api/, '');

/** One line per request: method, path and the Idempotency-Key when it has one. */
const lineOf = (request: HttpRequest<unknown>): string => {
  const key = request.headers.get('Idempotency-Key');
  return `${request.method} ${pathOf(request)}${key ? ` [${key}]` : ''}`;
};

/** Key of a step as it appears in a `PUT .../steps/{key}` path. */
const stepPath = (stepKey: string): string => `${PREFIX}/steps/${encodeURIComponent(stepKey)}`;

/** The import as Courses answers a create or a read: every step pending unless told otherwise. */
const importResponse = (
  steps: readonly CourseImportStepRecord[],
  extra: Record<string, unknown> = {},
): Record<string, unknown> => ({
  importId: IMPORT_ID,
  cohortId: COHORT_ID,
  courseBaseId: COURSE_ID,
  status: 'IN_PROGRESS',
  sectionIds: { u1: 'cs-u1', u1s1: 'cs-u1s1' },
  materialIds: {},
  steps,
  ...extra,
});

const pendingSteps = (keys: readonly string[]): CourseImportStepRecord[] =>
  keys.map(stepKey => ({ stepKey, service: 'course', status: 'PENDING' }));

const ROADMAP = {
  data: {
    id: 'rm-1',
    courseId: COHORT_ID,
    archived: false,
    sections: [
      {
        id: 'rs-u1',
        name: 'Unidad uno',
        sortOrder: 1,
        courseSectionId: 'cs-u1',
        nodes: [],
        subsections: [
          {
            id: 'rs-u1s1',
            name: 'Componentes',
            sortOrder: 1,
            courseSectionId: 'cs-u1s1',
            nodes: [],
          },
        ],
      },
    ],
  },
};

/** The recovery reconcile summary as the roadmap answers it. */
const RECONCILE = {
  created: 1,
  jobs: 0,
  skipped: [{ sectionId: 'rs-u1', reason: 'no-published-challenge' }],
};

/** Id of the asynchronous sync job the roadmap answers with. */
const SYNC_JOB_ID = 'job-1';

/** The job as the roadmap contract answers the queue and its status read. */
const syncJob = (status: 'QUEUED' | 'DONE'): Record<string, unknown> => ({
  data: {
    id: SYNC_JOB_ID,
    courseCohortId: COHORT_ID,
    status,
    requestedAt: '2026-11-10T00:00:00Z',
    attempts: status === 'DONE' ? 1 : 0,
    summary: { created: 1, renamed: 0, reordered: 0, removed: 0, remote: 1 },
  },
});

/** The answer of the provisioning status of a practical challenge. */
const provisioning = (
  status: 'PROVISIONING' | 'READY' | 'FAILED',
  challengeId = 'ch-p1',
  failure: { retryable: boolean; errorCode: string } | null = null,
): Record<string, unknown> => ({
  challengeId,
  status,
  retryable: failure?.retryable ?? false,
  errorCode: failure?.errorCode ?? null,
  baselineMatches: null,
  updatedAt: '2026-11-10T00:00:00Z',
});

/** The default answers of every endpoint of a run that goes well. */
function happyRoute(request: HttpRequest<unknown>): Reply {
  const path = pathOf(request);
  const body = request.body as Record<string, unknown> | null;
  if (request.method === 'POST' && path === '/course/course-imports') {
    const payload = body?.['payload'] as CourseImportPayload;
    return ok(
      importResponse(pendingSteps(buildExpectedSteps(documentOfPayload(payload))), { payload }),
    );
  }
  if (request.method === 'PUT' && path.includes('/steps/')) return ok({});
  if (request.method === 'POST' && path.endsWith('/complete')) return ok({ status: 'COMPLETED' });
  if (request.method === 'POST' && path === `/course/course-cohorts/${COHORT_ID}/contents`) {
    return { status: 201, body: { content: { id: 'content-g1' } } };
  }
  if (request.method === 'POST' && path === `/roadmap/courses/${COHORT_ID}/sections/sync`) {
    return { status: 202, body: syncJob('QUEUED') };
  }
  if (
    request.method === 'GET' &&
    path === `/roadmap/courses/${COHORT_ID}/sections/sync/${SYNC_JOB_ID}`
  ) {
    return ok(syncJob('DONE'));
  }
  if (request.method === 'GET' && path === `/roadmap/courses/${COHORT_ID}`) {
    return ok(ROADMAP);
  }
  if (request.method === 'POST' && path === `/roadmap/courses/${COHORT_ID}/recovery/reconcile`) {
    return ok(RECONCILE);
  }
  if (request.method === 'POST' && path === '/engine-challenge/challenges') {
    return ok({ id: body?.['title'] === 'Teorico' ? 'ch-d1' : 'ch-p1' });
  }
  if (request.method === 'POST' && path.startsWith('/theoretical-challenge/items')) {
    return ok({
      itemId: 1,
      itemVersionId: body?.['statement'] === 'Angular es un framework' ? 101 : 102,
    });
  }
  if (request.method === 'POST' && path === '/theoretical-challenge/contents') {
    return ok({ contentId: 'tc-1', totalPoints: 100 });
  }
  if (request.method === 'POST' && path.startsWith('/roadmap/sections/rs-u1/nodes')) {
    return ok({ data: { id: `node-${body?.['challengeId'] as string}` } });
  }
  if (request.method === 'POST' && path === '/practical-challenge/challenges') return ok({});
  if (request.method === 'GET' && path.endsWith('/provisioning-status')) {
    return ok(provisioning('READY', path.split('/')[3]));
  }
  if (request.method === 'POST' && path.endsWith('/publication/freeze')) {
    return ok({ status: 'FROZEN' });
  }
  if (request.method === 'PATCH' && path.endsWith('/estado')) {
    return ok({ id: path.split('/')[3], status: 'PUBLISHED' });
  }
  if (request.method === 'PATCH' && path.endsWith('/availability')) {
    return ok({ data: { id: path.split('/')[3] } });
  }
  if (request.method === 'PUT' && path.endsWith('/agent')) return ok({ enabled: true });
  if (request.method === 'PUT' && path.endsWith('/evaluator-skill-attachments')) return ok([]);
  return refused(404, { code: 'UNEXPECTED' });
}

/** Clock steps of one second a run takes before the fake clock jumps a minute at a time. */
const SMALL_CLOCK_STEPS = 30;

describe('CourseImportOrchestrator', () => {
  let http: HttpTestingController;
  let orchestrator: CourseImportOrchestrator;
  let log: LogEntry[];

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: '/api' },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    orchestrator = TestBed.inject(CourseImportOrchestrator);
    log = [];
    localStorage.clear();
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  /** Answers every open request with the route, until none is open; every request is logged. */
  function serve(route: Route = happyRoute, advanceTimers = true): void {
    let clockJumps = 0;
    for (let round = 0; round < 400; round++) {
      const open = http.match(() => true);
      if (open.length === 0) {
        if (!advanceTimers || !vi.isFakeTimers() || vi.getTimerCount() === 0) return;
        // Long waits (the 15 minutes of a practical publication) are crossed in big steps.
        vi.advanceTimersByTime(++clockJumps > SMALL_CLOCK_STEPS ? 60_000 : 1000);
        continue;
      }
      for (const testRequest of open) {
        // A deadline can cancel a request between two rounds.
        if (testRequest.cancelled) continue;
        const request = testRequest.request;
        log.push({ line: lineOf(request), body: request.body, headers: request.headers });
        const reply = route(request);
        testRequest.flush(reply.body ?? null, {
          status: reply.status,
          statusText: reply.status === 0 ? 'Unknown Error' : 'Reply',
          ...(reply.headers ? { headers: reply.headers } : {}),
        });
      }
    }
    throw new Error('The run does not stop');
  }

  /** Subscribes and returns the states it emits, read as they come. */
  function collect(source: Observable<CourseImportRunState>): CourseImportRunState[] {
    const states: CourseImportRunState[] = [];
    source.subscribe({ next: state => states.push(state) });
    return states;
  }

  const lastOf = (states: readonly CourseImportRunState[]): CourseImportRunState => {
    const last = states.at(-1);
    if (!last) throw new Error('No state emitted');
    return last;
  };

  const bodyOf = (fragment: string): unknown =>
    log.find(entry => entry.line.includes(fragment))?.body;

  const statusOf = (
    state: CourseImportRunState,
    stepKey: string,
  ): CourseImportElementState | undefined =>
    state.elements.find(element => element.stepKey === stepKey);

  function createRequestFor(doc: CourseImportDocument): CourseImportCreateRequest {
    return buildCourseImportRequest(doc, {
      importId: IMPORT_ID,
      subject: { id: COURSE_ID },
      cohort: {
        courseBaseId: COURSE_ID,
        startDate: doc.cohort.startDate,
        endDate: doc.cohort.endDate,
        aiEnabled: doc.cohort.aiEnabled,
        settings: { modality: doc.cohort.modality, displayName: doc.cohort.displayName },
      },
    });
  }

  /** Title of the Motor body a request carries, to tell the challenges apart. */
  const bodyTitle = (request: HttpRequest<unknown>): unknown =>
    (request.body as Record<string, unknown> | null)?.['title'];

  it('runs a full import: every request, header and step record, in order', () => {
    const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
    serve();

    expect(log.map(entry => entry.line)).toEqual([
      'POST /course/course-imports',
      `POST /course/course-cohorts/${COHORT_ID}/contents`,
      `POST /roadmap/courses/${COHORT_ID}/sections/sync [imp-${IMPORT_ID}-roadmap-sync]`,
      `GET /roadmap/courses/${COHORT_ID}/sections/sync/${SYNC_JOB_ID}`,
      `GET /roadmap/courses/${COHORT_ID}`,
      `POST /engine-challenge/challenges [imp-${IMPORT_ID}-d1]`,
      `PUT ${stepPath('challenge:d1')}`,
      `POST /theoretical-challenge/items?cohortId=${COHORT_ID} [imp-${IMPORT_ID}-q1]`,
      `PUT ${stepPath('theory-item:q1')}`,
      `POST /theoretical-challenge/items?cohortId=${COHORT_ID} [imp-${IMPORT_ID}-q2]`,
      `PUT ${stepPath('theory-item:q2')}`,
      `POST /theoretical-challenge/contents [imp-${IMPORT_ID}-d1-c]`,
      `PUT ${stepPath('theory-content:d1')}`,
      `POST /roadmap/sections/rs-u1/nodes [imp-${IMPORT_ID}-d1-n]`,
      `PUT ${stepPath('roadmap-node:d1')}`,
      'PATCH /engine-challenge/challenges/ch-d1/estado',
      `PUT ${stepPath('publish:d1')}`,
      `POST /engine-challenge/challenges [imp-${IMPORT_ID}-p1]`,
      `PUT ${stepPath('challenge:p1')}`,
      `POST /practical-challenge/challenges`,
      `PUT ${stepPath('practical:p1')}`,
      `POST /roadmap/sections/rs-u1/nodes [imp-${IMPORT_ID}-p1-n]`,
      `PUT ${stepPath('roadmap-node:p1')}`,
      'GET /practical-challenge/challenges/ch-p1/provisioning-status',
      'POST /engine-challenge/challenges/ch-p1/publication/freeze',
      'PATCH /engine-challenge/challenges/ch-p1/estado',
      `PUT ${stepPath('publish:p1')}`,
      `POST /roadmap/courses/${COHORT_ID}/recovery/reconcile`,
      `POST ${PREFIX}/complete`,
    ]);

    // GitHub materials and the roadmap sync are not steps Courses records: they are never PUT.
    expect(log.some(entry => entry.line.includes(stepPath('github:g1')))).toBe(false);
    expect(log.some(entry => entry.line.includes(stepPath('roadmap-sync')))).toBe(false);

    const contents = log.find(entry => entry.line.includes('/contents'));
    expect(contents?.headers.get('X-Course-Import-Id')).toBe(IMPORT_ID);
    expect(contents?.headers.get('X-Course-Import-Material-Ref')).toBe('g1');
    expect(contents?.body).toEqual({
      type: 'GITHUB_REPO',
      title: 'Repo',
      externalUrl: 'https://github.com/a/b',
      courseSectionId: 'cs-u1s1',
    });
    expect(bodyOf(`imp-${IMPORT_ID}-d1]`)).toEqual({
      title: 'Teorico',
      description: '',
      type: 'THEORETICAL',
      difficulty: 'BASIC',
      retries: 2,
      approvalThreshold: 60,
      autoPublish: false,
      courseCohortId: COHORT_ID,
    });
    expect(bodyOf(`imp-${IMPORT_ID}-d1-c`)).toEqual({
      challengeId: 'ch-d1',
      items: [
        { itemVersionId: 101, order: 1, points: 50 },
        { itemVersionId: 102, order: 2, points: 50 },
      ],
      presentationMode: 'CLASSIC',
      navigation: 'FREE',
      levelKind: 'WALKWAY',
      courseCohortId: COHORT_ID,
      shuffleQuestions: false,
    });
    expect(bodyOf(`imp-${IMPORT_ID}-d1-n`)).toEqual({
      type: 'THEORETICAL_CHALLENGE',
      name: 'Teorico',
      sortOrder: 1,
      mandatory: true,
      challengeId: 'ch-d1',
      available: true,
    });
    expect(log.some(entry => entry.line.includes('/availability'))).toBe(false);
    expect(bodyOf('/engine-challenge/challenges/ch-d1/estado')).toEqual({ status: 'PUBLISHED' });
    expect(bodyOf(stepPath('publish:d1'))).toEqual({
      service: 'engine',
      status: 'COMPLETED',
      resourceId: 'ch-d1',
    });
    expect(bodyOf('practical-challenge/challenges')).toEqual({
      challengeId: 'ch-p1',
      courseId: COURSE_ID,
      courseCohortId: COHORT_ID,
      type: ChallengeType.SqlQuery,
      title: 'Practico',
      statement: 'Implemente un CRUD.',
      difficulty: 'MEDIUM',
      language: 'JAVA',
      frontendKind: 'ANGULAR',
      technologies: ['java'],
      stackId: 'spring-boot',
      persistenceKind: 'H2',
    });

    // Each recorded step carries its service, its status in the contract's words and its resource.
    expect(bodyOf(stepPath('challenge:d1'))).toEqual({
      service: 'engine',
      status: 'COMPLETED',
      resourceId: 'ch-d1',
    });
    expect(bodyOf(stepPath('theory-item:q1'))).toEqual({
      service: 'theoretical',
      status: 'COMPLETED',
      resourceId: '101',
    });
    expect(bodyOf(stepPath('roadmap-node:p1'))).toEqual({
      service: 'roadmap',
      status: 'COMPLETED',
      resourceId: 'node-ch-p1',
    });

    const last = lastOf(states);
    expect(last.phase).toBe('completed');
    expect(last.cohortId).toBe(COHORT_ID);
    expect(last.elements.every(element => element.status === 'done')).toBe(true);
    expect(last.elements.map(element => element.stepKey)).toEqual([
      'course',
      'github:g1',
      'roadmap-sync',
      'challenge:d1',
      'theory-item:q1',
      'theory-item:q2',
      'theory-content:d1',
      'roadmap-node:d1',
      'publish:d1',
      'challenge:p1',
      'practical:p1',
      'roadmap-node:p1',
      'publish:p1',
    ]);
  });

  it('marks a refused GitHub material as pending, goes on, and carries the step Courses misses', () => {
    const states = collect(orchestrator.start(createRequestFor(MATERIAL_DOC)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request).endsWith('/contents')) {
        return refused(422, { code: 'GITHUB_REPO_NOT_FOUND' });
      }
      if (request.method === 'POST' && pathOf(request).endsWith('/complete')) {
        return refused(409, { params: { missing: ['github:g1'] } });
      }
      return happyRoute(request);
    });

    expect(log.map(entry => entry.line)).toEqual([
      'POST /course/course-imports',
      `POST /course/course-cohorts/${COHORT_ID}/contents`,
      `POST /roadmap/courses/${COHORT_ID}/sections/sync [imp-${IMPORT_ID}-roadmap-sync]`,
      `GET /roadmap/courses/${COHORT_ID}/sections/sync/${SYNC_JOB_ID}`,
      `GET /roadmap/courses/${COHORT_ID}`,
      `POST /roadmap/courses/${COHORT_ID}/recovery/reconcile`,
      `POST ${PREFIX}/complete`,
    ]);
    const last = lastOf(states);
    expect(last.phase).toBe('incomplete');
    expect(last.missingSteps).toEqual(['github:g1']);
    expect(statusOf(last, 'github:g1')).toMatchObject({
      status: 'pending',
      errorCode: 'COURSE_IMPORT_GITHUB_UNRESOLVED',
    });
    expect(statusOf(last, 'roadmap-sync')?.status).toBe('done');
  });

  it('fails a refused challenge and blocks everything that depends on it', () => {
    const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
    serve(request => {
      if (
        request.method === 'POST' &&
        pathOf(request) === '/engine-challenge/challenges' &&
        bodyTitle(request) === 'Teorico'
      ) {
        return refused(422, { code: 'INVALID' });
      }
      return happyRoute(request);
    });

    expect(log.some(entry => entry.line.includes(`imp-${IMPORT_ID}-q1`))).toBe(false);
    expect(log.some(entry => entry.line.includes(`imp-${IMPORT_ID}-d1-c`))).toBe(false);
    expect(log.some(entry => entry.line.includes(`imp-${IMPORT_ID}-d1-n`))).toBe(false);
    expect(log.some(entry => entry.line.includes(`imp-${IMPORT_ID}-p1]`))).toBe(true);
    expect(bodyOf(stepPath('challenge:d1'))).toEqual({
      service: 'engine',
      status: 'FAILED',
      errorCode: 'COURSE_IMPORT_STEP_FAILED',
    });
    expect(bodyOf(stepPath('theory-item:q1'))).toEqual({
      service: 'theoretical',
      status: 'FAILED',
      errorCode: 'COURSE_IMPORT_BLOCKED',
    });

    const last = lastOf(states);
    expect(statusOf(last, 'challenge:d1')).toMatchObject({
      status: 'failed',
      errorCode: 'COURSE_IMPORT_STEP_FAILED',
    });
    for (const dependent of [
      'theory-item:q1',
      'theory-item:q2',
      'theory-content:d1',
      'roadmap-node:d1',
    ]) {
      expect(statusOf(last, dependent)?.status).toBe('blocked');
    }
    expect(statusOf(last, 'roadmap-node:p1')?.status).toBe('done');
    expect(log.some(entry => entry.line.includes(`imp-${IMPORT_ID}-p1-n`))).toBe(true);
    expect(last.phase).toBe('incomplete');
  });

  it.each([
    [401, 'COURSE_IMPORT_STEP_FORBIDDEN'],
    [403, 'COURSE_IMPORT_STEP_FORBIDDEN'],
  ])(
    'reports a challenge refused with %i as %s, not as a problem of the document',
    (status, code) => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (
          request.method === 'POST' &&
          pathOf(request) === '/engine-challenge/challenges' &&
          bodyTitle(request) === 'Teorico'
        ) {
          return refused(status, {
            code: 'ANY',
            detail: 'A valid identity is required for this request',
          });
        }
        return happyRoute(request);
      });

      expect(bodyOf(stepPath('challenge:d1'))).toEqual({
        service: 'engine',
        status: 'FAILED',
        errorCode: code,
      });

      const last = lastOf(states);
      expect(statusOf(last, 'challenge:d1')).toMatchObject({
        status: 'failed',
        errorCode: code,
      });
      expect(statusOf(last, 'challenge:d1')?.errorDetail).toBeUndefined();

      for (const dependent of [
        'theory-item:q1',
        'theory-item:q2',
        'theory-content:d1',
        'roadmap-node:d1',
      ]) {
        expect(statusOf(last, dependent)?.status).toBe('blocked');
      }
    },
  );

  it('keeps a practical pending as COURSE_IMPORT_COURSE_GIT_MISSING when its course has no Git organization', () => {
    const states = collect(
      orchestrator.start(createRequestFor(FULL_DOC), { continueWithoutPracticals: true }),
    );
    serve(request => {
      if (
        request.method === 'POST' &&
        pathOf(request) === '/engine-challenge/challenges' &&
        bodyTitle(request) === 'Practico'
      ) {
        return refused(422, {
          code: 'PRACTICAL_COURSE_GIT_NOT_CONFIGURED',
          detail: 'The course must link a Git organization',
        });
      }
      return happyRoute(request);
    });

    expect(log.some(entry => entry.line.startsWith('POST /practical-challenge'))).toBe(false);
    expect(bodyOf(stepPath('challenge:p1'))).toEqual({
      service: 'engine',
      status: 'PENDING',
      errorCode: 'COURSE_IMPORT_COURSE_GIT_MISSING',
    });

    const last = lastOf(states);
    expect(statusOf(last, 'challenge:p1')).toMatchObject({
      status: 'pending',
      errorCode: 'COURSE_IMPORT_COURSE_GIT_MISSING',
    });
    expect(statusOf(last, 'challenge:p1')?.errorDetail).toBeUndefined();
    expect(statusOf(last, 'practical:p1')?.status).toBe('blocked');
    expect(statusOf(last, 'roadmap-node:p1')?.status).toBe('blocked');
    expect(last.phase).not.toBe('interrupted');
  });

  it('keeps a practical pending as COURSE_IMPORT_PROFESSOR_GIT_MISSING when the professor account is not linked', () => {
    const states = collect(
      orchestrator.start(createRequestFor(FULL_DOC), { continueWithoutPracticals: true }),
    );
    serve(request => {
      if (
        request.method === 'POST' &&
        pathOf(request) === '/engine-challenge/challenges' &&
        bodyTitle(request) === 'Practico'
      ) {
        return refused(422, {
          code: 'PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED',
          detail: 'The professor must link a Git account',
        });
      }
      return happyRoute(request);
    });

    expect(bodyOf(stepPath('challenge:p1'))).toEqual({
      service: 'engine',
      status: 'PENDING',
      errorCode: 'COURSE_IMPORT_PROFESSOR_GIT_MISSING',
    });

    const last = lastOf(states);
    expect(statusOf(last, 'challenge:p1')).toMatchObject({
      status: 'pending',
      errorCode: 'COURSE_IMPORT_PROFESSOR_GIT_MISSING',
    });
    expect(statusOf(last, 'challenge:p1')?.errorDetail).toBeUndefined();
    expect(statusOf(last, 'practical:p1')?.status).toBe('blocked');
    expect(statusOf(last, 'roadmap-node:p1')?.status).toBe('blocked');
    expect(last.phase).not.toBe('interrupted');
  });

  it('keeps a practical pending as COURSE_IMPORT_PROFESSOR_GIT_MISSING when Practical refuses the professor account', () => {
    const states = collect(
      orchestrator.start(createRequestFor(FULL_DOC), { continueWithoutPracticals: true }),
    );
    serve(request => {
      if (request.method === 'POST' && pathOf(request) === '/practical-challenge/challenges') {
        return refused(422, { code: 'PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED' });
      }
      return happyRoute(request);
    });

    expect(bodyOf(stepPath('practical:p1'))).toEqual({
      service: 'practical',
      status: 'PENDING',
      errorCode: 'COURSE_IMPORT_PROFESSOR_GIT_MISSING',
    });

    const last = lastOf(states);
    expect(statusOf(last, 'practical:p1')).toMatchObject({
      status: 'pending',
      errorCode: 'COURSE_IMPORT_PROFESSOR_GIT_MISSING',
    });
    expect(statusOf(last, 'practical:p1')?.errorDetail).toBeUndefined();
    expect(statusOf(last, 'roadmap-node:p1')?.status).toBe('blocked');
    expect(log.some(entry => entry.line.includes(`imp-${IMPORT_ID}-p1-n`))).toBe(false);
    expect(last.phase).not.toBe('interrupted');
  });

  it('keeps a practical pending on a refusal without creating an orphan roadmap node', () => {
    const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request) === '/practical-challenge/challenges') {
        return refused(422, { code: 'PROVISIONING' });
      }
      return happyRoute(request);
    });

    expect(log.some(entry => entry.line.includes(`imp-${IMPORT_ID}-p1-n`))).toBe(false);
    expect(bodyOf(stepPath('practical:p1'))).toEqual({
      service: 'practical',
      status: 'PENDING',
      errorCode: 'COURSE_IMPORT_PRACTICAL_PROVISIONING',
    });

    const last = lastOf(states);
    expect(statusOf(last, 'practical:p1')).toMatchObject({
      status: 'pending',
      errorCode: 'COURSE_IMPORT_PRACTICAL_PROVISIONING',
    });
    expect(statusOf(last, 'roadmap-node:p1')?.status).toBe('blocked');
    expect(last.phase).toBe('incomplete');
  });

  it('does not retry a 503 of an unconfigured Practical workspace and keeps the practical pending', () => {
    const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request) === '/practical-challenge/challenges') {
        return refused(503, { code: 'PRACTICAL_WORKSPACE_NOT_CONFIGURED' });
      }
      return happyRoute(request);
    });

    expect(log.filter(entry => entry.line.startsWith('POST /practical-challenge'))).toHaveLength(1);
    expect(bodyOf(stepPath('practical:p1'))).toEqual({
      service: 'practical',
      status: 'PENDING',
      errorCode: 'COURSE_IMPORT_PRACTICAL_PROVISIONING',
    });
    const last = lastOf(states);
    expect(statusOf(last, 'practical:p1')).toMatchObject({
      status: 'pending',
      errorCode: 'COURSE_IMPORT_PRACTICAL_PROVISIONING',
    });
    expect(last.phase).not.toBe('interrupted');
  });

  it('reports a 409 on the first attempt of a theory step as a failed step, not a conflict', () => {
    const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
    serve(request => {
      if (
        request.method === 'POST' &&
        pathOf(request) === '/engine-challenge/challenges' &&
        bodyTitle(request) === 'Teorico'
      ) {
        return refused(409, { code: 'IDEMPOTENCY_KEY_REUSED' });
      }
      return happyRoute(request);
    });

    expect(bodyOf(stepPath('challenge:d1'))).toEqual({
      service: 'engine',
      status: 'FAILED',
      errorCode: 'COURSE_IMPORT_STEP_FAILED',
    });
    expect(statusOf(lastOf(states), 'challenge:d1')).toMatchObject({
      status: 'failed',
      errorCode: 'COURSE_IMPORT_STEP_FAILED',
    });
  });

  it('reports a 409 on the first practical attempt as an invalid practical, with the backend detail', () => {
    const detail = 'stack differs: expected SPRING_BOOT';
    const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request) === '/practical-challenge/challenges') {
        return refused(409, { code: 'COMPOSITION_CONFLICT', detail });
      }
      return happyRoute(request);
    });

    expect(bodyOf(stepPath('practical:p1'))).toEqual({
      service: 'practical',
      status: 'FAILED',
      errorCode: 'COURSE_IMPORT_PRACTICAL_INVALID',
    });
    expect(statusOf(lastOf(states), 'practical:p1')).toMatchObject({
      status: 'failed',
      errorCode: 'COURSE_IMPORT_PRACTICAL_INVALID',
      errorDetail: detail,
    });
  });

  it('reports a 409 on a practical an earlier run already sent as an idempotency conflict', () => {
    const states = collect(orchestrator.resume(IMPORT_ID));
    serve(request => {
      if (request.method === 'GET' && pathOf(request) === PREFIX) {
        const steps = pendingSteps(buildExpectedSteps(FULL_DOC)).map(record =>
          record.stepKey === 'practical:p1'
            ? { ...record, status: 'FAILED' as const, errorCode: 'COURSE_IMPORT_UNEXPECTED' }
            : record,
        );
        return ok(importResponse(steps, { payload: createRequestFor(FULL_DOC).payload }));
      }
      if (request.method === 'POST' && pathOf(request) === '/practical-challenge/challenges') {
        return refused(409, { code: 'COMPOSITION_CONFLICT' });
      }
      return happyRoute(request);
    });

    expect(bodyOf(stepPath('practical:p1'))).toEqual({
      service: 'practical',
      status: 'FAILED',
      errorCode: 'COURSE_IMPORT_IDEMPOTENCY_CONFLICT',
    });
    expect(statusOf(lastOf(states), 'practical:p1')).toMatchObject({
      status: 'failed',
      errorCode: 'COURSE_IMPORT_IDEMPOTENCY_CONFLICT',
    });
  });

  it('reads the section refs verbatim, so a_b and aB are different sections', () => {
    const section = (
      ref: string,
      materialRef: string,
    ): CourseImportDocument['units'][number]['sections'][number] => ({
      ref,
      name: `Seccion ${ref}`,
      isVisible: true,
      materials: [
        {
          ref: materialRef,
          type: 'GITHUB_REPO' as const,
          title: `Repo ${materialRef}`,
          url: `https://github.com/a/${materialRef}`,
        },
      ],
      quizzes: [],
      pendingFiles: [],
    });
    const doc: CourseImportDocument = {
      ...MATERIAL_DOC,
      units: [
        {
          ...MATERIAL_DOC.units[0],
          sections: [section('a_b', 'g1'), section('aB', 'g2')],
        },
      ],
    };
    collect(orchestrator.start(createRequestFor(doc)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request) === '/course/course-imports') {
        const payload = (request.body as { payload: CourseImportPayload }).payload;
        return ok(
          importResponse(pendingSteps(buildExpectedSteps(documentOfPayload(payload))), {
            payload,
            sectionIds: { u1: 'cs-u1', a_b: 'cs-snake', aB: 'cs-camel' },
          }),
        );
      }
      return happyRoute(request);
    });

    const sectionsByTitle = new Map(
      log
        .filter(entry => entry.line.endsWith(`/course-cohorts/${COHORT_ID}/contents`))
        .map(entry => {
          const body = entry.body as { title: string; courseSectionId: string };
          return [body.title, body.courseSectionId] as const;
        }),
    );
    expect(sectionsByTitle).toEqual(
      new Map([
        ['Repo g1', 'cs-snake'],
        ['Repo g2', 'cs-camel'],
      ]),
    );
  });

  describe('a GitHub material that stays rate limited', () => {
    afterEach(() => vi.useRealTimers());

    const contentsLine = `POST /course/course-cohorts/${COHORT_ID}/contents`;
    const contentsCalls = (): number => log.filter(entry => entry.line === contentsLine).length;

    /** Runs the material doc with GitHub answering 429, and returns its last state. */
    function runLimited(limited: Reply, waitMs: number): CourseImportRunState {
      vi.useFakeTimers();
      const states = collect(orchestrator.start(createRequestFor(MATERIAL_DOC)));
      const route: Route = request =>
        request.method === 'POST' && pathOf(request).endsWith('/contents')
          ? limited
          : happyRoute(request);
      serve(route, false);
      expect(contentsCalls()).toBe(1);
      for (let retry = 2; retry <= 3; retry++) {
        vi.advanceTimersByTime(waitMs - 1);
        serve(route, false);
        expect(contentsCalls()).toBe(retry - 1);
        vi.advanceTimersByTime(1);
        serve(route, false);
        expect(contentsCalls()).toBe(retry);
      }
      return lastOf(states);
    }

    const expectRateLimited = (last: CourseImportRunState): void => {
      expect(statusOf(last, 'github:g1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_GITHUB_RATE_LIMITED',
      });
    };

    it('waits the Retry-After header between attempts and records a retryable pending step', () => {
      const last = runLimited(
        {
          status: 429,
          body: { params: { retryAfterSeconds: 9 } },
          headers: { 'Retry-After': '2' },
        },
        2000,
      );
      expectRateLimited(last);
    });

    it('waits the body retry_after_seconds when the header is missing', () => {
      expectRateLimited(runLimited(refused(429, { params: { retry_after_seconds: 3 } }), 3000));
    });

    it('reads the body retryAfterSeconds the case converter camel-cased', () => {
      expectRateLimited(runLimited(refused(429, { params: { retryAfterSeconds: 4 } }), 4000));
    });
  });

  it('reports a 409 on the first attempt of a GitHub material as a failed step', () => {
    const states = collect(orchestrator.start(createRequestFor(MATERIAL_DOC)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request).endsWith('/contents')) {
        return refused(409, { code: 'IDEMPOTENCY_KEY_REUSED' });
      }
      return happyRoute(request);
    });

    expect(statusOf(lastOf(states), 'github:g1')).toMatchObject({
      status: 'failed',
      errorCode: 'COURSE_IMPORT_STEP_FAILED',
    });
  });

  it('interrupts on a network failure, and resume skips the steps already done', () => {
    const states = collect(orchestrator.start(createRequestFor(MATERIAL_DOC)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request).endsWith('/sections/sync')) return NETWORK;
      return happyRoute(request);
    });

    const interrupted = lastOf(states);
    expect(interrupted.phase).toBe('interrupted');
    expect(interrupted.fatalError).toEqual({ code: 'COURSE_IMPORT_UNREACHABLE' });
    expect(statusOf(interrupted, 'github:g1')?.status).toBe('done');
    expect(statusOf(interrupted, 'roadmap-sync')?.status).toBe('waiting');
    expect(log.filter(entry => entry.line.includes('/sections/sync'))).toHaveLength(3);

    log = [];
    const resumed = collect(orchestrator.resume(IMPORT_ID));
    serve(request => {
      if (request.method === 'GET' && pathOf(request) === PREFIX) {
        return ok(
          importResponse(
            [
              {
                stepKey: 'github:g1',
                service: 'course',
                status: 'COMPLETED',
                resourceId: 'content-g1',
              },
            ],
            { payload: createRequestFor(MATERIAL_DOC).payload },
          ),
        );
      }
      return happyRoute(request);
    });

    expect(log.map(entry => entry.line)).toEqual([
      `GET ${PREFIX}`,
      `POST /roadmap/courses/${COHORT_ID}/sections/sync [imp-${IMPORT_ID}-roadmap-sync]`,
      `GET /roadmap/courses/${COHORT_ID}/sections/sync/${SYNC_JOB_ID}`,
      `GET /roadmap/courses/${COHORT_ID}`,
      `POST /roadmap/courses/${COHORT_ID}/recovery/reconcile`,
      `POST ${PREFIX}/complete`,
    ]);
    const last = lastOf(resumed);
    expect(last.phase).toBe('completed');
    expect(statusOf(last, 'github:g1')).toMatchObject({ status: 'done', resourceId: 'content-g1' });
  });

  it('recovers a lost create answer with one read of the import', () => {
    const states = collect(orchestrator.start(createRequestFor(MATERIAL_DOC)));
    let creates = 0;
    serve(request => {
      if (
        request.method === 'POST' &&
        pathOf(request) === '/course/course-imports' &&
        creates < 3
      ) {
        creates += 1;
        return NETWORK;
      }
      if (request.method === 'GET' && pathOf(request) === PREFIX) {
        return ok(
          importResponse(pendingSteps(buildExpectedSteps(MATERIAL_DOC)), {
            payload: createRequestFor(MATERIAL_DOC).payload,
          }),
        );
      }
      return happyRoute(request);
    });

    expect(log.slice(0, 4).map(entry => entry.line)).toEqual([
      'POST /course/course-imports',
      'POST /course/course-imports',
      'POST /course/course-imports',
      `GET ${PREFIX}`,
    ]);
    expect(lastOf(states).phase).toBe('completed');
    expect(lastOf(states).cohortId).toBe(COHORT_ID);
  });

  it('stores the recovery reconcile summary in the run state', () => {
    const states = collect(orchestrator.start(createRequestFor(EMPTY_DOC)));
    serve();
    expect(lastOf(states).recovery).toEqual({ ok: true, ...RECONCILE });
  });

  it('completes the import when the recovery reconcile fails, with a warning code', () => {
    for (const reply of [refused(409, { code: 'course.archived' }), refused(503, {}), NETWORK]) {
      const states = collect(orchestrator.start(createRequestFor(EMPTY_DOC)));
      serve(request =>
        request.method === 'POST' && pathOf(request).endsWith('/recovery/reconcile')
          ? reply
          : happyRoute(request),
      );
      const last = lastOf(states);
      expect(last.phase).toBe('completed');
      expect(last.recovery).toEqual({
        ok: false,
        warningCode: 'COURSE_IMPORT_RECOVERY_RECONCILE_FAILED',
      });
    }
  });

  it('runs the recovery reconcile again on every resume, once per run', () => {
    const created = createRequestFor(EMPTY_DOC);
    collect(orchestrator.start(created));
    serve();
    const first = log.filter(entry => entry.line.includes('/recovery/reconcile')).length;
    const states = collect(orchestrator.resume(IMPORT_ID));
    serve(request =>
      request.method === 'GET' && pathOf(request) === PREFIX
        ? ok(importResponse([], { payload: created.payload }))
        : happyRoute(request),
    );
    expect(first).toBe(1);
    expect(log.filter(entry => entry.line.includes('/recovery/reconcile'))).toHaveLength(2);
    expect(lastOf(states).recovery?.ok).toBe(true);
  });

  it('does not reconcile recovery when nothing is published', () => {
    const states = collect(orchestrator.start(createRequestFor(EMPTY_DOC), { publish: false }));
    serve();
    expect(lastOf(states).recovery).toBeUndefined();
  });

  it('keeps the course but reports incomplete, with the missing steps, when Courses refuses the completion', () => {
    const states = collect(orchestrator.start(createRequestFor(EMPTY_DOC)));
    serve(request => {
      if (request.method === 'POST' && pathOf(request).endsWith('/complete')) {
        return refused(409, { params: { missing: ['challenge:d1'] } });
      }
      return happyRoute(request);
    });

    const last = lastOf(states);
    expect(last.phase).toBe('incomplete');
    expect(last.missingSteps).toEqual(['challenge:d1']);
    expect(last.elements.every(element => element.status === 'done')).toBe(true);
  });

  describe('the publish step', () => {
    /** Resource each step of FULL_DOC records when it is done. */
    const RESOURCES: Readonly<Record<string, string>> = {
      'github:g1': 'content-g1',
      'challenge:d1': 'ch-d1',
      'theory-item:q1': '101',
      'theory-item:q2': '102',
      'theory-content:d1': 'tc-1',
      'roadmap-node:d1': 'node-ch-d1',
      'challenge:p1': 'ch-p1',
      'practical:p1': 'ch-p1',
      'roadmap-node:p1': 'node-ch-p1',
    };

    /** The steps of FULL_DOC as an older import holds them: all done except the ones listed. */
    const stepsDoneExcept = (open: readonly string[]): CourseImportStepRecord[] =>
      buildExpectedSteps(FULL_DOC).map(stepKey => {
        if (open.includes(stepKey)) return { stepKey, service: 'engine', status: 'PENDING' };
        return {
          stepKey,
          service: 'engine',
          status: 'COMPLETED',
          ...(RESOURCES[stepKey] ? { resourceId: RESOURCES[stepKey] } : {}),
        };
      });

    const resumeRoute =
      (open: readonly string[]): Route =>
      request => {
        if (request.method === 'GET' && pathOf(request) === PREFIX) {
          return ok(
            importResponse(stepsDoneExcept(open), { payload: createRequestFor(FULL_DOC).payload }),
          );
        }
        return happyRoute(request);
      };

    it('plans publish:{ref} after roadmap-node:{ref} for every challenge', () => {
      const keys = buildExpectedSteps(FULL_DOC);
      expect(keys.indexOf('publish:d1')).toBe(keys.indexOf('roadmap-node:d1') + 1);
      expect(keys.indexOf('publish:p1')).toBe(keys.indexOf('roadmap-node:p1') + 1);
    });

    it('creates the pending roadmap node when the practical was completed in an earlier run', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(resumeRoute(['roadmap-node:p1', 'publish:p1']));

      expect(statusOf(lastOf(states), 'practical:p1')?.status).toBe('done');
      expect(statusOf(lastOf(states), 'roadmap-node:p1')?.status).toBe('done');
      expect(log.some(entry => entry.line === `PUT ${stepPath('roadmap-node:p1')}`)).toBe(true);
    });

    it('leaves a practical the Motor never accepts PENDING after the deadline; its node stays on and waits', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return refused(409, { status: 'REJECTED', diagnostics: ['TEMPLATE_NOT_PROVISIONED'] });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(log.some(entry => entry.line.includes('/challenges/ch-p1/estado'))).toBe(false);
      expect(log.some(entry => entry.line.includes('/nodes/node-ch-p1/availability'))).toBe(false);
      // It kept asking the Motor while it waited: more than one freeze.
      expect(
        log.filter(entry => entry.line.endsWith('/ch-p1/publication/freeze')).length,
      ).toBeGreaterThan(1);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      });
      // The theoretical challenge is published regardless.
      expect(statusOf(last, 'publish:d1')?.status).toBe('done');
      expect(last.phase).toBe('incomplete');
    });

    it('waits for the repository, then publishes without touching the node', () => {
      let reads = 0;
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'GET' && pathOf(request).endsWith('/provisioning-status')) {
          return ok(provisioning(++reads < 3 ? 'PROVISIONING' : 'READY'));
        }
        return happyRoute(request);
      });

      expect(reads).toBe(3);
      const lines = log.map(entry => entry.line);
      expect(lines.indexOf('PATCH /engine-challenge/challenges/ch-p1/estado')).toBeGreaterThan(
        lines.lastIndexOf('GET /practical-challenge/challenges/ch-p1/provisioning-status'),
      );
      expect(log.some(entry => entry.line.includes('/availability'))).toBe(false);
      expect(bodyOf(stepPath('publish:p1'))).toMatchObject({ status: 'COMPLETED' });
      expect(lastOf(states).phase).toBe('completed');
    });

    it('keeps waiting through a 409 challenge-provisioning read', () => {
      let reads = 0;
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'GET' && pathOf(request).endsWith('/provisioning-status')) {
          return ++reads < 2
            ? refused(409, { type: 'https://errors/challenge-provisioning', status: 409 })
            : ok(provisioning('READY'));
        }
        return happyRoute(request);
      });

      expect(reads).toBe(2);
      expect(lastOf(states).phase).toBe('completed');
    });

    it('lets a 403 on the provisioning read through as a failed step', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request =>
        request.method === 'GET' && pathOf(request).endsWith('/provisioning-status')
          ? refused(403, { code: 'FORBIDDEN' })
          : happyRoute(request),
      );
      expect(statusOf(lastOf(states), 'publish:p1')?.status).toBe('failed');
      expect(log.some(entry => entry.line.includes('/ch-p1/estado'))).toBe(false);
    });

    it('asks the Motor again when it still refuses a READY practical, then publishes', () => {
      let freezes = 0;
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return ++freezes < 2
            ? refused(409, { status: 'REJECTED', diagnostics: ['TEMPLATE_NOT_PROVISIONED'] })
            : ok({ status: 'FROZEN' });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(freezes).toBe(2);
      expect(log.some(entry => entry.line.includes('/availability'))).toBe(false);
      expect(bodyOf(stepPath('publish:p1'))).toMatchObject({ status: 'COMPLETED' });
      expect(lastOf(states).phase).toBe('completed');
    });

    it('keeps asking while a bug-fix baseline is still running, then publishes', () => {
      let freezes = 0;
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return ++freezes < 2
            ? refused(409, { status: 'REJECTED', diagnostics: ['BASELINE_NOT_READY'] })
            : ok({ status: 'FROZEN' });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(freezes).toBe(2);
      expect(bodyOf(stepPath('publish:p1'))).toMatchObject({ status: 'COMPLETED' });
      expect(lastOf(states).phase).toBe('completed');
    });

    it('leaves a bug-fix practical whose baseline never finishes PENDING, with the baseline text', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return refused(409, { status: 'REJECTED', diagnostics: ['BASELINE_NOT_READY'] });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      // It kept asking the Motor while it waited: more than one freeze.
      expect(
        log.filter(entry => entry.line.endsWith('/ch-p1/publication/freeze')).length,
      ).toBeGreaterThan(1);
      expect(log.some(entry => entry.line.endsWith('/ch-p1/estado'))).toBe(false);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_BASELINE_NOT_READY',
      });
      expect(statusOf(lastOf(states), 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_BASELINE_NOT_READY',
      });
      expect(lastOf(states).phase).toBe('incomplete');
    });

    it('stops at once when the baseline is pending together with another diagnostic', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return refused(409, {
            status: 'REJECTED',
            diagnostics: ['BASELINE_NOT_READY', 'TEMPLATE_VERSION_PENDING'],
          });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(log.filter(entry => entry.line.endsWith('/ch-p1/publication/freeze'))).toHaveLength(1);
      expect(log.some(entry => entry.line.endsWith('/ch-p1/estado'))).toBe(false);
      expect(statusOf(lastOf(states), 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PUBLISH_TEMPLATE_VERSION_PENDING',
      });
      expect(lastOf(states).phase).toBe('incomplete');
    });

    it('retries a retryable FAILED provisioning once, then publishes when it is READY', () => {
      let reads = 0;
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        const path = pathOf(request);
        if (request.method === 'GET' && path.endsWith('/provisioning-status')) {
          return ok(
            ++reads === 1
              ? provisioning('FAILED', 'ch-p1', { retryable: true, errorCode: 'GITHUB_DOWN' })
              : provisioning('READY'),
          );
        }
        if (request.method === 'POST' && path.endsWith('/provisioning/retry')) {
          return ok(provisioning('PROVISIONING'));
        }
        return happyRoute(request);
      });

      expect(log.filter(entry => entry.line.endsWith('/provisioning/retry'))).toHaveLength(1);
      expect(bodyOf(stepPath('publish:p1'))).toMatchObject({ status: 'COMPLETED' });
      expect(lastOf(states).phase).toBe('completed');
    });

    it('records PROVISIONING_FAILED when the failure cannot be retried, or fails again after the retry', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request =>
        request.method === 'GET' && pathOf(request).endsWith('/provisioning-status')
          ? ok(provisioning('FAILED', 'ch-p1', { retryable: false, errorCode: 'REPO_GONE' }))
          : happyRoute(request),
      );
      expect(log.some(entry => entry.line.endsWith('/provisioning/retry'))).toBe(false);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_PROVISIONING_FAILED',
      });
      expect(statusOf(lastOf(states), 'publish:p1')?.status).toBe('pending');
      expect(lastOf(states).phase).toBe('incomplete');

      log = [];
      const again = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        const path = pathOf(request);
        if (request.method === 'GET' && path.endsWith('/provisioning-status')) {
          return ok(provisioning('FAILED', 'ch-p1', { retryable: true, errorCode: 'X' }));
        }
        if (request.method === 'POST' && path.endsWith('/provisioning/retry')) {
          return ok(provisioning('PROVISIONING'));
        }
        return happyRoute(request);
      });
      expect(log.filter(entry => entry.line.endsWith('/provisioning/retry'))).toHaveLength(1);
      expect(statusOf(lastOf(again), 'publish:p1')?.errorCode).toBe(
        'COURSE_IMPORT_PRACTICAL_PROVISIONING_FAILED',
      );
    });

    it('does not skip a practical whose provisioning was not requested: its publish is PENDING', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request =>
        request.method === 'POST' && pathOf(request) === '/practical-challenge/challenges'
          ? refused(400, { code: 'PRACTICAL_INVALID' })
          : happyRoute(request),
      );
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      });
      expect(statusOf(lastOf(states), 'publish:p1')?.status).toBe('pending');
    });

    it('does not mistake a real failure for an unpublishable practical: a 5xx or a 403 is not skipped', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request =>
        request.method === 'PATCH' && pathOf(request).endsWith('/ch-d1/estado')
          ? refused(403, { code: 'FORBIDDEN' })
          : happyRoute(request),
      );
      expect(bodyOf(stepPath('publish:d1'))).toMatchObject({ status: 'FAILED' });
      expect(statusOf(lastOf(states), 'publish:d1')?.status).toBe('failed');
      expect(lastOf(states).phase).not.toBe('completed');
    });

    it('stops at a refusal that waiting will not fix: PENDING with the backend code, no retry', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'PATCH' && pathOf(request).endsWith('/ch-p1/estado')) {
          return refused(422, { code: 'ENGINE_CHALLENGE_NOT_PUBLISHABLE' });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(log.filter(entry => entry.line.endsWith('/ch-p1/estado'))).toHaveLength(1);
      expect(log.some(entry => entry.line.includes('/nodes/node-ch-p1/availability'))).toBe(false);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PUBLISH_REFUSED',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PUBLISH_REFUSED',
        errorDetail: 'ENGINE_CHALLENGE_NOT_PUBLISHABLE',
      });
      expect(last.phase).toBe('incomplete');
    });

    it('stops at once when the template version is pending, with the text that says to save the template', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return refused(409, { status: 'REJECTED', diagnostics: ['TEMPLATE_VERSION_PENDING'] });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(log.filter(entry => entry.line.endsWith('/ch-p1/publication/freeze'))).toHaveLength(1);
      expect(log.some(entry => entry.line.endsWith('/ch-p1/estado'))).toBe(false);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PUBLISH_TEMPLATE_VERSION_PENDING',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PUBLISH_TEMPLATE_VERSION_PENDING',
        provisioned: true,
      });
      expect(last.phase).toBe('incomplete');
    });

    it.each([
      [
        'with its reason',
        {
          code: 'ENGINE_CHALLENGE_INCOMPLETE',
          params: { reason: 'PRACTICAL_CONTENT_NOT_CONFIRMED' },
        },
      ],
      ['without a reason', { code: 'ENGINE_CHALLENGE_INCOMPLETE' }],
    ])('stops at once when the content is incomplete, %s', (_label, problem) => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'PATCH' && pathOf(request).endsWith('/ch-p1/estado')) {
          return refused(409, problem);
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(log.filter(entry => entry.line.endsWith('/ch-p1/estado'))).toHaveLength(1);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PUBLISH_CONTENT_INCOMPLETE',
      });
      expect(statusOf(lastOf(states), 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PUBLISH_CONTENT_INCOMPLETE',
      });
      expect(lastOf(states).phase).toBe('incomplete');
    });

    it('says the material is missing, not the tests, when Motor gives that reason', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'PATCH' && pathOf(request).endsWith('/ch-p1/estado')) {
          return refused(409, {
            code: 'ENGINE_CHALLENGE_INCOMPLETE',
            params: { reason: 'CHALLENGE_MATERIAL_MISSING' },
          });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(log.filter(entry => entry.line.endsWith('/ch-p1/estado'))).toHaveLength(1);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PUBLISH_MATERIAL_MISSING',
      });
      expect(statusOf(lastOf(states), 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PUBLISH_MATERIAL_MISSING',
      });
    });

    it('stops at any other freeze refusal and keeps its diagnostic as the detail', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return refused(409, { status: 'REJECTED', diagnostics: ['COMPOSITION_NOT_PUBLISHABLE'] });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      expect(log.filter(entry => entry.line.endsWith('/ch-p1/publication/freeze'))).toHaveLength(1);
      expect(statusOf(lastOf(states), 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PUBLISH_REFUSED',
        errorDetail: 'COMPOSITION_NOT_PUBLISHABLE',
      });
    });

    it('counts the practical as ready once its repository is READY, even when the publication is refused', () => {
      let reads = 0;
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'GET' && pathOf(request).endsWith('/provisioning-status')) {
          return ok(provisioning(++reads < 3 ? 'PROVISIONING' : 'READY'));
        }
        if (request.method === 'POST' && pathOf(request).endsWith('/ch-p1/publication/freeze')) {
          return refused(409, { status: 'REJECTED', diagnostics: ['TEMPLATE_VERSION_PENDING'] });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-p1') {
          return ok({ id: 'ch-p1', status: 'DRAFT', type: 'PRACTICAL' });
        }
        return happyRoute(request);
      });

      const whileWaiting = states.find(
        state => statusOf(state, 'publish:p1')?.status === 'running',
      );
      const firstReady = states.find(state => statusOf(state, 'publish:p1')?.provisioned === true);
      if (!whileWaiting || !firstReady) throw new Error('The run never waited for the repository');
      expect(statusOf(whileWaiting, 'publish:p1')?.provisioned).toBeUndefined();
      expect(statusOf(firstReady, 'publish:p1')?.status).toBe('running');
      expect(statusOf(lastOf(states), 'publish:p1')).toMatchObject({
        status: 'pending',
        provisioned: true,
      });
    });

    it('does not count a practical whose repository failed as ready', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request =>
        request.method === 'GET' && pathOf(request).endsWith('/provisioning-status')
          ? ok(provisioning('FAILED', 'ch-p1', { retryable: false, errorCode: 'REPO_GONE' }))
          : happyRoute(request),
      );
      expect(statusOf(lastOf(states), 'publish:p1')?.provisioned).toBeUndefined();
    });

    it('does not create a roadmap node when practical provisioning fails', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request =>
        request.method === 'POST' && pathOf(request) === '/practical-challenge/challenges'
          ? refused(422, { code: 'STACK_UNAVAILABLE' })
          : happyRoute(request),
      );

      expect(
        log.some(
          entry => entry.line.includes('/roadmap/sections/') && entry.line.endsWith('/nodes'),
        ),
      ).toBe(false);
      expect(statusOf(lastOf(states), 'roadmap-node:p1')?.status).toBe('blocked');
    });

    it('settles the publish step when the refused challenge is already published', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request => {
        if (request.method === 'PATCH' && pathOf(request).endsWith('/ch-d1/estado')) {
          return refused(409, { code: 'ENGINE_CHALLENGE_ALREADY_PUBLISHED' });
        }
        if (request.method === 'GET' && pathOf(request) === '/engine-challenge/challenges/ch-d1') {
          return ok({ id: 'ch-d1', status: 'PUBLISHED', type: 'THEORETICAL' });
        }
        return happyRoute(request);
      });

      expect(log.some(entry => entry.line.includes('/availability'))).toBe(false);
      expect(statusOf(lastOf(states), 'publish:d1')?.status).toBe('done');
    });

    it('does not freeze a theoretical challenge', () => {
      collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve();
      expect(log.some(entry => entry.line.includes('/ch-d1/publication/freeze'))).toBe(false);
      expect(log.some(entry => entry.line.includes('/ch-p1/publication/freeze'))).toBe(true);
    });

    it('blocks the publication of a challenge whose content did not get composed', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve(request =>
        request.method === 'POST' && pathOf(request) === '/theoretical-challenge/contents'
          ? refused(422, { code: 'INVALID' })
          : happyRoute(request),
      );

      expect(log.some(entry => entry.line.includes('/challenges/ch-d1/estado'))).toBe(false);
      expect(statusOf(lastOf(states), 'publish:d1')?.status).toBe('blocked');
    });

    it('runs only the publication on an older import whose earlier steps are all done', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(resumeRoute(['publish:d1', 'publish:p1']));

      expect(log.map(entry => entry.line)).toEqual([
        `GET ${PREFIX}`,
        `POST /roadmap/courses/${COHORT_ID}/sections/sync [imp-${IMPORT_ID}-roadmap-sync]`,
        `GET /roadmap/courses/${COHORT_ID}/sections/sync/${SYNC_JOB_ID}`,
        `GET /roadmap/courses/${COHORT_ID}`,
        'PATCH /engine-challenge/challenges/ch-d1/estado',
        `PUT ${stepPath('publish:d1')}`,
        'GET /practical-challenge/challenges/ch-p1/provisioning-status',
        'POST /engine-challenge/challenges/ch-p1/publication/freeze',
        'PATCH /engine-challenge/challenges/ch-p1/estado',
        `PUT ${stepPath('publish:p1')}`,
        `POST /roadmap/courses/${COHORT_ID}/recovery/reconcile`,
        `POST ${PREFIX}/complete`,
      ]);
      expect(lastOf(states).phase).toBe('completed');
    });

    it('does not publish again what a previous run already published', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(resumeRoute(['publish:p1']));

      expect(log.some(entry => entry.line.includes('ch-d1'))).toBe(false);
      expect(log.some(entry => entry.line.includes('node-ch-d1'))).toBe(false);
      expect(log.some(entry => entry.line.includes('/challenges/ch-p1/estado'))).toBe(true);
      expect(statusOf(lastOf(states), 'publish:d1')?.status).toBe('done');
      expect(lastOf(states).phase).toBe('completed');
    });
  });

  describe('the template of a practical challenge', () => {
    const TEMPLATE: ImportPracticalTemplate = {
      starterFiles: [{ path: 'src/main/java/ar/edu/utn/Gcd.java', content: '// TODO' }],
      visibleTests: [
        {
          path: 'src/test/java/ar/edu/utn/visible/GcdVisibleTest.java',
          content: 'class GcdVisibleTest {}',
        },
      ],
      hiddenTests: [
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/GcdHiddenTest.java',
          content: 'class GcdHiddenTest {}',
        },
      ],
    };

    /** The practical of FULL_DOC, carrying the template. */
    const TEMPLATE_DOC: CourseImportDocument = {
      ...FULL_DOC,
      units: [
        {
          ...FULL_DOC.units[0],
          challenges: [
            FULL_DOC.units[0].challenges[0],
            {
              ...(FULL_DOC.units[0].challenges[1] as ImportPracticalChallenge),
              template: TEMPLATE,
            },
          ],
        },
      ],
    };

    const BASE = '/practical-challenge/challenges/ch-p1';
    const ENGINE_ESTADO = 'PATCH /engine-challenge/challenges/ch-p1/estado';
    const BASE_FILES = [
      { path: 'pom.xml', content: '<project/>' },
      { path: 'tests/grading.yml', content: 'schemaVersion: 0' },
    ];

    /** What the template endpoints answer; every other endpoint is the happy route. */
    interface TemplateScenario {
      readonly read?: Reply;
      /** The reads in order; a read past the list is `read`, or the base read. */
      readonly reads?: readonly Reply[];
      readonly sync?: readonly Reply[];
      readonly status?: Reply;
    }

    /** The template as the repository serves it before the sync. */
    const READ_BASE: Reply = {
      status: 200,
      body: BASE_FILES,
      headers: { 'X-Template-Main-Sha': 'a'.repeat(40) },
    };

    function withTemplate(scenario: TemplateScenario = {}): Route {
      let syncs = 0;
      let reads = 0;
      return request => {
        const path = pathOf(request);
        if (request.method === 'GET' && path === `${BASE}/template/files`) {
          return scenario.reads?.[reads++] ?? scenario.read ?? READ_BASE;
        }
        if (request.method === 'POST' && path === `${BASE}/template/sync`) {
          return scenario.sync?.[syncs++] ?? ok({});
        }
        if (request.method === 'GET' && path === `${BASE}/content/status`) {
          return scenario.status ?? ok({ complete: true, missing: [] });
        }
        return happyRoute(request);
      };
    }

    it('plans template:{ref} after practical:{ref} and before publish:{ref}', () => {
      const keys = buildExpectedSteps(TEMPLATE_DOC);
      expect(keys.indexOf('template:p1')).toBe(keys.indexOf('practical:p1') + 1);
      expect(keys.indexOf('publish:p1')).toBeGreaterThan(keys.indexOf('template:p1'));
    });

    it('loads the template, then publishes once its content is complete', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(withTemplate());

      const lines = log.map(entry => entry.line);
      expect(lines.indexOf(`POST ${BASE}/template/sync`)).toBeGreaterThan(
        lines.lastIndexOf(`GET ${BASE}/provisioning-status`),
      );
      expect(lines.indexOf(ENGINE_ESTADO)).toBeGreaterThan(
        lines.indexOf(`GET ${BASE}/content/status`),
      );
      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'COMPLETED',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'template:p1')?.status).toBe('done');
      expect(statusOf(last, 'publish:p1')?.status).toBe('done');
      expect(last.phase).toBe('completed');
    });

    it('commits the document files over the base, with the grading descriptor of its hidden tests', () => {
      collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(withTemplate());

      const body = bodyOf(`POST ${BASE}/template/sync`) as {
        files: { path: string; content: string }[];
        expectedRefs: unknown;
        commitMessage: string;
        operationId: string;
      };
      const files = new Map(body.files.map(file => [file.path, file.content]));
      expect(files.get('pom.xml')).toBe('<project/>');
      expect(files.get('src/main/java/ar/edu/utn/Gcd.java')).toBe('// TODO');
      expect(files.get('tests/grading.yml')).toContain(
        'classes: [ar.edu.utn.hidden.GcdHiddenTest]',
      );
      expect(body.expectedRefs).toEqual([
        { ref: 'refs/heads/main', sha: 'a'.repeat(40) },
        { ref: 'refs/heads/tests', sha: '0'.repeat(40) },
      ]);
      expect(body.commitMessage).toBe('Import del curso: contenido de Practico');
      expect(body.operationId).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab]/);
    });

    it('keeps the template PENDING while the repository serves its snapshot, and does not publish', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(
        withTemplate({
          read: { status: 200, body: [], headers: { 'X-Template-Source': 'SNAPSHOT' } },
        }),
      );

      expect(log.some(entry => entry.line === `POST ${BASE}/template/sync`)).toBe(false);
      expect(log.some(entry => entry.line === ENGINE_ESTADO)).toBe(false);
      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'template:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      });
      expect(statusOf(last, 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_CONTENT_INCOMPLETE',
      });
      expect(last.phase).toBe('incomplete');
    });

    it('keeps the template PENDING with the missing pieces when its content is incomplete', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(withTemplate({ status: ok({ complete: false, missing: ['tests', 'codigo base'] }) }));

      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_CONTENT_INCOMPLETE',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'template:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_CONTENT_INCOMPLETE',
        errorDetail: 'tests, codigo base',
      });
      expect(log.some(entry => entry.line === ENGINE_ESTADO)).toBe(false);
      expect(statusOf(last, 'publish:p1')?.status).toBe('pending');
      expect(last.phase).toBe('incomplete');
    });

    it('reads the template again and sends it once more when a commit moved (409)', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(withTemplate({ sync: [refused(409, { code: 'STALE_REFS' }), ok({})] }));

      const lines = log.map(entry => entry.line);
      expect(lines.filter(line => line === `GET ${BASE}/template/files`)).toHaveLength(2);
      expect(lines.filter(line => line === `POST ${BASE}/template/sync`)).toHaveLength(2);
      expect(statusOf(lastOf(states), 'template:p1')?.status).toBe('done');
      expect(lastOf(states).phase).toBe('completed');
    });

    const syncIds = (): string[] =>
      log
        .filter(entry => entry.line === `POST ${BASE}/template/sync`)
        .map(entry => (entry.body as { operationId: string }).operationId);

    it('replays the same operation after a 409 that left the refs where they were', () => {
      collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(withTemplate({ sync: [refused(409, { code: 'REPOSITORY_CONFLICT' }), ok({})] }));

      const ids = syncIds();
      expect(ids).toHaveLength(2);
      expect(ids[1]).toBe(ids[0]);
    });

    it('sends a new operation id only when the replay of the same operation is refused too', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(
        withTemplate({
          sync: [
            refused(409, { code: 'REPOSITORY_CONFLICT' }),
            refused(409, { code: 'REPOSITORY_CONFLICT' }),
            ok({}),
          ],
        }),
      );

      const ids = syncIds();
      expect(ids).toHaveLength(3);
      expect(ids[1]).toBe(ids[0]);
      expect(ids[2]).not.toBe(ids[0]);
      expect(statusOf(lastOf(states), 'template:p1')?.status).toBe('done');
    });

    it('takes the template as landed, without sending it again, when the refs moved and its files are already there', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      const landed: Reply = {
        status: 200,
        body: composeTemplateFiles([], TEMPLATE),
        headers: { 'X-Template-Main-Sha': 'b'.repeat(40) },
      };
      serve(
        withTemplate({
          reads: [READ_BASE, landed],
          sync: [refused(409, { code: 'REPOSITORY_CONFLICT' })],
        }),
      );

      expect(syncIds()).toHaveLength(1);
      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'COMPLETED',
      });
      expect(statusOf(lastOf(states), 'template:p1')?.status).toBe('done');
    });

    it('stops the template as stale, for the next run, when the refs moved and its files are not the document files', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      const moved: Reply = {
        status: 200,
        body: BASE_FILES,
        headers: { 'X-Template-Main-Sha': 'b'.repeat(40) },
      };
      serve(
        withTemplate({
          reads: [READ_BASE, moved],
          sync: [refused(409, { code: 'REPOSITORY_CONFLICT' })],
        }),
      );

      expect(syncIds()).toHaveLength(1);
      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_TEMPLATE_STALE',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'template:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_TEMPLATE_STALE',
      });
      expect(last.phase).toBe('incomplete');
    });

    it('fails the template when the repository refuses its content, and keeps the publication pending', () => {
      const states = collect(orchestrator.start(createRequestFor(TEMPLATE_DOC)));
      serve(withTemplate({ sync: [refused(422, { detail: 'El paquete no coincide' })] }));

      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'FAILED',
        errorCode: 'COURSE_IMPORT_PRACTICAL_CONTENT_REJECTED',
      });
      const last = lastOf(states);
      expect(statusOf(last, 'template:p1')).toMatchObject({
        status: 'failed',
        errorCode: 'COURSE_IMPORT_PRACTICAL_CONTENT_REJECTED',
        errorDetail: 'El paquete no coincide',
      });
      expect(log.some(entry => entry.line === ENGINE_ESTADO)).toBe(false);
      expect(statusOf(last, 'publish:p1')).toMatchObject({
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_CONTENT_INCOMPLETE',
      });
    });

    it('loads the template even when the publication is off, and then skips the publication', () => {
      const states = collect(
        orchestrator.start(createRequestFor(TEMPLATE_DOC), { publish: false }),
      );
      serve(withTemplate());

      expect(log.some(entry => entry.line === `POST ${BASE}/template/sync`)).toBe(true);
      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'COMPLETED',
      });
      expect(log.some(entry => entry.line === ENGINE_ESTADO)).toBe(false);
      expect(bodyOf(stepPath('publish:p1'))).toEqual({ service: 'engine', status: 'SKIPPED' });
      expect(lastOf(states).phase).toBe('completed');
    });

    it('does not touch the template endpoints of a practical without template', () => {
      const states = collect(orchestrator.start(createRequestFor(FULL_DOC)));
      serve();

      expect(log.some(entry => entry.line.includes('/template/'))).toBe(false);
      expect(log.some(entry => entry.line.includes('/content/status'))).toBe(false);
      expect(buildExpectedSteps(FULL_DOC)).not.toContain('template:p1');
      expect(statusOf(lastOf(states), 'publish:p1')?.status).toBe('done');
    });

    it('skips a template an earlier run completed, and publishes', () => {
      const RESOURCES: Readonly<Record<string, string>> = {
        'github:g1': 'content-g1',
        'challenge:d1': 'ch-d1',
        'theory-item:q1': '101',
        'theory-item:q2': '102',
        'theory-content:d1': 'tc-1',
        'roadmap-node:d1': 'node-ch-d1',
        'challenge:p1': 'ch-p1',
        'practical:p1': 'ch-p1',
        'roadmap-node:p1': 'node-ch-p1',
      };
      const steps: CourseImportStepRecord[] = buildExpectedSteps(TEMPLATE_DOC).map(stepKey => {
        if (stepKey === 'publish:p1') return { stepKey, service: 'engine', status: 'PENDING' };
        return {
          stepKey,
          service: 'engine',
          status: 'COMPLETED',
          ...(RESOURCES[stepKey] ? { resourceId: RESOURCES[stepKey] } : {}),
        };
      });
      const route = withTemplate();
      const resumed: Route = request =>
        request.method === 'GET' && pathOf(request) === PREFIX
          ? ok(importResponse(steps, { payload: createRequestFor(TEMPLATE_DOC).payload }))
          : route(request);

      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(resumed);

      expect(log.some(entry => entry.line.includes('/template/'))).toBe(false);
      expect(log.some(entry => entry.line === ENGINE_ESTADO)).toBe(true);
      expect(statusOf(lastOf(states), 'publish:p1')?.status).toBe('done');
      expect(lastOf(states).phase).toBe('completed');
    });

    it('loads the template of a practical an earlier run already published', () => {
      const RESOURCES: Readonly<Record<string, string>> = {
        'github:g1': 'content-g1',
        'challenge:d1': 'ch-d1',
        'theory-item:q1': '101',
        'theory-item:q2': '102',
        'theory-content:d1': 'tc-1',
        'roadmap-node:d1': 'node-ch-d1',
        'challenge:p1': 'ch-p1',
        'practical:p1': 'ch-p1',
        'roadmap-node:p1': 'node-ch-p1',
      };
      const steps: CourseImportStepRecord[] = buildExpectedSteps(TEMPLATE_DOC).map(stepKey => {
        if (stepKey === 'template:p1') return { stepKey, service: 'practical', status: 'PENDING' };
        return {
          stepKey,
          service: 'engine',
          status: 'COMPLETED',
          ...(RESOURCES[stepKey] ? { resourceId: RESOURCES[stepKey] } : {}),
        };
      });
      const route = withTemplate();
      const resumed: Route = request =>
        request.method === 'GET' && pathOf(request) === PREFIX
          ? ok(importResponse(steps, { payload: createRequestFor(TEMPLATE_DOC).payload }))
          : route(request);

      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(resumed);

      expect(log.some(entry => entry.line === `POST ${BASE}/template/sync`)).toBe(true);
      expect(bodyOf(stepPath('template:p1'))).toEqual({
        service: 'practical',
        status: 'COMPLETED',
      });
      expect(log.some(entry => entry.line === ENGINE_ESTADO)).toBe(false);
      expect(statusOf(lastOf(states), 'template:p1')?.status).toBe('done');
      expect(lastOf(states).phase).toBe('completed');
    });
  });

  describe('a life recovery challenge of a document stored before system-managed recovery', () => {
    /** Resource each done step of RECOVERY_DOC records. */
    const STUCK_RESOURCES: Readonly<Record<string, string>> = {
      'github:g1': 'content-g1',
      'challenge:d1': 'ch-d1',
      'theory-item:q1': '101',
      'theory-item:q2': '102',
      'theory-content:d1': 'tc-1',
      'roadmap-node:d1': 'node-ch-d1',
      'challenge:p1': 'ch-p1',
      'practical:p1': 'ch-p1',
      'roadmap-node:p1': 'node-ch-p1',
      'challenge:dr1': 'ch-dr1',
      'theory-item:rq1': '103',
      'theory-content:dr1': 'tc-2',
    };

    const recoveryKeys = (): string[] =>
      buildExpectedSteps(RECOVERY_DOC).filter(key => /:(dr1|rq1)$/.test(key));

    /** Every step done except the recovery node and publication, which Roadmap kept refusing. */
    const stuckRoute =
      (override: Route = happyRoute): Route =>
      request => {
        if (request.method === 'GET' && pathOf(request) === PREFIX) {
          const steps: CourseImportStepRecord[] = buildExpectedSteps(RECOVERY_DOC).map(stepKey => {
            if (stepKey === 'roadmap-node:dr1') {
              return { stepKey, service: 'roadmap', status: 'FAILED' };
            }
            if (stepKey === 'publish:dr1') return { stepKey, service: 'engine', status: 'PENDING' };
            const resourceId = STUCK_RESOURCES[stepKey];
            return {
              stepKey,
              service: 'engine',
              status: 'COMPLETED',
              ...(resourceId ? { resourceId } : {}),
            };
          });
          return ok(importResponse(steps, { payload: createRequestFor(RECOVERY_DOC).payload }));
        }
        return override(request);
      };

    it('archives the orphan challenge, skips its open steps and completes a stuck import', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(stuckRoute());

      const archive = log.find(
        entry => entry.line === 'PATCH /engine-challenge/challenges/ch-dr1/estado',
      );
      expect(archive?.body).toEqual({ status: 'ARCHIVED' });
      expect(
        log.some(
          entry => (entry.body as { challengeId?: string } | null)?.challengeId === 'ch-dr1',
        ),
      ).toBe(false);
      for (const key of ['roadmap-node:dr1', 'publish:dr1']) {
        expect(bodyOf(stepPath(key))).toMatchObject({
          status: 'SKIPPED',
          errorCode: RECOVERY_SYSTEM_MANAGED_CODE,
        });
      }
      expect(log.some(entry => entry.line === `PUT ${stepPath('challenge:dr1')}`)).toBe(false);
      expect(lastOf(states).phase).toBe('completed');
    });

    it('creates nothing for a recovery challenge that never reached the Motor', () => {
      const states = collect(orchestrator.start(createRequestFor(RECOVERY_DOC)));
      serve();

      expect(
        log.some(
          entry => bodyTitle({ body: entry.body } as HttpRequest<unknown>) === 'Recuperacion',
        ),
      ).toBe(false);
      expect(log.some(entry => entry.line.includes('ch-dr1'))).toBe(false);
      for (const key of recoveryKeys()) {
        expect(bodyOf(stepPath(key))).toMatchObject({
          status: 'SKIPPED',
          errorCode: RECOVERY_SYSTEM_MANAGED_CODE,
        });
        expect(statusOf(lastOf(states), key)?.status).toBe('done');
      }
      expect(lastOf(states).phase).toBe('completed');
    });

    it('still completes when the orphan cannot be archived, and records why', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(
        stuckRoute(request => {
          if (request.method === 'PATCH' && pathOf(request).endsWith('/ch-dr1/estado')) {
            return refused(409, { code: 'ENGINE_INVALID_STATE_TRANSITION' });
          }
          if (
            request.method === 'GET' &&
            pathOf(request) === '/engine-challenge/challenges/ch-dr1'
          ) {
            return ok({ id: 'ch-dr1', status: 'PUBLISHED', type: 'THEORETICAL' });
          }
          return happyRoute(request);
        }),
      );

      expect(bodyOf(stepPath('roadmap-node:dr1'))).toMatchObject({
        status: 'SKIPPED',
        errorCode: RECOVERY_ARCHIVE_FAILED_CODE,
      });
      expect(lastOf(states).phase).toBe('completed');
    });

    it('still completes when the Motor fails with a server error on the archive', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(
        stuckRoute(request => {
          if (request.method === 'PATCH' && pathOf(request).endsWith('/ch-dr1/estado')) {
            return refused(503, {});
          }
          if (
            request.method === 'GET' &&
            pathOf(request) === '/engine-challenge/challenges/ch-dr1'
          ) {
            return refused(503, {});
          }
          return happyRoute(request);
        }),
      );

      expect(bodyOf(stepPath('publish:dr1'))).toMatchObject({
        status: 'SKIPPED',
        errorCode: RECOVERY_ARCHIVE_FAILED_CODE,
      });
      expect(lastOf(states).phase).toBe('completed');
    });

    it('does not ask the Motor again once every step of the recovery challenge is settled', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(request => {
        if (request.method === 'GET' && pathOf(request) === PREFIX) {
          const steps: CourseImportStepRecord[] = buildExpectedSteps(RECOVERY_DOC).map(stepKey => ({
            stepKey,
            service: 'engine',
            status:
              /:(dr1|rq1)$/.test(stepKey) && stepKey !== 'challenge:dr1' ? 'SKIPPED' : 'COMPLETED',
            ...(STUCK_RESOURCES[stepKey] ? { resourceId: STUCK_RESOURCES[stepKey] } : {}),
          }));
          return ok(importResponse(steps, { payload: createRequestFor(RECOVERY_DOC).payload }));
        }
        return happyRoute(request);
      });

      expect(log.some(entry => entry.line.includes('ch-dr1'))).toBe(false);
      expect(lastOf(states).phase).toBe('completed');
    });

    it('counts a recovery challenge a previous run already archived as archived', () => {
      const states = collect(orchestrator.resume(IMPORT_ID));
      serve(
        stuckRoute(request => {
          if (request.method === 'PATCH' && pathOf(request).endsWith('/ch-dr1/estado')) {
            return refused(409, { code: 'ENGINE_INVALID_STATE_TRANSITION' });
          }
          if (
            request.method === 'GET' &&
            pathOf(request) === '/engine-challenge/challenges/ch-dr1'
          ) {
            return ok({ id: 'ch-dr1', status: 'ARCHIVED', type: 'THEORETICAL' });
          }
          return happyRoute(request);
        }),
      );

      expect(bodyOf(stepPath('publish:dr1'))).toMatchObject({
        status: 'SKIPPED',
        errorCode: RECOVERY_SYSTEM_MANAGED_CODE,
      });
      expect(lastOf(states).phase).toBe('completed');
    });
  });

  describe('an import from start to end', () => {
    /** Course with biomes, a theoretical, a publishable practical and one that is not. */
    const E2E_DOC: CourseImportDocument = {
      ...FULL_DOC,
      cohort: { ...FULL_DOC.cohort, biomes: ['DESERT', 'SNOW'] },
      units: [
        {
          ...FULL_DOC.units[0],
          challenges: [
            ...FULL_DOC.units[0].challenges,
            {
              ref: 'p2',
              type: 'PRACTICAL',
              title: 'Practico bloqueado',
              difficulty: 'MEDIUM',
              retries: 3,
              approvalThreshold: 70,
              statement: 'Aun sin tests ocultos.',
              practicalType: ChallengeType.SqlQuery,
              language: 'JAVA',
              technologies: ['java'],
              stack: 'spring-boot',
              frontend: 'angular',
              persistence: 'h2',
            },
          ],
        },
      ],
    };

    /**
     * happyRoute, except that the second practical is not provisioned for publication yet: a refusal
     * that waiting fixes, so the run keeps asking until the deadline.
     */
    function e2eRoute(request: HttpRequest<unknown>): Reply {
      const path = pathOf(request);
      if (
        request.method === 'POST' &&
        path === '/engine-challenge/challenges' &&
        bodyTitle(request) === 'Practico bloqueado'
      ) {
        return ok({ id: 'ch-p2' });
      }
      if (request.method === 'POST' && path.endsWith('/ch-p2/publication/freeze')) {
        return refused(409, { status: 'REJECTED', diagnostics: ['TEMPLATE_NOT_PROVISIONED'] });
      }
      if (request.method === 'GET' && path === '/engine-challenge/challenges/ch-p2') {
        return ok({ id: 'ch-p2', status: 'DRAFT', type: 'PRACTICAL' });
      }
      return happyRoute(request);
    }

    /** What the run recorded in Courses, as `GET` of the import answers it. */
    function recordedSteps(without: (stepKey: string) => boolean = () => false): unknown[] {
      const puts = log.flatMap(entry => {
        const match = /^PUT .*\/steps\/(.+)$/.exec(entry.line);
        if (!match) return [];
        const stepKey = decodeURIComponent(match[1]);
        return without(stepKey) ? [] : [{ stepKey, ...(entry.body as object) }];
      });
      // Courses resolves the GitHub material itself, so the front never PUTs it.
      return [
        { stepKey: 'github:g1', service: 'course', status: 'COMPLETED', resourceId: 'content-g1' },
        ...puts,
      ];
    }

    const stepLines = (): string[] =>
      log
        .map(entry => entry.line)
        .filter(line => !line.includes('/sections/sync') && !line.includes('/course-cohorts/'));

    function resumeRecorded(records: unknown[], route: Route = e2eRoute): Route {
      return request =>
        request.method === 'GET' && pathOf(request) === PREFIX
          ? ok(
              importResponse(records as CourseImportStepRecord[], {
                payload: createRequestFor(E2E_DOC).payload,
              }),
            )
          : route(request);
    }

    it('publishes what can be published, skips the rest silently, completes and resumes without repeating', () => {
      const states = collect(orchestrator.start(createRequestFor(E2E_DOC)));
      serve(e2eRoute);

      expect(
        (bodyOf('POST /course/course-imports') as { payload: CourseImportPayload }).payload.cohort
          .biomes,
      ).toEqual(['DESERT', 'SNOW']);
      const lines = stepLines();
      const chainsEnd = lines.indexOf(`PUT ${stepPath('roadmap-node:p2')}`) + 1;
      expect(lines.slice(0, chainsEnd)).toEqual([
        'POST /course/course-imports',
        `GET /roadmap/courses/${COHORT_ID}`,
        `POST /engine-challenge/challenges [imp-${IMPORT_ID}-d1]`,
        `PUT ${stepPath('challenge:d1')}`,
        `POST /theoretical-challenge/items?cohortId=${COHORT_ID} [imp-${IMPORT_ID}-q1]`,
        `PUT ${stepPath('theory-item:q1')}`,
        `POST /theoretical-challenge/items?cohortId=${COHORT_ID} [imp-${IMPORT_ID}-q2]`,
        `PUT ${stepPath('theory-item:q2')}`,
        `POST /theoretical-challenge/contents [imp-${IMPORT_ID}-d1-c]`,
        `PUT ${stepPath('theory-content:d1')}`,
        `POST /roadmap/sections/rs-u1/nodes [imp-${IMPORT_ID}-d1-n]`,
        `PUT ${stepPath('roadmap-node:d1')}`,
        'PATCH /engine-challenge/challenges/ch-d1/estado',
        `PUT ${stepPath('publish:d1')}`,
        `POST /engine-challenge/challenges [imp-${IMPORT_ID}-p1]`,
        `PUT ${stepPath('challenge:p1')}`,
        'POST /practical-challenge/challenges',
        `PUT ${stepPath('practical:p1')}`,
        `POST /roadmap/sections/rs-u1/nodes [imp-${IMPORT_ID}-p1-n]`,
        `PUT ${stepPath('roadmap-node:p1')}`,
        `POST /engine-challenge/challenges [imp-${IMPORT_ID}-p2]`,
        `PUT ${stepPath('challenge:p2')}`,
        'POST /practical-challenge/challenges',
        `PUT ${stepPath('practical:p2')}`,
        `POST /roadmap/sections/rs-u1/nodes [imp-${IMPORT_ID}-p2-n]`,
        `PUT ${stepPath('roadmap-node:p2')}`,
      ]);

      // The practicals are published after every chain, together: both wait for their repository.
      const publishPhase = lines.slice(chainsEnd);
      expect(publishPhase.slice(0, 2)).toEqual([
        'GET /practical-challenge/challenges/ch-p1/provisioning-status',
        'GET /practical-challenge/challenges/ch-p2/provisioning-status',
      ]);
      expect(publishPhase.at(-3)).toBe(`PUT ${stepPath('publish:p2')}`);
      expect(publishPhase.at(-2)).toBe(`POST /roadmap/courses/${COHORT_ID}/recovery/reconcile`);
      expect(publishPhase.at(-1)).toBe(`POST ${PREFIX}/complete`);
      expect(publishPhase.indexOf(`PUT ${stepPath('publish:p1')}`)).toBeLessThan(
        publishPhase.indexOf(`PUT ${stepPath('publish:p2')}`),
      );
      // p2 kept asking the Motor until the deadline.
      expect(
        publishPhase.filter(line => line.endsWith('/ch-p2/publication/freeze')).length,
      ).toBeGreaterThan(5);

      // Every node is created on and waits for its challenge; nothing patches the availability.
      for (const ref of ['d1', 'p1', 'p2']) {
        expect(bodyOf(`imp-${IMPORT_ID}-${ref}-n`)).toMatchObject({ available: true });
      }
      expect(log.some(entry => entry.line.includes('/availability'))).toBe(false);
      expect(bodyOf(stepPath('publish:d1'))).toMatchObject({ status: 'COMPLETED' });
      expect(bodyOf(stepPath('publish:p1'))).toMatchObject({ status: 'COMPLETED' });
      expect(bodyOf(stepPath('publish:p2'))).toEqual({
        service: 'engine',
        status: 'PENDING',
        errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      });

      const last = lastOf(states);
      expect(statusOf(last, 'publish:p2')).toMatchObject({
        stepKey: 'publish:p2',
        ref: 'p2',
        kind: 'publish',
        status: 'pending',
        errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      });
      // Nothing is silently resolved: the import is incomplete until p2 is published.
      expect(last.phase).toBe('incomplete');

      // A resume repeats only what is not done: the pending publication of p2, which waits again.
      const records = recordedSteps();
      log = [];
      const resumed = collect(orchestrator.resume(IMPORT_ID));
      serve(resumeRecorded(records));
      const resumedLines = log
        .map(entry => entry.line)
        .filter(
          line =>
            !line.endsWith('/ch-p2/publication/freeze') &&
            line !== 'GET /engine-challenge/challenges/ch-p2',
        );
      expect(resumedLines).toEqual([
        `GET ${PREFIX}`,
        `POST /roadmap/courses/${COHORT_ID}/sections/sync [imp-${IMPORT_ID}-roadmap-sync]`,
        `GET /roadmap/courses/${COHORT_ID}/sections/sync/${SYNC_JOB_ID}`,
        `GET /roadmap/courses/${COHORT_ID}`,
        'GET /practical-challenge/challenges/ch-p2/provisioning-status',
        `PUT ${stepPath('publish:p2')}`,
        `POST /roadmap/courses/${COHORT_ID}/recovery/reconcile`,
        `POST ${PREFIX}/complete`,
      ]);
      expect(lastOf(resumed).phase).toBe('incomplete');
    });

    describe('when GitHub is not linked', () => {
      /** The Motor refuses the practicals until GitHub is linked. */
      function noGitRoute(request: HttpRequest<unknown>): Reply {
        if (
          request.method === 'POST' &&
          pathOf(request) === '/engine-challenge/challenges' &&
          String(bodyTitle(request)).startsWith('Practico')
        ) {
          return refused(422, { code: 'PRACTICAL_COURSE_GIT_NOT_CONFIGURED' });
        }
        return e2eRoute(request);
      }

      /** The records of a run, over the ones of the runs before it. */
      const merged = (before: unknown[]): unknown[] => {
        const byKey = new Map<string, unknown>();
        for (const record of [...before, ...recordedSteps()]) {
          byKey.set((record as { stepKey: string }).stepKey, record);
        }
        return [...byKey.values()];
      };

      it('stops at the first practical, goes on without the practicals on request, and creates them once GitHub is linked', () => {
        const first = collect(orchestrator.start(createRequestFor(E2E_DOC)));
        serve(noGitRoute);

        // The run stops, with nothing recorded for the practical, so a resume creates it.
        expect(lastOf(first).phase).toBe('interrupted');
        expect(lastOf(first).fatalError).toEqual({ code: 'COURSE_IMPORT_GIT_LINK_COURSE' });
        expect(log.some(entry => entry.line.includes(stepPath('challenge:p1')))).toBe(false);
        expect(bodyOf(stepPath('publish:d1'))).toMatchObject({ status: 'COMPLETED' });
        const afterFirst = merged([]);

        // The teacher chooses to go on: everything else is created, the practicals stay pending.
        log = [];
        const second = collect(orchestrator.resume(IMPORT_ID, { continueWithoutPracticals: true }));
        serve(resumeRecorded(afterFirst, noGitRoute));
        expect(log.some(entry => entry.line.includes('/ch-d1/'))).toBe(false);
        expect(bodyOf(stepPath('challenge:p1'))).toEqual({
          service: 'engine',
          status: 'PENDING',
          errorCode: 'COURSE_IMPORT_COURSE_GIT_MISSING',
        });
        expect(lastOf(second).phase).toBe('incomplete');
        expect(statusOf(lastOf(second), 'challenge:p1')?.status).toBe('pending');
        const afterSecond = merged(afterFirst);

        // GitHub is linked and the teacher resumes: practicals created and published.
        log = [];
        const third = collect(orchestrator.resume(IMPORT_ID));
        serve(resumeRecorded(afterSecond));
        expect(log.some(entry => entry.line.includes('/ch-d1/'))).toBe(false);
        expect(bodyOf(stepPath('challenge:p1'))).toMatchObject({ status: 'COMPLETED' });
        expect(bodyOf(stepPath('practical:p1'))).toMatchObject({ status: 'COMPLETED' });
        expect(bodyOf(stepPath('publish:p1'))).toMatchObject({ status: 'COMPLETED' });
        expect(bodyOf(stepPath('publish:p2'))).toMatchObject({
          status: 'PENDING',
          errorCode: 'COURSE_IMPORT_PRACTICAL_NOT_READY',
        });
        expect(lastOf(third).phase).toBe('incomplete');
      });

      it('asks for the account of the professor when that is what is missing', () => {
        const states = collect(orchestrator.start(createRequestFor(E2E_DOC)));
        serve(request =>
          request.method === 'POST' &&
          pathOf(request) === '/engine-challenge/challenges' &&
          String(bodyTitle(request)).startsWith('Practico')
            ? refused(422, { code: 'PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED' })
            : e2eRoute(request),
        );
        expect(lastOf(states).fatalError).toEqual({ code: 'COURSE_IMPORT_GIT_LINK_PROFESSOR' });
      });
    });

    it('with the switch off skips every publication, leaves the nodes on, waiting for their challenge, and keeps the choice on a retry', () => {
      const states = collect(orchestrator.start(createRequestFor(E2E_DOC), { publish: false }));
      serve(e2eRoute);

      expect(
        log.some(line => /\/estado|\/availability|\/publication\/freeze/.test(line.line)),
      ).toBe(false);
      for (const ref of ['d1', 'p1', 'p2']) {
        expect(bodyOf(`imp-${IMPORT_ID}-${ref}-n`)).toMatchObject({ available: true });
        expect(bodyOf(stepPath(`publish:${ref}`))).toEqual({
          service: 'engine',
          status: 'SKIPPED',
        });
      }
      expect(lastOf(states).phase).toBe('completed');

      // The retry of an import whose publications are not recorded yet takes the same choice.
      const records = recordedSteps(stepKey => stepKey.startsWith('publish:'));
      log = [];
      const resumed = collect(orchestrator.resume(IMPORT_ID));
      serve(resumeRecorded(records));
      expect(
        log.some(line => /\/estado|\/availability|\/publication\/freeze/.test(line.line)),
      ).toBe(false);
      expect(log.filter(line => line.line.startsWith('PUT')).map(line => line.line)).toEqual([
        `PUT ${stepPath('publish:d1')}`,
        `PUT ${stepPath('publish:p1')}`,
        `PUT ${stepPath('publish:p2')}`,
      ]);
      expect(lastOf(resumed).phase).toBe('completed');
    });
  });

  it('reduces a change into the next state, and an interruption frees the running elements', () => {
    const initial: CourseImportRunState = {
      importId: IMPORT_ID,
      phase: 'running',
      elements: [
        { stepKey: 'course', ref: '', kind: 'course', status: 'done' },
        { stepKey: 'roadmap-sync', ref: '', kind: 'roadmap-sync', status: 'waiting' },
      ],
    };
    const running = reduceCourseImportState(initial, {
      kind: 'element',
      stepKey: 'roadmap-sync',
      status: 'running',
    });
    expect(statusOf(running, 'roadmap-sync')?.status).toBe('running');

    const interrupted = reduceCourseImportState(running, {
      kind: 'fatal',
      code: 'COURSE_IMPORT_UNREACHABLE',
    });
    expect(interrupted.phase).toBe('interrupted');
    expect(interrupted.fatalError).toEqual({ code: 'COURSE_IMPORT_UNREACHABLE' });
    expect(statusOf(interrupted, 'roadmap-sync')?.status).toBe('waiting');
  });
});
