import { HttpErrorResponse } from '@angular/common/http';
import { Component, DebugElement, input, output, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { AssistantUsageBudget } from '../../../data-access/assistant-usage-budget.models';
import {
  AssistantUsageBudgetService,
  AssistantUsageBudgetWriteError,
} from '../../../data-access/assistant-usage-budget.service';
import { AssistantUsageBudgetSectionComponent } from '../../../ui/assistant-usage-budget-section/assistant-usage-budget-section.component';

import { WorkspaceFileDto } from '../../../data-access/practical-challenges.models';
import { GradingProfile } from '../../data-access/auto-grading.models';
import { AutoGradingProfilesStatus, AutoGradingStore } from '../../data-access/auto-grading.store';
import { TestCard } from '../../data-access/cards/test-card.model';
import { of, Subject, throwError } from 'rxjs';
import { ExecutionTargetAssignment } from '../../data-access/execution-target/execution-target.models';
import { ExecutionTargetStore } from '../../data-access/execution-target/execution-target.store';
import { ExecutionTargetService } from '../../data-access/execution-target/execution-target.service';
import {
  compileGradingYaml,
  compileSuitesYaml,
} from '../../data-access/compile/compile-grading-yaml';
import {
  GradingValidationState,
  initialGradingValidationState,
} from '../../data-access/validation/grading-validation.store-slice';
import { ExecutionLimitsFormComponent } from '../../ui/execution-limits-form/execution-limits-form.component';
import { GradingYamlPanelComponent } from '../../ui/grading-yaml-panel/grading-yaml-panel.component';
import { TestCardsSectionComponent } from '../test-cards-section/test-cards-section.component';
import { AutoGradingPageComponent } from './auto-grading-page.component';

/** Stands in for the test cards section, which has its own spec and needs the real store. */
@Component({ selector: 'app-test-cards-section', template: '' })
class TestCardsSectionStubComponent {
  readonly testFiles = input<readonly WorkspaceFileDto[]>([]);
  readonly language = input<{
    readonly javaTestSelectors: boolean;
    readonly gradingProfile: string | null;
  } | null>(null);
}

/** Stands in for the YAML panel, which has its own spec and loads Monaco lazily. */
@Component({ selector: 'app-grading-yaml-panel', template: '' })
class GradingYamlPanelStubComponent {
  readonly compiledYaml = input.required<string>();
  readonly publishedYaml = input<string | null>(null);
  readonly cardsCount = input<number>(0);
  readonly cardErrors = input<readonly unknown[]>([]);
  readonly blockedReason = input<string | null>(null);
  readonly targetChange = input<unknown>(null);
  readonly retiredIds = input<readonly string[]>([]);
  readonly review = output<void>();
}

const SAMPLE_PROFILE: GradingProfile = {
  id: 'java21-junit',
  displayName: 'Java 21 + JUnit 5',
  desktopToolchainImage: null,
  cardTypes: [],
  limits: {
    defaultTimeoutSec: 120,
    maxTimeoutSec: 120,
    timeoutOptionsSec: [30, 60, 120],
    defaultMemoryMb: 1024,
    maxMemoryMb: 1024,
    memoryOptionsMb: [256, 512, 1024],
  },
};

/** The protected handlers of the budget section, reached as the template reaches them. */
interface BudgetSectionInternals {
  changeMode(mode: string): void;
  changeValue(value: string): void;
}

describe('AutoGradingPageComponent', () => {
  const storedBudget = signal<AssistantUsageBudget | undefined>(undefined);
  const budgetError = signal<unknown>(undefined);
  const budgetResource = {
    isLoading: (): boolean => false,
    error: (): unknown => budgetError(),
    hasValue: (): boolean => storedBudget() !== undefined,
    value: (): AssistantUsageBudget | undefined => storedBudget(),
    set: vi.fn((value: AssistantUsageBudget) => storedBudget.set(value)),
    reload: vi.fn(),
  };
  let budgetChallengeId: () => string | undefined = () => undefined;
  const budgetService = {
    budget: vi.fn((challengeId: () => string | undefined) => {
      budgetChallengeId = challengeId;
      return budgetResource;
    }),
    save: vi.fn(),
  };
  const canReadBudget = signal(true);
  const canEditBudget = signal(true);
  const permissions = {
    can: (capability: string): boolean =>
      capability === 'readAssistantUsageBudget'
        ? canReadBudget()
        : capability === 'editAssistantUsageBudget'
          ? canEditBudget()
          : true,
  };
  const toast = { success: vi.fn(), error: vi.fn() };
  let fixture: ComponentFixture<AutoGradingPageComponent>;
  let component: AutoGradingPageComponent;

  const profilesSignal = signal<GradingProfile[]>([]);
  const statusSignal = signal<AutoGradingProfilesStatus>('idle');
  const selectedProfileIdSignal = signal<string | null>(null);
  const timeoutSecSignal = signal<number | null>(null);
  const memoryMbSignal = signal<number | null>(null);
  const timeoutOptionsSignal = signal<number[]>([]);
  const memoryOptionsSignal = signal<number[]>([]);
  const limitsRaisedSignal = signal<boolean>(false);
  const yamlInvalidSignal = signal<boolean>(false);
  const yamlErrorLineSignal = signal<number | null>(null);
  const cardsSignal = signal<TestCard[]>([]);
  const retiredIdsSignal = signal<string[]>([]);
  const cardErrorsSignal = signal<Record<string, Record<string, string>>>({});
  const suitesUnsupportedSignal = signal<boolean>(false);
  const canSaveSignal = signal<boolean>(true);
  const saveReasonSignal = signal<string | null>(null);
  const validationSignal = signal<GradingValidationState>(initialGradingValidationState);
  const compiledYamlSignal = signal<string>('schemaVersion: 1\nprofile: java21-junit\n');

  const loadProfilesMock = vi.fn();
  const applyGradingYamlMock = vi.fn();
  const TARGET_ASSIGNMENT: ExecutionTargetAssignment = {
    testsRepo: 'org/repo',
    testsPath: 'tests',
    availableTargets: [
      { id: 1, name: 'Jenkins UTN', kind: 'JENKINS', isDefault: true, active: true },
      { id: 2, name: 'Actions org', kind: 'GITHUB_ACTIONS', isDefault: false, active: true },
    ],
    assignedTargetId: null,
    effectiveTargetId: 1,
    locked: false,
    lockReason: null,
  };
  const targetService = { get: vi.fn(), assign: vi.fn() };
  const selectProfileMock = vi.fn();
  const setTimeoutSecMock = vi.fn();
  const setMemoryMbMock = vi.fn();
  const resetMock = vi.fn();
  const gradingYamlChangedMock = vi.fn();
  const clearServerErrorsMock = vi.fn();
  const markAllTouchedMock = vi.fn();
  const markSavedMock = vi.fn();

  const storeMock = {
    profiles: profilesSignal,
    profilesStatus: statusSignal,
    selectedProfileId: selectedProfileIdSignal,
    timeoutSec: timeoutSecSignal,
    memoryMb: memoryMbSignal,
    timeoutOptions: timeoutOptionsSignal,
    memoryOptions: memoryOptionsSignal,
    limitsRaised: limitsRaisedSignal,
    yamlInvalid: yamlInvalidSignal,
    yamlErrorLine: yamlErrorLineSignal,
    cards: cardsSignal,
    retiredIds: retiredIdsSignal,
    markSaved: markSavedMock,
    suitesUnsupported: suitesUnsupportedSignal,
    canSaveGradingConfig: canSaveSignal,
    saveDisabledReason: saveReasonSignal,
    setLanguage: vi.fn(),
    compiledYaml: compiledYamlSignal,
    loadProfiles: loadProfilesMock,
    applyGradingYaml: applyGradingYamlMock,
    selectProfile: selectProfileMock,
    setTimeoutSec: setTimeoutSecMock,
    setMemoryMb: setMemoryMbMock,
    reset: resetMock,
    gradingYamlChanged: gradingYamlChangedMock,
    validation: validationSignal,
    clearServerErrors: clearServerErrorsMock,
    cardErrors: cardErrorsSignal,
    markAllTouched: markAllTouchedMock,
  };

  beforeEach(() => {
    vi.clearAllMocks();
    profilesSignal.set([]);
    statusSignal.set('idle');
    selectedProfileIdSignal.set(null);
    timeoutSecSignal.set(null);
    memoryMbSignal.set(null);
    timeoutOptionsSignal.set([]);
    memoryOptionsSignal.set([]);
    limitsRaisedSignal.set(false);
    yamlInvalidSignal.set(false);
    yamlErrorLineSignal.set(null);
    cardsSignal.set([]);
    retiredIdsSignal.set([]);
    suitesUnsupportedSignal.set(false);
    canSaveSignal.set(true);
    saveReasonSignal.set(null);
    validationSignal.set(initialGradingValidationState);
    compiledYamlSignal.set('schemaVersion: 1\nprofile: java21-junit\n');
    cardErrorsSignal.set({});
    Element.prototype.scrollIntoView = vi.fn();

    targetService.get.mockReset().mockReturnValue(of(TARGET_ASSIGNMENT));
    targetService.assign.mockReset();
    TestBed.configureTestingModule({
      imports: [AutoGradingPageComponent],
      providers: [
        { provide: AutoGradingStore, useValue: storeMock },
        { provide: ExecutionTargetService, useValue: targetService },
        { provide: AssistantUsageBudgetService, useValue: budgetService },
        { provide: PermissionsService, useValue: permissions },
        { provide: ToastService, useValue: toast },
        ExecutionTargetStore,
        provideFakeI18n({
          'autoGrading.title': 'Ejecución y límites',
          'autoGrading.executionTitle': 'Ejecución',
          'autoGrading.notConfigured': 'Sin configurar',
          'autoGrading.summary.runsOn': 'Se ejecuta en {{ target }}.',
          'autoGrading.target.label': 'Destino de ejecución',
          'autoGrading.target.summaryDefault': 'Por defecto: {{ name }}',
          'autoGrading.target.kind.JENKINS': 'Jenkins',
          'autoGrading.target.kind.GITHUB_ACTIONS': 'GitHub Actions',
          'autoGrading.target.saveFailed': 'No se pudo guardar el destino.',
          'autoGrading.target.unavailable': 'El destino elegido ya no está disponible.',
          'autoGrading.loading': 'Cargando perfiles...',
          'autoGrading.errorTitle': 'Error al cargar perfiles',
          'autoGrading.errorDescription': 'No se pudo conectar con el servicio.',
          'autoGrading.retry': 'Reintentar',
          'autoGrading.emptyTitle': 'No hay perfiles disponibles',
          'autoGrading.emptyDescription': 'No se encontraron perfiles.',
          'autoGrading.invalidYamlTitle': 'Archivo YAML inválido',
          'autoGrading.invalidYamlDescription':
            'El archivo tests/grading.yml contiene errores o no es un mapeo válido. Corregilo para continuar.',
          'autoGrading.invalidYamlAtLine':
            'El archivo tests/grading.yml tiene un error de formato en la línea {{ line }}. Corregí esa línea en el editor YAML para seguir configurando la corrección.',
          'grading.errors.UNSUPPORTED_PROFILE': 'El perfil no está disponible en el Sandbox.',
          'grading.errors.LIMIT_EXCEEDED': 'Supera el máximo de {{ max }}.',
          'autoGrading.saveBar.blockedErrorsOne': 'Hay 1 prueba con errores.',
          'autoGrading.saveBar.blockedErrorsMany': 'Hay {{ count }} pruebas con errores.',
          'autoGrading.saveBar.blockedEmpty': 'Agregá al menos una prueba.',
          'autoGrading.yamlPanel.open': 'Ver YAML y cambios',
          'assistantUsageBudget.bar.text': 'Asistente de IA: {{ change }}',
          'assistantUsageBudget.bar.change': '{{ from }} → {{ to }}',
          'assistantUsageBudget.bar.unlimited': 'sin límite',
          'assistantUsageBudget.bar.turns': '{{ count }} turnos',
          'assistantUsageBudget.bar.turnsOne': '1 turno',
          'assistantUsageBudget.bar.invalid': 'valor inválido',
          'autoGrading.yamlPanel.title': 'YAML y cambios',
          'autoGrading.yamlPanel.subtitle':
            'Mirá el YAML que se guardaría y qué cambia respecto de lo publicado.',
        }),
      ],
    });
    TestBed.overrideComponent(AutoGradingPageComponent, {
      remove: {
        imports: [TestCardsSectionComponent, GradingYamlPanelComponent],
      },
      add: {
        imports: [TestCardsSectionStubComponent, GradingYamlPanelStubComponent],
      },
    });

    fixture = TestBed.createComponent(AutoGradingPageComponent);
    component = fixture.componentInstance;
  });

  it('renders the translated title', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const heading = host.querySelector('generic-title [role="heading"]');
    expect(heading).not.toBeNull();
    expect(heading?.textContent?.trim()).toBe('Ejecución');
  });

  it('keeps "Ejecución y límites" as the accessible name of the page region', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.auto-grading-page')?.getAttribute('aria-label')).toBe(
      'Ejecución y límites',
    );
  });

  describe('execution card (Figma 7.1)', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const lineText = (testId: string): string =>
      host().querySelector(`[data-testid="${testId}"]`)?.textContent?.replace(/\s+/g, ' ').trim() ??
      '';
    const yamlButton = (): HTMLButtonElement | null =>
      host().querySelector<HTMLButtonElement>('[data-testid="open-yaml"] button');

    beforeEach(() => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(60);
      memoryMbSignal.set(512);
      timeoutOptionsSignal.set([30, 60, 120]);
      memoryOptionsSignal.set([256, 512, 1024]);
    });

    it('edits the profile, the CI and the limits right in the card, with no panel to open', () => {
      fixture.detectChanges();
      const card = host().querySelector('[data-testid="execution-card"]');
      expect(card?.querySelector('app-execution-limits-form')).not.toBeNull();
      expect(host().querySelector('[data-testid="configure"]')).toBeNull();
      expect(host().querySelector('generic-edit-view')).toBeNull();
    });

    it('says where it runs in the header of the card', () => {
      fixture.componentRef.setInput('testsScope', { testsRepo: 'org/repo', testsPath: 'tests' });
      fixture.detectChanges();
      expect(lineText('execution-secondary')).toContain('Se ejecuta en Jenkins.');
    });

    it('omits "Se ejecuta en" while there is no target', () => {
      fixture.detectChanges();
      expect(lineText('execution-secondary')).not.toContain('Se ejecuta en');
    });

    it('offers "Ver YAML y cambios" as a button in the header of the card, with no menu', () => {
      fixture.detectChanges();
      expect(yamlButton()?.textContent).toContain('Ver YAML y cambios');
      expect(host().querySelector('.auto-grading-card-actions generic-dropdown')).toBeNull();
    });

    it('opens the YAML drawer from the button', () => {
      fixture.detectChanges();
      expect(component.yamlDrawerOpen()).toBe(false);
      yamlButton()?.click();
      fixture.detectChanges();
      expect(component.yamlDrawerOpen()).toBe(true);
    });
  });

  it('uses a level 2 heading because the authoring page already owns the level 1', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const heading = host.querySelector('generic-title [role="heading"]');
    expect(heading?.getAttribute('aria-level')).toBe('2');
  });

  it('allows leaving the page immediately (canLeave returns true)', () => {
    expect(component.canLeave('/challenges')).toBe(true);
  });

  it('calls loadProfiles on initialization', () => {
    fixture.detectChanges();
    expect(loadProfilesMock).toHaveBeenCalledTimes(1);
  });

  it('renders GenericSkeleton shaped as the form and an accessible announcement when status is loading', () => {
    statusSignal.set('loading');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-spinner')).toBeNull();

    const loadingRegion = host.querySelector('.auto-grading-page-loading');
    expect(loadingRegion).not.toBeNull();
    expect(loadingRegion?.getAttribute('role')).toBe('status');
    expect(loadingRegion?.getAttribute('aria-live')).toBe('polite');
    expect(loadingRegion?.textContent).toContain('Cargando perfiles...');

    // The skeleton has the shape of the three figures of the execution card.
    const skeletonContainer = loadingRegion?.querySelector('.auto-grading-stats');
    expect(skeletonContainer).not.toBeNull();
    expect(skeletonContainer?.getAttribute('aria-hidden')).toBe('true');

    const skeletons = host.querySelectorAll('generic-skeleton');
    expect(skeletons.length).toBe(3);

    expect(host.querySelector('app-execution-limits-form')).toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();
    expect(host.querySelector('generic-empty-state')).toBeNull();
  });

  it('sets aria-busy to true on the container while loading and clears it when loaded', () => {
    statusSignal.set('loading');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const pageContainer = host.querySelector('.auto-grading-page');
    expect(pageContainer?.getAttribute('aria-busy')).toBe('true');

    statusSignal.set('loaded');
    profilesSignal.set([SAMPLE_PROFILE]);
    fixture.detectChanges();

    expect(pageContainer?.getAttribute('aria-busy')).toBeNull();
  });

  it('renders GenericCallout with alert role and retry button when status is error', () => {
    statusSignal.set('error');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const callout = host.querySelector('generic-callout');
    expect(callout).not.toBeNull();
    expect(callout?.textContent).toContain('Error al cargar perfiles');
    expect(callout?.textContent).toContain('No se pudo conectar con el servicio.');

    const alertElement = host.querySelector('[role="alert"]');
    expect(alertElement).not.toBeNull();

    const retryButton = host.querySelector<HTMLButtonElement>('generic-callout button');
    expect(retryButton).not.toBeNull();
    retryButton?.click();

    // 1 call from ngOnInit, 1 from retry button
    expect(loadProfilesMock).toHaveBeenCalledTimes(2);
  });

  it('renders GenericEmptyState in a polite live region when status is loaded and profiles is empty', () => {
    statusSignal.set('loaded');
    profilesSignal.set([]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const emptyRegion = host.querySelector('.auto-grading-page-empty');
    expect(emptyRegion).not.toBeNull();
    expect(emptyRegion?.getAttribute('role')).toBe('status');
    expect(emptyRegion?.getAttribute('aria-live')).toBe('polite');

    const emptyState = host.querySelector('generic-empty-state');
    expect(emptyState).not.toBeNull();
    expect(emptyState?.textContent).toContain('No hay perfiles disponibles');
    expect(host.querySelector('app-execution-limits-form')).toBeNull();
    expect(host.querySelector('generic-empty-state button')).toBeNull();
  });

  it('renders ExecutionLimitsFormComponent when status is loaded with profiles', () => {
    statusSignal.set('loaded');
    profilesSignal.set([SAMPLE_PROFILE]);
    selectedProfileIdSignal.set('java21-junit');
    timeoutSecSignal.set(120);
    memoryMbSignal.set(1024);
    timeoutOptionsSignal.set([30, 60, 120]);
    memoryOptionsSignal.set([256, 512, 1024]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-spinner')).toBeNull();
    expect(host.querySelector('generic-skeleton')).toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();
    expect(host.querySelector('generic-empty-state')).toBeNull();

    expect(host.querySelector('.auto-grading-summary')).not.toBeNull();
    expect(host.querySelector('app-execution-limits-form')).not.toBeNull();
  });

  describe('assistant turn budget', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const card = (): HTMLElement | null => host().querySelector('[data-testid="budget-card"]');
    const bar = (): HTMLElement | null => host().querySelector('[data-testid="budget-bar"]');
    const form = (): AssistantUsageBudgetSectionComponent | undefined =>
      fixture.debugElement.query(By.directive(AssistantUsageBudgetSectionComponent))
        ?.componentInstance as AssistantUsageBudgetSectionComponent | undefined;
    const typeTurns = (value: string): void => {
      (form() as unknown as BudgetSectionInternals).changeValue(value);
      fixture.detectChanges();
    };

    beforeEach(() => {
      vi.clearAllMocks();
      canReadBudget.set(true);
      canEditBudget.set(true);
      budgetError.set(undefined);
      storedBudget.set({ challengeId: 'c-1', maxTurns: 5, updatedAt: null });
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
    });

    it('edits the budget in its own card, beside the execution one', () => {
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      expect(card()).not.toBeNull();
      expect(host().querySelector('[data-testid="execution-card"]')).not.toBeNull();
      expect(form()?.budget()).toEqual({ challengeId: 'c-1', maxTurns: 5, updatedAt: null });
      expect(form()?.readOnly()).toBe(false);
      expect(bar()).toBeNull();
      expect(budgetChallengeId()).toBe('c-1');
    });

    it('shows the budget read-only to a viewer who may read it but not change it', () => {
      canEditBudget.set(false);
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      expect(form()?.readOnly()).toBe(true);
      expect(host().querySelector('[data-testid="budget-read-only"]')).not.toBeNull();
    });

    it('neither shows nor reads the budget without the permission to read it', () => {
      canReadBudget.set(false);
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      expect(card()).toBeNull();
      expect(budgetChallengeId()).toBeUndefined();
    });

    it('waits for the challenge to have an id before showing the budget', () => {
      fixture.detectChanges();

      expect(card()).toBeNull();
      expect(budgetChallengeId()).toBeUndefined();
    });

    it('offers a retry when the budget cannot be read, and none for a 403', () => {
      budgetError.set(new HttpErrorResponse({ status: 500 }));
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();
      const failure = (): HTMLElement | null =>
        host().querySelector('[data-testid="budget-load-error"]');

      expect(failure()?.querySelector('generic-button')).not.toBeNull();
      expect(form()).toBeUndefined();

      budgetError.set(new HttpErrorResponse({ status: 403 }));
      fixture.detectChanges();
      expect(failure()?.querySelector('generic-button')).toBeNull();
    });

    it('opens a save bar with the change and saves it', () => {
      const saved: AssistantUsageBudget = {
        challengeId: 'c-1',
        maxTurns: 9,
        updatedAt: '2026-11-21T10:00:00Z',
      };
      budgetService.save.mockReturnValue(of(saved));
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      typeTurns('9');

      expect(bar()?.textContent).toContain('Asistente de IA: 5 turnos → 9 turnos');
      expect(host().querySelector('[data-testid="budget-pending"]')).not.toBeNull();
      component.saveBudgetChange();
      fixture.detectChanges();

      expect(budgetService.save).toHaveBeenCalledWith('c-1', { maxTurns: 9 });
      expect(budgetResource.set).toHaveBeenCalledWith(saved);
      expect(toast.success).toHaveBeenCalledWith('assistantUsageBudget.saved');
      expect(component.budgetDirty()).toBe(false);
      expect(bar()).toBeNull();
    });

    it('says the change in words, from unlimited and with one turn', () => {
      storedBudget.set({ challengeId: 'c-1', maxTurns: null, updatedAt: null });
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();
      (form() as unknown as BudgetSectionInternals & { changeMode(mode: string): void }).changeMode(
        'custom',
      );
      typeTurns('1');

      expect(component.budgetChangeText()).toBe('sin límite → 1 turno');
    });

    it('keeps Guardar off while the value is not valid', () => {
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      typeTurns('0');

      expect(bar()?.textContent).toContain('valor inválido');
      expect(
        host().querySelector<HTMLButtonElement>('[data-testid="budget-save"] button')?.disabled,
      ).toBe(true);
    });

    it('explains a 404 with its own title and body and offers no retry', () => {
      budgetError.set(new HttpErrorResponse({ status: 404 }));
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();
      const failure = host().querySelector('[data-testid="budget-load-error"]');

      expect(component.budgetLoadError()).toEqual({
        title: 'assistantUsageBudget.errors.loadNotFound',
        body: 'assistantUsageBudget.errors.loadNotFoundBody',
        retry: false,
      });
      expect(failure?.textContent).toContain('assistantUsageBudget.errors.loadNotFoundBody');
      expect(failure?.querySelector('generic-button')).toBeNull();
    });

    it('tells that the budget only applies to the attempts opened after saving', () => {
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      const scope = host().querySelector('[data-testid="budget-scope"]');
      expect(scope?.tagName.toLowerCase()).toBe('app-help-hint');
      expect(scope?.closest('.auto-grading-card-head')).not.toBeNull();
      expect(card()?.getAttribute('aria-labelledby')).toBe(
        host().querySelector('[data-testid="budget-card"] generic-title')?.getAttribute('id'),
      );
    });

    it('drops the change and closes the bar when cancelled', () => {
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();
      typeTurns('9');

      component.cancelBudgetChange();
      fixture.detectChanges();

      expect(component.budgetDirty()).toBe(false);
      expect(bar()).toBeNull();
      expect(budgetService.save).not.toHaveBeenCalled();
    });

    it('keeps the change and the bar when the save fails', () => {
      budgetService.save.mockReturnValue(
        throwError(() => new AssistantUsageBudgetWriteError(500, 'rejected')),
      );
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();
      typeTurns('9');

      component.saveBudgetChange();
      fixture.detectChanges();

      expect(toast.error).toHaveBeenCalledWith('assistantUsageBudget.errors.save');
      expect(component.budgetDirty()).toBe(true);
      expect(bar()).not.toBeNull();
    });

    it.each([
      [403, 'assistantUsageBudget.errors.forbidden'],
      [404, 'assistantUsageBudget.errors.notFound'],
      [500, 'assistantUsageBudget.errors.save'],
    ])('explains a %i when saving the budget', (status, key) => {
      budgetService.save.mockReturnValue(
        throwError(() => new AssistantUsageBudgetWriteError(status, 'rejected')),
      );
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      component.saveBudget({ maxTurns: null });

      expect(toast.error).toHaveBeenCalledWith(key);
      expect(component.budgetSaving()).toBe(false);
    });

    it('holds back leaving and warns the browser while the budget has an unsaved value', () => {
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();
      expect(component.canLeave('/courses')).toBe(true);

      typeTurns('9');

      expect(component.budgetDirty()).toBe(true);
      expect(component.canLeave('/courses')).toBe(false);
      // The budget has its own Save: it does not mark the grading.yml as changed.
      expect(component.isDirty()).toBe(false);
      const unload = new Event('beforeunload', { cancelable: true });
      component.onBeforeUnload(unload);
      expect(unload.defaultPrevented).toBe(true);
    });

    it('holds back leaving while a budget save is in flight', () => {
      fixture.componentRef.setInput('challengeId', 'c-1');
      fixture.detectChanges();

      component.budgetSaving.set(true);

      expect(component.canLeave('/courses')).toBe(false);
    });
  });

  describe('limits in the execution card', () => {
    beforeEach(() => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      timeoutOptionsSignal.set([30, 60, 120]);
      memoryOptionsSignal.set([256, 512, 1024]);
      fixture.detectChanges();
    });

    it('tellsTheProfessorWhenASavedLimitWasRaisedToTheProfileMinimum', () => {
      limitsRaisedSignal.set(true);
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          '[data-testid="limits-raised-notice"]',
        ),
      ).not.toBeNull();
    });

    it('showsNoRaisedNoticeWhenTheSavedLimitsWereKept', () => {
      limitsRaisedSignal.set(false);
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          '[data-testid="limits-raised-notice"]',
        ),
      ).toBeNull();
    });
  });

  describe('execution target', () => {
    beforeEach(() => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      timeoutOptionsSignal.set([30, 60, 120]);
      memoryOptionsSignal.set([256, 512, 1024]);
      fixture.componentRef.setInput('testsScope', { testsRepo: 'org/repo', testsPath: 'tests' });
      fixture.detectChanges();
    });

    it('asksForTheAssignmentOfTheChallengeAndShowsOnlyTheTargetNameInTheSummary', () => {
      expect(targetService.get).toHaveBeenCalledWith({ testsRepo: 'org/repo', testsPath: 'tests' });
      const target =
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="execution-secondary"]')
          ?.textContent ?? '';
      expect(target).toContain('Jenkins');
      expect(target).not.toContain('Jenkins UTN');
      expect(target).not.toContain('Por defecto');
    });

    it('showsTheTargetChosenInTheFormInTheHeaderOfTheCard', () => {
      const summaryTarget = (): string | null | undefined =>
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="execution-secondary"]')
          ?.textContent;
      expect(summaryTarget()).toContain('Jenkins');

      component.onTargetChange('GITHUB_ACTIONS');
      fixture.detectChanges();

      expect(summaryTarget()).toContain('GitHub Actions');
      expect(summaryTarget()).not.toContain('Actions org');
    });

    it('doesNotAskWithoutAScope', () => {
      targetService.get.mockClear();
      fixture.componentRef.setInput('testsScope', null);
      fixture.detectChanges();

      expect(targetService.get).not.toHaveBeenCalled();
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="execution-secondary"]'),
      ).toBeNull();
    });

    it('offersJenkinsAndGitHubActionsInTheForm', () => {
      fixture.detectChanges();

      const form = fixture.debugElement.query(By.directive(ExecutionLimitsFormComponent))
        .componentInstance as ExecutionLimitsFormComponent;
      expect(form.targetOptions().map(option => option.value)).toEqual([
        'JENKINS',
        'GITHUB_ACTIONS',
      ]);
    });

    it('keepsTheLoadedTargetsInTheFormWhileTheyAreRequestedAgain', () => {
      fixture.detectChanges();
      targetService.get.mockReturnValueOnce(new Subject<ExecutionTargetAssignment>());

      // A reload, or the reload after a save, asks again while the old answer is still valid.
      component.executionTarget.load({ testsRepo: 'org/repo', testsPath: 'tests' });
      fixture.detectChanges();

      const form = fixture.debugElement.query(By.directive(ExecutionLimitsFormComponent))
        .componentInstance as ExecutionLimitsFormComponent;
      expect(component.executionTarget.status()).toBe('loading');
      expect(form.targetsLoading()).toBe(false);
      expect(form.targetOptions().length).toBe(2);
    });

    it('countsAChangedTargetAsUnsavedChanges', () => {
      expect(component.targetPending()).toBe(false);

      component.onTargetChange('GITHUB_ACTIONS');

      expect(component.targetPending()).toBe(true);
      expect(component.isDirty()).toBe(true);
    });

    /** A valid card worth the 100 points, so the page Save is not blocked. */
    const readyToSave = (): void => {
      cardsSignal.set([
        {
          uid: 'card-1',
          typeId: 'methods',
          name: 'Suma',
          id: 'suma',
          idEdited: false,
          points: 100,
          scoring: 'proportional',
          visibility: 'tests',
          className: 'ej4.SumaTest',
          methods: ['suma'],
          collapsed: false,
        },
      ]);
      fixture.detectChanges();
    };

    it('keepsTheChosenTargetWithoutSendingIt: it stays pending until the page Save', () => {
      component.onTargetChange('GITHUB_ACTIONS');

      expect(targetService.assign).not.toHaveBeenCalled();
      expect(component.targetPending()).toBe(true);
      expect(component.isDirty()).toBe(true);
    });

    it('savesTheChosenTargetWithThePageSaveBeforeTheGradingYaml', () => {
      targetService.assign.mockReturnValue(
        of({ ...TARGET_ASSIGNMENT, assignedTargetId: 2, effectiveTargetId: 2 }),
      );
      const asked: boolean[] = [];
      component.saveRequested.subscribe(done => {
        asked.push(true);
        done(true);
      });
      readyToSave();
      component.onTargetChange('GITHUB_ACTIONS');

      component.onSave();

      expect(targetService.assign).toHaveBeenCalledWith(
        { testsRepo: 'org/repo', testsPath: 'tests' },
        2,
      );
      expect(asked).toEqual([true]);
      expect(component.targetPending()).toBe(false);
    });

    it('clearsTheAssignmentWhenTheDefaultIsChosenAgain', () => {
      targetService.get.mockReturnValue(
        of({ ...TARGET_ASSIGNMENT, assignedTargetId: 2, effectiveTargetId: 2 }),
      );
      fixture.componentRef.setInput('testsScope', { testsRepo: 'org/other', testsPath: 'tests' });
      fixture.detectChanges();
      targetService.assign.mockReturnValue(of(TARGET_ASSIGNMENT));
      component.saveRequested.subscribe(done => done(true));
      readyToSave();
      component.onTargetChange('JENKINS');

      component.onSave();

      expect(targetService.assign).toHaveBeenCalledWith(
        { testsRepo: 'org/other', testsPath: 'tests' },
        null,
      );
    });

    it('showsTheErrorAndEndsTheSaveWhenTheAssignmentFails', () => {
      targetService.assign.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      const asked: boolean[] = [];
      component.saveRequested.subscribe(() => asked.push(true));
      readyToSave();
      component.onTargetChange('GITHUB_ACTIONS');

      component.onSave();
      fixture.detectChanges();

      expect(component.targetError()).toBe('No se pudo guardar el destino.');
      expect(component.isSaving()).toBe(false);
      expect(component.targetPending()).toBe(true);
      // Nothing else is sent when the CI could not be assigned.
      expect(asked).toEqual([]);
    });

    it('explainsThatTheTargetIsLockedWhenTheSandboxRefusesTheChange', () => {
      targetService.assign.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 409 })),
      );
      readyToSave();
      component.onTargetChange('GITHUB_ACTIONS');

      component.onSave();

      expect(component.isSaving()).toBe(false);
      expect(component.targetError()).toBe('autoGrading.target.locked');
    });

    it('doesNotCallTheSandboxWhenTheTargetDidNotChange', () => {
      component.saveRequested.subscribe(done => done(true));
      readyToSave();

      component.onSave();

      expect(targetService.assign).not.toHaveBeenCalled();
    });
  });

  describe('challenge scope (point 1)', () => {
    it('resets the store before loading when the page is created', () => {
      fixture.componentRef.setInput('challengeId', 'challenge-a');
      fixture.detectChanges();

      expect(resetMock).toHaveBeenCalledTimes(1);
      expect(loadProfilesMock).toHaveBeenCalledTimes(1);
      expect(resetMock.mock.invocationCallOrder[0]).toBeLessThan(
        loadProfilesMock.mock.invocationCallOrder[0],
      );
    });

    it('resets and reloads when the challenge id changes (A then B)', () => {
      fixture.componentRef.setInput('challengeId', 'challenge-a');
      fixture.detectChanges();
      resetMock.mockClear();
      loadProfilesMock.mockClear();

      fixture.componentRef.setInput('challengeId', 'challenge-b');
      fixture.detectChanges();

      expect(resetMock).toHaveBeenCalledTimes(1);
      expect(loadProfilesMock).toHaveBeenCalledTimes(1);
      expect(resetMock.mock.invocationCallOrder[0]).toBeLessThan(
        loadProfilesMock.mock.invocationCallOrder[0],
      );
    });

    it('does not reload when the same challenge id is set again', () => {
      fixture.componentRef.setInput('challengeId', 'challenge-a');
      fixture.detectChanges();
      resetMock.mockClear();
      loadProfilesMock.mockClear();

      fixture.componentRef.setInput('challengeId', 'challenge-a');
      fixture.detectChanges();

      expect(resetMock).not.toHaveBeenCalled();
      expect(loadProfilesMock).not.toHaveBeenCalled();
    });

    it('resets the store when the page is destroyed', () => {
      fixture.componentRef.setInput('challengeId', 'challenge-a');
      fixture.detectChanges();
      resetMock.mockClear();

      fixture.destroy();

      expect(resetMock).toHaveBeenCalledTimes(1);
    });
  });

  describe('Sandbox errors of section 1 (HU-8.3-T9)', () => {
    beforeEach(() => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      validationSignal.set({
        ...initialGradingValidationState,
        status: 'invalid',
        yaml: 'yaml-1',
        errorCount: 2,
        errors: [
          {
            field: 'profile',
            rule: 'UNSUPPORTED_PROFILE',
            params: {},
            target: { kind: 'execution', field: 'profile' },
          },
          {
            field: 'limits.timeoutSec',
            rule: 'LIMIT_EXCEEDED',
            params: { max: 60 },
            target: { kind: 'execution', field: 'timeoutSec' },
          },
        ],
      });
    });

    it('passes each error to its control of the limits form', () => {
      fixture.detectChanges();
      const form = fixture.debugElement.query(By.directive(ExecutionLimitsFormComponent))
        .componentInstance as ExecutionLimitsFormComponent;

      expect(form.profileServerError()).toBe('El perfil no está disponible en el Sandbox.');
      expect(form.timeoutServerError()).toBe('Supera el máximo de 60.');
      expect(form.memoryServerError()).toBe('');
    });

    it('clears the errors of the control that is edited', () => {
      fixture.detectChanges();

      component.onProfileChange('python3-pytest');
      component.onTimeoutChange(60);
      component.onMemoryChange(512);

      expect(clearServerErrorsMock.mock.calls).toEqual([
        [{ kind: 'execution', field: 'profile' }],
        [{ kind: 'execution', field: 'timeoutSec' }],
        [{ kind: 'execution', field: 'memoryMb' }],
      ]);
    });
  });

  describe('gradingYaml integration', () => {
    const SAMPLE_INITIAL_YAML = `schemaVersion: 1
profile: java21-junit
limits:
  timeoutSec: 120
  memoryMb: 1024
suites:
  - id: public
    name: Public tests
`;

    it('passes gradingYaml input to the store on load', () => {
      fixture.componentRef.setInput('gradingYaml', SAMPLE_INITIAL_YAML);
      fixture.componentRef.setInput('challengeId', 'challenge-a');
      fixture.detectChanges();

      expect(applyGradingYamlMock).toHaveBeenCalledWith(SAMPLE_INITIAL_YAML);
      expect(loadProfilesMock).toHaveBeenCalledTimes(1);
    });

    it('emits patched gradingYaml on profile change while preserving other YAML contents', () => {
      fixture.componentRef.setInput('gradingYaml', SAMPLE_INITIAL_YAML);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();

      const emitted: string[] = [];
      component.gradingYamlChange.subscribe(val => emitted.push(val));

      selectProfileMock.mockImplementation((id: string) => {
        selectedProfileIdSignal.set(id);
      });

      component.onProfileChange('python3-pytest');

      expect(selectProfileMock).toHaveBeenCalledWith('python3-pytest');
      expect(emitted.length).toBe(1);
      expect(emitted[0]).toContain('profile: python3-pytest');
      expect(emitted[0]).toContain('suites:');
      expect(emitted[0]).toContain('id: public');
    });

    it('emits patched gradingYaml on timeout change', () => {
      fixture.componentRef.setInput('gradingYaml', SAMPLE_INITIAL_YAML);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();

      const emitted: string[] = [];
      component.gradingYamlChange.subscribe(val => emitted.push(val));

      setTimeoutSecMock.mockImplementation((sec: number) => {
        timeoutSecSignal.set(sec);
      });

      component.onTimeoutChange(60);

      expect(setTimeoutSecMock).toHaveBeenCalledWith(60);
      expect(emitted.length).toBe(1);
      expect(emitted[0]).toContain('timeoutSec: 60');
      expect(emitted[0]).toContain('suites:');
    });

    it('emits patched gradingYaml on memory change', () => {
      fixture.componentRef.setInput('gradingYaml', SAMPLE_INITIAL_YAML);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();

      const emitted: string[] = [];
      component.gradingYamlChange.subscribe(val => emitted.push(val));

      setMemoryMbMock.mockImplementation((mb: number) => {
        memoryMbSignal.set(mb);
      });

      component.onMemoryChange(512);

      expect(setMemoryMbMock).toHaveBeenCalledWith(512);
      expect(emitted.length).toBe(1);
      expect(emitted[0]).toContain('memoryMb: 512');
      expect(emitted[0]).toContain('suites:');
    });

    it('renders generic-callout tone danger instead of the form when store reports yamlInvalid', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      yamlInvalidSignal.set(true);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const callout = host.querySelector('generic-callout[tone="danger"]');
      expect(callout).not.toBeNull();
      expect(callout?.textContent).toContain('Archivo YAML inválido');
      expect(callout?.textContent).toContain(
        'El archivo tests/grading.yml contiene errores o no es un mapeo válido. Corregilo para continuar.',
      );
      expect(host.querySelector('app-execution-limits-form')).toBeNull();
    });

    it('names the line of the YAML error the store found', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      yamlInvalidSignal.set(true);
      yamlErrorLineSignal.set(4);
      fixture.detectChanges();

      const callout = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-callout[tone="danger"]',
      );
      expect(callout?.textContent).toContain('error de formato en la línea 4');
      expect(callout?.textContent).not.toContain('no es un mapeo válido');
    });

    it('names the line of the YAML error a limit change hit, never the parser message', () => {
      fixture.componentRef.setInput(
        'gradingYaml',
        'schemaVersion: 1\nprofile: java21-junit\nlimits:\n  timeoutSec: 60\n memoryMb: 512\n',
      );
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();

      component.onTimeoutChange(60);
      fixture.detectChanges();

      const callout = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-callout[tone="danger"]',
      );
      expect(callout?.textContent).toContain('error de formato en la línea 5');
      expect(callout?.textContent).not.toContain('mapping items');
    });

    it('reverts store on timeout change, skips emitting, and shows danger callout when gradingYaml is invalid', () => {
      const INVALID_YAML = ': [invalid yaml';
      fixture.componentRef.setInput('gradingYaml', INVALID_YAML);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();

      const emitted: string[] = [];
      component.gradingYamlChange.subscribe(val => emitted.push(val));

      component.onTimeoutChange(60);
      fixture.detectChanges();

      expect(setTimeoutSecMock).toHaveBeenCalledWith(60);
      // Reverted back to 120
      expect(setTimeoutSecMock).toHaveBeenCalledWith(120);
      expect(emitted.length).toBe(0);

      const host = fixture.nativeElement as HTMLElement;
      const callout = host.querySelector('generic-callout[tone="danger"]');
      expect(callout).not.toBeNull();
      expect(callout?.textContent).toContain('Archivo YAML inválido');
      expect(host.querySelector('app-execution-limits-form')).toBeNull();
    });

    it('reverts store on profile change, skips emitting, and shows danger callout when gradingYaml is invalid', () => {
      const INVALID_YAML = '- list item 1\n- list item 2';
      fixture.componentRef.setInput('gradingYaml', INVALID_YAML);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();

      const emitted: string[] = [];
      component.gradingYamlChange.subscribe(val => emitted.push(val));

      component.onProfileChange('python3-pytest');
      fixture.detectChanges();

      expect(selectProfileMock).toHaveBeenCalledWith('python3-pytest');
      expect(selectProfileMock).toHaveBeenCalledWith('java21-junit');
      expect(emitted.length).toBe(0);

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('generic-callout[tone="danger"]')).not.toBeNull();
      expect(host.querySelector('app-execution-limits-form')).toBeNull();
    });

    it('reverts store on memory change, skips emitting, and shows danger callout when gradingYaml is invalid', () => {
      const INVALID_YAML = ': [invalid yaml';
      fixture.componentRef.setInput('gradingYaml', INVALID_YAML);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();

      const emitted: string[] = [];
      component.gradingYamlChange.subscribe(val => emitted.push(val));

      component.onMemoryChange(512);
      fixture.detectChanges();

      expect(setMemoryMbMock).toHaveBeenCalledWith(512);
      expect(setMemoryMbMock).toHaveBeenCalledWith(1024);
      expect(emitted.length).toBe(0);

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('generic-callout[tone="danger"]')).not.toBeNull();
      expect(host.querySelector('app-execution-limits-form')).toBeNull();
    });
  });

  describe('test cards written to gradingYaml', () => {
    const FILE_YAML = `schemaVersion: 1
profile: java21-junit
limits:
  timeoutSec: 60
  memoryMb: 512
suites: []
`;
    const LOADED_CARD: TestCard = {
      uid: 'uid-1',
      typeId: 'methods',
      name: 'Casos base',
      id: 'base-tests',
      idEdited: true,
      points: 100,
      scoring: 'proportional',
      visibility: 'tests',
      className: 'a.BaseTest',
      methods: ['testOne'],
      collapsed: false,
    };
    let emitted: string[];

    /**
     * Opens the page on `FILE_YAML` with the profile loaded, as the authoring page does.
     * @param loadedCards cards the store reads from the file
     */
    function open(loadedCards: TestCard[] = []): void {
      applyGradingYamlMock.mockImplementation(() => cardsSignal.set(loadedCards));
      emitted = [];
      component.gradingYamlChange.subscribe(yaml => emitted.push(yaml));
      fixture.componentRef.setInput('gradingYaml', FILE_YAML);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set('java21-junit');
      timeoutSecSignal.set(60);
      memoryMbSignal.set(512);
      fixture.detectChanges();
    }

    it('addingACardEmitsTheCompiledYaml', () => {
      open();

      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted).toEqual([
        compileGradingYaml({
          profileId: 'java21-junit',
          timeoutSec: 60,
          memoryMb: 512,
          cards: [LOADED_CARD],
        }),
      ]);
      expect(emitted[0]).toContain('id: base-tests');
    });

    it('writesTheRetiredIdsInTheSameDraftAsTheSuites', () => {
      open([LOADED_CARD]);

      cardsSignal.set([]);
      retiredIdsSignal.set(['base-tests']);
      fixture.detectChanges();

      expect(emitted).toEqual([`${FILE_YAML}retiredIds:\n  - base-tests\n`]);
    });

    it('writesTheRetiredIdsWhenOnlyTheyChangeAfterASave', () => {
      open([LOADED_CARD]);

      emitted.length = 0;
      retiredIdsSignal.set(['base-tests']);
      fixture.detectChanges();

      expect(emitted).toHaveLength(1);
      expect(emitted[0]).toContain('retiredIds:\n  - base-tests\n');
    });

    it('writesTheRetiredIdsWhenCompilingAWholeNewFile', () => {
      open();
      fixture.componentRef.setInput('gradingYaml', null);
      fixture.detectChanges();
      emitted.length = 0;

      retiredIdsSignal.set(['gone']);
      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted[0]).toContain('retiredIds:\n  - gone\n');
    });

    it('writesOnlyTheSuitesAndKeepsTheRestOfTheFile', () => {
      open();
      const handWritten =
        '# Challenge 3\nschemaVersion: 1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
        'limits: {timeoutSec: 60, memoryMb: 512}\nsuites: []\n';
      fixture.componentRef.setInput('gradingYaml', handWritten);
      fixture.detectChanges();

      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted).toEqual([
        '# Challenge 3\nschemaVersion: 1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
          `limits: {timeoutSec: 60, memoryMb: 512}\n${compileSuitesYaml([LOADED_CARD])}`,
      ]);
    });

    it('compilesTheWholeFileWhenThereIsNone', () => {
      open();
      fixture.componentRef.setInput('gradingYaml', null);
      fixture.detectChanges();

      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted).toEqual([
        compileGradingYaml({
          profileId: 'java21-junit',
          timeoutSec: 60,
          memoryMb: 512,
          cards: [LOADED_CARD],
        }),
      ]);
    });

    it('openingWithSuitesDoesNotEmit', () => {
      open([LOADED_CARD]);
      fixture.detectChanges();

      expect(cardsSignal()).toEqual([LOADED_CARD]);
      expect(emitted).toEqual([]);
    });

    it('collapsingACardDoesNotEmit', () => {
      open([LOADED_CARD]);

      cardsSignal.set([{ ...LOADED_CARD, collapsed: true }]);
      fixture.detectChanges();

      expect(emitted).toEqual([]);
    });

    it('doesNotReloadTheCardsFromItsOwnEmission', () => {
      open();
      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      fixture.componentRef.setInput('gradingYaml', emitted[0]);
      fixture.detectChanges();

      expect(applyGradingYamlMock).toHaveBeenCalledTimes(1);
      expect(cardsSignal()).toEqual([LOADED_CARD]);
    });

    it('aLimitsChangeKeepsTheSuitesOfTheCards', () => {
      open();
      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();
      fixture.componentRef.setInput('gradingYaml', emitted[0]);
      fixture.detectChanges();
      setTimeoutSecMock.mockImplementation((value: number) => timeoutSecSignal.set(value));

      component.onTimeoutChange(30);

      expect(emitted.length).toBe(2);
      expect(emitted[1]).toContain('timeoutSec: 30');
      expect(emitted[1]).toContain('id: base-tests');
    });

    it('neverEmitsWhenTheYamlIsInvalid', () => {
      open();
      yamlInvalidSignal.set(true);

      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted).toEqual([]);
    });

    it('neverEmitsWhenTheSuitesAreUnsupported', () => {
      open();
      suitesUnsupportedSignal.set(true);

      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted).toEqual([]);
    });

    it('patchesTheSuitesOfAnExistingFileEvenWithoutAProfile', () => {
      open();
      selectedProfileIdSignal.set(null);

      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted).toHaveLength(1);
      expect(emitted[0]).toContain('id: base-tests');
    });

    it('neverCompilesANewFileBeforeAProfileIsSelected', () => {
      open();
      fixture.componentRef.setInput('gradingYaml', null);
      selectedProfileIdSignal.set(null);
      fixture.detectChanges();
      emitted.length = 0;

      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      expect(emitted).toEqual([]);
    });

    it('doesNotEmitWhenTheCompiledTextEqualsTheFile', () => {
      open([LOADED_CARD]);
      const sameText = compileGradingYaml({
        profileId: 'java21-junit',
        timeoutSec: 60,
        memoryMb: 512,
        cards: [LOADED_CARD],
      });
      fixture.componentRef.setInput('gradingYaml', sameText);
      fixture.detectChanges();

      cardsSignal.set([{ ...LOADED_CARD }]);
      fixture.detectChanges();

      expect(emitted).toEqual([]);
    });

    it('openingTheTabValidatesTheLoadedTextOnce', () => {
      open([LOADED_CARD]);
      fixture.detectChanges();

      expect(gradingYamlChangedMock).toHaveBeenCalledTimes(1);
      expect(gradingYamlChangedMock).toHaveBeenCalledWith(FILE_YAML);
      expect(applyGradingYamlMock).toHaveBeenCalledTimes(1);
    });

    it('openingTheTabWithoutAFileDoesNotValidate', () => {
      applyGradingYamlMock.mockImplementation(() => cardsSignal.set([]));
      fixture.componentRef.setInput('gradingYaml', null);
      fixture.detectChanges();

      expect(gradingYamlChangedMock).not.toHaveBeenCalled();
    });

    it('reportsItsOwnEmissionToTheValidationWithoutReloadingTheCards', () => {
      open();
      gradingYamlChangedMock.mockClear();
      cardsSignal.set([LOADED_CARD]);
      fixture.detectChanges();

      fixture.componentRef.setInput('gradingYaml', emitted[0]);
      fixture.detectChanges();

      expect(gradingYamlChangedMock).toHaveBeenCalledTimes(1);
      expect(gradingYamlChangedMock).toHaveBeenCalledWith(emitted[0]);
      expect(applyGradingYamlMock).toHaveBeenCalledTimes(1);
    });

    it('reportsAChangeFromOutsideAfterApplyingIt', () => {
      open();
      gradingYamlChangedMock.mockClear();
      const outside = FILE_YAML.replace('timeoutSec: 60', 'timeoutSec: 30');

      fixture.componentRef.setInput('gradingYaml', outside);
      fixture.detectChanges();

      expect(applyGradingYamlMock).toHaveBeenLastCalledWith(outside);
      expect(gradingYamlChangedMock).toHaveBeenCalledWith(outside);
      expect(applyGradingYamlMock.mock.invocationCallOrder.at(-1)).toBeLessThan(
        gradingYamlChangedMock.mock.invocationCallOrder[0],
      );
      expect(emitted).toEqual([]);
    });

    // tpi-practical-challenge#656: a composed challenge is validated and written with the suite map
    // the backend derives on save, or the Sandbox reads a frontend Vitest suite with Java syntax.
    describe('in a composed challenge', () => {
      const COMPOSED_FILES: WorkspaceFileDto[] = [
        {
          path: 'tests/composition-evaluation.json',
          content: JSON.stringify({ selected_components: ['api', 'web'] }),
        },
        {
          path: 'tests/components/api/src/test/java/a/BaseTest.java',
          content: 'class BaseTest {}',
        },
        {
          path: 'tests/components/web/tests/hidden/bug-fix.test.js',
          content: "it('ok', () => {});",
        },
      ];
      const WEB_CARD: TestCard = {
        ...LOADED_CARD,
        uid: 'uid-2',
        typeId: 'class',
        id: 'web',
        className: 'tests/hidden/bug-fix.test.js',
        methods: [],
      };

      it('writesTheSuiteMapNextToTheCards', () => {
        fixture.componentRef.setInput('testFiles', COMPOSED_FILES);
        open();

        cardsSignal.set([LOADED_CARD, WEB_CARD]);
        fixture.detectChanges();

        expect(emitted).toHaveLength(1);
        expect(emitted[0]).toMatch(/\nsuite_to_component:\n {2}base-tests: api\n {2}web: web\n$/);
      });

      it('validatesTheTextWithTheMapWithoutRewritingTheDraft', () => {
        const unmapped = FILE_YAML.replace(
          'suites: []',
          'suites:\n  - id: web\n    select:\n      classes: ["tests/hidden/bug-fix.test.js"]',
        );
        fixture.componentRef.setInput('testFiles', COMPOSED_FILES);
        applyGradingYamlMock.mockImplementation(() => cardsSignal.set([]));
        component.gradingYamlChange.subscribe(yaml => emitted.push(yaml));
        emitted = [];
        fixture.componentRef.setInput('gradingYaml', unmapped);
        fixture.detectChanges();

        expect(gradingYamlChangedMock).toHaveBeenCalledWith(
          `${unmapped}suite_to_component:\n  web: web\n`,
        );
        expect(emitted).toEqual([]);
      });

      // Review of PR 2932: the map also depends on the hidden tests and the evaluation, so a change
      // of those files with the same grading.yml must revalidate, never rewriting the draft.
      it('revalidatesWithTheNewMapWhenOnlyTheTestFilesChange', () => {
        const unmapped = FILE_YAML.replace(
          'suites: []',
          'suites:\n  - id: web\n    select:\n      classes: ["tests/hidden/bug-fix.test.js"]',
        );
        fixture.componentRef.setInput('testFiles', COMPOSED_FILES);
        applyGradingYamlMock.mockImplementation(() => cardsSignal.set([]));
        component.gradingYamlChange.subscribe(yaml => emitted.push(yaml));
        emitted = [];
        fixture.componentRef.setInput('gradingYaml', unmapped);
        fixture.detectChanges();
        gradingYamlChangedMock.mockClear();

        // The Vitest file moves to the api folder: the suite now belongs to api.
        fixture.componentRef.setInput('testFiles', [
          COMPOSED_FILES[0],
          COMPOSED_FILES[1],
          { ...COMPOSED_FILES[2], path: 'tests/components/api/tests/hidden/bug-fix.test.js' },
        ]);
        fixture.detectChanges();

        expect(gradingYamlChangedMock).toHaveBeenCalledTimes(1);
        expect(gradingYamlChangedMock).toHaveBeenCalledWith(
          `${unmapped}suite_to_component:\n  web: api\n`,
        );
        expect(emitted).toEqual([]);
      });

      it('doesNotRevalidateWhenAFileOutsideTheMapInputsChanges', () => {
        fixture.componentRef.setInput('testFiles', COMPOSED_FILES);
        applyGradingYamlMock.mockImplementation(() => cardsSignal.set([]));
        fixture.componentRef.setInput('gradingYaml', FILE_YAML);
        fixture.detectChanges();
        gradingYamlChangedMock.mockClear();

        fixture.componentRef.setInput('testFiles', [
          ...COMPOSED_FILES,
          { path: 'frontend/src/index.js', content: 'export {};' },
        ]);
        fixture.detectChanges();

        expect(gradingYamlChangedMock).not.toHaveBeenCalled();
      });
    });
  });

  it('renders the test cards section with the template files and the language of the challenge', () => {
    const files: WorkspaceFileDto[] = [
      { path: 'tests/src/test/java/a/HiddenTest.java', content: 'class HiddenTest {}' },
    ];
    statusSignal.set('loaded');
    profilesSignal.set([SAMPLE_PROFILE]);
    fixture.componentRef.setInput('testFiles', files);
    fixture.detectChanges();

    const section = fixture.debugElement.query(
      element => element.componentInstance instanceof TestCardsSectionStubComponent,
    );
    const stub = section.componentInstance as TestCardsSectionStubComponent;
    expect(stub.testFiles()).toEqual(files);
    expect(stub.language()?.javaTestSelectors).toBe(true);
    expect(stub.language()?.gradingProfile).toBe('java21-junit');
  });

  it('offers the test cards of a composition even when the challenge language authors tests as files', () => {
    statusSignal.set('loaded');
    profilesSignal.set([SAMPLE_PROFILE]);
    fixture.componentRef.setInput('languageCode', 'JAVASCRIPT');
    fixture.componentRef.setInput('testFiles', [
      { path: '.tpi/composition.json', content: '{}' },
      {
        path: 'tests/components/web/src/sum.spec.ts',
        content: "it('adds, but slowly', () => {});",
      },
    ]);
    fixture.detectChanges();

    const section = fixture.debugElement.query(
      element => element.componentInstance instanceof TestCardsSectionStubComponent,
    );
    expect(section).not.toBeNull();
  });

  const cardsSection = (): DebugElement | null =>
    fixture.debugElement.query(
      element => element.componentInstance instanceof TestCardsSectionStubComponent,
    );

  it.each([
    ['JAVASCRIPT', 'tests/hidden/index.spec.js'],
    ['TYPESCRIPT', 'tests/hidden/index.spec.ts'],
    ['CSHARP', 'tests/hidden/SumTests.cs'],
  ])('offers the test cards of a %s challenge without a composition', (language, path) => {
    statusSignal.set('loaded');
    profilesSignal.set([SAMPLE_PROFILE]);
    fixture.componentRef.setInput('languageCode', language);
    fixture.componentRef.setInput('testFiles', [{ path, content: '' }]);
    fixture.detectChanges();

    expect(cardsSection()).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'autoGrading.languageFileTests',
    );
  });

  it('keeps the file-tests note of a language without a grading profile', () => {
    statusSignal.set('loaded');
    profilesSignal.set([SAMPLE_PROFILE]);
    fixture.componentRef.setInput('languageCode', 'SQL');
    fixture.componentRef.setInput('testFiles', [{ path: 'tests/hidden/check.sql', content: '' }]);
    fixture.detectChanges();

    expect(cardsSection()).toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'autoGrading.languageFileTests',
    );
  });

  describe('yaml panel (HU-9.3-T3)', () => {
    const PANEL_CARD: TestCard = {
      uid: 'card-1',
      typeId: 'methods',
      name: 'Suma',
      id: 'suma',
      idEdited: false,
      points: 100,
      scoring: 'proportional',
      visibility: 'tests',
      className: 'ej4.SumaTest',
      methods: ['suma'],
      collapsed: false,
    };

    const yamlPanel = (): GradingYamlPanelStubComponent =>
      fixture.debugElement.query(
        element => element.componentInstance instanceof GradingYamlPanelStubComponent,
      ).componentInstance as GradingYamlPanelStubComponent;

    it('tells the panel why the page cannot save when no card carries a field error', () => {
      applyGradingYamlMock.mockImplementation(() => undefined);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set(SAMPLE_PROFILE.id);
      cardsSignal.set([{ ...PANEL_CARD, className: '' }]);
      canSaveSignal.set(false);
      saveReasonSignal.set('Corregí los errores marcados en las pruebas.');
      fixture.componentInstance.yamlDrawerOpen.set(true);
      fixture.detectChanges();

      expect(yamlPanel().blockedReason()).toBe('Corregí los errores marcados en las pruebas.');
    });

    it('passes no reason to the panel while the page can save', () => {
      applyGradingYamlMock.mockImplementation(() => undefined);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set(SAMPLE_PROFILE.id);
      cardsSignal.set([PANEL_CARD]);
      canSaveSignal.set(true);
      fixture.componentInstance.yamlDrawerOpen.set(true);
      fixture.detectChanges();

      expect(yamlPanel().blockedReason()).toBeNull();
    });

    it('delegates to onBlockedSave and closes the drawer when review is emitted from the yaml panel', () => {
      const blockedSpy = vi.spyOn(fixture.componentInstance, 'onBlockedSave');
      fixture.componentInstance.yamlDrawerOpen.set(true);

      fixture.componentInstance.onYamlReview();

      expect(fixture.componentInstance.yamlDrawerOpen()).toBe(false);
      expect(blockedSpy).toHaveBeenCalled();
    });

    it('offers the to-top button even when the host hides the save bar', () => {
      applyGradingYamlMock.mockImplementation(() => undefined);
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set(SAMPLE_PROFILE.id);
      cardsSignal.set([PANEL_CARD]);
      fixture.componentRef.setInput('showSaveBar', false);
      fixture.componentInstance.showToTop.set(true);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('#editor-bar')).toBeNull();
      expect(host.querySelector('#to-top')).not.toBeNull();
    });

    it('compares the text the Save writes, with the comments the patch keeps', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set(SAMPLE_PROFILE.id);
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.componentRef.setInput(
        'gradingYaml',
        '# Challenge 3\nschemaVersion: 1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
          'limits:\n  timeoutSec: 120\n  memoryMb: 1024\nsuites: []\n',
      );
      component.yamlDrawerOpen.set(true);
      fixture.detectChanges();

      const panel = fixture.debugElement.query(
        element => element.componentInstance instanceof GradingYamlPanelStubComponent,
      );
      const shown = (panel.componentInstance as GradingYamlPanelStubComponent).compiledYaml();
      expect(shown).toContain('# Challenge 3');
      expect(shown).toContain('image: custom@sha256:1');
    });

    it('offers "Ver YAML y cambios" once the profiles are loaded', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('[data-testid="open-yaml"]')?.textContent).toContain(
        'Ver YAML y cambios',
      );
    });

    it('keeps the YAML panel closed until the button is pressed', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('app-grading-yaml-panel')).toBeNull();
    });

    it('opens the panel with the compiled YAML when the button is pressed', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      compiledYamlSignal.set('schemaVersion: 1\nprofile: java21-junit\nsuites: []\n');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      host.querySelector<HTMLButtonElement>('[data-testid="open-yaml"] button')?.click();
      fixture.detectChanges();

      const panel = fixture.debugElement.query(
        element => element.componentInstance instanceof GradingYamlPanelStubComponent,
      );
      expect(panel).not.toBeNull();
      expect((panel.componentInstance as GradingYamlPanelStubComponent).compiledYaml()).toBe(
        'schemaVersion: 1\nprofile: java21-junit\nsuites: []\n',
      );
    });

    it('passes no published YAML while the challenge has never been published', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      fixture.componentInstance.yamlDrawerOpen.set(true);
      fixture.detectChanges();

      const panel = fixture.debugElement.query(
        element => element.componentInstance instanceof GradingYamlPanelStubComponent,
      );
      expect((panel.componentInstance as GradingYamlPanelStubComponent).publishedYaml()).toBeNull();
    });

    it('passes the published YAML down when the host provides one', () => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      fixture.componentRef.setInput('publishedGradingYaml', 'schemaVersion: 1\nprofile: old\n');
      fixture.componentInstance.yamlDrawerOpen.set(true);
      fixture.detectChanges();

      const panel = fixture.debugElement.query(
        element => element.componentInstance instanceof GradingYamlPanelStubComponent,
      );
      expect((panel.componentInstance as GradingYamlPanelStubComponent).publishedYaml()).toBe(
        'schemaVersion: 1\nprofile: old\n',
      );
    });
  });

  describe('E6 — Save bar, Unsaved Changes, and Profile notices', () => {
    beforeEach(() => {
      statusSignal.set('loaded');
      profilesSignal.set([SAMPLE_PROFILE]);
      selectedProfileIdSignal.set(SAMPLE_PROFILE.id);
      timeoutSecSignal.set(120);
      memoryMbSignal.set(1024);
      fixture.detectChanges();
    });

    it('renders app-save-bar at the bottom of the page', () => {
      const saveBar = (fixture.nativeElement as HTMLElement).querySelector('app-save-bar');
      expect(saveBar).not.toBeNull();
      expect(component.saveBarStatus()).toBe('none');
      expect(component.isDirty()).toBe(false);
      expect(component.canLeave()).toBe(true);
    });

    const validCard = (): TestCard => ({
      uid: 'card-1',
      typeId: 'methods',
      name: 'Suma',
      id: 'suma',
      idEdited: false,
      points: 100,
      scoring: 'proportional',
      visibility: 'tests',
      className: 'ej4.SumaTest',
      methods: ['suma'],
      collapsed: false,
    });

    /** A saved baseline with one valid card, then an edit that leaves it ready to save. */
    function editSoItIsReadyToSave(): void {
      cardsSignal.set([validCard()]);
      compiledYamlSignal.set('schemaVersion: 1\nprofile: java21-junit\nsuites: [a]\n');
      fixture.detectChanges();
      compiledYamlSignal.set('schemaVersion: 1\nprofile: java21-junit\nsuites: [b]\n');
      fixture.detectChanges();
    }

    it('starts with nothing to save: the baseline is the YAML compiled when the profiles load', () => {
      expect(component.isDirty()).toBe(false);
      expect(component.saveBarStatus()).toBe('none');
      expect(component.canLeave()).toBe(true);
    });

    it('has a pending change when the load raised a saved limit, and saving the raised value clears it', () => {
      // A saved config below the profile minimum: the store raises it while the profiles load.
      limitsRaisedSignal.set(true);
      fixture.componentRef.setInput('challengeId', 'challenge-raised');
      fixture.detectChanges();
      // The saved config has a test, so nothing but the raised limit is pending.
      cardsSignal.set([validCard()]);
      fixture.detectChanges();

      expect(component.isDirty()).toBe(true);
      expect(component.saveBlocker()).toBeNull();
      expect(component.saveBarStatus()).toBe('ready');

      const sent: string[] = [];
      component.gradingYamlChange.subscribe(yaml => sent.push(yaml));
      component.saveRequested.subscribe(done => done(true));
      component.onSave();
      fixture.detectChanges();

      expect(sent).toEqual([compiledYamlSignal()]);
      expect(component.isDirty()).toBe(false);
      expect(component.saveBarStatus()).toBe('saved');
    });

    it('has nothing to save when the load kept the saved limits', () => {
      fixture.componentRef.setInput('challengeId', 'challenge-kept');
      fixture.detectChanges();
      cardsSignal.set([validCard()]);
      fixture.detectChanges();

      expect(component.isDirty()).toBe(false);
      expect(component.saveBarStatus()).toBe('none');
    });

    it('reflects ready state and blocks leaving when a card changes', () => {
      editSoItIsReadyToSave();

      expect(component.isDirty()).toBe(true);
      expect(component.canLeave()).toBe(false);
      expect(component.saveBlocker()).toBeNull();
      expect(component.saveBarStatus()).toBe('ready');
    });

    it('is not blocked by weights that do not add up to 100', () => {
      editSoItIsReadyToSave();
      cardsSignal.set([{ ...validCard(), points: 3 }]);
      fixture.detectChanges();

      expect(component.saveBlocker()).toBeNull();
      expect(component.saveBarStatus()).toBe('ready');
    });

    describe('custom limits', () => {
      const hostEl = (): HTMLElement => fixture.nativeElement as HTMLElement;

      function typeCustom(testId: string, text: string): void {
        const input = hostEl().querySelector<HTMLInputElement>(`[data-testid="${testId}"] input`);
        expect(input).not.toBeNull();
        input!.value = text;
        input!.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();
      }

      beforeEach(() => {
        timeoutOptionsSignal.set([30, 60, 120]);
        memoryOptionsSignal.set([256, 512, 1024]);
        editSoItIsReadyToSave();
      });

      it('blocks saving while a custom limit is invalid and saves again once it is valid', () => {
        const sent: string[] = [];
        component.gradingYamlChange.subscribe(yaml => sent.push(yaml));
        component.saveRequested.subscribe(done => done(true));

        typeCustom('timeout-custom', '999');

        expect(component.saveBlocker()?.key).toBe('limits');
        expect(component.saveBarStatus()).toBe('blocked');
        component.onSave();
        expect(sent).toEqual([]);

        typeCustom('timeout-custom', '45');

        expect(component.saveBlocker()).toBeNull();
        expect(component.saveBarStatus()).toBe('ready');
      });

      it('never disagrees with the form about an invalid custom limit when the challenge changes', () => {
        typeCustom('timeout-custom', '999');
        expect(component.saveBlocker()?.key).toBe('limits');

        fixture.componentRef.setInput('challengeId', 'another-challenge');
        fixture.detectChanges();

        const formShowsError =
          hostEl().querySelector('[data-testid="timeout-custom-error"]') !== null;
        expect(component.saveBlocker()?.key === 'limits').toBe(formShowsError);
      });

      it('blocks saving for an emptied custom memory and frees it when a preset is chosen again', () => {
        typeCustom('memory-custom', '700');
        typeCustom('memory-custom', '');

        expect(component.saveBlocker()?.key).toBe('limits');

        hostEl()
          .querySelector<HTMLElement>(
            '[data-testid="memory-segmented"] [role="radio"], [data-testid="memory-segmented"] button',
          )
          ?.click();
        fixture.detectChanges();

        expect(component.saveBlocker()).toBeNull();
        expect(component.saveBarStatus()).toBe('ready');
      });
    });

    it('is blocked with the store reason when the store refuses the save', () => {
      editSoItIsReadyToSave();
      canSaveSignal.set(false);
      saveReasonSignal.set('Una prueba no tiene clase.');
      fixture.detectChanges();

      expect(component.saveBlocker()).toEqual({ key: 'store', text: 'Una prueba no tiene clase.' });
      expect(component.saveBarStatus()).toBe('blocked');
    });

    it('shows blocked state with errors blocker when card validation errors exist', () => {
      compiledYamlSignal.set('schemaVersion: 1\nprofile: java21-junit\nsuites: [changed]\n');
      cardErrorsSignal.set({ 'card-1': { name: 'Falta nombre' } });
      cardsSignal.set([
        {
          uid: 'card-1',
          typeId: 'methods',
          name: '',
          id: 'test-1',
          idEdited: false,
          points: null,
          scoring: 'proportional',
          visibility: 'tests',
          className: '',
          methods: [],
          collapsed: false,
        },
      ]);
      fixture.detectChanges();

      expect(component.saveBlocker()?.key).toBe('errors');
      expect(component.saveBarStatus()).toBe('blocked');
    });

    it('navigates to first error when onBlockedSave is triggered', () => {
      component.yamlDrawerOpen.set(true);

      component.reviewFirstError();

      expect(component.yamlDrawerOpen()).toBe(false);
      expect(markAllTouchedMock).toHaveBeenCalled();
    });

    it('writes the YAML to the editor and asks it to save; it is saved only when the editor says so', () => {
      let writtenYaml: string | null = null;
      let finish: ((saved: boolean) => void) | null = null;
      component.gradingYamlChange.subscribe(yaml => {
        writtenYaml = yaml;
      });
      component.saveRequested.subscribe(done => {
        finish = done;
      });
      editSoItIsReadyToSave();

      component.onSave();

      expect(writtenYaml).toBe('schemaVersion: 1\nprofile: java21-junit\nsuites: [b]\n');
      expect(component.isSaving()).toBe(true);
      expect(component.saveBarStatus()).toBe('saving');
      expect(component.justSaved()).toBe(false);

      finish!(true);

      expect(component.isSaving()).toBe(false);
      expect(component.justSaved()).toBe(true);
      expect(component.saveBarStatus()).toBe('saved');
      expect(component.isDirty()).toBe(false);
    });

    it('recordsWhatWasSavedOnlyWhenTheEditorSaved', () => {
      let finish: ((saved: boolean) => void) | null = null;
      component.saveRequested.subscribe(done => {
        finish = done;
      });
      editSoItIsReadyToSave();

      component.onSave();
      expect(markSavedMock).not.toHaveBeenCalled();

      finish!(false);
      expect(markSavedMock).not.toHaveBeenCalled();

      component.onSave();
      finish!(true);
      expect(markSavedMock).toHaveBeenCalledTimes(1);
      expect(markSavedMock).toHaveBeenCalledWith(['suma']);
    });

    it('recordsTheIdsThatWereSentNotTheOnesOfTheMomentTheSaveEnds', () => {
      let finish: ((saved: boolean) => void) | null = null;
      component.saveRequested.subscribe(done => {
        finish = done;
      });
      editSoItIsReadyToSave();

      component.onSave();
      cardsSignal.set([...cardsSignal(), { ...validCard(), uid: 'card-2', id: 'late' }]);
      finish!(true);

      expect(markSavedMock).toHaveBeenCalledWith(['suma']);
    });

    it('isNotDirtyAfterSavingAFileWithCommentsThatThePatchKeeps', () => {
      component.saveRequested.subscribe(done => done(true));
      fixture.componentRef.setInput(
        'gradingYaml',
        '# Challenge 3\nschemaVersion: 1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
          'limits:\n  timeoutSec: 120\n  memoryMb: 1024\nsuites: []\n',
      );
      fixture.detectChanges();
      editSoItIsReadyToSave();
      expect(component.isDirty()).toBe(true);

      component.onSave();
      fixture.detectChanges();

      expect(component.isDirty()).toBe(false);
      expect(component.saveBarStatus()).toBe('saved');
      expect(component.canLeave()).toBe(true);
    });

    it('savesByPatchingTheFileSoItKeepsWhatTheFormDoesNotEdit', () => {
      const emitted: string[] = [];
      component.gradingYamlChange.subscribe(yaml => emitted.push(yaml));
      fixture.componentRef.setInput(
        'gradingYaml',
        '# Challenge 3\nschemaVersion: 1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
          'limits:\n  timeoutSec: 120\n  memoryMb: 1024\nsuites: []\n',
      );
      fixture.detectChanges();
      editSoItIsReadyToSave();
      retiredIdsSignal.set(['gone']);
      fixture.detectChanges();
      emitted.length = 0;

      component.onSave();

      expect(emitted).toEqual([
        '# Challenge 3\nschemaVersion: 1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
          `limits:\n  timeoutSec: 120\n  memoryMb: 1024\n${compileSuitesYaml([validCard()])}` +
          'retiredIds:\n  - gone\n',
      ]);
    });

    it('stays unsaved and ready to try again when the editor could not save', () => {
      component.saveRequested.subscribe(done => done(false));
      editSoItIsReadyToSave();

      component.onSave();

      expect(component.isSaving()).toBe(false);
      expect(component.justSaved()).toBe(false);
      expect(component.isDirty()).toBe(true);
      expect(component.saveBarStatus()).toBe('ready');
    });

    it('does not ask the editor twice while a save is going on', () => {
      let requests = 0;
      component.saveRequested.subscribe(() => requests++);
      editSoItIsReadyToSave();

      component.onSave();
      component.onSave();

      expect(requests).toBe(1);
    });

    it('shows no note when the profile changes: the limit hints and errors already guide it', () => {
      const otherProfile: GradingProfile = {
        ...SAMPLE_PROFILE,
        id: 'python3-pytest',
        displayName: 'Python 3 + PyTest',
      };
      profilesSignal.set([SAMPLE_PROFILE, otherProfile]);
      selectProfileMock.mockImplementation((id: string | null) => selectedProfileIdSignal.set(id));
      fixture.detectChanges();

      component.onProfileChange(otherProfile.id);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(
        host.querySelector('[data-testid="execution-card"] generic-callout[tone="info"]'),
      ).toBeNull();
      expect(host.textContent).not.toContain('Cambiaste el perfil');
    });

    it('triggers preventDefault on beforeunload when isDirty is true', () => {
      editSoItIsReadyToSave();

      const event = new Event('beforeunload');
      const preventDefaultSpy = vi.spyOn(event, 'preventDefault');

      component.onBeforeUnload(event);

      expect(preventDefaultSpy).toHaveBeenCalled();
      expect(event.returnValue).toBe(true);
    });

    it('toggles showToTop when the scroll passes 500px', () => {
      component.updateToTop(600);
      expect(component.showToTop()).toBe(true);

      component.updateToTop(200);
      expect(component.showToTop()).toBe(false);
    });

    it('follows the scroll of the container the page lives in, not the window', () => {
      // The scroller is the body of the document, which every spec of the process shares: what
      // this test puts on it is taken off at the end.
      const scroller = (fixture.nativeElement as HTMLElement).parentElement!;
      try {
        scroller.style.overflowY = 'auto';
        component.listenToScroller();
        Object.defineProperty(scroller, 'scrollTop', { value: 700, configurable: true });

        scroller.dispatchEvent(new Event('scroll'));
        expect(component.showToTop()).toBe(true);

        const scrollTo = vi.fn();
        scroller.scrollTo = scrollTo;
        component.scrollToTop();
        expect(scrollTo).toHaveBeenCalledWith({ top: 0, behavior: 'smooth' });
      } finally {
        Reflect.deleteProperty(scroller, 'scrollTop');
        Reflect.deleteProperty(scroller, 'scrollTo');
        scroller.style.removeProperty('overflow-y');
      }
    });
  });
});
