import { HttpErrorResponse } from '@angular/common/http';
import { computed, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, Mock, vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  fakeHttpResource,
  fakeResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { InstitutionalGoldenSetsService } from '../../../admin/slices/12-golden-set-cases/data-access/institutional-golden-sets.service';
import { CalibrationProfileService } from '../../../admin/slices/12-golden-set-profile/data-access/calibration-profile.service';
import { CalibrationRunsService } from '../../../admin/slices/13-golden-set-runs/data-access/calibration-runs.service';
import { RubricTemplatesService } from '../../../admin/slices/21-rubric-templates/data-access/rubric-templates.service';
import { platformCalibrationScope } from '../../../admin/slices/22-institutional-calibration/data-access/platform-authoring-scope';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import { courseCalibrationScope } from '../../data-access/authoring-scope';
import {
  CalibrationModelsService,
  CourseCalibrationModels,
} from '../../data-access/calibration-models';
import { CalibrationRun, Page, StabilityState } from '../../data-access/calibration.models';

import { CourseRubricPacksService } from '../../data-access/catalogs-api';
import {
  ChallengeCalibrationService,
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
} from '../../data-access/course-calibration-api';
import { GoldenSetCorrectionService } from '../../data-access/golden-set-correction';
import { LaunchCalibrationPageComponent } from './launch-calibration-page.component';

interface FakeResource<T> {
  value: WritableSignal<T | undefined>;
  error: WritableSignal<unknown>;
  isLoading: WritableSignal<boolean>;
  reload: ReturnType<typeof vi.fn>;
}

const resource = <T>(value: T | undefined, error?: unknown): FakeResource<T> => ({
  value: signal(value),
  error: signal(error),
  isLoading: signal(false),
  reload: vi.fn(),
});

const packs = {
  items: [
    {
      id: 'p1',
      name: 'Entrega TP1',
      version: 2,
      state: 'PUBLISHED',
      revision: 1,
      dimensions: [
        { key: 'claridad', label: 'Claridad', criterion: 'x', weight: 100, anchors: null },
      ],
    },
    { id: 'p2', name: 'Parcial 1', version: 1, state: 'PUBLISHED', revision: 1, dimensions: [] },
    { id: 'p3', name: 'Borrador', version: 1, state: 'DRAFT', revision: 1, dimensions: [] },
  ],
};

const sets = {
  items: [
    {
      id: 'g1',
      family_id: 'f',
      name: 'Casos TP1',
      version: 1,
      state: 'PUBLISHED',
      prepared_for_rubric_version_id: 'p1',
      cases: [{ id: 'c1', order: 0 }],
    },
  ],
};

/** Two candidates, the second one by default. */
const twoModels: CourseCalibrationModels = {
  default_deployment_id: 'd2',
  items: [
    { id: 'd1', provider_key: 'anthropic', model_id: 'claude-a' },
    { id: 'd2', provider_key: 'openai', model_id: 'gpt-b' },
  ],
};

/** A start of the course as these fixtures build it: a group of its runs. */
interface StartFixture {
  id: string;
  state: StabilityState;
  created_at?: string;
  mae_spread?: number;
  runs: CalibrationRun[];
}

/** The course history answers with one run per start. */
function runOf(start: StartFixture): CalibrationRun {
  return {
    ...start.runs[0],
    state: start.state === 'RUNNING' ? 'RUNNING' : start.state === 'FAILED' ? 'FAILED' : 'PASSED',
    created_at: start.created_at,
  };
}

function asRuns(
  source: FakeResource<Page<StartFixture>>,
  query: () => { page: number; size: number } | undefined,
): unknown {
  return {
    value: computed(() => {
      const answer = source.value();
      const coordinates = query();
      if (!answer || !coordinates) return undefined;
      const { page, size } = coordinates;
      const start = page * size;
      return {
        items: answer.items.slice(start, start + size).map(runOf),
        page,
        size,
        total_elements: answer.items.length,
      };
    }),
    isLoading: source.isLoading,
    error: source.error,
    reload: source.reload,
  };
}
const history = (ids: string[]): Page<StartFixture> => ({
  items: ids.map(id => ({
    id: `group-${id}`,
    state: 'FAILED',
    created_at: '2026-10-31T12:00:00Z',
    runs: [
      {
        id,
        course_id: 'c1',
        state: 'FAILED',
        rubric_version_id: 'p1',
        golden_set_version_id: 'g1',
        model_deployment_id: 'd1',
        mae_final: 7.4,
        created_at: '2026-10-31T12:00:00Z',
      },
    ],
  })),
});

describe('LaunchCalibrationPageComponent', () => {
  let fixture: ComponentFixture<LaunchCalibrationPageComponent>;
  let page: LaunchCalibrationPageComponent;
  let start: Mock;
  let retire: Mock;
  let historyResource: FakeResource<Page<StartFixture>>;
  let models: FakeResource<CourseCalibrationModels>;
  let termsResource: FakeResource<{ version: string; text: string }>;
  let termsWhen: Mock;
  let metrics: Mock;
  let publishCorrections: Mock;
  let setsResource: FakeResource<typeof sets>;
  let toast: { success: Mock; error: Mock; warning: Mock };
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const create = (
    query: Record<string, string> = {},
    permitted = true,
    modelsValue: CourseCalibrationModels | undefined = twoModels,
    modelsError?: unknown,
    setsValue: typeof sets | null = sets,
  ): void => {
    vi.useFakeTimers();
    start = vi.fn(() => of({ id: 'r9', course_id: 'c1', state: 'QUEUED' }));
    retire = vi.fn(() => of(undefined));
    historyResource = resource(history(['r1', 'r2']));
    models = resource(modelsValue, modelsError);
    metrics = vi.fn(() => of({ run_id: 'r1', metrics: [] }));
    publishCorrections = vi.fn(() => of({ id: 'g2', version: 2 }));
    setsResource = resource(setsValue ?? undefined);
    toast = { success: vi.fn(), error: vi.fn(), warning: vi.fn() };
    termsResource = resource({ version: 'v3', text: 'Tus datos viajan al proveedor.' });
    termsWhen = vi.fn();
    TestBed.configureTestingModule({
      imports: [LaunchCalibrationPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        courseCalibrationScope(),
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: new BehaviorSubject<ParamMap>(convertToParamMap(query)) },
        },
        { provide: ToastService, useValue: toast },
        { provide: PermissionsService, useValue: { can: (): boolean => permitted } },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'c1' }), canWrite: signal(true) },
        },
        { provide: CalibrationModelsService, useValue: { modelsResource: (): unknown => models } },
        {
          provide: FunctionModelsService,
          useValue: {
            personalKeyTermsResource: (when: () => boolean): typeof termsResource => {
              termsWhen.mockImplementation(when);
              return termsResource;
            },
          },
        },
        {
          provide: CourseRubricsService,
          useValue: { templatesResource: (): unknown => resource({ items: [] }) },
        },
        {
          provide: CourseRubricPacksService,
          useValue: { packsResource: (): unknown => resource(packs), retire },
        },
        {
          provide: CourseGoldenSetsService,
          useValue: { goldenSetsResource: (): unknown => setsResource },
        },
        { provide: GoldenSetCorrectionService, useValue: { publishCorrections } },
        {
          provide: CourseCalibrationRunsService,
          useValue: {
            activeResource: (): unknown =>
              resource(undefined, new HttpErrorResponse({ status: 404 })),
            historyResource: (query: () => { page: number; size: number } | undefined): unknown =>
              asRuns(historyResource, query),
            metrics,
            start,
          },
        },
        {
          provide: ChallengeCalibrationService,
          useValue: {
            runResource: (ids: () => { runId: string } | undefined): unknown => {
              const detail = computed(() =>
                historyResource.value()?.items.find(start => start.runs[0].id === ids()?.runId),
              );
              return {
                ...resource<CalibrationRun>(undefined),
                value: computed(() => {
                  const start = detail();
                  return start ? runOf(start) : undefined;
                }),
                error: computed(() =>
                  ids() && historyResource.value() && !detail()
                    ? new HttpErrorResponse({ status: 404 })
                    : undefined,
                ),
              };
            },
          },
        },
      ],
    });
    fixture = TestBed.createComponent(LaunchCalibrationPageComponent);
    page = fixture.componentInstance;
    fixture.detectChanges();
  };

  afterEach(() => vi.useRealTimers());

  describe('choosing and launching', () => {
    beforeEach(() => create());

    it('offers the published rubrics and only the cases prepared for the chosen one', () => {
      expect(page.rubricOptions().map(option => option.label)).toEqual([
        'Entrega TP1 · v2 · Inactiva',
        'Parcial 1 · v1 · Inactiva',
      ]);
      expect(page.casesId()).toBe('g1');
      expect(page.caseOptions()[0].label).toBe('Casos TP1 · v1 · 1 casos');
      page.rubricId.set('p2');
      fixture.detectChanges();
      expect(page.cases()).toEqual([]);
      expect(host().textContent).toContain('Esta rúbrica todavía no tiene casos de prueba.');
    });

    it('starts on the course default model, with no empty choice', () => {
      expect(page.modelId()).toBe('d2');
      const select = host().querySelector<HTMLSelectElement>(
        'app-calibration-model-select select',
      )!;
      expect([...select.options].map(option => option.value)).toEqual(['d1', 'd2']);
    });

    it('launches once per choice with the model, the same key on a retry, and opens the run', () => {
      page.launch();
      expect(start).toHaveBeenCalledWith('c1', 'p1', 'g1', expect.any(String), 'd2');
      expect(toast.success).toHaveBeenCalledWith('Calibración iniciada. Tarda unos minutos.');
      expect(historyResource.reload).toHaveBeenCalled();
      // The history does not list the new run yet: nothing opens and it is not "missing".
      fixture.detectChanges();
      expect(page.detailOpen()).toBe(false);
      expect(page.runNotFound()).toBe(false);
      historyResource.value.set(history(['r9', 'r1', 'r2']));
      fixture.detectChanges();
      expect(page.detailOpen()).toBe(true);
      expect(page.detail()?.id).toBe('r9');

      start.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
      page.launch();
      start.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
      page.launch();
      const [first, second] = start.mock.calls.slice(1).map(call => call[3] as string);
      expect(first).toBe(second);
    });

    it('takes a new key when the model changes after a lost answer', () => {
      start.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
      page.launch();
      page.modelId.set('d1');
      page.launch();
      expect(start.mock.calls[1][4]).toBe('d1');
      expect(start.mock.calls[0][3]).not.toBe(start.mock.calls[1][3]);
    });

    it('explains a known launch error in words', () => {
      start.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { code: 'CALIBRATION_MODEL_NOT_SELECTED' },
            }),
        ),
      );
      page.launch();
      expect(page.launchError()).toContain('No hay un modelo listo para calibrar');
    });

    it('explains a model the server refuses, and reads the models again', () => {
      start.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: {
                status: 422,
                code: 'VALIDATION_ERROR',
                errors: [{ field: 'deployment_id', code: 'VALIDATION_INVALID_VALUE' }],
              },
            }),
        ),
      );
      page.launch();
      expect(page.launchError()).toContain('El modelo elegido no sirve para calibrar');
      expect(models.reload).toHaveBeenCalled();
    });

    it('pages the history 10 at a time and refreshes it while a run is going', async () => {
      historyResource.value.set(history(Array.from({ length: 11 }, (_, index) => `r${index + 1}`)));
      expect(page.rows()).toHaveLength(10);
      const host = fixture.nativeElement as HTMLElement;
      const pager = host.querySelector('.history generic-pagination');
      expect(pager).not.toBeNull();
      const loaded = historyResource.value();
      historyResource.isLoading.set(true);
      historyResource.value.set(undefined);
      page.page.set(1);
      fixture.detectChanges();
      expect(page.firstLoad()).toBe(false);
      expect(page.rows()).toHaveLength(10);
      expect(host.querySelector('.history generic-pagination')).toBe(pager);

      historyResource.value.set(loaded);
      historyResource.isLoading.set(false);
      fixture.detectChanges();
      expect(page.rows()).toHaveLength(1);
      historyResource.reload.mockClear();
      await vi.advanceTimersByTimeAsync(10_000);
      expect(historyResource.reload).not.toHaveBeenCalled();
      page.page.set(0);
      fixture.detectChanges();
      expect(page.rows()[0]).toMatchObject({ status: 'notPassed', difference: '7,4 puntos' });
      historyResource.value.set({
        items: [{ ...history(['r1']).items[0], state: 'RUNNING' }],
      });
      // Entering already asked once for a fresh state; the count here is the polling's.
      historyResource.reload.mockClear();
      await vi.advanceTimersByTimeAsync(10_000);
      expect(historyResource.reload).toHaveBeenCalledTimes(1);
    });

    it('retires the chosen rubric after confirming, and reloads the rubrics', () => {
      page.askRetire();
      expect(page.retirement.open()).toBe(true);
      expect(page.retirement.title()).toContain('Entrega TP1 · v2');
      page.retirement.confirm();
      expect(retire).toHaveBeenCalledWith('c1', 'p1');
      expect(toast.success).toHaveBeenCalled();
    });

    it('says a rubric in use cannot be retired, next to the picker', () => {
      retire.mockReturnValueOnce(
        throwError(
          () => new HttpErrorResponse({ status: 409, error: { code: 'LLM_RESOURCE_IN_USE' } }),
        ),
      );
      page.askRetire();
      page.retirement.confirm();
      fixture.detectChanges();
      expect(host().textContent).toContain('No se puede dar de baja');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('treats a rubric already retired (404) as done, without an error', () => {
      retire.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
      const gone = vi.fn();
      page.askRetire();
      page.retirement.confirm(gone);
      expect(page.retirement.open()).toBe(false);
      expect(page.retirement.conflict()).toBe('');
      expect(gone).toHaveBeenCalledWith('p1');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('relaunches a run with its own model, without asking first', () => {
      page.openRun('r1');
      page.relaunchSelected();
      expect(page.relaunchOpen()).toBe(false);
      expect(start).toHaveBeenCalledWith('c1', 'p1', 'g1', expect.any(String), 'd1');
    });

    it('does not relaunch a run that did not record its model, nor while the models are unread', () => {
      const [group] = history(['r1']).items;
      historyResource.value.set({
        items: [{ ...group, runs: [{ ...group.runs[0], model_deployment_id: undefined }] }],
      });
      page.openRun('r1');
      page.relaunchSelected();
      expect(start).not.toHaveBeenCalled();
      expect(page.launchError()).toContain('no registró con qué modelo');
      historyResource.value.set(history(['r1']));
      models.value.set({ default_deployment_id: null, items: [] });
      page.relaunchSelected();
      expect(start).not.toHaveBeenCalled();
      expect(page.launchError()).toContain('Todavía no se leyeron los modelos');
      expect(toast.warning).toHaveBeenCalledTimes(2);
    });

    it('does not relaunch with another model when the one of the run is no longer offered', () => {
      models.value.set({
        default_deployment_id: 'd2',
        items: twoModels.items.filter(item => item.id !== 'd1'),
      });
      page.openRun('r1');
      page.relaunchSelected();
      expect(start).not.toHaveBeenCalled();
      expect(page.relaunchOpen()).toBe(false);
      expect(page.launchError()).toContain('ya no se ofrece');
      expect(toast.warning).toHaveBeenCalledOnce();
    });
  });

  it('does not say a rubric has no cases while the cases are still being read', () => {
    create({}, true, twoModels, undefined, null);
    expect(page.casesRead()).toBe(false);
    expect(host().textContent).not.toContain('Esta rúbrica todavía no tiene casos de prueba.');
  });

  it('keeps the launch off when the models could not be read, and retries on demand', () => {
    create({}, true, undefined, new HttpErrorResponse({ status: 503 }));
    expect(page.modelReady()).toBe(false);
    page.launch();
    expect(start).not.toHaveBeenCalled();
    expect(host().textContent).toContain('No se pudieron leer los modelos disponibles.');
  });

  it('keeps the launch off when there is no model', () => {
    create({}, true, { default_deployment_id: null, items: [] });
    page.launch();
    expect(start).not.toHaveBeenCalled();
    expect(host().textContent).toContain('No hay un modelo para calibrar');
  });

  it('labels each model with where it comes from and starts on the one assigned to the course', () => {
    create({}, true, {
      default_deployment_id: 'd1',
      items: [
        { id: 'd1', provider_key: 'anthropic', model_id: 'claude-a', source: 'COURSE_ASSIGNED' },
        { id: 'd2', provider_key: 'openai', model_id: 'gpt-b', source: 'PLATFORM_ACTIVE' },
        { id: 'd3', provider_key: 'groq', model_id: 'llama', source: 'CANDIDATE' },
      ],
    });
    expect(page.modelId()).toBe('d1');
    expect(page.models.options().map(option => option.label)).toEqual([
      'Evaluador 1 — asignado al curso',
      'Evaluador 2 — en uso en tu organización',
      'Evaluador 3 — candidato',
    ]);
    expect(page.models.defaultMissing()).toBe(false);
    expect(page.models.manageLink()).toEqual(['/courses', 'c1', 'ai-consumption', 'models']);
  });

  it('does not preselect another model when the course model is not listed, and does not launch', () => {
    // An older back lists only the candidates; the course model travels as the default only.
    create({}, true, { default_deployment_id: 'assigned', items: twoModels.items });
    expect(page.models.defaultMissing()).toBe(true);
    expect(page.modelId()).toBe('');
    expect(page.modelReady()).toBe(false);
    page.launch();
    expect(start).not.toHaveBeenCalled();
    expect(host().textContent).toContain(
      'El modelo del curso no está disponible para calibrar todavía.',
    );
    page.modelId.set('d1');
    page.launch();
    expect(start).toHaveBeenCalledWith('c1', 'p1', 'g1', expect.any(String), 'd1');
  });

  it('shows the failure of each list on its own, with its own retry, and the rest stays', () => {
    create();
    const rubrics = page.scope.rubrics as unknown as FakeResource<unknown>;
    rubrics.error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(host().textContent).toContain('No se pudieron leer las rúbricas.');
    expect(host().textContent).not.toContain('No se pudieron leer los casos de prueba.');
    // The history and the model picker still show.
    expect(host().querySelector('app-calibration-model-select select')).not.toBeNull();
    const retry = [...host().querySelectorAll('generic-callout button')].find(
      button => button.textContent?.trim() === 'Reintentar',
    ) as HTMLButtonElement;
    retry.click();
    expect(rubrics.reload).toHaveBeenCalledTimes(1);

    rubrics.error.set(undefined);
    setsResource.error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(host().textContent).toContain('No se pudieron leer los casos de prueba.');
    expect(host().textContent).not.toContain('No se pudieron leer las rúbricas.');
  });

  it('goes back to the first page when the history page size changes', () => {
    create();
    const ids = Array.from({ length: 25 }, (_, index) => `r${index + 1}`);
    historyResource.value.set(history(ids));

    page.page.set(2);
    fixture.detectChanges();
    expect(page.rows()).toHaveLength(5);
    page.pageSize.set(20);
    fixture.detectChanges();
    expect(page.page()).toBe(0);
    expect(page.rows()).toHaveLength(20);
  });

  it('keeps the launch and the retire off and says why without permission', () => {
    create({}, false);
    expect(page.canLaunch()).toBe(false);
    expect(host().textContent).toContain(
      'Podés ver el historial, pero no lanzar calibraciones en este curso.',
    );
    expect(host().textContent).not.toContain('Dar de baja');
  });

  it('opens the run of ?run= when it is on the page on display', () => {
    create({ run: 'r2' });
    expect(page.detailOpen()).toBe(true);
    expect(page.detail()?.id).toBe('r2');
    expect(page.detail()?.status).toBe('notPassed');
    expect(page.detail()?.criteria).toEqual(['Claridad']);
  });

  it('finds a deep-linked run on another page of the history', () => {
    create();
    const old = history(['old']).items[0];
    historyResource.value.set({
      items: [...history(Array.from({ length: 10 }, (_, index) => `${index + 1}`)).items, old],
    });
    page.openRun('old');
    fixture.detectChanges();
    expect(page.detail()?.id).toBe('old');
    expect(page.rows()).toHaveLength(10);
  });

  it('speaks of the difference in singular when it rounds to 1', () => {
    create();
    const single = history(['a']).items[0];
    single.runs[0].mae_final = 1;
    historyResource.value.set({ items: [single] });
    fixture.detectChanges();
    expect(page.rows()[0]['difference']).toContain('punto');
    expect(page.rows()[0]['difference']).not.toContain('puntos');
  });

  it('keeps polling a running group after a failed refresh', async () => {
    create();
    historyResource.value.set({ items: [{ ...history(['r1']).items[0], state: 'RUNNING' }] });
    fixture.detectChanges();
    historyResource.value.set(undefined);
    historyResource.error.set(new HttpErrorResponse({ status: 503 }));
    fixture.detectChanges();
    await vi.advanceTimersByTimeAsync(10_000);
    expect(historyResource.reload).toHaveBeenCalled();
  });

  it('says so only when the run is absent from a successfully loaded collection', () => {
    create({ run: 'missing' });
    expect(page.runNotFound()).toBe(true);
    expect(page.detailOpen()).toBe(false);
  });

  it('gives up waiting for a launched run that the history never lists', async () => {
    create();
    page.launch();
    await vi.advanceTimersByTimeAsync(80_000);
    const reloads = historyResource.reload.mock.calls.length;
    await vi.advanceTimersByTimeAsync(100_000);
    expect(historyResource.reload.mock.calls.length).toBe(reloads);
    expect(page.detailOpen()).toBe(false);
  });

  it('shows no difference while a start has none yet', () => {
    create();
    const running: StartFixture = { ...history(['a']).items[0], state: 'RUNNING' };
    running.runs = [{ ...running.runs[0], state: 'RUNNING', mae_final: undefined }];
    const partial = history(['b']).items[0];
    partial.runs[0] = { ...partial.runs[0], mae_final: undefined };
    historyResource.value.set({ items: [running, partial] });
    expect(page.rows().map(row => row['difference'])).toEqual(['—', '—']);
  });

  describe('modifying the scores', () => {
    /** Two criteria of one case: the teacher said 80 and 70, the AI 62 and 71. */
    const NUMBERS = {
      run_id: 'r1',
      metrics: [
        {
          run_id: 'r1',
          case_id: 'c1',
          dimension: 'claridad',
          human_score: 80,
          model_score: 62,
          absolute_error: 18,
          threshold: 10,
        },
        {
          run_id: 'r1',
          case_id: 'c1',
          dimension: 'autonomia',
          human_score: 70,
          model_score: 71,
          absolute_error: 1,
          threshold: 10,
        },
      ],
    };
    const CORRECTION = {
      case_id: 'c1',
      dimension: 'claridad',
      from: 80,
      to: 62,
      reason: 'Ajustado tras la calibración',
    };

    beforeEach(() => {
      create();
      metrics.mockReturnValue(of(NUMBERS));
      page.openRun('r1');
      fixture.detectChanges();
    });

    it('lists the scores of the last ended run, case by case and criterion', () => {
      expect(page.editRows()).toEqual([
        {
          key: 'c1|claridad',
          caseId: 'c1',
          caseLabel: 'Caso 1',
          dimension: 'claridad',
          criterion: 'Claridad',
          evaluator: 62,
          original: 80,
        },
        {
          key: 'c1|autonomia',
          caseId: 'c1',
          caseLabel: 'Caso 1',
          dimension: 'autonomia',
          criterion: 'Sin nombre',
          evaluator: 71,
          original: 70,
        },
      ]);
      expect(page.editPosition()).toEqual({ n: 1, total: 1 });
      expect(page.canEditScores()).toBe(true);
      expect(page.editNote()).toBe('');
    });

    it('saves the changed scores as the next version of the cases and launches with it', () => {
      page.acceptEdits({ 'c1|claridad': 62 });
      page.launchEdits([CORRECTION]);

      expect(publishCorrections).toHaveBeenCalledWith('c1', 'g1', [CORRECTION]);
      // The new version of the cases, and the model the run used.
      expect(start).toHaveBeenCalledWith('c1', 'p1', 'g2', expect.any(String), 'd1');
      expect(toast.success).toHaveBeenCalledWith(
        'Se guardaron los puntajes y se lanzó la calibración.',
      );
      expect(page.acceptedEdits()).toEqual({});
      expect(page.launchingEdits()).toBe(false);
      expect(page.editsFailure()).toBeNull();
      expect(setsResource.reload).toHaveBeenCalled();
    });

    it('never sends two launches at once', () => {
      const pending = new Subject<{ id: string; version: number }>();
      publishCorrections.mockReturnValueOnce(pending);
      page.launchEdits([CORRECTION]);
      page.launchEdits([CORRECTION]);
      expect(publishCorrections).toHaveBeenCalledTimes(1);
      expect(page.launchingEdits()).toBe(true);
      pending.complete();
    });

    it('keeps the scores and says nothing was saved when publishing fails', () => {
      publishCorrections.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      page.acceptEdits({ 'c1|claridad': 62 });
      page.launchEdits([CORRECTION]);

      expect(start).not.toHaveBeenCalled();
      expect(page.editsFailure()?.kind).toBe('publish');
      expect(page.acceptedEdits()).toEqual({ 'c1|claridad': 62 });
      expect(page.launchingEdits()).toBe(false);
    });

    it('tries only the launch again when the cases were saved and the launch failed', () => {
      start.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
      page.acceptEdits({ 'c1|claridad': 62 });
      page.launchEdits([CORRECTION]);

      expect(page.editsFailure()).toMatchObject({ kind: 'launch', version: 2 });
      expect(page.acceptedEdits()).toEqual({ 'c1|claridad': 62 });

      page.retryEditsLaunch();
      expect(publishCorrections).toHaveBeenCalledTimes(1);
      expect(start).toHaveBeenCalledTimes(2);
      expect(start.mock.calls[1][2]).toBe('g2');
      expect(page.editsFailure()).toBeNull();
      expect(page.acceptedEdits()).toEqual({});
    });

    it('keeps the retry of a failed launch while the history is reloading', () => {
      start.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
      page.acceptEdits({ 'c1|claridad': 62 });
      page.launchEdits([CORRECTION]);
      historyResource.value.set(undefined);
      fixture.detectChanges();
      historyResource.value.set(history(['r1']));
      fixture.detectChanges();

      page.retryEditsLaunch();
      expect(publishCorrections).toHaveBeenCalledTimes(1);
      expect(start).toHaveBeenCalledTimes(2);
    });

    it('does not launch with another model when the one of the run is gone', () => {
      models.value.set({ default_deployment_id: 'd2', items: [{ id: 'd2', model_id: 'gpt-b' }] });
      page.launchEdits([CORRECTION]);
      expect(publishCorrections).not.toHaveBeenCalled();
      expect(start).not.toHaveBeenCalled();
    });

    it('says why the scores cannot be modified once newer cases exist', () => {
      setsResource.value.set({
        items: [
          ...sets.items,
          { ...sets.items[0], id: 'g2', version: 2, cases: [{ id: 'c1', order: 0 }] },
        ],
      });
      expect(page.editNote()).toContain('Hay casos más nuevos');
    });

    it('asks before leaving with scores modified and not launched', async () => {
      expect(page.canLeave()).toBe(true);
      page.acceptEdits({ 'c1|claridad': 62 });
      const answer = page.canLeave() as Promise<boolean>;
      expect(page.discardOpen()).toBe(true);
      page.answerDiscard(false);
      await expect(answer).resolves.toBe(false);
      const again = page.canLeave() as Promise<boolean>;
      page.answerDiscard(true);
      await expect(again).resolves.toBe(true);
      expect(page.discardOpen()).toBe(false);
    });

    it('also asks when the editor holds a draft nobody accepted', () => {
      page.editorDirty.set(true);
      expect(page.pendingEdits()).toBe(true);
      expect(page.canLeave()).toBeInstanceOf(Promise);
    });

    it('asks before another start replaces the scores being modified', async () => {
      page.acceptEdits({ 'c1|claridad': 62 });
      historyResource.value.set(history(['r1', 'r2']));
      page.openRun('r2');
      expect(page.discardOpen()).toBe(true);
      expect(page.selectedId()).toBe('r1');
      page.answerDiscard(true);
      await Promise.resolve();
      expect(page.selectedId()).toBe('r2');
    });

    it('asks the browser before the tab closes with scores not launched', () => {
      const clean = new Event('beforeunload', { cancelable: true });
      page.onBeforeUnload(clean);
      expect(clean.defaultPrevented).toBe(false);
      page.acceptEdits({ 'c1|claridad': 62 });
      const dirty = new Event('beforeunload', { cancelable: true });
      page.onBeforeUnload(dirty);
      expect(dirty.defaultPrevented).toBe(true);
    });
  });

  describe('run numbers', () => {
    // Every start is one run now (the course has no groups of runs).
    const open = (): void => {
      historyResource.value.set(history(['a']));
      page.openRun('a');
      fixture.detectChanges();
    };

    it('asks once per finished run, even when the history refreshes', () => {
      create();
      open();
      historyResource.value.set({ items: [...historyResource.value()!.items] });
      fixture.detectChanges();
      expect(metrics).toHaveBeenCalledTimes(1);
    });

    it('leaves the effect out of the detail when the run did not measure it', () => {
      create();
      open();
      expect(page.detail()?.runs?.[0].effect).toBeNull();
    });

    it('hands the effect of the package to the detail of the run', () => {
      create();
      metrics.mockImplementation(() =>
        of({
          run_id: 'a',
          metrics: [],
          effect: {
            with: { distance: 3, level_agreement: 0.75 },
            without: { distance: 8.5 },
            difference: -5.5,
            verdict: 'ACERCA',
          },
        }),
      );
      open();

      const effect = page.detail()?.runs?.[0].effect;
      expect(effect?.verdict).toBe('ACERCA');
      expect(effect?.warns).toBe(false);
      expect(effect?.gain).toBe(5.5);
      expect(effect?.withoutPackage.agreementPercent).toBeNull();
    });

    it('does not ask again on its own after a failure, only on retry', () => {
      create();
      metrics.mockImplementation(() => throwError(() => new HttpErrorResponse({ status: 500 })));
      open();
      expect(page.metricsError()).toBe(true);
      historyResource.value.set({ items: [...historyResource.value()!.items] });
      fixture.detectChanges();
      expect(metrics).toHaveBeenCalledTimes(1);

      metrics.mockImplementation(() => of({ run_id: 'a', metrics: [] }));
      page.retryMetrics();
      fixture.detectChanges();
      expect(metrics).toHaveBeenCalledTimes(2);
      expect(page.metricsError()).toBe(false);
    });
  });

  describe('Calibrar con mi key', () => {
    const withPersonal: CourseCalibrationModels = {
      default_deployment_id: 'd2',
      items: [
        ...twoModels.items,
        { id: 'pk1', provider_key: 'groq', model_id: 'llama', source: 'PERSONAL_KEY' },
      ],
    };
    const section = (): HTMLElement | null =>
      host().querySelector('app-calibrate-with-key section');
    const acceptTerms = (): void => {
      host()
        .querySelector<HTMLInputElement>('app-calibrate-with-key generic-checkbox input')
        ?.click();
      fixture.detectChanges();
    };
    const keyButton = (): HTMLButtonElement =>
      host().querySelector<HTMLButtonElement>(
        'app-calibrate-with-key .actions generic-button button',
      )!;

    it('doesNotShowTheOptionNorReadTheTermsWithoutPersonalKeys', () => {
      create();

      expect(section()).toBeNull();
      expect(page.personalOptions()).toEqual([]);
      expect(termsWhen()).toBe(false);
    });

    it('keepsThePersonalModelsOutOfThePlatformPicker', () => {
      create({}, true, withPersonal);

      expect(page.models.options().map(option => option.id)).toEqual(['d1', 'd2']);
      expect(page.personalOptions().map(option => option.id)).toEqual(['pk1']);
      expect(section()).not.toBeNull();
      expect(termsWhen()).toBe(true);
    });

    it('startsTheRunWithFundingTeacherKey_theModelOfTheKeyAndTheAcceptedTerms', () => {
      create({}, true, withPersonal);
      expect(keyButton().disabled).toBe(true);

      acceptTerms();
      keyButton().click();

      expect(start).toHaveBeenCalledTimes(1);
      expect(start).toHaveBeenCalledWith('c1', 'p1', 'g1', expect.any(String), 'pk1', {
        personalDeploymentId: 'pk1',
        acceptTermsVersion: 'v3',
      });
      expect(toast.success).toHaveBeenCalledWith('Calibración iniciada. Tarda unos minutos.');
      expect(page.launchingWithKey()).toBe(false);
    });

    it('doesNotStartWithKeyWhenTheModelIsNotOneOfTheTeacherKeys', () => {
      create({}, true, withPersonal);

      page.launchWithKey({ personalDeploymentId: 'd1', acceptTermsVersion: 'v3' });

      expect(start).not.toHaveBeenCalled();
    });

    it('asksForTheTermsAgainWhenTheServerRefusesThemAndReadsThemAgain', () => {
      create({}, true, withPersonal);
      start.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: { code: 'LLM_PERSONAL_KEY_TERMS_REQUIRED' },
            }),
        ),
      );
      acceptTerms();

      keyButton().click();
      fixture.detectChanges();

      expect(page.termsRefused()).toBe(true);
      expect(termsResource.reload).toHaveBeenCalled();
      expect(host().textContent).toContain('Tenés que aceptar los términos');
      expect(keyButton().disabled).toBe(true);
    });

    it('theNormalLaunchKeepsItsFiveArgumentsAndNoFunding', () => {
      create({}, true, withPersonal);

      page.launch();

      expect(start).toHaveBeenCalledWith('c1', 'p1', 'g1', expect.any(String), 'd2');
    });
  });
});

// ---- The admin: the same screen over the platform scope ------------------------------------

const TEMPLATES = [
  {
    id: 't1',
    name: 'Institucional',
    version: 2,
    state: 'PUBLISHED',
    dimensions: [
      { key: 'CLARITY', label: 'Claridad' },
      { key: 'AUTONOMY', label: 'Autonomía' },
    ],
  },
  { id: 't2', name: 'Borrador', version: 1, state: 'DRAFT', dimensions: [] },
  { id: 't3', name: 'Otra', version: 1, state: 'PUBLISHED', dimensions: [] },
];
const SETS = [
  { id: 'g1', name: 'Casos base', version: 1, state: 'PUBLISHED', cases: [{}, {}] },
  { id: 'g2', name: 'Casos nuevos', version: 2, state: 'PUBLISHED', cases: [{}] },
];
const platformRun = (
  id: string,
  state: string,
  extra: Record<string, unknown> = {},
): Record<string, unknown> => ({
  id,
  state,
  rubric_version_id: 't1',
  golden_set_version_id: 'g1',
  model_deployment_id: 'd1',
  created_at: '2026-10-30T12:00:00Z',
  ...extra,
});

describe('LaunchCalibrationPageComponent (platform)', () => {
  let fixture: ComponentFixture<LaunchCalibrationPageComponent>;
  let page: LaunchCalibrationPageComponent;
  let runs: Record<string, Mock | (() => unknown)>;
  let profileApi: { configure: Mock; profileResource: () => unknown };
  let profile: ReturnType<typeof fakeHttpResource<unknown>>;
  let calls: string[];

  const WRITER = ['startInstitutionalCalibration', 'authorInstitutionalRubric'];

  function render(history: unknown[] = [], allowed: readonly string[] = WRITER): HTMLElement {
    calls = [];
    runs = {
      runsResource: (query?: () => { page: number; size: number } | undefined): unknown => ({
        ...fakeHttpResource<unknown>(undefined),
        hasValue: () => !!query?.(),
        value: computed(() => {
          const page = query?.();
          if (!page) return undefined;
          const start = page.page * page.size;
          return { items: history.slice(start, start + page.size), total: history.length };
        }),
      }),
      runResource: (runId?: () => string | null): unknown => ({
        ...fakeHttpResource<unknown>(undefined),
        hasValue: () => !!runId?.(),
        value: computed(
          () => history.find(run => (run as { id: string }).id === runId?.()) ?? null,
        ),
      }),
      run: vi.fn(() =>
        of({
          ...platformRun('r1', 'PASSED'),
          errors_by_dimension: { CLARITY: 1.24, AUTONOMY: 3.1 },
          evaluator_promotion: { state: 'PROMOTED' },
        }),
      ),
      candidatesResource: (): unknown =>
        fakeHttpResource<unknown>({
          items: [
            { id: 'd1', credential_name: 'Anthropic', model_id: 'claude-sonnet-5-5' },
            { id: 'd2', credential_name: 'Groq', model_id: 'llama' },
          ],
        }),
      calibrationTargetResource: (): unknown => fakeHttpResource<unknown>({ id: 'd1' }),
      activeEvaluatorResource: (): unknown => fakeHttpResource<unknown>(null),
      metrics: vi.fn(() => of([])),
      startRun: vi.fn(() => {
        calls.push('start');
        return of(platformRun('r9', 'QUEUED'));
      }),
      selectForCalibration: vi.fn(() => {
        calls.push('select');
        return of(null);
      }),
    };
    profile = fakeHttpResource<unknown>({ rubric_version_id: 't1', golden_set_version_id: 'g1' });
    profileApi = {
      profileResource: (): unknown => profile,
      configure: vi.fn(() => {
        calls.push('profile');
        return of(undefined);
      }),
    };
    TestBed.configureTestingModule({
      imports: [LaunchCalibrationPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideRouter([]),
        platformCalibrationScope(),
        {
          provide: PermissionsService,
          useValue: { can: (name: string): boolean => allowed.includes(name) },
        },
        { provide: CalibrationRunsService, useValue: runs },
        { provide: CalibrationProfileService, useValue: profileApi },
        {
          provide: RubricTemplatesService,
          useValue: {
            templatesResource: (): unknown => fakeResource({ items: TEMPLATES }),
            retire: vi.fn(() => of(undefined)),
          },
        },
        {
          provide: InstitutionalGoldenSetsService,
          useValue: { goldenSetsResource: (): unknown => fakeResource({ items: SETS }) },
        },
      ],
    });
    fixture = TestBed.createComponent(LaunchCalibrationPageComponent);
    page = fixture.componentInstance;
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => vi.restoreAllMocks());

  it('offers the published templates and cases and starts on the saved profile and target', () => {
    render();

    expect(page.rubricOptions().map(option => option.value)).toEqual(['t1', 't3']);
    expect(page.caseOptions().map(option => option.label)).toEqual([
      'Casos nuevos · v2 · 1 casos',
      'Casos base · v1 · 2 casos',
    ]);
    expect([page.rubricId(), page.modelId()]).toEqual(['t1', 'd1']);
  });

  it('launches with the chosen model and never selects it as the global target', () => {
    render();
    page.casesId.set('g1');
    page.modelId.set('d2');

    page.launch();

    expect(runs['startRun']).toHaveBeenCalledWith('d2', expect.any(String));
    expect(runs['selectForCalibration']).not.toHaveBeenCalled();
    expect(calls).toEqual(['start']);
  });

  it('links to the platform history from the start, and to the follow-up of the run it launched', () => {
    const host = render();
    const history = host.querySelector('a[href$="/history"]');
    expect(history?.textContent).toContain('Ver el historial de plataforma');
    expect(host.querySelector('a[href*="/runs/"]')).toBeNull();

    page.casesId.set('g1');
    page.launch();
    fixture.detectChanges();

    const follow = host.querySelector('a[href$="/runs/r9"]');
    expect(follow?.textContent).toContain('Seguir la corrida');
  });

  it('shows no follow-up link when the launch failed', () => {
    const host = render();
    (runs['startRun'] as Mock).mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    page.casesId.set('g1');
    page.launch();
    fixture.detectChanges();
    expect(page.launchedRunLink()).toBeNull();
    expect(host.querySelector('a[href*="/runs/"]')).toBeNull();
  });

  it('starts on the cases of the saved profile, not on a newer set, and does not rewrite it', () => {
    render();

    expect(page.rubricId()).toBe('t1');
    expect(page.casesId()).toBe('g1');

    page.launch();

    expect(profileApi.configure).not.toHaveBeenCalled();
    expect(calls).toEqual(['start']);
  });

  it('does not launch while the current profile could not be read, and reads it again on retry', () => {
    render();
    profile.error.set(new HttpErrorResponse({ status: 500 }));

    expect(page.profileUnknown()).toBe(true);
    page.launch();
    expect(profileApi.configure).not.toHaveBeenCalled();
    expect(runs['startRun']).not.toHaveBeenCalled();

    page.retryProfile();
    expect(profile.reload).toHaveBeenCalled();
  });

  it('saves the profile first when the admin changed it', () => {
    render();
    page.rubricId.set('t3');

    page.launch();

    expect(profileApi.configure).toHaveBeenCalledWith({
      rubricVersionId: 't3',
      goldenSetVersionId: 'g2',
    });
    expect(calls).toEqual(['profile', 'start']);
  });

  it('tells a read-only admin, disables the actions and never calls the back', () => {
    const host = render([platformRun('r1', 'PASSED')], ['authorInstitutionalRubric']);

    expect(host.textContent).toContain('puede ver las calibraciones de tu organización');
    page.launch();
    page.openRun('r1');
    page.relaunchSelected();

    expect(calls).toEqual([]);
    expect(page.relaunchOpen()).toBe(false);
  });

  it('asks before relaunching an old run: it changes the platform profile', () => {
    render([platformRun('r1', 'FAILED', { failure_code: 'PROVIDER_UNAVAILABLE' })]);
    page.openRun('r1');
    page.relaunchSelected();
    expect(page.relaunchOpen()).toBe(true);
    expect(calls).toEqual([]);
    page.confirmRelaunch();
    expect(runs['startRun']).toHaveBeenCalledWith('d1', expect.any(String));
  });

  it('explains a refused launch in plain words', () => {
    render();
    (runs['startRun'] as Mock).mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 422,
            error: { code: 'CALIBRATION_VERSIONS_NOT_PUBLISHED' },
          }),
      ),
    );

    page.launch();

    expect(page.launchError()).toContain('ya no están publicados');
  });

  it('polls a queued institutional run on the visible history page', () => {
    const history = Array.from({ length: 11 }, (_, index) =>
      platformRun(`r${index + 1}`, index === 0 ? 'QUEUED' : 'PASSED'),
    );
    render(history);
    expect(page.groups.shouldPoll()).toBe(true);

    page.page.set(1);
    fixture.detectChanges();

    expect(page.rows().map(row => row['id'])).toEqual(['r11']);
    expect(page.groups.shouldPoll()).toBe(false);
  });

  it('pages the history by ten and opens a run with its error per criterion', () => {
    const history = Array.from({ length: 12 }, (_, index) =>
      platformRun(`r${index + 1}`, 'PASSED', { mae_final: 2.4 }),
    );
    render(history);

    expect(page.rows()).toHaveLength(10);
    expect(page.rows()[0]['rubric']).toBe('Institucional · v2');
    // 12:00 UTC is 09:00 in Córdoba, with the day and the year of SYS-03 and a 24-hour clock
    expect(page.rows()[0]['date']).toBe('30/10/2026 09:00');
    page.openRun('r1');
    fixture.detectChanges();
    // One institutional run, with its error per criterion.
    expect(page.detail()?.runs?.[0]?.byCriterion).toEqual([
      { key: 'AUTONOMY', points: 3.1, name: 'Autonomía' },
      { key: 'CLARITY', points: 1.2, name: 'Claridad' },
    ]);
    expect(page.activateNote()).toContain('evaluador de todos los cursos');
  });
});
