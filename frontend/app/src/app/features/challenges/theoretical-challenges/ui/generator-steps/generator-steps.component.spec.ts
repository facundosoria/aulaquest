import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericStepper } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { GeneratorStepsComponent } from './generator-steps.component';

/** The stepper the component renders, typed through its injector (not `componentInstance`). */
const stepperOf = (fixture: ComponentFixture<GeneratorStepsComponent>): GenericStepper =>
  fixture.debugElement.query(By.directive(GenericStepper)).injector.get(GenericStepper);

describe('GeneratorStepsComponent (HU92)', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [GeneratorStepsComponent],
      providers: [provideSpanishI18n()],
    });
  });

  it('shows the three steps of the generator in Spanish, in order', () => {
    const fixture = TestBed.createComponent(GeneratorStepsComponent);
    fixture.componentRef.setInput('current', 0);
    fixture.detectChanges();

    expect(
      stepperOf(fixture)
        .steps()
        .map(step => step.label),
    ).toEqual(['Pedir', 'Revisar', 'Añadir al banco']);
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Pedir');
    expect(text).toContain('Revisar');
    expect(text).toContain('Añadir al banco');
  });

  it('names the group of steps with the translated label', () => {
    const fixture = TestBed.createComponent(GeneratorStepsComponent);
    fixture.componentRef.setInput('current', 0);
    fixture.detectChanges();

    const group = (fixture.nativeElement as HTMLElement).querySelector('[role="group"]')!;
    expect(group.getAttribute('aria-label')).toBe('Pasos del generador');
  });

  it('keeps every step out of the tab order, since none of them navigates', () => {
    const fixture = TestBed.createComponent(GeneratorStepsComponent);
    fixture.componentRef.setInput('current', 1);
    fixture.detectChanges();

    const buttons = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')];
    expect(buttons).toHaveLength(3);
    expect(buttons.every(button => button.disabled)).toBe(true);
  });

  it('forwards the current step as the active index of the stepper', () => {
    const fixture = TestBed.createComponent(GeneratorStepsComponent);
    fixture.componentRef.setInput('current', 2);
    fixture.detectChanges();

    expect(stepperOf(fixture).currentIndex()).toBe(2);
  });

  it('follows the current step when it changes', () => {
    const fixture = TestBed.createComponent(GeneratorStepsComponent);
    fixture.componentRef.setInput('current', 1);
    fixture.detectChanges();
    fixture.componentRef.setInput('current', 2);
    fixture.detectChanges();

    expect(stepperOf(fixture).currentIndex()).toBe(2);
  });
});
