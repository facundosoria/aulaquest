import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryChoiceEditorComponent } from './theory-choice-editor.component';

describe('TheoryChoiceEditorComponent', () => {
  let fixture: ComponentFixture<TheoryChoiceEditorComponent>;
  let component: TheoryChoiceEditorComponent;

  const setInputs = (values: Record<string, unknown>): void => {
    for (const [name, value] of Object.entries(values)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(TheoryChoiceEditorComponent);
    component = fixture.componentInstance;
    setInputs({
      options: ['Java', 'Python', 'TypeScript'],
      optionIds: ['o1', 'o2', 'o3'],
      mode: 'SINGLE',
      kind: 'SINGLE',
      modeOptions: [
        { value: 'SINGLE', label: 'One answer' },
        { value: 'MULTIPLE', label: 'Several answers' },
        { value: 'WEIGHTED', label: 'Weights' },
      ],
      modeHelp: 'Choose the scoring rule',
      partial: false,
      usesWeights: false,
      multipleAnswers: false,
      positiveWeightsSum: 100,
      negativeWeightsSum: 0,
      invalidWeightRange: false,
      weightsValid: true,
      weights: [100, 0, 0],
      correctIndexes: [0],
      correctIndex: 0,
      errors: {},
    });
  });

  it('is a group labelled by its heading', () => {
    const root = fixture.nativeElement as HTMLElement;
    const group = root.querySelector('section[role="group"]');
    const heading = root.querySelector('h3.section-legend');

    expect(group).not.toBeNull();
    expect(group?.hasAttribute('aria-label')).toBe(false);
    expect(heading?.id).toBeTruthy();
    expect(group?.getAttribute('aria-labelledby')).toBe(heading?.id);
  });

  it('puts the heading and the scoring control on the same row', () => {
    const head = (fixture.nativeElement as HTMLElement).querySelector('.answers-head');

    expect(head?.textContent).toContain('Respuestas');
    expect(head?.querySelector('generic-segmented')).not.toBeNull();
  });

  it.each([
    ['SINGLE', 'El alumno elige una opción. Si acierta, suma el puntaje de la pregunta.'],
    [
      'PARTIAL_WRONG_CANCELS',
      'Cada correcta que marque suma su parte. Una incorrecta anula la pregunta.',
    ],
    [
      'ALL_OR_NOTHING',
      'Suma solo si marca exactamente todas las correctas. Una incorrecta anula la pregunta.',
    ],
    [
      'WEIGHTED',
      'Cada opción vale un porcentaje. Las correctas tienen que sumar 100 %; las incorrectas pueden descontar.',
    ],
  ])('shows the rule of %s without opening any help', (mode, rule) => {
    setInputs({ mode, usesWeights: mode === 'WEIGHTED' });

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.rule-row')?.textContent,
    ).toContain(rule);
  });

  it('offers no penalty checkbox: only the partial toggle, and only with several answers', () => {
    const checks = (): number =>
      (fixture.nativeElement as HTMLElement).querySelectorAll('.rule-row generic-checkbox').length;

    expect(checks()).toBe(0);

    setInputs({ kind: 'MULTIPLE', mode: 'ALL_OR_NOTHING', multipleAnswers: true });
    expect(checks()).toBe(1);
    expect((fixture.nativeElement as HTMLElement).querySelector('.penalty-note')).toBeNull();
  });

  it('adds options with a compact quiet button, not a dashed block', () => {
    const add = (fixture.nativeElement as HTMLElement).querySelector('button.add-row');

    expect(add?.classList.contains('tpi-btn-quiet')).toBe(true);
    expect(add?.classList.contains('tpi-btn-sm')).toBe(true);
  });

  it.each(['SINGLE', 'MULTIPLE', 'WEIGHTED'])(
    'emits the supported scoring kind %s from the select',
    kind => {
      const changed = vi.fn();
      component.kindChanged.subscribe(changed);
      fixture.debugElement
        .query(By.css('generic-segmented'))
        .triggerEventHandler('valueChange', kind);
      expect(changed).toHaveBeenCalledExactlyOnceWith(kind);
      expect(component.kind()).toBe('SINGLE');
    },
  );

  it.each(['', 'ALL_OR_NOTHING', 'unexpected'])('ignores an unsupported scoring kind %s', kind => {
    const changed = vi.fn();
    component.kindChanged.subscribe(changed);
    fixture.debugElement
      .query(By.css('generic-segmented'))
      .triggerEventHandler('valueChange', kind);
    expect(changed).not.toHaveBeenCalled();
  });

  it('marks only the selected single-choice option as correct', () => {
    setInputs({ correctIndex: 2 });
    const rows = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.option-row',
    );
    expect([...rows].map(row => row.classList.contains('is-correct'))).toEqual([
      false,
      false,
      true,
    ]);
    expect(component.isCorrect(0)).toBe(false);
    expect(component.isCorrect(2)).toBe(true);
  });

  it('marks each correct option in the multiple-answer mode', () => {
    setInputs({
      mode: 'ALL_OR_NOTHING',
      kind: 'MULTIPLE',
      multipleAnswers: true,
      correctIndexes: [0, 2],
    });
    const rows = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.option-row',
    );
    expect([...rows].map(row => row.classList.contains('is-correct'))).toEqual([true, false, true]);
    expect((fixture.nativeElement as HTMLElement).querySelector('.partial-toggle')).not.toBeNull();
  });

  it('distinguishes correct weighted options from penalties and zero weights', () => {
    setInputs({ mode: 'WEIGHTED', kind: 'WEIGHTED', usesWeights: true, weights: [100, -25, 0] });
    const rows = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.option-row',
    );
    expect(rows[0].classList.contains('is-correct')).toBe(true);
    expect(rows[1].classList.contains('is-penalty')).toBe(true);
    expect(component.isCorrect(1)).toBe(false);
    expect(component.isCorrect(2)).toBe(false);
    expect(component.isCorrect(9)).toBe(false);
    expect(component.weight(9)).toBe('0');
  });

  it('emits the clicked option index without changing the input-owned selection', () => {
    const changed = vi.fn();
    component.correctToggled.subscribe(changed);
    fixture.debugElement.queryAll(By.css('.correct-mark'))[1].triggerEventHandler('click');
    expect(changed).toHaveBeenCalledExactlyOnceWith(1);
    expect(component.correctIndex()).toBe(0);
  });

  it('forwards an edited option with its row index', () => {
    const changed = vi.fn();
    component.optionChanged.subscribe(changed);
    fixture.debugElement
      .queryAll(By.css('.option-input-wrapper generic-input'))[2]
      .triggerEventHandler('valueChange', 'Kotlin');
    expect(changed).toHaveBeenCalledExactlyOnceWith({ index: 2, value: 'Kotlin' });
    expect(component.options()).toEqual(['Java', 'Python', 'TypeScript']);
  });

  it('converts a chosen weight into a numeric output for the parent', () => {
    setInputs({ mode: 'WEIGHTED', kind: 'WEIGHTED', usesWeights: true });
    const changed = vi.fn();
    component.weightChanged.subscribe(changed);
    fixture.debugElement
      .queryAll(By.css('.weight-input-wrapper generic-select'))[1]
      .triggerEventHandler('valueChange', '-12.5');
    expect(changed).toHaveBeenCalledExactlyOnceWith({ index: 1, value: -12.5 });
    expect(component.weights()).toEqual([100, 0, 0]);
  });

  it('offers the weights of the options as a select, with the even shares and penalties', () => {
    setInputs({
      mode: 'WEIGHTED',
      kind: 'WEIGHTED',
      usesWeights: true,
      options: ['A', 'B', 'C'],
      optionIds: ['o1', 'o2', 'o3'],
      weights: [33.33, 33.33, 33.34],
    });
    const selects = fixture.debugElement.queryAll(By.css('.weight-input-wrapper generic-select'));
    expect(selects).toHaveLength(3);
    const options = component.weightOptions(0);
    expect(options).toEqual(
      expect.arrayContaining([expect.objectContaining({ value: '33.33', label: '33,33 %' })]),
    );
    expect(options).toEqual(
      expect.arrayContaining([expect.objectContaining({ value: '-25', label: '-25 %' })]),
    );
    expect(options.find(option => option.value === '0')?.label).toBe('Ninguno');
    expect(component.weight(2)).toBe('33.34');
    expect(component.weightOptions(2)).toEqual(
      expect.arrayContaining([expect.objectContaining({ value: '33.34', label: '33,34 %' })]),
    );
  });

  it('HU122: keeps every row the same width, with or without its remove action', () => {
    setInputs({ options: ['A', 'B'], optionIds: ['o1', 'o2'] });
    expect(fixture.debugElement.queryAll(By.css('.option-row .remove-slot'))).toHaveLength(2);
    expect(fixture.debugElement.queryAll(By.css('.option-row .remove-option'))).toHaveLength(0);

    setInputs({ options: ['A', 'B', 'C'], optionIds: ['o1', 'o2', 'o3'] });
    expect(fixture.debugElement.queryAll(By.css('.option-row .remove-slot'))).toHaveLength(0);
    expect(fixture.debugElement.queryAll(By.css('.option-row .remove-option'))).toHaveLength(3);
  });

  it('forwards splitting weights from the weighted summary', () => {
    setInputs({ mode: 'WEIGHTED', kind: 'WEIGHTED', usesWeights: true });
    const split = vi.fn();
    component.splitWeights.subscribe(split);
    fixture.debugElement
      .query(By.css('.grading-rules generic-button'))
      .triggerEventHandler('click');
    expect(split).toHaveBeenCalledOnce();
  });

  it('forwards the partial scoring choice', () => {
    setInputs({ kind: 'MULTIPLE', mode: 'ALL_OR_NOTHING', multipleAnswers: true });
    const partial = vi.fn();
    component.partialChanged.subscribe(partial);
    fixture.debugElement
      .query(By.css('generic-checkbox'))
      .triggerEventHandler('checkedChange', true);
    expect(partial).toHaveBeenCalledExactlyOnceWith(true);
    expect(component.partial()).toBe(false);
  });

  it('emits add and remove requests with the requested option index', () => {
    const added = vi.fn();
    const removed = vi.fn();
    component.optionAdded.subscribe(added);
    component.optionRemoved.subscribe(removed);
    fixture.debugElement.query(By.css('button.add-row')).triggerEventHandler('click');
    fixture.debugElement
      .queryAll(By.css('.option-row .remove-option'))[1]
      .triggerEventHandler('click');
    expect(added).toHaveBeenCalledOnce();
    expect(removed).toHaveBeenCalledExactlyOnceWith(1);
  });

  it('does not offer removal while the question has only two options', () => {
    setInputs({ options: ['Java', 'Python'], optionIds: ['o1', 'o2'] });
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.option-row .remove-option'),
    ).toHaveLength(0);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.correct-mark')).toHaveLength(
      2,
    );
  });

  it('shows backend payload and correction errors beside the editor', () => {
    setInputs({
      errors: {
        'payload.options': 'Options must differ',
        'criterion.correct_index': 'Choose an answer',
      },
    });
    const messages = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.field-error-banner'),
    ] as HTMLElement[];
    expect(messages.map(message => message.textContent?.trim())).toEqual([
      'Options must differ',
      'Choose an answer',
    ]);
    expect(component.error('unknown')).toBe('');
  });
});
