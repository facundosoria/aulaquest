import { WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Observable, of, throwError } from 'rxjs';

import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { RegionalFormatService } from '../../../../../core/format';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import { GradingPlanService } from '../../data-access/grading-plan.service';
import { GradingPlanState } from '../../data-access/grading-plan.models';
import {
  GradingRecalculation,
  RecalculationOutcome,
  RecalculationPreview,
} from '../../data-access/grading-recalculation.models';
import { GradingRecalculationService } from '../../data-access/grading-recalculation.service';
import { GradingRecalculationPageComponent } from './grading-recalculation-page.component';

const ROW = 'variant-1';
const PLAN = 'plan-active';

const DICTIONARY: Record<string, string> = {
  'challengeVariants.recalculation.title': 'Recalcular notas',
  'challengeVariants.recalculation.subtitle': 'Desafío {{ title }}',
  'challengeVariants.recalculation.back': 'Volver',
  'challengeVariants.recalculation.backToGrades': 'Volver a las calificaciones',
  'challengeVariants.recalculation.whatHappens.title': 'Qué pasa cuando recalcule',
  'challengeVariants.recalculation.whatHappens.summary': 'Cómo termina cada entrega.',
  'challengeVariants.recalculation.whatHappens.APPLIED': 'Se actualiza la nota.',
  'challengeVariants.recalculation.whatHappens.UNCHANGED': 'No se toca nada.',
  'challengeVariants.recalculation.whatHappens.CONFLICT': 'Elegís cuál queda.',
  'challengeVariants.recalculation.whatHappens.SKIPPED': 'Se omite con el motivo.',
  'challengeVariants.recalculation.whatHappens.reason': 'El motivo queda guardado.',
  'challengeVariants.recalculation.loading': 'Cargando',
  'challengeVariants.recalculation.notAvailable.title': 'No disponible',
  'challengeVariants.recalculation.notAvailable.description': 'No existe o no lo podés ver.',
  'challengeVariants.recalculation.loadError.title': 'Error de carga',
  'challengeVariants.recalculation.loadError.description': 'Probá de nuevo.',
  'challengeVariants.recalculation.loadError.retry': 'Reintentar',
  'challengeVariants.recalculation.activePlan.heading': 'Versión activa',
  'challengeVariants.recalculation.activePlan.loading': 'Leyendo plan',
  'challengeVariants.recalculation.activePlan.readError': 'No pudimos leer el plan.',
  'challengeVariants.recalculation.activePlan.none': 'Sin plan activo.',
  'challengeVariants.recalculation.activePlan.body': 'Versión {{ version }}, del {{ date }}.',
  'challengeVariants.recalculation.preview.heading': 'Qué cambiaría',
  'challengeVariants.recalculation.preview.refresh': 'Actualizar',
  'challengeVariants.recalculation.preview.loading': 'Calculando',
  'challengeVariants.recalculation.preview.loadError': 'Sin vista previa.',
  'challengeVariants.recalculation.preview.needsPlan': 'Necesita un plan activo.',
  'challengeVariants.recalculation.preview.explain': 'Explicación.',
  'challengeVariants.recalculation.preview.affected.none': 'Ninguna entrega cambiaría.',
  'challengeVariants.recalculation.preview.affected.one': '1 entrega afectada.',
  'challengeVariants.recalculation.preview.affected.many': '{{ count }} entregas afectadas.',
  'challengeVariants.recalculation.preview.compatible': 'Todas pueden recalcularse.',
  'challengeVariants.recalculation.preview.incompatible': 'No se puede recalcular.',
  'challengeVariants.recalculation.preview.pinnedCount':
    '{{ count }} entregas con versión anterior.',
  'challengeVariants.recalculation.item': 'Ítem {{ item }}',
  'challengeVariants.recalculation.problems.NEW_ITEM': 'Hay un ítem nuevo.',
  'challengeVariants.recalculation.problems.unknown': 'Cambio no soportado.',
  'challengeVariants.recalculation.confirm.heading': 'Motivo',
  'challengeVariants.recalculation.confirm.reasonLabel': 'Motivo del recálculo',
  'challengeVariants.recalculation.confirm.reasonHelp': 'Ayuda.',
  'challengeVariants.recalculation.confirm.reasonRequired': 'Escribí el motivo.',
  'challengeVariants.recalculation.confirm.action.none': 'Recalcular',
  'challengeVariants.recalculation.confirm.action.one': 'Recalcular 1 entrega',
  'challengeVariants.recalculation.confirm.action.many': 'Recalcular {{ count }} entregas',
  'challengeVariants.recalculation.confirm.nothingToDo': 'Nada que recalcular.',
  'challengeVariants.recalculation.confirm.blockedByPlan': 'Bloqueado por el plan.',
  'challengeVariants.recalculation.confirm.forbidden': 'Solo lectura.',
  'challengeVariants.recalculation.confirm.modalTitle': 'Confirmar',
  'challengeVariants.recalculation.confirm.modalMessage': 'Se guarda una revisión.',
  'challengeVariants.recalculation.confirm.submit': 'Sí, recalcular',
  'challengeVariants.recalculation.confirm.cancel': 'Cancelar',
  'challengeVariants.recalculation.reject.problems': 'La versión no se puede usar.',
  'challengeVariants.recalculation.reject.notActive': 'La versión activa cambió.',
  'challengeVariants.recalculation.reject.unknown': 'No pudimos recalcular.',
  'challengeVariants.recalculation.result.heading': 'Resultado',
  'challengeVariants.recalculation.result.running.title': 'En curso',
  'challengeVariants.recalculation.result.running.body': 'Todavía no terminó.',
  'challengeVariants.recalculation.result.running.reload': 'Recargar resultado',
  'challengeVariants.recalculation.result.summary':
    'Actualizadas: {{ applied }} · Sin cambios: {{ unchanged }} · Omitidas: {{ skipped }} · Para decidir: {{ conflict }} · Resueltas: {{ resolved }}',
  'challengeVariants.recalculation.result.empty': 'Sin entregas.',
  'challengeVariants.recalculation.result.caption': 'Resultado por entrega',
  'challengeVariants.recalculation.result.columns.attempt': 'Entrega',
  'challengeVariants.recalculation.result.columns.status': 'Estado',
  'challengeVariants.recalculation.result.columns.details': 'Detalle',
  'challengeVariants.recalculation.result.columns.decision': 'Decisión',
  'challengeVariants.recalculation.status.APPLIED': 'Actualizada',
  'challengeVariants.recalculation.status.UNCHANGED': 'Sin cambios',
  'challengeVariants.recalculation.status.CONFLICT': 'Para decidir',
  'challengeVariants.recalculation.status.SKIPPED': 'Omitida',
  'challengeVariants.recalculation.status.RESOLVED': 'Resuelta',
  'challengeVariants.recalculation.detail.applied': 'Pasó de {{ previous }} a {{ next }}.',
  'challengeVariants.recalculation.detail.unchanged': 'Sigue en {{ next }}.',
  'challengeVariants.recalculation.detail.conflict': 'Hay una nota manual posterior.',
  'challengeVariants.recalculation.detail.resolved': 'Decidida.',
  'challengeVariants.recalculation.skip.NO_ORIGINAL_RUN': 'Sin corrida original.',
  'challengeVariants.recalculation.skip.unknown': 'No se pudo recalcular.',
  'challengeVariants.recalculation.resolution.KEEP_MANUAL': 'Se conservó la manual.',
  'challengeVariants.recalculation.resolution.TAKE_RECALCULATED': 'Se tomó la recalculada.',
  'challengeVariants.recalculation.resolve.keepManual': 'Conservar la manual',
  'challengeVariants.recalculation.resolve.takeRecalculated': 'Tomar la recalculada',
  'challengeVariants.recalculation.resolve.keepManualAria':
    'Conservar la nota manual del intento {{ attempt }}',
  'challengeVariants.recalculation.resolve.takeRecalculatedAria':
    'Tomar la nota recalculada del intento {{ attempt }}',
  'challengeVariants.recalculation.resolve.help': 'Ayuda de decisión.',
  'challengeVariants.recalculation.resolve.stale': 'La nota cambió. Volvé a recalcular.',
  'challengeVariants.recalculation.resolve.failed': 'No pudimos guardar.',
  'challengeVariants.recalculation.resolve.recalculateAgain': 'Recalcular de nuevo',
};

const PLAN_STATE: GradingPlanState = {
  candidate: null,
  active: {
    planVersionId: PLAN,
    version: 3,
    createdAt: '2026-10-29T12:00:00Z',
    document: {
      schemaVersion: 1,
      language: 'JAVA',
      passingThreshold: 60,
      items: [],
      instructionSections: [],
    },
  },
  pendingPromptItemIds: [],
};

const PREVIEW: RecalculationPreview = {
  challengeId: ROW,
  planVersionId: PLAN,
  affectedCount: 3,
  compatible: true,
  pinnedVersions: [{ planVersionId: 'plan-old', attemptCount: 3, problems: [] }],
};

const outcome = (
  attemptId: string,
  status: RecalculationOutcome['status'],
  overrides: Partial<RecalculationOutcome> = {},
): RecalculationOutcome => ({
  attemptId,
  status,
  skipReason: null,
  baseRevision: 1,
  previousQuality: 62.5,
  newQuality: 71,
  resolution: null,
  resolvedBy: null,
  resolvedAt: null,
  ...overrides,
});

const RESULT: GradingRecalculation = {
  id: 'recalc-1',
  challengeId: ROW,
  planVersionId: PLAN,
  requestedBy: 'professor-1',
  reason: 'Style weight',
  status: 'COMPLETED',
  affectedCount: 3,
  appliedCount: 1,
  unchangedCount: 0,
  conflictCount: 2,
  skippedCount: 0,
  createdAt: '2026-10-30T12:00:00Z',
  finishedAt: '2026-10-30T12:00:01Z',
  items: [
    outcome('attempt-1', 'APPLIED'),
    outcome('attempt-4', 'CONFLICT', { baseRevision: 2, previousQuality: 55, newQuality: 58.5 }),
    outcome('attempt-5', 'CONFLICT', { baseRevision: 3, previousQuality: 90, newQuality: 84 }),
  ],
};

const apiError = (status: number, code: string, params: Record<string, unknown> = {}): ApiError => {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'title',
    status,
    detail: 'detail',
    instance: '',
    requestId: 'request',
    code,
    params,
  };
  return new ApiError(problem, null);
};

describe('GradingRecalculationPageComponent', () => {
  let fixture: ComponentFixture<GradingRecalculationPageComponent>;
  let recalc: Record<'challenge' | 'preview' | 'recalculate' | 'read' | 'resolve', Mock>;
  let plans: { read: Mock };

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const button = (label: string): HTMLButtonElement | undefined =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(item =>
      item.textContent?.includes(label),
    );
  const component = (): GradingRecalculationPageComponent => fixture.componentInstance;

  /** The protected members the page keeps for its template, typed for the specs that drive them. */
  interface PageInternals {
    confirmOpen: WritableSignal<boolean>;
    reason: WritableSignal<string>;
    submit(): void;
  }
  const internals = (): PageInternals => component() as unknown as PageInternals;

  const mount = (): void => {
    fixture = TestBed.createComponent(GradingRecalculationPageComponent);
    fixture.componentRef.setInput('challengeId', ROW);
    fixture.detectChanges();
  };

  beforeEach(() => {
    recalc = {
      challenge: vi.fn((): Observable<unknown> => of({ id: ROW, title: 'Sumas' })),
      preview: vi.fn((): Observable<RecalculationPreview> => of(PREVIEW)),
      recalculate: vi.fn((): Observable<GradingRecalculation> => of(RESULT)),
      read: vi.fn((): Observable<GradingRecalculation> => of(RESULT)),
      resolve: vi.fn((): Observable<RecalculationOutcome> => of(outcome('attempt-4', 'RESOLVED'))),
    };
    plans = { read: vi.fn((): Observable<GradingPlanState> => of(PLAN_STATE)) };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideFakeI18n(DICTIONARY),
        {
          provide: RegionalFormatService,
          useValue: {
            dateTime: (value: unknown): string => `fmt ${String(value)}`,
            number: (value: number): string => String(value).replace('.', ','),
          },
        },
        { provide: GradingRecalculationService, useValue: recalc },
        { provide: GradingPlanService, useValue: plans },
      ],
    });
  });

  afterEach(() => TestBed.resetTestingModule());

  it('goes back to the editor of the row by default', () => {
    mount();
    const back = (fixture.nativeElement as HTMLElement).querySelector(
      'a[href*="/challenges/practical/edit/"]',
    );
    expect(back?.textContent).toContain('Volver');
    expect(back?.textContent).not.toContain('calificaciones');
  });

  it('goes straight back to the grades page it was opened from, keeping its query', async () => {
    await TestBed.inject(Router).navigate([], {
      queryParams: {
        returnUrl: '/courses/c1/grades?challengeId=ch1&page=2',
        returnTo: 'grades',
      },
    });
    mount();
    const back = (fixture.nativeElement as HTMLElement).querySelector(
      'a[href="/courses/c1/grades?challengeId=ch1&page=2"]',
    );
    expect(back?.textContent).toContain('Volver a las calificaciones');
  });

  it('explains in a collapsible what each outcome means once the preview is ready', () => {
    mount();
    const host = fixture.nativeElement as HTMLElement;
    const text = host.textContent ?? '';
    expect(text).toContain('Qué pasa cuando recalcule');
    for (const sentence of [
      'Se actualiza la nota.',
      'No se toca nada.',
      'Elegís cuál queda.',
      'Se omite con el motivo.',
    ]) {
      expect(text).toContain(sentence);
    }
  });

  it('reads the row, its active plan version and the preview on entry', () => {
    mount();

    expect(recalc.challenge).toHaveBeenCalledWith(ROW);
    expect(plans.read).toHaveBeenCalledWith(ROW);
    expect(recalc.preview).toHaveBeenCalledWith(ROW, PLAN);
    expect(text()).toContain('Versión 3, del fmt 2026-10-29T12:00:00Z.');
    expect(text()).toContain('3 entregas afectadas.');
    expect(text()).toContain('Todas pueden recalcularse.');
  });

  it('shows the not-available state, with no detail, when the row answers 404', () => {
    recalc.challenge.mockReturnValue(
      throwError(() => apiError(404, 'PRACTICAL_CHALLENGE_NOT_FOUND')),
    );
    mount();

    expect(text()).toContain('No disponible');
    expect(text()).not.toContain('Recalcular de nuevo');
    expect(button('Recalcular')).toBeUndefined();
  });

  it('says there is no active plan and offers no confirmation when none is active', () => {
    plans.read.mockReturnValue(of({ ...PLAN_STATE, active: null }));
    mount();

    expect(text()).toContain('Sin plan activo.');
    expect(recalc.preview).not.toHaveBeenCalled();
    expect(button('Recalcular')).toBeUndefined();
  });

  it('lists each reason in words and keeps the confirmation off when the plan is incompatible', () => {
    recalc.preview.mockReturnValue(
      of({
        ...PREVIEW,
        compatible: false,
        pinnedVersions: [
          {
            planVersionId: 'plan-old',
            attemptCount: 2,
            problems: [{ itemId: 'item-2', code: 'NEW_ITEM', message: 'requires re-evaluation' }],
          },
        ],
      }),
    );
    mount();

    expect(text()).toContain('No se puede recalcular.');
    expect(text()).toContain('Hay un ítem nuevo.');
    expect(text()).toContain('Ítem item-2');
    expect(text()).toContain('Bloqueado por el plan.');
    expect(button('Recalcular 3 entregas')?.disabled).toBe(true);
  });

  it('asks for a reason before confirming and sends the trimmed reason with the active version', () => {
    mount();

    button('Recalcular 3 entregas')?.click();
    fixture.detectChanges();
    expect(text()).toContain('Escribí el motivo.');
    expect(internals().confirmOpen()).toBe(false);

    internals().reason.set('  Style weight changed  ');
    button('Recalcular 3 entregas')?.click();
    fixture.detectChanges();
    expect(internals().confirmOpen()).toBe(true);

    internals().submit();
    fixture.detectChanges();
    expect(recalc.recalculate).toHaveBeenCalledWith(ROW, {
      planVersionId: PLAN,
      reason: 'Style weight changed',
    });
  });

  it('shows the result as a captioned table with each status in words and a decision per conflict', () => {
    mount();
    internals().reason.set('Style weight');
    internals().submit();
    fixture.detectChanges();

    const table = host().querySelector('generic-table');
    expect(table?.querySelector('caption')?.textContent).toContain('Resultado por entrega');
    expect(table?.textContent).toContain('Actualizada');
    expect(table?.textContent).toContain('Para decidir');
    expect(
      Array.from(host().querySelectorAll('button')).map(item => item.getAttribute('aria-label')),
    ).toEqual(
      expect.arrayContaining([
        'Conservar la nota manual del intento attempt-4',
        'Tomar la nota recalculada del intento attempt-4',
        'Conservar la nota manual del intento attempt-5',
        'Tomar la nota recalculada del intento attempt-5',
      ]),
    );
  });

  it('shows the refusal problems from a 422 and reads the preview again', () => {
    mount();
    internals().reason.set('Style weight');
    recalc.recalculate.mockReturnValue(
      throwError(() =>
        apiError(422, 'PRACTICAL_GRADING_RECALCULATION_REJECTED', {
          problems: [{ itemId: 'item-9', code: 'NEW_ITEM', message: 'requires re-evaluation' }],
        }),
      ),
    );
    internals().submit();
    fixture.detectChanges();

    expect(text()).toContain('La versión no se puede usar.');
    expect(text()).toContain('Hay un ítem nuevo.');
    expect(text()).toContain('Ítem item-9');
    expect(recalc.preview).toHaveBeenCalledTimes(2);
  });

  it('records a conflict decision and shows the resolved outcome in its row', () => {
    mount();
    internals().reason.set('Style weight');
    internals().submit();
    fixture.detectChanges();

    button('Conservar la manual')?.click();
    fixture.detectChanges();

    expect(recalc.resolve).toHaveBeenCalledWith('recalc-1', 'attempt-4', 'KEEP_MANUAL');
    expect(host().querySelector('generic-table')?.textContent).toContain('Resuelta');
  });

  it('explains a stale decision and offers to recalculate again', () => {
    mount();
    internals().reason.set('Style weight');
    internals().submit();
    fixture.detectChanges();
    recalc.resolve.mockReturnValue(
      throwError(() => apiError(409, 'PRACTICAL_GRADING_RECALCULATION_CONFLICT')),
    );

    button('Tomar la recalculada')?.click();
    fixture.detectChanges();

    expect(text()).toContain('La nota cambió. Volvé a recalcular.');
    const again = button('Recalcular de nuevo');
    expect(again).toBeDefined();

    again?.click();
    fixture.detectChanges();
    expect(recalc.preview).toHaveBeenCalledTimes(2);
    expect(host().querySelector('generic-table')).toBeNull();
  });

  it('treats a grade that changed after the recalculation as stale, with the same action', () => {
    mount();
    internals().reason.set('Style weight');
    internals().submit();
    fixture.detectChanges();
    recalc.resolve.mockReturnValue(
      throwError(() => apiError(409, 'PRACTICAL_GRADING_RECALCULATION_ITEM_STALE')),
    );

    button('Tomar la recalculada')?.click();
    fixture.detectChanges();

    expect(text()).toContain('La nota cambió. Volvé a recalcular.');
    expect(button('Recalcular de nuevo')).toBeDefined();
  });

  it('shows a running recalculation with a reload that reads it again', () => {
    recalc.recalculate.mockReturnValue(of({ ...RESULT, status: 'RUNNING', items: [] }));
    mount();
    internals().reason.set('Style weight');
    internals().submit();
    fixture.detectChanges();

    expect(text()).toContain('En curso');
    button('Recargar resultado')?.click();
    expect(recalc.read).toHaveBeenCalledWith('recalc-1');
  });
});
