import { AdminCourseCatalogService } from '../../../admin/data-access/admin-course-catalog.service';
import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import {
  FakeResource,
  fakeHttpResource,
  fakeResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { GROQ_CARD } from '../../../admin/slices/09-llm-providers/data-access/llm-provider.fixture';
import {
  DiscoveredModel,
  ProviderCard,
} from '../../../admin/slices/09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import {
  CourseAssignment,
  CourseDeployment,
  EmbeddingReindexEstimate,
  PersonalKeyActivation,
  PersonalKeyActivationOptions,
  PersonalKeyTerms,
} from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import {
  PracticalGraderModel,
  PracticalGraderModelsAnswer,
} from '../../../admin/slices/10-llm-models/data-access/practical-grader-models.models';
import { PracticalGraderModelsService } from '../../../admin/slices/10-llm-models/data-access/practical-grader-models.service';
import { LlmFunctionCardComponent } from '../../../admin/slices/10-llm-models/ui/llm-function-card/llm-function-card.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import { CourseAiFunction } from '../../data-access/personal-key-row.models';
import { CourseAiPanelComponent } from './course-ai-panel.component';

const MY_KEY: ProviderCard = {
  ...GROQ_CARD,
  id: 'k1',
  displayName: 'Mi Groq',
  models: [
    { id: 'd1', modelId: 'llama-3.3-70b-versatile', kind: 'chat' },
    { id: 'e1', modelId: 'nomic-embed', kind: 'embedding' },
  ],
};

const OPTIONS: PersonalKeyActivationOptions = { acceptTermsVersion: 'v1' };

describe('CourseAiPanelComponent', () => {
  let fixture: ComponentFixture<CourseAiPanelComponent>;
  let panel: CourseAiPanelComponent;
  let deployments: FakeResource<readonly CourseDeployment[]>;
  let activations: FakeResource<readonly PersonalKeyActivation[]>;
  let cards: FakeResource<readonly ProviderCard[]>;
  let assignments: FakeResource<readonly CourseAssignment[]>;
  let aiFunctions: FakeResource<readonly CourseAiFunction[]>;
  let terms: FakeResource<PersonalKeyTerms | undefined>;
  let estimate: FakeResource<EmbeddingReindexEstimate | undefined>;
  let roles: string[];
  let providers: Record<string, ReturnType<typeof vi.fn>>;
  let models: Record<string, ReturnType<typeof vi.fn>>;
  let graderModels: ReturnType<typeof fakeHttpResource<PracticalGraderModelsAnswer>>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let cohort: ReturnType<typeof signal<CourseCohortDetail | null>>;

  beforeEach(() => {
    roles = ['PROFESSOR'];
    cohort = signal<CourseCohortDetail | null>(null);
  });

  function render(
    keys: readonly ProviderCard[] = [MY_KEY],
    current: readonly PersonalKeyActivation[] = [],
    test?: () => Observable<unknown>,
    functions: readonly CourseAiFunction[] = [],
    admittedForGrading: readonly PracticalGraderModel[] = [],
  ): HTMLElement {
    graderModels = fakeHttpResource<PracticalGraderModelsAnswer>(admittedForGrading);
    activations = fakeResource<readonly PersonalKeyActivation[]>(current);
    aiFunctions = fakeResource<readonly CourseAiFunction[]>(functions);
    cards = fakeResource<readonly ProviderCard[]>(keys);
    terms = fakeResource<PersonalKeyTerms | undefined>({ version: 'v1', text: 'Terms' });
    estimate = fakeResource<EmbeddingReindexEstimate | undefined>({
      chunksToReindex: 1200,
      currentModel: 'onnx-local:bge-small',
    });
    assignments = fakeResource<readonly CourseAssignment[]>([]);
    deployments = fakeResource<readonly CourseDeployment[]>([]);
    providers = {
      cardsResource: vi.fn(() => cards),
      testExisting: vi.fn(
        test ??
          ((): Observable<unknown> =>
            of({
              latencyMs: 10,
              models: [{ modelId: 'llama-3.1-8b-instant', displayName: 'x', kind: 'chat' }],
            })),
      ),
      registerModel: vi.fn(() => of({ id: 'd9', modelId: 'llama-3.1-8b-instant', kind: 'chat' })),
    };
    models = {
      courseAssignmentsResource: vi.fn(() => assignments),
      courseDeploymentsResource: vi.fn(() => deployments),
      personalKeysResource: vi.fn(() => activations),
      courseAiFunctionsResource: vi.fn(() => aiFunctions),
      // The function card (admin slice) reads course exceptions only in its admin drawer.
      coursePoliciesResource: vi.fn(() => ({
        value: (): never[] => [],
        error: (): undefined => undefined,
        isLoading: (): boolean => false,
        reload: vi.fn(),
      })),
      personalKeyTermsResource: vi.fn(() => terms),
      embeddingReindexEstimateResource: vi.fn(() => estimate),
      updatePersonalKeyStudentCap: vi.fn(() => of({})),
      activatePersonalKey: vi.fn(() => of({})),
      deactivatePersonalKey: vi.fn(() => of(undefined)),
      probePersonalKey: vi.fn(() => of({})),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [CourseAiPanelComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: LlmProvidersService, useValue: providers },
        { provide: FunctionModelsService, useValue: models },
        {
          provide: PracticalGraderModelsService,
          useValue: { courseResource: vi.fn(() => graderModels) },
        },
        // The function card reads the admin course catalog only for course exceptions.
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: () => [], ensureLoaded: vi.fn() },
        },
        { provide: ToastService, useValue: toast },
        { provide: CohortContextFacade, useValue: { cohort } },
        {
          provide: TokenStoreService,
          useValue: {
            hasAnyRole: (allowed: string[]): boolean => allowed.some(r => roles.includes(r)),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(CourseAiPanelComponent);
    panel = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
    TestBed.tick();
    return fixture.nativeElement as HTMLElement;
  }

  /** Opens the drawer of the tutor and the theory generator cards, where the key controls live. */
  function openKeyDrawers(): void {
    for (const card of fixture.debugElement.queryAll(By.directive(LlmFunctionCardComponent))) {
      const instance = card.componentInstance as LlmFunctionCardComponent;
      if (instance.drawerExtra()) {
        instance.drawerOpen.set(true);
      }
    }
    fixture.detectChanges();
  }

  it('offersOnlyChatModelsOfMyKeys_andSaysEveryUseRunsOnThePlatform', () => {
    const host = render();

    expect((providers['cardsResource'].mock.calls[0][0] as () => unknown)()).toEqual({
      kind: 'mine',
    });
    expect(panel.options().map(option => option.label)).toEqual([
      'Mi Groq · llama-3.3-70b-versatile',
      'Mi Groq · llama-3.1-8b-instant',
    ]);
    expect(panel.rows().map(row => row.state)).toEqual(Array(10).fill('platform'));
    openKeyDrawers();
    expect(host.textContent).toContain('Generador teóricos');
    expect(host.textContent).toContain('Tutor');
    expect(host.textContent).toContain('Usa la IA de la organización.');
  });

  it('leavesTheLocalOnnxKeyOutOfTheSelectors_evenWithAModelItCallsChat', () => {
    const onnx: ProviderCard = {
      ...GROQ_CARD,
      id: 'k2',
      providerKey: 'onnx-local',
      displayName: 'Local ONNX',
      configuration: {},
      models: [{ id: 'o1', modelId: 'onnx-chat', kind: 'chat' }],
    };
    render([MY_KEY, onnx]);

    expect(panel.options().map(option => option.label)).not.toContain('Local ONNX · onnx-chat');
    const tested = providers['testExisting'].mock.calls.map((call): unknown => call[1] as unknown);
    expect(tested).not.toContain('k2');
  });

  it('namesAKeyTheProviderRefused', () => {
    render([MY_KEY], [], () =>
      throwError(
        () => new HttpErrorResponse({ status: 422, error: { code: 'LLM_PROVIDER_REJECTED' } }),
      ),
    );

    expect(panel.rejectedKeys()).toEqual(['Mi Groq']);
  });

  it('doesNotNameAKeyThatOnlyFailedForAWhile', () => {
    render([MY_KEY], [], () => throwError(() => new HttpErrorResponse({ status: 503 })));

    expect(panel.rejectedKeys()).toEqual([]);
  });

  it('offersOnlyTheRecommendedModelsWhereThereIsARecommendation_andAnyChatModelElsewhere', () => {
    render();
    panel.discovered.set({
      k1: [
        {
          modelId: 'llama-3.1-8b-instant',
          displayName: 'x',
          kind: 'chat',
          recommendedFor: ['tutor'],
        },
      ],
    });

    const options = panel.optionsByUse();
    const labels = (use: keyof typeof options): string[] =>
      options[use].map(option => option.label);

    expect(labels('tutor')).toEqual(['Mi Groq · llama-3.1-8b-instant']);
    expect(labels('generator')).toEqual([]);
    expect(labels('moderator')).toEqual([]);
    expect(labels('authoring')).toEqual([
      'Mi Groq · llama-3.3-70b-versatile',
      'Mi Groq · llama-3.1-8b-instant',
    ]);
    expect(labels('practical_grader')).toEqual(labels('authoring'));
    expect(labels('open_answer_grader')).toEqual(labels('authoring'));
    expect(labels('agent')).toEqual(labels('authoring'));
  });

  it('offersTheEvaluatorOnlyTheModelTheAdministrationCalibrated', () => {
    render();
    assignments.value.set([
      {
        function: 'EVALUATOR',
        source: 'GLOBAL',
        principalModelDeploymentId: 'p1',
        backups: [],
        activationState: 'ACTIVE',
      },
    ]);
    deployments.value.set([
      {
        id: 'p1',
        provider: 'openai-compatible',
        modelId: 'llama-3.3-70b-versatile',
        state: 'ENABLED',
      },
    ]);

    expect(panel.optionsByUse().evaluator.map(option => option.label)).toEqual([
      'Mi Groq · llama-3.3-70b-versatile',
    ]);
  });

  it('keepsTheKeyControlsWhenTheCourseModelsFailToLoad', () => {
    render();
    deployments.error.set({ status: 500 });
    // Like a real httpResource, value() throws while it is in error.
    Object.assign(deployments, {
      value: () => {
        throw new Error('ResourceValueError');
      },
    });

    expect(panel.optionsByUse().evaluator).toEqual([]);
    expect(panel.optionsByUse().agent.length).toBeGreaterThan(0);
    expect(panel.tutorFallback()).toEqual([]);
  });

  it('offersTheEvaluatorNothingWhileTheCourseEvaluatorIsUnknown', () => {
    render();

    expect(panel.optionsByUse().evaluator).toEqual([]);
  });

  it('saysWhyNoModelCanBeTurnedOn_perKindOfUse', () => {
    render();

    expect(panel.noModelsKey('tutor')).toBe('courses.aiSettings.personal.noRecommendedModels');
    expect(panel.noModelsKey('evaluator')).toBe('courses.aiSettings.personal.noSameModel');
    expect(panel.noModelsKey('agent')).toBe('courses.aiSettings.personal.noModels');
  });

  it('turnsOnARegisteredModelForTheAgent_andTellsThePage', () => {
    render();
    let changed = 0;
    panel.changed.subscribe(() => changed++);

    panel.pick('agent', 'k1|llama-3.3-70b-versatile');
    panel.activate('agent', OPTIONS);

    expect(providers['registerModel']).not.toHaveBeenCalled();
    expect(models['activatePersonalKey']).toHaveBeenCalledWith('c1', 'agent', 'd1', OPTIONS);
    expect(toast.success).toHaveBeenCalledWith('Tu key quedó activada', 'Asistente del cuaderno');
    expect(activations.reload).toHaveBeenCalled();
    expect(changed).toBe(1);
  });

  it('reloads function status after activating, replacing and deactivating a key', () => {
    render();
    panel.pick('agent', 'k1|llama-3.3-70b-versatile');
    panel.activate('agent', OPTIONS);
    panel.activate('agent', { ...OPTIONS, replace: true });
    panel.deactivate('agent');
    expect(aiFunctions.reload).toHaveBeenCalledTimes(3);
  });

  it('neverTurnsOnAgainAModelTheUseNoLongerAdmits', () => {
    render(
      [MY_KEY],
      [
        {
          function: 'tutor',
          ownerUserId: 'me',
          mine: true,
          status: 'ACTIVE',
          model: {
            modelDeploymentId: 'd1',
            modelId: 'llama-3.3-70b-versatile',
            credentialId: 'k1',
            credentialName: 'Mi Groq',
          },
          updatedAt: '2026-10-21T10:00:00Z',
        },
      ],
    );

    // Turned on before the tutor only took recommended models: it runs, but is not offered again.
    expect(panel.pickedOf('tutor')).toBe('');
    panel.pick('tutor', 'k1|llama-3.3-70b-versatile');
    panel.activate('tutor', OPTIONS);
    expect(models['activatePersonalKey']).not.toHaveBeenCalled();
  });

  it('offersTheGraderOnlyTheModelsTheAdministrationAdmitsForGrading', () => {
    render(
      [MY_KEY],
      [],
      undefined,
      [],
      [{ providerKey: 'openai-compatible', modelId: 'llama-3.1-8b-instant' }],
    );

    const offered = panel.optionsByUse().practical_grader.map(option => option.value);
    expect(offered).toEqual(['k1|llama-3.1-8b-instant']);
    // Every other use keeps taking any chat model.
    expect(panel.optionsByUse().agent.length).toBeGreaterThan(1);
  });

  it('offersAnyChatModelToTheGraderWhenTheAdmittedListCannotBeRead', () => {
    render([MY_KEY], [], undefined, [], [{ providerKey: 'x', modelId: 'only-this' }]);
    graderModels.error.set(new Error('forbidden'));

    expect(panel.optionsByUse().practical_grader.length).toBeGreaterThan(1);
  });

  it('flagsAnActivationWhoseModelIsNoLongerAdmittedForGrading', () => {
    render(
      [MY_KEY],
      [
        {
          function: 'practical_grader',
          ownerUserId: 'me',
          mine: true,
          status: 'ACTIVE',
          allowed: false,
          model: {
            modelDeploymentId: 'd1',
            modelId: 'llama-3.3-70b-versatile',
            credentialId: 'k1',
            credentialName: 'Mi Groq',
          },
          updatedAt: '2026-10-21T10:00:00Z',
        },
      ],
    );

    expect(panel.rowFor('practical_grader').summary).toBe(
      'Este modelo ya no está permitido para corregir; elegí otro',
    );
  });

  it('waitsForTheConnectionTestBeforeSayingNoModelIsRecommended', () => {
    const answer = new Subject<{ latencyMs: number; models: DiscoveredModel[] }>();
    const host = render([MY_KEY], [], () => answer);
    openKeyDrawers();

    expect(panel.modelsPendingOf('tutor')).toBe(true);
    expect(host.textContent).not.toContain('solo sirven los modelos recomendados');

    answer.next({
      latencyMs: 10,
      models: [
        {
          modelId: 'llama-3.1-8b-instant',
          displayName: 'x',
          kind: 'chat',
          recommendedFor: ['tutor'],
        },
      ],
    });
    answer.complete();
    fixture.detectChanges();

    expect(panel.modelsPendingOf('tutor')).toBe(false);
    expect(panel.optionsByUse().tutor.map(option => option.label)).toEqual([
      'Mi Groq · llama-3.1-8b-instant',
    ]);
  });

  it('registersAModelTheProviderOnlyOffers_beforeTurningItOn', () => {
    render();

    panel.pick('authoring', 'k1|llama-3.1-8b-instant');
    panel.activate('authoring', OPTIONS);

    expect(providers['registerModel']).toHaveBeenCalledWith(
      { kind: 'mine' },
      'k1',
      'llama-3.1-8b-instant',
      'chat',
    );
    expect(models['activatePersonalKey']).toHaveBeenCalledWith('c1', 'authoring', 'd9', OPTIONS);
  });

  it('showsMyActiveKeyItsFailureAndTheTutorOfAnotherTeacher', () => {
    const host = render(
      [MY_KEY],
      [
        {
          function: 'generator',
          ownerUserId: 'me',
          mine: true,
          status: 'ACTIVE',
          model: {
            modelDeploymentId: 'd1',
            modelId: 'llama-3.3-70b-versatile',
            credentialId: 'k1',
            credentialName: 'Mi Groq',
          },
          lastFailureAt: '2026-10-21T12:00:00Z',
          updatedAt: '2026-10-21T10:00:00Z',
        },
        {
          function: 'tutor',
          ownerUserId: 'u2',
          mine: false,
          status: 'ACTIVE',
          updatedAt: '2026-10-21T10:00:00Z',
        },
      ],
    );

    openKeyDrawers();
    expect(panel.rowFor('generator').state).toBe('mine');
    expect(panel.rowFor('tutor').state).toBe('other');
    panel.discovered.set({
      k1: [
        {
          modelId: 'llama-3.3-70b-versatile',
          displayName: 'x',
          kind: 'chat',
          recommendedFor: ['generator'],
        },
      ],
    });
    expect(panel.pickedOf('generator')).toBe('k1|llama-3.3-70b-versatile');
    expect(host.textContent).toContain('Usa tu key: Mi Groq · llama-3.3-70b-versatile');
    expect(host.textContent).toContain('Tu key falló el');
    expect(host.textContent).toContain('Usa la key personal de otro docente del curso.');
    expect(host.textContent).toContain('Volver a la IA de la organización');
  });

  const suspended = (patch: Partial<PersonalKeyActivation> = {}): PersonalKeyActivation => ({
    function: 'tutor',
    ownerUserId: 'me',
    mine: true,
    status: 'SUSPENDED',
    suspendedReason: 'PROVIDER_ECONOMIC_QUOTA',
    suspendedAt: '2026-10-24T12:00:00Z',
    updatedAt: '2026-10-24T10:00:00Z',
    ...patch,
  });

  it('aSuspendedKeySaysWhyItWasCut_andOffersToTryIt', () => {
    const host = render([MY_KEY], [suspended()]);

    openKeyDrawers();
    expect(host.textContent).toContain('Tu key está suspendida desde el');
    expect(host.textContent).toContain('se agotó el saldo en el proveedor');
    const probe = Array.from(host.querySelectorAll('generic-button')).find(
      button => button.textContent?.trim() === 'Probar',
    );
    expect(probe).toBeDefined();
    // The card follows the key it really runs with: the platform, while it is cut.
    expect(host.textContent).not.toContain('Con tu key personal');
  });

  it('aKeySuspendedForFailuresSaysUntilWhen', () => {
    const host = render(
      [MY_KEY],
      [
        suspended({
          suspendedReason: 'REPEATED_FAILURES',
          suspendedUntil: '2026-10-24T12:10:00Z',
        }),
      ],
    );

    openKeyDrawers();
    expect(host.textContent).toContain('por fallas repetidas, hasta el');
  });

  it('anotherTeachersSuspendedKeyOnlySaysItIsSuspended', () => {
    const host = render(
      [MY_KEY],
      [suspended({ mine: false, suspendedReason: null, suspendedAt: null })],
    );

    openKeyDrawers();
    expect(host.textContent).toContain('está suspendida: se usa la IA de la organización');
    expect(
      Array.from(host.querySelectorAll('generic-button')).some(
        button => button.textContent?.trim() === 'Probar',
      ),
    ).toBe(false);
  });

  it('aSuspendedKeyWithoutDatesStillReadsWell', () => {
    const host = render([MY_KEY], [suspended({ suspendedAt: 'not-a-date' })]);

    openKeyDrawers();
    expect(host.textContent).toContain('Tu key está suspendida: se agotó el saldo');
  });

  it('theTutorFallbackOnlyShowsWhileMyKeyIsTheOneAnswering', () => {
    render(
      [MY_KEY],
      [
        {
          function: 'tutor',
          ownerUserId: 'me',
          mine: true,
          status: 'ACTIVE',
          updatedAt: '2026-10-24T10:00:00Z',
        },
      ],
    );
    assignments.value.set([
      {
        function: 'TUTOR',
        source: 'GLOBAL',
        principalModelDeploymentId: 'p1',
        backups: [],
        activationState: 'ACTIVE',
      },
    ]);
    deployments.value.set([
      { id: 'p1', provider: 'openai-compatible', modelId: 'm1', state: 'ENABLED' },
    ]);

    expect(panel.fallbackOf('tutor')).toEqual(['openai-compatible · m1']);
    expect(panel.fallbackOf('generator')).toEqual([]);

    activations.value.set([suspended()]);
    expect(panel.fallbackOf('tutor')).toEqual([]);
  });

  it('probingASuspendedKeyReopensItAndRefreshesTheActivations', () => {
    render([MY_KEY], [suspended()]);

    let changed = 0;
    panel.changed.subscribe(() => changed++);
    panel.probe('tutor');

    expect(changed).toBe(1);
    expect(models['probePersonalKey']).toHaveBeenCalledWith('c1', 'tutor');
    expect(toast.success).toHaveBeenCalledWith('Tu key volvió a funcionar', 'Tutor');
    expect(activations.reload).toHaveBeenCalled();
    expect(aiFunctions.reload).toHaveBeenCalled();
    expect(panel.busy().tutor).toBe(false);
  });

  it('whenTheProbeFailsTheKeyStaysAsItWasAndTheTeacherIsTold', () => {
    render([MY_KEY], [suspended()]);
    models['probePersonalKey'].mockReturnValue(throwError(() => ({ status: 502 })));

    panel.probe('tutor');

    expect(toast.error).toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
    expect(panel.busy().tutor).toBe(false);
  });

  it('aKeyThatIsNoLongerUsableSaysThePlatformAnswers', () => {
    render(
      [MY_KEY],
      [
        {
          function: 'tutor',
          ownerUserId: 'me',
          mine: true,
          status: 'UNAVAILABLE',
          updatedAt: '2026-10-21T10:00:00Z',
        },
      ],
    );

    expect(panel.rows()[1].summary).toContain('ya no están disponibles');
  });

  it('turnsOffATutorAndExplainsAFailedChange', () => {
    render();

    panel.deactivate('tutor');
    expect(models['deactivatePersonalKey']).toHaveBeenCalledWith('c1', 'tutor');
    expect(toast.success).toHaveBeenCalledWith('Volvió a la IA de la organización', 'Tutor');

    models['activatePersonalKey'].mockReturnValue(
      throwError(() => ({ status: 422, error: { detail: 'Elegí un modelo de chat' } })),
    );
    panel.pick('agent', 'k1|llama-3.3-70b-versatile');
    panel.activate('agent', OPTIONS);
    expect(toast.error).toHaveBeenCalled();
    expect(panel.busy().agent).toBe(false);
  });

  const refusal = (status: number, code: string): ApiError =>
    new ApiError(
      { type: 'about:blank', title: 'x', status, detail: 'd', instance: '', requestId: '', code },
      null,
    );

  it('givesTheKeyDrawersTheTerms_andWhetherTheTeacherManagesTheCourse', () => {
    roles = ['GESTOR'];
    render();

    expect(panel.terms()).toEqual({ version: 'v1', text: 'Terms' });
    expect(panel.termsFailed()).toBe(false);
    expect(panel.isManager()).toBe(true);

    terms.error.set(new Error('x'));
    expect(panel.terms()).toBeNull();
    expect(panel.termsFailed()).toBe(true);
    panel.retryTerms();
    expect(terms.reload).toHaveBeenCalled();
  });

  it('aProfessorIsNotAManager', () => {
    render();

    expect(panel.isManager()).toBe(false);
  });

  it('sendsTheTermsTheCapAndTheReplaceOkWithTheActivation', () => {
    render();
    const options: PersonalKeyActivationOptions = {
      acceptTermsVersion: 'v1',
      studentCapUsd: 3,
      studentCapPeriod: 'WEEK',
      replace: true,
    };

    panel.pick('agent', 'k1|llama-3.3-70b-versatile');
    panel.activate('agent', options);

    expect(models['activatePersonalKey']).toHaveBeenCalledWith('c1', 'agent', 'd1', options);
  });

  it('aRefusalToReplaceTellsTheDrawerWithoutAToast_andTheNextAttemptClearsIt', () => {
    render();
    models['activatePersonalKey'].mockReturnValueOnce(
      throwError(() => refusal(409, 'LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED')),
    );
    panel.pick('agent', 'k1|llama-3.3-70b-versatile');

    panel.activate('agent', OPTIONS);

    expect(panel.errorCodes().agent).toBe('LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED');
    expect(toast.error).not.toHaveBeenCalled();
    expect(panel.busy().agent).toBe(false);

    panel.activate('agent', { ...OPTIONS, replace: true });
    expect(models['activatePersonalKey'].mock.lastCall).toEqual([
      'c1',
      'agent',
      'd1',
      { ...OPTIONS, replace: true },
    ]);
    expect(panel.errorCodes().agent).toBeUndefined();
  });

  it('aRefusalOverTheTermsTellsTheDrawer_andReloadsThem', () => {
    render();
    models['activatePersonalKey'].mockReturnValueOnce(
      throwError(() => refusal(422, 'LLM_PERSONAL_KEY_TERMS_REQUIRED')),
    );
    panel.pick('agent', 'k1|llama-3.3-70b-versatile');

    panel.activate('agent', OPTIONS);

    expect(panel.errorCodes().agent).toBe('LLM_PERSONAL_KEY_TERMS_REQUIRED');
    expect(terms.reload).toHaveBeenCalled();
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('aRefusalTheDrawerAnswersReadsTheUsesAgain_becauseAnotherTeacherChangedThem', () => {
    render();
    models['activatePersonalKey'].mockReturnValueOnce(
      throwError(() => refusal(409, 'LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED')),
    );
    panel.pick('agent', 'k1|llama-3.3-70b-versatile');

    panel.activate('agent', OPTIONS);

    expect(activations.reload).toHaveBeenCalled();
    expect(aiFunctions.reload).toHaveBeenCalled();
  });

  it('aMissingOrChangedActivationReadsTheUsesAgain_andStillTellsTheTeacher', () => {
    render();
    models['deactivatePersonalKey'].mockReturnValueOnce(
      throwError(() => refusal(409, 'LLM_PERSONAL_KEY_CHANGED')),
    );
    models['deactivatePersonalKey'].mockReturnValueOnce(
      throwError(() => refusal(404, 'LLM_PERSONAL_KEY_NOT_FOUND')),
    );

    panel.deactivate('tutor');
    expect(activations.reload).toHaveBeenCalledTimes(1);
    expect(aiFunctions.reload).toHaveBeenCalledTimes(1);
    panel.deactivate('tutor');
    expect(activations.reload).toHaveBeenCalledTimes(2);
    expect(aiFunctions.reload).toHaveBeenCalledTimes(2);
    expect(toast.error).toHaveBeenCalledTimes(2);
  });

  it('aServerFailureDoesNotReadTheUsesAgain', () => {
    render();
    models['deactivatePersonalKey'].mockReturnValueOnce(throwError(() => refusal(503, 'X')));

    panel.deactivate('tutor');

    expect(activations.reload).not.toHaveBeenCalled();
    expect(aiFunctions.reload).not.toHaveBeenCalled();
  });

  it('turningTheCourseAiOnOrOffReadsTheFunctionStatusesAgain', () => {
    cohort.set({ id: 'c1', aiEnabled: true, authoringEnabled: false } as CourseCohortDetail);
    render();
    expect(aiFunctions.reload).not.toHaveBeenCalled();

    // A refresh of the same cohort with the same switches is not a change.
    cohort.set({ id: 'c1', aiEnabled: true, authoringEnabled: false } as CourseCohortDetail);
    TestBed.tick();
    expect(aiFunctions.reload).not.toHaveBeenCalled();

    cohort.set({ id: 'c1', aiEnabled: false, authoringEnabled: false } as CourseCohortDetail);
    TestBed.tick();
    expect(aiFunctions.reload).toHaveBeenCalledTimes(1);

    cohort.set({ id: 'c1', aiEnabled: false, authoringEnabled: true } as CourseCohortDetail);
    TestBed.tick();
    expect(aiFunctions.reload).toHaveBeenCalledTimes(2);

    // Another course in the context says nothing about this one.
    cohort.set({ id: 'c2', aiEnabled: true, authoringEnabled: true } as CourseCohortDetail);
    TestBed.tick();
    expect(aiFunctions.reload).toHaveBeenCalledTimes(2);
  });

  it('aForbiddenDeactivationTellsTheDrawer', () => {
    render();
    models['deactivatePersonalKey'].mockReturnValueOnce(
      throwError(() => refusal(403, 'LLM_PERSONAL_KEY_DEACTIVATION_FORBIDDEN')),
    );

    panel.deactivate('tutor');

    expect(panel.errorCodes().tutor).toBe('LLM_PERSONAL_KEY_DEACTIVATION_FORBIDDEN');
    expect(toast.error).not.toHaveBeenCalled();
    expect(panel.busy().tutor).toBe(false);
  });

  it('changesTheStudentCap_andReloadsTheActivations', () => {
    render();
    const cap = { studentCapUsd: 6, studentCapPeriod: 'COURSE' } as const;

    panel.updateStudentCap('tutor', cap);

    expect(models['updatePersonalKeyStudentCap']).toHaveBeenCalledWith('c1', 'tutor', cap);
    expect(toast.success).toHaveBeenCalledWith('Se actualizó el tope por alumno', 'Tutor');
    expect(activations.reload).toHaveBeenCalled();
    expect(panel.busy().tutor).toBe(false);
  });

  it('aFailedCapChangeShowsTheErrorAndStopsBeingBusy', () => {
    render();
    models['updatePersonalKeyStudentCap'].mockReturnValue(
      throwError(() => refusal(403, 'FORBIDDEN')),
    );

    panel.updateStudentCap('tutor', { studentCapUsd: null, studentCapPeriod: null });

    expect(toast.error).toHaveBeenCalled();
    expect(panel.busy().tutor).toBe(false);
  });

  it('mapsUnknownRFC7807FailuresToSafeTranslatedCopy', () => {
    render();
    const secret = 'SECRET: worker stack trace and SQL detail';
    models['activatePersonalKey'].mockReturnValue(
      throwError(
        () =>
          new ApiError(
            {
              type: 'about:blank',
              title: 'Unprocessable Entity',
              status: 422,
              detail: secret,
              instance: '',
              requestId: '',
            },
            null,
          ),
      ),
    );
    panel.pick('agent', 'k1|llama-3.3-70b-versatile');
    panel.activate('agent', OPTIONS);

    expect(toast.error.mock.calls.at(-1)).toEqual([
      'No se pudo completar la operación',
      'Ocurrió un error inesperado. Probá de nuevo.',
    ]);
    expect(JSON.stringify(toast.error.mock.calls)).not.toContain(secret);
  });

  it('keepsTheSafeUnavailableCopyForServerFailures', () => {
    render();
    models['deactivatePersonalKey'].mockReturnValue(
      throwError(
        () =>
          new ApiError(
            {
              type: 'about:blank',
              title: 'Internal Server Error',
              status: 503,
              detail: 'SECRET: internal evaluator diagnostics',
              instance: '',
              requestId: '',
            },
            null,
          ),
      ),
    );
    panel.deactivate('tutor');

    expect(toast.error.mock.calls.at(-1)).toEqual([
      'No se pudo completar la operación',
      'El servicio de IA no está disponible en este momento. Probá de nuevo en unos minutos.',
    ]);
    expect(JSON.stringify(toast.error.mock.calls)).not.toContain(
      'SECRET: internal evaluator diagnostics',
    );
  });

  it('withoutKeysPointsToTheKeysPanel_andDoesNothingWithoutAModel', () => {
    const host = render([]);

    openKeyDrawers();
    expect(host.textContent).toContain('Todavía no cargaste una key personal');
    expect(host.textContent).toContain('Cargala en la pestaña Proveedores');
    expect(host.querySelector('a[href="/profile/ai-keys"]')).toBeNull();
    panel.activate('generator', OPTIONS);
    expect(models['activatePersonalKey']).not.toHaveBeenCalled();
  });

  it('showsASafeRetryableFailureInsteadOfTheEmptyKeysState', () => {
    const host = render([]);
    cards.error.set({ detail: 'SECRET: provider database diagnostics' });
    fixture.detectChanges();
    openKeyDrawers();

    expect(host.textContent).toContain('No se pudieron cargar tus keys personales');
    expect(host.textContent).not.toContain('Todavía no cargaste una key personal');
    expect(host.textContent).not.toContain('SECRET: provider database diagnostics');
    expect(host.querySelector('[role="alert"]')).not.toBeNull();

    const retry = Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Reintentar'),
    );
    expect(retry).toBeDefined();
    retry?.click();
    expect(cards.reload).toHaveBeenCalled();
  });

  it('retriesAFailedLoad', () => {
    render();
    expect(providers['testExisting']).toHaveBeenCalledTimes(1);

    panel.retry();
    expect(activations.reload).toHaveBeenCalled();
    expect(assignments.reload).toHaveBeenCalled();
  });

  it('showsOneReadOnlyCardPerFunction_andOffersTheKeyInEveryOne', () => {
    const host = render();
    assignments.value.set(
      (['AGENT', 'OPEN_ANSWER_GRADER', 'AUTHORING', 'PRACTICAL_GRADER'] as const).map(fn => ({
        function: fn,
        source: 'GLOBAL' as const,
        principalModelDeploymentId: 'g1',
        backups: [],
        activationState: 'ACTIVE' as const,
      })),
    );
    fixture.detectChanges();

    const cards = fixture.debugElement
      .queryAll(By.directive(LlmFunctionCardComponent))
      .map(card => card.componentInstance as LlmFunctionCardComponent);
    expect(cards.length).toBe(8);
    expect(cards.every(card => card.readOnly())).toBe(true);
    expect(cards.filter(card => card.drawerExtra()).map(card => card.spec().key)).toEqual(
      cards.map(card => card.spec().key),
    );
    openKeyDrawers();
    // Each drawer holds its own use: the agent chat and the evaluator calibration.
    const hints = fixture.debugElement
      .queryAll(By.directive(HelpHintComponent))
      .flatMap(hint => (hint.componentInstance as HelpHintComponent).steps());
    expect(
      hints.some(step => step.includes('Permite al alumno conversar con el material del curso')),
    ).toBe(true);
    expect(hints.some(step => step.includes('mismo modelo que ya calibró la administración'))).toBe(
      true,
    );
    expect(host.querySelectorAll('app-personal-key-use').length).toBe(9);
  });

  it('anActivationOfOneUseDoesNotChangeTheOthers', () => {
    render(
      [MY_KEY],
      [
        {
          function: 'agent',
          ownerUserId: 'u1',
          mine: true,
          status: 'ACTIVE',
          updatedAt: '2026-10-21T10:00:00Z',
        },
      ],
    );

    expect(panel.rowFor('agent').state).toBe('mine');
    expect(panel.rowFor('tutor').state).toBe('platform');
    expect(panel.rowFor('moderator').state).toBe('platform');
  });

  it('keepsTheCardsWhenOnlyThePersonalKeysFailToLoad', () => {
    render([MY_KEY], []);
    activations.error.set({ status: 500 });

    expect(panel.failed()).toBe(false);
  });

  it('theCardsFollowMyOwnActiveKeyAndAnotherTeachersTutor', () => {
    render(
      [MY_KEY],
      [
        {
          function: 'tutor',
          ownerUserId: 'u2',
          mine: false,
          status: 'ACTIVE',
          updatedAt: '2026-10-21T10:00:00Z',
        },
      ],
    );

    expect(panel.failed()).toBe(false);
    expect(panel.rowFor('tutor').state).toBe('other');
    expect(panel.rowFor('generator').state).toBe('platform');
  });

  describe('AI function status', () => {
    const base: CourseAiFunction = {
      function: 'TUTOR',
      effectiveStatus: 'AVAILABLE',
      effectiveMode: 'ORGANIZATION',
      fallback: { enabled: false },
    };
    // The status now lives in each model card; the Agent card only shows once the course runs it.
    const item = (name: string, root: HTMLElement): HTMLElement => {
      if (!assignments.value().some(row => row.function === 'AGENT')) {
        assignments.value.set([
          {
            function: 'AGENT',
            source: 'GLOBAL',
            principalModelDeploymentId: null,
            backups: [],
            activationState: 'ACTIVE',
          },
        ]);
        fixture.detectChanges();
      }
      return root.querySelector<HTMLElement>(`[data-item="${name}"]`)!;
    };

    it('saysWhoCoversEachFunction_andItsStatus', () => {
      const root = render([MY_KEY], [], undefined, [
        base,
        { ...base, function: 'GENERATOR', effectiveMode: 'TEACHER_KEY_ONLY' },
        { ...base, function: 'AGENT', effectiveMode: 'OFF', effectiveStatus: 'UNAVAILABLE' },
        { ...base, function: 'EVALUATOR', effectiveStatus: 'DEGRADED' },
      ]);

      // The card already says who answers ("Organización"): the mode badge is not repeated.
      expect(item('TUTOR', root).textContent).not.toContain('La org la cubre');
      expect(item('TUTOR', root).querySelector('[data-part="status"]')?.textContent).toContain(
        'Disponible',
      );
      expect(root.querySelector('.ai-status-list')).toBeNull();
      expect(item('GENERATOR', root).textContent).toContain('Requiere tu key');
      expect(item('AGENT', root).textContent).toContain('Apagada');
      expect(item('AGENT', root).textContent).toContain('No disponible');
      expect(item('EVALUATOR', root).textContent).toContain('Funciona con limitaciones');
    });

    it('underTeacherKeyOnly_doesNotPromiseTheOrganization_whenThereIsNoKeyOrItIsTurnedOff', () => {
      render([MY_KEY], [], undefined, [{ ...base, effectiveMode: 'TEACHER_KEY_ONLY' }]);

      const tutor = panel.rows().find(row => row.use === 'tutor')!;
      expect(tutor.summary).toContain('la función queda no disponible');
      expect(tutor.summary).not.toContain('IA de la organización');

      panel.deactivate('tutor');
      expect(toast.success).toHaveBeenCalledWith('La key quedó desactivada', 'Tutor');
    });

    it('underOrganization_keepsSayingTheOrganizationTakesOver', () => {
      render([MY_KEY], [], undefined, [base]);

      expect(panel.rows().find(row => row.use === 'tutor')!.summary).toBe(
        'Usa la IA de la organización.',
      );
      panel.deactivate('tutor');
      expect(toast.success).toHaveBeenCalledWith('Volvió a la IA de la organización', 'Tutor');
    });

    it('prioritizes the course AI disabled reason over policy modes', () => {
      const root = render([MY_KEY], [], undefined, [
        {
          ...base,
          effectiveMode: 'OFF',
          effectiveStatus: 'UNAVAILABLE',
          unavailableReason: 'COURSE_AI_DISABLED',
        },
        {
          ...base,
          function: 'AGENT',
          effectiveMode: 'TEACHER_KEY_ONLY',
          effectiveStatus: 'UNAVAILABLE',
          unavailableReason: 'COURSE_AI_DISABLED',
        },
      ]);

      for (const name of ['TUTOR', 'AGENT']) {
        expect(item(name, root).querySelector('[data-part="reason"]')?.textContent).toBe(
          'La IA está apagada para este curso en Cursos.',
        );
      }
    });

    it('keeps policy reasons when the unavailable reason is null', () => {
      const root = render([MY_KEY], [], undefined, [
        { ...base, effectiveMode: 'OFF', effectiveStatus: 'UNAVAILABLE', unavailableReason: null },
        {
          ...base,
          function: 'AGENT',
          effectiveMode: 'TEACHER_KEY_ONLY',
          effectiveStatus: 'UNAVAILABLE',
          unavailableReason: null,
        },
      ]);

      expect(item('TUTOR', root).querySelector('[data-part="reason"]')?.textContent).toBe(
        'La función está desactivada para este curso.',
      );
      expect(item('AGENT', root).querySelector('[data-part="reason"]')?.textContent).toBe(
        'Necesita la key de un docente activada en este curso.',
      );
    });

    it('explains when the function is off', () => {
      const root = render([MY_KEY], [], undefined, [
        { ...base, effectiveMode: 'OFF', effectiveStatus: 'UNAVAILABLE' },
      ]);
      expect(item('TUTOR', root).querySelector('[data-part="reason"]')?.textContent).toContain(
        'La función está desactivada para este curso.',
      );
    });

    it('explains the missing teacher key with and without fallback', () => {
      const root = render([MY_KEY], [], undefined, [
        {
          ...base,
          effectiveMode: 'TEACHER_KEY_ONLY',
          effectiveStatus: 'UNAVAILABLE',
          fallback: { enabled: true },
        },
        {
          ...base,
          function: 'AGENT',
          effectiveMode: 'TEACHER_KEY_ONLY',
          effectiveStatus: 'UNAVAILABLE',
          activation: { enabled: false, status: 'ACTIVE' },
        },
      ]);
      expect(item('TUTOR', root).querySelector('[data-part="reason"]')?.textContent).toContain(
        'El respaldo de la organización solo cubre cuando una key activa falla.',
      );
      expect(item('AGENT', root).querySelector('[data-part="reason"]')?.textContent).toBe(
        'Necesita la key de un docente activada en este curso.',
      );
    });

    it('leaves a suspended key and an exhausted fallback to their own lines', () => {
      const root = render([MY_KEY], [], undefined, [
        {
          ...base,
          effectiveStatus: 'UNAVAILABLE',
          activation: { enabled: true, status: 'SUSPENDED', suspendedReason: 'quota' },
        },
        {
          ...base,
          function: 'AGENT',
          effectiveStatus: 'UNAVAILABLE',
          fallback: { enabled: true, capUsd: 10, remainingUsd: 0 },
        },
      ]);
      expect(item('TUTOR', root).querySelector('[data-part="reason"]')).toBeNull();
      expect(item('AGENT', root).querySelector('[data-part="reason"]')).toBeNull();
    });

    it('does not guess a reason or show one for an available function', () => {
      const root = render([MY_KEY], [], undefined, [
        { ...base, effectiveStatus: 'UNAVAILABLE' },
        { ...base, function: 'AGENT', effectiveMode: 'OFF' },
      ]);
      expect(item('TUTOR', root).querySelector('[data-part="reason"]')).toBeNull();
      expect(item('AGENT', root).querySelector('[data-part="reason"]')).toBeNull();
    });

    it('showsTheScheduledChangeWithItsDate', () => {
      const root = render([MY_KEY], [], undefined, [
        {
          ...base,
          pendingChange: { mode: 'TEACHER_KEY_ONLY', effectiveAt: '2026-12-15T12:00:00Z' },
        },
      ]);

      const text = item('TUTOR', root).textContent;
      expect(text).toContain('Cambia el 15/12/2026');
      expect(text).toContain('API key del docente');
    });

    it('readsTheStatusesAgainOnceTheScheduledChangeComesIntoForce', () => {
      const start = Date.now();
      render([MY_KEY], [], undefined, [
        {
          ...base,
          pendingChange: {
            mode: 'TEACHER_KEY_ONLY',
            effectiveAt: new Date(start + 60_000).toISOString(),
          },
        },
      ]);
      expect(aiFunctions.reload).not.toHaveBeenCalled();

      // The tab was hidden while the date passed: showing it again reads the cards.
      const clock = vi.spyOn(Date, 'now').mockReturnValue(start + 120_000);
      Object.defineProperty(document, 'visibilityState', {
        configurable: true,
        get: () => 'visible',
      });
      document.dispatchEvent(new Event('visibilitychange'));
      clock.mockRestore();

      expect(aiFunctions.reload).toHaveBeenCalledTimes(1);
    });

    it('showsTheFallbackBalanceWithItsCapAndPeriod', () => {
      const root = render([MY_KEY], [], undefined, [
        {
          ...base,
          effectiveMode: 'TEACHER_KEY_ONLY',
          fallback: { enabled: true, capUsd: 20, capPeriod: 'MONTH', remainingUsd: 12.5 },
        },
      ]);

      expect(item('TUTOR', root).textContent).toContain('USD 12,50 de 20,00 este mes');
    });

    it('showsTheActivationSectionOnlyWhenTheTeacherHasOne', () => {
      const root = render([MY_KEY], [], undefined, [
        { ...base, activation: { enabled: true, status: 'ACTIVE' } },
        { ...base, function: 'AGENT' },
      ]);

      expect(item('TUTOR', root).querySelector('[data-part="activation"]')?.textContent).toContain(
        'Tu key está activa',
      );
      expect(item('AGENT', root).querySelector('[data-part="activation"]')).toBeNull();
    });

    it('saysAPlainLoadErrorWithoutTheBackendDetail', () => {
      const root = render([MY_KEY], [], undefined, [base]);
      aiFunctions.error.set({ status: 500, message: 'SECRET: stack trace' });
      fixture.detectChanges();

      const text = root.textContent;
      expect(text).toContain('No se pudo cargar el estado de la IA del curso.');
      expect(text).not.toContain('SECRET');
      expect(item('TUTOR', root).querySelector('[data-part="status"]')).toBeNull();
    });

    it('offersAKitStyledRetryThatReloadsTheFunctionStatus', () => {
      const root = render([MY_KEY], [], undefined, [base]);
      aiFunctions.error.set({ status: 500, message: 'boom' });
      fixture.detectChanges();
      aiFunctions.reload.mockClear();

      const retry = root.querySelector<HTMLButtonElement>('.ai-status [role="alert"] button');
      expect(retry?.textContent).toContain('Reintentar');
      expect(retry?.classList).toContain('tpi-btn');
      retry?.click();
      expect(aiFunctions.reload).toHaveBeenCalledTimes(1);
    });
  });
  describe('embedding use', () => {
    const mismatch = (params?: Record<string, unknown>): ApiError =>
      new ApiError(
        {
          type: 'about:blank',
          title: 'Unprocessable Entity',
          status: 422,
          detail: 'd',
          instance: '',
          requestId: '',
          code: 'LLM_DEPLOYMENT_KIND_MISMATCH',
          ...(params ? { params } : {}),
        },
        null,
      );

    it('offersOnlyEmbeddingModelsOfMyKeysForTheEmbeddingUse', () => {
      render();

      expect(panel.optionsByUse().embedding.map(option => option.label)).toEqual([
        'Mi Groq · nomic-embed',
      ]);
      expect(panel.optionsByUse().tutor.map(option => option.label)).not.toContain(
        'Mi Groq · nomic-embed',
      );
      expect(panel.noModelsKey('embedding')).toBe('courses.aiSettings.personal.noEmbeddingModels');
    });

    it('readsTheEstimateOnlyWhenTheTeacherHasKeys', () => {
      render([]);

      const when = models['embeddingReindexEstimateResource'].mock.calls[0][1] as () => boolean;
      expect(when()).toBe(false);
    });

    it('turnsTheEmbeddingKeyOnWithItsDeploymentAndTheTerms_andReadsTheEstimateAgain', () => {
      render();
      panel.pick('embedding', 'k1|nomic-embed');

      panel.activate('embedding', OPTIONS);

      expect(models['activatePersonalKey']).toHaveBeenCalledWith('c1', 'embedding', 'e1', OPTIONS);
      expect(providers['registerModel']).not.toHaveBeenCalled();
      expect(estimate.reload).toHaveBeenCalled();
    });

    it('showsTheEstimateInItsOwnSectionBeforeTheKeyIsTurnedOn', () => {
      const host = render();

      const text = host.querySelector('[data-part="estimate"]')?.textContent ?? '';
      expect(text).toContain('Se reindexarán 1.200 fragmentos');
      expect(text).toContain('onnx-local:bge-small');
    });

    it('explainsAModelThatDoesNotGive768Dimensions_withoutAToast', () => {
      render();
      panel.pick('embedding', 'k1|nomic-embed');
      models['activatePersonalKey'].mockReturnValue(
        throwError(() => mismatch({ expectedDimensions: 768, actualDimensions: 1536 })),
      );

      panel.activate('embedding', OPTIONS);

      expect(panel.dimensionError()).toEqual({ expected: 768, actual: 1536 });
      expect(toast.error).not.toHaveBeenCalled();
      panel.pick('embedding', 'k1|nomic-embed');
      expect(panel.dimensionError()).toBeNull();
    });

    it('toastsAMismatchThatCarriesNoDimensions', () => {
      render();
      panel.pick('embedding', 'k1|nomic-embed');
      models['activatePersonalKey'].mockReturnValue(throwError(() => mismatch()));

      panel.activate('embedding', OPTIONS);

      expect(panel.dimensionError()).toBeNull();
      expect(toast.error).toHaveBeenCalled();
    });
  });
});
