import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { PendingCorrectionQueue } from '../../../../courses/data-access/pending-correction-queue';
import {
  PendingCorrection,
  PendingCorrectionsService,
} from '../../../../courses/data-access/pending-corrections.service';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ManualCorrectionService } from '../../data-access/manual-correction.service';
import { AppealQueueService } from '../../data-access/appeal-queue.service';
import type { PendingAppeal } from '../../data-access/appeal.models';
import type { PendingCorrection as QueueAnswer } from '../../data-access/manual-correction.models';
import { KeyTermsEditorComponent } from '../../ui/key-terms-editor/key-terms-editor.component';
import {
  TeacherAttemptDetailPageComponent,
  studentNameOf,
} from './teacher-attempt-detail-page.component';

const REVIEW_URL = '/api/theoretical-challenge/attempts/att-1/teacher-review';
const TOTAL_URL = '/api/theoretical-challenge/attempts/att-1/teacher-total-grade';
const OLD_HISTORY_URL = '/api/theoretical-challenge/corrections/eval-1/rectifications';
const NAMES_URL = '/api/users/profile/mini/by-ids';

/**
 * The review as the back sends it (snake_case, TeacherAttemptReviewResponse): two open answers of
 * 50 points each, on 100. Each question with a manual correction gets its id in `corrections`.
 */
/** O-2: the pending appeals of the challenge; none unless a test says so. */
const pendingAppeals = signal<PendingAppeal[] | undefined>([]);
const appealQueue = {
  pending: (): { hasValue: () => boolean; value: typeof pendingAppeals } => ({
    hasValue: (): boolean => pendingAppeals() !== undefined,
    value: pendingAppeals,
  }),
};

const reviewBody = (overrides: Record<string, unknown> = {}): Record<string, unknown> => ({
  attempt_id: 'att-1',
  status: 'GRADED',
  grade: 72.5,
  grade_scale: 100,
  answers_revealed: true,
  questions: [
    {
      position: 1,
      item_version_id: 1,
      statement: 'Primera',
      type: 'OPEN_ANSWER',
      answered: true,
      student_response: { answer: 'Una respuesta' },
      outcome: 'PARTIAL',
      points_obtained: 36.25,
      points_possible: 50,
      correct_answer: null,
      grading_item_version_id: 1,
      grading_payload: null,
      grading_response: null,
      teacher_feedback: null,
      ai_assisted: false,
    },
    {
      position: 2,
      item_version_id: 2,
      statement: 'Segunda',
      type: 'OPEN_ANSWER',
      answered: true,
      student_response: { answer: 'Otra respuesta' },
      outcome: 'PARTIAL',
      points_obtained: 36.25,
      points_possible: 50,
      correct_answer: null,
      grading_item_version_id: 2,
      grading_payload: null,
      grading_response: null,
      teacher_feedback: null,
      ai_assisted: false,
    },
  ],
  effective_grade: 72.5,
  manually_adjusted: false,
  rectifications: [],
  integrity_flags: [],
  corrections: [
    { item_version_id: 1, correction_id: 'c-1' },
    { item_version_id: 2, correction_id: 'c-2' },
  ],
  ...overrides,
});

/**
 * The manual correction queue reads its own lists as soon as it exists; the page only needs its
 * settle call, so the spec swaps it for a fake and keeps the HTTP calls of this page alone.
 */
/** The course queue the page reads the AI suggestions from (#2428); nothing until a spec sets it. */
const queueAnswers = signal<QueueAnswer[] | undefined>(undefined);
const queueReload = vi.fn();
const courseQueue = vi.fn((_cohortId: () => string | undefined) => ({
  value: queueAnswers,
  hasValue: (): boolean => queueAnswers() !== undefined,
  isLoading: signal(false),
  error: signal(undefined),
  status: signal('resolved'),
  reload: queueReload,
}));

const manualCorrection = {
  settle: vi.fn(() => of({ correctionId: 'c-2', pointsObtained: 45, challengeGraded: false })),
  acceptSuggestion: vi.fn(() =>
    of({ correctionId: 'c-1', pointsObtained: 45, challengeGraded: false }),
  ),
  courseQueue,
};

/**
 * An answer of the queue with an AI suggestion graded by the rubric (HU91, HU123), on 100: the
 * points the "Usar" button types.
 */
const suggested = (
  correctionId: string,
  suggestedPoints: number,
  overrides: Partial<QueueAnswer> = {},
): QueueAnswer => ({
  correctionId,
  contentId: 'content-1',
  statement: 'Primera',
  instructions: null,
  rubric: null,
  points: 50,
  answer: 'Una respuesta',
  gradeScale: 100,
  dueSoon: false,
  currentScore: null,
  suggestion: {
    status: 'SUGGESTED',
    correct: true,
    suggestedPoints,
    reviewReason: 'RUBRIC_MET',
    source: 'LLM_SERVICE',
    suspectAnswer: false,
    coverage: null,
    matchedTerms: null,
    missingTerms: null,
    needsReview: true,
    correctionPath: 'AI',
    aiOutcome: 'APPLIED',
    score: 0.9,
    justification: `Justificación de ${correctionId}`,
    criteriaScores: null,
  },
  ...overrides,
});

/** An answer of the queue whose suggestion found no material to compare it with (HU91). */
const withoutMaterial = (
  correctionId: string,
  overrides: Partial<QueueAnswer> = {},
): QueueAnswer => {
  const base = suggested(correctionId, 0);
  return {
    ...base,
    suggestion: {
      ...base.suggestion!,
      correct: false,
      suggestedPoints: null,
      reviewReason: 'NO_SUPPORT',
      correctionPath: 'NO_AI',
      aiOutcome: 'NOT_APPLIED',
      justification: null,
    },
    ...overrides,
  };
};

describe('TeacherAttemptDetailPageComponent (10.2, 10.3b, 10.6)', () => {
  const cohortValue = signal<{ id: string } | null>({ id: 'cohort-1' });
  const canWriteValue = signal(true);
  const cohortError = signal<string | null>(null);
  let fixture: ComponentFixture<TeacherAttemptDetailPageComponent>;
  let http: HttpTestingController;
  let page: TeacherAttemptDetailPageComponent;

  /** The members the template calls, typed without their protected modifiers. */
  const ui = (): {
    typePoints(itemVersionId: number, text: string): void;
    typeTotal(text: string): void;
    typeFeedback(itemVersionId: number, text: string): void;
    reason: { set(value: string): void; (): string };
    correct(): void;
    confirmAnnulmentCorrect(): void;
    cancelAnnulmentCorrect(): void;
    useAllSuggestions(): void;
    canLeave(url: string): boolean;
    confirmLeave(): void;
    pointsError(question: { itemVersionId: number; correctionId: string | null }): string;
  } => page as never;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /**
   * Lets the resources take the answer. Not `whenStable()`: the page keeps a loader running, so the
   * zone never reports stable here.
   */
  const settled = (): Promise<void> => new Promise(resolve => setTimeout(resolve, 0));

  /** The requests to a URL that are still waiting for an answer. */
  const live = (url: string): TestRequest[] =>
    http.match(url).filter(request => !request.cancelled);

  /** Answers the pending review read; a reload cancels the read it replaces, so only live ones count. */
  const answerPending = async (review: Record<string, unknown> = reviewBody()): Promise<void> => {
    TestBed.tick();
    live(REVIEW_URL).forEach(request => request.flush(review));
    await settled();
    fixture.detectChanges();
  };

  /** Creates the page; the student's name, if any, is read when the page is created. */
  const create = (): void => {
    fixture = TestBed.createComponent(TeacherAttemptDetailPageComponent);
    page = fixture.componentInstance;
  };

  const open = async (review: Record<string, unknown> = reviewBody()): Promise<void> => {
    create();
    fixture.componentRef.setInput('attemptId', 'att-1');
    fixture.detectChanges();
    await answerPending(review);
  };

  beforeEach(() => {
    manualCorrection.settle.mockClear();
    manualCorrection.acceptSuggestion.mockClear();
    queueAnswers.set(undefined);
    queueReload.mockClear();
    courseQueue.mockClear();
    cohortValue.set({ id: 'cohort-1' });
    canWriteValue.set(true);
    cohortError.set(null);
    pendingAppeals.set([]);
    TestBed.configureTestingModule({
      imports: [TeacherAttemptDetailPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: ManualCorrectionService, useValue: manualCorrection },
        { provide: AppealQueueService, useValue: appealQueue },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: cohortValue,
            canWrite: canWriteValue,
            error: cohortError,
            loadCohort: vi.fn(),
          },
        },
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    history.replaceState(null, '');
  });

  afterEach(() => {
    history.replaceState(null, '');
    http.verify();
  });

  it('shows the effective grade and names it as adjusted when the professor set it by hand', async () => {
    await open(reviewBody({ manually_adjusted: true }));

    expect(text()).toContain('72,50');
    expect(text()).toContain('Nota ajustada por el profesor');
  });

  it('does not name the grade as adjusted when it is the calculated one', async () => {
    await open();

    expect(text()).not.toContain('Nota ajustada por el profesor');
  });

  it('says where the points are saved, with a button that goes to "Guardar cambios" (H-31)', async () => {
    await open();

    const host = fixture.nativeElement as HTMLElement;
    expect(text()).toContain('Se guarda con “Guardar cambios” al final de la página');
    // jsdom has no layout, so the scroll is a stub the test can read.
    const save = host.querySelector<HTMLElement>('.rectify .actions')!;
    save.scrollIntoView = vi.fn();
    const scroll = save.scrollIntoView;
    host.querySelector<HTMLButtonElement>('.save-hint button')!.click();

    // `nearest`: centering the last block of the page would scroll the shell and leave the screen half empty.
    expect(scroll).toHaveBeenCalledWith({ behavior: 'smooth', block: 'nearest' });
  });

  it('keeps the review on screen while it reloads after a save, so the scroll does not jump', async () => {
    await open();

    ui().typePoints(2, '45');
    ui().correct();
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();

    // The reload is still in flight: the questions stay instead of the page loading.
    expect(live(REVIEW_URL)).toHaveLength(1);
    expect(text()).toContain('Segunda');
    await answerPending();
  });

  it('says which button applies the changes in the preview (H-62)', async () => {
    await open();

    ui().typePoints(1, '45');
    fixture.detectChanges();

    expect(text()).toContain('Se aplican con «Guardar cambios», al final de la página.');
  });

  it('names the way back once, as the accessible name of its link (H-32)', async () => {
    await open();

    const back = (fixture.nativeElement as HTMLElement).querySelector('a.back');
    expect(back?.getAttribute('aria-label')).toBe('Volver a Calificaciones');
  });

  it('shows an annulled question with its reason instead of its outcome, and the annulled attempt (H-57)', async () => {
    const body = reviewBody({ annulled: true });
    const questions = body['questions'] as Record<string, unknown>[];
    questions[0]['annulled'] = true;
    questions[0]['annulment_reason'] = 'Copió de un apunte';
    await open(body);

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.status generic-badge')?.textContent).toContain('Anulada');
    expect(text()).toContain('Motivo: Copió de un apunte');
    expect(text()).toContain('Intento anulado');
  });

  it('shows a generic label when the tracking page passed no student name', async () => {
    await open();

    expect(text()).toContain('Alumno sin nombre disponible');
  });

  it('sums up the attempt in its header: the grade, how many questions and how many to grade', async () => {
    const body = reviewBody();
    const questions = body['questions'] as Record<string, unknown>[];
    questions[1] = { ...questions[1], points_obtained: null, outcome: 'PENDING' };
    await open(body);

    const flat = (element: Element | null): string =>
      element?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
    const stats = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.summary-stats > div'),
    ).map(stat => [flat(stat.querySelector('dt')), flat(stat.querySelector('dd'))]);
    expect(stats).toEqual([
      ['Nota total efectiva', '72,50/ 100'],
      ['Preguntas', `${questions.length}`],
      ['Por corregir', '1'],
    ]);
    expect(text()).toContain('Entrega pendiente de corrección');
  });

  it('keeps the activity signals in a closed section that counts them and says they are no proof', async () => {
    await open(
      reviewBody({
        integrity_flags: [
          { flag_id: 'f-1', code: 'EXTERNAL_PASTE', severity: 'REVIEW', status: 'OPEN' },
          { flag_id: 'f-2', code: 'TYPING_TOO_FAST', severity: 'REVIEW', status: 'OPEN' },
        ],
      }),
    );

    const host = fixture.nativeElement as HTMLElement;
    const section = host.querySelector('.indicators');
    const rows = Array.from(section?.querySelectorAll('.flag') ?? []).map(row =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(section?.querySelector('button')?.getAttribute('aria-expanded')).toBe('false');
    expect(section?.textContent).toContain('Indicadores de actividad');
    expect(section?.textContent).toContain('No constituyen por sí solas una prueba');
    expect(rows).toEqual([
      'Pegado desde afuera Detectado',
      'Escritura a velocidad inusual Detectado',
    ]);
  });

  it('leaves the activity section out when the attempt has no signals', async () => {
    await open();

    expect((fixture.nativeElement as HTMLElement).querySelector('.indicators')).toBeNull();
  });

  it('refuses a points value above the question maximum without calling the backend', async () => {
    await open();

    ui().typePoints(2, '60');
    fixture.detectChanges();

    expect(ui().pointsError({ itemVersionId: 2, correctionId: 'c-2' })).toContain('50');
    ui().correct();
    expect(manualCorrection.settle).not.toHaveBeenCalled();
    expect(http.match(() => true)).toEqual([]);
  });

  it('refuses negative points without calling the backend', async () => {
    await open();

    ui().typePoints(2, '-5');
    fixture.detectChanges();

    expect(ui().pointsError({ itemVersionId: 2, correctionId: 'c-2' })).not.toBe('');
    ui().correct();
    expect(manualCorrection.settle).not.toHaveBeenCalled();
    expect(http.match(() => true)).toEqual([]);
  });

  it('previews 72,50 becoming 81,25 (+8,75) while the professor edits a question', async () => {
    await open();

    ui().typePoints(1, '45');
    fixture.detectChanges();

    expect(text()).toContain('72,50 → 81,25 (+8,75)');
    expect(text()).toContain('Cambios sin aplicar');
  });

  it('previews where the total lands on the first correction, when nothing is graded yet (D-I)', async () => {
    const ungraded = reviewBody();
    (ungraded['questions'] as Record<string, unknown>[]).forEach(question => {
      question['points_obtained'] = null;
      question['outcome'] = null;
    });
    ungraded['effective_grade'] = null;
    await open(ungraded);

    ui().typePoints(1, '45');
    ui().typePoints(2, '30');
    fixture.detectChanges();

    expect(text()).toContain('Con estos puntajes la nota total quedaría en 75,00.');
    expect(text()).not.toContain('Sin cambios en los puntajes.');
    // The total field is for a rectification: it does not take the preview by itself.
    const total = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '.total-input input',
    );
    expect(total?.value).toBe('');
    ui().correct();
    http.expectNone(TOTAL_URL);
    await answerPending(reviewBody());
  });

  it('keeps the grade still and warns when the grade is adjusted by hand', async () => {
    await open(reviewBody({ manually_adjusted: true }));

    ui().typePoints(1, '45');
    fixture.detectChanges();

    expect(text()).toContain('72,50 → 72,50');
    expect(text()).toContain('no modifica la nota ajustada');
  });

  it('asks before leaving with unapplied changes, and lets go when there are none', async () => {
    await open();

    expect(ui().canLeave('/somewhere')).toBe(true);

    ui().typePoints(1, '45');
    expect(ui().canLeave('/somewhere')).toBe(false);
  });

  it('asks again after an agreed navigation is cancelled by another guard', async () => {
    await open();
    TestBed.inject(Router).resetConfig([
      { path: 'somewhere', canActivate: [(): boolean => false], children: [] },
    ]);
    ui().typePoints(1, '45');
    fixture.detectChanges();

    expect(ui().canLeave('/somewhere')).toBe(false);
    ui().confirmLeave();
    await settled();

    expect(ui().canLeave('/somewhere')).toBe(false);
  });

  it('asks before rectifying an annulled attempt, and sends nothing when the professor backs out', async () => {
    await open(reviewBody({ annulled: true }));

    ui().typeTotal('80');
    fixture.detectChanges();
    ui().correct();
    fixture.detectChanges();

    expect(text()).toContain(
      'Este intento está anulado por integridad. Al rectificar la nota se levanta la anulación.',
    );
    http.expectNone(TOTAL_URL);

    ui().cancelAnnulmentCorrect();
    fixture.detectChanges();

    expect(text()).not.toContain('Al rectificar la nota se levanta la anulación');
    http.expectNone(TOTAL_URL);
    expect(manualCorrection.settle).not.toHaveBeenCalled();
  });

  it('sends the rectification of an annulled attempt once the professor confirms it', async () => {
    await open(reviewBody({ annulled: true }));

    ui().typeTotal('80');
    fixture.detectChanges();
    ui().correct();
    ui().confirmAnnulmentCorrect();

    const request = http.expectOne(TOTAL_URL);
    expect(request.request.body).toEqual({ grade: 80 });
    request.flush({ grade: 80, grade_revision: 2, audit_id: 'a-8', changed: true });
    await answerPending(reviewBody({ annulled: true }));
  });

  it('asks before rectifying an attempt with an annulled question, and not for a plain attempt', async () => {
    const body = reviewBody();
    (body['questions'] as Record<string, unknown>[])[0]['annulled'] = true;
    await open(body);

    ui().typeTotal('80');
    fixture.detectChanges();
    ui().correct();
    fixture.detectChanges();

    expect(text()).toContain('Al rectificar la nota se levanta la anulación');
    http.expectNone(TOTAL_URL);
    ui().cancelAnnulmentCorrect();
    await answerPending(body);
  });

  it('does not ask before rectifying a plain attempt', async () => {
    await open();

    ui().typeTotal('80');
    fixture.detectChanges();
    ui().correct();

    expect(text()).not.toContain('Al rectificar la nota se levanta la anulación');
    const request = http.expectOne(TOTAL_URL);
    request.flush({ grade: 80, grade_revision: 2, audit_id: 'a-7', changed: true });
    await answerPending(reviewBody());
  });

  it('sends each changed question through the correction, with the reason', async () => {
    await open();

    ui().typePoints(2, '45');
    ui().reason.set('Error al sumar');
    ui().correct();

    expect(manualCorrection.settle).toHaveBeenCalledWith('c-2', 45, 'Error al sumar', null);
    http.expectNone(TOTAL_URL);
    await answerPending(reviewBody());
  });

  it('sends the total grade to the attempt, in the scale of the questionnaire, only when it changed', async () => {
    await open();

    ui().typeTotal('80');
    fixture.detectChanges();
    ui().correct();

    const request = http.expectOne(TOTAL_URL);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ grade: 80 });
    request.flush({ grade: 80, grade_revision: 2, audit_id: 'a-7', changed: true });
    await answerPending(reviewBody());
  });

  it('sends the total only after the questions are corrected, so the typed total is the one that stays', async () => {
    await open();

    ui().typePoints(2, '45');
    ui().typeTotal('80');
    ui().reason.set('Error al sumar');
    fixture.detectChanges();
    ui().correct();

    expect(manualCorrection.settle).toHaveBeenCalledWith('c-2', 45, expect.any(String), null);
    const request = http.expectOne(TOTAL_URL);
    expect(request.request.body).toEqual({ grade: 80, reason: 'Error al sumar' });
    request.flush({ grade: 80, grade_revision: 2, audit_id: 'a-8', changed: true });
    await answerPending(reviewBody());
  });

  it('does not send the total when the typed one equals the current grade', async () => {
    await open();

    ui().typeTotal('72.5');
    ui().reason.set('Sin cambios');
    fixture.detectChanges();
    ui().correct();

    http.expectNone(TOTAL_URL);
    expect(manualCorrection.settle).not.toHaveBeenCalled();
  });

  it('sends a total typed on a scale of 10 as typed (8, not 80), while the grade stays on 100 for the screen', async () => {
    await open(reviewBody({ grade_scale: 10 }));

    ui().typeTotal('8');
    fixture.detectChanges();
    ui().correct();

    const request = http.expectOne(TOTAL_URL);
    expect(request.request.body).toEqual({ grade: 8 });
    request.flush({ grade: 80, grade_revision: 2, audit_id: 'a-8', changed: true });
    await answerPending(reviewBody({ grade_scale: 10 }));
  });

  it('shows the catalogue field error for the total without exposing backend text or losing typed values', async () => {
    await open();

    ui().typeTotal('80');
    ui().correct();
    http.expectOne(TOTAL_URL).flush(
      {
        type: 'about:blank',
        title: 'Validation',
        status: 422,
        detail: 'invalid',
        instance: '/x',
        request_id: 'r',
        code: 'VALIDATION_FAILED',
        errors: [
          {
            field: 'grade',
            code: 'VALIDATION_OUT_OF_RANGE',
            params: {},
            message: 'Backend text must stay hidden',
          },
        ],
      },
      { status: 422, statusText: 'Unprocessable Content' },
    );
    await answerPending(reviewBody());

    expect(text()).toContain('Un valor está fuera del rango permitido.');
    expect(text()).not.toContain('Backend text must stay hidden');
    expect(text()).toContain('No pudimos guardar los cambios');
  });

  const historyReview = (extra: Record<string, unknown> = {}): Record<string, unknown> =>
    reviewBody({
      rectifications: [
        {
          audit_id: 'a-1',
          grade_revision: 2,
          previous_grade: 50,
          new_grade: 75,
          origin: 'TOTAL_ADJUSTMENT',
          reason: 'Ajuste del docente sin motivo indicado',
          actor_id: 'user-42',
          rectified_at: '2026-10-20T12:00:00Z',
          ...extra,
        },
      ],
      manually_adjusted: true,
    });

  /** Opens the "Historial de rectificaciones" disclosure of the card. */
  const openHistory = (): void => {
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLElement>('.rectify generic-disclosure button')!
      .click();
    fixture.detectChanges();
    TestBed.tick();
  };

  it('keeps the history of grade changes in a closed disclosure, and reads it from the review without the id', async () => {
    await open(historyReview());

    expect(http.match(OLD_HISTORY_URL)).toEqual([]);
    // Closed: the authors are not asked for until the professor opens it.
    expect(
      (fixture.nativeElement as HTMLElement)
        .querySelector('.rectify generic-disclosure button')
        ?.getAttribute('aria-expanded'),
    ).toBe('false');
    http.expectNone(NAMES_URL);
    openHistory();
    http
      .expectOne(NAMES_URL)
      .flush([{ id: 'user-42', found: true, first_names: 'Prof', last_names: 'Uno' }]);
    await settled();
    fixture.detectChanges();

    expect(text()).toContain('Nota total ajustada');
    expect(text()).toContain('sin motivo indicado');
    expect(text()).toContain('Autor del cambio: Prof Uno');
    expect(text()).not.toContain('user-42');
    expect(text()).not.toContain('Ajuste del docente sin motivo indicado');
  });

  it('shows the author the back named without asking for the account', async () => {
    await open(historyReview({ actor_name: 'Ana Docente' }));

    openHistory();

    expect(text()).toContain('Autor del cambio: Ana Docente');
    http.expectNone(NAMES_URL);
  });

  it('falls back to a generic author when the account cannot be named', async () => {
    await open(historyReview());

    openHistory();
    http.expectOne(NAMES_URL).flush([{ id: 'user-42', found: false }]);
    await settled();
    fixture.detectChanges();

    expect(text()).toContain('Autor del cambio: Docente');
  });

  describe('the AI suggestion of each answer (#2428)', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    /** The kit button whose text contains `label`, clicked on its native button. */
    const click = (label: string): void => {
      const button = Array.from(host().querySelectorAll('generic-button')).find(each =>
        each.textContent?.includes(label),
      );
      expect(button, label).toBeDefined();
      button!.querySelector('button')!.click();
      fixture.detectChanges();
    };
    const hasButton = (label: string): boolean =>
      Array.from(host().querySelectorAll('generic-button')).some(each =>
        each.textContent?.includes(label),
      );

    it('reads the queue of the course the link names', async () => {
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending();

      const course = courseQueue.mock.calls[0][0];
      expect(course()).toBe('cohort-1');
    });

    it('shows the suggestion under the answer and saves «Usar» by accepting it, as the queue does', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      await open();

      expect(text()).toContain('Evaluación de la IA');
      expect(text()).toContain('Justificación de c-1');
      click('Usar la sugerencia');
      // Nothing is sent until «Guardar cambios».
      expect(manualCorrection.acceptSuggestion).not.toHaveBeenCalled();

      ui().correct();

      // `accept-suggestion` keeps the exact grade suggested and the audit of an accepted
      // suggestion (HU123); it is not a manual grade.
      expect(manualCorrection.acceptSuggestion).toHaveBeenCalledTimes(1);
      expect(manualCorrection.acceptSuggestion).toHaveBeenCalledWith('c-1', null);
      expect(manualCorrection.settle).not.toHaveBeenCalled();
      expect(queueReload).toHaveBeenCalled();
      http.match(() => true);
    });

    it('saves a suggestion changed by hand as the grade the professor typed', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      await open();

      click('Usar la sugerencia');
      ui().typePoints(1, '40');
      ui().correct();

      expect(manualCorrection.acceptSuggestion).not.toHaveBeenCalled();
      expect(manualCorrection.settle).toHaveBeenCalledWith('c-1', 40, null, null);
      http.match(() => true);
    });

    it('uses every suggestion at once, each one accepted', async () => {
      queueAnswers.set([suggested('c-1', 45), suggested('c-2', 40)]);
      await open();

      click('Usar las 2 sugerencias');
      ui().correct();

      expect(manualCorrection.acceptSuggestion).toHaveBeenCalledWith('c-1', null);
      expect(manualCorrection.acceptSuggestion).toHaveBeenCalledWith('c-2', null);
      expect(manualCorrection.settle).not.toHaveBeenCalled();
      http.match(() => true);
    });

    it('never replaces a value the professor typed when using every suggestion', async () => {
      queueAnswers.set([suggested('c-1', 45), suggested('c-2', 40)]);
      await open();

      ui().typePoints(2, '5');
      fixture.detectChanges();
      // Only one question is left to fill, so the button for all of them is gone.
      expect(hasButton('Usar las')).toBe(false);
      ui().useAllSuggestions();
      ui().correct();

      expect(manualCorrection.acceptSuggestion).toHaveBeenCalledWith('c-1', null);
      expect(manualCorrection.settle).toHaveBeenCalledWith('c-2', 5, null, null);
      expect(manualCorrection.acceptSuggestion).not.toHaveBeenCalledWith('c-2');
      http.match(() => true);
    });

    it('reads the queue again after a save that failed halfway', async () => {
      queueAnswers.set([suggested('c-1', 45), suggested('c-2', 40)]);
      manualCorrection.acceptSuggestion
        .mockReturnValueOnce(
          of({ correctionId: 'c-1', pointsObtained: 45, challengeGraded: false }),
        )
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
      await open();

      click('Usar las 2 sugerencias');
      ui().correct();

      // The first answer was graded: the queue is read again so it offers nothing for it.
      expect(queueReload).toHaveBeenCalled();
      http.match(() => true);
    });

    it('leaves out the key terms of a suggestion when the delivery does not reveal the key', async () => {
      const byTerms = suggested('c-1', 25, {
        suggestion: {
          ...suggested('c-1', 25).suggestion!,
          aiOutcome: 'NOT_APPLIED',
          reviewReason: 'PARTIAL_COVERAGE',
          correctionPath: 'NO_AI',
          matchedTerms: ['clave-encontrada'],
          missingTerms: ['clave-faltante'],
        },
      });
      queueAnswers.set([byTerms]);
      await open(reviewBody({ answers_revealed: false }));

      expect(text()).toContain('Evaluación de la IA');
      expect(text()).not.toContain('clave-encontrada');
      expect(text()).not.toContain('clave-faltante');
    });

    it('shows the key terms of a suggestion when the delivery reveals the key', async () => {
      queueAnswers.set([
        suggested('c-1', 25, {
          suggestion: {
            ...suggested('c-1', 25).suggestion!,
            aiOutcome: 'NOT_APPLIED',
            reviewReason: 'PARTIAL_COVERAGE',
            correctionPath: 'NO_AI',
            matchedTerms: ['clave-encontrada'],
            missingTerms: ['clave-faltante'],
          },
        }),
      ]);
      await open();

      expect(text()).toContain('clave-encontrada');
      expect(text()).toContain('clave-faltante');
    });

    it('shows the suggestion of an answer already graded with nothing to use, as the queue does', async () => {
      queueAnswers.set([suggested('c-1', 45, { currentScore: 36.25 })]);
      await open();

      expect(text()).toContain('Justificación de c-1');
      expect(hasButton('Usar la sugerencia')).toBe(false);
    });

    it('shows the suggestion to who can only read, with nothing to use', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      canWriteValue.set(false);
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending();

      expect(text()).toContain('Justificación de c-1');
      expect(hasButton('Usar')).toBe(false);
    });

    it('shows no suggestion block when the queue has no suggestion for the answers', async () => {
      queueAnswers.set([suggested('c-1', 45, { suggestion: null })]);
      await open();

      expect(text()).not.toContain('Evaluación de la IA');
      expect(host().querySelector('app-correction-suggestion')).toBeNull();
      expect(hasButton('Usar la justificación de la IA')).toBe(false);
    });

    describe('the key terms of the question (llm 4.109.0)', () => {
      const KEY_TERMS_URL = '/api/theoretical-challenge/corrections/c-1/key-terms';
      const editor = (): KeyTermsEditorComponent | undefined =>
        fixture.debugElement.query(By.directive(KeyTermsEditorComponent))?.componentInstance as
          KeyTermsEditorComponent | undefined;

      it('offers them under a suggestion without material, reads them only once opened', async () => {
        queueAnswers.set([withoutMaterial('c-1')]);
        await open();

        expect(hasButton('Ajustar términos clave')).toBe(true);
        http.expectNone(KEY_TERMS_URL);

        click('Ajustar términos clave');
        TestBed.tick();
        http
          .expectOne(request => request.method === 'GET' && request.url === KEY_TERMS_URL)
          .flush({ content_item_id: 7, key_terms: [], revision: 0, requested: 0 });
        await settled();
        fixture.detectChanges();

        expect(editor()?.initial()).toEqual([]);
        http.match(() => true);
      });

      it('saves them for every answer of the question and reads the queue again', async () => {
        queueAnswers.set([withoutMaterial('c-1')]);
        await open();
        click('Ajustar términos clave');
        TestBed.tick();
        http
          .expectOne(request => request.method === 'GET' && request.url === KEY_TERMS_URL)
          .flush({ content_item_id: 7, key_terms: [], revision: 0, requested: 0 });
        await settled();
        fixture.detectChanges();

        editor()?.saved.emit([{ term: 'polimorfismo', synonyms: ['polimórfico'] }]);
        const save = http.expectOne(
          request => request.method === 'PUT' && request.url === KEY_TERMS_URL,
        );
        expect(save.request.body).toEqual({
          key_terms: [{ term: 'polimorfismo', synonyms: ['polimórfico'] }],
        });
        save.flush({
          content_item_id: 7,
          key_terms: [{ term: 'polimorfismo', synonyms: ['polimórfico'] }],
          revision: 1,
          requested: 2,
        });
        await settled();
        fixture.detectChanges();

        expect(queueReload).toHaveBeenCalled();
        expect(text()).toContain('2 entregas pendientes se vuelven a corregir');
        expect(editor()).toBeUndefined();
        http.match(() => true);
      });

      describe('while a suggestion is on its way', () => {
        const onItsWay = (correctionId: string): QueueAnswer => {
          const base = suggested(correctionId, 0);
          return { ...base, suggestion: { ...base.suggestion!, status: 'REQUESTED' } };
        };
        const keyTermsButton = (): HTMLButtonElement | null =>
          host().querySelector<HTMLButtonElement>('[data-key-terms-open] button');

        it('shows the button waiting, reads the queue every 5 s and stops once it arrives', async () => {
          vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
          try {
            queueAnswers.set([onItsWay('c-1')]);
            await open();
            queueReload.mockClear();

            expect(keyTermsButton()?.disabled).toBe(true);
            expect(host().querySelector('[data-key-terms-open] ~ generic-spinner')).not.toBeNull();
            vi.advanceTimersByTime(5_000);
            expect(queueReload).toHaveBeenCalledTimes(1);

            queueAnswers.set([withoutMaterial('c-1')]);
            fixture.detectChanges();
            vi.advanceTimersByTime(20_000);

            expect(queueReload).toHaveBeenCalledTimes(1);
            expect(keyTermsButton()?.disabled).toBe(false);
          } finally {
            vi.useRealTimers();
          }
        });

        it('stops reading after 3 minutes and lets the professor adjust the terms again', async () => {
          vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
          try {
            queueAnswers.set([onItsWay('c-1')]);
            await open();
            queueReload.mockClear();

            vi.advanceTimersByTime(180_000);
            fixture.detectChanges();
            const calls = queueReload.mock.calls.length;
            vi.advanceTimersByTime(60_000);

            expect(queueReload.mock.calls.length).toBe(calls);
            expect(keyTermsButton()?.disabled).toBe(false);
            expect(host().querySelector('[data-key-terms-open] ~ generic-spinner')).toBeNull();
          } finally {
            vi.useRealTimers();
          }
        });
      });

      it('offers them whatever the suggestion, also one of the AI', async () => {
        queueAnswers.set([suggested('c-1', 45)]);
        await open();

        expect(text()).toContain('Evaluación de la IA');
        expect(hasButton('Ajustar términos clave')).toBe(true);
      });

      it('offers none for an answer that already has a grade', async () => {
        queueAnswers.set([withoutMaterial('c-1', { currentScore: 30 })]);
        await open();

        expect(text()).toContain('Evaluación de la IA');
        expect(hasButton('Ajustar términos clave')).toBe(false);
      });

      it('offers none to who can only read the course', async () => {
        queueAnswers.set([withoutMaterial('c-1')]);
        canWriteValue.set(false);
        create();
        fixture.componentRef.setInput('attemptId', 'att-1');
        fixture.componentRef.setInput('cohortId', 'cohort-1');
        fixture.detectChanges();
        await answerPending();

        expect(text()).toContain('Evaluación de la IA');
        expect(hasButton('Ajustar términos clave')).toBe(false);
      });
    });

    it('puts the AI justification in the field for the student only when asked, never in the reason', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      await open();

      const field = (): HTMLTextAreaElement | null =>
        host().querySelector<HTMLTextAreaElement>('.feedback-input textarea');
      expect(text()).toContain('Justificación para el alumno');
      expect(field()?.value).toBe('');
      expect(host().querySelector('.rectify')?.textContent).not.toContain(
        'Usar la justificación de la IA',
      );

      click('Usar la justificación de la IA');
      expect(field()?.value).toBe('Justificación de c-1');
      expect(ui().reason()).toBe('');

      click('Usar la sugerencia');
      ui().correct();

      expect(manualCorrection.acceptSuggestion).toHaveBeenCalledWith('c-1', 'Justificación de c-1');
      http.match(() => true);
    });

    it('sends the justification the professor writes with the grade', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      await open();

      ui().typeFeedback(1, 'Faltó la relación con las salidas.');
      ui().typePoints(1, '40');
      ui().correct();

      expect(manualCorrection.settle).toHaveBeenCalledWith(
        'c-1',
        40,
        null,
        'Faltó la relación con las salidas.',
      );
      http.match(() => true);
    });

    it('saves the justification of a graded question alone, with the points it already has', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      await open();

      click('Usar la justificación de la IA');
      ui().correct();

      expect(manualCorrection.settle).toHaveBeenCalledTimes(1);
      expect(manualCorrection.settle).toHaveBeenCalledWith(
        'c-1',
        36.25,
        null,
        'Justificación de c-1',
      );
      expect(manualCorrection.acceptSuggestion).not.toHaveBeenCalled();
      http.match(() => true);
    });

    it('sends the justification with points typed equal to the saved ones', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      await open();

      ui().typePoints(1, '36,25');
      ui().typeFeedback(1, 'Bien explicado.');
      ui().correct();

      expect(manualCorrection.settle).toHaveBeenCalledWith('c-1', 36.25, null, 'Bien explicado.');
      http.match(() => true);
    });

    it('sends nothing when the justification is the one already saved', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      const review = reviewBody();
      (review['questions'] as Record<string, unknown>[])[0]['teacher_feedback'] = 'Ya escrita';
      await open(review);

      ui().typeFeedback(1, ' Ya escrita ');
      ui().correct();

      expect(manualCorrection.settle).not.toHaveBeenCalled();
      http.match(() => true);
    });

    it('keeps the justification the answer already has instead of the AI one', async () => {
      queueAnswers.set([suggested('c-1', 45)]);
      const review = reviewBody();
      (review['questions'] as Record<string, unknown>[])[0]['teacher_feedback'] = 'Ya escrita';
      await open(review);

      const field = host().querySelector<HTMLTextAreaElement>('.feedback-input textarea');
      expect(field?.value).toBe('Ya escrita');
      http.match(() => true);
    });
  });

  describe('a first correction is not a rectification (#2430)', () => {
    /** The open answers of `reviewBody`, none graded yet. */
    const ungraded = (): Record<string, unknown>[] =>
      (reviewBody()['questions'] as Record<string, unknown>[]).map(question => ({
        ...question,
        outcome: 'PENDING',
        points_obtained: null,
      }));
    /** An attempt the professor has not graded yet. */
    const firstCorrection = (overrides: Record<string, unknown> = {}): Record<string, unknown> =>
      reviewBody({
        status: 'UNDER_REVIEW',
        grade: null,
        effective_grade: null,
        questions: ungraded(),
        ...overrides,
      });
    const heading = (): string =>
      (fixture.nativeElement as HTMLElement)
        .querySelector('#teacher-rectify')
        ?.textContent?.trim() ?? '';

    it('names the first correction as such, with no history of rectifications yet', async () => {
      await open(firstCorrection());

      expect(heading()).toBe('Corregir el intento');
      expect(text()).not.toContain('Historial de rectificaciones');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.rectify generic-disclosure'),
      ).toBeNull();
      expect(text()).toContain(
        'Opcional. Si cambiás un puntaje ya asentado, el cambio queda en el historial de rectificaciones.',
      );
    });

    it('names the change of a graded attempt a rectification, with its history', async () => {
      await open();

      expect(heading()).toBe('Corregir la nota');
      expect(text()).toContain('Historial de rectificaciones');
      expect(text()).toContain('Opcional. Queda en el historial de rectificaciones.');
    });

    it('names a rectification the change of an answer already graded while others still wait', async () => {
      const [graded, waiting] = ungraded();
      await open(
        firstCorrection({
          questions: [{ ...graded, outcome: 'PARTIAL', points_obtained: 36.25 }, waiting],
        }),
      );

      expect(heading()).toBe('Corregir la nota');
      expect(text()).toContain('Historial de rectificaciones');
    });

    it('shows the history of an attempt under review as soon as it has an entry', async () => {
      await open({ ...historyReview(), status: 'UNDER_REVIEW', questions: ungraded() });

      expect(heading()).toBe('Corregir el intento');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.rectify generic-disclosure'),
      ).not.toBeNull();
    });

    it('leaves out the empty section for who can only read a first correction', async () => {
      canWriteValue.set(false);
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending(firstCorrection());

      expect((fixture.nativeElement as HTMLElement).querySelector('section.rectify')).toBeNull();
    });
  });

  it('shows the readable answer key of a question that has one', async () => {
    await open(
      reviewBody({
        questions: [
          {
            position: 1,
            item_version_id: 1,
            statement: 'Elegí',
            type: 'MULTIPLE_CHOICE',
            answered: true,
            student_response: { selected_index: 0 },
            outcome: 'INCORRECT',
            points_obtained: 0,
            points_possible: 100,
            correct_answer: { correct_index: 1 },
            grading_item_version_id: 1,
            grading_payload: { options: ['Opción A', 'Opción B'] },
            grading_response: { selected_index: 0 },
            teacher_feedback: null,
            ai_assisted: false,
          },
        ],
        corrections: [],
      }),
    );

    expect(text()).toContain('Respuesta esperada / Rúbrica');
    expect(text()).toContain('Opción B');
  });

  it('sends the total to the attempt the save started on, and holds the page while it runs', async () => {
    const questions = new Subject<{
      correctionId: string;
      pointsObtained: number;
      challengeGraded: boolean;
    }>();
    manualCorrection.settle.mockReturnValueOnce(questions);
    await open();

    ui().typePoints(2, '45');
    ui().typeTotal('80');
    fixture.detectChanges();
    ui().correct();
    // Leaving while it saves would show its result over another attempt: the page does not let go.
    expect(ui().canLeave('/challenges/theoretical/teacher/attempts/att-2')).toBe(false);
    // And if the page is reused for another attempt meanwhile, the total still goes to the first one.
    fixture.componentRef.setInput('attemptId', 'att-2');
    fixture.detectChanges();
    questions.next({ correctionId: 'c-2', pointsObtained: 45, challengeGraded: false });
    questions.complete();

    const request = http.expectOne(TOTAL_URL);
    expect(request.request.body).toEqual({ grade: 80 });
    request.flush({ grade: 80, grade_revision: 2, audit_id: 'a-9', changed: true });
    http.match(() => true);
  });

  describe('O-2: an answer with an appeal the professor has not resolved', () => {
    const appeal = (correctionId: string): PendingAppeal =>
      ({ appealId: `a-${correctionId}`, correctionId }) as PendingAppeal;

    it('says so and links to the appeals of the course', async () => {
      pendingAppeals.set([appeal('c-2'), appeal('other-attempt')]);
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending();

      expect(text()).toContain('Una respuesta de este intento tiene una apelación sin resolver.');
      const link = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
        'a[href="/courses/cohort-1/grades/appeals"]',
      );
      expect(link?.textContent).toContain('Ir a Apelaciones');
    });

    it('says nothing when no answer of the attempt was appealed', async () => {
      pendingAppeals.set([appeal('other-attempt')]);
      await open();

      expect(text()).not.toContain('Apelación pendiente');
    });
  });

  describe('a professor who can only read in the course', () => {
    it('sees the delivery and its history, with nothing to type in and nothing to send', async () => {
      canWriteValue.set(false);
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending(historyReview());

      const root = fixture.nativeElement as HTMLElement;
      expect(text()).toContain('Tenés acceso de solo lectura en este curso');
      expect(text()).toContain('Una respuesta');
      expect(root.querySelector('generic-input')).toBeNull();
      expect(root.querySelector('generic-textarea')).toBeNull();
      expect(text()).not.toContain('Vista previa de la nota');
      expect(
        Array.from(root.querySelectorAll('generic-button')).some(button =>
          button.textContent?.includes('Guardar cambios'),
        ),
      ).toBe(false);
      // The history is for everyone.
      expect(root.querySelector('.rectify generic-disclosure')).not.toBeNull();
    });

    it('does not claim read-only while the course loads', async () => {
      cohortValue.set(null);
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending();

      expect(text()).not.toContain('Tenés acceso de solo lectura');
      expect(text()).not.toContain('No pudimos verificar tus permisos');
    });

    it('says the permissions could not be checked when the course fails to load', async () => {
      cohortValue.set(null);
      cohortError.set('boom');
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending();

      expect(text()).not.toContain('Tenés acceso de solo lectura');
      expect(text()).toContain('No pudimos verificar tus permisos');
    });

    it('does not wait for the course to know it can edit: until then it only reads', async () => {
      cohortValue.set(null);
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
      await answerPending();

      expect((fixture.nativeElement as HTMLElement).querySelector('generic-input')).toBeNull();
    });
  });

  describe('pending corrections bar', () => {
    const pending = (id: string): PendingCorrection => ({
      attemptId: id,
      challengeId: 'ch-1',
      challengeTitle: 'Quiz',
      contentType: 'THEORETICAL',
      studentId: 'stu-1',
      studentName: 'Ana',
      attemptNumber: 1,
      submittedAt: null,
    });
    const scope = { cohortId: 'cohort-1', challenges: [], students: new Map<string, string>() };
    const pendingQuery = {
      cohortId: 'cohort-1',
      page: 0,
      size: 20,
      sort: 'submitted_at_asc' as const,
      challengeIds: [],
      studentIds: [],
      matchAny: false,
    };
    const bar = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-pending-correction-bar nav');

    /** The bar re-reads the pending list; answer it from memory so no request leaves the test. */
    const stubPendingRead = (): void => {
      vi.spyOn(TestBed.inject(PendingCorrectionsService), 'page').mockReturnValue(
        of({ items: [pending('att-1'), pending('att-2')], total: 2 }),
      );
    };

    it('is not shown when the professor did not come from the pending list', async () => {
      await open();

      expect(bar()).toBeNull();
    });

    it('says where the attempt stands in the pending list', async () => {
      stubPendingRead();
      await open();

      TestBed.inject(PendingCorrectionQueue).start(
        scope,
        pendingQuery,
        [pending('att-1'), pending('att-2')],
        2,
      );
      fixture.detectChanges();

      expect(bar()?.textContent).toContain('Pendiente 1 de 2');
    });

    it('is not shown for an attempt that is not in the pending list', async () => {
      stubPendingRead();
      await open();

      TestBed.inject(PendingCorrectionQueue).start(
        scope,
        pendingQuery,
        [pending('att-8'), pending('att-9')],
        2,
      );
      fixture.detectChanges();

      expect(bar()).toBeNull();
    });
  });

  describe('attempt switcher', () => {
    const ATTEMPTS_URL = '/api/engine-challenge/courses/cohort-1/challenges/ch-1/attempts';
    const BASE = '/challenges/theoretical/teacher/attempts';

    /** Opens the attempt `att-1` with the course, challenge and student the tracking page passes. */
    const openWithStudent = async (): Promise<void> => {
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.componentRef.setInput('challengeId', 'ch-1');
      fixture.componentRef.setInput('studentId', 'stu-1');
      fixture.detectChanges();
      TestBed.tick();
      http.expectOne(ATTEMPTS_URL).flush([
        { attempt_id: 'att-2', student_id: 'stu-1', attempt_number: 2, status: 'COMPLETED' },
        { attempt_id: 'other', student_id: 'stu-2', attempt_number: 1, status: 'COMPLETED' },
        { attempt_id: 'att-1', student_id: 'stu-1', attempt_number: 1, status: 'COMPLETED' },
      ]);
      http
        .expectOne(NAMES_URL)
        .flush([{ id: 'stu-1', found: true, first_names: 'Ana', last_names: 'Perez' }]);
      await answerPending();
    };

    const tabs = (): HTMLAnchorElement[] =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('generic-nav-tabs a'));

    it('lists only the attempts of that student as links, first to last, marking the one on screen', async () => {
      await openWithStudent();

      expect(tabs().map(link => link.textContent?.trim())).toEqual(['Intento 1', 'Intento 2']);
      expect(tabs().map(link => link.getAttribute('aria-current'))).toEqual(['page', null]);
      // Real links: they keep the course, the challenge and the student, and open in another tab too.
      expect(tabs().map(link => link.getAttribute('href'))).toEqual([
        `${BASE}/att-1?cohortId=cohort-1&challengeId=ch-1&studentId=stu-1`,
        `${BASE}/att-2?cohortId=cohort-1&challengeId=ch-1&studentId=stu-1`,
      ]);
    });

    it('only hides the switcher when the list of attempts fails to load', async () => {
      create();
      fixture.componentRef.setInput('attemptId', 'att-1');
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.componentRef.setInput('challengeId', 'ch-1');
      fixture.componentRef.setInput('studentId', 'stu-1');
      fixture.detectChanges();
      TestBed.tick();
      http
        .expectOne(ATTEMPTS_URL)
        .flush({ message: 'down' }, { status: 500, statusText: 'Server Error' });
      http.match(NAMES_URL).forEach(req => req.flush([]));
      await answerPending();
      expect(() => fixture.detectChanges()).not.toThrow();

      expect(tabs()).toHaveLength(0);
      expect(text()).toContain('Calificaciones');
    });

    it('names the student by account when the navigation did not carry the name', async () => {
      await openWithStudent();

      expect(text()).toContain('Ana Perez');
    });

    it('goes back to the tracking it was opened from, and keeps that origin in the links', async () => {
      await openWithStudent();
      fixture.componentRef.setInput('from', 'tracking');
      fixture.detectChanges();

      const back = (fixture.nativeElement as HTMLElement).querySelector('a[href*="/tracking"]');
      expect(back?.getAttribute('href')).toBe('/challenges/ch-1/tracking?cohortId=cohort-1');
      expect(back?.textContent).toContain('Seguimiento de entregas');
      expect(back?.getAttribute('aria-label')).toBe('Volver a Seguimiento de entregas');
      expect(tabs()[1].getAttribute('href')).toContain('from=tracking');
    });
  });
});

describe('studentNameOf (the name the tracking page passes in the navigation state)', () => {
  it('reads the student name from the state', () => {
    expect(studentNameOf({ studentName: 'Ana Pérez' })).toBe('Ana Pérez');
  });

  it('reads no name when the state has none, a blank one or one that is not text', () => {
    expect(studentNameOf(null)).toBeNull();
    expect(studentNameOf({})).toBeNull();
    expect(studentNameOf({ studentName: '   ' })).toBeNull();
    expect(studentNameOf({ studentName: 7 })).toBeNull();
  });
});
