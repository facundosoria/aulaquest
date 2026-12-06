import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { SystemSettingsService } from '../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../core/config/system-settings/system-settings.testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, Routes, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../core/services/token-store.service';

import { GENERATOR_ROUTES, THEORETICAL_CHALLENGES_ROUTES } from './theoretical-challenges.routes';

/**
 * HU92, task 8465: the professor walks the generator end to end. Nothing of the
 * data layer is faked: the real pages, the real services, the real routes and the
 * real case converter talk to `HttpTestingController`, so the specs fail if the
 * paths, the verbs, the headers or the snake_case wire of the contract change.
 * Only the clock is fake, to move the 3 s polling without waiting.
 */

const COHORT = 'c-1';
const REQUEST = 'req-1';
const API = '/api';
const GENERATION_REQUESTS = `${API}/llm/v1/courses/${COHORT}/generation-requests`;
const REQUEST_URL = `${GENERATION_REQUESTS}/${REQUEST}`;
const DRAFT_URL = `${REQUEST_URL}/draft`;
const ITEMS_URL = `${API}/theoretical-challenge/items`;
const GENERATOR_PAGE = '/challenges/theoretical/generator';
const REVIEW_PAGE = `${GENERATOR_PAGE}/${COHORT}/requests/${REQUEST}`;
const COHORT_MEMBERSHIP_URL = `${API}/course/course-cohorts/${COHORT}/membership`;
const COHORT_URL = `${API}/course/course-cohorts/${COHORT}`;

/** What llm-service answers, on the wire (snake_case). */
const wireRequest = (status: string): Record<string, unknown> => ({
  id: REQUEST,
  kind: 'THEORY',
  status,
  total_questions: 5,
  created_at: '2026-10-10T10:00:00Z',
});

const wireQuestion = (position: number, reviewStatus = 'PENDING'): Record<string, unknown> => ({
  id: `q-${position}`,
  position,
  type: 'MULTIPLE_CHOICE',
  difficulty: 'MEDIUM',
  statement: `¿Cuál es la pregunta número ${position}?`,
  options: ['Uno', 'Dos', 'Tres', 'Cuatro'],
  correct_option_index: 1,
  review_status: reviewStatus,
  edited: false,
  regenerations_used: 0,
  regenerations_left: 3,
  generation_failed: false,
  failure_reasons: [],
});

const wireDraft = (
  statuses: string[],
  status: 'IN_REVIEW' | 'APPROVED' = 'IN_REVIEW',
): Record<string, unknown> => ({
  generation_request_id: REQUEST,
  version: 1,
  status,
  counts: {
    pending: statuses.filter(item => item === 'PENDING').length,
    approved: statuses.filter(item => item === 'APPROVED').length,
    discarded: statuses.filter(item => item === 'DISCARDED').length,
  },
  questions: statuses.map((reviewStatus, index) => wireQuestion(index + 1, reviewStatus)),
});

/** Every lazy page of some routes, so their modules can be loaded before a scenario runs. */
const lazyPages = (routes: Routes): (() => Promise<unknown>)[] =>
  routes.flatMap(route => [
    ...(route.loadComponent ? [route.loadComponent as () => Promise<unknown>] : []),
    ...lazyPages(route.children ?? []),
  ]);

/**
 * Ceiling of the warm-up below. Loading the lazy pages cold is the slow part of this file
 * (seconds, and far more when the whole suite competes for the CPU), so it gets its own
 * generous limit instead of eating the 20 s of whichever scenario navigates first.
 */
const LAZY_PAGES_WARM_UP_MS = 60_000;

describe('Question generator, from the request to the bank (HU92)', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const originalScrollIntoView = Element.prototype.scrollIntoView;

  // The router imports each lazy page on its first navigation. Done here, the scenarios
  // only time their own flow and do not depend on running first or on the suite's load.
  beforeAll(async () => {
    await Promise.all(
      lazyPages([...THEORETICAL_CHALLENGES_ROUTES, ...GENERATOR_ROUTES]).map(load => load()),
    );
  }, LAZY_PAGES_WARM_UP_MS);

  beforeEach(() => {
    // jsdom has no layout; the flow still exercises the real navigation and HTTP contract.
    Element.prototype.scrollIntoView = vi.fn();
    // The draw of the form: 0.009 gives a type of 5 questions the split 3/1/1.
    vi.spyOn(Math, 'random').mockReturnValue(0.009);
    // Only the timers: Angular and the router rely on promises, which stay real.
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] });
    TestBed.configureTestingModule({
      providers: [
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter(
          [
            {
              path: 'challenges/theoretical',
              children: [...THEORETICAL_CHALLENGES_ROUTES, ...GENERATOR_ROUTES],
            },
          ],
          withComponentInputBinding(),
        ),
        TokenStoreService,
      ],
    });
    // Keep the real session contract (organization storage and remote cleanup), faking only the identity boundary.
    const tokenStore = TestBed.inject(TokenStoreService);
    vi.spyOn(tokenStore, 'hasAnyRole').mockReturnValue(true);
    vi.spyOn(tokenStore, 'isAuthenticated').mockReturnValue(true);
    vi.spyOn(tokenStore, 'organizationId').mockReturnValue('00000000-0000-4000-8000-000000000092');
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      // The regional format of the dates reads the settings of the platform, on its own.
      http.match(request => request.url.includes('system-settings'));
      // The review asks for the categories as it opens; these scenarios choose none.
      http.match(request => request.url.endsWith('/item-categories'));
      http.verify();
    } finally {
      vi.useRealTimers();
      vi.restoreAllMocks();
      Element.prototype.scrollIntoView = originalScrollIntoView;
    }
  });

  /** Lets signals, effects, resources and the router settle, as the browser would. */
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 6; round++) {
      harness.detectChanges();
      await vi.advanceTimersByTimeAsync(0);
    }
  };

  const page = (): HTMLElement => harness.routeNativeElement!;
  const text = (): string => page().textContent ?? '';

  const pending = (url: string, method = 'GET'): HttpRequest<unknown>[] =>
    http
      .match(request => request.method === method && request.url === url)
      .map(match => match.request);

  /** Answers the one GET of a url, failing if there is none or more than one. */
  const answerGet = (url: string, body: object): void => {
    http.expectOne(request => request.method === 'GET' && request.url === url).flush(body);
  };

  /** Resolves the real professor guards used by the review route before it loads. */
  const answerReviewRoute = async (): Promise<void> => {
    const membershipRequest = await vi.waitFor(() => http.expectOne(COHORT_MEMBERSHIP_URL));
    membershipRequest.flush({
      courseCohortId: COHORT,
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    await settle();

    const cohortRequest = http.expectOne(COHORT_URL);
    cohortRequest.flush({
      id: COHORT,
      courseBaseId: 'course-1',
      courseBaseName: 'Test course',
      status: 'ACTIVE',
      startDate: '2026-01-01',
      endDate: '2026-12-31',
    });
    await settle();

    http.expectOne(`${COHORT_URL}/participants?role=PROFESSOR&size=50`).flush({ content: [] });
    http
      .expectOne(`${COHORT_URL}/participants?role=PROFESSOR_READ_ONLY&size=50`)
      .flush({ content: [] });
    await settle();
  };

  /** The list of requests is read again when the followed status changes. */
  const answerRequestList = (items: unknown[] = []): void => {
    for (const match of http.match(
      request => request.method === 'GET' && request.url === GENERATION_REQUESTS,
    )) {
      match.flush({ items });
    }
  };

  const buttonByText = (label: string, root: ParentNode = page()): HTMLButtonElement => {
    const button = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      candidate.textContent?.trim().startsWith(label),
    );
    if (!button) {
      throw new Error(`There is no button "${label}"`);
    }
    return button;
  };

  const tabByText = (label: string): HTMLButtonElement => {
    const tab = Array.from(page().querySelectorAll<HTMLButtonElement>('[role="tab"]')).find(
      candidate => candidate.textContent?.trim().startsWith(label),
    );
    if (!tab) {
      throw new Error(`There is no tab "${label}"`);
    }
    return tab;
  };

  /** Presses a button of the confirmation that a bulk action opens (develop asks before it runs). */
  const answerDialog = (label: string): void => {
    const button = Array.from(
      page().querySelectorAll<HTMLButtonElement>('[role="alertdialog"] button'),
    ).find(candidate => candidate.textContent?.trim() === label);
    if (!button) {
      throw new Error(`No confirmation button "${label}"`);
    }
    button.click();
  };

  const card = (position: number): HTMLElement => {
    const found = Array.from(page().querySelectorAll<HTMLElement>('article')).find(
      article => article.querySelector('h3')?.getAttribute('aria-label') === `Pregunta ${position}`,
    );
    if (!found) {
      throw new Error(`There is no card for question ${position}`);
    }
    return found;
  };

  const inputOf = (label: string): HTMLInputElement => {
    const field = Array.from(page().querySelectorAll<HTMLElement>('generic-input')).find(
      candidate => candidate.querySelector('label')?.textContent?.includes(label),
    );
    const input = field?.querySelector('input');
    if (!input) {
      throw new Error(`There is no field "${label}"`);
    }
    return input;
  };

  const typeInto = async (label: string, value: string): Promise<void> => {
    const input = inputOf(label);
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await settle();
  };

  /** Opens the generator as the professor of one cohort, with its material and past requests. */
  const openGenerator = async (
    documents: unknown[] = [{ id: 'doc-1', name: 'Apuntes.pdf', page_count: 12 }],
    pastRequests: unknown[] = [],
  ): Promise<void> => {
    harness = await RouterTestingHarness.create();
    // From the bank of the course, as the professor opens it: the course travels in `?course=`.
    await harness.navigateByUrl(`${GENERATOR_PAGE}?course=${COHORT}`);
    await settle();
    answerGet(`${API}/course/course-cohorts/me`, {
      content: [
        {
          id: COHORT,
          course_base_name: 'Programación IV',
          start_date: '2026-03-01',
          professor_role: 'PROFESSOR',
        },
      ],
    });
    await settle();
    answerGet(`${API}/llm/v1/courses/${COHORT}/generation-material/documents`, {
      items: documents,
    });
    answerRequestList(pastRequests);
    await settle();
  };

  const openReview = async (): Promise<void> => {
    harness = await RouterTestingHarness.create();
    const navigation = harness.navigateByUrl(REVIEW_PAGE);
    await answerReviewRoute();
    await navigation;
    await settle();
  };

  it('Scenario 1 - the professor sees the request in progress and then 5 drafts to review', async () => {
    await openGenerator();

    // The professor asks for 5 multiple choice questions about one document.
    page().querySelector<HTMLInputElement>('generic-checkbox input')?.click();
    await settle();
    // HU120: questions by type; the total is their sum.
    await typeInto('Opción múltiple', '5');
    await typeInto('Verdadero o falso', '0');
    await typeInto('Respuesta corta', '0');
    await typeInto('Respuesta abierta', '0');
    buttonByText('Generar ').click();
    await settle();

    // E1: one POST, with the idempotency key and the snake_case body of the contract.
    const [create] = http.match(
      request => request.method === 'POST' && request.url === GENERATION_REQUESTS,
    );
    expect(create.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    expect(create.request.body).toEqual({
      kind: 'THEORY',
      total_questions: 5,
      type_percent: { multiple_choice: 100, true_false: 0, short_answer: 0, open_answer: 0 },
      // HU92: the 5 questions of the type follow the draw the form started with.
      difficulty_percent: { easy: 60, medium: 20, hard: 20 },
      distribution: [{ type: 'MULTIPLE_CHOICE', easy: 3, medium: 1, hard: 1 }],
      documents: [{ document_id: 'doc-1' }],
    });
    create.flush(wireRequest('PENDING'), { status: 202, statusText: 'Accepted' });
    await settle();

    // E3: the request is followed and the page says it is waiting.
    answerRequestList([wireRequest('PENDING')]);
    answerGet(REQUEST_URL, wireRequest('PENDING'));
    await settle();
    expect(text()).toContain('Tu pedido está en cola');

    // 3 s later it is checked again and it is being generated.
    await vi.advanceTimersByTimeAsync(3_000);
    await settle();
    answerGet(REQUEST_URL, wireRequest('GENERATING'));
    await settle();
    expect(text()).toContain('El generador está escribiendo las preguntas');
    answerRequestList([wireRequest('GENERATING')]);

    // 3 s later it is ready and the review is offered.
    await vi.advanceTimersByTimeAsync(3_000);
    await settle();
    answerGet(REQUEST_URL, wireRequest('READY'));
    await settle();
    answerRequestList([wireRequest('READY')]);
    expect(text()).toContain('Las preguntas están listas para revisar.');

    // Once it is ready, nothing is asked again.
    await vi.advanceTimersByTimeAsync(30_000);
    expect(pending(REQUEST_URL)).toHaveLength(0);

    // The professor opens the review: E4 brings the 5 questions.
    buttonByText(
      'Revisar preguntas',
      page().querySelector('[aria-labelledby="followed-heading"]')!,
    ).click();
    // The review page is lazy: wait for the router to get there.
    await answerReviewRoute();
    await vi.waitFor(() => expect(TestBed.inject(Router).url).toBe(REVIEW_PAGE));
    await settle();
    answerGet(DRAFT_URL, wireDraft(['PENDING', 'PENDING', 'PENDING', 'PENDING', 'PENDING']));
    await settle();

    expect(page().querySelectorAll('article')).toHaveLength(5);
    for (const position of [1, 2, 3, 4, 5]) {
      expect(text()).toContain(`¿Cuál es la pregunta número ${position}?`);
    }
    expect(text()).toMatch(/Pendientes\s+5/);
    expect(text()).toMatch(/Aprobadas\s+0/);
    expect(text()).toMatch(/Descartadas\s+0/);
  });

  it('Scenario 4 - a request without enough material is adjusted with one more document and sent as a new request that becomes ready', async () => {
    const failed = {
      ...wireRequest('FAILED'),
      failure_code: 'INSUFFICIENT_MATERIAL',
      parameters: {
        type_percent: { multiple_choice: 100, true_false: 0, short_answer: 0, open_answer: 0 },
        difficulty_percent: { easy: 30, medium: 50, hard: 20 },
        documents: [{ document_id: 'doc-1', page_from: 2, page_to: 3 }],
        instructions: 'Preguntas cortas.',
      },
    };
    const NEW_REQUEST = 'req-2';
    await openGenerator(
      [
        { id: 'doc-1', name: 'Apuntes.pdf', page_count: 12 },
        { id: 'doc-2', name: 'Guia.pdf', page_count: 4 },
      ],
      [failed],
    );

    // The professor opens the failed request from "Tus pedidos" (HU120): the page says what
    // happened and offers to adjust it.
    tabByText('Tus pedidos').click();
    await settle();
    buttonByText('Ver estado').click();
    await settle();
    answerGet(REQUEST_URL, failed);
    await settle();
    answerRequestList([failed]);
    expect(text()).toContain('Usá "Ajustar el pedido" para corregirlo.');
    expect(() => buttonByText('Volver a pedir')).toThrow();

    // Adjusting loads the request into the form and sends nothing.
    buttonByText('Ajustar el pedido').click();
    await settle();
    expect(pending(GENERATION_REQUESTS, 'POST')).toHaveLength(0);
    expect(inputOf('Opción múltiple').value).toBe('5');
    expect(text()).toContain('El material no alcanzó: sumá documentos o páginas');
    expect(document.activeElement?.id).toBe('request-heading');

    // The professor adds the second document and sends: E1 again, as a new request.
    page().querySelectorAll<HTMLInputElement>('generic-checkbox input')[1]?.click();
    await settle();
    buttonByText('Generar ').click();
    await settle();
    const [create] = http.match(
      request => request.method === 'POST' && request.url === GENERATION_REQUESTS,
    );
    expect(create.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    expect(create.request.body).toEqual({
      kind: 'THEORY',
      total_questions: 5,
      type_percent: { multiple_choice: 100, true_false: 0, short_answer: 0, open_answer: 0 },
      // HU120: 30/50/20 % of 5 questions is 2/2/1 in the form, sent back as 40/40/20 %.
      difficulty_percent: { easy: 40, medium: 40, hard: 20 },
      distribution: [{ type: 'MULTIPLE_CHOICE', easy: 2, medium: 2, hard: 1 }],
      documents: [{ document_id: 'doc-1', page_from: 2, page_to: 3 }, { document_id: 'doc-2' }],
      instructions: 'Preguntas cortas.',
    });
    create.flush(
      { ...wireRequest('PENDING'), id: NEW_REQUEST },
      { status: 202, statusText: 'Accepted' },
    );
    await settle();

    // The new request is followed until it is ready; the failed one stays in the history.
    answerRequestList([{ ...wireRequest('PENDING'), id: NEW_REQUEST }, failed]);
    answerGet(`${GENERATION_REQUESTS}/${NEW_REQUEST}`, {
      ...wireRequest('READY'),
      id: NEW_REQUEST,
    });
    await settle();
    answerRequestList([{ ...wireRequest('READY'), id: NEW_REQUEST }, failed]);
    expect(text()).toContain('Las preguntas están listas para revisar.');
    tabByText('Tus pedidos').click();
    await settle();
    expect(text()).toContain('Falló');
    expect(text()).not.toContain('El material no alcanzó: sumá');
  });

  it('Scenario 2 - approving 3 and discarding 2 sends exactly 3 items to the bank', async () => {
    await openReview();
    answerGet(DRAFT_URL, wireDraft(['PENDING', 'PENDING', 'PENDING', 'PENDING', 'PENDING']));
    await settle();

    // E6: three questions approved and two discarded, one request each.
    const outcome: Record<number, 'APPROVED' | 'DISCARDED'> = {
      1: 'APPROVED',
      2: 'APPROVED',
      3: 'APPROVED',
      4: 'DISCARDED',
      5: 'DISCARDED',
    };
    for (const position of [1, 2, 3, 4, 5]) {
      const status = outcome[position];
      buttonByText(status === 'APPROVED' ? 'Aprobar' : 'Descartar', card(position)).click();
      await settle();
      if (status === 'DISCARDED') {
        answerDialog('Descartar');
        await settle();
      }
      const review = http.expectOne(
        request =>
          request.method === 'PUT' && request.url === `${DRAFT_URL}/questions/q-${position}/review`,
      );
      expect(review.request.body).toEqual({ review_status: status });
      review.flush(wireQuestion(position, status));
      await settle();
    }
    expect(text()).toMatch(/Pendientes\s+0/);
    expect(text()).toMatch(/Aprobadas\s+3/);
    expect(text()).toMatch(/Descartadas\s+2/);

    // E8: the whole set is approved; the draft is frozen.
    buttonByText('Aprobar el conjunto').click();
    await settle();
    answerDialog('Aprobar la versión');
    await settle();
    const approval = http.expectOne(
      request => request.method === 'POST' && request.url === `${DRAFT_URL}/approval`,
    );
    approval.flush(
      wireDraft(['APPROVED', 'APPROVED', 'APPROVED', 'DISCARDED', 'DISCARDED'], 'APPROVED'),
    );
    await settle();

    // Import: exactly one POST /items per approved question, in position order.
    buttonByText('Añadir 3 preguntas al banco').click();
    await settle();
    answerDialog('Añadir 3');
    await settle();
    const imported: unknown[] = [];
    for (const position of [1, 2, 3]) {
      const create = http.expectOne(
        request => request.method === 'POST' && request.url === ITEMS_URL,
      );
      imported.push((create.request.body as { origin: unknown }).origin);
      create.flush({ item_id: 100 + position }, { status: 201, statusText: 'Created' });
      await settle();
    }

    expect(imported).toEqual([
      { generation_request_id: REQUEST, position: 1, course_cohort_id: COHORT },
      { generation_request_id: REQUEST, position: 2, course_cohort_id: COHORT },
      { generation_request_id: REQUEST, position: 3, course_cohort_id: COHORT },
    ]);
    // Nothing else goes to the bank: the discarded ones (4 and 5) never leave the draft.
    expect(pending(ITEMS_URL, 'POST')).toHaveLength(0);
    expect(text()).toContain('3 preguntas ya están en el banco');
    expect(text()).toContain('3 nuevas');
  });
});
