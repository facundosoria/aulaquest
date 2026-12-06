import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  FunctionMode,
  FunctionPolicy,
  LlmFunction,
  modesOf,
} from '../../data-access/function-models.models';
import {
  GeneralPolicySummaryComponent,
  POLICY_SUMMARY_MODES_OF,
} from './general-policy-summary.component';

const policy = (overrides: Partial<FunctionPolicy> = {}): FunctionPolicy => ({
  function: 'TUTOR',
  mode: 'ORGANIZATION',
  fallbackToOrganization: true,
  aiHoldHours: 0,
  version: 1,
  updatedAt: '2026-11-10T12:00:00',
  isDefault: false,
  ...overrides,
});

describe('GeneralPolicySummaryComponent', () => {
  let fixture: ComponentFixture<GeneralPolicySummaryComponent>;
  let host: HTMLElement;

  const render = (inputs: Record<string, unknown>): void => {
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
  };
  const text = (): string => host.textContent?.replace(/\s+/g, ' ') ?? '';
  const button = (): HTMLButtonElement => host.querySelector('generic-button button')!;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GeneralPolicySummaryComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('showsTitleAndDescriptionOfEachMode', () => {
    render({ policy: policy({ mode: 'ORGANIZATION' }) });
    expect(text()).toContain('Organización');
    expect(text()).toContain('Usa la key de la organización, o la del docente si tiene.');
    render({ policy: policy({ mode: 'TEACHER_KEY_ONLY' }) });
    expect(text()).toContain('Docente');
    expect(text()).toContain('Solo con la key del docente.');
    render({ policy: policy({ mode: 'OFF' }) });
    expect(text()).toContain('Desactivada');
    expect(text()).toContain('Sin IA, aunque el docente tenga key.');
  });

  it('defaultsToOrganizationWithoutPolicy', () => {
    render({ policy: null });
    expect(text()).toContain('Organización');
  });

  it('showsOrganizationOnlyDescriptionWhenPolicyIsNullAndFnIsOrgOnly', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: POLICY_SUMMARY_MODES_OF,
          useValue: (fn: LlmFunction): readonly FunctionMode[] =>
            fn === 'EMBEDDING' ? ['ORGANIZATION', 'OFF'] : modesOf(fn),
        },
      ],
    });
    fixture = TestBed.createComponent(GeneralPolicySummaryComponent);
    host = fixture.nativeElement as HTMLElement;

    render({ policy: null, fn: 'EMBEDDING' });
    expect(text()).toContain('Organización');
    expect(host.querySelector('.mode-description')?.textContent?.trim()).toBe(
      'Usa la key de la organización.',
    );

    render({ policy: null, fn: 'TUTOR' });
    expect(host.querySelector('.mode-description')?.textContent?.trim()).toBe(
      'Usa la key de la organización, o la del docente si tiene.',
    );
  });

  it('showsTheFallbackLineInThreeVariantsForTeacherKey', () => {
    render({ policy: policy({ mode: 'TEACHER_KEY_ONLY', fallbackToOrganization: false }) });
    expect(text()).toContain('Respaldo de la organización: No');
    render({ policy: policy({ mode: 'TEACHER_KEY_ONLY', fallbackToOrganization: true }) });
    expect(text()).toContain('Respaldo de la organización: Sí · sin límite');
    render({
      policy: policy({
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: true,
        fallbackCapUsd: 25,
        fallbackCapPeriod: 'WEEK',
      }),
    });
    expect(text()).toContain('Respaldo de la organización: Sí · límite 25 USD semana');
  });

  it('treatsZeroNegativeOrPeriodlessFallbackCapsAsNoCap', () => {
    render({
      policy: policy({
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: true,
        fallbackCapUsd: 0,
        fallbackCapPeriod: 'MONTH',
      }),
    });
    expect(text()).toContain('Respaldo de la organización: Sí · sin límite');

    render({
      policy: policy({
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: true,
        fallbackCapUsd: -10,
        fallbackCapPeriod: 'MONTH',
      }),
    });
    expect(text()).toContain('Respaldo de la organización: Sí · sin límite');

    render({
      policy: policy({
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: true,
        fallbackCapUsd: 25,
        fallbackCapPeriod: null,
      }),
    });
    expect(text()).toContain('Respaldo de la organización: Sí · sin límite');

    render({
      policy: policy({
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: true,
        fallbackCapUsd: 25,
        fallbackCapPeriod: 'MONTH',
      }),
    });
    expect(text()).toContain('Respaldo de la organización: Sí · límite 25 USD mes');
  });

  it('hidesTheFallbackInOtherModes', () => {
    render({ policy: policy({ mode: 'ORGANIZATION' }) });
    expect(text()).not.toContain('Respaldo de la organización');
    render({ policy: policy({ mode: 'OFF' }) });
    expect(text()).not.toContain('Respaldo de la organización');
  });

  it('showsThePendingCalloutOnlyWithPendingData', () => {
    render({ policy: policy() });
    expect(host.querySelector('generic-callout')).toBeNull();
    render({ policy: policy({ pendingMode: 'OFF', pendingEffectiveAt: '2026-12-01T12:00:00' }) });
    expect(host.querySelector('generic-callout')).not.toBeNull();
    expect(text()).toContain('Pasa a Desactivada el');
    expect(text()).toMatch(/\d{2}\/\d{2}\/\d{4}|2026/);
  });

  it('emitsEditOnClick', () => {
    render({ policy: policy() });
    let emitted = 0;
    fixture.componentInstance.edit.subscribe(() => emitted++);
    button().click();
    expect(emitted).toBe(1);
    expect(button().getAttribute('aria-label')).toBe('Editar credencial de API');
  });

  it('disablesTheButtonWhenEditDisabledOrLoading', () => {
    render({ policy: policy(), editDisabled: false, loading: false });
    expect(button().disabled).toBe(false);
    render({ editDisabled: true });
    expect(button().disabled).toBe(true);
    render({ editDisabled: false, loading: true });
    expect(button().disabled).toBe(true);
  });

  it('linksTheButtonToTheElementThatExplainsWhyItIsDisabled', () => {
    render({ policy: policy(), editDisabled: true, editDescribedBy: 'general-edit-blocked' });
    expect(button().getAttribute('aria-describedby')).toBe('general-edit-blocked');
    render({ editDisabled: false, editDescribedBy: null });
    expect(button().hasAttribute('aria-describedby')).toBe(false);
  });

  it('showsOnlyTheSkeletonWhileLoading', () => {
    render({ policy: policy({ mode: 'TEACHER_KEY_ONLY' }), loading: true });
    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(text()).not.toContain('Docente');
    expect(host.querySelector('generic-callout')).toBeNull();
  });

  it('showsEmDashAndHidesDetailsWhenUnreadable', () => {
    render({ policy: null, unreadable: true });
    expect(host.querySelector('.mode-title')?.textContent?.trim()).toBe('—');
    expect(host.querySelector('.mode-description')).toBeNull();
    expect(host.querySelector('generic-icon')).toBeNull();
    expect(text()).not.toContain('Organización');
    expect(host.querySelector('.fallback')).toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();

    render({
      policy: policy({
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: true,
        pendingMode: 'OFF',
        pendingEffectiveAt: '2026-12-01T12:00:00',
      }),
      unreadable: true,
    });
    expect(host.querySelector('.mode-title')?.textContent?.trim()).toBe('—');
    expect(host.querySelector('.mode-description')).toBeNull();
    expect(host.querySelector('generic-icon')).toBeNull();
    expect(text()).not.toContain('Docente');
    expect(text()).not.toContain('Respaldo de la organización');
    expect(host.querySelector('.fallback')).toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();
  });
});
