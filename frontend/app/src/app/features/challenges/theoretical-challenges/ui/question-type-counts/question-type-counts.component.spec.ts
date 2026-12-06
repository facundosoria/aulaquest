import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericDropdown, GenericProgress } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  DEFAULT_GENERATION_FORM,
  EMPTY_TYPE_PERCENT,
  TypeCount,
} from '../../data-access/question-generator.rules';
import { CountFieldComponent } from '../count-field/count-field.component';
import { QuestionTypeCountsComponent } from './question-type-counts.component';

describe('QuestionTypeCountsComponent (HU120)', () => {
  let fixture: ComponentFixture<QuestionTypeCountsComponent>;

  const render = (counts: TypeCount = DEFAULT_GENERATION_FORM.typeCount): void => {
    fixture.componentRef.setInput('counts', counts);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [QuestionTypeCountsComponent],
    });
    fixture = TestBed.createComponent(QuestionTypeCountsComponent);
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const counts = (): TypeCount => fixture.componentInstance.counts();
  const fields = (): CountFieldComponent[] =>
    fixture.debugElement
      .queryAll(By.directive(CountFieldComponent))
      .map(element => element.componentInstance as CountFieldComponent);
  const field = (label: string): CountFieldComponent =>
    fields().find(candidate => candidate.label() === label)!;
  const dropdown = (): GenericDropdown | undefined =>
    fixture.debugElement.query(By.directive(GenericDropdown))?.componentInstance as
      GenericDropdown | undefined;
  const button = (label: string): HTMLButtonElement =>
    [...host().querySelectorAll<HTMLButtonElement>('button')].find(
      candidate => candidate.textContent?.trim() === label,
    )!;

  it('lists only the types in use, each with its share of the request', () => {
    render();

    expect(fields().map(candidate => [candidate.label(), candidate.note()])).toEqual([
      ['Opción múltiple', '50 %'],
      ['Verdadero o falso', '20 %'],
      ['Respuesta corta', '10 %'],
      ['Respuesta abierta', '20 %'],
    ]);
  });

  it('puts the hint and the actions in one header row when it is given a hint', () => {
    fixture.componentRef.setInput('hint', 'Podés pedir hasta 30 preguntas por solicitud.');
    fixture.componentRef.setInput('hintId', 'type-hint');
    render();

    const head = host().querySelector('.head')!;
    expect(head.querySelector('#type-hint')?.textContent?.trim()).toBe(
      'Podés pedir hasta 30 preguntas por solicitud.',
    );
    expect(head.querySelector('.actions')).not.toBeNull();
  });

  it('shows only the actions when it has no hint', () => {
    render();

    expect(host().querySelector('.head .hint')).toBeNull();
    expect(host().querySelector('.head .actions')).not.toBeNull();
  });

  it('offers the other types in "Agregar tipo"', () => {
    render();

    expect(
      dropdown()
        ?.items()
        .map(item => item.label),
    ).toEqual([
      'Emparejamiento',
      'Ordenamiento',
      'Palabra faltante',
      'Numérica',
      'Respuestas anidadas (Cloze)',
    ]);
  });

  it('a new type starts with one question and takes the focus', async () => {
    render();

    dropdown()!.itemSelect.emit({ id: 'CLOZE', label: 'Respuestas anidadas (Cloze)' });
    fixture.detectChanges();
    await fixture.whenStable();

    expect(counts().cloze).toBe(1);
    expect(fields().map(candidate => candidate.label())).toContain('Respuestas anidadas (Cloze)');
    expect(document.activeElement).toBe(host().querySelector('[data-type="CLOZE"] input'));
  });

  it('removing a type asks for none of it and leaves it in "Agregar tipo"', () => {
    render();

    field('Respuesta corta').removed.emit();
    fixture.detectChanges();

    expect(counts().shortAnswer).toBe(0);
    expect(fields().map(candidate => candidate.label())).not.toContain('Respuesta corta');
    expect(
      dropdown()
        ?.items()
        .map(item => item.label),
    ).toContain('Respuesta corta');
  });

  it('removing the last type takes the focus to "Agregar tipo"', async () => {
    render({ ...EMPTY_TYPE_PERCENT, multipleChoice: 3 });

    field('Opción múltiple').removed.emit();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(host().querySelector('.actions generic-dropdown button'));
  });

  it('turns "Agregar tipo" off while the request is being sent', () => {
    fixture.componentRef.setInput('disabled', true);
    render();

    expect(
      dropdown()
        ?.items()
        .every(item => item.disabled),
    ).toBe(true);

    dropdown()!.itemSelect.emit({ id: 'CLOZE', label: 'Respuestas anidadas (Cloze)' });
    fixture.detectChanges();

    expect(counts().cloze).toBe(0);
  });

  it('a type keeps its row at 0 until it is removed', () => {
    render();

    field('Respuesta corta').valueChange.emit(0);
    fixture.detectChanges();

    expect(fields().map(candidate => candidate.label())).toContain('Respuesta corta');
  });

  it('no type can ask for more than the room the request has left', () => {
    render({ ...EMPTY_TYPE_PERCENT, multipleChoice: 20, trueFalse: 4 });

    expect(field('Opción múltiple').max()).toBe(26);
    expect(field('Verdadero o falso').max()).toBe(10);
  });

  it('splits the same total in equal parts among the types on screen', () => {
    render();

    button('Repartir en partes iguales').click();
    fixture.detectChanges();

    expect(counts()).toEqual({
      ...EMPTY_TYPE_PERCENT,
      multipleChoice: 3,
      trueFalse: 3,
      shortAnswer: 2,
      openAnswer: 2,
    });
  });

  it('has no meter of the total against the limit', () => {
    render();

    expect(fixture.debugElement.query(By.directive(GenericProgress))).toBeNull();
  });

  it('HU92 - keeps the difficulty in the line of the counter and its split under the name', () => {
    render();

    const row = host().querySelector('[data-type="MULTIPLE_CHOICE"] .row')!;
    const order = [...row.children].map(child => child.className || child.tagName.toLowerCase());

    expect(order.slice(0, 4).map(name => name.split(' ')[0])).toEqual([
      'text',
      'stepper',
      'generic-segmented',
      'note',
    ]);
    expect(row.querySelector('.text .breakdown')).not.toBeNull();
  });

  it('HU92 - draws again each time the professor goes back to "Aleatorio"', () => {
    fixture.componentRef.setInput('plans', {});
    render({ ...EMPTY_TYPE_PERCENT, multipleChoice: 10 });
    const row = (): Element => host().querySelector('[data-type="MULTIPLE_CHOICE"]')!;
    const choose = (mode: string): void => {
      [...row().querySelectorAll('button')].find(b => b.textContent?.trim() === mode)!.click();
      fixture.detectChanges();
    };
    const split = (): string | null | undefined => row().querySelector('.breakdown')?.textContent;

    const first = split();
    choose('Difícil');
    expect(split()).toBe('Difícil 10');

    choose('Aleatorio');
    const second = split();
    expect(second).not.toBe(first);
    expect(second).not.toBe('Difícil 10');

    choose('Fácil');
    choose('Aleatorio');
    expect(split()).not.toBe(second);
  });

  it('offers Aleatorio, Fácil, Media, Difícil and Personalizado, in that order', () => {
    render({ ...EMPTY_TYPE_PERCENT, multipleChoice: 4 });

    const row = host().querySelector('[data-type="MULTIPLE_CHOICE"]')!;
    expect(
      [...row.querySelectorAll('generic-segmented button')].map(b => b.textContent?.trim()),
    ).toEqual(['Aleatorio', 'Fácil', 'Media', 'Difícil', 'Personalizado']);
  });

  it('puts every question of the type in medium when «Media» is chosen', () => {
    fixture.componentRef.setInput('plans', {});
    render({ ...EMPTY_TYPE_PERCENT, multipleChoice: 4 });
    const row = host().querySelector('[data-type="MULTIPLE_CHOICE"]')!;

    [...row.querySelectorAll('button')].find(b => b.textContent?.trim() === 'Media')!.click();
    fixture.detectChanges();

    expect(row.querySelector('.breakdown')?.textContent).toBe('Media 4');
    expect(fixture.componentInstance.plans().MULTIPLE_CHOICE?.mode).toBe('MEDIUM');
  });

  it('HU92 - draws the split of a type the professor adds', () => {
    render({ ...EMPTY_TYPE_PERCENT, multipleChoice: 1 });

    dropdown()!.itemSelect.emit(
      dropdown()!
        .items()
        .find(item => item.id === 'TRUE_FALSE')!,
    );
    fixture.detectChanges();

    const plan = fixture.componentInstance.plans().TRUE_FALSE;
    expect(plan?.mode).toBe('RANDOM');
    expect(plan?.seed).toBeDefined();
  });

  it('says so when no type is chosen', () => {
    render(EMPTY_TYPE_PERCENT);

    expect(host().textContent).toContain('Todavía no elegiste tipos de pregunta.');
  });
});
