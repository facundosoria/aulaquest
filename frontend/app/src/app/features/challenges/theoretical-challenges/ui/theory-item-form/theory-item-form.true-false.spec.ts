import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { TheoryItemFormComponent } from './theory-item-form.component';

describe('TheoryItemFormComponent true/false answer', () => {
  let fixture: ComponentFixture<TheoryItemFormComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', 'TRUE_FALSE');
    fixture.componentRef.setInput('item', null);
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const radio = (value: string): HTMLInputElement =>
    host().querySelector<HTMLInputElement>(`.tf-choices input[type="radio"][value="${value}"]`)!;

  const section = (): HTMLElement => host().querySelector<HTMLElement>('fieldset.answer-section')!;

  it('offers two native radios in a group named by the section heading, with no colored buttons', () => {
    expect(host().querySelectorAll('.tf-choices input[type="radio"]')).toHaveLength(2);
    expect(section().querySelector('legend')?.textContent?.trim()).toBe('Respuesta correcta');
    // The heading shows once: the radio group has no legend of its own.
    expect(host().querySelector('.tf-choices legend')).toBeNull();
    expect(host().textContent?.split('Respuesta correcta').length).toBe(2);
    expect(host().querySelector('.tf-choices button')).toBeNull();
    expect(host().textContent).toContain('Verdadero');
    expect(host().textContent).toContain('Falso');
  });

  it('places the penalty checkbox after the radio group, inside the section, and toggles it', () => {
    const choices = host().querySelector('.tf-choices')!;
    const penalty = section().querySelector<HTMLElement>('.tf-penalty')!;
    expect(penalty.textContent).toContain('Restar si responde mal');
    expect(
      choices.compareDocumentPosition(penalty) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(fixture.componentInstance.penalty()).toBe(false);

    penalty.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.penalty()).toBe(true);
  });

  it('asks for a claim, with an example, in the statement placeholder', () => {
    const placeholder = host()
      .querySelector('.statement-input textarea')
      ?.getAttribute('placeholder');
    expect(placeholder).toBe(
      'Escribí una afirmación. Ej.: Una clase puede heredar de dos clases en Java',
    );
  });

  it('exposes the checked state and updates the form value for both options', () => {
    expect(radio('true').checked).toBe(true);
    expect(radio('false').checked).toBe(false);

    radio('false').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.tfCorrectValue()).toBe(false);
    expect(radio('false').checked).toBe(true);
    expect(radio('true').checked).toBe(false);
    expect(fixture.componentInstance.buildRequest().criterion).toEqual({ correctValue: false });

    radio('true').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.tfCorrectValue()).toBe(true);
    expect(radio('true').checked).toBe(true);
  });

  it('shows the backend error about the correct answer in a callout near the control', () => {
    fixture.componentRef.setInput('fieldErrors', {
      'criterion.correct_value': 'Indicá la respuesta correcta.',
    });
    fixture.detectChanges();

    const callout = host().querySelector('generic-callout.field-error-banner');
    expect(callout?.textContent).toContain('Indicá la respuesta correcta.');
    expect(callout?.querySelector('[role="alert"]')).not.toBeNull();
    expect(host().querySelector('.tf-choices')).not.toBeNull();
  });
});
