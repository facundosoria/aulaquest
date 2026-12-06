import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  FunctionMode,
  FunctionPolicyImpact,
  LlmFunction,
} from '../../data-access/function-models.models';
import { FunctionModelsService } from '../../data-access/function-models.service';
import {
  FunctionPolicyImpactDialogComponent,
  FunctionPolicyImpactDialogResult,
  openFunctionPolicyImpactDialog,
} from './function-policy-impact-dialog.component';

const IMPACT: FunctionPolicyImpact = {
  function: 'MODERATOR',
  mode: 'OFF',
  coursesAffected: 12,
  coursesWithoutTutor: 7,
  dependentFunctions: [{ function: 'TUTOR', courses: 7 }],
  teacherKeysAffected: 3,
};

describe('FunctionPolicyImpactDialogComponent', () => {
  let policyImpact: ReturnType<typeof vi.fn>;

  function setup(
    fn: LlmFunction,
    mode: FunctionMode,
  ): {
    fixture: ComponentFixture<FunctionPolicyImpactDialogComponent>;
    results: FunctionPolicyImpactDialogResult[];
  } {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: FunctionModelsService, useValue: { policyImpact } },
      ],
    });
    const fixture = TestBed.createComponent(FunctionPolicyImpactDialogComponent);
    fixture.componentRef.setInput('function', fn);
    fixture.componentRef.setInput('mode', mode);
    const results: FunctionPolicyImpactDialogResult[] = [];
    fixture.componentInstance.resolved.subscribe(result => results.push(result));
    fixture.detectChanges();
    return { fixture, results };
  }

  const text = (fixture: ComponentFixture<unknown>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const confirmButton = (fixture: ComponentFixture<unknown>): HTMLButtonElement =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(b =>
      b.textContent?.includes('Guardar el cambio'),
    )!;
  const cancelButton = (fixture: ComponentFixture<unknown>): HTMLButtonElement =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(b =>
      b.textContent?.includes('Volver'),
    )!;
  const checkbox = (fixture: ComponentFixture<unknown>): HTMLInputElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector('input[type="checkbox"]');

  beforeEach(() => {
    policyImpact = vi.fn().mockReturnValue(of(IMPACT));
  });

  it('asksTheImpactOfTheModeAndShowsTheNumbers', () => {
    const { fixture } = setup('MODERATOR', 'OFF');

    expect(policyImpact).toHaveBeenCalledWith('MODERATOR', 'OFF');
    const shown = text(fixture);
    expect(shown).toContain('Cursos afectados: 12');
    expect(shown).toContain('Cursos que quedarían sin tutor ni agente: 7');
    expect(shown).toContain('API keys de docentes afectadas: 3');
    expect(shown).toContain('Tutor: 7 cursos');
  });

  it('explains when no teacher with an active key receives a notice', () => {
    policyImpact.mockReturnValue(of({ ...IMPACT, teacherKeysAffected: 0 }));
    const { fixture } = setup('TUTOR', 'OFF');
    expect(text(fixture)).toContain('Ningún docente recibe un aviso');
  });

  it('moderatorLeavingTheOrganization_needsTheCheckboxToConfirm', () => {
    const { fixture, results } = setup('MODERATOR', 'TEACHER_KEY_ONLY');

    expect(checkbox(fixture)).not.toBeNull();
    expect(confirmButton(fixture).disabled).toBe(true);

    checkbox(fixture)!.click();
    fixture.detectChanges();
    expect(confirmButton(fixture).disabled).toBe(false);

    confirmButton(fixture).click();
    expect(results).toEqual([{ confirmed: true, acknowledgeDependents: true }]);
  });

  it('otherFunction_hasNoCheckboxAndConfirmsRightAway', () => {
    policyImpact.mockReturnValue(of({ ...IMPACT, function: 'TUTOR', dependentFunctions: null }));
    const { fixture, results } = setup('TUTOR', 'OFF');

    expect(checkbox(fixture)).toBeNull();
    expect(confirmButton(fixture).disabled).toBe(false);

    confirmButton(fixture).click();
    expect(results).toEqual([{ confirmed: true, acknowledgeDependents: false }]);
  });

  it('moderatorBackToOrganization_needsNoAcknowledgement', () => {
    const { fixture } = setup('MODERATOR', 'ORGANIZATION');

    expect(checkbox(fixture)).toBeNull();
    expect(confirmButton(fixture).disabled).toBe(false);
  });

  it('impactError_showsNoNumbersAndStillConfirms', () => {
    policyImpact.mockReturnValue(throwError(() => new Error('boom')));
    const { fixture, results } = setup('TUTOR', 'OFF');

    expect(text(fixture)).toContain('No se pudo calcular el impacto');
    expect(text(fixture)).not.toContain('Cursos afectados');
    confirmButton(fixture).click();
    expect(results).toEqual([{ confirmed: true, acknowledgeDependents: false }]);
  });

  it('impactError_onModerator_stillNeedsTheCheckbox', () => {
    policyImpact.mockReturnValue(throwError(() => new Error('boom')));
    const { fixture } = setup('MODERATOR', 'OFF');

    expect(confirmButton(fixture).disabled).toBe(true);
  });

  it('cancel_resolvesNotConfirmed', () => {
    const { fixture, results } = setup('MODERATOR', 'OFF');

    cancelButton(fixture).click();
    expect(results).toEqual([{ confirmed: false, acknowledgeDependents: false }]);
  });

  it('whileLoading_confirmIsDisabled', () => {
    policyImpact.mockReturnValue(new Subject<FunctionPolicyImpact>());
    const { fixture } = setup('TUTOR', 'OFF');

    expect(text(fixture)).toContain('Calculando el impacto');
    expect(confirmButton(fixture).disabled).toBe(true);
  });

  it('openFunctionPolicyImpactDialog_emitsTheResultOnceAndRemovesTheDialog', () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: FunctionModelsService, useValue: { policyImpact } },
      ],
    });
    const results: FunctionPolicyImpactDialogResult[] = [];
    let completed = false;
    TestBed.runInInjectionContext(() =>
      openFunctionPolicyImpactDialog({ function: 'TUTOR', mode: 'OFF' }).subscribe({
        next: result => results.push(result),
        complete: () => (completed = true),
      }),
    );
    TestBed.inject(ApplicationRef).tick();

    const button = Array.from(document.body.querySelectorAll('button')).find(b =>
      b.textContent?.includes('Guardar el cambio'),
    )!;
    button.click();

    expect(results).toEqual([{ confirmed: true, acknowledgeDependents: false }]);
    expect(completed).toBe(true);
    expect(document.body.querySelector('app-function-policy-impact-dialog')).toBeNull();
  });
});
