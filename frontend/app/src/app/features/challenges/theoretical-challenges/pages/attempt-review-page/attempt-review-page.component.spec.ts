import { AttemptLifeOutcomeService } from '../../../data-access/attempt-life-outcome.service';
import { AttemptLifeOutcomeState } from '../../../data-access/attempt-life-outcome.models';
import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, ReplaySubject, Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { GenericTextarea } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttemptReviewService } from '../../data-access/attempt-review.service';
import { StudentAppealService } from '../../data-access/student-appeal.service';
import { AttemptResult, StudentContent } from '../../data-access/student-attempt.models';
import { ApiError } from '../../../../../core/models/problem-details.model';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { NodeFeedbackService } from '../../../data-access/node-feedback.service';
import { TheoryQuestionAnswerComponent } from '../../ui/theory-question-answer/theory-question-answer.component';
import { AttemptReviewPageComponent, reviewErrorKey } from './attempt-review-page.component';

/** Motor's official grade: none by default, so the header keeps the grade of the attempt. */
const nodeFeedback = {
  officialScore: vi.fn<(attemptId: string) => Observable<number | null>>(() => of(null)),
};

describe('AttemptReviewPageComponent', () => {
  const ATTEMPT = '3fa85f64-5717-4562-b3fc-2c963f66afa6';
  const view: StudentContent = {
    contentId: 'c-1',
    questions: [
      {
        itemVersionId: 1,
        statement: 'Java compila a bytecode',
        type: 'TRUE_FALSE',
        points: 25,
        payload: {},
      },
      {
        itemVersionId: 2,
        statement: 'Cuanto es a + b',
        type: 'CALCULATED',
        points: 25,
        payload: { values: { a: 2, b: 3 } },
      },
      {
        itemVersionId: 3,
        statement: 'Elegi dos',
        type: 'MULTIPLE_CHOICE',
        points: 25,
        payload: { options: ['A', 'B', 'C'] },
      },
      {
        itemVersionId: 4,
        statement: 'Explica la JVM',
        type: 'OPEN_ANSWER',
        points: 25,
        payload: {},
      },
    ],
    draft: {
      savedAt: 'x',
      answers: [
        { itemVersionId: 1, response: { value: true } },
        { itemVersionId: 2, response: { value: 6 } },
        { itemVersionId: 3, response: { selectedIndexes: [0, 1] } },
        { itemVersionId: 4, response: { answer: 'Maquina virtual' } },
      ],
    },
  };
  const result = (over: Partial<AttemptResult> = {}): AttemptResult => ({
    attemptId: ATTEMPT,
    status: 'GRADED',
    submitted: true,
    correction: 'DEFERRED',
    grade: 50,
    submittedAt: null,
    items: [
      { itemVersionId: 1, pointsObtained: 25, pointsPossible: 25 },
      { itemVersionId: 2, pointsObtained: 0, pointsPossible: 25 },
      { itemVersionId: 3, pointsObtained: 12.5, pointsPossible: 25 },
      { itemVersionId: 4, pointsObtained: null, pointsPossible: 25 },
    ],
    manuallyAdjusted: false,
    ...over,
  });

  const service = { load: vi.fn() };
  const appeals = { list: vi.fn(), appeal: vi.fn() };
  const courses = { getCohortById: vi.fn() };
  let fixture: ComponentFixture<AttemptReviewPageComponent>;

  const text = (): string =>
    (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
  const questionAt = (index: number): HTMLElement =>
    (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('li.question')[index];

  const render = (): void => {
    fixture = TestBed.createComponent(AttemptReviewPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
  };

  beforeEach(() => {
    service.load.mockReset();
    appeals.list.mockReset();
    appeals.appeal.mockReset();
    courses.getCohortById.mockReset();
    courses.getCohortById.mockReturnValue(
      of({ id: 'cohort-1', courseBaseName: 'Programación IV' }),
    );
    appeals.list.mockReturnValue(of([]));
    service.load.mockImplementation((id: string) =>
      of({ view, result: result({ attemptId: id }) }),
    );
    TestBed.configureTestingModule({
      providers: [
        {
          provide: AttemptLifeOutcomeService,
          useValue: {
            resolve: (attemptId: string): Observable<AttemptLifeOutcomeState> =>
              of({
                kind: 'confirmed',
                attemptId,
                status: 'CONFIRMED_NO_LOSS',
                outcome: 'no-loss',
                lifeDelta: 0,
                reason: null,
                resultRevision: 1,
                confirmedAt: null,
              }),
          },
        },
        { provide: AttemptReviewService, useValue: service },
        { provide: StudentAppealService, useValue: appeals },
        { provide: NodeFeedbackService, useValue: nodeFeedback },
        { provide: CoursesService, useValue: courses },
        provideSpanishI18n(),
        provideRouter([]),
      ],
    });
  });

  it('withholds grade and corrections until the life outcome is confirmed, then reveals both', async () => {
    const reply = new ReplaySubject<AttemptLifeOutcomeState>();
    vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockReturnValue(reply);
    render();
    expect(text()).not.toContain('Tu nota: 50,00 / 100');
    expect((fixture.nativeElement as HTMLElement).querySelector('li.question')).toBeNull();
    reply.next({
      kind: 'confirmed',
      attemptId: ATTEMPT,
      status: 'CONFIRMED_LOSS',
      outcome: 'loss',
      lifeDelta: -1,
      reason: null,
      resultRevision: 1,
      confirmedAt: null,
    });
    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();
    expect(text()).toContain('Tu nota: 50,00 / 100');
    expect((fixture.nativeElement as HTMLElement).querySelector('li.question')).not.toBeNull();
  });

  it('keeps feedback hidden after an error and lets the student retry', () => {
    const resolve = vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve');
    resolve.mockReturnValueOnce(of({ kind: 'error', statusCode: 503, retryable: true }));
    render();
    expect((fixture.nativeElement as HTMLElement).querySelector('li.question')).toBeNull();
    fixture.componentInstance.retryLifeOutcome();
    TestBed.tick();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('li.question')).not.toBeNull();
  });

  describe('embedded in the result tabs of the attempt', () => {
    const renderEmbedded = (embedded: boolean): void => {
      fixture = TestBed.createComponent(AttemptReviewPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.componentRef.setInput('embedded', embedded);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();
    };
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('has its own back link and title when it is the page', () => {
      renderEmbedded(false);

      expect(root().querySelector('app-back-link')).not.toBeNull();
      expect(root().querySelector('generic-title')).not.toBeNull();
    });

    it('drops the back link and the title, and keeps the questions', () => {
      renderEmbedded(true);

      expect(root().querySelector('app-back-link')).toBeNull();
      expect(root().querySelector('generic-title')).toBeNull();
      expect(root().querySelectorAll('li.question').length).toBeGreaterThan(0);
    });

    it('is not a second main landmark, and the region it becomes has a name', () => {
      renderEmbedded(true);

      const region = root().querySelector('main');
      expect(region?.getAttribute('role')).toBe('region');
      expect(region?.getAttribute('aria-label')).toBeTruthy();
    });
  });

  it('shows the code a question asked about, as a code block', () => {
    service.load.mockReturnValue(
      of({
        view: {
          ...view,
          questions: [
            { ...view.questions[0], statement: '¿Qué imprime?\n\n```java\nprint(6);\n```' },
            ...view.questions.slice(1),
          ],
        },
        result: result(),
      }),
    );
    render();

    expect(questionAt(0).querySelector('generic-code-block')).not.toBeNull();
    expect(text()).not.toContain('```');
  });

  it('shows each answered question with its state and points, in text and not only in color', () => {
    render();

    expect(service.load).toHaveBeenCalledWith(ATTEMPT);
    expect(text()).toContain('Mis respuestas');
    expect(questionAt(0).textContent).toContain('Java compila a bytecode');
    expect(questionAt(0).textContent).toContain('Correcta');
    expect(questionAt(0).textContent).toContain('Verdadero');
    expect(questionAt(0).textContent).toContain('25,00 de 25,00 pts');
    expect(questionAt(1).textContent).toContain('Incorrecta');
    expect(questionAt(1).textContent).toContain('a = 2');
    // The drawn calculated answer keeps the student's number in its input, not in the text.
    expect(questionAt(1).querySelector<HTMLInputElement>('input')?.value).toBe('6');
    expect(questionAt(2).textContent).toContain('Parcialmente correcta');
    expect(questionAt(2).textContent).toContain('A');
    expect(questionAt(2).textContent).toContain('B');
    expect(questionAt(2).textContent).toContain('12,50 de 25,00 pts');
    expect(text()).toContain('Tu nota: 50,00 / 100');
    expect(text()).toContain('1 de 4 correctas');
  });

  it('heads the review with the official grade Motor kept, and keeps the decimals of each question', () => {
    service.load.mockImplementation((id: string) =>
      of({ view, result: result({ attemptId: id, grade: 50.34 }) }),
    );
    nodeFeedback.officialScore.mockReturnValueOnce(of(50));
    render();

    expect(nodeFeedback.officialScore).toHaveBeenCalledWith(ATTEMPT);
    expect(text()).toContain('Tu nota: 50,00 / 100');
    expect(text()).not.toContain('50,34');
    expect(questionAt(2).textContent).toContain('12,50 de 25,00 pts');
  });

  it("keeps the attempt's grade when Motor's one is stale after a rectification", () => {
    service.load.mockImplementation((id: string) =>
      of({ view, result: result({ attemptId: id, grade: 75 }) }),
    );
    nodeFeedback.officialScore.mockReturnValueOnce(of(50));
    render();

    expect(text()).toContain('Tu nota: 75,00 / 100');
    expect(text()).not.toContain('Tu nota: 50,00');
  });

  it('keeps the grade of the attempt when Motor has no official grade to give', () => {
    service.load.mockImplementation((id: string) =>
      of({ view, result: result({ attemptId: id, grade: 50.34 }) }),
    );
    render();

    expect(text()).toContain('Tu nota: 50,34 / 100');
  });

  it('puts the score in the header of its card, and the answer in a box of its own', () => {
    render();

    // The open answer is the one still read as text: the other types are drawn with their statement.
    const head = questionAt(3).querySelector<HTMLElement>('.question-head');
    expect(head?.querySelector('.status')?.textContent).toContain('Pendiente de corrección');
    expect(head?.querySelector('.status')?.textContent).toContain('Sin puntaje de 25,00 pts');
    expect([...(head?.children ?? [])].map(child => child.tagName)).toEqual([
      'H2',
      'APP-STATEMENT-VIEW',
      'DIV',
    ]);
    expect(questionAt(3).querySelector('.answer-box')?.textContent).toContain('Tu respuesta');
    expect(questionAt(3).querySelector('.answer-box li')).not.toBeNull();
  });

  it('marks a question a professor still has to grade as pending (HU30-CA2)', () => {
    render();

    expect(questionAt(3).getAttribute('data-outcome')).toBe('pending');
    expect(questionAt(3).textContent).toContain('Pendiente de corrección');
    expect(questionAt(3).textContent).toContain('Maquina virtual');
    expect(questionAt(3).textContent).toContain('Sin puntaje de 25,00 pts');
  });

  it('says so when a question was left blank', () => {
    service.load.mockReturnValue(of({ view: { ...view, draft: null }, result: result() }));
    render();

    expect(questionAt(0).querySelector('.answer-box')?.textContent).toContain(
      'No respondiste esta pregunta.',
    );
  });

  it('explains the state of an attempt a professor is still grading', () => {
    service.load.mockReturnValue(
      of({ view, result: result({ status: 'UNDER_REVIEW', grade: null }) }),
    );
    render();

    expect(text()).toContain('En corrección');
    expect(text()).toContain('queda reservada hasta entonces');
    expect(text()).not.toContain('Tu nota');
  });

  // #2433, review: the back does not mask the points of a challenge whose results show after its
  // close, and Motor does not confirm its lives while they are hidden. The page keeps the review
  // hidden while the professor grades it instead of trusting the state alone.
  it('keeps the questions and their points hidden while the professor grades the attempt', () => {
    service.load.mockReturnValue(
      of({ view, result: result({ status: 'UNDER_REVIEW', grade: null }) }),
    );
    render();

    expect(questionAt(0)).toBeUndefined();
    expect(text()).not.toContain('pts');
    expect(text()).not.toContain('Tu nota');
  });

  // #2433: Motor answers the life outcome PENDING on purpose until the professor grades it, which
  // can take days. The page shows the state of the attempt instead of a lives wait with a retry.
  it('does not wait for the life outcome of an attempt a professor is still grading', () => {
    const resolve = vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve');
    resolve.mockReturnValue(
      of({
        kind: 'pending',
        attemptId: ATTEMPT,
        status: 'PENDING',
        pendingReason: null,
        lifeDelta: null,
        reason: null,
        resultRevision: null,
        confirmedAt: null,
      }),
    );
    service.load.mockReturnValue(
      of({ view, result: result({ status: 'UNDER_REVIEW', grade: null }) }),
    );
    render();

    expect(resolve).not.toHaveBeenCalled();
    expect(text()).toContain('En corrección');
    expect(text()).not.toContain('Confirmando el resultado de tus vidas');
    expect(text()).not.toContain('Todavía no pudimos confirmar el resultado de tus vidas');
  });

  it('waits for the life outcome again once the professor graded the attempt', () => {
    const resolve = vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve');
    resolve.mockReturnValue(
      of({
        kind: 'pending',
        attemptId: ATTEMPT,
        status: 'PENDING',
        pendingReason: null,
        lifeDelta: null,
        reason: null,
        resultRevision: 1,
        confirmedAt: null,
      }),
    );
    render();

    expect(resolve).toHaveBeenCalledWith(ATTEMPT);
    expect(text()).toContain('Confirmando el resultado de tus vidas');
    expect(text()).not.toContain('Tu nota');
  });

  it('does not review an attempt that was not submitted', () => {
    service.load.mockReturnValue(
      of({ view, result: result({ status: 'OPEN', submitted: false, grade: null, items: [] }) }),
    );
    render();

    expect(text()).toContain('Todavía no entregaste este intento');
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('li.question').length).toBe(0);
  });

  it('shows a load error without the list', () => {
    service.load.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    render();

    expect(text()).toContain('No pudimos abrir tus respuestas');
    expect(text()).toContain('no respondió');
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('li.question').length).toBe(0);
  });

  it('offers to retry a load that failed for a reason that may pass, and reads it again', () => {
    service.load.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    render();
    const state = (fixture.nativeElement as HTMLElement).querySelector('app-error-state');
    const retry = Array.from(state?.querySelectorAll('button') ?? []).find(
      button => button.textContent?.trim() === 'Reintentar',
    );

    expect(state?.querySelector('[role="alert"]')).not.toBeNull();
    expect(retry).toBeDefined();

    retry!.click();
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();

    expect(service.load).toHaveBeenCalledTimes(2);
    expect(text()).not.toContain('No pudimos abrir tus respuestas');
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('li.question').length,
    ).toBeGreaterThan(0);
  });

  it('does not offer to retry when the attempt is forbidden or missing', () => {
    for (const status of [403, 404]) {
      service.load.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
      render();

      expect(text()).toContain('No pudimos abrir tus respuestas');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-error-state button'),
      ).toBeNull();
    }
  });

  it('explains permission and availability without asserting ownership or existence', () => {
    service.load.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
    render();
    expect(text()).toContain('No tenés permiso para consultar estas respuestas');

    service.load.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
    render();
    expect(text()).toContain('No encontramos un intento disponible para revisar');
  });

  it('explains permission and availability also when wrapped in ApiError', () => {
    const apiError403 = new ApiError(
      {
        type: 'about:blank',
        title: 'Forbidden',
        status: 403,
        detail: '',
        instance: '',
        requestId: '',
      },
      'access-denied',
    );
    service.load.mockReturnValue(throwError(() => apiError403));
    render();
    expect(text()).toContain('No tenés permiso para consultar estas respuestas');

    const apiError404 = new ApiError(
      {
        type: 'about:blank',
        title: 'Not Found',
        status: 404,
        detail: '',
        instance: '',
        requestId: '',
      },
      'not-found',
    );
    service.load.mockReturnValue(throwError(() => apiError404));
    render();
    expect(text()).toContain('No encontramos un intento disponible para revisar');
  });

  describe('reviewErrorKey', () => {
    it('maps 404 ApiError to notFound', () => {
      const err = new ApiError(
        {
          type: 'about:blank',
          title: 'Not Found',
          status: 404,
          detail: '',
          instance: '',
          requestId: '',
        },
        'not-found',
      );
      expect(reviewErrorKey(err)).toBe('theoretical.attempt.review.notFound');
    });

    it('maps 403 ApiError to forbidden', () => {
      const err = new ApiError(
        {
          type: 'about:blank',
          title: 'Forbidden',
          status: 403,
          detail: '',
          instance: '',
          requestId: '',
        },
        'access-denied',
      );
      expect(reviewErrorKey(err)).toBe('theoretical.attempt.review.forbidden');
    });

    it('maps 500 ApiError to generic', () => {
      const err = new ApiError(
        {
          type: 'about:blank',
          title: 'Server error',
          status: 500,
          detail: '',
          instance: '',
          requestId: '',
        },
        null,
      );
      expect(reviewErrorKey(err)).toBe('theoretical.attempt.review.generic');
    });
  });

  it('goes back to the attempts of the course with a real query and names that destination', () => {
    render();
    fixture.componentRef.setInput('courseId', 'c-1');
    fixture.componentRef.setInput('challengeId', 'ch 1');
    fixture.detectChanges();

    const link = (fixture.nativeElement as HTMLElement).querySelector('app-back-link a');

    expect(link?.getAttribute('href')).toBe('/courses/c-1/progress/attempts?challengeId=ch%201');
    expect(link?.textContent?.trim()).toBe('Mis intentos');
  });

  it('keeps the course attempts link without a filter when no challenge came with it', () => {
    render();
    fixture.componentRef.setInput('courseId', 'c-1');
    fixture.detectChanges();

    const link = (fixture.nativeElement as HTMLElement).querySelector('app-back-link a');

    expect(link?.getAttribute('href')).toBe('/courses/c-1/progress/attempts');
  });

  it('offers a link back to the attempt', () => {
    render();

    const back = (fixture.nativeElement as HTMLElement).querySelector('app-back-link');
    expect(back?.querySelector('a')?.getAttribute('href')).toBe(
      `/challenges/theoretical/attempts/${ATTEMPT}`,
    );
  });
});

describe('AttemptReviewPageComponent feedback and appeals (HU121, HU122)', () => {
  const ATTEMPT = 'att-appeal';
  const view: StudentContent = {
    contentId: 'c-1',
    questions: [
      { itemVersionId: 1, statement: 'Q1', type: 'TRUE_FALSE', points: 50, payload: {} },
      {
        itemVersionId: 4,
        statement: 'Explica la JVM',
        type: 'OPEN_ANSWER',
        points: 50,
        payload: {},
      },
    ],
    draft: {
      savedAt: 'x',
      answers: [
        { itemVersionId: 1, response: { value: true } },
        { itemVersionId: 4, response: { answer: 'Maquina virtual' } },
      ],
    },
  };
  const graded: AttemptResult = {
    attemptId: ATTEMPT,
    status: 'GRADED',
    submitted: true,
    correction: 'DEFERRED',
    grade: 90,
    submittedAt: null,
    items: [
      { itemVersionId: 1, pointsObtained: 50, pointsPossible: 50 },
      { itemVersionId: 4, pointsObtained: 40, pointsPossible: 50 },
    ],
    manuallyAdjusted: false,
  };
  const service = { load: vi.fn() };
  const appeals = { list: vi.fn(), appeal: vi.fn() };
  let fixture: ComponentFixture<AttemptReviewPageComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent?.replace(/\s+/g, ' ') ?? '';
  const click = (label: string): void => {
    [...host().querySelectorAll('generic-button')]
      .find(element => element.textContent?.includes(label))
      ?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
  };
  const render = (feedback: unknown = { questions: [] }, result: AttemptResult = graded): void => {
    service.load.mockImplementation((id: string) =>
      of({ view, result: { ...result, attemptId: id }, feedback }),
    );
    fixture = TestBed.createComponent(AttemptReviewPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
  };
  const sendAppeal = (reason: string): void => {
    click('Apelar esta nota');
    (
      fixture.debugElement.query(By.directive(GenericTextarea)).componentInstance as GenericTextarea
    ).value.set(reason);
    fixture.detectChanges();
    click('Enviar apelación');
  };
  const appealWith = (status: string, over: Record<string, unknown> = {}): unknown => ({
    appealId: 'ap-1',
    itemVersionId: 4,
    status,
    reason: 'Mencioné la JVM',
    previousPoints: 40,
    createdAt: 'x',
    ...over,
  });
  const failure = (status: number, code?: string, params?: Record<string, unknown>): unknown =>
    throwError(() => new HttpErrorResponse({ status, error: { code, status, params } }));

  beforeEach(() => {
    service.load.mockReset();
    appeals.list.mockReset();
    appeals.appeal.mockReset();
    appeals.list.mockReturnValue(of([]));
    TestBed.configureTestingModule({
      providers: [
        {
          provide: AttemptLifeOutcomeService,
          useValue: {
            resolve: (attemptId: string): Observable<AttemptLifeOutcomeState> =>
              of({
                kind: 'confirmed',
                attemptId,
                status: 'CONFIRMED_NO_LOSS',
                outcome: 'no-loss',
                lifeDelta: 0,
                reason: null,
                resultRevision: 1,
                confirmedAt: null,
              }),
          },
        },
        { provide: AttemptReviewService, useValue: service },
        { provide: StudentAppealService, useValue: appeals },
        { provide: NodeFeedbackService, useValue: nodeFeedback },
        provideSpanishI18n(),
        provideRouter([]),
      ],
    });
  });

  it('shows the feedback the professor wrote and that the AI helped', () => {
    render({
      questions: [{ itemVersionId: 4, teacherFeedback: 'Faltó un ejemplo', aiAssisted: true }],
    });

    expect(text()).toContain('Justificación de tu nota');
    expect(text()).toContain('Faltó un ejemplo');
    expect(text()).toContain('Corregida con ayuda de IA y confirmada por tu docente');
  });

  it('shows an annulled question as annulled without a reason, not as incorrect', () => {
    render({
      annulled: false,
      questions: [{ itemVersionId: 4, annulled: true }],
    });

    expect(text()).toContain('Anulada');
    expect(text()).not.toContain('Motivo de la anulación');
    expect(text()).not.toContain('Incorrecta');
  });

  it('says the whole attempt was annulled by the professor', () => {
    render({ annulled: true, questions: [] });

    expect(text()).toContain('Este intento fue anulado por el profesor.');
  });

  it('shows the AI help without a feedback section when the professor wrote nothing', () => {
    render({ questions: [{ itemVersionId: 4, teacherFeedback: null, aiAssisted: true }] });

    expect(text()).toContain('Corregida con ayuda de IA y confirmada por tu docente');
    expect(text()).not.toContain('Justificación de tu nota');
  });

  it('shows neither when the review could not be read for the feedback', () => {
    render(null);

    expect(text()).not.toContain('Justificación de tu nota');
    expect(text()).not.toContain('Corregida con ayuda de IA');
    expect(text()).toContain('Explica la JVM');
  });

  it('offers to appeal only the open questions already graded', () => {
    render();

    expect((text().match(/Apelar esta nota/g) ?? []).length).toBe(1);
  });

  it('does not offer to appeal while the attempt is still under review', () => {
    render(null, { ...graded, status: 'UNDER_REVIEW', grade: null });

    expect(text()).not.toContain('Apelar esta nota');
  });

  it('sends the appeal and then shows it as pending', () => {
    appeals.appeal.mockReturnValue(of(appealWith('PENDING')));
    render();

    sendAppeal('Mencioné la JVM');

    expect(appeals.appeal).toHaveBeenCalledWith(ATTEMPT, 4, 'Mencioné la JVM');
    expect(text()).toContain('Apelación enviada');
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('shows an appeal that was already made, with the answer of the teacher', () => {
    appeals.list.mockReturnValue(
      of([appealWith('MODIFIED', { newPoints: 50, teacherResponse: 'Tenías razón' })]),
    );
    render();

    expect(text()).toContain('Se modificó tu nota');
    expect(text()).toContain('Tenías razón');
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('still opens the review when the appeals could not be read, without offering to appeal', () => {
    appeals.list.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    render();

    expect(text()).toContain('Explica la JVM');
    expect(text()).toContain('No pudimos cargar tus apelaciones');
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('offers the appeal again when reading the appeals works the second time', () => {
    appeals.list.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    render();

    click('Reintentar');

    expect(appeals.list).toHaveBeenCalledTimes(2);
    expect(text()).not.toContain('No pudimos cargar tus apelaciones');
    expect(text()).toContain('Apelar esta nota');
  });

  it('keeps each question busy on its own while several appeals are on their way', () => {
    const first = new Subject<unknown>();
    const second = new Subject<unknown>();
    appeals.appeal.mockReturnValueOnce(first).mockReturnValueOnce(second);
    render();
    const page = fixture.componentInstance;
    const open = page.review()?.questions[1];
    if (!open) {
      throw new Error('the open question is missing');
    }

    page.appeal(open, 'uno');
    page.appeal({ ...open, itemVersionId: 5 }, 'dos');
    expect([...page.appealing()]).toEqual([4, 5]);

    first.next(appealWith('PENDING'));
    first.complete();
    expect([...page.appealing()]).toEqual([5]);
  });

  it('says the deadline passed, with its date, and stops offering the appeal', () => {
    appeals.appeal.mockReturnValue(
      failure(422, 'THEORY_APPEAL_DEADLINE_PASSED', { deadline: '2026-10-01T12:00:00Z' }),
    );
    render();

    sendAppeal('Mencioné la JVM');

    expect(text()).toMatch(/El plazo para apelar venció el \d{2}\/\d{2}\/2026/);
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('writes a deadline without a time as that same calendar day, in any time zone', () => {
    appeals.appeal.mockReturnValue(
      failure(422, 'THEORY_APPEAL_DEADLINE_PASSED', { deadline: '2026-10-30' }),
    );
    render();

    sendAppeal('Mencioné la JVM');

    expect(text()).toContain('El plazo para apelar venció el 30/10/2026.');
  });

  it('says once for the whole page that appeals are closed, not only on the question that failed', () => {
    const second = {
      itemVersionId: 5,
      statement: 'Explica el GC',
      type: 'OPEN_ANSWER' as const,
      points: 50,
      payload: {},
    };
    const twoOpen: StudentContent = {
      ...view,
      questions: [...view.questions, second],
      draft: {
        savedAt: 'x',
        answers: [...(view.draft?.answers ?? []), { itemVersionId: 5, response: { answer: 'x' } }],
      },
    };
    const twoGraded: AttemptResult = {
      ...graded,
      items: [...graded.items, { itemVersionId: 5, pointsObtained: 30, pointsPossible: 50 }],
    };
    appeals.appeal.mockReturnValue(failure(422, 'THEORY_APPEAL_DEADLINE_PASSED'));
    service.load.mockReturnValue(of({ view: twoOpen, result: twoGraded, feedback: null }));
    fixture = TestBed.createComponent(AttemptReviewPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();

    sendAppeal('Mencioné la JVM');

    expect((text().match(/El plazo para apelar venció/g) ?? []).length).toBe(1);
    expect(text()).toContain('Ya no se puede apelar');
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('does not read the appeals of an attempt that cannot be appealed', () => {
    render(null, { ...graded, status: 'UNDER_REVIEW', grade: null });

    expect(appeals.list).not.toHaveBeenCalled();
    expect(text()).not.toContain('No pudimos cargar tus apelaciones');
  });

  it('does not read the appeals when no open question was graded', () => {
    render(null, {
      ...graded,
      items: [
        { itemVersionId: 1, pointsObtained: 50, pointsPossible: 50 },
        { itemVersionId: 4, pointsObtained: null, pointsPossible: 50 },
      ],
    });

    expect(appeals.list).not.toHaveBeenCalled();
  });

  it('says the deadline passed without a date when the back sent none', () => {
    appeals.appeal.mockReturnValue(failure(422, 'THEORY_APPEAL_DEADLINE_PASSED'));
    render();

    sendAppeal('Mencioné la JVM');

    expect(text()).toContain('El plazo para apelar venció.');
  });

  it('reloads the appeals when the question was already appealed', () => {
    appeals.appeal.mockReturnValue(failure(409, 'THEORY_APPEAL_ALREADY_EXISTS'));
    render();
    appeals.list.mockClear();
    appeals.list.mockReturnValue(of([appealWith('PENDING')]));

    sendAppeal('Mencioné la JVM');

    expect(appeals.list).toHaveBeenCalledWith(ATTEMPT);
    expect(text()).toContain('Apelación enviada');
  });

  it('keeps the appeal just sent when the list that was on its way comes back without it', () => {
    const list = new Subject<unknown[]>();
    appeals.list.mockReturnValue(list);
    appeals.appeal.mockReturnValue(of(appealWith('PENDING')));
    render();

    sendAppeal('Mencioné la JVM');
    list.next([]);
    fixture.detectChanges();

    expect(text()).toContain('Apelación enviada');
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('keeps the appeals it knew when reading them again fails', () => {
    const list = new Subject<unknown[]>();
    appeals.list.mockReturnValue(list);
    appeals.appeal.mockReturnValue(of(appealWith('PENDING')));
    render();

    sendAppeal('Mencioné la JVM');
    list.error(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();

    expect(text()).toContain('Apelación enviada');
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('ignores the appeals of the previous attempt when the attempt changes', () => {
    const stale = new Subject<unknown[]>();
    appeals.list.mockReturnValueOnce(stale);
    render();

    fixture.componentRef.setInput('attemptId', 'att-other');
    fixture.detectChanges();
    TestBed.tick();
    stale.next([appealWith('PENDING')]);
    fixture.detectChanges();

    expect(appeals.list).toHaveBeenCalledWith('att-other');
    expect(text()).toContain('Apelar esta nota');
    expect(text()).not.toContain('Apelación enviada');
  });

  it('keeps offering the appeal after a failure that is not final', () => {
    appeals.appeal.mockReturnValue(failure(500));
    render();

    sendAppeal('Mencioné la JVM');

    expect(text()).toContain('No pudimos enviar la apelación');
    expect(text()).toContain('Enviar apelación');
  });

  describe('breadcrumb hierarchy', () => {
    it('binds course hierarchy with my-attempts crumb when courseId is provided', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      service.load.mockReturnValue(of({ view, result: graded, feedback: { questions: [] } }));
      TestBed.overrideProvider(CoursesService, {
        useValue: {
          getCohortById: () => of({ id: 'cohort-1', courseBaseName: 'Programación IV' }),
        },
      });
      fixture = TestBed.createComponent(AttemptReviewPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.componentRef.setInput('courseId', 'cohort-1');
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(bound).toBeDefined();
      const crumbs = bound?.();
      expect(crumbs).toEqual([
        { label: 'Mis cursos', path: '/courses' },
        { label: 'Programación IV', path: '/courses/cohort-1/general' },
        { label: 'Mis intentos', path: '/courses/cohort-1/progress/attempts' },
      ]);
      expect(JSON.stringify(crumbs)).not.toContain('/challenges');
    });

    it('binds standalone attempts crumb without catalog reference when no courseId is provided', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      render();

      expect(bound).toBeDefined();
      const crumbs = bound?.();
      expect(crumbs).toEqual([{ label: 'Mis intentos', path: '/attempts' }]);
      expect(JSON.stringify(crumbs)).not.toContain('/challenges');
    });
  });
});

describe('AttemptReviewPageComponent key view and hidden correction (S3)', () => {
  const ATTEMPT = 'att-key';
  const view: StudentContent = {
    contentId: 'c-1',
    questions: [
      {
        itemVersionId: 1,
        statement: 'Java compila a bytecode',
        type: 'TRUE_FALSE',
        points: 50,
        payload: {},
      },
      {
        itemVersionId: 3,
        statement: 'Elegi dos',
        type: 'MULTIPLE_CHOICE',
        points: 50,
        payload: { options: ['A', 'B', 'C'], multipleAnswers: true },
      },
    ],
    draft: {
      savedAt: 'x',
      answers: [
        { itemVersionId: 1, response: { value: true } },
        { itemVersionId: 3, response: { selectedIndexes: [0, 1] } },
      ],
    },
  };
  const graded: AttemptResult = {
    attemptId: ATTEMPT,
    status: 'GRADED',
    submitted: true,
    correction: 'DEFERRED',
    grade: 50,
    submittedAt: null,
    items: [
      { itemVersionId: 1, pointsObtained: 50, pointsPossible: 50 },
      { itemVersionId: 3, pointsObtained: 0, pointsPossible: 50 },
    ],
    manuallyAdjusted: false,
  };
  const keys = {
    answersRevealed: true,
    questions: [
      { itemVersionId: 1, correctAnswer: { correctValue: true } },
      { itemVersionId: 3, correctAnswer: { correctIndexes: [1, 2] } },
    ],
  };
  const service = { load: vi.fn() };
  const appeals = { list: vi.fn(), appeal: vi.fn() };
  let fixture: ComponentFixture<AttemptReviewPageComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent?.replace(/\s+/g, ' ') ?? '';
  const questionAt = (index: number): HTMLElement =>
    host().querySelectorAll<HTMLElement>('li.question')[index];
  const render = (feedback: unknown): void => {
    service.load.mockImplementation((id: string) =>
      of({ view, result: { ...graded, attemptId: id }, feedback }),
    );
    fixture = TestBed.createComponent(AttemptReviewPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
  };

  beforeEach(() => {
    service.load.mockReset();
    appeals.list.mockReset();
    appeals.appeal.mockReset();
    appeals.list.mockReturnValue(of([]));
    TestBed.configureTestingModule({
      providers: [
        {
          provide: AttemptLifeOutcomeService,
          useValue: {
            resolve: (attemptId: string): Observable<AttemptLifeOutcomeState> =>
              of({
                kind: 'confirmed',
                attemptId,
                status: 'CONFIRMED_NO_LOSS',
                outcome: 'no-loss',
                lifeDelta: 0,
                reason: null,
                resultRevision: 1,
                confirmedAt: null,
              }),
          },
        },
        { provide: AttemptReviewService, useValue: service },
        { provide: StudentAppealService, useValue: appeals },
        { provide: NodeFeedbackService, useValue: nodeFeedback },
        provideSpanishI18n(),
        provideRouter([]),
      ],
    });
  });

  it('shows a choice question whole, with its key marked, when the answers are revealed', () => {
    render(keys);

    const answers = fixture.debugElement.queryAll(By.directive(TheoryQuestionAnswerComponent));
    expect(answers.length).toBe(2);
    expect(questionAt(0).querySelector('app-theory-question-answer')).not.toBeNull();
    expect(questionAt(0).querySelector('ul.answer')).toBeNull();
    // The answer component draws the statement in its own header, so the review drops its copy.
    expect(questionAt(0).querySelector('.question-head .statement')).toBeNull();
  });

  it('draws the answer of each question without its key while the answers are not revealed', () => {
    render({ answersRevealed: false, questions: [] });

    expect(fixture.debugElement.queryAll(By.directive(TheoryQuestionAnswerComponent)).length).toBe(
      2,
    );
    expect(host().querySelectorAll('.tpi-choice.correct, .tpi-choice.incorrect').length).toBe(0);
    expect(text()).toContain('Por ahora no se muestra la respuesta correcta.');
  });

  it('drops the "no key" note once the review reveals the right answers (QA H-08)', () => {
    render(keys);

    expect(text()).not.toContain('Por ahora no se muestra la respuesta correcta.');
  });

  it('hides the questions and says so when the challenge only shows the grade', () => {
    render({ ...keys, correctionVisible: false, correctionRelease: 'NEVER' });

    expect(host().querySelector('ol.questions')).toBeNull();
    expect(text()).not.toContain('Java compila a bytecode');
    expect(text()).toContain('Este desafío solo muestra la nota.');
    expect(text()).not.toContain('Por ahora no se muestra la respuesta correcta.');
  });

  it('lists the questions as before when the backend does not send the field', () => {
    render({ answersRevealed: false, questions: [] });

    expect(host().querySelector('ol.questions')).not.toBeNull();
    expect(text()).not.toContain('Este desafío solo muestra la nota.');
  });

  describe('an attempt that did not pass (correction withheld)', () => {
    const withheld = {
      answersRevealed: false,
      correctionVisible: false,
      submittedAnswersVisible: true,
      correctionRelease: 'ON_PASS',
      questions: [{ itemVersionId: 1 }, { itemVersionId: 3 }],
    };
    const renderWithheld = (feedback: object = withheld): void => {
      service.load.mockImplementation((id: string) =>
        of({ view, result: { ...graded, attemptId: id, items: [] }, feedback }),
      );
      fixture = TestBed.createComponent(AttemptReviewPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();
    };

    it('shows every choice question whole with only the submitted pick and no key', () => {
      renderWithheld();

      const answers = fixture.debugElement
        .queryAll(By.directive(TheoryQuestionAnswerComponent))
        .map(each => each.componentInstance as TheoryQuestionAnswerComponent);
      expect(answers.length).toBe(2);
      expect(answers.map(each => each.reveal())).toEqual([undefined, undefined]);
      expect(answers.map(each => each.response())).toEqual([
        { value: true },
        { selectedIndexes: [0, 1] },
      ]);
      // Every option stays, only the picks are checked, and none is marked right or wrong.
      const checkboxes = questionAt(1).querySelectorAll<HTMLInputElement>('input[type="checkbox"]');
      expect(checkboxes.length).toBe(3);
      expect([...checkboxes].map(box => box.checked)).toEqual([true, true, false]);
      const radios = questionAt(0).querySelectorAll<HTMLInputElement>('input[type="radio"]');
      expect([...radios].filter(radio => radio.checked).length).toBe(1);
      expect(host().querySelector('.correct, .incorrect')).toBeNull();
      expect(text()).not.toMatch(/✓|✗/);
    });

    it('shows the grade and says the correction is withheld, without outcomes or points', () => {
      renderWithheld();

      expect(text()).toContain('Tu nota: 50,00 / 100');
      expect(text()).toContain('La corrección solo se muestra en los intentos aprobados.');
      expect(text()).not.toContain('correctas');
      expect(text()).not.toContain('Pendiente');
      expect(host().querySelector('.question .status')).toBeNull();
      expect(host().querySelector('li.question[data-outcome]')).toBeNull();
    });

    it('reads the review again once Motor confirms, and shows the key when it now travels', () => {
      service.load
        .mockReturnValueOnce(
          of({ view, result: { ...graded, attemptId: ATTEMPT, items: [] }, feedback: withheld }),
        )
        .mockReturnValue(of({ view, result: { ...graded, attemptId: ATTEMPT }, feedback: keys }));
      fixture = TestBed.createComponent(AttemptReviewPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(service.load).toHaveBeenCalledTimes(2);
      const answers = fixture.debugElement
        .queryAll(By.directive(TheoryQuestionAnswerComponent))
        .map(each => each.componentInstance as TheoryQuestionAnswerComponent);
      expect(answers[0].reveal()).toEqual({ correctValue: true });
      expect(host().querySelector('.question .status')).not.toBeNull();
    });

    it('says the correction waits for the close when the challenge releases it then', () => {
      renderWithheld({ ...withheld, correctionRelease: 'AFTER_NODE_CLOSE' });

      expect(text()).toContain('La corrección se muestra cuando cierre el desafío.');
      expect(text()).not.toContain('intentos aprobados');
    });

    it('stays neutral when the back does not say which mode withholds the correction', () => {
      renderWithheld({ ...withheld, correctionRelease: null });

      expect(text()).toContain('La corrección todavía no está disponible.');
      expect(text()).not.toContain('intentos aprobados');
    });

    it('shows only the grade on a NEVER challenge, and not when the review could not be read', () => {
      renderWithheld({ ...withheld, submittedAnswersVisible: false, correctionRelease: 'NEVER' });
      expect(text()).toContain('Este desafío solo muestra la nota.');
      expect(host().querySelector('ol.questions')).toBeNull();

      renderWithheld(null as unknown as object);
      expect(host().querySelector('ol.questions')).toBeNull();
      expect(text()).toContain('Por ahora no podemos mostrar tus respuestas.');
    });

    it('reads a withheld review only once again, not in a loop', () => {
      renderWithheld();
      TestBed.tick();

      expect(service.load).toHaveBeenCalledTimes(2);
    });
  });
});

describe('AttemptReviewPageComponent answer view for every answerable type', () => {
  const ATTEMPT = 'att-answer-view';
  const view: StudentContent = {
    contentId: 'c-1',
    questions: [
      {
        itemVersionId: 1,
        statement: 'Elegi una',
        type: 'MULTIPLE_CHOICE',
        points: 10,
        payload: { options: ['A', 'B'] },
      },
      {
        itemVersionId: 2,
        statement: 'Verdadero o falso',
        type: 'TRUE_FALSE',
        points: 10,
        payload: {},
      },
      { itemVersionId: 3, statement: 'Texto corto', type: 'SHORT_ANSWER', points: 10, payload: {} },
      { itemVersionId: 4, statement: 'Numero', type: 'NUMERIC', points: 10, payload: {} },
      {
        itemVersionId: 5,
        statement: 'Ordena',
        type: 'ORDERING',
        points: 10,
        payload: { items: ['x', 'y'] },
      },
      {
        itemVersionId: 6,
        statement: 'Pares',
        type: 'MATCHING',
        points: 10,
        payload: { left: ['a', 'b'], right: ['1', '2'] },
      },
      {
        itemVersionId: 7,
        statement: 'Huecos',
        type: 'MISSING_WORD',
        points: 10,
        payload: {
          text: 'Hola ___ y ___',
          gaps: [{ options: ['x', 'y'] }, { options: ['z', 'w'] }],
        },
      },
      {
        itemVersionId: 8,
        statement: 'Cloze',
        type: 'CLOZE',
        points: 10,
        payload: {
          text: 'Uno ___ dos ___',
          blanks: [
            { type: 'NUMERIC', payload: {} },
            { type: 'SHORT_ANSWER', payload: {} },
          ],
        },
      },
      {
        itemVersionId: 9,
        statement: 'Calculo',
        type: 'CALCULATED_MULTIPLE_CHOICE',
        points: 10,
        payload: { values: { b: 7 }, options: [9, 12.5, 14, 16] },
      },
      { itemVersionId: 10, statement: 'Abierta', type: 'OPEN_ANSWER', points: 10, payload: {} },
    ],
    draft: {
      savedAt: 'x',
      answers: [
        { itemVersionId: 1, response: { selectedIndex: 0 } },
        { itemVersionId: 2, response: { value: false } },
        { itemVersionId: 3, response: { answer: 'bytecode' } },
        { itemVersionId: 4, response: { value: 0 } },
        { itemVersionId: 5, response: { order: ['y', 'x'] } },
        { itemVersionId: 6, response: { pairs: [{ left: 'a', right: '1' }] } },
        { itemVersionId: 7, response: { selectedIndexes: [1] } },
        { itemVersionId: 8, response: { blanks: [{ index: 0, response: { value: 0 } }] } },
        { itemVersionId: 9, response: { selectedIndex: 2 } },
        { itemVersionId: 10, response: { answer: 'texto' } },
      ],
    },
  };
  const result: AttemptResult = {
    attemptId: ATTEMPT,
    status: 'GRADED',
    submitted: true,
    correction: 'DEFERRED',
    grade: 0,
    submittedAt: null,
    items: [],
    manuallyAdjusted: false,
  };
  const service = { load: vi.fn() };
  const appeals = { list: vi.fn(), appeal: vi.fn() };
  let fixture: ComponentFixture<AttemptReviewPageComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const questionAt = (index: number): HTMLElement =>
    host().querySelectorAll<HTMLElement>('li.question')[index];
  const drawn = (): TheoryQuestionAnswerComponent[] =>
    fixture.debugElement
      .queryAll(By.directive(TheoryQuestionAnswerComponent))
      .map(debug => debug.componentInstance as TheoryQuestionAnswerComponent);

  /** What `/review` gives with the correction shown and the key not revealed yet. */
  const unrevealed = { answersRevealed: false, questions: [] };
  /** The result with the points of every question: the correction is known without `/review`. */
  const corrected: AttemptResult = {
    ...result,
    items: view.questions.map(question => ({
      itemVersionId: question.itemVersionId,
      pointsObtained: 0,
      pointsPossible: question.points,
    })),
  };

  /** Renders the review of the attempt; `feedback` is what `/review` gave, null when it failed. */
  const render = (
    feedback: unknown,
    answers: StudentContent = view,
    graded: AttemptResult = result,
  ): void => {
    service.load.mockReturnValue(of({ view: answers, result: graded, feedback }));
    fixture = TestBed.createComponent(AttemptReviewPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
  };

  beforeEach(() => {
    service.load.mockReset();
    appeals.list.mockReset();
    appeals.appeal.mockReset();
    appeals.list.mockReturnValue(of([]));
    TestBed.configureTestingModule({
      providers: [
        {
          provide: AttemptLifeOutcomeService,
          useValue: {
            resolve: (attemptId: string): Observable<AttemptLifeOutcomeState> =>
              of({
                kind: 'confirmed',
                attemptId,
                status: 'CONFIRMED_NO_LOSS',
                outcome: 'no-loss',
                lifeDelta: 0,
                reason: null,
                resultRevision: 1,
                confirmedAt: null,
              }),
          },
        },
        { provide: AttemptReviewService, useValue: service },
        { provide: StudentAppealService, useValue: appeals },
        provideSpanishI18n(),
        provideRouter([]),
      ],
    });
  });

  it('draws the student answer of every answerable type, and keeps an open answer as text', () => {
    render(unrevealed);

    expect(drawn().length).toBe(9);
    for (let index = 0; index < 9; index++) {
      expect(questionAt(index).querySelector('app-theory-question-answer')).not.toBeNull();
    }
    expect(questionAt(9).querySelector('app-theory-question-answer')).toBeNull();
    expect(questionAt(9).querySelector('ul.answer')?.textContent).toContain('texto');
  });

  it('marks no key while the review does not reveal it', () => {
    render({ answersRevealed: false, questions: [] });

    expect(drawn().every(answer => answer.reveal() === undefined)).toBe(true);
    expect(host().querySelectorAll('.tpi-choice.correct, .tpi-choice.incorrect').length).toBe(0);
  });

  it('shows the answers without a key and without an error when /review failed', () => {
    // The result carries the points, so the correction is known to be shown even without /review.
    render(null, view, corrected);

    expect(drawn().every(answer => answer.reveal() === undefined)).toBe(true);
    expect(host().querySelector('app-error-state')).toBeNull();
    expect(questionAt(0).querySelector('.tpi-choice')).not.toBeNull();
  });

  it('marks the key of the choice types once revealed, and gives the calculated one its draw', () => {
    render({
      answersRevealed: true,
      questions: [
        { itemVersionId: 1, correctAnswer: { correctIndex: 1 } },
        { itemVersionId: 2, correctAnswer: { correctValue: false } },
        { itemVersionId: 3, correctAnswer: { answers: ['bytecode'] } },
        { itemVersionId: 9, correctAnswer: { expectedValue: 14 } },
      ],
    });

    const answers = drawn();
    expect(answers[0].reveal()).toEqual({ correctIndex: 1 });
    expect(answers[1].reveal()).toEqual({ correctValue: false });
    expect(answers[2].reveal()).toBeUndefined();
    expect(answers[8].reveal()).toEqual({ expectedValue: 14, options: [9, 12.5, 14, 16] });
    expect(host().querySelectorAll('.tpi-choice.correct').length).toBeGreaterThanOrEqual(2);
  });

  it('keeps false and zero as the answers they are, not as unanswered', () => {
    render(unrevealed);

    expect(questionAt(1).textContent).not.toContain('Sin responder');
    expect(drawn()[1].response()).toEqual({ value: false });
    expect(questionAt(3).textContent).not.toContain('Sin responder');
    expect(questionAt(3).querySelector<HTMLInputElement>('input')?.value).toBe('0');
  });

  it('says "Sin responder" for an unanswered ordering, without its initial order', () => {
    const left = {
      ...view,
      draft: {
        savedAt: 'x',
        answers: view.draft?.answers.filter(a => a.itemVersionId !== 5) ?? [],
      },
    };
    render(unrevealed, left);

    expect(questionAt(4).textContent).toContain('No respondiste esta pregunta.');
    expect(questionAt(4).querySelector('ol.ordering-list')).toBeNull();
    expect(questionAt(4).querySelector('app-theory-question-answer')).toBeNull();
  });

  it('draws a partial cloze with the blank answered and the other one empty', () => {
    render(unrevealed);

    const inputs = questionAt(7).querySelectorAll<HTMLInputElement>('input');
    expect(inputs[0].value).toBe('0');
    expect(inputs[1].value).toBe('');
    expect(questionAt(7).textContent).not.toContain('Sin responder');
  });

  it('keeps an unanswered choice with its key marked under "Sin responder"', () => {
    const left = {
      ...view,
      draft: {
        savedAt: 'x',
        answers: view.draft?.answers.filter(a => a.itemVersionId !== 1) ?? [],
      },
    };
    render(
      {
        answersRevealed: true,
        questions: [{ itemVersionId: 1, correctAnswer: { correctIndex: 1 } }],
      },
      left,
    );

    expect(questionAt(0).textContent).toContain('No respondiste esta pregunta.');
    expect(drawn()[0].reveal()).toEqual({ correctIndex: 1 });
  });

  it('draws every answer neutral while the correction is withheld, a missing choice included', () => {
    const left = {
      ...view,
      draft: {
        savedAt: 'x',
        answers:
          view.draft?.answers.filter(a => a.itemVersionId !== 1 && a.itemVersionId !== 5) ?? [],
      },
    };
    render(
      {
        correctionVisible: false,
        submittedAnswersVisible: true,
        correctionRelease: 'ON_PASS',
        answersRevealed: true,
        questions: [{ itemVersionId: 1, correctAnswer: { correctIndex: 1 } }],
      },
      left,
    );

    // The unanswered choice keeps its options under "Sin responder", without the withheld key.
    expect(questionAt(0).textContent).toContain('No respondiste esta pregunta.');
    expect(questionAt(0).querySelector('app-theory-question-answer')).not.toBeNull();
    // An unanswered ordering is never drawn with its starting order.
    expect(questionAt(4).querySelector('app-theory-question-answer')).toBeNull();
    expect(questionAt(3).querySelector<HTMLInputElement>('input')?.value).toBe('0');
    expect(drawn().every(answer => answer.reveal() === undefined)).toBe(true);
    expect(host().querySelectorAll('.tpi-choice.correct, .tpi-choice.incorrect').length).toBe(0);
    expect(host().querySelector('.status')).toBeNull();
  });

  it('does not duplicate calculated variables when drawn, and keeps them when unanswered', () => {
    const withUnansweredCalc: StudentContent = {
      ...view,
      questions: [
        ...view.questions,
        {
          itemVersionId: 11,
          statement: 'Calculada sin responder',
          type: 'CALCULATED',
          points: 10,
          payload: { values: { k: 3 } },
        },
      ],
    };
    render(unrevealed, withUnansweredCalc);

    // Drawn CALCULATED_MULTIPLE_CHOICE shows variables only inside app-theory-question-answer.
    expect(questionAt(8).querySelector('ul.variables')).toBeNull();
    expect(questionAt(8).querySelector('.calculated-values')?.textContent).toContain('b = 7');
    // Unanswered CALCULATED is not drawn, so the card still renders its variables.
    expect(questionAt(10).querySelector('app-theory-question-answer')).toBeNull();
    expect(questionAt(10).querySelector('ul.variables')?.textContent).toContain('k = 3');
  });
});
