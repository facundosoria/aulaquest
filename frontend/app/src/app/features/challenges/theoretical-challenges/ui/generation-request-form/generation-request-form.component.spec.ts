import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import en from '../../../../../../assets/i18n/en.json';
import { I18nPort } from '../../../../../core/i18n';
import { FakeI18nPort, provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { GenericButton, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';

import {
  DEFAULT_GENERATION_FORM,
  EMPTY_TYPE_PERCENT,
  GenerationFormValue,
} from '../../data-access/question-generator.rules';
import { GeneratorSectionComponent } from '../generator-section/generator-section.component';
import { QuestionTypeCountsComponent } from '../question-type-counts/question-type-counts.component';
import { TypeDifficultyCustomComponent } from '../type-difficulty-custom/type-difficulty-custom.component';
import { GenerationRequestFormComponent } from './generation-request-form.component';

describe('GenerationRequestFormComponent (HU85, HU120)', () => {
  let fixture: ComponentFixture<GenerationRequestFormComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [GenerationRequestFormComponent],
    });
    fixture = TestBed.createComponent(GenerationRequestFormComponent);
    fixture.componentRef.setInput('value', DEFAULT_GENERATION_FORM);
    fixture.componentRef.setInput('material', [
      { id: 'doc-1', name: 'Apuntes.pdf', pageCount: 12 },
      { id: 'doc-2', name: 'Guia.pdf', pageCount: 1 },
    ]);
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const value = (): GenerationFormValue => fixture.componentInstance.value();
  const sections = (): GeneratorSectionComponent[] =>
    fixture.debugElement
      .queryAll(By.directive(GeneratorSectionComponent))
      .map(element => element.componentInstance as GeneratorSectionComponent);
  const section = (title: string): GeneratorSectionComponent =>
    sections().find(candidate => candidate.heading() === title)!;
  const typeCounts = (): QuestionTypeCountsComponent =>
    fixture.debugElement.query(By.directive(QuestionTypeCountsComponent))
      .componentInstance as QuestionTypeCountsComponent;
  const click = (label: string, scope: Element = host()): void => {
    const button = [...scope.querySelectorAll('button')].find(
      candidate => candidate.textContent?.trim() === label,
    );
    button!.click();
    fixture.detectChanges();
  };

  it('shows three numbered sections, all open, with a badge each', () => {
    expect(sections().map(card => [card.number(), card.heading(), card.badge()])).toEqual([
      [1, 'Material', '0 documentos'],
      [2, 'Cantidad, tipo y dificultad', '10 preguntas'],
      [3, 'Tema e indicaciones', 'Opcional'],
    ]);
    expect(host().querySelector('generic-disclosure')).toBeNull();
    expect(host().querySelector('[data-group="documents"]')).not.toBeNull();
  });

  it('keeps the difficulties in the section of the quantity, under their total', () => {
    const quantity = fixture.debugElement
      .queryAll(By.directive(GeneratorSectionComponent))
      .find(card => (card.componentInstance as GeneratorSectionComponent).number() === 2)!
      .nativeElement as HTMLElement;

    expect(
      quantity.querySelector('[data-group="difficulty"] .difficulty-title')?.textContent,
    ).toContain('Total por dificultad');
    expect(quantity.querySelector('[data-group="questions"]')).not.toBeNull();
  });

  it('keeps the topic and the instructions as two fields of one section', () => {
    const topic = host().querySelector('[data-group="optional"]')!;

    expect(topic.querySelector('generic-input')).not.toBeNull();
    expect(topic.querySelector('generic-textarea')).not.toBeNull();
  });

  it('HU92 - draws a segment of the bar for each level, as long as its questions', () => {
    const grow = [...host().querySelectorAll<HTMLElement>('.stack .segment')].map(
      segment => segment.style.flexGrow,
    );
    expect(grow).toEqual(['5', '4', '1']);
  });

  it('HU92 - a type with one level says so and moves the totals', () => {
    const row = host().querySelector('[data-type="TRUE_FALSE"]')!;
    [...row.querySelectorAll('button')].find(b => b.textContent?.trim() === 'Difícil')!.click();
    fixture.detectChanges();

    expect(value().typePlans.TRUE_FALSE?.mode).toBe('HARD');
    expect(row.querySelector('.breakdown')?.textContent).toBe('Difícil 2');
    expect(host().querySelector('.levels')?.textContent).toContain('Difícil · 3');
  });

  it('HU92 - "Personalizado" opens the custom split and keeps it only with "Listo"', () => {
    const custom = (): Element | null => host().querySelector('app-type-difficulty-custom');
    const open = (): void => {
      const row = host().querySelector('[data-type="TRUE_FALSE"]')!;
      [...row.querySelectorAll('button')]
        .find(b => b.textContent?.trim() === 'Personalizado')!
        .click();
      fixture.detectChanges();
    };

    open();
    expect(custom()).not.toBeNull();
    expect(host().querySelector('form')).toBeNull();

    click('Volver al pedido', custom()!);
    expect(custom()).toBeNull();
    expect(value().typePlans.TRUE_FALSE).toBeUndefined();

    open();
    click('Listo', custom()!);
    expect(custom()).toBeNull();
    expect(value().typePlans.TRUE_FALSE?.mode).toBe('CUSTOM');
  });

  it('asks for the questions the custom split adds up to, within the room the request has left', () => {
    const row = host().querySelector('[data-type="TRUE_FALSE"]')!;
    [...row.querySelectorAll('button')]
      .find(b => b.textContent?.trim() === 'Personalizado')!
      .click();
    fixture.detectChanges();

    const panel = fixture.debugElement.query(By.directive(TypeDifficultyCustomComponent))
      .componentInstance as TypeDifficultyCustomComponent;
    // 30 questions at most, 8 of them asked for by the other types.
    expect(panel.room()).toBe(22);
    panel.applied.emit({
      count: 3,
      plan: { mode: 'CUSTOM', custom: { easy: 1, medium: 1, hard: 1 }, choices: [] },
    });
    fixture.detectChanges();

    expect(value().typeCount.trueFalse).toBe(3);
    expect(value().typePlans.TRUE_FALSE?.custom).toEqual({ easy: 1, medium: 1, hard: 1 });
    expect(text()).toContain('Generar 11 preguntas');
  });

  it('HU92 - the button says how many questions it asks for', () => {
    expect(text()).toContain('Generar 10 preguntas');

    typeCounts().counts.set(EMPTY_TYPE_PERCENT);
    fixture.detectChanges();

    expect(text()).toContain('Generar preguntas');
  });

  it('sends with one full-width button', () => {
    const submit = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .map(element => element.componentInstance as GenericButton)
      .find(button => button.type() === 'submit')!;

    expect(submit.block()).toBe(true);
  });

  it('says how many documents are chosen in the badge of the material', () => {
    fixture.componentRef.setInput('value', {
      ...DEFAULT_GENERATION_FORM,
      documents: [{ documentId: 'doc-2', pageFrom: null, pageTo: null }],
    });
    fixture.detectChanges();

    expect(section('Material').badge()).toBe('1 documento');
    expect(section('Material').tone()).toBe('success');
  });

  it('shows the error of the material in its section', () => {
    fixture.componentRef.setInput('errors', { documents: 'Elegí al menos un documento.' });
    fixture.detectChanges();

    expect(text()).toContain('Elegí al menos un documento.');
  });

  it('the total is the sum of the questions by type', () => {
    const quantity = 'Cantidad, tipo y dificultad';
    expect(section(quantity).badge()).toBe('10 preguntas');

    typeCounts().counts.set({ ...DEFAULT_GENERATION_FORM.typeCount, cloze: 2 });
    fixture.detectChanges();

    expect(value().typeCount.cloze).toBe(2);
    expect(section(quantity).badge()).toBe('12 preguntas');
  });

  it('says one question in singular', () => {
    typeCounts().counts.set({ ...EMPTY_TYPE_PERCENT, multipleChoice: 1 });
    fixture.detectChanges();

    expect(section('Cantidad, tipo y dificultad').badge()).toBe('1 pregunta');
    expect(text()).toContain('Generar 1 pregunta');
    expect(text()).not.toContain('1 preguntas');
  });

  it('describes the group of the questions with its hint and total, and its error', () => {
    const fieldset = (): Element => host().querySelector('fieldset[aria-describedby~="type-sum"]')!;

    expect(fieldset().getAttribute('aria-describedby')).toBe('type-hint type-sum');
    // The hint it points to lives in the same header row as «Agregar tipo» and «Repartir».
    const hint = fieldset().querySelector('#type-hint');
    expect(hint).not.toBeNull();
    expect(hint!.closest('.head')?.querySelector('.actions')).not.toBeNull();

    fixture.componentRef.setInput('errors', { totalQuestions: 'Pedí entre 1 y 30 preguntas.' });
    fixture.detectChanges();

    expect(fieldset().getAttribute('aria-describedby')).toBe('type-hint type-sum type-error');
    expect(text()).toContain('Pedí entre 1 y 30 preguntas.');
  });

  it('shows the loaded value of "Ajustar el pedido"', () => {
    fixture.componentRef.setInput('value', {
      ...DEFAULT_GENERATION_FORM,
      focusTopic: 'normalización',
      instructions: 'Preguntas cortas, sin código.',
    });
    fixture.detectChanges();

    const focus = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput)
      .find(input => input.label() === 'Tema de foco')!;
    const textarea = fixture.debugElement.query(By.directive(GenericTextarea))
      .componentInstance as GenericTextarea;

    expect(focus.value()).toBe('normalización');
    expect(textarea.value()).toBe('Preguntas cortas, sin código.');
  });

  it('says the hand-made field errors in one polite region, not one alert per field', () => {
    fixture.componentRef.setInput('errors', {
      documents: 'Elegí al menos un documento.',
    });
    fixture.detectChanges();

    expect(host().querySelector('[role="alert"]')).toBeNull();
    const summary = host().querySelector('p.visually-hidden[role="status"]');
    expect(summary?.textContent).toContain('Elegí al menos un documento.');
  });
});

/** Flattens a nested dictionary into dot-separated keys, as the fake port expects it. */
const flatten = (node: unknown, prefix = ''): Record<string, string> =>
  typeof node !== 'object' || node === null
    ? { [prefix]: String(node) }
    : Object.entries(node).reduce<Record<string, string>>(
        (flat, [key, value]) => ({ ...flat, ...flatten(value, prefix ? `${prefix}.${key}` : key) }),
        {},
      );

describe('GenerationRequestFormComponent in English (HU92)', () => {
  it('shows the hint of the instructions in English when English is active', () => {
    TestBed.configureTestingModule({
      providers: [{ provide: I18nPort, useValue: new FakeI18nPort(flatten(en)) }],
      imports: [GenerationRequestFormComponent],
    });
    const fixture = TestBed.createComponent(GenerationRequestFormComponent);
    fixture.componentRef.setInput('value', DEFAULT_GENERATION_FORM);
    fixture.componentRef.setInput('material', []);
    fixture.detectChanges();

    const textarea = fixture.debugElement.query(By.directive(GenericTextarea))
      .componentInstance as GenericTextarea;

    expect(textarea.hint()).toBe('Optional. These do not change the number, types or difficulty.');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Opcional.');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('#type-hint')?.textContent?.trim(),
    ).toBe('You can ask for up to 30 questions per request.');
  });
});
