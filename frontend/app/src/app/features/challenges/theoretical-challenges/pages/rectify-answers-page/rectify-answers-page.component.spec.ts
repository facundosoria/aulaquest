import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  ParamMap,
  provideRouter,
  Router,
} from '@angular/router';
import { BehaviorSubject, of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericSelect } from '@2026-p4-fe/ui';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../../core/auth/auth.service';
import { providePermissionsFromAuthRole } from '../../testing-permissions';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { CohortGradesService } from '../../../../courses/data-access/cohort-grades.service';
import { AppealQueueService } from '../../data-access/appeal-queue.service';
import { PendingAppeal } from '../../data-access/appeal.models';
import {
  CorrectionHistoryEntry,
  SettledCorrection,
} from '../../data-access/manual-correction.models';
import {
  BulkRectifyResponse,
  CorrectionSuggestion,
  SettledCorrectionAnswer,
  SettledVersion,
} from '../../data-access/settled-corrections.models';
import {
  BulkRectifyPartialFailure,
  SettledCorrectionsService,
} from '../../data-access/settled-corrections.service';
import { RectifyAnswersPageComponent } from './rectify-answers-page.component';

const answer = (overrides: Partial<SettledCorrectionAnswer> = {}): SettledCorrectionAnswer => ({
  correctionId: 'random-z',
  contentId: 'content-1',
  questionId: 7,
  questionType: 'OPEN_ANSWER',
  statement: 'Explique herencia',
  instructions: 'Hasta diez líneas',
  rubric: 'Menciona reutilización',
  points: 25,
  gradeScale: 100,
  answer: 'Se reutiliza comportamiento',
  currentScore: 20,
  gradedBy: 'AI',
  suggestion: null,
  ...overrides,
});

const appeal = (overrides: Partial<PendingAppeal> = {}): PendingAppeal => ({
  appealId: 'ap-1',
  correctionId: 'corr-1',
  contentId: 'content-1',
  statement: 'Explique la herencia',
  instructions: null,
  answer: 'Reutiliza comportamiento',
  points: 25,
  previousPoints: 10,
  gradeScale: 100,
  reason: 'Mencioné la reutilización',
  createdAt: '2026-10-24T12:00:00Z',
  ...overrides,
});

const suggestion = (suggestedPoints: number | null): CorrectionSuggestion => ({
  status: 'SUGGESTED',
  correct: true,
  suggestedPoints,
  reviewReason: 'FULL_COVERAGE',
  source: 'LLM_SERVICE',
  suspectAnswer: false,
  coverage: 1,
  matchedTerms: [],
  missingTerms: [],
  needsReview: true,
  correctionPath: 'AI',
  aiOutcome: 'APPLIED',
  score: 0.75,
  justification: 'Cumple la rúbrica',
});

/** The selectors in order: the challenge picker, then the filter row (four for the settled answers and the status one). */
const FILTER_LABELS = [
  'Desafío teórico',
  'Versión',
  'Pregunta',
  'Resultado',
  'Quién puso la nota',
  'Estado',
];
describe('RectifyAnswersPageComponent', () => {
  const routeParams = new Subject<ParamMap>();
  const queryParams = new BehaviorSubject(convertToParamMap({ cohortId: 'cohort-1' }));
  const value = signal<SettledCorrectionAnswer[] | undefined>([]);
  const loading = signal(false);
  const error = signal<unknown>(undefined);
  const historyValue = signal<CorrectionHistoryEntry[]>([]);
  const historyLoading = signal(false);
  const historyError = signal<unknown>(undefined);
  const versionsValue = signal<SettledVersion[] | undefined>([
    { contentId: 'content-1', versionNumber: 2, attempts: 3 },
    { contentId: 'old-content', versionNumber: 1, attempts: 1 },
  ]);
  const contentLoading = signal(false);
  const contentError = signal<unknown>(undefined);
  const contentReload = vi.fn();
  const versionsResource = {
    value: versionsValue,
    isLoading: contentLoading,
    error: contentError,
    reload: contentReload,
  };
  const challengeList = [
    {
      challengeId: 'challenge-1',
      title: 'Parcial de herencia',
      sectionId: 's1',
      sectionName: 'Unidad 1',
      mandatory: true,
      approvalThreshold: null,
      contentType: 'THEORETICAL',
    },
    {
      challengeId: 'challenge-2',
      title: 'Parcial de tipos',
      sectionId: 's1',
      sectionName: 'Unidad 1',
      mandatory: false,
      approvalThreshold: null,
      contentType: 'THEORETICAL',
    },
  ];
  const gradebook = { theoreticalChallenges: vi.fn((_cohortId: string) => of(challengeList)) };
  const reload = vi.fn();
  const historyReload = vi.fn();
  const service = {
    resource: vi.fn((_id: () => string | undefined) => ({
      value,
      isLoading: loading,
      error,
      reload,
    })),
    history: vi.fn(() => ({
      value: historyValue,
      isLoading: historyLoading,
      error: historyError,
      reload: historyReload,
    })),
    versions: vi.fn(
      (_challengeId: () => string | undefined, _cohortId: () => string | undefined) =>
        versionsResource,
    ),
    settle: vi.fn(),
    bulkRectify: vi.fn(),
  };
  beforeEach(() => {
    vi.clearAllMocks();
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1' }));
    versionsValue.set([
      { contentId: 'content-1', versionNumber: 2, attempts: 3 },
      { contentId: 'old-content', versionNumber: 1, attempts: 1 },
    ]);
    contentLoading.set(false);
    contentError.set(undefined);
    gradebook.theoreticalChallenges.mockImplementation(() => of(challengeList));
    value.set([answer()]);
    loading.set(false);
    error.set(undefined);
    historyValue.set([]);
    historyLoading.set(false);
    historyError.set(undefined);
    service.settle.mockReturnValue(
      of({ correctionId: 'random-z', pointsObtained: 15, challengeGraded: true }),
    );
    service.bulkRectify.mockReturnValue(
      of({
        total: 1,
        updated: 1,
        unchanged: 0,
        failed: 0,
        results: [
          {
            correctionId: 'random-z',
            status: 'UPDATED',
            pointsObtained: 25,
            error: null,
          },
        ],
      }),
    );
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: SettledCorrectionsService, useValue: service },
        { provide: CohortGradesService, useValue: gradebook },
        { provide: AuthService, useValue: { currentUser: signal({ role: 'PROFESSOR' }) } },
        providePermissionsFromAuthRole(),
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: signal({ id: 'cohort-1' }),
            canWrite: signal(true),
            loadCohort: vi.fn(),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: convertToParamMap({ challengeId: 'challenge-1' }),
              queryParamMap: convertToParamMap({ cohortId: 'cohort-1' }),
            },
            paramMap: routeParams,
            queryParamMap: queryParams,
          },
        },
      ],
    });
  });
  function render(): ComponentFixture<RectifyAnswersPageComponent> {
    const fixture = TestBed.createComponent(RectifyAnswersPageComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('titula la página con el desafío y deja su nombre elegido en el selector', () => {
    const fixture = render();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const picker = fixture.debugElement.query(By.css('.challenge-picker'))
      .componentInstance as GenericSelect;

    expect(host.querySelector('app-page generic-title')?.textContent).toContain(
      'Parcial de herencia',
    );
    expect(host.textContent).toContain('Rectificar respuestas');
    expect(picker.value()).toBe('challenge-1');
    expect(picker.options().map(option => option.label)).toEqual([
      'Parcial de herencia',
      'Parcial de tipos',
    ]);
    expect(gradebook.theoreticalChallenges).toHaveBeenCalledWith('cohort-1');
  });

  it('pasar a otro desafío navega a su página con el curso y sin filtros de versión', () => {
    const fixture = render();
    fixture.detectChanges();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const picker = fixture.debugElement.query(By.css('.challenge-picker'))
      .componentInstance as GenericSelect;

    picker.value.set('challenge-2');

    expect(navigate).toHaveBeenCalledWith(
      ['/challenges/theoretical', 'challenge-2', 'rectify'],
      expect.objectContaining({
        queryParams: { version: null, question: null, result: null, graded_by: null },
        queryParamsHandling: 'merge',
      }),
    );
  });

  it('sin curso en el enlace dice que falta el curso y no muestra el selector', () => {
    queryParams.next(convertToParamMap({}));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('Falta el curso: entrá desde Seguimiento de entregas');
    expect(host.querySelector('.challenge-picker')).toBeNull();
    expect(host.textContent).not.toContain('no tiene intentos realizados');
  });

  it('si la lista de desafíos no carga muestra el error con Reintentar', () => {
    gradebook.theoreticalChallenges.mockReturnValueOnce(throwError(() => new Error('red')));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.challenge-picker')).toBeNull();
    const callout = host.querySelector('generic-callout');
    expect(callout?.textContent).toContain('No pudimos cargar los desafíos');
    callout?.querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();

    expect(gradebook.theoreticalChallenges).toHaveBeenCalledTimes(2);
  });

  it('oculta las acciones de rectificación al GESTOR', () => {
    TestBed.inject(AuthService).currentUser.set({ role: 'GESTOR' } as never);
    const fixture = render();
    expect(fixture.componentInstance.canCorrect()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelector('.bulk-action-area')).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-correction-card .grade-row'),
    ).toBeNull();
  });

  it('combina filtros de URL, anuncia el conteo y conserva el orden y el anonimato', () => {
    const privateAnswer = Object.assign(answer({ questionNumber: 3 }), {
      studentName: 'Persona secreta',
      studentId: 'private-student',
      attemptNumber: 19,
      closedAt: '2026-10-01T14:22:00Z',
    });
    value.set([
      privateAnswer,
      answer({ correctionId: 'other-question', questionId: 8 }),
      answer({ correctionId: 'other-result', currentScore: 0 }),
      answer({ correctionId: 'other-source', gradedBy: 'TEACHER' }),
      answer({ correctionId: 'a' }),
    ]);
    queryParams.next(
      convertToParamMap({
        cohortId: 'cohort-1',
        question: '7',
        result: 'partial',
        graded_by: 'AI',
      }),
    );
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).not.toContain('manualCorrection.');
    expect(
      [...host.querySelectorAll('[data-correction]')].map(card =>
        card.getAttribute('data-correction'),
      ),
    ).toEqual(['random-z', 'a']);
    expect(host.querySelector('p[role="status"][aria-live="polite"]')?.textContent).toContain(
      'Mostrando 2 de 5 respuestas',
    );
    // The filters only: the page size of the pager below is a select too.
    const selects = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .filter(element => !(element.nativeElement as HTMLElement).closest('generic-pagination'))
      .map(element => element.componentInstance as GenericSelect);
    expect(selects.map(select => select.label())).toEqual(FILTER_LABELS);
    expect(selects.map(select => select.value())).toEqual([
      'challenge-1',
      'content-1',
      '7',
      'partial',
      'AI',
      '',
    ]);
    expect(selects[5].options().map(option => option.label)).toEqual([
      'Sin apelación',
      'Con apelación',
    ]);
    expect(selects[2].options().map(option => option.label)).toEqual([
      'Todas las preguntas',
      'Pregunta 3: Explique herencia (4)',
      'Pregunta 2: Explique herencia (1)',
    ]);
    expect(host.innerHTML).not.toContain('Persona secreta');
    expect(host.innerHTML).not.toContain('private-student');
    expect(host.innerHTML).not.toContain('2026-10-01');
    expect(host.querySelector('time')).toBeNull();
    expect(host.textContent).not.toContain('Intento');
  });

  it('muestra el vacío filtrado y limpia los tres parámetros manteniendo el contexto', () => {
    queryParams.next(
      convertToParamMap({ cohortId: 'cohort-1', result: 'failed', graded_by: 'AUTO' }),
    );
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[data-correction]')).toBeNull();
    expect(host.textContent).toContain('Ninguna respuesta coincide con los filtros');
    expect(host.textContent).toContain('Mostrando 0 de 1 respuestas');
    const clear = [...host.querySelectorAll('generic-button')].find(node =>
      node.textContent?.includes('Limpiar filtros'),
    );
    expect(clear).toBeDefined();
    clear?.dispatchEvent(new Event('click'));
    expect(navigate).toHaveBeenCalledWith([], {
      relativeTo: TestBed.inject(ActivatedRoute),
      queryParams: { question: null, result: null, graded_by: null },
      queryParamsHandling: 'merge',
    });
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1' }));
    fixture.detectChanges();
    expect(host.querySelector('[data-correction]')).not.toBeNull();
  });

  it('esconde «Más filtros» cerrado, cuenta sus filtros activos y limpia sin tocar la pregunta', () => {
    queryParams.next(
      convertToParamMap({
        cohortId: 'cohort-1',
        question: '7',
        result: 'partial',
        graded_by: 'AI',
      }),
    );
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const host = fixture.nativeElement as HTMLElement;
    const more = [...host.querySelectorAll('generic-button')].find(node =>
      node.textContent?.includes('Más filtros'),
    ) as HTMLElement;
    const panel = host.querySelector<HTMLElement>('#rectify-more-filters');
    expect(panel?.hidden).toBe(true);
    expect(more.textContent).toContain('2');
    expect(more.querySelector('button')?.getAttribute('aria-expanded')).toBe('false');

    more.dispatchEvent(new Event('click'));
    fixture.detectChanges();
    expect(panel?.hidden).toBe(false);
    expect(more.querySelector('button')?.getAttribute('aria-expanded')).toBe('true');

    const clear = [...host.querySelectorAll('generic-button')].find(node =>
      node.textContent?.includes('Limpiar filtros'),
    );
    clear?.dispatchEvent(new Event('click'));
    expect(navigate).toHaveBeenLastCalledWith([], {
      relativeTo: TestBed.inject(ActivatedRoute),
      queryParams: { question: null, result: null, graded_by: null },
      queryParamsHandling: 'merge',
    });
  });

  it('escribe cada selector en la URL conservando los demás filtros', () => {
    queryParams.next(
      convertToParamMap({
        cohortId: 'cohort-1',
        question: '7',
        result: 'partial',
        graded_by: 'AI',
      }),
    );
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const selects = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .map(element => element.componentInstance as GenericSelect);
    for (const [index, next, expected] of [
      [2, '', { question: null, result: 'partial', graded_by: 'AI' }],
      [3, 'failed', { question: '7', result: 'failed', graded_by: 'AI' }],
      [4, 'TEACHER', { question: '7', result: 'partial', graded_by: 'TEACHER' }],
    ] as const) {
      selects[index].value.set(next);
      expect(navigate).toHaveBeenLastCalledWith([], {
        relativeTo: TestBed.inject(ActivatedRoute),
        queryParams: expected,
        queryParamsHandling: 'merge',
      });
    }
  });

  it('cambia a "Con apelación" limpiando los filtros de respuestas corregidas', () => {
    queryParams.next(
      convertToParamMap({
        cohortId: 'cohort-1',
        question: '7',
        result: 'partial',
        graded_by: 'AI',
      }),
    );
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const status = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .map(element => element.componentInstance as GenericSelect)[5];

    status.value.set('appealed');

    expect(navigate).toHaveBeenLastCalledWith([], {
      relativeTo: TestBed.inject(ActivatedRoute),
      queryParams: { status: 'appealed', question: null, result: null, graded_by: null },
      queryParamsHandling: 'merge',
    });
  });

  it('con apelación pide las apelaciones de todas las versiones del desafío y oculta lo demás', () => {
    const pending = signal<PendingAppeal[]>([
      appeal({ appealId: 'ap-here', contentId: 'content-1' }),
    ]);
    const pendingOf = vi.fn((_challengeId: () => string | undefined) => ({
      value: pending,
      hasValue: () => pending() !== undefined,
      isLoading: signal(false),
      error: signal(undefined),
      reload: vi.fn(),
    }));
    TestBed.overrideProvider(AppealQueueService, { useValue: { pending: pendingOf } });
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', status: 'appealed' }));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelectorAll('[data-appeal]').length).toBe(1);
    expect(host.querySelector('[data-appeal="ap-here"]')).not.toBeNull();
    expect(host.querySelector('[data-correction]')).toBeNull();
    // Every filter stays in the row; only the status one applies to the appeals.
    const filters = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .map(element => element.componentInstance as GenericSelect);
    expect(filters.map(select => select.label())).toEqual(FILTER_LABELS);
    expect(filters.map(select => select.disabled())).toEqual([
      false,
      true,
      true,
      true,
      true,
      false,
    ]);
    expect(pendingOf.mock.calls[0]?.[0]()).toBe('challenge-1');
  });

  it('sin cuestionario vigente deja elegir "Con apelación" y muestra la bandeja', () => {
    const pending = signal<PendingAppeal[]>([
      appeal({ appealId: 'ap-old', contentId: 'old-content' }),
    ]);
    TestBed.overrideProvider(AppealQueueService, {
      useValue: {
        pending: () => ({
          value: pending,
          hasValue: () => true,
          isLoading: signal(false),
          error: signal(undefined),
          reload: vi.fn(),
        }),
      },
    });
    versionsValue.set([]);
    // Entra como lo abre el seguimiento: con el curso y sin estado.
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1' }));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain(
      'Este desafío no tiene respuestas abiertas o cortas para rectificar',
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const selects = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .map(element => element.componentInstance as GenericSelect);
    expect(selects.map(select => select.label())).toEqual(FILTER_LABELS);
    expect(selects.map(select => select.disabled())).toEqual([
      false,
      true,
      true,
      true,
      true,
      false,
    ]);

    selects[5].value.set('appealed');
    expect(navigate.mock.lastCall?.[1]?.queryParams).toMatchObject({ status: 'appealed' });
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', status: 'appealed' }));
    fixture.detectChanges();

    expect(host.querySelector('[data-appeal="ap-old"]')).not.toBeNull();
    expect(host.textContent).not.toContain(
      'Este desafío no tiene respuestas abiertas o cortas para rectificar',
    );
  });

  it('ignora parámetros inválidos y reacciona al historial de navegación', () => {
    queryParams.next(
      convertToParamMap({
        cohortId: 'cohort-1',
        question: '999',
        result: 'invalid',
        graded_by: 'STUDENT',
      }),
    );
    const fixture = render();
    expect(fixture.componentInstance.filteredItems()).toHaveLength(1);
    expect(fixture.componentInstance.filters()).toEqual({ question: '', result: '', gradedBy: '' });
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', result: 'failed' }));
    fixture.detectChanges();
    expect(fixture.componentInstance.filteredItems()).toHaveLength(0);
    queryParams.next(convertToParamMap({}));
    fixture.detectChanges();
    expect(fixture.componentInstance.filteredItems()).toHaveLength(1);
  });

  it('conserva filtros al rectificar y vuelve a filtrar la lista recargada', () => {
    queryParams.next(
      convertToParamMap({
        cohortId: 'cohort-1',
        question: '7',
        result: 'partial',
        graded_by: 'AI',
      }),
    );
    const fixture = render();
    const page = fixture.componentInstance;
    page.type('random-z', '25');
    page.typeReason('random-z', 'Motivo suficiente');
    page.settle(answer());
    expect(reload).toHaveBeenCalledOnce();
    value.set([answer({ currentScore: 25, gradedBy: 'TEACHER' })]);
    fixture.detectChanges();
    expect(page.filters()).toEqual({ question: '7', result: 'partial', gradedBy: 'AI' });
    expect(page.filteredItems()).toHaveLength(0);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Mostrando 0 de 1 respuestas',
    );
  });

  it('trunca los enunciados de las opciones sin alterar el enunciado de la tarjeta', () => {
    const statement = 'Una pregunta extensa '.repeat(10);
    value.set([answer({ statement })]);
    const fixture = render();
    expect(fixture.componentInstance.questionOptions()[1].label).toBe(
      `Pregunta 1: ${statement.slice(0, 72)}… (1)`,
    );
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(statement.trim());
  });

  it('pide las versiones con intentos por curso y arranca por la más nueva', () => {
    const fixture = render();
    expect(service.versions.mock.calls[0]?.[0]()).toBe('challenge-1');
    expect(service.versions.mock.calls[0]?.[1]()).toBe('cohort-1');
    expect(fixture.componentInstance.contentId()).toBe('content-1');
    expect(service.resource.mock.calls[0]?.[0]()).toBe('content-1');
    expect(fixture.componentInstance.versionOptions().map(option => option.label)).toEqual([
      'Versión 2 (3 intentos)',
      'Versión 1 (1 intento)',
    ]);
    versionsValue.set([]);
    fixture.detectChanges();
    expect(fixture.componentInstance.contentId()).toBeUndefined();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'todavía no tiene intentos realizados en este curso',
    );
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Este desafío no tiene respuestas abiertas o cortas para rectificar',
    );
  });

  it('elige una versión anterior por el enlace y al cambiarla limpia los filtros de respuestas', () => {
    queryParams.next(
      convertToParamMap({ cohortId: 'cohort-1', version: 'old-content', question: '7' }),
    );
    const fixture = render();
    expect(fixture.componentInstance.contentId()).toBe('old-content');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.componentInstance.setVersion('content-1');
    expect(navigate.mock.lastCall?.[1]?.queryParams).toEqual({
      version: 'content-1',
      question: null,
      result: null,
      graded_by: null,
    });
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', version: 'otra' }));
    expect(fixture.componentInstance.contentId()).toBe('content-1');
  });

  it('deja los cinco filtros en su lugar, deshabilitados, mientras carga', () => {
    // First load: nothing read yet.
    versionsValue.set(undefined);
    contentLoading.set(true);
    const host = render().nativeElement as HTMLElement;
    // The five answer filters; the challenge picker above them is not one of them.
    expect(
      host.querySelectorAll('.filters-main generic-select, .filters-more generic-select'),
    ).toHaveLength(5);
    expect(host.querySelector('.loading generic-skeleton')).not.toBeNull();
    contentLoading.set(false);
  });

  it('solo lee las respuestas al abrirse: sin botón de actualizar ni recarga al volver a la pestaña', () => {
    const fixture = render();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Actualizar estado');
    reload.mockClear();
    document.dispatchEvent(new Event('visibilitychange'));
    expect(reload).not.toHaveBeenCalled();
  });

  it('muestra carga y error del contenido con un reintento propio', () => {
    versionsValue.set(undefined);
    contentLoading.set(true);
    const fixture = render();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.loading generic-skeleton'),
    ).not.toBeNull();
    contentLoading.set(false);
    contentError.set(new Error('Error de red'));
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No se pudo cargar el cuestionario',
    );
    (fixture.nativeElement as HTMLElement)
      .querySelector('generic-callout generic-button')
      ?.dispatchEvent(new Event('click'));
    expect(contentReload).toHaveBeenCalledOnce();
  });

  it('muestra el puntaje sugerido de IA en su escala, incluso cero, sin confundirlo con score', () => {
    value.set([
      answer({ suggestion: suggestion(15), gradeScale: 10 }),
      answer({ correctionId: 'random-a', suggestion: suggestion(0) }),
      answer({ correctionId: 'random-b' }),
    ]);
    const host = render().nativeElement as HTMLElement;
    expect(host.textContent).toContain('Nota sugerida por IA: 1,50');
    expect(host.textContent).toContain('Nota sugerida por IA: 0,00');
    // Without a suggestion there is nothing to say: no chip announcing the absence.
    expect(host.textContent).not.toContain('Sin sugerencia de IA');
  });

  it('muestra abiertas y cortas en el orden del backend, sin alumnos ni tiempos', () => {
    const first = Object.assign(answer(), {
      studentId: 'private-student',
      studentName: 'Persona secreta',
      attemptNumber: 19,
      closedAt: '2026-10-01T14:22:00Z',
    });
    value.set([
      first,
      answer({
        correctionId: 'random-a',
        questionType: 'SHORT_ANSWER',
        statement: 'Defina clase',
        gradedBy: 'AUTO',
        currentScore: 0,
      }),
      answer({ correctionId: 'random-b', gradedBy: 'TEACHER' }),
    ]);
    const host = render().nativeElement as HTMLElement;
    expect(
      [...host.querySelectorAll('[data-correction]')].map(card =>
        card.getAttribute('data-correction'),
      ),
    ).toEqual(['random-z', 'random-a', 'random-b']);
    expect(host.innerHTML).not.toContain('private-student');
    expect(host.innerHTML).not.toContain('Persona secreta');
  });

  it('muestra solo el contexto que ayuda a corregir, sin identidad ni datos técnicos', () => {
    value.set([
      answer({ correctionId: 'a1b2c3d4-e5f6', questionNumber: 4, gradedBy: 'AI' }),
      answer({ correctionId: 'z9y8x7w6-v5u4', questionNumber: undefined, gradedBy: 'TEACHER' }),
    ]);
    const host = render().nativeElement as HTMLElement;
    expect(host.textContent).toContain(
      'Las respuestas se muestran sin nombre del alumno para que la corrección sea imparcial.',
    );
    const [first, second] = [...host.querySelectorAll<HTMLElement>('.grading-context')];
    expect(first.textContent).toContain('Pregunta 4');
    expect(first.textContent).toContain('Nota asentada por: IA');
    expect(second.textContent).not.toContain('Pregunta 4');
    expect(second.textContent).toContain('Nota asentada por: Docente');
    // The version is already in the filters and the reference is only a technical id.
    expect(host.textContent).not.toContain('Versión 2 del contenido');
    expect(host.textContent).not.toContain('Respuesta #a1b2c3');
    expect(host.innerHTML).not.toContain('private-student');
  });

  it('valida nota y motivo con foco en el primer error, y bloquea envíos simultáneos', async () => {
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const page = fixture.componentInstance;
    const invalidInputs = [
      ['', 'Escribí la nota.'],
      ['-1', 'La nota tiene que estar entre 0 y 25,00.'],
      ['26', 'La nota tiene que estar entre 0 y 25,00.'],
      ['10.555', 'Usá hasta 2 decimales.'],
    ] as const;
    for (const [typed, errorText] of invalidInputs) {
      page.type('random-z', typed);
      page.settle(answer());
      fixture.detectChanges();
      await Promise.resolve();
      expect(page.errors()['random-z']).toBe(errorText);
      expect(service.settle).not.toHaveBeenCalled();
    }
    page.type('random-z', '25');
    page.typeReason('random-z', '');
    page.settle(answer());
    fixture.detectChanges();
    await Promise.resolve();
    expect(page.reasonErrors()['random-z']).toBe('Escribí el motivo de la modificación.');
    expect(service.settle).not.toHaveBeenCalled();
    page.typeReason('random-z', 'Corto');
    page.settle(answer());
    expect(page.reasonErrors()['random-z']).toBe(
      'El motivo tiene que tener al menos 10 caracteres.',
    );
    expect(service.settle).not.toHaveBeenCalled();
    page.typeReason('random-z', '       ');
    page.settle(answer());
    expect(page.reasonErrors()['random-z']).toBe('Escribí el motivo de la modificación.');
    page.typeReason('random-z', '----------');
    page.settle(answer());
    expect(page.reasonErrors()['random-z']).toBe(
      'Escribí un motivo válido con una explicación clara.',
    );
    expect(service.settle).not.toHaveBeenCalled();
    page.typeReason('random-z', 'Motivo suficiente');
    const pending = new Subject<SettledCorrection>();
    service.settle.mockReturnValue(pending);
    page.settle(answer());
    expect(page.submitting()).toBe('random-z');
    page.settle(answer());
    expect(service.settle).toHaveBeenCalledOnce();
    pending.next({ correctionId: 'random-z', pointsObtained: 25, challengeGraded: true });
    pending.complete();
    fixture.detectChanges();
    expect(page.submitting()).toBeNull();
    expect(page.justSettledId()).toBe('random-z');
    expect(host.querySelector('[data-correction="random-z"]')?.textContent).toContain(
      'Nota asentada',
    );
    expect(page.typed()['random-z']).toBeUndefined();
    expect(page.reasons()['random-z']).toBeUndefined();
  });

  it('avisa cuando vence el plazo y enfoca el aviso con role=alert', async () => {
    service.settle.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { code: 'THEORY_CORRECTION_DEADLINE_PASSED' },
          }),
      ),
    );
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const page = fixture.componentInstance;
    page.type('random-z', '25');
    page.typeReason('random-z', 'Motivo suficiente');
    page.settle(answer());
    fixture.detectChanges();
    await Promise.resolve();
    const alert = host.querySelector('[role="alert"]');
    expect(alert).not.toBeNull();
    expect(alert?.textContent).toContain('El plazo de corrección de esta entrega ya cerró');
    expect(page.expired()).toBe(true);
    // Trying again would fail the same way: the card says so and its button is off.
    expect(page.lockedIds().has('random-z')).toBe(true);
    const card = host.querySelector('[data-correction="random-z"]');
    expect(card?.textContent).toContain('Plazo de corrección cerrado');
    expect(card?.querySelector('generic-button[disabled], button[disabled]')).not.toBeNull();
    expect(page.typed()['random-z']).toBe('25');
    expect(page.reasons()['random-z']).toBe('Motivo suficiente');
  });

  it('informa fallo general ante otros errores HTTP', () => {
    service.settle.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const page = fixture.componentInstance;
    page.type('random-z', '25');
    page.typeReason('random-z', 'Motivo suficiente');
    page.settle(answer());
    fixture.detectChanges();
    expect(host.textContent).toContain('No se pudo completar la solicitud de corrección.');
    expect(page.failed()).toBe(true);
  });

  it('keeps the grade and reason after a generic conflict without claiming expiry', () => {
    service.settle.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { code: 'CONFLICT', detail: 'vencio el plazo de correccion' },
          }),
      ),
    );
    const fixture = render();
    const page = fixture.componentInstance;
    page.type('random-z', '25');
    page.typeReason('random-z', 'Motivo suficiente');
    page.settle(answer());
    fixture.detectChanges();
    expect(page.expired()).toBe(false);
    expect(page.failureMessage()).toContain('estado actual');
    expect(page.typed()['random-z']).toBe('25');
    expect(page.reasons()['random-z']).toBe('Motivo suficiente');
  });

  it('ignora la respuesta de una mutación anterior si cambia el desafío', () => {
    const pending = new Subject<SettledCorrection>();
    service.settle.mockReturnValue(pending);
    const fixture = render();
    const page = fixture.componentInstance;
    page.typeReason('random-z', 'Motivo suficiente');
    page.settle(answer());
    page.selected.set(answer());
    routeParams.next(convertToParamMap({ challengeId: 'challenge-2' }));
    fixture.detectChanges();
    expect(page.selected()).toBeNull();
    pending.next({ correctionId: 'random-z', pointsObtained: 10, challengeGraded: true });
    pending.complete();
    expect(reload).not.toHaveBeenCalled();
    expect(page.justSettledId()).toBeNull();
  });

  it('pagina las respuestas de a diez y vuelve a la primera página al cambiar un filtro', () => {
    value.set(Array.from({ length: 12 }, (_, i) => answer({ correctionId: `c-${i}` })));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const shown = (): (string | null)[] =>
      [...host.querySelectorAll('[data-correction]')].map(card =>
        card.getAttribute('data-correction'),
      );
    expect(shown()).toHaveLength(10);
    expect(host.querySelector('generic-pagination')).not.toBeNull();

    (fixture.componentInstance as unknown as { setPage(page: number): void }).setPage(1);
    fixture.detectChanges();
    expect(shown()).toEqual(['c-10', 'c-11']);

    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', result: 'partial' }));
    fixture.detectChanges();
    expect(shown()[0]).toBe('c-0');
  });

  it('no muestra el paginador cuando todas las respuestas entran en una página', () => {
    value.set(Array.from({ length: 10 }, (_, i) => answer({ correctionId: `c-${i}` })));
    const host = render().nativeElement as HTMLElement;
    expect(host.querySelector('generic-pagination')).toBeNull();
  });

  it('enciende la tarjeta de la respuesta asentada y la apaga al editarla de nuevo', () => {
    service.settle.mockReturnValue(
      of({ correctionId: 'random-z', pointsObtained: 10, challengeGraded: true }),
    );
    const fixture = render();
    const page = fixture.componentInstance;
    page.typeReason('random-z', 'Motivo suficiente');
    page.settle(answer());
    fixture.detectChanges();
    const card = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement)
        .querySelector('[data-correction="random-z"]')
        ?.closest('app-correction-card') ?? null;
    expect(page.justSettledId()).toBe('random-z');
    expect(card()?.classList.contains('is-confirmed')).toBe(true);
    expect(card()?.textContent).toContain('Nota asentada');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.rectify-page > generic-callout'),
    ).toBeNull();

    page.type('random-z', '9');
    fixture.detectChanges();
    expect(card()?.classList.contains('is-confirmed')).toBe(false);
  });

  it('mantiene las respuestas a la vista mientras se recargan', () => {
    loading.set(true);
    const host = render().nativeElement as HTMLElement;
    expect(host.querySelector('.loading generic-skeleton')).toBeNull();
    expect(host.querySelector('.rectify-page')!.getAttribute('aria-busy')).toBe('true');
    expect(host.querySelector('.actions-bar')).not.toBeNull();
  });

  it('muestra carga, vacío y error con reintento', () => {
    value.set(undefined);
    loading.set(true);
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.loading generic-skeleton')).not.toBeNull();
    loading.set(false);
    value.set([]);
    fixture.detectChanges();
    expect(host.textContent).toContain(
      'Este desafío no tiene respuestas abiertas o cortas para rectificar',
    );
    error.set(new Error('Error de red'));
    fixture.detectChanges();
    expect(host.querySelector('generic-callout')).not.toBeNull();
    host.querySelector('generic-callout generic-button')?.dispatchEvent(new Event('click'));
    expect(reload).toHaveBeenCalledOnce();
  });

  it('retries a history query with its own title without reporting a failed rectification', () => {
    historyError.set(new Error('Internal history diagnostic'));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const historyButton = [...host.querySelectorAll('button')].find(button =>
      button.textContent?.includes('Historial'),
    );
    expect(historyButton).toBeTruthy();
    historyButton?.click();
    fixture.detectChanges();
    expect(host.textContent).toContain('No pudimos cargar el historial');
    expect(host.textContent).not.toContain('Internal history diagnostic');
    const retry = host.querySelector<HTMLButtonElement>('app-error-state button');
    expect(retry).toBeTruthy();
    retry?.click();
    expect(historyReload).toHaveBeenCalledOnce();
    expect(service.settle).not.toHaveBeenCalled();
    expect(service.bulkRectify).not.toHaveBeenCalled();
    historyError.set(undefined);
    historyValue.set([]);
    fixture.detectChanges();
    expect(host.textContent).toContain('Sin historial registrado');
    expect(host.textContent).not.toContain('No pudimos cargar el historial');
  });

  it('el historial solo muestra notas y motivos, sin fechas ni nombres', () => {
    historyValue.set([
      {
        correctionId: 'random-z',
        previousScore: 20,
        newScore: 15,
        reason: 'Motivo suficiente',
        professorName: 'Docente privado',
        professorId: 'prof-private',
        createdAt: '2026-10-01T11:45:00Z',
      },
    ]);
    const fixture = render();
    fixture.componentInstance.selected.set(answer());
    fixture.detectChanges();
    const drawer = (fixture.nativeElement as HTMLElement).querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('20,00');
    expect(drawer?.textContent).toContain('15,00');
    expect(drawer?.textContent).toContain('Motivo suficiente');
    expect(drawer?.innerHTML).not.toContain('prof-private');
    expect(drawer?.textContent).not.toContain('Docente privado');
    expect(drawer?.textContent).not.toContain('2026-10-01');
  });

  // --- Tests de Rectificación Masiva (Paso 2) ---

  it('el botón de rectificación masiva muestra N filtrado y se deshabilita con N=0 o sin pregunta elegida', () => {
    value.set([
      answer({ correctionId: 'c1', questionId: 7, currentScore: 20, points: 25 }),
      answer({ correctionId: 'c2', questionId: 8, currentScore: 20, points: 25 }),
    ]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const bulkButton = [...host.querySelectorAll('generic-button')].find(btn =>
      btn.textContent?.includes('Rectificar la'),
    );
    expect(bulkButton).toBeDefined();
    expect(bulkButton?.textContent).toContain('Rectificar la respuesta');
    expect(bulkButton?.getAttribute('disabled')).toBeNull();

    // Sin pregunta elegida: queda deshabilitado
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1' }));
    fixture.detectChanges();
    const noQuestionBtn = [...host.querySelectorAll('generic-button')].find(btn =>
      btn.textContent?.includes('Rectificar la'),
    );
    expect(noQuestionBtn?.querySelector('button')?.disabled).toBe(true);
    // The disabled action explains how to enable it without opening the help.
    expect(host.querySelector('.bulk-question-help')?.textContent).toContain(
      'Elegí una pregunta para rectificar en masa',
    );
    expect(noQuestionBtn?.querySelector('button')?.getAttribute('aria-describedby')).toBe(
      'bulk-question-help',
    );
    expect(host.querySelector('.bulk-action-area app-field-help')).not.toBeNull();

    // Con pregunta elegida pero 0 respuestas
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7', result: 'failed' }));
    fixture.detectChanges();
    const disabledButton = [...host.querySelectorAll('generic-button')].find(btn =>
      btn.textContent?.includes('Rectificar la'),
    );
    expect(disabledButton?.textContent).toContain('Rectificar las 0 respuestas');
    expect(disabledButton?.querySelector('button')?.disabled).toBe(true);
  });

  it('abre el panel lateral con cabecera de pregunta, vale X puntos, resumen de filtro, impacto local y aviso automático', () => {
    value.set([
      answer({ correctionId: 'c1', questionId: 7, currentScore: 10, points: 25 }),
      answer({ correctionId: 'c2', questionId: 7, currentScore: 25, points: 25 }),
    ]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7', result: 'partial' }));
    const fixture = render();
    const page = fixture.componentInstance;
    expect(page.bulkDrawerOpen()).toBe(false);

    page.openBulkDrawer();
    fixture.detectChanges();
    expect(page.bulkDrawerOpen()).toBe(true);

    const drawer = (fixture.nativeElement as HTMLElement).querySelector('generic-drawer');
    expect(drawer).not.toBeNull();
    expect(drawer?.textContent).toContain('Pregunta 1: Explique herencia');
    expect(drawer?.textContent).toContain('Vale 25,00 puntos');
    expect(drawer?.textContent).toContain('Qué vas a rectificar');
    expect(drawer?.textContent).toContain('Respuestas incluidas: 1');
    expect(drawer?.textContent).toContain('Solo respuestas: Parciales');
    // La pregunta ya está en el encabezado: no se repite, y sin filtro de calificador no se lista.
    expect(drawer?.textContent).not.toContain('Pregunta: Pregunta 1');
    expect(drawer?.textContent).not.toContain('Solo notas puestas por');

    // Opciones de nota
    expect(drawer?.textContent).toContain('Puntaje completo');
    expect(drawer?.textContent).toContain('Cero');
    expect(drawer?.textContent).toContain('Otro valor');

    // Sin avisos extra: ni la línea de "sin otros filtros" ni el aviso de preguntas automáticas.
    expect(drawer?.textContent).not.toContain('Aviso sobre preguntas automáticas');

    // Resumen de impacto
    expect(drawer?.textContent).toContain('Qué va a cambiar');
    expect(drawer?.textContent).toContain('Respuestas que cambian de nota: 1');
    expect(drawer?.textContent).toContain('Respuestas que ya tienen esa nota y no se modifican: 0');
    expect(drawer?.textContent).toContain('Diferencia total de puntos: +15,00');
    expect(drawer?.textContent).toContain('Es lo que suben o bajan, sumadas');

    // Botón de confirmación con N
    expect(drawer?.textContent).toContain('Rectificar la respuesta');

    // Cerrar drawer
    page.closeBulkDrawer();
    fixture.detectChanges();
    expect(page.bulkDrawerOpen()).toBe(false);
  });

  it('no envía con N=0 ni con motivo corto, e informa el error', () => {
    value.set([answer({ questionId: 7 })]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;
    page.openBulkDrawer();
    fixture.detectChanges();

    // Motivo vacío
    page.setBulkReason('');
    page.confirmBulk();
    expect(service.bulkRectify).not.toHaveBeenCalled();
    expect(page.bulkReasonErrorMsg()).toBe('Escribí el motivo de la modificación.');

    // Motivo corto (< 10 caracteres)
    page.setBulkReason('Corto');
    page.confirmBulk();
    expect(service.bulkRectify).not.toHaveBeenCalled();
    expect(page.bulkReasonErrorMsg()).toBe('El motivo tiene que tener al menos 10 caracteres.');

    // Modo POINTS con nota inválida o vacía
    page.setBulkMode('POINTS');
    page.setBulkReason('Motivo suficientemente largo');
    page.setBulkGrade('');
    page.confirmBulk();
    expect(service.bulkRectify).not.toHaveBeenCalled();
    expect(page.bulkGradeErrorMsg()).toBe('Escribí la nota.');

    // Nota que excede el máximo
    page.setBulkGrade('50');
    page.confirmBulk();
    expect(service.bulkRectify).not.toHaveBeenCalled();
    expect(page.bulkGradeErrorMsg()).toContain('La nota tiene que estar entre 0 y 25,00.');

    // N=0: si los items filtrados están vacíos
    value.set([]);
    fixture.detectChanges();
    page.confirmBulk();
    expect(service.bulkRectify).not.toHaveBeenCalled();
  });

  it('deshabilita el modo Otro valor y muestra advertencia si las respuestas tienen puntajes máximos distintos', () => {
    value.set([
      answer({ correctionId: 'c1', questionId: 7, points: 20 }),
      answer({ correctionId: 'c2', questionId: 7, points: 25 }),
    ]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;
    expect(page.hasDivergentMax()).toBe(true);
    page.openBulkDrawer();
    fixture.detectChanges();

    const drawer = (fixture.nativeElement as HTMLElement).querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('Puntajes máximos discordantes');
    const pointsOption = page.bulkModeOptions().find(opt => opt.value === 'POINTS');
    expect(pointsOption?.disabled).toBe(true);
  });

  it('confirma y envía respetando el filtro, bloquea doble envío y recarga conservando filtros', () => {
    value.set([
      answer({ correctionId: 'c1', questionId: 7 }),
      answer({ correctionId: 'c2', questionId: 8 }),
      answer({ correctionId: 'c3', questionId: 7 }),
    ]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;
    expect(page.filteredItems().map(i => i.correctionId)).toEqual(['c1', 'c3']);

    page.openBulkDrawer();
    page.setBulkMode('FULL_SCORE');
    page.setBulkReason('Revisión aprobada por la cátedra');

    const pendingSubject = new Subject<BulkRectifyResponse>();
    service.bulkRectify.mockReturnValue(pendingSubject);

    // Confirming only asks: nothing is sent until the professor accepts the modal.
    page.confirmBulk();
    expect(page.bulkConfirmOpen()).toBe(true);
    expect(service.bulkRectify).not.toHaveBeenCalled();
    page.submitBulk();
    expect(page.bulkConfirmOpen()).toBe(false);
    expect(service.bulkRectify).toHaveBeenCalledWith(
      {
        contentId: 'content-1',
        questionId: 7,
        correctionIds: ['c1', 'c3'],
        mode: 'FULL_SCORE',
        points: null,
        reason: 'Revisión aprobada por la cátedra',
      },
      expect.any(Function),
    );
    expect(page.bulkSubmitting()).toBe(true);

    // Bloqueo de doble envío
    page.confirmBulk();
    expect(service.bulkRectify).toHaveBeenCalledTimes(1);

    // Emite progreso y respuesta
    pendingSubject.next({
      total: 2,
      updated: 2,
      unchanged: 0,
      failed: 0,
      results: [
        { correctionId: 'c1', status: 'UPDATED', pointsObtained: 25, error: null },
        { correctionId: 'c3', status: 'UPDATED', pointsObtained: 25, error: null },
      ],
    });
    pendingSubject.complete();
    fixture.detectChanges();

    expect(page.bulkSubmitting()).toBe(false);
    expect(page.bulkDone()).toBe(true);
    expect(reload).toHaveBeenCalledOnce();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Actualizadas 2, sin cambios 0, con error 0');
    // Filtros siguen intactos
    expect(page.filters().question).toBe('7');
  });

  it('maneja resultado parcial con errores de red/5xx y permite reintentar solo lo restante', () => {
    value.set([
      answer({ correctionId: 'c1', questionId: 7 }),
      answer({ correctionId: 'c2', questionId: 7 }),
    ]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;

    page.openBulkDrawer();
    page.setBulkMode('ZERO');
    page.setBulkReason('Anulación masiva justificada');

    const errorFailure: BulkRectifyPartialFailure = {
      cause: new HttpErrorResponse({ status: 500 }),
      partialResponse: {
        total: 1,
        updated: 1,
        unchanged: 0,
        failed: 0,
        results: [{ correctionId: 'c1', status: 'UPDATED', pointsObtained: 0, error: null }],
      },
      completedIds: ['c1'],
      remainingIds: ['c2'],
    };

    service.bulkRectify.mockReturnValue(throwError(() => errorFailure));
    page.confirmBulk();
    page.submitBulk();
    fixture.detectChanges();

    expect(page.bulkSubmitting()).toBe(false);
    expect(page.bulkBatchError()).toContain('No se pudo completar la solicitud de rectificación.');
    expect(page.bulkResult()?.total).toBe(1);
    expect(page.bulkRemainingIds()).toEqual(['c2']);

    // The criterion is fixed for the rest: the form can no longer change it, nor send a second path.
    expect(page.bulkLocked()).toBe(true);
    page.setBulkMode('FULL_SCORE');
    page.setBulkReason('Otro motivo distinto');
    expect(page.bulkMode()).toBe('ZERO');
    expect(page.bulkReason()).toBe('Anulación masiva justificada');
    page.confirmBulk();
    expect(page.bulkConfirmOpen()).toBe(false);

    const drawer = (fixture.nativeElement as HTMLElement).querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('Se aplicaron 1 respuestas antes del corte por error.');
    expect(drawer?.textContent).toContain('Reintentar respuestas restantes (1)');

    // Reintento de las restantes
    service.bulkRectify.mockReturnValue(
      of({
        total: 1,
        updated: 1,
        unchanged: 0,
        failed: 0,
        results: [{ correctionId: 'c2', status: 'UPDATED', pointsObtained: 0, error: null }],
      }),
    );

    page.retryBulkRemaining();
    fixture.detectChanges();

    expect(service.bulkRectify).toHaveBeenLastCalledWith(
      {
        contentId: 'content-1',
        questionId: 7,
        correctionIds: ['c2'],
        mode: 'ZERO',
        points: null,
        reason: 'Anulación masiva justificada',
      },
      expect.any(Function),
    );
    expect(page.bulkDone()).toBe(true);
    expect(page.bulkResult()?.total).toBe(2);
    expect(page.bulkRemainingIds()).toBeNull();
  });

  it('muestra errores traducidos por código sin revelar datos de alumnos', () => {
    value.set([
      answer({ correctionId: 'corr-uuid-1', questionId: 7 }),
      answer({ correctionId: 'corr-uuid-2', questionId: 7 }),
    ]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;

    page.openBulkDrawer();
    page.setBulkMode('FULL_SCORE');
    page.setBulkReason('Rectificación con errores');

    service.bulkRectify.mockReturnValue(
      of({
        total: 2,
        updated: 0,
        unchanged: 0,
        failed: 2,
        results: [
          {
            correctionId: 'corr-uuid-1',
            status: 'FAILED',
            pointsObtained: null,
            error: 'EXPIRED',
          },
          {
            correctionId: 'corr-uuid-2',
            status: 'FAILED',
            pointsObtained: null,
            error: 'INVALID_POINTS',
          },
        ],
      }),
    );

    page.confirmBulk();
    page.submitBulk();
    fixture.detectChanges();

    expect(page.bulkDone()).toBe(true);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Actualizadas 0, sin cambios 0, con error 2');
    const errorList = host.querySelector('.bulk-errors-list');
    expect(errorList).not.toBeNull();
    expect(errorList?.textContent).toContain('Venció el plazo de corrección (1)');
    expect(errorList?.textContent).toContain(
      'Revisá el valor y el formato de la nota para esta pregunta. (1)',
    );
    expect(errorList?.textContent).not.toContain('corr-uuid-1');
    expect(errorList?.textContent).not.toContain('corr-uuid-2');
    expect(errorList?.textContent).not.toContain('alumno');
    expect(errorList?.textContent).not.toContain('student');
  });

  it.each([
    [
      'un 400 por límite de tanda',
      { code: 'THEORY_CORRECTION_BULK_TOO_LARGE', params: { max: 37 } },
      'hasta 37 respuestas',
    ],
    [
      'un 400 por nota o motivo inválidos',
      { code: 'correction.reason.required' },
      'No pudimos procesar las rectificaciones',
    ],
  ])('explica %s sin decir siempre que la tanda es grande', (_name, body, expected) => {
    value.set([answer({ correctionId: 'c1', questionId: 7 })]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;
    page.openBulkDrawer();
    page.setBulkMode('ZERO');
    page.setBulkReason('Anulación masiva justificada');
    const failure: BulkRectifyPartialFailure = {
      cause: new HttpErrorResponse({ status: 400, error: body }),
      partialResponse: { total: 0, updated: 0, unchanged: 0, failed: 0, results: [] },
      completedIds: [],
      remainingIds: ['c1'],
    };
    service.bulkRectify.mockReturnValue(throwError(() => failure));

    page.confirmBulk();
    page.submitBulk();
    fixture.detectChanges();

    expect(page.bulkBatchError()).toContain(expected);
  });

  it('no bloquea el formulario si falla la primera tanda y no se aplicó nada', () => {
    value.set([answer({ correctionId: 'c1', questionId: 7 })]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;
    page.openBulkDrawer();
    page.setBulkMode('ZERO');
    page.setBulkReason('Anulación masiva justificada');
    const failure: BulkRectifyPartialFailure = {
      cause: new HttpErrorResponse({ status: 400, error: { code: 'correction.reason.required' } }),
      partialResponse: { total: 0, updated: 0, unchanged: 0, failed: 0, results: [] },
      completedIds: [],
      remainingIds: ['c1'],
    };
    service.bulkRectify.mockReturnValue(throwError(() => failure));

    page.confirmBulk();
    page.submitBulk();
    fixture.detectChanges();

    expect(page.bulkLocked()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Se aplicaron 0');
    page.setBulkMode('FULL_SCORE');
    page.setBulkReason('Motivo corregido y suficiente');
    expect(page.bulkMode()).toBe('FULL_SCORE');
    expect(page.bulkReason()).toBe('Motivo corregido y suficiente');
  });

  it('pide confirmar antes de rectificar en masa y no envía si el docente cancela', () => {
    value.set([answer({ correctionId: 'c1', questionId: 7 })]);
    queryParams.next(convertToParamMap({ cohortId: 'cohort-1', question: '7' }));
    const fixture = render();
    const page = fixture.componentInstance;
    page.openBulkDrawer();
    page.setBulkMode('FULL_SCORE');
    page.setBulkReason('Revisión aprobada por la cátedra');

    page.confirmBulk();
    fixture.detectChanges();

    expect(page.bulkConfirmOpen()).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal'),
    ).not.toBeNull();
    page.bulkConfirmOpen.set(false);
    expect(service.bulkRectify).not.toHaveBeenCalled();
  });

  describe('breadcrumb hierarchy', () => {
    it('binds parent breadcrumb trail connecting to tracking and course', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      render();
      expect(bound).toBeDefined();
    });
  });
});
