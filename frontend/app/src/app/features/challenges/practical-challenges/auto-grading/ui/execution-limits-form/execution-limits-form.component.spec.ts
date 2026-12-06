import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { GradingProfile } from '../../data-access/auto-grading.models';
import { ExecutionLimitsFormComponent } from './execution-limits-form.component';

const MOCK_PROFILES: readonly GradingProfile[] = [
  {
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
  },
  {
    id: 'python3-pytest',
    displayName: 'Python 3.12 + PyTest',
    desktopToolchainImage: null,
    cardTypes: [],
    limits: {
      defaultTimeoutSec: 60,
      maxTimeoutSec: 60,
      timeoutOptionsSec: [15, 30, 60],
      defaultMemoryMb: 512,
      maxMemoryMb: 512,
      memoryOptionsMb: [128, 256, 512],
    },
  },
];

describe('ExecutionLimitsFormComponent', () => {
  let fixture: ComponentFixture<ExecutionLimitsFormComponent>;
  let component: ExecutionLimitsFormComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ExecutionLimitsFormComponent],
      providers: [
        provideFakeI18n({
          'autoGrading.profile': 'Perfil de ejecución',
          'autoGrading.profilePlaceholder': 'Seleccionar un perfil',
          'autoGrading.image': 'Imagen base',
          'autoGrading.timeout': 'Límite de tiempo',
          'autoGrading.timeoutUnit': '{{ n }} s',
          'autoGrading.memory': 'Límite de memoria',
          'autoGrading.memoryUnit': '{{ n }} MB',
          'autoGrading.limitOther': 'Otro',
          'autoGrading.limitMaxTimeout': 'El máximo del perfil es {{ n }} s.',
          'autoGrading.limitMaxMemory': 'El máximo del perfil es {{ n }} MB.',
          'autoGrading.limitWholeNumber': 'Escribí un número entero de 1 o más.',
          'autoGrading.limitMinTimeout':
            'El mínimo del perfil es {{ n }} s: con menos las pruebas no llegarían a ejecutarse.',
          'autoGrading.limitMinMemory':
            'El mínimo del perfil es {{ n }} MB: con menos las pruebas no llegarían a ejecutarse.',
          'autoGrading.limitMinHint': 'mín. {{ n }} {{ unit }}',
          'autoGrading.limitMaxHint': 'máx. {{ n }} {{ unit }}',
          'autoGrading.limitsRaised.title': 'Límites ajustados',
          'autoGrading.limitsRaised.body':
            'Un límite guardado estaba por debajo del mínimo del perfil y se subió al valor por defecto.',
          'autoGrading.validation.profileRequired': 'Debe seleccionar un perfil',
          'autoGrading.target.label': 'Destino de ejecución',
          'autoGrading.target.loading': 'Cargando destinos de ejecución...',
          'autoGrading.target.lockedLabel': 'Destino bloqueado',
          'autoGrading.target.errorTitle': 'No se pudo asignar el destino',
        }),
      ],
    });

    fixture = TestBed.createComponent(ExecutionLimitsFormComponent);
    component = fixture.componentInstance;
  });

  describe('T2: profile selector', () => {
    it('renders the GenericSelect with options mapped from profiles input', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'java21-junit');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const selectEl = host.querySelector<HTMLSelectElement>('generic-select select');
      expect(selectEl).not.toBeNull();

      const options = Array.from(selectEl?.options ?? []);
      // options include placeholder plus mapped profiles
      const profileOptions = options.filter(opt => opt.value !== '');
      expect(profileOptions.map(opt => opt.value)).toEqual(['java21-junit', 'python3-pytest']);
      expect(profileOptions.map(opt => opt.text.trim())).toEqual([
        'Java 21 + JUnit 5',
        'Python 3.12 + PyTest',
      ]);
    });

    it('sets the select value to selectedProfileId', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'python3-pytest');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const selectEl = host.querySelector<HTMLSelectElement>('generic-select select');
      expect(selectEl?.value).toBe('python3-pytest');
    });

    it('emits profileChange when a new profile is selected', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'java21-junit');
      fixture.detectChanges();

      let emittedId: string | null = null;
      component.profileChange.subscribe((id: string) => {
        emittedId = id;
      });

      const host = fixture.nativeElement as HTMLElement;
      const selectEl = host.querySelector<HTMLSelectElement>('generic-select select');
      expect(selectEl).not.toBeNull();
      if (selectEl) {
        selectEl.value = 'python3-pytest';
        selectEl.dispatchEvent(new Event('change'));
        fixture.detectChanges();
      }

      expect(emittedId).toBe('python3-pytest');
    });
  });

  describe('T4: time and memory GenericSegmented limits', () => {
    it('renders timeout options in GenericSegmented with mapped string labels', () => {
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const timeoutSegmented = host.querySelector(
        'generic-segmented[data-testid="timeout-segmented"]',
      );
      expect(timeoutSegmented).not.toBeNull();

      const buttons = Array.from(timeoutSegmented?.querySelectorAll('button') ?? []);
      expect(buttons.map(b => b.textContent?.trim())).toEqual(['30 s', '60 s', '120 s']);

      const selectedButton = timeoutSegmented?.querySelector('button[aria-pressed="true"]');
      expect(selectedButton?.textContent?.trim()).toBe('60 s');
    });

    it('renders memory options in GenericSegmented with mapped string labels', () => {
      fixture.componentRef.setInput('memoryOptions', [256, 512, 1024]);
      fixture.componentRef.setInput('memoryMb', 512);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const memorySegmented = host.querySelector(
        'generic-segmented[data-testid="memory-segmented"]',
      );
      expect(memorySegmented).not.toBeNull();

      const buttons = Array.from(memorySegmented?.querySelectorAll('button') ?? []);
      expect(buttons.map(b => b.textContent?.trim())).toEqual(['256 MB', '512 MB', '1024 MB']);

      const selectedButton = memorySegmented?.querySelector('button[aria-pressed="true"]');
      expect(selectedButton?.textContent?.trim()).toBe('512 MB');
    });

    it('emits timeoutChange with number when a timeout option is clicked', () => {
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('timeoutSec', 30);
      fixture.detectChanges();

      let emittedTimeout: number | null = null;
      component.timeoutChange.subscribe((sec: number) => {
        emittedTimeout = sec;
      });

      const host = fixture.nativeElement as HTMLElement;
      const timeoutSegmented = host.querySelector(
        'generic-segmented[data-testid="timeout-segmented"]',
      );
      const buttons = Array.from(timeoutSegmented?.querySelectorAll('button') ?? []);
      const option120 = buttons.find(b => b.textContent?.trim() === '120 s');
      expect(option120).toBeDefined();

      option120?.click();
      fixture.detectChanges();

      expect(emittedTimeout).toBe(120);
    });

    it('emits memoryChange with number when a memory option is clicked', () => {
      fixture.componentRef.setInput('memoryOptions', [256, 512, 1024]);
      fixture.componentRef.setInput('memoryMb', 256);
      fixture.detectChanges();

      let emittedMemory: number | null = null;
      component.memoryChange.subscribe((mb: number) => {
        emittedMemory = mb;
      });

      const host = fixture.nativeElement as HTMLElement;
      const memorySegmented = host.querySelector(
        'generic-segmented[data-testid="memory-segmented"]',
      );
      const buttons = Array.from(memorySegmented?.querySelectorAll('button') ?? []);
      const option1024 = buttons.find(b => b.textContent?.trim() === '1024 MB');
      expect(option1024).toBeDefined();

      option1024?.click();
      fixture.detectChanges();

      expect(emittedMemory).toBe(1024);
    });

    it('updates displayed timeout when timeoutSec input changes', () => {
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('timeoutSec', 30);
      fixture.detectChanges();

      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const timeoutSegmented = host.querySelector(
        'generic-segmented[data-testid="timeout-segmented"]',
      );
      const selectedButton = timeoutSegmented?.querySelector('button[aria-pressed="true"]');
      expect(selectedButton?.textContent?.trim()).toBe('60 s');
    });

    it('updates displayed memory when memoryMb input changes', () => {
      fixture.componentRef.setInput('memoryOptions', [256, 512, 1024]);
      fixture.componentRef.setInput('memoryMb', 256);
      fixture.detectChanges();

      fixture.componentRef.setInput('memoryMb', 512);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const memorySegmented = host.querySelector(
        'generic-segmented[data-testid="memory-segmented"]',
      );
      const selectedButton = memorySegmented?.querySelector('button[aria-pressed="true"]');
      expect(selectedButton?.textContent?.trim()).toBe('512 MB');
    });

    it('updates displayed profile when selectedProfileId input changes', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'java21-junit');
      fixture.detectChanges();

      fixture.componentRef.setInput('selectedProfileId', 'python3-pytest');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const selectEl = host.querySelector<HTMLSelectElement>('generic-select select');
      expect(selectEl?.value).toBe('python3-pytest');
    });
  });

  describe('T6: bridged disabled and error states', () => {
    it('bridges disabled state to GenericSelect and GenericSegmented options', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('timeoutOptions', [30, 60]);
      fixture.componentRef.setInput('memoryOptions', [256, 512]);
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const selectEl = host.querySelector<HTMLSelectElement>('generic-select select');
      expect(selectEl?.disabled).toBe(true);

      const segmentedButtons = host.querySelectorAll<HTMLButtonElement>('generic-segmented button');
      expect(segmentedButtons.length).toBeGreaterThan(0);
      for (const btn of Array.from(segmentedButtons)) {
        expect(btn.disabled).toBe(true);
      }
    });

    it('bridges profile error to GenericSelect [error]', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', '');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      // When profileId is empty, profileError returns the translated validation message
      const errorEl = host.querySelector('generic-select .tpi-err');
      expect(errorEl?.textContent).toContain('Debe seleccionar un perfil');
    });
  });

  describe('HU-8.3-T9: Sandbox errors', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'java21-junit');
      fixture.componentRef.setInput('timeoutOptions', [30, 60]);
      fixture.componentRef.setInput('memoryOptions', [256, 512]);
    });

    it('shows the Sandbox profile error under the profile select', () => {
      fixture.componentRef.setInput('profileServerError', 'El perfil no está disponible.');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('generic-select .tpi-err')?.textContent).toContain(
        'El perfil no está disponible.',
      );
    });

    it('keeps the local profile error when the profile also has a Sandbox error', () => {
      fixture.componentRef.setInput('selectedProfileId', '');
      fixture.componentRef.setInput('profileServerError', 'El perfil no está disponible.');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const error = host.querySelector('generic-select .tpi-err')?.textContent ?? '';
      expect(error).toContain('Debe seleccionar un perfil');
      expect(error).not.toContain('El perfil no está disponible.');
    });

    it('shows the time and memory Sandbox errors as text under their controls', () => {
      fixture.componentRef.setInput('timeoutServerError', 'Supera el máximo de 60.');
      fixture.componentRef.setInput('memoryServerError', 'Tiene que ser al menos 1.');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('[data-testid="timeout-server-error"]')?.textContent).toContain(
        'Supera el máximo de 60.',
      );
      expect(host.querySelector('[data-testid="memory-server-error"]')?.textContent).toContain(
        'Tiene que ser al menos 1.',
      );
    });

    it('shows no Sandbox error text when there is none', () => {
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('[data-testid="timeout-server-error"]')).toBeNull();
      expect(host.querySelector('[data-testid="memory-server-error"]')).toBeNull();
    });
  });

  describe('T8: accessibility and keyboard navigation', () => {
    it('uses label input on generic-segmented without conflicting aria-labelledby on host (point 8c)', () => {
      fixture.componentRef.setInput('timeoutOptions', [30, 60]);
      fixture.componentRef.setInput('memoryOptions', [256, 512]);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const timeoutSegmented = host.querySelector(
        'generic-segmented[data-testid="timeout-segmented"]',
      );
      const memorySegmented = host.querySelector(
        'generic-segmented[data-testid="memory-segmented"]',
      );

      expect(timeoutSegmented?.hasAttribute('aria-labelledby')).toBe(false);
      expect(memorySegmented?.hasAttribute('aria-labelledby')).toBe(false);

      const timeoutGroup = timeoutSegmented?.querySelector('[role="group"]');
      const memoryGroup = memorySegmented?.querySelector('[role="group"]');
      expect(timeoutGroup?.getAttribute('aria-label')).toBe('Límite de tiempo');
      expect(memoryGroup?.getAttribute('aria-label')).toBe('Límite de memoria');
    });
  });

  describe('Signal Forms integration', () => {
    it('initializes executionForm with formModel derived from inputs', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'java21-junit');
      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.componentRef.setInput('memoryMb', 512);
      fixture.detectChanges();

      expect(component.formModel()).toEqual({
        profileId: 'java21-junit',
        timeoutSec: '60',
        memoryMb: '512',
      });
      expect(component.executionForm.profileId().value()).toBe('java21-junit');
      expect(component.executionForm.timeoutSec().value()).toBe('60');
      expect(component.executionForm.memoryMb().value()).toBe('512');
      expect(component.executionForm.profileId().valid()).toBe(true);
    });

    it('marks profileId as invalid with required error when profileId is empty', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', '');
      fixture.detectChanges();

      expect(component.executionForm.profileId().valid()).toBe(false);
      expect(component.executionForm.profileId().errors().length).toBeGreaterThan(0);
      expect(component.profileError()).toBe('Debe seleccionar un perfil');
    });

    it('disables executionForm fields when disabled input is true', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'java21-junit');
      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.componentRef.setInput('memoryMb', 512);
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      expect(component.executionForm.profileId().disabled()).toBe(true);
      expect(component.executionForm.timeoutSec().disabled()).toBe(true);
      expect(component.executionForm.memoryMb().disabled()).toBe(true);
    });
  });

  describe('help hints', () => {
    it('puts a help hint beside the profile, the target, the time and the memory fields', () => {
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('selectedProfileId', 'java21-junit');
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('memoryOptions', [256, 512, 1024]);
      fixture.componentRef.setInput('targetOptions', [{ value: 'JENKINS', label: 'Jenkins' }]);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const topics = Array.from(host.querySelectorAll('[data-help-topic]')).map(el =>
        el.getAttribute('data-help-topic'),
      );
      expect(topics).toEqual(['profile', 'target', 'limits', 'limits']);
      for (const hint of Array.from(host.querySelectorAll('[data-help-topic]'))) {
        expect(hint.tagName.toLowerCase()).toBe('app-help-hint');
      }
    });
  });

  describe('execution target', () => {
    const KINDS = [
      { value: 'JENKINS', label: 'Jenkins' },
      { value: 'GITHUB_ACTIONS', label: 'GitHub Actions', disabled: true },
    ];
    const segmented = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="target-segmented"]');
    const buttons = (): HTMLButtonElement[] =>
      Array.from(segmented()?.querySelectorAll('button') ?? []);

    it('showsALoadingStateWhileTheTargetsLoad', () => {
      fixture.componentRef.setInput('targetsLoading', true);
      fixture.detectChanges();

      const loading = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="target-loading"]',
      );
      expect(loading).not.toBeNull();
      expect(loading?.querySelector('generic-spinner')).not.toBeNull();
      expect(segmented()).toBeNull();
    });

    it('hidesTheLoadingStateOnceTheTargetsLoaded', () => {
      fixture.componentRef.setInput('targetsLoading', false);
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="target-loading"]'),
      ).toBeNull();
      expect(segmented()).not.toBeNull();
    });

    it('hidesTheFieldUntilThereAreTargets', () => {
      fixture.detectChanges();

      expect(segmented()).toBeNull();
    });

    it('showsOneButtonPerCiAndMarksTheChosenOne', () => {
      fixture.componentRef.setInput(
        'targetOptions',
        KINDS.map(k => ({ ...k, disabled: false })),
      );
      fixture.componentRef.setInput('selectedTarget', 'JENKINS');
      fixture.detectChanges();

      expect(buttons().map(b => b.textContent?.trim())).toEqual(['Jenkins', 'GitHub Actions']);
      expect(segmented()?.querySelector('button[aria-pressed="true"]')?.textContent?.trim()).toBe(
        'Jenkins',
      );
    });

    it('emitsTheChosenCi', () => {
      let chosen: string | null = null;
      component.targetChange.subscribe(value => (chosen = value));
      fixture.componentRef.setInput(
        'targetOptions',
        KINDS.map(k => ({ ...k, disabled: false })),
      );
      fixture.componentRef.setInput('selectedTarget', 'JENKINS');
      fixture.detectChanges();

      buttons()
        .find(b => b.textContent?.trim() === 'GitHub Actions')
        ?.click();

      expect(chosen).toBe('GITHUB_ACTIONS');
    });

    it('disablesTheCiWithoutAnActiveTarget', () => {
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.detectChanges();

      expect(buttons().find(b => b.textContent?.trim() === 'GitHub Actions')?.disabled).toBe(true);
    });

    it('explainsWhyTheTargetCannotChangeWhenItIsLocked', () => {
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.componentRef.setInput('targetLockedReason', 'Ya hay entregas de alumnos.');
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="target-locked"]')
          ?.textContent,
      ).toContain('Ya hay entregas de alumnos.');
    });

    it('showsTheLockedReasonAsAStatusLabelWithItsOwnTitle', () => {
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.componentRef.setInput('targetLockedReason', 'Ya hay entregas de alumnos.');
      fixture.detectChanges();

      const locked = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="target-locked"]',
      );

      expect(locked?.tagName.toLowerCase()).toBe('generic-status-label');
      expect(locked?.textContent).toContain('Destino bloqueado');
      expect(locked?.textContent).toContain('Ya hay entregas de alumnos.');
    });

    it('showsTheRefusalAsATitledCalloutInItsOwnRowAfterTheFields', () => {
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.componentRef.setInput('profiles', MOCK_PROFILES);
      fixture.componentRef.setInput('timeoutOptions', [30, 60]);
      fixture.componentRef.setInput('memoryOptions', [256, 512]);
      fixture.componentRef.setInput('targetError', 'El destino elegido ya no está disponible.');
      fixture.detectChanges();

      const form = (fixture.nativeElement as HTMLElement).querySelector('form');
      const callout = form?.querySelector('[data-testid="target-error"]');

      expect(callout?.tagName.toLowerCase()).toBe('generic-callout');
      expect(callout?.parentElement).toBe(form);
      expect(form?.lastElementChild).toBe(callout);
      expect(callout?.textContent).toContain('No se pudo asignar el destino');
      expect(callout?.textContent).toContain('El destino elegido ya no está disponible.');
    });

    it('showsTheErrorOfAFailedAssignment', () => {
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.componentRef.setInput('targetError', 'No se pudo guardar el destino.');
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="target-error"]')
          ?.textContent,
      ).toContain('No se pudo guardar el destino.');
    });

    it('announcesTheRefusalAsAnAlert', () => {
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.componentRef.setInput('targetError', 'Ya hay entregas de alumnos.');
      fixture.detectChanges();

      const alert = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="target-error"] [role="alert"], [data-testid="target-error"][role="alert"]',
      );

      expect(alert?.textContent).toContain('Ya hay entregas de alumnos.');
    });

    it('doesNotRepeatTheLockedReasonWhileTheRefusalIsShown', () => {
      fixture.componentRef.setInput('targetOptions', KINDS);
      fixture.componentRef.setInput('targetLockedReason', 'Ya hay entregas de alumnos.');
      fixture.componentRef.setInput('targetError', 'Ya hay entregas de alumnos.');
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('[data-testid="target-error"]')).not.toBeNull();
      expect(root.querySelector('[data-testid="target-locked"]')).toBeNull();
    });
  });
  describe('custom limits ("Otro")', () => {
    function setup(): HTMLElement {
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('memoryOptions', [256, 512, 1024]);
      fixture.componentRef.setInput('timeoutMax', 120);
      fixture.componentRef.setInput('memoryMax', 1024);
      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.componentRef.setInput('memoryMb', 512);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    function type(host: HTMLElement, testId: string, text: string): void {
      const input = host.querySelector<HTMLInputElement>(`[data-testid="${testId}"] input`);
      expect(input).not.toBeNull();
      input!.value = text;
      input!.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    }

    it('letsTheTeacherTypeAValueWhosePrefixMatchesAPreset', () => {
      fixture.componentRef.setInput('timeoutOptions', [10, 30, 60]);
      fixture.componentRef.setInput('memoryOptions', [256, 512, 1024]);
      fixture.componentRef.setInput('timeoutMax', 300);
      fixture.componentRef.setInput('memoryMax', 4096);
      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.componentRef.setInput('memoryMb', 512);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const typed: number[] = [];
      component.timeoutChange.subscribe((sec: number) => {
        typed.push(sec);
        fixture.componentRef.setInput('timeoutSec', sec);
      });
      const input = (): HTMLInputElement =>
        host.querySelector<HTMLInputElement>('[data-testid="timeout-custom"] input')!;

      for (const text of ['1', '10', '100']) {
        input().value = text;
        input().dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();
        expect(input().value).toBe(text);
      }

      expect(typed).toEqual([1, 10, 100]);
      expect(host.querySelector('[data-testid="timeout-custom-error"]')).toBeNull();
    });

    it('emits a custom timeout inside the profile maximum', () => {
      const host = setup();
      const emitted: number[] = [];
      component.timeoutChange.subscribe((sec: number) => emitted.push(sec));

      type(host, 'timeout-custom', '45');

      expect(emitted).toEqual([45]);
      expect(host.querySelector('[data-testid="timeout-custom-error"]')).toBeNull();
    });

    it('emits a custom memory inside the profile maximum', () => {
      const host = setup();
      const emitted: number[] = [];
      component.memoryChange.subscribe((mb: number) => emitted.push(mb));

      type(host, 'memory-custom', '700');

      expect(emitted).toEqual([700]);
    });

    it('does not emit and explains the maximum when the value is above it', () => {
      const host = setup();
      const emitted: number[] = [];
      component.timeoutChange.subscribe((sec: number) => emitted.push(sec));

      type(host, 'timeout-custom', '999');

      expect(emitted).toEqual([]);
      expect(host.querySelector('[data-testid="timeout-custom-error"]')?.textContent?.trim()).toBe(
        'El máximo del perfil es 120 s.',
      );
    });

    it('does not emit and asks for a whole number of 1 or more for 0, decimals and text', () => {
      const host = setup();
      const emitted: number[] = [];
      component.memoryChange.subscribe((mb: number) => emitted.push(mb));

      for (const bad of ['0', '-5', '12.5', 'abc']) {
        type(host, 'memory-custom', bad);
        expect(host.querySelector('[data-testid="memory-custom-error"]')?.textContent?.trim()).toBe(
          'Escribí un número entero de 1 o más.',
        );
      }
      expect(emitted).toEqual([]);
    });

    it('emits nothing and shows a field error while a custom field is emptied', () => {
      const host = setup();
      const emitted: number[] = [];
      component.timeoutChange.subscribe((sec: number) => emitted.push(sec));
      component.memoryChange.subscribe((mb: number) => emitted.push(mb));

      type(host, 'timeout-custom', '45');
      type(host, 'memory-custom', '700');
      emitted.length = 0;
      type(host, 'timeout-custom', '');
      type(host, 'memory-custom', '');

      expect(emitted).toEqual([]);
      expect(host.querySelector('[data-testid="timeout-custom-error"]')?.textContent?.trim()).toBe(
        'Escribí un número entero de 1 o más.',
      );
      expect(host.querySelector('[data-testid="memory-custom-error"]')?.textContent?.trim()).toBe(
        'Escribí un número entero de 1 o más.',
      );
    });

    describe('custom limit validity', () => {
      let validity: boolean[];

      beforeEach(() => {
        validity = [];
        component.customLimitInvalidChange.subscribe((invalid: boolean) => validity.push(invalid));
      });

      it('reports invalid for a custom timeout above the maximum, below the minimum or not whole', () => {
        const host = setup();
        fixture.componentRef.setInput('timeoutMin', 10);
        fixture.detectChanges();

        for (const bad of ['999', '5', '12.5', '']) {
          type(host, 'timeout-custom', '45');
          type(host, 'timeout-custom', bad);
          expect(validity[validity.length - 1], bad).toBe(true);
        }
      });

      it('reports invalid for a custom memory above the maximum and for an empty one', () => {
        const host = setup();

        type(host, 'memory-custom', '99999');
        expect(validity[validity.length - 1]).toBe(true);

        type(host, 'memory-custom', '700');
        type(host, 'memory-custom', '');
        expect(validity[validity.length - 1]).toBe(true);
      });

      it('reports valid again and emits the value once the custom limit is fixed', () => {
        const host = setup();
        const emitted: number[] = [];
        component.timeoutChange.subscribe((sec: number) => emitted.push(sec));

        type(host, 'timeout-custom', '999');
        expect(validity[validity.length - 1]).toBe(true);

        type(host, 'timeout-custom', '45');
        expect(validity[validity.length - 1]).toBe(false);
        expect(emitted).toEqual([45]);
      });

      it('reports valid again when a preset is chosen after an invalid custom value', () => {
        const host = setup();
        type(host, 'timeout-custom', '999');
        expect(validity[validity.length - 1]).toBe(true);

        component.onTimeoutChange('30');
        fixture.detectChanges();

        expect(validity[validity.length - 1]).toBe(false);
        expect(host.querySelector('[data-testid="timeout-custom-error"]')).toBeNull();
      });

      it('stays invalid while only the other custom limit is fixed', () => {
        const host = setup();
        type(host, 'timeout-custom', '999');
        type(host, 'memory-custom', '99999');

        type(host, 'memory-custom', '700');

        expect(validity[validity.length - 1]).toBe(true);
      });

      it('re-validates when the maximum rises: the error goes away and it reports valid', () => {
        const host = setup();
        type(host, 'timeout-custom', '500');
        expect(validity[validity.length - 1]).toBe(true);
        expect(host.querySelector('[data-testid="timeout-custom-error"]')).not.toBeNull();

        fixture.componentRef.setInput('timeoutMax', 600);
        fixture.detectChanges();

        expect(host.querySelector('[data-testid="timeout-custom-error"]')).toBeNull();
        expect(validity[validity.length - 1]).toBe(false);
      });

      it('re-validates when the maximum drops below a valid custom value', () => {
        const host = setup();
        type(host, 'memory-custom', '700');
        expect(host.querySelector('[data-testid="memory-custom-error"]')).toBeNull();

        fixture.componentRef.setInput('memoryMax', 600);
        fixture.detectChanges();

        expect(host.querySelector('[data-testid="memory-custom-error"]')?.textContent?.trim()).toBe(
          'El máximo del perfil es 600 MB.',
        );
        expect(validity[validity.length - 1]).toBe(true);
      });

      it('never reports invalid for valid custom values', () => {
        const host = setup();

        type(host, 'timeout-custom', '45');
        type(host, 'memory-custom', '700');

        expect(validity.every(invalid => !invalid)).toBe(true);
      });
    });

    it('shows a value that is not a preset in the custom field and selects no preset', () => {
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('timeoutMax', 120);
      fixture.componentRef.setInput('timeoutSec', 45);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      const input = host.querySelector<HTMLInputElement>('[data-testid="timeout-custom"] input');

      expect(input?.value).toBe('45');
      expect(
        host.querySelectorAll('[data-testid="timeout-segmented"] [aria-checked="true"]').length,
      ).toBe(0);
    });

    it('asks for the numeric keyboard on both custom fields without changing their type', () => {
      const host = setup();

      for (const testId of ['timeout-custom', 'memory-custom']) {
        const input = host.querySelector<HTMLInputElement>(`[data-testid="${testId}"] input`);
        expect(input?.getAttribute('inputmode')).toBe('numeric');
        expect(input?.type).toBe('text');
      }
    });

    it('keeps the custom field empty when the value is one of the presets', () => {
      const host = setup();

      const input = host.querySelector<HTMLInputElement>('[data-testid="timeout-custom"] input');

      expect(input?.value).toBe('');
    });
  });

  describe('profile minimums', () => {
    function setupMin(): HTMLElement {
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('memoryOptions', [320, 512, 1024]);
      fixture.componentRef.setInput('timeoutMax', 120);
      fixture.componentRef.setInput('memoryMax', 1024);
      fixture.componentRef.setInput('timeoutMin', 30);
      fixture.componentRef.setInput('memoryMin', 320);
      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.componentRef.setInput('memoryMb', 512);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    function typeMin(host: HTMLElement, testId: string, text: string): void {
      const input = host.querySelector<HTMLInputElement>(`[data-testid="${testId}"] input`);
      input!.value = text;
      input!.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    }

    it('states the profile minimum next to each limit', () => {
      const host = setupMin();

      const text = host.textContent ?? '';
      expect(text).toContain('mín. 30 s');
      expect(text).toContain('mín. 320 MB');
    });

    it('shows no minimum hint when the profile has none', () => {
      fixture.componentRef.setInput('timeoutOptions', [30, 60, 120]);
      fixture.componentRef.setInput('timeoutMax', 120);
      fixture.componentRef.setInput('timeoutSec', 60);
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('mín.');
    });

    it('does not emit and explains the minimum when a custom timeout is below it', () => {
      const host = setupMin();
      const emitted: number[] = [];
      component.timeoutChange.subscribe((sec: number) => emitted.push(sec));

      typeMin(host, 'timeout-custom', '10');

      expect(emitted).toEqual([]);
      expect(host.querySelector('[data-testid="timeout-custom-error"]')?.textContent?.trim()).toBe(
        'El mínimo del perfil es 30 s: con menos las pruebas no llegarían a ejecutarse.',
      );
    });

    it('does not emit and explains the minimum when a custom memory is below it', () => {
      const host = setupMin();
      const emitted: number[] = [];
      component.memoryChange.subscribe((mb: number) => emitted.push(mb));

      typeMin(host, 'memory-custom', '256');

      expect(emitted).toEqual([]);
      expect(host.querySelector('[data-testid="memory-custom-error"]')?.textContent?.trim()).toBe(
        'El mínimo del perfil es 320 MB: con menos las pruebas no llegarían a ejecutarse.',
      );
    });

    it('emits a custom value equal to the minimum', () => {
      const host = setupMin();
      const emitted: number[] = [];
      component.memoryChange.subscribe((mb: number) => emitted.push(mb));

      typeMin(host, 'memory-custom', '320');

      expect(emitted).toEqual([320]);
      expect(host.querySelector('[data-testid="memory-custom-error"]')).toBeNull();
    });

    it('shows the minimum before the maximum, each with its own class', () => {
      const host = setupMin();

      const min = host.querySelector<HTMLElement>('[data-testid="timeout-min-hint"]');
      const max = host.querySelector<HTMLElement>('[data-testid="timeout-max-hint"]');
      expect(min?.classList.contains('limit-min')).toBe(true);
      expect(min?.classList.contains('limit-max')).toBe(false);
      expect(max?.classList.contains('limit-max')).toBe(true);
      expect(min!.compareDocumentPosition(max!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('describes the custom inputs with the minimum and maximum hint', () => {
      const host = setupMin();

      for (const [id, text] of [
        ['timeout', 'mín. 30 s'],
        ['memory', 'mín. 320 MB'],
      ]) {
        const input = host.querySelector<HTMLInputElement>(`[data-testid="${id}-custom"] input`);
        const describedBy = input?.getAttribute('aria-describedby') ?? '';
        const hint = host.querySelector(`#execution-limits-${id}-hint`);
        expect(describedBy.split(' ')).toContain(`execution-limits-${id}-hint`);
        expect(hint?.textContent).toContain(text);
      }
    });

    it('keeps the hint and adds the error to the description when the value is invalid', () => {
      const host = setupMin();

      typeMin(host, 'timeout-custom', '10');

      const input = host.querySelector<HTMLInputElement>('[data-testid="timeout-custom"] input');
      const ids = (input?.getAttribute('aria-describedby') ?? '').split(' ');
      expect(ids).toContain('execution-limits-timeout-hint');
      expect(ids).toContain('execution-limits-timeout-custom-error');
    });

    it('marks the custom input invalid only while its error shows', () => {
      const host = setupMin();
      const invalidOf = (id: string): string | null =>
        host
          .querySelector<HTMLInputElement>(`[data-testid="${id}-custom"] input`)!
          .getAttribute('aria-invalid');

      expect(invalidOf('timeout')).not.toBe('true');
      expect(invalidOf('memory')).not.toBe('true');

      typeMin(host, 'timeout-custom', '10');
      typeMin(host, 'memory-custom', '100');
      expect(invalidOf('timeout')).toBe('true');
      expect(invalidOf('memory')).toBe('true');

      typeMin(host, 'timeout-custom', '45');
      typeMin(host, 'memory-custom', '512');
      expect(invalidOf('timeout')).not.toBe('true');
      expect(invalidOf('memory')).not.toBe('true');
    });

    it('shows the notice that saved limits were raised only when asked to', () => {
      const host = setupMin();
      expect(host.querySelector('[data-testid="limits-raised-notice"]')).toBeNull();

      fixture.componentRef.setInput('limitsRaised', true);
      fixture.detectChanges();

      expect(host.querySelector('[data-testid="limits-raised-notice"]')?.textContent).toContain(
        'se subió al valor por defecto',
      );
    });
  });
});
