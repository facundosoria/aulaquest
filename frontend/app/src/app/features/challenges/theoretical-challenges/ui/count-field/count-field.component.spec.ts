import { GenericIcon, GenericInput } from '@2026-p4-fe/ui';
import { By } from '@angular/platform-browser';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { CountFieldComponent } from './count-field.component';

describe('CountFieldComponent (HU120)', () => {
  let fixture: ComponentFixture<CountFieldComponent>;
  let emitted: number[];
  let removed: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CountFieldComponent],
    });
    fixture = TestBed.createComponent(CountFieldComponent);
    fixture.componentRef.setInput('label', 'Opción múltiple');
    fixture.componentRef.setInput('value', 5);
    fixture.componentRef.setInput('max', 25);
    emitted = [];
    removed = 0;
    fixture.componentInstance.valueChange.subscribe(count => emitted.push(count));
    fixture.componentInstance.removed.subscribe(() => removed++);
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const input = (): HTMLInputElement => host().querySelector('input')!;
  const type = (text: string): void => {
    input().value = text;
    input().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  const button = (label: string): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!;

  it('is a numeric field named by its label', () => {
    expect(input().inputMode).toBe('numeric');
    expect(input().value).toBe('5');
    expect(host().querySelector('label')?.textContent?.trim()).toBe('Opción múltiple');
  });

  it('HU92 - steps one at a time', () => {
    button('Una más: Opción múltiple').click();
    button('Una menos: Opción múltiple').click();

    expect(emitted).toEqual([6, 4]);
  });

  it('HU92 - does not step under 0 or past the room left', () => {
    fixture.componentRef.setInput('value', 0);
    fixture.detectChanges();
    expect(button('Una menos: Opción múltiple').disabled).toBe(true);

    fixture.componentRef.setInput('value', 25);
    fixture.detectChanges();
    expect(button('Una más: Opción múltiple').disabled).toBe(true);
  });

  it('HU92 - a cleared field steps from 0', () => {
    fixture.componentRef.setInput('value', Number.NaN);
    fixture.detectChanges();

    button('Una más: Opción múltiple').click();

    expect(emitted).toEqual([1]);
  });

  it('HU92 - describes the field with its hint', () => {
    fixture.componentRef.setInput('hint', 'Elegir una respuesta.');
    fixture.detectChanges();

    const hint = host().querySelector('.hint')!;
    expect(input().getAttribute('aria-describedby')).toContain(hint.id);
  });

  it('emits the typed count', () => {
    type('12');

    expect(emitted).toEqual([12]);
  });

  it('H-52 - takes only whole numbers: a decimal point is refused, not turned into digits', () => {
    type('2.5');

    expect(emitted).toEqual([]);
    expect(input().value).toBe('5');
    expect(host().querySelector('.notice')?.textContent?.trim()).toBe(
      'Escribí solo números enteros, 0 o más.',
    );
  });

  it('H-52 - refuses a minus sign, so -3 is not read as 3', () => {
    type('-3');

    expect(emitted).toEqual([]);
    expect(input().value).toBe('5');
    expect(host().querySelector('.notice')).not.toBeNull();
  });

  it('H-52 - a count past the room left is brought back to it, and says the total maximum', () => {
    type('29');

    expect(emitted).toEqual([25]);
    expect(input().value).toBe('25');
    expect(host().querySelector('.notice')?.textContent?.trim()).toBe(
      'El máximo es 30 preguntas en total',
    );
  });

  it('H-52 - a count taken as typed shows no notice, and the next valid count clears it', () => {
    type('2.5');
    type('12');

    expect(emitted).toEqual([12]);
    expect(host().querySelector('.notice')).toBeNull();
  });

  it('brings a count past the room left back to it, on screen too', () => {
    type('29');

    expect(emitted).toEqual([25]);
    expect(input().value).toBe('25');
  });

  it('a cleared field emits NaN, so the page can tell it from a 0', () => {
    type('');

    expect(emitted.length).toBe(1);
    expect(Number.isNaN(emitted[0])).toBe(true);
  });

  it('shows its note beside the stepper, and the hint when there is one', () => {
    fixture.componentRef.setInput('note', '50 %');
    fixture.componentRef.setInput('hint', 'Elegir una respuesta entre varias opciones.');
    fixture.detectChanges();

    expect(host().querySelector('.note')?.textContent?.trim()).toBe('50 %');
    expect(host().querySelector('.hint')?.textContent?.trim()).toBe(
      'Elegir una respuesta entre varias opciones.',
    );
  });

  it('offers ✕ only with its accessible name, and says when it is used', () => {
    expect(host().querySelectorAll('button').length).toBe(2);

    fixture.componentRef.setInput('removeLabel', 'Quitar Opción múltiple');
    fixture.detectChanges();
    const remove = button('Quitar Opción múltiple');
    remove.click();

    expect(remove.getAttribute('aria-label')).toBe('Quitar Opción múltiple');
    expect(remove.type).toBe('button');
    expect(removed).toBe(1);
  });

  it('turns the field, the stepper and ✕ off while the request is being sent', () => {
    fixture.componentRef.setInput('removeLabel', 'Quitar Opción múltiple');
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    expect(input().disabled).toBe(true);
    host()
      .querySelectorAll('button')
      .forEach(candidate => expect(candidate.disabled).toBe(true));
  });

  it('draws the stepper buttons alike: the same box and icons of one size', () => {
    const decrease = host().querySelector<HTMLButtonElement>('.stepper button:first-child')!;
    const increase = host().querySelector<HTMLButtonElement>('.stepper button:last-child')!;
    const icons = fixture.debugElement
      .queryAll(By.directive(GenericIcon))
      .map(icon => icon.componentInstance as GenericIcon);

    expect(decrease.textContent?.trim()).toBe('');
    expect(icons.map(icon => icon.size())).toEqual([16, 16]);
    expect(decrease.classList.contains('tpi-sm')).toBe(false);
    expect(increase.classList.contains('tpi-sm')).toBe(false);
  });

  it('joins the stepper in one piece: the field takes its width from the piece, not from its digits', () => {
    const pieces = [...host().querySelector('.stepper')!.children].map(child =>
      child.tagName.toLowerCase(),
    );
    const field = fixture.debugElement.query(By.directive(GenericInput))
      .componentInstance as GenericInput;

    expect(pieces).toEqual(['button', 'generic-input', 'button']);
    expect(field.chars()).toBeUndefined();
  });

  it('keeps the name beside its stepper when it is compact', () => {
    expect(host().querySelector('.row')?.classList.contains('compact')).toBe(false);

    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();

    expect(host().querySelector('.row')?.classList.contains('compact')).toBe(true);
  });

  it('draws the steps with the icons of the kit', () => {
    const icons = fixture.debugElement
      .queryAll(By.directive(GenericIcon))
      .map(icon => (icon.componentInstance as GenericIcon).name());

    expect(icons).toContain('minus');
    expect(icons).toContain('plus');
  });
});
