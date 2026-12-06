import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AssistantUsageBudget } from '../../data-access/assistant-usage-budget.models';

import { AssistantUsageBudgetSectionComponent } from './assistant-usage-budget-section.component';

interface FormInternals {
  changeMode(mode: string): void;
  changeValue(value: string): void;
  message(): string;
}

const STORED: AssistantUsageBudget = {
  challengeId: 'c-1',
  maxTurns: 5,
  updatedAt: null,
};

describe('AssistantUsageBudgetSectionComponent', () => {
  function create(inputs: Record<string, unknown> = {}): {
    component: AssistantUsageBudgetSectionComponent;
    form: FormInternals;
  } {
    TestBed.configureTestingModule({
      providers: [
        {
          provide: I18nPort,
          useValue: { t: (key: string): string => key, lang: (): string => 'es' },
        },
      ],
    });
    const fixture = TestBed.createComponent(AssistantUsageBudgetSectionComponent);
    fixture.componentRef.setInput('budget', STORED);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    return {
      component: fixture.componentInstance,
      form: fixture.componentInstance as unknown as FormInternals,
    };
  }

  it('cannot save until something changes', () => {
    const { component } = create();

    expect(component.dirty()).toBe(false);
    expect(component.canSave()).toBe(false);
  });

  it('asks to save a custom number without any steps key', () => {
    const { component, form } = create();

    form.changeValue('8');

    expect(component.dirty()).toBe(true);
    expect(component.canSave()).toBe(true);
    expect(component.request()).toEqual({ maxTurns: 8 });
  });

  it('asks to save unlimited as null', () => {
    const { component, form } = create();

    form.changeMode('unlimited');

    expect(component.canSave()).toBe(true);
    expect(component.request()).toEqual({ maxTurns: null });
  });

  it('blocks the save and names the problem of an invalid value', () => {
    const { component, form } = create();

    form.changeValue('0');
    expect(form.message()).toBe('assistantUsageBudget.errors.tooSmall');
    form.changeValue('');
    expect(form.message()).toBe('assistantUsageBudget.errors.required');
    form.changeValue('2.5');
    expect(form.message()).toBe('assistantUsageBudget.errors.notInteger');
    expect(component.dirty()).toBe(true);
    expect(component.canSave()).toBe(false);
  });

  it('refuses a number the backend cannot store', () => {
    const { component, form } = create();

    form.changeValue('99999999999');

    expect(form.message()).toBe('assistantUsageBudget.errors.tooLarge');
    expect(component.canSave()).toBe(false);
  });

  it('takes any number of turns from 1 up, with no ceiling', () => {
    const { component, form } = create();

    form.changeValue('5000');

    expect(form.message()).toBe('');
    expect(component.canSave()).toBe(true);
    expect(component.request()).toEqual({ maxTurns: 5000 });
  });

  it('does not save while a save is in flight', () => {
    const { component, form } = create({ saving: true });

    form.changeValue('9');

    expect(component.canSave()).toBe(false);
  });
});

describe('AssistantUsageBudgetSectionComponent form', () => {
  function render(inputs: Record<string, unknown>): HTMLElement {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(AssistantUsageBudgetSectionComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders only the turns control with the stored custom value', () => {
    const host = render({ budget: STORED });

    expect(host.querySelector('[data-testid="usage-budget-maxTurns"]')).not.toBeNull();
    expect(host.querySelectorAll('generic-segmented').length).toBe(1);
    expect(host.querySelectorAll('generic-input').length).toBe(1);
    expect(host.querySelector('button[type="submit"]')).toBeNull();
    expect(host.querySelector('.cost-note')).toBeNull();
  });

  it('warns that unlimited turns is not unlimited cost', () => {
    const host = render({ budget: { ...STORED, maxTurns: null } });

    // The amount stays in view, dimmed and disabled, so the teacher sees what a limit offers.
    expect(host.querySelector('.amount')?.classList).toContain('is-off');
    expect(host.querySelector('.cost-note')?.textContent).toContain('costo ilimitado');
  });
});
