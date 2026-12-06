import { GenericInput, GenericSelect, GenericSwitch, GenericTextarea } from '@2026-p4-fe/ui';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { expect, type Mock, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import {
  FunctionMode,
  CourseFunctionPolicy,
  FunctionPolicy,
  LlmFunction,
} from '../../data-access/function-models.models';
import { FunctionModelsService } from '../../data-access/function-models.service';
import { LlmFunctionPolicyComponent } from './llm-function-policy.component';

const policy = (overrides: Partial<FunctionPolicy> = {}): FunctionPolicy => ({
  function: 'TUTOR',
  mode: 'ORGANIZATION',
  fallbackToOrganization: true,
  fallbackCapUsd: null,
  fallbackCapPeriod: null,
  aiHoldHours: 72,
  pendingMode: null,
  pendingEffectiveAt: null,
  version: 3,
  updatedAt: '2026-11-01T12:00:00Z',
  isDefault: false,
  ...overrides,
});

describe('LlmFunctionPolicyComponent', () => {
  let fixture: ComponentFixture<LlmFunctionPolicyComponent>;
  let cmp: LlmFunctionPolicyComponent;
  let models: {
    savePolicy: Mock<FunctionModelsService['savePolicy']>;
    saveCoursePolicy: Mock<FunctionModelsService['saveCoursePolicy']>;
    saveCoursePolicies: Mock<FunctionModelsService['saveCoursePolicies']>;
    cancelPendingPolicy: Mock<FunctionModelsService['cancelPendingPolicy']>;
    policyHistoryResource: Mock<(fn: () => LlmFunction, when: () => boolean) => unknown>;
  };
  let allowed: boolean;

  function render(
    fn: LlmFunction,
    current: FunctionPolicy | null = policy({ function: fn }),
  ): HTMLElement {
    TestBed.configureTestingModule({
      imports: [LlmFunctionPolicyComponent],
      providers: [
        provideSpanishI18n(),
        { provide: FunctionModelsService, useValue: models },
        { provide: PermissionsService, useValue: { can: (): boolean => allowed } },
      ],
    });
    fixture = TestBed.createComponent(LlmFunctionPolicyComponent);
    cmp = fixture.componentInstance;
    fixture.componentRef.setInput('fn', fn);
    fixture.componentRef.setInput('policy', current);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const text = (host: HTMLElement): string => host.textContent?.replace(/\s+/g, ' ') ?? '';

  beforeEach(() => {
    allowed = true;
    models = {
      savePolicy: vi.fn<FunctionModelsService['savePolicy']>(),
      saveCoursePolicy: vi.fn<FunctionModelsService['saveCoursePolicy']>(),
      saveCoursePolicies: vi.fn<FunctionModelsService['saveCoursePolicies']>(),
      cancelPendingPolicy: vi.fn<FunctionModelsService['cancelPendingPolicy']>(),
      policyHistoryResource: vi.fn((_fn: () => LlmFunction, _when: () => boolean): unknown => ({
        value: (): never[] => [],
        error: (): undefined => undefined,
        isLoading: (): boolean => false,
        reload: vi.fn(),
      })),
    };
  });

  it('theCodeAgentOffersTheTeacherKeyLikeTheTutor', () => {
    render('CODE_AGENT');

    expect(cmp.modeOptions().map(option => option.value)).toEqual([
      'ORGANIZATION',
      'TEACHER_KEY_ONLY',
      'OFF',
    ]);
    cmp.onMode('TEACHER_KEY_ONLY');
    expect(cmp.mode()).toBe('TEACHER_KEY_ONLY');
  });

  it('offersTheThreeModesAsOptionCardsWithEveryExplanationVisible', () => {
    const host = render('TUTOR');

    expect(host.querySelector('generic-option-cards')).not.toBeNull();
    expect(host.querySelector('generic-segmented')).toBeNull();
    expect(text(host)).toContain('Credencial de API');
    expect(cmp.modeOptions().map(option => option.title)).toEqual([
      'Organización',
      'Docente',
      'Desactivada',
    ]);
    expect(text(host)).toContain('Usa la key de la organización, o la del docente si tiene.');
    expect(text(host)).toContain('Solo con la key del docente.');
    expect(text(host)).toContain('Desactivada');
    expect(text(host)).toContain('Sin IA, aunque el docente tenga key.');
  });

  it('theOptionCardsChangeTheMode', () => {
    render('TUTOR');

    fixture.debugElement
      .query(By.css('generic-option-cards'))
      .triggerEventHandler('valueChange', 'OFF');
    fixture.detectChanges();

    expect(cmp.mode()).toBe('OFF');
  });

  it('savesAnExceptionThroughTheCourseEndpointWithTheExpectedVersion', () => {
    const saved: CourseFunctionPolicy = {
      function: 'TUTOR',
      courseId: 'course-1',
      mode: 'ORGANIZATION',
      fallbackToOrganization: true,
      aiHoldHours: 72,
      pendingRemoval: false,
      version: 1,
      updatedAt: '2026-11-13T12:00:00Z',
    };
    models.saveCoursePolicy.mockReturnValue(of(saved));
    render('TUTOR', null);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
    cmp.reason.set('Course exception');
    cmp.save();

    expect(models.saveCoursePolicy).toHaveBeenCalledWith(
      'TUTOR',
      'course-1',
      expect.objectContaining({ mode: 'ORGANIZATION', version: 0, reason: 'Course exception' }),
      expect.any(String),
    );
    expect(models.savePolicy).not.toHaveBeenCalled();
  });

  it('aConflictKeepsWhatThePersonTyped_whenThePanelBringsTheNewerException', () => {
    const exception = (version: number): FunctionPolicy =>
      policy({ function: 'TUTOR', mode: 'ORGANIZATION', version, isDefault: false });
    models.saveCoursePolicy.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409 })),
    );
    render('TUTOR', exception(1));
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('errorText', () => 'Cambió la política en: Algebra.');
    fixture.detectChanges();
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.reason.set('Usan su propia key');
    cmp.save();
    expect(cmp.failure()).toBe('Cambió la política en: Algebra.');

    // The panel read the exceptions again: another teacher had saved version 2.
    fixture.componentRef.setInput('policy', exception(2));
    fixture.detectChanges();

    expect(cmp.mode()).toBe('TEACHER_KEY_ONLY');
    expect(cmp.reason()).toBe('Usan su propia key');
    expect(cmp.failure()).toBe('Cambió la política en: Algebra.');

    // Saving again goes against the new version, with a new idempotency key.
    const firstKey = models.saveCoursePolicy.mock.calls[0][3];
    models.saveCoursePolicy.mockReturnValue(
      of({ ...exception(3), courseId: 'course-1', pendingRemoval: false } as CourseFunctionPolicy),
    );
    cmp.save();
    expect(models.saveCoursePolicy.mock.calls[1][2]).toEqual(
      expect.objectContaining({ mode: 'TEACHER_KEY_ONLY', version: 2 }),
    );
    expect(models.saveCoursePolicy.mock.calls[1][3]).not.toBe(firstKey);
  });

  it('aConflictDraftIsNeverShownOnAnotherFunctionOrCourse', () => {
    models.savePolicy.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    render('TUTOR', policy({ function: 'TUTOR', mode: 'ORGANIZATION', version: 1 }));
    let stale = 0;
    cmp.policyStale.subscribe(() => stale++);
    cmp.onMode('OFF');
    cmp.reason.set('Para el tutor');
    cmp.save();
    // The organization editor asks the page for the newer policy.
    expect(stale).toBe(1);

    // The person moved to another function before that read arrived.
    fixture.componentRef.setInput('fn', 'GENERATOR');
    fixture.componentRef.setInput(
      'policy',
      policy({ function: 'GENERATOR', mode: 'ORGANIZATION', version: 4 }),
    );
    fixture.detectChanges();

    expect(cmp.mode()).toBe('ORGANIZATION');
    expect(cmp.reason()).toBe('');

    // Nor does it come back later, on the next policy of the first function.
    fixture.componentRef.setInput('fn', 'TUTOR');
    fixture.componentRef.setInput(
      'policy',
      policy({ function: 'TUTOR', mode: 'ORGANIZATION', version: 2 }),
    );
    fixture.detectChanges();
    expect(cmp.reason()).toBe('');
  });

  it('aNewPolicyWithNoConflictBeforeStillResetsTheForm', () => {
    render('TUTOR', policy({ function: 'TUTOR', mode: 'ORGANIZATION', version: 1 }));
    cmp.reason.set('Nada guardado');

    fixture.componentRef.setInput('policy', policy({ function: 'TUTOR', mode: 'OFF', version: 2 }));
    fixture.detectChanges();

    expect(cmp.mode()).toBe('OFF');
    expect(cmp.reason()).toBe('');
  });

  it('savesTheSameRuleForSeveralCoursesInOneRequestWithTheirVersions', () => {
    models.saveCoursePolicies.mockReturnValue(of({ items: [] }));
    const done: boolean[] = [];
    render('TUTOR', null);
    cmp.saveDone.subscribe(ok => done.push(ok));
    fixture.componentRef.setInput('courseIds', ['c1', 'c2']);
    fixture.componentRef.setInput('versions', { c1: 3 });
    fixture.detectChanges();
    cmp.reason.set('Same rule');
    cmp.save();

    expect(models.saveCoursePolicies).toHaveBeenCalledWith(
      'TUTOR',
      expect.objectContaining({
        courseIds: ['c1', 'c2'],
        versions: { c1: 3 },
        reason: 'Same rule',
      }),
      expect.any(String),
    );
    expect(models.saveCoursePolicy).not.toHaveBeenCalled();
    expect(done).toEqual([true]);
  });

  it('showsTheCourseExceptionConflictTextForA409', () => {
    models.saveCoursePolicy.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409 })),
    );
    const host = render('TUTOR', null);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
    cmp.reason.set('Actualizar excepción');

    cmp.save();
    fixture.detectChanges();

    expect(text(host)).toContain('Otra persona cambió esta personalización');
  });

  it('theFallbackSubsectionAppearsOnlyInTeacherMode', () => {
    const host = render('TUTOR');
    expect(text(host)).not.toContain('Respaldo de la organización');
    expect(host.querySelector('generic-switch')).toBeNull();

    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();
    expect(text(host)).toContain('Respaldo de la organización');
    expect(host.querySelector('generic-switch')).not.toBeNull();

    cmp.onMode('OFF');
    fixture.detectChanges();
    expect(host.querySelector('generic-switch')).toBeNull();
  });

  it('theCapRowAppearsOnlyWithTheSwitchOn', () => {
    const host = render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('now');
    fixture.detectChanges();
    expect(host.querySelector('.cap-row')).not.toBeNull();
    expect(text(host)).toContain('Límite por curso');
    expect(text(host)).toContain('Solo cuenta lo que se gasta con la key de la organización.');
    const capInput = fixture.debugElement.query(By.css('.cap-amount'))
      .componentInstance as GenericInput;
    expect(capInput.stepper()).toBe(false);
    expect(host.querySelector('.cap-by')).toBeNull();
    expect(cmp.periodOptions().map(option => option.label)).toEqual([
      'por mes',
      'por semana',
      'por curso completo',
    ]);

    fixture.debugElement
      .query(By.css('generic-switch'))
      .triggerEventHandler('checkedChange', false);
    fixture.detectChanges();
    expect(cmp.fallbackYes()).toBe(false);
    expect(host.querySelector('.cap-row')).toBeNull();
  });

  it('theConfirmationBlockAppearsOnlyWithAChange', () => {
    const host = render('TUTOR');
    expect(host.querySelector('.confirm-block')).toBeNull();
    expect(text(host)).not.toContain('Cuándo se aplica el cambio');

    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();
    expect(host.querySelector('.confirm-block')).not.toBeNull();
    expect(text(host)).toContain('Fecha de aplicación');
    expect(text(host)).toContain('Motivo del cambio');
    expect(text(host)).not.toContain('¿Por qué hacés este cambio?');
    expect(host.querySelector('.confirm-block generic-textarea')).not.toBeNull();
    const labels = cmp.effectiveOptions().map(option => option.value);
    expect(labels).toEqual(['now', 'default', 'scheduled']);
    expect(cmp.effectiveOptions()[1].label).toBe('En 7 días');
    expect(host.querySelector('generic-segmented')).not.toBeNull();
    expect(host.querySelector('.confirm-block generic-radio-group')).toBeNull();

    cmp.onMode('ORGANIZATION');
    fixture.detectChanges();
    expect(host.querySelector('.confirm-block')).toBeNull();
  });

  for (const fn of ['EVALUATOR', 'PRACTICAL_GRADER'] as const) {
    it(`showsTheHoldRowOnlyWhenThePolicyCanLeaveItWithoutAiFor${fn}`, () => {
      const host = render(fn);
      expect(host.querySelector('generic-disclosure')).toBeNull();
      expect(host.querySelector('.hold-input')).toBeNull();
      cmp.onMode('OFF');
      fixture.detectChanges();
      expect(host.querySelector('.hold-input')).not.toBeNull();
      expect(text(host)).toContain('Tiempo de espera para corrección manual');
      cmp.onMode('TEACHER_KEY_ONLY');
      fixture.detectChanges();
      expect(host.querySelector('.hold-input')).not.toBeNull();
    });
  }

  for (const fn of [
    'TUTOR',
    'GENERATOR',
    'MODERATOR',
    'AUTHORING',
    'OPEN_ANSWER_GRADER',
  ] as const) {
    it(`hidesTheHoldRowFor${fn}`, () => {
      expect(render(fn).querySelector('.hold-input')).toBeNull();
    });
  }

  it('showsTheFallbackSubsectionAsAHeadingAndASwitchWithoutABox', () => {
    const host = render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();
    expect(host.querySelector('.policy-header')).toBeNull();
    expect(text(host)).toContain('Respaldo de la organización');
    expect(text(host)).not.toContain(
      'Si el docente no cargó su key, el agente usa la de la organización.',
    );
    expect(text(host)).toContain('Usar la key de la organización como respaldo');
    expect(text(host)).toContain('Credencial de API');
    expect(host.querySelector('.switch-row')).toBeNull();
    expect(host.querySelector('generic-switch.fallback-switch')).not.toBeNull();
    expect(host.querySelector('.policy-section generic-popover')).toBeNull();
  });

  it('putsTheDialogSectionsInOrder: credential, date, fallback, reason', () => {
    const host = render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();
    const order = [
      'generic-option-cards',
      'generic-segmented',
      'generic-switch',
      'generic-textarea',
    ];
    const nodes = order.map(selector => host.querySelector(selector)!);
    nodes.forEach(node => expect(node).not.toBeNull());
    for (let i = 0; i < nodes.length - 1; i++) {
      expect(
        nodes[i].compareDocumentPosition(nodes[i + 1]) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    }
  });

  it('projects policyImpact between the fallback block and the reason in dialog layout', () => {
    @Component({
      standalone: true,
      imports: [LlmFunctionPolicyComponent],
      changeDetection: ChangeDetectionStrategy.OnPush,
      template: `
        <app-llm-function-policy [fn]="'TUTOR'" [policy]="current" [dialogMode]="true">
          <div policyImpact class="projected-impact">Impact summary</div>
        </app-llm-function-policy>
      `,
    })
    class HostComponent {
      readonly current = policy({ function: 'TUTOR' });
    }

    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [
        provideSpanishI18n(),
        { provide: FunctionModelsService, useValue: models },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    });
    const hostFixture = TestBed.createComponent(HostComponent);
    hostFixture.detectChanges();
    const policyDe = hostFixture.debugElement.query(By.directive(LlmFunctionPolicyComponent));
    const policyCmp = policyDe.componentInstance as LlmFunctionPolicyComponent;
    policyCmp.onMode('TEACHER_KEY_ONLY');
    hostFixture.detectChanges();

    const hostEl = hostFixture.nativeElement as HTMLElement;
    const fallbackSwitch = hostEl.querySelector('generic-switch');
    const projected = hostEl.querySelector('[policyImpact]');
    const reasonTextarea = hostEl.querySelector('generic-textarea');
    expect(fallbackSwitch).not.toBeNull();
    expect(projected).not.toBeNull();
    expect(reasonTextarea).not.toBeNull();
    expect(
      fallbackSwitch!.compareDocumentPosition(projected!) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(
      projected!.compareDocumentPosition(reasonTextarea!) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it('renders the reason textarea in 2 rows while keeping maxLength, counter and validation', () => {
    const host = render('TUTOR');
    fixture.componentRef.setInput('dialogMode', true);
    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();

    const textareaCmp = fixture.debugElement.query(By.directive(GenericTextarea))
      .componentInstance as GenericTextarea;
    const nativeTextarea = host.querySelector<HTMLTextAreaElement>('generic-textarea textarea');
    expect(textareaCmp.rows()).toBe(2);
    expect(textareaCmp.maxLength()).toBe(500);
    expect(textareaCmp.showCount()).toBe(true);
    expect(textareaCmp.required()).toBe(true);
    expect(nativeTextarea?.getAttribute('rows')).toBe('2');

    cmp.save();
    fixture.detectChanges();
    expect(cmp.errors().reason).toBe('Escribí el motivo del cambio.');
    expect(text(host)).toContain('Escribí el motivo del cambio.');
  });

  it('carriesTheSingleFallbackExplanationInTheSwitchHint', () => {
    const host = render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.effectiveChoice.set('now');
    fixture.detectChanges();
    const merged =
      'Si la key del docente falta, falla o se queda sin saldo, se usa la de la organización, que paga ese uso.';
    const sw = (): GenericSwitch =>
      fixture.debugElement.query(By.css('generic-switch')).componentInstance as GenericSwitch;
    expect(sw().hint()).toBe(merged);
    expect(text(host)).not.toContain('Con una fecha');

    cmp.effectiveChoice.set('default');
    fixture.detectChanges();
    expect(sw().hint()).toBe(
      `${merged} Con una fecha, el respaldo y su límite cambian junto con la credencial, en esa fecha.`,
    );
  });

  it('showsTheLimitGroupOnlyWhileTheFallbackSwitchIsOn', () => {
    const host = render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.effectiveChoice.set('now');
    fixture.detectChanges();
    expect(host.querySelector('.cap-group')).not.toBeNull();
    expect(text(host)).toContain('Límite por curso');
    cmp.onFallback(false);
    fixture.detectChanges();
    expect(host.querySelector('.cap-group')).toBeNull();
    expect(text(host)).not.toContain('Límite por curso');
  });

  it('saysOnlyTheDateInTheEffectiveLine, without the notice sentence', () => {
    const host = render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();
    const line = host.querySelector('.effective-line')?.textContent ?? '';
    expect(line).toMatch(/Rige el \d{2}\/\d{2}\/\d{4}\./);
    expect(line).not.toContain('aviso');
    cmp.effectiveChoice.set('now');
    fixture.detectChanges();
    expect(cmp.effectiveLine()).toBe('Rige al aplicar.');
  });

  it('keepsTheReasonRequiredAndOnlyOffersTheEffectiveDateWhenNeeded', () => {
    const host = render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();
    expect(host.querySelector('generic-segmented')).not.toBeNull();
    expect(cmp.errors().reason).not.toBe('');
    cmp.reason.set('Porque sí');
    expect(cmp.errors().reason).toBe('');
    expect(text(host)).not.toContain('(opcional)');
    cmp.onMode('ORGANIZATION');
    fixture.detectChanges();
    expect(host.querySelector('.confirm-block')).toBeNull();
  });

  it('theCalibrationNoteOnlyAppearsForTheTeacherMode', () => {
    const host = render('EVALUATOR');
    expect(text(host)).not.toContain('la calibración del curso corre');

    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();
    expect(text(host)).toContain('la calibración del curso corre');
  });

  it('resetFormPutsTheStoredValuesBack', () => {
    render('TUTOR');

    cmp.onMode('OFF');
    cmp.reason.set('Motivo');
    expect(cmp.dirty()).toBe(true);

    cmp.resetForm();

    expect(cmp.dirty()).toBe(false);
    expect(cmp.reason()).toBe('');
  });

  it('reportsTheOutcomeOfASaveSoTheDrawerCanSaveTheModelNext', () => {
    models.savePolicy.mockReturnValue(of(policy({ mode: 'OFF' })));
    render('TUTOR');
    const outcomes: boolean[] = [];
    cmp.saveDone.subscribe(value => outcomes.push(value));

    cmp.onMode('OFF');
    cmp.reason.set('Motivo');
    cmp.save();

    expect(outcomes).toEqual([true]);
  });

  it('blocksTheFallbackWhenTheOrganizationHasNoModel', () => {
    models.savePolicy.mockReturnValue(of(policy({ mode: 'TEACHER_KEY_ONLY' })));
    const host = render('TUTOR');
    fixture.componentRef.setInput('organizationServes', false);
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('now');
    fixture.detectChanges();

    const toggle = fixture.debugElement.query(By.css('generic-switch'))
      .componentInstance as GenericSwitch;
    expect(toggle.disabled()).toBe(true);
    expect(toggle.checked()).toBe(false);
    expect(text(host)).toContain('La organización no tiene un modelo guardado para esta función');
    expect(host.querySelector('.cap-row')).toBeNull();

    cmp.reason.set('Motivo');
    cmp.effectiveChoice.set('now');
    cmp.save();
    const sent = models.savePolicy.mock.calls[0][1];
    expect(sent.fallbackToOrganization).toBe(false);
    expect(sent.fallbackCapUsd).toBeNull();
  });

  it('keepsTheFallbackAvailableWhenTheOrganizationHasAModel', () => {
    render('TUTOR');
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('now');
    fixture.detectChanges();

    const toggle = fixture.debugElement.query(By.css('generic-switch'))
      .componentInstance as GenericSwitch;
    expect(toggle.disabled()).toBe(false);
    expect(toggle.checked()).toBe(true);
  });

  it('reportsARefusedSaveAsNotSaved', () => {
    render('MODERATOR');
    fixture.componentRef.setInput('confirmChange', () =>
      of({ confirmed: false, acknowledgeDependents: false }),
    );
    const outcomes: boolean[] = [];
    cmp.saveDone.subscribe(value => outcomes.push(value));

    cmp.onMode('OFF');
    cmp.reason.set('Motivo');
    cmp.save();

    expect(outcomes).toEqual([false]);
  });

  it('agentOffersItsOwnCredentialModes', () => {
    const host = render('AGENT', policy({ function: 'AGENT', mode: 'ORGANIZATION' }));
    expect(cmp.modeOptions().map(option => option.value)).toEqual([
      'ORGANIZATION',
      'TEACHER_KEY_ONLY',
      'OFF',
    ]);
    expect(host.querySelector('generic-option-cards')).toBeTruthy();
  });

  it('rendersNothingWithoutManageAiModels', () => {
    allowed = false;
    const host = render('TUTOR');

    expect(host.querySelector('.policy')).toBeNull();
    expect(text(host)).not.toContain('Modo de la función');
  });

  it('showsThePendingChangeAndCancelsItAfterConfirming', () => {
    const pending = policy({
      pendingMode: 'OFF',
      pendingEffectiveAt: '2026-12-05T12:00:00Z',
    });
    models.cancelPendingPolicy.mockReturnValue(of(policy()));
    const host = render('TUTOR', pending);

    expect(text(host)).toContain('Pasa a «Desactivada» el 05/12/2026.');

    cmp.askCancelPending();
    expect(cmp.confirmingCancel()).toBe(true);
    expect(models.cancelPendingPolicy).not.toHaveBeenCalled();
    cmp.cancelPending();
    fixture.detectChanges();

    expect(models.cancelPendingPolicy).toHaveBeenCalledWith('TUTOR');
    expect(text(host)).not.toContain('Pasa a «Desactivada»');
    expect(text(host)).toContain('Se canceló el cambio programado');
  });

  it('aFailedCancelOfTheScheduledChangeAsksThePanelToReadThePolicyAgain', () => {
    const pending = policy({
      pendingMode: 'OFF',
      pendingEffectiveAt: '2026-12-05T12:00:00Z',
    });
    // It already applied: there is nothing scheduled to cancel any more.
    models.cancelPendingPolicy.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409 })),
    );
    render('TUTOR', pending);
    let stale = 0;
    cmp.policyStale.subscribe(() => stale++);

    cmp.cancelPending();

    expect(stale).toBe(1);
    expect(cmp.cancelling()).toBe(false);
  });

  it('asksForTheEffectiveDateOnlyForTheScheduledModes', () => {
    const host = render('TUTOR');
    expect(host.querySelector('generic-segmented')).toBeNull();

    cmp.onMode('TEACHER_KEY_ONLY');
    fixture.detectChanges();

    expect(host.querySelector('generic-segmented')).not.toBeNull();
    expect(text(host)).toContain('Ahora');
    cmp.onMode('ORGANIZATION');
    fixture.detectChanges();
    expect(cmp.effectiveLine()).toBe('Rige de inmediato.');
  });

  it('refusesToSaveWithoutAReason', () => {
    const host = render('TUTOR');

    cmp.onMode('OFF');
    cmp.save();
    fixture.detectChanges();

    expect(models.savePolicy).not.toHaveBeenCalled();
    expect(text(host)).toContain('Escribí el motivo del cambio.');
  });

  it('savesTheBodyWithFallbackCapPeriodHoursAndReason', () => {
    models.savePolicy.mockReturnValue(of(policy({ mode: 'TEACHER_KEY_ONLY' })));
    const changed = vi.fn();
    render('TUTOR');
    cmp.policyChanged.subscribe(changed);

    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('now');
    cmp.fallback.set('yes');
    cmp.capAmount.set('12.5');
    cmp.capPeriod.set('WEEK');
    cmp.holdHours.set('48');
    cmp.reason.set('  Pasamos el costo a los docentes  ');
    cmp.save();

    expect(models.savePolicy).toHaveBeenCalledTimes(1);
    const [fn, body, key] = models.savePolicy.mock.calls[0] ?? [];
    expect(fn).toBe('TUTOR');
    expect(body).toEqual({
      mode: 'TEACHER_KEY_ONLY',
      effectiveAt: body?.effectiveAt,
      fallbackToOrganization: true,
      fallbackCapUsd: 12.5,
      fallbackCapPeriod: 'WEEK',
      aiHoldHours: 48,
      reason: 'Pasamos el costo a los docentes',
    });
    expect(key).toMatch(/^[0-9a-f-]{36}$/);
    expect(changed).toHaveBeenCalledWith(policy({ mode: 'TEACHER_KEY_ONLY' }));
  });

  it('sendsAScheduledDateWithTheFallbackTheFormHolds', () => {
    models.savePolicy.mockReturnValue(of(policy()));
    render(
      'EMBEDDING',
      policy({ fallbackToOrganization: true, fallbackCapUsd: 0.01, fallbackCapPeriod: 'WEEK' }),
    );
    const when = new Date(Date.now() + 3 * 86_400_000);
    const local = `${when.getFullYear()}-${String(when.getMonth() + 1).padStart(2, '0')}-${String(when.getDate()).padStart(2, '0')}T10:30`;

    cmp.onMode('OFF');
    cmp.onEffective('scheduled');
    cmp.scheduledAt.set(local);
    cmp.fallback.set('no');
    cmp.capAmount.set('5');
    cmp.reason.set('Sin presupuesto');
    cmp.save();

    const body = models.savePolicy.mock.calls[0]?.[1];
    expect(body?.effectiveAt).toBe(new Date(local).toISOString());
    // The back applies it together with the mode on that date (OpenAPI 4.132.0).
    expect(body?.fallbackToOrganization).toBe(false);
    expect(body?.fallbackCapUsd).toBeNull();
    expect(body?.fallbackCapPeriod).toBeNull();
  });

  it('sendsTheEditedFallbackAndCapWithTheDefaultSevenDayDate', () => {
    models.savePolicy.mockReturnValue(of(policy({ mode: 'TEACHER_KEY_ONLY' })));
    render('TUTOR', policy({ fallbackToOrganization: false }));

    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('default');
    cmp.onFallback(true);
    cmp.capAmount.set('5');
    cmp.capPeriod.set('MONTH');
    cmp.reason.set('Respaldo con tope desde la semana que viene');
    cmp.save();

    const body = models.savePolicy.mock.calls[0]?.[1];
    expect(body?.effectiveAt).toBeUndefined();
    expect(body?.fallbackToOrganization).toBe(true);
    expect(body?.fallbackCapUsd).toBe(5);
    expect(body?.fallbackCapPeriod).toBe('MONTH');
  });

  it('keepsListingAFallbackEditedUnderNowOnceTheChangeIsScheduled_becauseItIsSent', () => {
    render('TUTOR', policy({ fallbackToOrganization: true, fallbackCapUsd: 0.01 }));
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('now');
    cmp.fallback.set('no');
    cmp.capAmount.set('5');
    expect(cmp.limitDirty()).toBe(true);

    cmp.onEffective('default');

    expect(cmp.limitDirty()).toBe(true);
    expect(cmp.changes().map(line => line.label)).toEqual([
      'Credencial de API',
      'Respaldo con la API key de la organización',
      'Límite de gasto',
    ]);
    expect(cmp.dirty()).toBe(true);
  });

  it('defaultsToNowWhileTheCredentialStaysTheStoredOne', () => {
    models.savePolicy.mockReturnValue(of(policy({ mode: 'TEACHER_KEY_ONLY' })));
    render('TUTOR', policy({ mode: 'TEACHER_KEY_ONLY', fallbackToOrganization: true }));
    expect(cmp.effectiveChoice()).toBe('now');
    expect(cmp.effectiveLine()).toBe('Rige al aplicar.');

    cmp.onFallback(false);
    cmp.reason.set('Sin respaldo desde ya');
    cmp.save();

    const body = models.savePolicy.mock.calls[0]?.[1];
    expect(body?.mode).toBe('TEACHER_KEY_ONLY');
    expect(body?.fallbackToOrganization).toBe(false);
    expect(body?.effectiveAt).toBeDefined();
    expect(new Date(body?.effectiveAt ?? '').getTime()).toBeLessThanOrEqual(Date.now());
  });

  it('startsANewCredentialOnTheDefaultDate_andGoesBackToNowWithTheStoredOne', () => {
    render('TUTOR', policy({ mode: 'TEACHER_KEY_ONLY' }));
    cmp.onMode('OFF');
    expect(cmp.effectiveChoice()).toBe('default');
    cmp.onMode('TEACHER_KEY_ONLY');
    expect(cmp.effectiveChoice()).toBe('now');

    cmp.onMode('OFF');
    cmp.resetForm();
    expect(cmp.effectiveChoice()).toBe('now');
  });

  it('sendsTheFallbackOffForAScheduledChange_whenTheOrganizationHasNoModel', () => {
    models.savePolicy.mockReturnValue(of(policy({ mode: 'TEACHER_KEY_ONLY' })));
    render('TUTOR', null);
    fixture.componentRef.setInput('organizationServes', false);
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('default');
    fixture.detectChanges();

    const toggle = fixture.debugElement.query(By.css('generic-switch'))
      .componentInstance as GenericSwitch;
    expect(toggle.checked()).toBe(false);

    cmp.reason.set('Motivo');
    cmp.save();
    expect(models.savePolicy.mock.calls[0]?.[1]?.fallbackToOrganization).toBe(false);
  });

  it('keeps the fallback controls enabled with any date and says a scheduled one applies on it', () => {
    const host = render('TUTOR', policy({ fallbackCapUsd: 0.01, fallbackCapPeriod: 'MONTH' }));
    cmp.onMode('TEACHER_KEY_ONLY');
    cmp.onEffective('now');
    fixture.detectChanges();
    const note =
      'Con una fecha, el respaldo y su límite cambian junto con la credencial, en esa fecha.';
    expect(text(host)).not.toContain(note);
    for (const choice of ['default', 'scheduled', 'now']) {
      cmp.onEffective(choice);
      fixture.detectChanges();
      expect(text(host).includes(note)).toBe(choice !== 'now');
      expect(
        (
          fixture.debugElement.query(By.css('generic-switch')).componentInstance as GenericSwitch
        ).disabled(),
      ).toBe(false);
      expect(
        (
          fixture.debugElement.query(By.css('.cap-amount')).componentInstance as GenericInput
        ).disabled(),
      ).toBe(false);
      expect(
        (
          fixture.debugElement.query(By.css('.cap-row generic-select'))
            .componentInstance as GenericSelect
        ).disabled(),
      ).toBe(false);
    }
  });

  it('shows the fallback a scheduled change brings in the pending callout', () => {
    const host = render(
      'TUTOR',
      policy({
        pendingMode: 'TEACHER_KEY_ONLY',
        pendingEffectiveAt: '2099-01-08T12:00:00Z',
        pendingFallbackToOrganization: true,
        pendingFallbackCapUsd: 5,
        pendingFallbackCapPeriod: 'MONTH',
      }),
    );
    fixture.detectChanges();
    expect(cmp.pendingFallbackLine()).toContain('5 USD');
    expect(text(host)).toContain(cmp.pendingFallbackLine());
    expect(text(host)).toContain('Si guardás otro cambio, reemplaza a este.');

    fixture.componentRef.setInput(
      'policy',
      policy({
        pendingMode: 'TEACHER_KEY_ONLY',
        pendingEffectiveAt: '2099-01-08T12:00:00Z',
        pendingFallbackToOrganization: false,
      }),
    );
    fixture.detectChanges();
    expect(cmp.pendingFallbackLine()).toBe('Sin respaldo de la organización.');

    fixture.componentRef.setInput(
      'policy',
      policy({ pendingMode: 'TEACHER_KEY_ONLY', pendingEffectiveAt: '2099-01-08T12:00:00Z' }),
    );
    fixture.detectChanges();
    expect(cmp.pendingFallbackLine()).toBe('');
  });

  it('rejectsAScheduledDateInThePast', () => {
    const host = render('TUTOR');

    cmp.onMode('OFF');
    cmp.onEffective('scheduled');
    cmp.scheduledAt.set('2020-01-01T10:00');
    cmp.reason.set('Motivo');
    cmp.save();
    fixture.detectChanges();

    expect(models.savePolicy).not.toHaveBeenCalled();
    expect(text(host)).toContain('La fecha tiene que ser futura.');
  });

  it('doesNotSaveAnUnparsableScheduledDate', () => {
    render('TUTOR');

    cmp.onMode('OFF');
    cmp.onEffective('scheduled');
    cmp.scheduledAt.set('not-a-date');
    cmp.reason.set('Motivo');

    expect(() => cmp.save()).not.toThrow();
    expect(models.savePolicy).not.toHaveBeenCalled();
    expect(cmp.errors().effectiveAt).not.toBe('');
  });

  it('retriesANowSaveWithTheSameKeyAndBodyEvenIfTheClockMoved', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    try {
      vi.setSystemTime(new Date('2026-11-17T10:00:00Z'));
      models.savePolicy.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
      render('TUTOR');
      cmp.onMode('OFF');
      cmp.onEffective('now');
      cmp.reason.set('Motivo');

      cmp.save();
      vi.setSystemTime(new Date('2026-11-17T10:05:00Z'));
      cmp.save();

      const [first, second] = models.savePolicy.mock.calls;
      expect(models.savePolicy).toHaveBeenCalledTimes(2);
      expect(second?.[2]).toBe(first?.[2]);
      expect(second?.[1]).toEqual(first?.[1]);
      expect(first?.[1].effectiveAt).toBe('2026-11-17T10:00:00.000Z');
    } finally {
      vi.useRealTimers();
    }
  });

  it('asksForANewKeyWhenWhatTheAdminDecidedChanges', () => {
    models.savePolicy.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    render('TUTOR');
    cmp.onMode('OFF');
    cmp.reason.set('Uno');
    cmp.save();
    cmp.reason.set('Otro');
    cmp.save();

    const [first, second] = models.savePolicy.mock.calls;
    expect(second?.[2]).not.toBe(first?.[2]);
  });

  it('doesNotOfferNorRunTheCancellationOfAScheduledChangeInACourseEditor', () => {
    const pending = policy({ pendingMode: 'OFF', pendingEffectiveAt: '2026-12-05T12:00:00Z' });
    const host = render('TUTOR', pending);
    expect(host.querySelector('.pending-body')).not.toBeNull();
    expect(text(host)).toContain('Cancelar el cambio');

    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
    cmp.cancelPending();

    expect(text(host)).not.toContain('Cancelar el cambio');
    expect(models.cancelPendingPolicy).not.toHaveBeenCalled();
  });

  it('doesNotSaveWhenTheImpactConfirmationIsRefused', () => {
    render('MODERATOR');
    const confirm = vi.fn((_fn: LlmFunction, _mode: FunctionMode) =>
      of({ confirmed: false, acknowledgeDependents: false }),
    );
    fixture.componentRef.setInput('confirmChange', confirm);
    cmp.onMode('OFF');
    cmp.reason.set('Motivo');
    cmp.save();

    expect(confirm).toHaveBeenCalledWith('MODERATOR', 'OFF', undefined, undefined);
    expect(models.savePolicy).not.toHaveBeenCalled();
    expect(cmp.saving()).toBe(false);
  });

  it('sendsTheDependentsAcknowledgementTheConfirmationReturns', () => {
    models.savePolicy.mockReturnValue(of(policy()));
    render('MODERATOR');
    fixture.componentRef.setInput('confirmChange', () =>
      of({ confirmed: true, acknowledgeDependents: true }),
    );
    cmp.onMode('OFF');
    cmp.reason.set('Motivo');
    cmp.save();

    expect(models.savePolicy.mock.calls[0]?.[1].acknowledgeDependents).toBe(true);
  });

  const CODES: [string, string][] = [
    ['LLM_FUNCTION_POLICY_INVALID', 'La configuración de esta función no es válida'],
    [
      'LLM_FUNCTION_POLICY_DEPENDENTS_UNACKNOWLEDGED',
      'Esta función tiene otras que dependen de ella',
    ],
  ];
  for (const [code, expected] of CODES) {
    it(`showsTheCardMessageOf${code}`, () => {
      models.savePolicy.mockReturnValue(
        throwError(
          () => new HttpErrorResponse({ status: 422, error: { code, status: 422, detail: 'x' } }),
        ),
      );
      const host = render('TUTOR');

      cmp.reason.set('Motivo');
      cmp.save();
      fixture.detectChanges();

      expect(host.querySelector('[role="alert"]')?.textContent).toContain(expected);
      expect(cmp.saving()).toBe(false);
    });
  }

  it('loadsTheHistoryOnlyOnceItIsOpened', () => {
    const host = render('TUTOR');

    expect(cmp.historyOpen()).toBe(false);
    const when = models.policyHistoryResource.mock.calls[0][1];
    expect(when()).toBe(false);

    cmp.toggleHistory();
    fixture.detectChanges();

    expect(cmp.historyOpen()).toBe(true);
    expect(when()).toBe(true);
    expect(text(host)).toContain('Todavía no hay cambios registrados.');
  });

  describe('dialogMode dirty tracking', () => {
    it('is false on open for a course exception and for the general policy', () => {
      const exception = policy({
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: false,
        fallbackCapUsd: 25,
        fallbackCapPeriod: 'WEEK',
      });
      render('TUTOR', exception);
      fixture.componentRef.setInput('courseId', 'course-1');
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();
      expect(cmp.dirty()).toBe(false);

      TestBed.resetTestingModule();
      const general = policy({
        mode: 'OFF',
        fallbackToOrganization: false,
        fallbackCapUsd: 15,
        fallbackCapPeriod: 'COURSE',
      });
      render('TUTOR', general);
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();
      expect(cmp.dirty()).toBe(false);
    });

    it('is true on open for a course without an exception when values match the baseline', () => {
      const general = policy({
        mode: 'OFF',
        fallbackToOrganization: false,
        fallbackCapUsd: 15,
        fallbackCapPeriod: 'COURSE',
      });
      render('TUTOR', null);
      fixture.componentRef.setInput('courseId', 'course-2');
      fixture.componentRef.setInput('baseline', general);
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();

      expect(cmp.mode()).toBe('OFF');
      expect(cmp.dirty()).toBe(true);
    });

    it('is true on open for a bulk selection with a baseline even without edits', () => {
      const general = policy({
        mode: 'OFF',
        fallbackToOrganization: false,
        fallbackCapUsd: 15,
        fallbackCapPeriod: 'COURSE',
      });
      render('TUTOR', null);
      fixture.componentRef.setInput('courseIds', ['course-2', 'course-3']);
      fixture.componentRef.setInput('baseline', general);
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();

      expect(cmp.mode()).toBe('OFF');
      expect(cmp.dirty()).toBe(true);
    });

    it('is true on open for a course without an exception when baseline is null', () => {
      render('TUTOR', null);
      fixture.componentRef.setInput('courseId', 'course-2');
      fixture.componentRef.setInput('baseline', null);
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();

      expect(cmp.mode()).toBe('ORGANIZATION');
      expect(cmp.dirty()).toBe(true);
    });

    it('is true on open for a bulk selection when baseline is null', () => {
      render('TUTOR', null);
      fixture.componentRef.setInput('courseIds', ['course-2', 'course-3']);
      fixture.componentRef.setInput('baseline', null);
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();

      expect(cmp.mode()).toBe('ORGANIZATION');
      expect(cmp.dirty()).toBe(true);
    });

    it('is false on open for the general policy when both policy and baseline are null', () => {
      render('TUTOR', null);
      fixture.componentRef.setInput('baseline', null);
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();

      expect(cmp.mode()).toBe('ORGANIZATION');
      expect(cmp.dirty()).toBe(false);
    });

    it('stays false after typing only a reason or changing only the effective choice', () => {
      const host = render('TUTOR', policy({ mode: 'TEACHER_KEY_ONLY', fallbackCapUsd: 10 }));
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();

      expect(cmp.dirty()).toBe(false);
      expect(host.querySelector('generic-segmented')).not.toBeNull();
      expect(host.querySelector('generic-textarea')).not.toBeNull();

      cmp.reason.set('Aclaración administrativa');
      fixture.detectChanges();
      expect(cmp.dirty()).toBe(false);

      cmp.onEffective('now');
      fixture.detectChanges();
      expect(cmp.dirty()).toBe(false);

      cmp.onEffective('scheduled');
      cmp.scheduledAt.set('2099-01-01T10:00');
      fixture.detectChanges();
      expect(cmp.dirty()).toBe(false);
    });

    it('becomes true after changing mode, fallback, cap amount, or cap period', () => {
      render(
        'TUTOR',
        policy({
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: true,
          fallbackCapUsd: 10,
          fallbackCapPeriod: 'MONTH',
        }),
      );
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();
      expect(cmp.dirty()).toBe(false);

      cmp.onMode('OFF');
      expect(cmp.dirty()).toBe(true);
      cmp.onMode('TEACHER_KEY_ONLY');
      expect(cmp.dirty()).toBe(false);

      cmp.onEffective('now');
      expect(cmp.dirty()).toBe(false);

      cmp.onFallback(false);
      expect(cmp.dirty()).toBe(true);
      cmp.onFallback(true);
      expect(cmp.dirty()).toBe(false);

      cmp.capAmount.set('25');
      expect(cmp.dirty()).toBe(true);
      cmp.capAmount.set('10');
      expect(cmp.dirty()).toBe(false);

      cmp.capPeriod.set('WEEK');
      expect(cmp.dirty()).toBe(true);
      cmp.capPeriod.set('MONTH');
      expect(cmp.dirty()).toBe(false);
    });

    it('becomes true in dialogMode when only retention hours change where they apply', () => {
      render(
        'EVALUATOR',
        policy({
          function: 'EVALUATOR',
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: false,
          aiHoldHours: 72,
        }),
      );
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();
      expect(cmp.dirty()).toBe(false);

      cmp.holdHours.set('48');
      expect(cmp.dirty()).toBe(true);
      cmp.holdHours.set('72');
      expect(cmp.dirty()).toBe(false);

      TestBed.resetTestingModule();
      render(
        'PRACTICAL_GRADER',
        policy({
          function: 'PRACTICAL_GRADER',
          mode: 'OFF',
          fallbackToOrganization: false,
          aiHoldHours: 72,
        }),
      );
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();
      cmp.holdHours.set('24');
      expect(cmp.dirty()).toBe(true);

      TestBed.resetTestingModule();
      render(
        'EVALUATOR',
        policy({
          function: 'EVALUATOR',
          mode: 'ORGANIZATION',
          aiHoldHours: 72,
        }),
      );
      fixture.componentRef.setInput('dialogMode', true);
      fixture.detectChanges();
      cmp.holdHours.set('48');
      expect(cmp.dirty()).toBe(false);
    });
  });
});
