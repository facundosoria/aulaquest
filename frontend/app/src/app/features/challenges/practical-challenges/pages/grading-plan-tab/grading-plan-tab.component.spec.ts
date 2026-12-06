import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { provideRouter, Router } from '@angular/router';

import { Observable, Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { ChallengesService } from '../../../data-access/challenges.service';
import type { UpdateChallengeRequest } from '../../../types/challenge-response';

import {
  GradingPlanDocument,
  GradingPlanItem,
  GradingPlanState,
  PlanPromptEntry,
} from '../../data-access/grading-plan.models';
import {
  fakeHttpResource,
  fakeResource,
} from '../../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { LlmProvidersService } from '../../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import { PracticalGraderModelsService } from '../../../../admin/slices/10-llm-models/data-access/practical-grader-models.service';
import { FunctionModelsService } from '../../../../admin/slices/10-llm-models/data-access/function-models.service';
import { GradingPlanService, GradingPlanWriteError } from '../../data-access/grading-plan.service';
import { GradingPlanTemplatesService } from '../../data-access/grading-plan-templates.service';
import {
  fakeLanguageCatalog,
  provideFakeLanguageCatalog,
} from '../../data-access/language-catalog-testing';
import { JAVA_LANGUAGE } from '../../data-access/language-registry';
import { TEST_PRESET } from '../../data-access/rubric-document-testing';
import { GradingPlanPromptComponent } from '../../ui/grading-plan-prompt/grading-plan-prompt.component';
import { GradingPlanTabComponent } from './grading-plan-tab.component';

describe('GradingPlanTabComponent', () => {
  beforeAll(() => {
    if (!HTMLElement.prototype.scrollIntoView) {
      HTMLElement.prototype.scrollIntoView = () => undefined;
    }
  });

  const resource = (initial?: unknown) => {
    const current = signal(initial);
    return {
      hasValue: vi.fn(() => current() !== undefined),
      value: vi.fn(() => current()),
      error: vi.fn((): unknown => undefined),
      reload: vi.fn(),
      set: vi.fn((value: unknown) => {
        current.set(value);
      }),
    };
  };

  const item = (
    itemId: string,
    weight: number,
    extra: Partial<GradingPlanItem> = {},
  ): GradingPlanItem => ({
    itemId,
    source: 'DETERMINISTIC',
    refType: 'DIMENSION',
    refId: itemId.toUpperCase(),
    weight,
    priority: 1,
    minimum: null,
    configuration: { label: '', description: '', params: {} },
    ...extra,
  });

  const ai = (itemId: string, weight: number): GradingPlanItem =>
    item(itemId, weight, {
      source: 'NON_DETERMINISTIC',
      refType: 'LLM_CRITERION',
      refId: itemId,
      configuration: { label: 'Names', description: 'Clear names', params: {} },
    });

  const documentOf = (
    items: GradingPlanItem[],
    extra: Partial<GradingPlanDocument> = {},
  ): GradingPlanDocument => ({
    schemaVersion: 1,
    language: 'JAVA',
    passingThreshold: 60,
    items,
    instructionSections: [],
    ...extra,
  });

  const criterion = {
    id: 'short_functions',
    name: 'Short functions',
    description: 'Keep functions short.',
    defaultImportance: 'HIGH' as const,
    params: [
      {
        id: 'max_statements',
        type: 'INTEGER' as const,
        name: 'Max',
        help: '',
        min: 5,
        max: 200,
        default: 25,
      },
    ],
    support: [
      { language: 'JAVA', applicability: 'APPLICABLE' as const },
      { language: 'JAVASCRIPT', applicability: 'NOT_APPLICABLE' as const, reason: 'no' },
    ],
  };
  const catalog = { categories: [{ id: 'functions', name: 'Functions', criteria: [criterion] }] };

  const stateOf = (
    document: GradingPlanDocument,
    extra: Partial<GradingPlanState> = {},
  ): GradingPlanState => {
    const version = { planVersionId: 'v-1', version: 1, createdAt: '2026-01-01', document };
    return { candidate: version, active: version, pendingPromptItemIds: [], ...extra };
  };

  const empty: GradingPlanState = { candidate: null, active: null, pendingPromptItemIds: [] };
  const entry: PlanPromptEntry = {
    planVersionId: 'v-1',
    itemId: 'names',
    prompt: {
      rubricVersionId: 'r-1',
      promptTemplateVersion: 't',
      previewSha256: 'abc',
      systemInstructions: 'Grade',
      inputJson: '{}',
      outputSchemaJson: '{}',
      approvalStatus: 'PENDING',
      approvedBy: null,
      approvedAt: null,
    },
  };

  const toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
  const permissions = { can: vi.fn((_capability: string) => false) };
  /** Grading mode the engine holds for the challenge; undefined reads as "not loaded". */
  let storedGradingMode: string | undefined;
  let updateChallenge: ReturnType<typeof vi.fn>;

  const definitionResource = <T>(value: T | undefined) => ({
    hasValue: vi.fn(() => value !== undefined),
    value: vi.fn(() => value),
    error: vi.fn((): unknown => undefined),
    isLoading: vi.fn(() => false),
    reload: vi.fn(),
  });

  /** What the tab reads and writes of the challenge the plan belongs to. */
  const challengesService = () => ({
    getChallengeResource: () =>
      definitionResource({
        id: 'challenge-1',
        status: 'DRAFT',
        currentVersion: 1,
        type: 'PRACTICAL',
      }),
    getChallengeVersionsResource: () =>
      definitionResource(
        storedGradingMode === undefined
          ? undefined
          : [
              {
                versionNumber: 1,
                title: 'Parcial',
                description: '',
                difficulty: 'MEDIUM',
                mandatory: true,
                retries: 0,
                approvalThreshold: 60,
                settings: { gradingMode: storedGradingMode },
              },
            ],
      ),
    getChallengeOpeningResource: () => definitionResource({ opensAt: null }),
    updateChallenge,
  });
  let stateResource: ReturnType<typeof resource>;
  let service: Record<string, ReturnType<typeof vi.fn>>;
  let fixture: ComponentFixture<GradingPlanTabComponent>;
  const tab = (): GradingPlanTabComponent => fixture.componentInstance;

  /** The payload the last `PUT /challenges/{id}` carried. */
  const sentUpdate = (): UpdateChallengeRequest =>
    updateChallenge.mock.calls[0][1] as UpdateChallengeRequest;

  const render = (state: GradingPlanState = empty, language = 'JAVA'): void => {
    stateResource = resource(state);
    service['state'].mockReturnValue(stateResource);
    fixture = TestBed.createComponent(GradingPlanTabComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('aiEnabled', true);
    fixture.componentRef.setInput('language', language);
    fixture.detectChanges();
  };

  const failing = (error: GradingPlanWriteError): Observable<never> => throwError(() => error);

  beforeEach(() => {
    Object.values(toast).forEach(spy => spy.mockClear());
    permissions.can.mockReset();
    permissions.can.mockReturnValue(false);
    storedGradingMode = undefined;
    updateChallenge = vi.fn(() => of({ id: 'challenge-1' }));
    service = {
      state: vi.fn(),
      catalog: vi.fn(() => resource()),
      presets: vi.fn(() => resource()),
      save: vi.fn(() => of(empty)),
      simulate: vi.fn(() => of({ passingThreshold: 60, cases: [] })),
      read: vi.fn(() => of(empty)),
      prompts: vi.fn(() => of([entry])),
      approvePrompt: vi.fn(() => of(undefined)),
      approveAllPrompts: vi.fn(() => of(empty)),
    };
    TestBed.configureTestingModule({
      providers: [
        {
          provide: FunctionModelsService,
          useValue: { personalKeysResource: () => fakeResource([]) },
        },
        {
          provide: LlmProvidersService,
          useValue: {
            cardsResource: () => fakeResource([]),
            protocolsResource: () => fakeResource([]),
          },
        },
        {
          provide: PracticalGraderModelsService,
          useValue: { courseResource: () => fakeHttpResource([]) },
        },
        { provide: GradingPlanService, useValue: service },
        { provide: ChallengesService, useValue: challengesService() },
        { provide: GradingPlanTemplatesService, useValue: { list: () => resource([]) } },
        provideFakeLanguageCatalog(),
        { provide: ToastService, useValue: toast },
        { provide: PermissionsService, useValue: permissions },
        provideRouter([]),
        provideSpanishI18n(),
      ],
    });
  });

  it('starts an empty challenge from a valid plan that is not a change until it is edited', () => {
    render();
    expect(tab().draft()?.items.length).toBe(1);
    expect(tab().total()).toBe(100);
    expect(tab().pendingChanges()).toBe(0);
    expect(tab().isDirty()).toBe(false);
    expect(tab().canSaveChanges()).toBe(false);

    tab().changeItem(0, { minimum: 50 });
    expect(tab().isDirty()).toBe(true);
    expect(tab().canSaveChanges()).toBe(true);
  });

  it('asks before a starting point replaces edited evaluations, and loads it when nothing is lost', () => {
    render();
    const choose = vi.spyOn(tab(), 'choosePreset').mockImplementation(() => undefined);

    tab().requestPreset('preset-a');
    expect(choose).toHaveBeenCalledWith('preset-a');
    choose.mockClear();

    tab().changeItem(0, { minimum: 50 });
    tab().requestPreset('preset-a');
    expect(choose).not.toHaveBeenCalled();
    expect(tab().pendingPreset()).toBe('preset-a');

    // Cancelled: the edits stay and the starting point in force is kept.
    tab().cancelPreset();
    expect(tab().pendingPreset()).toBeNull();
    expect(tab().presetKey()).toBe('custom');
    expect(tab().isDirty()).toBe(true);

    tab().requestPreset('preset-a');
    tab().confirmPreset();
    expect(choose).toHaveBeenCalledWith('preset-a');
    expect(tab().pendingPreset()).toBeNull();
  });

  it('asks before taking an evaluation out of the plan, and keeps it if the teacher cancels', () => {
    render();
    const before = tab().draft()?.items.length;

    tab().askRemoveItem(0);

    expect(tab().removalIndex()).toBe(0);
    expect(tab().draft()?.items.length).toBe(before);

    tab().cancelRemoveItem();
    expect(tab().removalIndex()).toBeNull();
    expect(tab().draft()?.items.length).toBe(before);

    tab().askRemoveItem(0);
    tab().confirmRemoveItem();
    expect(tab().removalIndex()).toBeNull();
    expect(tab().draft()?.items.length).toBe((before ?? 0) - 1);
  });

  it('asks nothing while a save is in flight', () => {
    render();
    tab().saving.set(true);

    tab().askRemoveItem(0);

    expect(tab().removalIndex()).toBeNull();
  });

  it('warns that an active plan needs automatic grading, and moves the challenge when asked', () => {
    storedGradingMode = 'MIXED';
    render(stateOf(documentOf([item('correctness', 70), item('style', 30)])));
    fixture.detectChanges();

    const warning = (): Element | undefined =>
      [...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-callout')].find(
        callout => callout.textContent?.includes('El plan necesita la corrección automática'),
      );

    expect(tab().automaticGradingNeeded()).toBe(true);
    expect(tab().gradingModeLabel()).toBe('Las pruebas proponen, vos revisás');
    expect(warning()).toBeDefined();

    tab().applyAutomaticGrading();
    fixture.detectChanges();

    expect(updateChallenge).toHaveBeenCalledTimes(1);
    expect(sentUpdate().settings?.gradingMode).toBe('AUTOMATIC');
    // The engine replaces the whole definition: everything else travels as it was stored.
    expect(sentUpdate().title).toBe('Parcial');
    expect(sentUpdate().baseVersion).toBe(1);
    expect(sentUpdate().opensAt).toBeNull();
    expect(toast.success).toHaveBeenCalled();
    expect(tab().automaticGradingNeeded()).toBe(false);
    expect(warning()).toBeUndefined();
  });

  it('holds a save the engine would refuse, and lets it go once the mode moves', () => {
    storedGradingMode = 'MANUAL';
    render(stateOf(documentOf([item('correctness', 70), item('style', 30)])));
    const settled = vi.fn();
    tab().changeItem(0, { minimum: 50 });
    expect(tab().canSaveChanges()).toBe(true);

    tab().saveChanges({ onSettled: settled });

    expect(tab().gradingModePrompt()).toBe(true);
    expect(service['save']).not.toHaveBeenCalled();
    expect(settled).not.toHaveBeenCalled();

    tab().confirmAutomaticGrading();

    expect(updateChallenge).toHaveBeenCalledTimes(1);
    expect(sentUpdate().settings?.gradingMode).toBe('AUTOMATIC');
    expect(service['save']).toHaveBeenCalledTimes(1);
    expect(settled).toHaveBeenCalledWith(true);
    expect(tab().gradingModePrompt()).toBe(false);
    expect(tab().automaticGradingNeeded()).toBe(false);
  });

  it('changes neither the mode nor the plan when the teacher cancels the prompt', () => {
    storedGradingMode = 'MANUAL';
    render(stateOf(documentOf([item('correctness', 70), item('style', 30)])));
    const settled = vi.fn();
    tab().changeItem(0, { minimum: 50 });

    tab().saveChanges({ onSettled: settled });
    tab().cancelAutomaticGrading();

    expect(updateChallenge).not.toHaveBeenCalled();
    expect(service['save']).not.toHaveBeenCalled();
    expect(settled).toHaveBeenCalledWith(false);
    expect(tab().gradingModePrompt()).toBe(false);
    expect(tab().automaticGradingNeeded()).toBe(true);
  });

  it('asks for automatic grading only when there is an active plan to publish', () => {
    storedGradingMode = 'MANUAL';
    // No plan at all: there is nothing to publish in another mode, so nothing is asked of the
    // teacher and no whole-definition write is offered.
    render();
    fixture.detectChanges();

    expect(tab().automaticGradingNeeded()).toBe(false);
    expect(
      [...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-callout')].some(
        callout => callout.textContent?.includes('El plan necesita la corrección automática'),
      ),
    ).toBe(false);
  });

  it('explains the built-in level of the starting point, and says nothing for Personalizada', () => {
    service['presets'].mockReturnValue(resource({ language: 'JAVA', presets: [TEST_PRESET] }));
    render();
    const host = fixture.nativeElement as HTMLElement;

    expect(tab().presetDescription()).toBe('');
    expect(host.querySelector('.preset-description')).toBeNull();

    tab().choosePreset('introductory');
    fixture.detectChanges();

    expect(tab().presetDescription()).toBe(TEST_PRESET.description);
    expect(host.querySelector('.preset-description')?.textContent).toContain(
      TEST_PRESET.description,
    );

    tab().setThreshold(80);
    fixture.detectChanges();

    expect(host.querySelector('.preset-description')).toBeNull();
  });

  it('keeps the saved plan visible but locked and unsavable while the language catalog failed', () => {
    const catalog = fakeLanguageCatalog();
    catalog.languages.set([]);
    catalog.state.set('error');
    const stored = documentOf([
      item('correctness', 50),
      item('style', 30),
      item('performance', 20),
    ]);
    render(stateOf(stored));

    expect(tab().canSaveChanges()).toBe(false);
    expect(tab().draft()).toEqual(stored);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-language-catalog-notice generic-callout')).not.toBeNull();
    expect(host.querySelector('app-grading-plan-row')).not.toBeNull();
    expect(host.querySelector('app-grading-plan-summary')).not.toBeNull();
    host
      .querySelector<HTMLButtonElement>('app-language-catalog-notice generic-button button')
      ?.click();
    expect(catalog.reloads()).toBe(1);
  });

  ['CSHARP', 'TYPESCRIPT', 'JAVA'].forEach(language => {
    describe(`a ${language} challenge the catalog cannot describe`, () => {
      const official = documentOf([
        item('correctness', 40),
        item('performance', 20),
        item('complexity', 10),
        item('style', 30),
      ]);

      beforeEach(() => {
        const catalog = fakeLanguageCatalog();
        catalog.languages.set([]);
        catalog.unavailable.set([{ code: language, name: language, reason: 'Down' }]);
      });

      it('keeps the official dimensions and weights exactly as stored', () => {
        render(stateOf({ ...official, language }), language);

        expect(
          tab()
            .draft()
            ?.items.map(entry => [entry.refId, entry.weight]),
        ).toEqual([
          ['CORRECTNESS', 40],
          ['PERFORMANCE', 20],
          ['COMPLEXITY', 10],
          ['STYLE', 30],
        ]);
        expect(tab().total()).toBe(100);
        // The stored plan is not reported as invalid because the language is unknown.
        expect(tab().issues()).toEqual([]);
        expect(tab().pendingChanges()).toBe(0);
        expect(
          (fixture.nativeElement as HTMLElement).querySelector('app-language-catalog-notice'),
        ).toBeNull();
        expect((fixture.nativeElement as HTMLElement).textContent).toContain(
          'no están disponibles ahora',
        );
      });

      it('cannot be edited or saved, so defaults never replace it', () => {
        render(stateOf({ ...official, language }), language);

        tab().changeItem(0, { minimum: 50 });
        tab().setThreshold(75);
        tab().choosePreset('standard');
        tab().addDimension('STYLE');
        tab().adjustWeights();

        expect(tab().draft()).toEqual({ ...official, language });
        expect(tab().canSaveChanges()).toBe(false);
        tab().saveChanges();
        expect(service['save']).not.toHaveBeenCalled();
        expect(tab().templateSaveDisabled()).toBe(true);
      });
    });
  });

  it('unlocks the same plan once the catalog describes the language again', () => {
    const catalog = fakeLanguageCatalog();
    const stored = documentOf([item('correctness', 70), item('style', 30)]);
    catalog.languages.set([]);
    catalog.state.set('error');
    render(stateOf(stored));
    expect(tab().languageLocked()).toBe(true);

    catalog.languages.set([JAVA_LANGUAGE]);
    catalog.state.set('ready');
    fixture.detectChanges();

    expect(tab().languageLocked()).toBe(false);
    expect(tab().draft()).toEqual(stored);
    tab().changeItem(0, { minimum: 50 });
    expect(tab().pendingChanges()).toBe(1);
  });

  it('has nothing to save when the stored plan is untouched', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    expect(tab().canSaveChanges()).toBe(false);
    expect(tab().activeVersion()).toBe(1);
  });

  it('blocks the save while the weights do not add up and says why', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    // By hand: the total is not kept at 100 while the teacher splits it.
    tab().autoBalance.set(false);
    tab().addDimension('STYLE');
    expect(tab().total()).toBe(110);
    expect(tab().isDirty()).toBe(true);
    expect(tab().canSaveChanges()).toBe(false);
    const split = tab()
      .checks()
      .find(check => check.id === 'split');
    expect(split?.tone).toBe('warning');
    expect(split?.value).toBe('Sobran 10 %: el total pasa de 100 %');

    tab().adjustWeights();
    expect(tab().total()).toBe(100);
    expect(tab().canSaveChanges()).toBe(true);
  });

  it('saves with the candidate it started from and reports when it activates', () => {
    const settled = vi.fn();
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().changeItem(0, { minimum: 50 });
    service['save'].mockReturnValue(of(stateOf(documentOf([item('correctness', 100)]))));

    tab().saveChanges({ onSettled: settled });

    const call = service['save'].mock.calls[0];
    expect(call[0]).toBe('challenge-1');
    expect(call[1]).toBe('v-1');
    expect((call[2] as GradingPlanDocument).items[0].minimum).toBe(50);
    expect(stateResource.set).toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledWith('Plan guardado y activado');
    expect(settled).toHaveBeenCalledWith(true);
  });

  it('sends a null candidate for a challenge that has none yet', () => {
    render();
    tab().changeItem(0, { minimum: 50 });
    tab().saveChanges();
    expect(service['save'].mock.calls[0][1]).toBeNull();
  });

  it('sends the current unsaved draft to simulation and shows the returned result', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().setThreshold(75);
    tab().openSimulation();
    const cases = [
      {
        caseId: 'case-1',
        items: [{ itemId: 'correctness', state: 'EVALUATED' as const, score: 80 }],
      },
    ];
    const result = { passingThreshold: 75, cases: [] };
    service['simulate'].mockReturnValue(of(result));

    tab().simulate(cases);

    expect(service['simulate']).toHaveBeenCalledWith('challenge-1', tab().draft(), cases);
    expect(tab().simulationResult()).toEqual(result);
    expect(tab().simulationLoading()).toBe(false);
  });

  it('opens the simulation in a drawer that is kept mounted while the scores move', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    expect(tab().simulationOpen()).toBe(false);

    tab().openSimulation();
    fixture.detectChanges();

    expect(tab().simulationOpen()).toBe(true);
    expect(document.body.textContent).toContain('Probar con un estudiante de ejemplo');
    const panel = document.querySelector('app-grading-plan-simulation');
    const drawer = panel?.closest('[role="dialog"]');
    const slider = panel?.querySelector<HTMLInputElement>('input[type="range"]');
    expect(slider).toBeTruthy();

    slider!.value = '40';
    slider!.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();

    // Same nodes: moving a score never rebuilds (or re-animates) the drawer.
    expect(document.querySelector('app-grading-plan-simulation')).toBe(panel);
    expect(panel?.closest('[role="dialog"]')).toBe(drawer);
    expect(panel?.textContent).toContain('40');
  });

  it('does not open the simulation while the plan has problems', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().setThreshold(Number.NaN);
    tab().openSimulation();
    expect(tab().simulationOpen()).toBe(false);
  });

  it('clears stale simulation results when either the draft or case inputs change', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().simulationResult.set({ passingThreshold: 60, cases: [] });
    tab().setThreshold(75);
    expect(tab().simulationResult()).toBeNull();
    tab().simulationResult.set({ passingThreshold: 75, cases: [] });
    tab().clearSimulation();
    expect(tab().simulationResult()).toBeNull();
  });

  it('shows an inline error when the simulation endpoint fails', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    service['simulate'].mockReturnValue(failing(new GradingPlanWriteError(503, 'unavailable')));
    tab().simulate([
      {
        caseId: 'case-1',
        items: [{ itemId: 'correctness', state: 'EVALUATED', score: 80 }],
      },
    ]);
    expect(tab().simulationFailed()).toBe(true);
    expect(tab().simulationLoading()).toBe(false);
  });

  it('keeps the edits on a 409 and saves on top of the current candidate if the teacher goes on', () => {
    const settled = vi.fn();
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().changeItem(0, { minimum: 50 });
    service['save'].mockReturnValueOnce(failing(new GradingPlanWriteError(409, 'conflict')));
    const latest = stateOf(documentOf([item('correctness', 100)]));
    service['read'].mockReturnValue(
      of({
        ...latest,
        candidate: { ...latest.candidate!, planVersionId: 'v-2', version: 2 },
      }),
    );

    tab().saveChanges({ onSettled: settled });

    expect(service['read']).toHaveBeenCalledWith('challenge-1');
    expect(tab().conflictNotice()).toBe(true);
    expect(tab().pendingChanges()).toBe(1);
    expect(toast.warning).toHaveBeenCalled();
    expect(settled).toHaveBeenCalledWith(false);

    tab().keepEditing();
    expect(tab().conflictNotice()).toBe(false);
    service['save'].mockReturnValueOnce(of(latest));
    tab().saveChanges();
    expect(service['save'].mock.calls[1][1]).toBe('v-2');
  });

  it('puts Seguir editando first and the destructive Cargar la versión actual last', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().changeItem(0, { minimum: 50 });
    service['save'].mockReturnValueOnce(failing(new GradingPlanWriteError(409, 'conflict')));
    service['read'].mockReturnValue(of(stateOf(documentOf([item('correctness', 90)]))));
    tab().saveChanges();
    fixture.detectChanges();

    const buttons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.plan-main .inline-actions button',
      ),
    );

    expect(buttons.map(button => button.textContent?.trim())).toEqual([
      'Seguir editando',
      'Cargar la versión actual',
    ]);
    expect(buttons[0].classList.contains('tpi-btn-ghost')).toBe(true);
    expect(buttons[1].classList.contains('tpi-btn-ghost')).toBe(true);
    expect(buttons[1].classList.contains('tpi-danger')).toBe(true);
  });

  it('drops the edits and shows the plan the backend holds when the teacher loads it', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().changeItem(0, { minimum: 50 });
    service['save'].mockReturnValueOnce(failing(new GradingPlanWriteError(409, 'conflict')));
    service['read'].mockReturnValue(
      of(stateOf(documentOf([item('correctness', 90), ai('names', 10)]))),
    );
    tab().saveChanges();

    tab().loadCurrent();

    expect(stateResource.set).toHaveBeenCalledTimes(1);
    expect(tab().conflictNotice()).toBe(false);
  });

  it('places a VALIDATION_ERROR on the item and field of its path', () => {
    render(stateOf(documentOf([item('correctness', 60), ai('names', 40)])));
    tab().changeItem(1, { minimum: 50 });
    service['save'].mockReturnValue(
      failing(
        new GradingPlanWriteError(400, 'invalid', undefined, [
          { field: 'document.items[1].minimum', code: 'VALIDATION_OUT_OF_RANGE' },
        ]),
      ),
    );

    tab().saveChanges();

    expect(
      tab()
        .issuesOfItem(1)
        .map(issue => issue.field),
    ).toEqual(['minimum']);
    expect(
      tab()
        .rows()
        .find(row => row.key === 'item:names')?.hasIssues,
    ).toBe(true);
    expect(tab().rows()[0].hasIssues).toBe(false);
    // The closed row with the invalid field opens by itself.
    expect(tab().isExpanded('item:names')).toBe(true);
    // The summary callout and the marked field say it: no toast repeats them.
    expect(toast.error).not.toHaveBeenCalled();
    expect(tab().saveFailureInline()).toBe(true);

    // Editing clears what the backend said about the previous draft.
    tab().changeItem(1, { minimum: 40 });
    expect(tab().issuesOfItem(1)).toEqual([]);
  });

  it('shows one summary when the backend rejects the plan as a whole', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().changeItem(0, { minimum: 50 });
    service['save'].mockReturnValue(
      failing(
        new GradingPlanWriteError(400, 'invalid', {
          code: 'PRACTICAL_EVALUATION_RUBRIC_INVALID',
          type: undefined,
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
      ),
    );

    tab().saveChanges();

    expect(tab().rejectedAsWhole()).toBe(true);
    // The callout of the rejected plan is the one message.
    expect(toast.error).not.toHaveBeenCalled();
    expect(tab().saveFailureInline()).toBe(true);
  });

  it('loads the prompts of a candidate that waits and approves the plan prompt once', () => {
    const waiting = stateOf(documentOf([item('correctness', 60), ai('names', 40)]), {
      active: null,
      pendingPromptItemIds: ['names'],
    });
    render(waiting);
    expect(service['prompts']).toHaveBeenCalledWith('challenge-1', 'v-1');
    expect(tab().waiting()).toBe(true);
    expect(tab().showReview()).toBe(true);
    expect(tab().reviewEntries()).toEqual([entry]);
    expect(tab().reviewWeights().get('names')).toBe(40);

    service['approveAllPrompts'].mockReturnValue(
      of(stateOf(documentOf([item('correctness', 60), ai('names', 40)]))),
    );
    tab().approvePrompts([entry]);

    expect(service['approveAllPrompts']).toHaveBeenCalledWith('challenge-1', 'v-1');
    expect(service['approvePrompt']).not.toHaveBeenCalled();
    expect(stateResource.set).toHaveBeenCalled();
    expect(tab().approving()).toBeNull();
  });

  it('reviews the prompts of all the AI items together and approves them in one call', () => {
    const other: PlanPromptEntry = {
      ...entry,
      itemId: 'tone',
      prompt: { ...entry.prompt, rubricVersionId: 'r-2' },
    };
    const approved: PlanPromptEntry = {
      ...entry,
      itemId: 'style',
      prompt: { ...entry.prompt, rubricVersionId: 'r-3', approvalStatus: 'APPROVED' },
    };
    service['prompts'].mockReturnValue(of([approved, entry, other]));
    render(
      stateOf(documentOf([ai('names', 30), ai('style', 30), ai('tone', 40)]), {
        active: null,
        pendingPromptItemIds: ['names', 'tone'],
      }),
    );

    expect(tab().showReview()).toBe(true);
    expect(
      tab()
        .reviewEntries()
        .map(value => value.itemId),
    ).toEqual(['names', 'style', 'tone']);

    service['approveAllPrompts'].mockReturnValue(of(stateOf(documentOf([ai('names', 30)]))));
    tab().approvePrompts([entry, other]);

    expect(service['approveAllPrompts']).toHaveBeenCalledTimes(1);
    expect(service['approveAllPrompts']).toHaveBeenCalledWith('challenge-1', 'v-1');
    expect(service['approvePrompt']).not.toHaveBeenCalled();
    expect(tab().approving()).toBeNull();
  });

  it('hides the review while an AI item on screen is not the saved one', () => {
    render(
      stateOf(documentOf([item('correctness', 60), ai('names', 40)]), {
        active: null,
        pendingPromptItemIds: ['names'],
      }),
    );
    expect(tab().showReview()).toBe(true);

    const edited = tab().draft()!;
    tab().draft.set({
      ...edited,
      items: edited.items.map(value =>
        value.itemId === 'names'
          ? { ...value, configuration: { ...value.configuration, label: 'Edited' } }
          : value,
      ),
    });

    expect(tab().showReview()).toBe(false);
  });

  it('reports a failed prompt approval and reads the plan again', () => {
    const other: PlanPromptEntry = { ...entry, itemId: 'tone' };
    service['prompts'].mockReturnValue(of([entry, other]));
    render(
      stateOf(documentOf([ai('names', 60), ai('tone', 40)]), {
        active: null,
        pendingPromptItemIds: ['names', 'tone'],
      }),
    );
    service['approveAllPrompts'].mockReturnValue(failing(new GradingPlanWriteError(400, 'stale')));

    tab().approvePrompts([entry, other]);

    expect(service['approveAllPrompts']).toHaveBeenCalledTimes(1);
    expect(toast.error).toHaveBeenCalled();
    expect(service['read']).toHaveBeenCalledWith('challenge-1');
    expect(tab().approving()).toBeNull();
  });

  it('falls back to per-item approval when the backend does not know the one-call endpoint', () => {
    const other: PlanPromptEntry = { ...entry, itemId: 'tone', planVersionId: 'v-1' };
    service['prompts'].mockReturnValue(of([entry, other]));
    render(
      stateOf(documentOf([ai('names', 60), ai('tone', 40)]), {
        active: null,
        pendingPromptItemIds: ['names', 'tone'],
      }),
    );
    service['approveAllPrompts'].mockReturnValue(
      failing(
        new GradingPlanWriteError(404, 'missing', {
          code: 'ROUTE_NOT_FOUND',
          type: undefined,
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
      ),
    );
    service['approvePrompt'].mockReturnValue(of(undefined));
    service['read'].mockReturnValue(of(stateOf(documentOf([ai('names', 60), ai('tone', 40)]))));

    tab().approvePrompts([entry, other]);

    expect(service['approvePrompt']).toHaveBeenCalledTimes(2);
    expect(toast.success).toHaveBeenCalled();
    expect(tab().approving()).toBeNull();
  });

  it('does not fall back when a 404 names a missing challenge', () => {
    const other: PlanPromptEntry = { ...entry, itemId: 'tone', planVersionId: 'v-1' };
    service['prompts'].mockReturnValue(of([entry, other]));
    render(
      stateOf(documentOf([ai('names', 60), ai('tone', 40)]), {
        active: null,
        pendingPromptItemIds: ['names', 'tone'],
      }),
    );
    service['approveAllPrompts'].mockReturnValue(
      failing(
        new GradingPlanWriteError(404, 'missing', {
          code: 'PRACTICAL_CHALLENGE_NOT_FOUND',
          type: undefined,
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
      ),
    );

    tab().approvePrompts([entry, other]);

    expect(service['approvePrompt']).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalled();
    expect(tab().approving()).toBeNull();
  });

  it('reads the prompts again when the one-call approval fails, so a stale hash is not retried', () => {
    render(
      stateOf(documentOf([item('correctness', 60), ai('names', 40)]), {
        active: null,
        pendingPromptItemIds: ['names'],
      }),
    );
    service['prompts'].mockClear();
    service['approveAllPrompts'].mockReturnValue(failing(new GradingPlanWriteError(400, 'stale')));

    tab().approvePrompts([entry]);

    expect(toast.error).toHaveBeenCalled();
    expect(service['prompts']).toHaveBeenCalledWith('challenge-1', 'v-1');
  });

  it('preserves edits made before and during prompt approval refresh', () => {
    const waiting = stateOf(documentOf([item('correctness', 60), ai('names', 40)]), {
      active: null,
      pendingPromptItemIds: ['names'],
    });
    render(waiting);
    tab().setThreshold(75);
    const refreshed = stateOf(documentOf([item('correctness', 60), ai('names', 40)]));
    const readResponse = new Subject<GradingPlanState>();
    service['approveAllPrompts'].mockReturnValue(readResponse.asObservable());

    tab().approvePrompts([entry]);
    readResponse.next(refreshed);
    readResponse.complete();

    expect(tab().draft()?.passingThreshold).toBe(75);
    expect(tab().isDirty()).toBe(true);
  });

  describe('the private guidance edited in the prompt', () => {
    const pendingState = (extra: Partial<GradingPlanDocument> = {}): GradingPlanState =>
      stateOf(documentOf([ai('names', 100)], extra), {
        active: null,
        pendingPromptItemIds: ['names'],
      });
    const guidance = [{ sectionId: 'tone', title: 'Tono', content: 'Sé amable.' }];

    it('counts an edit of the guidance as a change and goes back to nothing when undone', () => {
      render(pendingState());
      expect(tab().isDirty()).toBe(false);

      tab().changeInstructionSections(guidance);
      expect(tab().draft()?.instructionSections).toEqual(guidance);
      expect(tab().isDirty()).toBe(true);

      tab().changeInstructionSections([]);
      expect(tab().draft()?.instructionSections).toEqual([]);
      expect(tab().isDirty()).toBe(false);
    });

    it('offers the saved prompt to approve until the guidance is edited, then shows the draft', () => {
      render(pendingState());
      tab().focusPromptReview();
      expect(tab().showReview()).toBe(true);
      expect(tab().showPromptPanel()).toBe(true);

      tab().changeInstructionSections(guidance);
      expect(tab().showReview()).toBe(false);
      // The same panel keeps going as the draft, which can be approved at once.
      expect(tab().showPromptPanel()).toBe(true);

      tab().changeInstructionSections([]);
      expect(tab().showReview()).toBe(true);
    });

    it('keeps the own rules a stored plan carries, unchanged, when the guidance is edited', () => {
      render(pendingState({ promptInstructions: 'Own rules.' }));

      tab().changeInstructionSections(guidance);
      tab().saveChanges();

      const sentDocument = service['save'].mock.calls.at(-1)?.[2] as GradingPlanDocument;
      expect(sentDocument.promptInstructions).toBe('Own rules.');
      expect(sentDocument.instructionSections).toEqual(guidance);
    });

    it('shows the issues of the guidance on the prompt, not on any row', () => {
      render(pendingState());

      tab().changeInstructionSections([{ sectionId: 'tone', title: '', content: 'x' }]);

      expect(
        tab()
          .promptIssues()
          .map(issue => `${issue.target}:${issue.index}:${issue.field}:${issue.key}`),
      ).toEqual(['section:0:title:sectionTitleRequired']);
    });

    it('edits the name and the description of an AI criterion in place from the prompt', () => {
      render(pendingState());

      tab().changeCriterionText({ itemId: 'names', description: 'Nombres que dicen qué guardan.' });
      tab().changeCriterionText({ itemId: 'names', label: 'Nombres claros' });

      const edited = tab()
        .draft()
        ?.items.find(item => item.itemId === 'names');
      expect(edited?.configuration.label).toBe('Nombres claros');
      expect(edited?.configuration.description).toBe('Nombres que dicen qué guardan.');
      expect(tab().isDirty()).toBe(true);
      const criterion = tab().promptCriteria()[0];
      expect([criterion.itemId, criterion.index, criterion.label]).toEqual([
        'names',
        0,
        'Nombres claros',
      ]);
    });

    it('keeps the text and says so when the backend answers a plan without the rules that were sent', () => {
      render(pendingState({ promptInstructions: 'Own rules.' }));
      // The backend ignores the field it does not know and answers the plan it already had.
      service['save'].mockReturnValue(of(pendingState()));

      tab().changeInstructionSections(guidance);
      tab().saveChanges();

      expect(tab().draft()?.promptInstructions).toBe('Own rules.');
      expect(tab().isDirty()).toBe(true);
      expect(toast.error).toHaveBeenCalledTimes(1);
      expect(toast.success).not.toHaveBeenCalled();
    });

    it('approving a draft saves the plan and approves it in one request', () => {
      render(pendingState());
      service['approvePrompt'].mockClear();
      service['save'].mockReturnValue(of(pendingState({ instructionSections: guidance })));

      tab().changeInstructionSections(guidance);
      tab().approvePrompts([entry]);

      expect(service['save']).toHaveBeenCalledTimes(1);
      expect(service['save'].mock.calls[0][3]).toBe(true);
      expect(service['approvePrompt']).not.toHaveBeenCalled();
    });

    it('never approves by itself when it saves: the teacher approves the saved prompt', () => {
      render(pendingState());
      service['approvePrompt'].mockClear();
      service['save'].mockReturnValue(of(pendingState({ instructionSections: guidance })));

      tab().changeInstructionSections(guidance);
      tab().saveChanges();

      expect(service['save']).toHaveBeenCalledTimes(1);
      expect(service['approvePrompt']).not.toHaveBeenCalled();
    });
  });

  describe('the single plan prompt', () => {
    const withPrompt = (): GradingPlanState =>
      stateOf(documentOf([item('correctness', 60), ai('names', 40)]), {
        active: null,
        pendingPromptItemIds: ['names'],
      });

    it('shows the state of the prompt on each AI row, from the saved plan', () => {
      render(withPrompt());

      expect(
        tab()
          .aiRows()
          .map(row => row.prompt),
      ).toEqual(['pending']);
      expect(tab().dimensionRows()[0].prompt).toBeNull();
      expect(tab().showPromptPanel()).toBe(false);

      // Editing the criterion makes it a draft again, to approve after saving.
      tab().changeItem(1, { label: 'Otra' });
      expect(
        tab()
          .aiRows()
          .map(row => row.prompt),
      ).toEqual(['draft']);
    });

    it('has no prompt to open when the plan has no AI criteria', () => {
      render(stateOf(documentOf([item('correctness', 100)])));

      expect(tab().aiRows()).toEqual([]);
      tab().focusPromptReview();
      expect(tab().showPromptPanel()).toBe(false);
    });

    it('opens the one prompt drawer and focuses the prompt when the blocked exit sends the teacher to it', async () => {
      render(withPrompt());
      expect(tab().promptOpen()).toBe(false);
      const prompt = (
        tab() as unknown as { promptPanel: () => GradingPlanPromptComponent | undefined }
      ).promptPanel();
      expect(prompt).toBeDefined();
      const reveal = vi.spyOn(prompt!, 'revealNow');

      tab().focusPromptReview();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(tab().promptOpen()).toBe(true);
      expect(tab().showPromptPanel()).toBe(true);
      expect(reveal).toHaveBeenCalled();
      expect(document.body.textContent).toContain('Esto es exactamente lo que recibe la IA');
      // One drawer for the plan: not one per criterion.
      expect(document.querySelectorAll('app-grading-plan-prompt').length).toBe(1);
    });

    it('opens the same prompt from the summary and from an AI row', () => {
      render(withPrompt());
      const host = fixture.nativeElement as HTMLElement;
      tab().setExpanded('item:names', true);
      fixture.detectChanges();

      [...host.querySelectorAll<HTMLButtonElement>('app-grading-plan-item-body button')]
        .find(button => button.textContent?.includes('Revisar y aprobar'))
        ?.click();
      expect(tab().promptOpen()).toBe(true);

      tab().promptOpen.set(false);
      fixture.detectChanges();
      [...host.querySelectorAll<HTMLButtonElement>('app-grading-plan-summary button')]
        .find(button => button.textContent?.includes('Revisar prompt'))
        ?.click();
      expect(tab().promptOpen()).toBe(true);
    });

    it('waits for the plan to load before opening the prompt from a fresh page', () => {
      render(empty);
      tab().focusPromptReview();
      expect(tab().showPromptPanel()).toBe(false);

      stateResource.set(withPrompt());
      fixture.detectChanges();

      expect(tab().promptOpen()).toBe(true);
      expect(tab().showPromptPanel()).toBe(true);
    });
  });

  it('adds a catalog criterion with its default parameters and edits them', () => {
    service['catalog'].mockReturnValue(resource(catalog));
    render(stateOf(documentOf([item('correctness', 100)])));
    expect(tab().catalogChoices()[0].criteria[0].blocked).toBeNull();

    tab().addCriterion(criterion);
    const added = tab().draft()!.items[1];
    expect(added.configuration.params).toEqual({ maxStatements: 25 });
    expect(tab().catalogChoices()[0].criteria[0].blocked).toBe('added');
    expect(tab().criterionOf(added)?.name).toBe('Short functions');
    expect(tab().categoryName(added)).toBe('Functions');

    tab().changeParam(1, { id: 'max_statements', value: 999 });
    expect(tab().draft()?.items[1].configuration.params).toEqual({ maxStatements: 999 });
    expect(
      tab()
        .issuesOfItem(1)
        .map(issue => `${issue.field}:${issue.key}`),
    ).toEqual(['param:max_statements:paramRange']);
    expect(tab().canSaveChanges()).toBe(false);
  });

  it('uses the refactoring rubric metadata for a refactoring plan', () => {
    const catalog = fakeLanguageCatalog();
    catalog.languages.set([
      {
        ...JAVA_LANGUAGE,
        refactoring: {
          applicableDimensions: ['correctness', 'complexity', 'style'],
          availableStyleChecks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
          defaultStyleChecks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
        },
      },
    ]);
    render(stateOf(documentOf([item('correctness', 100)])));
    fixture.componentRef.setInput('challengeType', 'REFACTORING');
    fixture.detectChanges();

    expect(
      tab()
        .dimensionChoices()
        .filter(choice => choice.value === 'COMPLEXITY' || choice.value === 'STYLE')
        .map(choice => choice.blocked),
    ).toEqual([null, null]);
  });

  it('keeps static dimensions blocked for an algorithms plan', () => {
    const catalog = fakeLanguageCatalog();
    catalog.languages.set([
      {
        ...JAVA_LANGUAGE,
        applicableDimensions: ['correctness'],
        refactoring: {
          applicableDimensions: ['correctness', 'complexity', 'style'],
          availableStyleChecks: ['NAMING'],
          defaultStyleChecks: ['NAMING'],
        },
      },
    ]);
    render(stateOf(documentOf([item('correctness', 100)])));

    expect(
      tab()
        .dimensionChoices()
        .filter(choice => choice.value === 'COMPLEXITY' || choice.value === 'STYLE')
        .map(choice => choice.blocked),
    ).toEqual(['notApplicable', 'notApplicable']);
  });

  it('offers a criterion the language cannot grade disabled, with its reason', () => {
    service['catalog'].mockReturnValue(resource(catalog));
    render(stateOf(documentOf([item('correctness', 100)])));
    fixture.componentRef.setInput('language', 'JAVASCRIPT');
    fixture.detectChanges();
    const [choice] = tab().catalogChoices()[0].criteria;
    expect(choice.blocked).toBe('notApplicable');
    expect(choice.reason).toBe('no');
  });

  it('goes back to the saved plan when the changes are discarded', () => {
    render(stateOf(documentOf([item('correctness', 100)])));
    tab().changeItem(0, { weight: 90 });
    expect(tab().pendingChanges()).toBe(1);
    tab().discardChanges();
    expect(tab().pendingChanges()).toBe(0);
  });

  describe('the first run', () => {
    it('offers the levels over the valid Correctness plan, which is not a change', () => {
      service['presets'].mockReturnValue(resource({ language: 'JAVA', presets: [TEST_PRESET] }));
      render();
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(tab().showFirstRun()).toBe(true);
      expect(host.querySelector('app-grading-plan-first-run')).not.toBeNull();
      expect(host.querySelector('app-grading-plan-row')).toBeNull();
      expect(
        tab()
          .draft()
          ?.items.map(entry => [entry.refId, entry.weight]),
      ).toEqual([['CORRECTNESS', 100]]);
      expect(tab().isDirty()).toBe(false);
      expect(
        tab()
          .levelCards()
          .map(card => card.title),
      ).toEqual([TEST_PRESET.name]);
    });

    it('keeps the plan as it is when the teacher starts with Correctness only', () => {
      render();
      tab().startBlank();
      fixture.detectChanges();

      expect(tab().showFirstRun()).toBe(false);
      expect(tab().isDirty()).toBe(false);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-grading-plan-row'),
      ).not.toBeNull();
    });

    it('applies a level at once when nothing would be lost', () => {
      service['presets'].mockReturnValue(resource({ language: 'JAVA', presets: [TEST_PRESET] }));
      render();
      tab().requestPreset(TEST_PRESET.id);

      expect(tab().pendingPreset()).toBeNull();
      expect(tab().presetKey()).toBe(TEST_PRESET.id);
      expect(tab().showFirstRun()).toBe(false);
    });

    it('is not offered for a challenge that already has a plan', () => {
      render(stateOf(documentOf([item('correctness', 100)])));
      expect(tab().showFirstRun()).toBe(false);
    });
  });

  describe('keeping the total at 100', () => {
    const plan = (): GradingPlanState =>
      stateOf(documentOf([item('correctness', 60), item('style', 30), item('complexity', 10)]));
    const weights = (): number[] =>
      tab()
        .draft()!
        .items.map(entry => entry.weight);

    it('moves the other weights in proportion when one moves', () => {
      render(plan());
      tab().changeWeight(0, 80);
      expect(weights()).toEqual([80, 15, 5]);
      expect(tab().total()).toBe(100);
    });

    it('changes only the edited weight when the switch is off, and offers to fit it to 100', () => {
      render(plan());
      tab().autoBalance.set(false);
      tab().changeWeight(0, 80);
      expect(weights()).toEqual([80, 30, 10]);
      expect(tab().total()).toBe(120);

      tab().adjustWeights();
      expect(tab().total()).toBe(100);
    });

    it('makes room for a new item with its default weight', () => {
      render(stateOf(documentOf([item('correctness', 100)])));
      tab().addDimension('STYLE');
      expect(weights()).toEqual([90, 10]);
    });

    it('adds every kind of item as a collapsed row', () => {
      render(stateOf(documentOf([item('correctness', 100)])));
      tab().addDimension('STYLE');
      tab().addCriterion({
        id: 'naming',
        name: 'Naming',
        description: 'Names say what they hold',
        defaultImportance: 'HIGH',
        params: [],
      });
      tab().addAi({ label: 'Explains', description: 'The README explains the solution.' });
      fixture.detectChanges();

      const keys = tab()
        .draft()!
        .items.map(entry => `item:${entry.itemId}`);
      expect(keys.length).toBe(4);
      for (const key of keys.slice(1)) expect(tab().isExpanded(key)).toBe(false);
      const added = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        '[data-row-key="item:style"]',
      );
      expect(added).not.toBeNull();
      expect(added?.querySelector('.row-more button')?.getAttribute('aria-expanded')).toBe('false');
      expect(added?.querySelector<HTMLElement>('.row-body')?.hidden).toBe(true);
    });

    it('gives the weight of a removed item to the others', () => {
      render(plan());
      tab().removeItem(2);
      expect(weights()).toEqual([66.67, 33.33]);
    });
  });

  describe('the code quality group', () => {
    const quality = (itemId: string, weight: number): GradingPlanItem =>
      item(itemId, weight, { refType: 'CATALOG_CRITERION', refId: itemId });
    const plan = (): GradingPlanState =>
      stateOf(
        documentOf([item('correctness', 60), quality('naming', 30), quality('dead_code', 10)]),
      );

    it('bundles the catalog criteria in one row with the sum of their weights', () => {
      render(plan());
      fixture.detectChanges();
      expect(tab().qualityBundled()).toBe(true);
      expect(tab().qualityWeight()).toBe(40);
      expect(
        tab()
          .dimensionRows()
          .map(row => row.key),
      ).toEqual(['item:correctness']);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-row-key="quality"]'),
      ).not.toBeNull();
    });

    it('scales its members in proportion when the group weight moves', () => {
      render(plan());
      tab().changeQualityWeight(20);
      expect(
        tab()
          .draft()!
          .items.map(entry => entry.weight),
      ).toEqual([80, 15, 5]);
    });

    it('keeps the plan as individual weights: the group is never saved', () => {
      render(plan());
      tab().changeQualityWeight(20);
      tab().saveChanges();
      const sent = service['save'].mock.calls[0][2] as GradingPlanDocument;
      expect(sent.items.map(entry => [entry.itemId, entry.weight])).toEqual([
        ['correctness', 80],
        ['naming', 15],
        ['dead_code', 5],
      ]);
    });

    it('opens the group when a member is picked from the legend', () => {
      render(plan());
      tab().jumpTo('item:naming');
      expect(tab().isExpanded('quality')).toBe(true);
      expect(tab().isExpanded('item:naming')).toBe(true);
    });
  });

  describe('removing from the add drawer', () => {
    const plan = (): GradingPlanState =>
      stateOf(
        documentOf([
          item('correctness', 60),
          item('style', 20),
          item('short_functions', 20, { refType: 'CATALOG_CRITERION', refId: 'short_functions' }),
        ]),
      );
    const control = (name: string): HTMLButtonElement | null =>
      document.body.querySelector<HTMLButtonElement>(`[data-focus="${name}"] button`);
    const ids = (): string[] =>
      tab()
        .draft()!
        .items.map(entry => entry.itemId);
    const weights = (): number[] =>
      tab()
        .draft()!
        .items.map(entry => entry.weight);

    const openDrawer = (): void => {
      service['catalog'].mockReturnValue(resource(catalog));
      render(plan());
      tab().openAdd('system');
      fixture.detectChanges();
    };
    const quit = (key: string): void => {
      control(`${key}:remove`)?.click();
      fixture.detectChanges();
    };

    it('takes a dimension out through the same removal as its row, and offers Agregar again', () => {
      openDrawer();
      expect(control('d:STYLE:add')).toBeNull();

      quit('d:STYLE');

      expect(ids()).toEqual(['correctness', 'short_functions']);
      expect(weights()).toEqual([75, 25]);
      expect(tab().isDirty()).toBe(true);
      expect(tab().addMode()).toBe('system');
      expect(document.body.querySelector('app-grading-plan-add-dialog [role="group"]')).toBeNull();
      expect(control('d:STYLE:remove')).toBeNull();
      expect(control('d:STYLE:add')).not.toBeNull();
    });

    it('takes a quality group out from its header with the same weight rebalance', () => {
      openDrawer();

      quit('h:short_functions');

      expect(ids()).toEqual(['correctness', 'style']);
      expect(weights()).toEqual([75, 25]);
      expect(control('h:short_functions:add')).not.toBeNull();
    });
  });

  describe('review fixes', () => {
    const withPrompt = (): GradingPlanState =>
      stateOf(documentOf([item('correctness', 60), ai('names', 40)]), {
        active: null,
        pendingPromptItemIds: ['names'],
      });

    it('closes any other overlay before opening the prompt, so they never stack', () => {
      render(withPrompt());
      tab().openSimulation();
      tab().openAdd('system');
      tab().openManageTemplates();

      tab().focusPromptReview();

      expect(tab().promptOpen()).toBe(true);
      expect(tab().simulationOpen()).toBe(false);
      expect(tab().addMode()).toBeNull();
      expect(tab().templateDialogOpen()).toBe(false);
    });

    it('does not keep a prompt request for a loaded plan without AI criteria', () => {
      render(stateOf(documentOf([item('correctness', 100)])));
      tab().focusPromptReview();
      tab().addAi({ label: 'Nombres', description: 'Claros' });
      fixture.detectChanges();
      expect(tab().promptOpen()).toBe(false);
    });

    it('drops a half-made approval confirmation when the prompt drawer closes', () => {
      render(withPrompt());
      tab().focusPromptReview();
      fixture.detectChanges();
      const prompt = (
        tab() as unknown as { promptPanel: () => GradingPlanPromptComponent | undefined }
      ).promptPanel()!;
      prompt.askApprove();
      expect(prompt.confirmOpen()).toBe(true);

      tab().setPromptOpen(false);
      expect(prompt.confirmOpen()).toBe(false);
    });

    it('keeps the content of the add drawer while it closes', () => {
      render(stateOf(documentOf([item('correctness', 100)])));
      tab().openAdd('ai');
      tab().addAi({ label: 'Nombres', description: 'Claros' });
      expect(tab().addMode()).toBeNull();
      expect(tab().addDialogMode()).toBe('ai');
    });

    it('keeps the level picker when the passing grade changes first, and keeps that grade', () => {
      service['presets'].mockReturnValue(resource({ language: 'JAVA', presets: [TEST_PRESET] }));
      render();
      tab().setThreshold(70);
      expect(tab().isDirty()).toBe(true);
      expect(tab().showFirstRun()).toBe(true);

      tab().pickFirstRunLevel(TEST_PRESET.id);
      expect(tab().showFirstRun()).toBe(false);
      expect(tab().pendingPreset()).toBeNull();
      expect(tab().draft()?.passingThreshold).toBe(70);
      expect(tab().draft()?.items.length).toBeGreaterThan(0);
    });

    it('builds the level cards from the language, not from every edit of the draft', () => {
      service['presets'].mockReturnValue(resource({ language: 'JAVA', presets: [TEST_PRESET] }));
      render(stateOf(documentOf([item('correctness', 60), item('style', 40)])));
      const before = tab().levelCards();
      tab().changeWeight(0, 70);
      expect(tab().levelCards()).toBe(before);
    });

    it('hands the focus to the quality group when the removed row neighbour is inside it', async () => {
      const quality = (itemId: string, weight: number): GradingPlanItem =>
        item(itemId, weight, { refType: 'CATALOG_CRITERION', refId: itemId });
      render(
        stateOf(
          documentOf([item('correctness', 60), quality('naming', 30), quality('dead_code', 10)]),
        ),
      );
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      tab().removeItem(0);
      fixture.detectChanges();
      await fixture.whenStable();
      const group = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-row-key="quality"] .row-more button',
      );
      expect(document.activeElement).toBe(group);
      (fixture.nativeElement as HTMLElement).remove();
    });
  });

  describe('browser fixes', () => {
    it('keeps the summary neutral while the first run waits for a starting point', () => {
      render();
      expect(tab().showFirstRun()).toBe(true);
      expect(tab().splitParts()).toEqual([]);
      expect(
        tab()
          .checks()
          .map(check => check.tone),
      ).toEqual(['neutral', 'neutral', 'neutral']);
      expect(tab().checks()[0].value).toBe('Elegí un punto de partida');
      expect(tab().canSimulate()).toBe(false);
      expect(tab().saveSentence()).toContain('Cuando elijas un punto de partida');

      tab().startBlank();
      expect(tab().splitParts().length).toBe(1);
      expect(tab().canSimulate()).toBe(true);
    });

    it('gives every level card an icon the kit draws in every appearance', () => {
      service['presets'].mockReturnValue(
        resource({
          language: 'JAVA',
          presets: [TEST_PRESET, { ...TEST_PRESET, id: 'b' }, { ...TEST_PRESET, id: 'c' }],
        }),
      );
      render();
      const icons = tab()
        .levelCards()
        .map(card => card.icon);
      expect(icons).toEqual(['star', 'trending-up', 'swords']);
      // The tag writes the share with the separator of the screen.
      expect(tab().levelCards()[0].tag).toMatch(/^Corrección [\d,]+ % · \d+ criterios?$/);
      expect(tab().levelCards()[0].tag).not.toMatch(/\d\.\d/);
    });

    it('says what saving does even when there is nothing to save', () => {
      render(stateOf(documentOf([item('correctness', 100)])));
      expect(tab().saveSentence()).toBe(
        'No hay cambios sin guardar: los intentos nuevos se corrigen con la versión en uso.',
      );
    });
  });

  describe('live fixes', () => {
    const approved = (): GradingPlanState =>
      stateOf(documentOf([item('correctness', 90), ai('names', 10)]), { pendingPromptItemIds: [] });

    it('says the save activates at once when the approved AI criterion is untouched', () => {
      render(approved());
      tab().setThreshold(66);
      tab().changeWeight(0, 80);
      expect(tab().preview()?.activatesNow).toBe(true);
      expect(tab().saveSentence()).toContain('Se activa ahora mismo');
      expect(tab().aiRows()[0].prompt).toBe('approved');
    });

    it('says the save waits when the AI criterion text changes', () => {
      render(approved());
      tab().changeItem(1, { description: 'Otra cosa' });
      expect(tab().preview()?.activatesNow).toBe(false);
      expect(tab().saveSentence()).toContain('Queda como candidata');
      expect(tab().saveSentence()).toContain('Names');
    });

    it('says the save waits when the rubric guidance changes, for every AI criterion', () => {
      render(approved());
      tab().changeInstructionSections([
        { sectionId: 'tone', title: 'Tono', content: 'Sé amable.' },
      ]);
      expect(tab().preview()?.aiItemIds).toEqual(['names']);
    });

    it('says the save waits for a new AI criterion', () => {
      render(approved());
      tab().addAi({ label: 'Nuevo', description: 'Algo' });
      expect(tab().preview()?.activatesNow).toBe(false);
      expect(tab().saveSentence()).toContain('Nuevo');
    });

    it('keeps waiting while the saved prompt is still pending', () => {
      render(
        stateOf(documentOf([item('correctness', 90), ai('names', 10)]), {
          active: null,
          pendingPromptItemIds: ['names'],
        }),
      );
      tab().setThreshold(66);
      expect(tab().preview()?.activatesNow).toBe(false);
    });

    it('names a stored plan as the saved plan, and an edit of it as Personalizada', () => {
      render(stateOf(documentOf([item('correctness', 100)])));
      expect(tab().startName()).toBe('el plan guardado');
      expect(tab().startNote()).toContain('Es el plan que usa este desafío');

      tab().setThreshold(70);
      expect(tab().startName()).toBe('Personalizada');
      expect(tab().startNote()).toBe(
        'Cambiaste el plan guardado. Podés guardarlo como plantilla para reusarlo.',
      );
    });

    it('remembers the level the teacher started from after editing it', () => {
      service['presets'].mockReturnValue(resource({ language: 'JAVA', presets: [TEST_PRESET] }));
      render(stateOf(documentOf([item('correctness', 100)])));
      tab().choosePreset(TEST_PRESET.id);
      expect(tab().startName()).toBe(TEST_PRESET.name);
      expect(tab().presetDescription()).toBe(TEST_PRESET.description);

      tab().setThreshold(70);
      expect(tab().startNote()).toContain(`Partiste de «${TEST_PRESET.name}»`);

      tab().discardChanges();
      expect(tab().startName()).toBe('el plan guardado');
    });
  });

  describe('retest fixes', () => {
    /** Active: no guidance, approved. Candidate: the same plan with a guidance section, pending. */
    const restoredCase = (): GradingPlanState => {
      const active = documentOf([item('correctness', 90), ai('names', 10)]);
      const candidate = {
        ...active,
        instructionSections: [{ sectionId: 'tone', title: 'Tono', content: 'Sé amable.' }],
      };
      return {
        candidate: {
          planVersionId: 'v-2',
          version: 2,
          createdAt: '2026-01-02',
          document: candidate,
        },
        active: { planVersionId: 'v-1', version: 1, createdAt: '2026-01-01', document: active },
        pendingPromptItemIds: ['names'],
      };
    };

    it('says the save activates at once after taking the guidance back to the approved one', () => {
      render(restoredCase());
      expect(tab().preview()?.activatesNow).toBe(false);
      expect(tab().aiRows()[0].prompt).toBe('pending');

      tab().changeInstructionSections([]);
      expect(tab().preview()?.activatesNow).toBe(true);
      expect(tab().saveSentence()).toContain('Se activa ahora mismo');
      expect(tab().aiRows()[0].prompt).toBe('approved');
    });

    it('says the save activates at once when a description is typed back to its approved text', () => {
      const active = documentOf([item('correctness', 90), ai('names', 10)]);
      const edited = documentOf([
        item('correctness', 90),
        {
          ...ai('names', 10),
          configuration: { label: 'Names', description: 'Otra cosa', params: {} },
        },
      ]);
      render({
        candidate: { planVersionId: 'v-2', version: 2, createdAt: '2026-01-02', document: edited },
        active: { planVersionId: 'v-1', version: 1, createdAt: '2026-01-01', document: active },
        pendingPromptItemIds: ['names'],
      });
      expect(tab().preview()?.activatesNow).toBe(false);

      tab().changeItem(1, { description: 'Clear names' });
      expect(tab().preview()?.activatesNow).toBe(true);
    });

    it('writes the share of each group with the separator of the screen', () => {
      render(stateOf(documentOf([item('correctness', 89.84), ai('names', 10.16)])));
      fixture.detectChanges();
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('89,84 % de la nota');
      expect(text).toContain('10,16 % de la nota');
      expect(text).not.toContain('89.84');
    });
  });

  describe('the key that grades the AI criteria', () => {
    const addAiCriterion = (editable: boolean): void => {
      permissions.can.mockReturnValue(true);
      render();
      fixture.componentRef.setInput('courseId', 'course-1');
      fixture.componentRef.setInput('courseEditable', editable);
      tab().addAi({ label: 'Clarity', description: 'Is the code easy to follow' });
      fixture.detectChanges();
    };
    const chip = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-grading-key-chip');

    it('shows which key will grade and offers the action to a professor who can edit', () => {
      addAiCriterion(true);

      expect(chip()?.textContent).toContain('Corrige: la key de la organización');
      expect(chip()?.querySelector('generic-button button')?.textContent).toContain('Usar mi key');
      // It is the first AI criterion of the course: the inline callout offers the same action.
      expect(tab().keyCalloutOpen()).toBe(true);
    });

    it('hides the action for a read-only professor', () => {
      addAiCriterion(false);

      expect(chip()?.textContent).toContain('Corrige: la key de la organización');
      expect(chip()?.querySelector('generic-button')).toBeNull();
      expect(tab().keyCalloutOpen()).toBe(false);
    });

    it('keeps the unsaved rubric when the drawer closes', () => {
      addAiCriterion(true);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
      const before = tab().draft()?.items.length;

      tab().keyDrawerOpen.set(true);
      fixture.detectChanges();
      tab().keyDrawerOpen.set(false);
      fixture.detectChanges();

      expect(tab().draft()?.items.length).toBe(before);
      expect(tab().isDirty()).toBe(true);
      expect(navigate).not.toHaveBeenCalled();
    });
  });
});
