import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { BehaviorSubject, Observable, of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import {
  AUTHORING_SCOPE,
  AuthoringScope,
  courseAuthoringScope,
} from '../../data-access/authoring-scope';
import {
  CalibrationModelsService,
  CourseCalibrationModels,
} from '../../data-access/calibration-models';
import { CourseRubricPacksService } from '../../data-access/catalogs-api';
import {
  CourseGoldenSetsService,
  CourseRubricsService,
} from '../../data-access/course-calibration-api';
import { bundleFromDraft } from '../../data-access/bundle-draft';
import { RubricAuthoringService } from '../../data-access/rubric-authoring-api';
import {
  RubricBundle,
  RubricBundleConfirmationInput,
} from '../../data-access/rubric-authoring.models';
import { AuthoringFlowPageComponent } from './authoring-flow-page.component';

const resource = <T>(value: T) => ({
  value: signal(value),
  error: signal(undefined),
  isLoading: signal(false),
  reload: vi.fn(),
});

const level = (score: number) => ({
  behavior: 'Hace algo',
  example: 'Un ejemplo',
  reference_score: score,
});
const bundle: RubricBundle = {
  schema_version: 1,
  dimensions: [
    {
      key: 'claridad',
      name: 'Claridad',
      weight: 100,
      description: 'Explica con sus palabras qué hace.',
      levels: { low: level(20), medium: level(55), high: level(90) },
    },
  ],
  golden_cases: [0, 1, 2].map(() => ({
    level_hint: 'LOW' as const,
    transcript: [
      { role: 'STUDENT' as const, content: 'No me anda.' },
      { role: 'TUTOR' as const, content: '¿Qué probaste?' },
    ],
    reference_scores: { claridad: 30 },
    score_justifications: { claridad: '' },
  })),
};

const twoModels: CourseCalibrationModels = {
  default_deployment_id: 'd1',
  items: [
    { id: 'd1', provider_key: 'anthropic', credential_name: 'main', model_id: 'claude-a' },
    { id: 'd2', provider_key: 'openai', credential_name: 'main', model_id: 'gpt-b' },
  ],
};

/** The course id functions the page handed to the Golden Sets read, one per mounted page. */
const goldenSetCourseIds: (() => string | undefined)[] = [];

/** Mounts the flow with another AI or the platform AI; `templates` are the published templates. */
function mountFlow(
  api: Record<string, ReturnType<typeof vi.fn>>,
  toast: Partial<Record<'success' | 'info' | 'warning', ReturnType<typeof vi.fn>>>,
  templates: unknown[] = [],
  mode: 'ai' | 'external' | 'manual' | 'scores' = 'external',
  catalogs?: { packs: ReturnType<typeof resource>; templates: ReturnType<typeof resource> },
  base: {
    from: string;
    goldenSets: unknown[];
    cases: unknown[];
    casesParam?: string;
  } | null = null,
  models: CourseCalibrationModels = twoModels,
  scope: AuthoringScope | null = null,
): ComponentFixture<AuthoringFlowPageComponent> {
  TestBed.configureTestingModule({
    imports: [AuthoringFlowPageComponent],
    providers: [
      // The page reads its course through the scope, as the course routes provide it.
      scope ? { provide: AUTHORING_SCOPE, useValue: scope } : courseAuthoringScope(),
      { provide: CalibrationModelsService, useValue: { modelsResource: () => resource(models) } },
      provideSpanishI18n(),
      provideRouter([]),
      {
        provide: ActivatedRoute,
        useValue: {
          queryParamMap: new BehaviorSubject(
            convertToParamMap(
              base
                ? { mode, from: base.from, ...(base.casesParam ? { cases: base.casesParam } : {}) }
                : { mode },
            ),
          ),
        },
      },
      {
        provide: CourseGoldenSetsService,
        useValue: {
          goldenSetsResource: (courseId: () => string | undefined) => {
            goldenSetCourseIds.push(courseId);
            return resource({ items: base?.goldenSets ?? [] });
          },
          detail: vi.fn(() => of({ id: 'g1', cases: base?.cases ?? [] })),
        },
      },
      { provide: ToastService, useValue: toast },
      {
        provide: CohortContextFacade,
        useValue: { cohort: signal({ id: 'c1' }), canWrite: signal(true) },
      },
      {
        provide: CourseRubricPacksService,
        useValue: {
          packsResource: () =>
            catalogs?.packs ??
            resource({
              items: [
                {
                  id: 'p1',
                  name: 'Entrega TP1',
                  version: 1,
                  state: 'PUBLISHED',
                  revision: 1,
                  dimensions: [
                    {
                      key: 'a',
                      label: 'Autonomía',
                      criterion: 'Avanza solo con pistas.',
                      weight: 100,
                      anchors: null,
                    },
                  ],
                },
              ],
            }),
        },
      },
      {
        provide: CourseRubricsService,
        useValue: {
          templatesResource: () => catalogs?.templates ?? resource({ items: templates }),
        },
      },
      { provide: RubricAuthoringService, useValue: api },
    ],
  });
  const fixture = TestBed.createComponent(AuthoringFlowPageComponent);
  fixture.detectChanges();
  return fixture;
}

describe('catalog loading', () => {
  it.each(['packs', 'templates'] as const)(
    'retries a failed %s catalog before starting',
    failed => {
      const catalogs = {
        packs: resource<unknown>({ items: [] }),
        templates: resource<unknown>({ items: [] }),
      };
      catalogs[failed].value.set(undefined);
      catalogs[failed].error.set(new Error('failed') as never);
      const fixture = mountFlow({}, { success: vi.fn() }, [], 'external', catalogs);
      const page = fixture.componentInstance;
      expect(page.ready()).toBe(false);
      expect((fixture.nativeElement as HTMLElement).querySelector('app-error-state')).toBeTruthy();
      page.retryCatalogs();
      expect(catalogs[failed].reload).toHaveBeenCalledOnce();
      catalogs[failed].error.set(undefined);
      catalogs[failed].value.set({ items: [] });
      fixture.detectChanges();
      expect(page.ready()).toBe(true);
    },
  );
});

describe('AuthoringFlowPageComponent (with another AI)', () => {
  let fixture: ComponentFixture<AuthoringFlowPageComponent>;
  let page: AuthoringFlowPageComponent;
  let api: Record<string, ReturnType<typeof vi.fn>>;
  let toast: { success: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    api = {
      previewPrompt: vi.fn(() =>
        of({ user_prompt: 'Armá una rúbrica', template_version: 'v1', case_count: 3 }),
      ),
      externalTemplate: vi.fn(() =>
        of({ schema_version: 1, instructions_text: 'Instrucciones', json_template: bundle }),
      ),
      validateExternal: vi.fn(() => of({ valid: true, errors: [], bundle })),
      confirm: vi.fn(() =>
        of({
          rubric_version_id: 'p9',
          golden_set_version_id: 'g9',
          calibration_run_id: 'r9',
          state: 'QUEUED',
        }),
      ),
    };
    toast = { success: vi.fn() };
    fixture = mountFlow(api, toast);
    page = fixture.componentInstance;
  });

  const fillCriteria = (): void => {
    page.store.setName('Entrega TP2');
    page.store.lockName();
    page.store.editCriterion(0, 'name', 'Claridad');
    page.store.editCriterion(0, 'description', 'Explica con sus palabras qué hace.');
    fixture.detectChanges();
  };

  it('starts in focused mode on the criteria, with the four steps', () => {
    expect((fixture.nativeElement as HTMLElement).hasAttribute('data-focus-task')).toBe(true);
    expect(page.steps().map(step => step.label)).toEqual([
      'Criterios',
      'Copiar y pegar',
      'Niveles',
      'Casos de prueba',
    ]);
    expect(page.steps().map(step => !!step.locked)).toEqual([false, true, true, true]);
    expect(page.store.block()).toBe('name');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Escribí y confirmá el nombre de la rúbrica.',
    );
  });

  it('goes from criteria to copy and paste, validates and starts the calibration', () => {
    fillCriteria();
    expect(page.store.block()).toBeNull();
    page.next();
    expect(page.store.step()).toBe('request');
    expect(page.copyText()).toContain('Instrucciones');
    expect(page.copyText()).toContain('Plantilla JSON:');

    page.setPasted('{"lo que devolvió": true}');
    page.validatePasted();
    expect(api['validateExternal']).toHaveBeenCalledWith(
      'c1',
      [
        {
          key: 'claridad',
          name: 'Claridad',
          weight: 100,
          description: 'Explica con sus palabras qué hace.',
        },
      ],
      '{"lo que devolvió": true}',
    );
    expect(page.pasteCheck()).toEqual({ valid: true });
    expect(page.store.draftReady()).toBe(true);
    expect(page.problemTexts()).toEqual([]);

    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    page.start();
    const [courseId, body, key] = api['confirm'].mock.calls[0] as [
      string,
      RubricBundleConfirmationInput,
      string,
    ];
    expect(courseId).toBe('c1');
    expect(body.origin).toBe('EXTERNAL_AI');
    expect(body.rubric_name).toBe('Entrega TP2');
    expect(body.user_prompt).toBe('Armá una rúbrica');
    expect(key).toBe(page.store.confirmKey());
    expect(toast.success).toHaveBeenCalledWith('Calibración iniciada. Tarda unos minutos.');
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'c1', 'ai-consumption', 'calibration', 'launch'],
      { queryParams: { run: 'r9' } },
    );
    expect(page.canLeave()).toBe(true);
  });

  it('lists the problems of what was pasted in words', () => {
    fillCriteria();
    page.next();
    api['validateExternal'].mockReturnValueOnce(
      of({
        valid: false,
        errors: [
          { path: 'golden_cases[1].reference_scores.claridad', code: 'REQUIRED', message: 'x' },
        ],
      }),
    );
    page.setPasted('{}');
    page.validatePasted();
    expect(page.pasteCheck()).toEqual({
      valid: false,
      problems: ['Caso 2 · Claridad: falta el puntaje'],
    });
  });

  it('keeps the teacher on the cases when the server finds problems, nothing saved', () => {
    fillCriteria();
    page.next();
    page.setPasted('{}');
    page.validatePasted();
    api['confirm'].mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 422,
            error: {
              code: 'RUBRIC_BUNDLE_INVALID',
              errors: [
                { path: 'dimensions[0].levels.high.example', code: 'TOO_LONG', message: 'x' },
              ],
            },
          }),
      ),
    );
    page.start();
    expect(page.confirmError()).toContain('El servidor encontró cosas para corregir');
    expect(page.problemTexts().map(item => item.text)).toEqual([
      'Claridad · nivel alto: es demasiado largo',
    ]);
    page.goToProblem(page.problemTexts()[0].problem);
    expect(page.store.step()).toBe('levels');
  });

  it('asks before leaving with work in progress', async () => {
    expect(page.canLeave()).toBe(true);
    fillCriteria();
    const leaving = page.canLeave() as Promise<boolean>;
    expect(page.leaveOpen()).toBe(true);
    page.finishLeave(false);
    expect(await leaving).toBe(false);
  });

  it('warns before leaving after changing pasted text or the case count', () => {
    page.setPasted('unsaved');
    expect(page.canLeave()).toBeInstanceOf(Promise);
    page.finishLeave(false);
    page.setPasted('');
    page.store.setCaseCount(page.store.caseCount() + 1);
    expect(page.canLeave()).toBeInstanceOf(Promise);
    page.finishLeave(false);
  });

  it('discards validation results after the text or criteria change', () => {
    fillCriteria();
    for (const change of [
      () => page.setPasted('changed'),
      () => page.store.editCriterion(0, 'name', 'Changed'),
    ]) {
      const result = new Subject<{ valid: boolean; errors: []; bundle: RubricBundle }>();
      api['validateExternal'].mockReturnValueOnce(result);
      page.setPasted('submitted');
      page.validatePasted();
      change();
      result.next({ valid: true, errors: [], bundle });
      result.complete();
      expect(page.pasteCheck()).toBeNull();
      expect(page.store.draft()).toBeNull();
    }
  });

  it.each([0, 408, 500])(
    'retries an uncertain confirmation with its original body and key (status %s)',
    status => {
      fillCriteria();
      page.setPasted('submitted');
      page.validatePasted();
      page.store.step.set('cases');
      api['confirm'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status })));
      page.start();
      expect(page.confirmUncertain()).toBe(true);
      expect(page.confirmError()).toContain('No se pudo confirmar');
      fixture.detectChanges();
      expect(
        (fixture.nativeElement as HTMLElement)
          .querySelector('app-cases-editor')
          ?.parentElement?.hasAttribute('inert'),
      ).toBe(true);
      const first = api['confirm'].mock.calls[0];
      api['confirm'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status })));
      page.start();
      expect(api['confirm'].mock.calls[1]).toEqual(first);
    },
  );

  it('allows editing after a definite confirmation rejection', () => {
    fillCriteria();
    page.setPasted('submitted');
    page.validatePasted();
    api['confirm'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400 })));
    page.start();
    expect(page.confirmUncertain()).toBe(false);
    expect(page.confirmError()).toContain('No se guard\u00f3 nada');
    const rejectedKey = page.store.confirmKey();
    const current = page.store.draft()!.cases[0];
    page.store.updateCase(0, current);
    expect(page.store.confirmKey()).not.toBe(rejectedKey);
  });

  it('keeps confirming while the retry with a fresh key travels', () => {
    fillCriteria();
    page.next();
    page.setPasted('{}');
    page.validatePasted();
    const second = new Subject<never>();
    api['confirm']
      .mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({ status: 409, error: { code: 'LLM_IDEMPOTENCY_KEY_REUSED' } }),
        ),
      )
      .mockReturnValueOnce(second.asObservable());

    page.start();
    expect(api['confirm']).toHaveBeenCalledTimes(2);
    expect(api['confirm'].mock.calls[1][2]).not.toBe(api['confirm'].mock.calls[0][2]);
    expect(page.confirming()).toBe(true);

    second.complete();
    expect(page.confirming()).toBe(false);
  });

  it('does not send a draft made for other criteria', () => {
    fillCriteria();
    page.next();
    page.setPasted('{}');
    page.validatePasted();
    expect(page.store.draftReady()).toBe(true);
    page.store.editCriterion(0, 'description', 'Otra cosa distinta.');

    page.start();
    expect(api['confirm']).not.toHaveBeenCalled();
  });
});

describe('AuthoringFlowPageComponent (with the platform AI)', () => {
  let fixture: ComponentFixture<AuthoringFlowPageComponent>;
  let page: AuthoringFlowPageComponent;
  let api: Record<string, ReturnType<typeof vi.fn>>;

  beforeEach(() => {
    api = {
      previewPrompt: vi.fn(() =>
        of({ user_prompt: 'Armá una rúbrica', template_version: 'v1', case_count: 3 }),
      ),
      lock: vi.fn(() => of({ blocked: false, attempts_used: 0 })),
      externalTemplate: vi.fn(() =>
        of({ schema_version: 1, instructions_text: 'Instrucciones', json_template: bundle }),
      ),
      validateExternal: vi.fn(() => of({ valid: true, errors: [], bundle })),
    };
    fixture = mountFlow(api, { success: vi.fn() }, [], 'ai');
    page = fixture.componentInstance;
  });

  it('opens the prompt dialog from the "Prompt" step instead of the external template', () => {
    page.store.setName('Entrega TP2');
    page.store.lockName();
    page.store.editCriterion(0, 'name', 'Claridad');
    page.store.editCriterion(0, 'description', 'Explica con sus palabras qué hace.');

    page.goToStep({ step: { id: 'request', label: 'Prompt' }, index: 1 });

    expect(api['externalTemplate']).not.toHaveBeenCalled();
    expect(page.request.phase()).toBe('edit');
    expect(page.store.step()).toBe('criteria');
  });
});

const SAVED = ['Quiero evaluar:', '- Claridad (clave claridad, peso 100 %)'].join('\n');

describe('AuthoringFlowPageComponent (next version of a rubric)', () => {
  const anchors = {
    low: { behavior: 'No avanza', example: 'Pide todo', reference_score: 20 },
    medium: { behavior: 'A medias', example: 'Prueba algo', reference_score: 55 },
    high: { behavior: 'Avanza solo', example: 'Resuelve', reference_score: 90 },
  };
  const packs = resource({
    items: [
      {
        id: 'p1',
        name: 'Entrega TP1',
        version: 1,
        state: 'PUBLISHED',
        revision: 1,
        dimensions: [
          {
            key: 'claridad',
            label: 'Claridad',
            criterion: 'Explica con sus palabras qué hace.',
            weight: 100,
            anchors,
          },
        ],
      },
    ],
  });
  const goldenSet = {
    id: 'g1',
    state: 'PUBLISHED',
    version: 1,
    prepared_for_rubric_version_id: 'p1',
  };
  const baseCases = [0, 1, 2].map(order => ({
    id: 'c' + order,
    order,
    transcript: [
      { role: 'STUDENT', content: 'No me anda.', position: 0 },
      { role: 'TUTOR', content: '¿Qué probaste?', position: 1 },
    ],
    reference_scores: { claridad: 30 },
    score_justifications: { claridad: 'Confuso' },
    metadata: { level_hint: 'LOW' },
  }));

  const mount = (
    goldenSets: unknown[],
    cases: unknown[],
    mode: 'manual' | 'scores' | 'ai' = 'manual',
    saved: string | null = null,
    savedSource?: Observable<string | null>,
    casesParam?: string,
    scope: AuthoringScope | null = null,
  ) => {
    const api = {
      detailedPrompt: vi.fn(() => savedSource ?? of(saved)),
      platformGoldenSets: vi.fn(() => of({ items: [] })),
      lock: vi.fn(() => of({ blocked: false, attempts_used: 0 })),
      previewPrompt: vi.fn(() =>
        of({ user_prompt: 'Sugerido', template_version: 'v1', case_count: 3 }),
      ),
      confirm: vi.fn((..._args: unknown[]) =>
        of({
          rubric_version_id: 'p2',
          golden_set_version_id: 'g2',
          calibration_run_id: 'r2',
          state: 'QUEUED',
        }),
      ),
    };
    const fixture = mountFlow(
      api,
      { success: vi.fn() },
      [],
      mode,
      { packs, templates: resource({ items: [] }) },
      { from: 'p1', goldenSets, cases, casesParam },
      undefined,
      scope,
    );
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    return { api, fixture, page: fixture.componentInstance };
  };

  it('reads the rubrics again when it starts from one, which may be newer than the list', () => {
    packs.reload.mockClear();
    mount([goldenSet], baseCases, 'scores');
    expect(packs.reload).toHaveBeenCalledTimes(1);
  });

  it('does not start from a rubric while the list is being read again', () => {
    packs.isLoading.set(true);
    try {
      const { page } = mount([goldenSet], baseCases, 'scores');
      expect(page.ready()).toBe(false);
      packs.isLoading.set(false);
      TestBed.tick();
      expect(page.ready()).toBe(true);
      expect(page.store.base()?.name).toBe('Entrega TP1');
    } finally {
      packs.isLoading.set(false);
    }
  });

  it('loads the levels and the cases of the base as a draft, ready to start from', () => {
    const { page } = mount([goldenSet], baseCases);
    expect(page.ready()).toBe(true);
    const draft = page.store.draft();
    expect(draft?.dimensions[0].levels.map(item => item.behavior)).toEqual([
      'No avanza',
      'A medias',
      'Avanza solo',
    ]);
    expect(draft?.cases).toHaveLength(3);
    expect(draft?.cases[0].scores).toEqual([30]);
    expect(page.store.draftReady()).toBe(true);
    expect(page.baseCasesMissing()).toBe(false);
  });

  it('keeps the levels and cases of the base when only a weight changes', () => {
    const { page } = mount([goldenSet], baseCases);
    page.store.editCriterion(0, 'weight', 80);
    expect(page.store.draftReady()).toBe(true);
    page.next();
    expect(page.store.draft()?.cases[0].scores).toEqual([30]);
    expect(page.store.draft()?.dimensions[0].levels[0].behavior).toBe('No avanza');
  });

  it('reads the prompt saved with the base and starts the AI request from it', () => {
    const { api, page } = mount([goldenSet], baseCases, 'ai', 'Mi pedido guardado');
    expect(api.detailedPrompt).toHaveBeenCalledWith('c1', 'p1');
    expect(page.store.savedPrompt()).toBe('Mi pedido guardado');
    page.store.editCriterion(0, 'description', 'Explica con sus palabras qué hace, y por qué.');
    page.acceptChanges();
    expect(page.request.prompt()).toBe('Mi pedido guardado');
    expect(page.request.preloaded()).toBe(true);
    expect(api.previewPrompt).not.toHaveBeenCalled();
  });

  it('reads the prompt of the institutional template for the admin', () => {
    const scope: AuthoringScope = {
      id: signal('platform').asReadonly(),
      platform: true,
      rubrics: packs as unknown as AuthoringScope['rubrics'],
      templates: null,
      hubLink: signal(['/admin/institutional-calibration']).asReadonly(),
      models: {
        options: signal([{ id: 'd1', label: 'anthropic · claude-a' }]),
        defaultId: signal('d1'),
        loading: signal(false),
        failed: signal(false),
        defaultMissing: signal(false),
        manageLink: signal(null),
        reload: vi.fn(),
      },
    };
    const { api, page } = mount(
      [goldenSet],
      baseCases,
      'ai',
      'Prompt de la plantilla',
      undefined,
      undefined,
      scope,
    );
    expect(api.detailedPrompt).toHaveBeenCalledWith('platform', 'p1');
    expect(page.store.savedPrompt()).toBe('Prompt de la plantilla');
  });

  it('keeps the test cases closed until every level has its behavior and example', () => {
    const { fixture, page } = mount([goldenSet], baseCases, 'manual');
    const casesStep = (): boolean | undefined =>
      page.steps().find(step => step.id === 'cases')?.locked;
    expect(page.levelProblemCount()).toBe(0);
    expect(casesStep()).toBe(false);

    page.store.step.set('levels');
    page.store.updateLevel(0, 1, { example: '' });
    fixture.detectChanges();

    expect(page.levelProblemCount()).toBeGreaterThan(0);
    expect(casesStep()).toBe(true);
    const next = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('generic-button'),
    ).find(button => button.textContent?.includes('Siguiente: casos de prueba'));
    expect(next?.querySelector('button')?.disabled).toBe(true);
    // The reason is written next to the button, not only in the list of problems.
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-test="levels-blocked"]'),
    ).not.toBeNull();

    // A locked step does not open, whatever way it is asked for.
    const locked = page.steps().find(step => step.id === 'cases');
    expect(locked).toBeDefined();
    page.goToStep({ step: locked!, index: 3 });
    expect(page.store.step()).toBe('levels');
  });

  it('also keeps the test cases closed when a level lacks its behavior', () => {
    const { fixture, page } = mount([goldenSet], baseCases, 'manual');
    page.store.step.set('levels');
    page.store.updateLevel(0, 0, { behavior: '' });
    fixture.detectChanges();

    expect(page.levelProblemCount()).toBeGreaterThan(0);
    expect(page.steps().find(step => step.id === 'cases')?.locked).toBe(true);

    page.store.updateLevel(0, 0, { behavior: 'Pide ayuda en cada paso.' });
    fixture.detectChanges();

    expect(page.levelProblemCount()).toBe(0);
    expect(page.steps().find(step => step.id === 'cases')?.locked).toBe(false);
  });

  it('does not lock the test cases in the scores mode, where the levels cannot be edited', () => {
    const { fixture, page } = mount([goldenSet], baseCases, 'scores');
    page.store.step.set('levels');
    page.store.updateLevel(0, 1, { example: '' });
    fixture.detectChanges();

    expect(page.levelProblemCount()).toBeGreaterThan(0);
    expect(page.levelsBlockCases()).toBe(false);
    expect(page.steps().find(step => step.id === 'cases')?.locked).toBe(false);
  });

  it('warns when the saved prompt cannot be read, instead of passing it off as none', () => {
    const { fixture, page } = mount(
      [goldenSet],
      baseCases,
      'ai',
      null,
      throwError(() => new Error('boom')),
    );
    fixture.detectChanges();

    expect(page.savedPromptFailed()).toBe(true);
    expect(page.store.savedPrompt()).toBeNull();
  });

  it('waits for the saved prompt before it opens the AI request', () => {
    const source = new Subject<string | null>();
    const { page } = mount([goldenSet], baseCases, 'ai', null, source);
    page.store.editCriterion(0, 'description', 'Explica con sus palabras qué hace, y por qué.');
    page.acceptChanges();
    expect(page.request.phase()).toBe('closed');
    source.next('Mi pedido guardado');
    expect(page.request.prompt()).toBe('Mi pedido guardado');
    expect(page.request.preloaded()).toBe(true);
  });

  it('does not offer to refresh a prompt that could not be read, and opens on the suggested one', () => {
    const { page } = mount(
      [goldenSet],
      baseCases,
      'scores',
      null,
      throwError(() => new HttpErrorResponse({ status: 503 })),
    );
    page.store.editCriterion(0, 'weight', 80);
    expect(page.store.savedPrompt()).toBeNull();
    expect(page.promptStale()).toBe(false);
  });

  it('falls back to the suggested prompt when the base has no saved one', () => {
    const { page } = mount([goldenSet], baseCases, 'ai', null);
    page.store.editCriterion(0, 'description', 'Explica con sus palabras qué hace, y por qué.');
    page.acceptChanges();
    expect(page.request.prompt()).toBe('Sugerido');
    expect(page.request.preloaded()).toBe(false);
  });

  describe('adjusting scores (mode=scores)', () => {
    it('runs by hand over the base with the criteria and the draft fixed', () => {
      const { page } = mount([goldenSet], baseCases, 'scores');
      expect(page.scoresMode()).toBe(true);
      expect(page.mode()).toBe('manual');
      expect(page.store.draftReady()).toBe(true);
      expect(page.store.base()?.id).toBe('p1');
    });

    it('confirms over the base with the model, as MANUAL and without a prompt', () => {
      const { api, page } = mount([goldenSet], baseCases, 'scores');
      page.store.editCriterion(0, 'weight', 80);
      page.store.updateLevel(0, 0, { score: 10 });
      page.store.updateCase(0, { ...page.store.draft()!.cases[0], scores: [55] });
      page.start();
      expect(api.confirm).toHaveBeenCalledOnce();
      const body = api.confirm.mock.calls[0][1] as RubricBundleConfirmationInput;
      expect(body.origin).toBe('MANUAL');
      expect(body.base_rubric_version_id).toBe('p1');
      expect(body.deployment_id).toBe('d1');
      expect(body).not.toHaveProperty('user_prompt');
      expect(body.bundle.dimensions[0].weight).toBe(80);
      expect(body.bundle.dimensions[0].levels.low.reference_score).toBe(10);
      expect(body.bundle.golden_cases[0].reference_scores).toEqual({ claridad: 55 });
    });

    it('offers to regenerate the prompt for the new weights and sends it only if accepted', () => {
      const { api, page } = mount([goldenSet], baseCases, 'scores', SAVED);
      page.store.editCriterion(0, 'weight', 80);
      page.store.updateLevel(0, 0, { score: 10 });
      expect(page.promptStale()).toBe(true);
      page.regeneratePrompt();
      expect(page.store.userPrompt()).toBe('Sugerido');
      page.start();
      const body = api.confirm.mock.calls[0][1] as RubricBundleConfirmationInput;
      expect(body.origin).toBe('MANUAL');
      expect(body.user_prompt).toBe('Sugerido');
    });

    it('forgets the prompt before "Regenerar" once a new proposal replaces the draft', () => {
      const { page } = mount([goldenSet], baseCases, 'ai', SAVED);
      page.store.editCriterion(0, 'weight', 80);
      page.regeneratePrompt();
      expect(page.promptBefore()).not.toBeNull();

      page.request.proposal.set(bundleFromDraft(page.store.criteria(), page.store.draft()!));
      page.reviewProposal();

      expect(page.promptBefore()).toBeNull();
    });

    it('is not blocked when the prompt is not regenerated', () => {
      const { api, page } = mount([goldenSet], baseCases, 'scores', SAVED);
      page.store.editCriterion(0, 'weight', 80);
      expect(page.promptStale()).toBe(true);
      page.start();
      expect(api.confirm).toHaveBeenCalledOnce();
      expect(api.confirm.mock.calls[0][1]).not.toHaveProperty('user_prompt');
    });

    it('adjusts the cases the run calibrated, not the newest set prepared for the rubric', () => {
      const newer = { ...goldenSet, id: 'g-newer', version: 2 };
      const { page } = mount([goldenSet, newer], baseCases, 'scores', null, undefined, 'g-run');
      const sets = TestBed.inject(CourseGoldenSetsService) as unknown as {
        detail: ReturnType<typeof vi.fn>;
      };
      expect(sets.detail).toHaveBeenCalledWith('c1', 'g-run');
      expect(page.scoresCasesMissing()).toBe(false);
    });

    it('cannot start when the cases of the base could not be read', () => {
      const { api, page } = mount([], [], 'scores');
      page.store.editCriterion(0, 'weight', 80);
      page.start();
      expect(page.scoresCasesMissing()).toBe(true);
      expect(api.confirm).not.toHaveBeenCalled();
    });
  });

  it('refuses to start while criteria, levels and cases are those of the base', () => {
    const { api, page } = mount([goldenSet], baseCases);
    expect(page.store.unchangedFromBase()).toBe(true);
    page.start();
    expect(api.confirm).not.toHaveBeenCalled();
  });

  it('says next to the start button that nothing changed yet, and stops once something does', () => {
    const { fixture, page } = mount([goldenSet], baseCases);
    const hint = 'Todavía no cambiaste nada';
    page.store.step.set('cases');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(hint);
    page.store.updateLevel(0, 0, { behavior: 'Casi no avanza' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(hint);
  });

  it('starts once a level changes, without touching the criteria', () => {
    const { api, page } = mount([goldenSet], baseCases);
    page.store.updateLevel(0, 0, { behavior: 'Casi no avanza' });
    expect(page.store.unchangedFromBase()).toBe(false);
    page.start();
    expect(api.confirm).toHaveBeenCalledOnce();
    const body = api.confirm.mock.calls[0][1] as RubricBundleConfirmationInput;
    expect(body.base_rubric_version_id).toBe('p1');
  });

  it('reads the Golden Sets of the course only when the flow starts from a base', () => {
    goldenSetCourseIds.length = 0;
    mount([goldenSet], baseCases);
    expect(goldenSetCourseIds.at(-1)?.()).toBeTruthy();
  });

  it('does not read the Golden Sets when the flow does not start from a base', () => {
    goldenSetCourseIds.length = 0;
    mountFlow({}, {}, [], 'manual');
    expect(goldenSetCourseIds.at(-1)?.()).toBeUndefined();
  });

  it('keeps the levels and starts with blank cases when the base has no Golden Set', () => {
    const { api, page } = mount([], []);
    expect(page.baseCasesMissing()).toBe(true);
    expect(page.store.draft()?.dimensions[0].levels[0].behavior).toBe('No avanza');
    expect(page.store.unchangedFromBase()).toBe(false);
    page.start();
    expect(api.confirm).not.toHaveBeenCalled();
  });
});

describe('AuthoringFlowPageComponent (model for the calibration)', () => {
  let api: Record<string, ReturnType<typeof vi.fn>>;

  /** A scope with two models and no default, to see the choice asked for. */
  const platformScopeOf = (): AuthoringScope => ({
    id: signal('platform').asReadonly(),
    platform: true,
    rubrics: resource({ items: [] }),
    templates: null,
    hubLink: signal(['/admin/institutional-calibration']).asReadonly(),
    models: {
      options: signal([
        { id: 'd1', label: 'anthropic · claude-a' },
        { id: 'd2', label: 'openai · gpt-b' },
      ]),
      defaultId: signal('d1'),
      loading: signal(false),
      failed: signal(false),
      defaultMissing: signal(false),
      manageLink: signal(null),
      reload: vi.fn(),
    },
  });

  const mount = (
    models: CourseCalibrationModels = twoModels,
    scope: AuthoringScope | null = null,
  ): {
    fixture: ComponentFixture<AuthoringFlowPageComponent>;
    page: AuthoringFlowPageComponent;
  } => {
    api = {
      previewPrompt: vi.fn(() =>
        of({ user_prompt: 'Armá', template_version: 'v1', case_count: 3 }),
      ),
      externalTemplate: vi.fn(() =>
        of({ schema_version: 1, instructions_text: 'Instrucciones', json_template: bundle }),
      ),
      validateExternal: vi.fn(() => of({ valid: true, errors: [], bundle })),
      confirm: vi.fn(() =>
        of({
          rubric_version_id: 'p9',
          golden_set_version_id: 'g9',
          calibration_run_id: 'r9',
          state: 'QUEUED',
        }),
      ),
    };
    const fixture = mountFlow(
      api,
      { success: vi.fn() },
      [],
      'external',
      undefined,
      null,
      models,
      scope,
    );
    const page = fixture.componentInstance;
    page.store.setName('Entrega TP2');
    page.store.lockName();
    page.store.editCriterion(0, 'name', 'Claridad');
    page.store.editCriterion(0, 'description', 'Explica con sus palabras qué hace.');
    page.next();
    page.setPasted('{}');
    page.validatePasted();
    page.store.step.set('cases');
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.detectChanges();
    return { fixture, page };
  };

  const picker = (fixture: ComponentFixture<AuthoringFlowPageComponent>): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector('app-calibration-model-select');

  const sentModel = (): string | undefined =>
    (api['confirm'].mock.calls[0][1] as RubricBundleConfirmationInput).deployment_id;

  it('shows the model picker on the cases, on the default model', () => {
    const { fixture, page } = mount();
    expect(picker(fixture)?.textContent).toContain('Modelo para la calibración');
    expect(page.modelId()).toBe('d1');
    expect(page.modelReady()).toBe(true);
  });

  it('sends the default model as deployment_id', () => {
    const { page } = mount();
    page.start();
    expect(sentModel()).toBe('d1');
  });

  it('sends the model the teacher picked', () => {
    const { page } = mount();
    page.modelId.set('d2');
    page.start();
    expect(sentModel()).toBe('d2');
  });

  it('blocks the start, with its reason, when there is no model to use', () => {
    const { fixture, page } = mount({ default_deployment_id: null, items: [] });
    expect(picker(fixture)?.textContent).toContain('No hay un modelo para calibrar');
    page.start();
    expect(api['confirm']).not.toHaveBeenCalled();
    expect(page.modelReady()).toBe(false);
  });

  it('asks to pick a model when the scope has no default', () => {
    const base = platformScopeOf();
    const { fixture, page } = mount(twoModels, {
      ...base,
      models: { ...base.models, defaultId: signal('') },
    });
    expect(page.modelId()).toBe('');
    page.start();
    expect(api['confirm']).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Elegí un modelo para poder iniciar la calibración.',
    );
  });

  type ConfirmCall = [string, { deployment_id?: string }, string];

  it('retries an attempt without answer with its key and its model, even if the model changed', () => {
    const { page } = mount(twoModels);
    api['confirm'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
    page.start();
    page.modelId.set('d2');
    page.start();
    const [first, second] = api['confirm'].mock.calls as ConfirmCall[];
    expect(second[1].deployment_id).toBe('d1');
    expect(second[2]).toBe(first[2]);
  });

  it('uses the new model and a new key after a definite refusal', () => {
    const { page } = mount(twoModels);
    api['confirm'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 422 })));
    page.start();
    page.modelId.set('d2');
    page.start();
    const [first, second] = api['confirm'].mock.calls as ConfirmCall[];
    expect(second[1].deployment_id).toBe('d2');
    expect(second[2]).not.toBe(first[2]);
  });

  it.each([
    [
      'there is no model chosen',
      new HttpErrorResponse({ status: 409, error: { code: 'CALIBRATION_MODEL_NOT_SELECTED' } }),
      'No hay un modelo listo para calibrar',
    ],
    [
      'the provider is unavailable',
      new HttpErrorResponse({ status: 409, error: { code: 'CALIBRATED_PROVIDER_UNAVAILABLE' } }),
      'No hay un modelo listo para calibrar',
    ],
    [
      'the authoring AI is off by policy',
      new HttpErrorResponse({ status: 409, error: { code: 'LLM_FUNCTION_OFF' } }),
      'apagó la IA',
    ],
    [
      'the teacher key is unavailable (a 503 that is not an uncertain result)',
      new HttpErrorResponse({ status: 503, error: { code: 'LLM_TEACHER_KEY_UNAVAILABLE' } }),
      'Tu key no está disponible',
    ],
    [
      'the model is not a valid candidate',
      new HttpErrorResponse({
        status: 422,
        error: { errors: [{ path: 'deployment_id', code: 'INVALID_VALUE', message: 'x' }] },
      }),
      'El modelo elegido no sirve para calibrar',
    ],
  ])('explains it when %s', (_name, failure, text) => {
    const { page } = mount();
    api['confirm'].mockReturnValueOnce(throwError(() => failure));
    page.start();
    expect(page.confirmError()).toContain(text);
    expect(page.store.serverProblems()).toEqual([]);
  });

  describe('for the platform', () => {
    const platformScope = (): AuthoringScope => ({
      id: signal('platform').asReadonly(),
      platform: true,
      rubrics: resource({ items: [] }),
      templates: null,
      hubLink: signal(['/admin/institutional-calibration']).asReadonly(),
      models: {
        options: signal([{ id: 'd1', label: 'anthropic · claude-a' }]),
        defaultId: signal('d1'),
        loading: signal(false),
        failed: signal(false),
        defaultMissing: signal(false),
        manageLink: signal(null),
        reload: vi.fn(),
      },
    });

    it('does not start, and offers to read the models again, when the list could not be read', () => {
      const scope = platformScope();
      const { page } = mount(twoModels, {
        ...scope,
        models: {
          ...scope.models,
          options: signal([]),
          defaultId: signal(''),
          failed: signal(true),
        },
      });
      page.start();
      expect(page.modelBlocked()).toBe(true);
      expect(api['confirm']).not.toHaveBeenCalled();
    });

    it('sends the chosen model as deployment_id in the confirmation', () => {
      const { page } = mount(twoModels, platformScope());
      page.modelId.set('d1');
      page.start();
      expect(api['confirm']).toHaveBeenCalledOnce();
      expect(api['confirm'].mock.calls[0][1]).toMatchObject({ deployment_id: 'd1' });
    });
  });
});
