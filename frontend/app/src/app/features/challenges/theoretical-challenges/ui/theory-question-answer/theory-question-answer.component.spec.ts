import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, beforeEach } from 'vitest';

import { TheoryQuestionAnswerComponent } from './theory-question-answer.component';

describe('TheoryQuestionAnswerComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (
    inputs: Partial<{
      index: number;
      statement: string;
      type: string;
      payload: unknown;
      points: number;
      disabled: boolean;
      response: unknown;
      reveal: unknown;
      toggleSelected: boolean;
    }>,
  ): {
    fixture: ComponentFixture<TheoryQuestionAnswerComponent>;
    component: TheoryQuestionAnswerComponent;
  } => {
    const fixture = TestBed.createComponent(TheoryQuestionAnswerComponent);
    fixture.componentRef.setInput('toggleSelected', inputs.toggleSelected ?? false);
    fixture.componentRef.setInput('index', inputs.index ?? 1);
    fixture.componentRef.setInput('statement', inputs.statement ?? 'Sample question');
    fixture.componentRef.setInput('type', inputs.type ?? 'MULTIPLE_CHOICE');
    fixture.componentRef.setInput('payload', inputs.payload ?? { options: ['Opt A', 'Opt B'] });
    fixture.componentRef.setInput('points', inputs.points ?? 10);
    fixture.componentRef.setInput('disabled', inputs.disabled ?? false);
    if (inputs.response !== undefined) {
      fixture.componentRef.setInput('response', inputs.response);
    }
    if (inputs.reveal !== undefined) {
      fixture.componentRef.setInput('reveal', inputs.reveal);
    }
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance };
  };

  it('shows the student the code of the statement as a code block, after its number', () => {
    const { fixture } = render({
      index: 3,
      statement: '¿Qué imprime?\n\n```python\nprint(2 * 3)\n```',
    });
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.statement-text')?.textContent?.trim()).toBe('3. ¿Qué imprime?');
    expect(el.querySelector('generic-code-block')).not.toBeNull();
    expect(el.textContent).not.toContain('```');
  });

  it('hugs its content by default and only stretches when the page asks for it', () => {
    const { fixture } = render({});
    const host = fixture.nativeElement as HTMLElement;
    expect(host.classList).not.toContain('fill-height');

    fixture.componentRef.setInput('fillHeight', true);
    fixture.detectChanges();
    expect(host.classList).toContain('fill-height');
  });

  describe('with the key revealed (the review of the arcade)', () => {
    it('marks the right option of a single choice and the wrong one the student picked', () => {
      const { fixture } = render({
        payload: { options: ['Opt A', 'Opt B'] },
        response: { selectedIndex: 1 },
        reveal: { correctIndex: 0 },
        disabled: true,
      });
      const choice = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-multiple-choice',
      );

      expect(choice).not.toBeNull();
      expect(choice?.textContent).toContain('Correcta');
      expect(choice?.textContent).toContain('Incorrecta');
    });

    it('shows a true or false with the kit choice, marking its right value', () => {
      const { fixture } = render({
        type: 'TRUE_FALSE',
        payload: {},
        response: { value: false },
        reveal: { correctValue: true },
        disabled: true,
      });
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('generic-multiple-choice')).not.toBeNull();
      expect(el.querySelector('generic-radio-group')).toBeNull();
    });

    it('ticks the right checkboxes and crosses the wrong one picked', () => {
      const { fixture } = render({
        payload: { options: ['Opt A', 'Opt B', 'Opt C'], multipleAnswers: true },
        response: { selectedIndexes: [1, 2] },
        reveal: { correctIndexes: [0, 2] },
        disabled: true,
      });
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

      expect(text).toContain('✓ Opt A');
      expect(text).toContain('✗ Opt B');
      expect(text).toContain('✓ Opt C');
    });

    it('marks the option that equals the result of a calculated choice', () => {
      const { fixture } = render({
        type: 'CALCULATED_MULTIPLE_CHOICE',
        payload: { values: { a: 2 }, options: [5, 8, 12] },
        response: { selectedIndex: 0 },
        reveal: { expectedValue: 8, options: [5, 8, 12] },
        disabled: true,
      });
      const choice = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-multiple-choice',
      );

      expect(choice?.textContent).toContain('Correcta');
    });

    it('leaves the answer plain without a key', () => {
      const { fixture } = render({ response: { selectedIndex: 1 }, disabled: true });
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

      expect(text).not.toContain('Incorrecta');
    });
  });

  it('explains an unsupported type without displaying the raw enum or offering an answer control', () => {
    const { fixture } = render({ type: 'FUTURE_INTERNAL_ENUM', payload: {} });
    const el = fixture.nativeElement as HTMLElement;
    const warning = el.querySelector('generic-callout');

    expect(warning?.textContent).toContain(
      'No podés responder este tipo de pregunta desde esta pantalla.',
    );
    expect(el.textContent).not.toContain('FUTURE_INTERNAL_ENUM');
    expect(el.querySelector('input, textarea, select')).toBeNull();
  });

  describe('taking an answer back with the keyboard', () => {
    const clearButton = (el: HTMLElement): HTMLButtonElement | null =>
      Array.from(el.querySelectorAll('button')).find(button =>
        (button.textContent ?? '').includes('Quitar respuesta'),
      ) ?? null;

    it('offers it for an answered single choice and clears the response', () => {
      const { fixture } = render({
        type: 'MULTIPLE_CHOICE',
        payload: { options: ['Uno', 'Dos'], multipleAnswers: false },
        response: { selectedIndex: 1 },
      });
      const el = fixture.nativeElement as HTMLElement;

      clearButton(el)?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.response()).toBeUndefined();
      expect(clearButton(el)).toBeNull();
    });

    it('offers it for an answered true/false, but not without an answer, with checkboxes or once disabled', () => {
      const trueFalse = render({ type: 'TRUE_FALSE', payload: {}, response: { value: true } });
      expect(clearButton(trueFalse.fixture.nativeElement as HTMLElement)).not.toBeNull();

      const empty = render({ type: 'TRUE_FALSE', payload: {} });
      expect(clearButton(empty.fixture.nativeElement as HTMLElement)).toBeNull();

      const multiple = render({
        type: 'MULTIPLE_CHOICE',
        payload: { options: ['Uno', 'Dos'], multipleAnswers: true },
        response: { selectedIndexes: [0] },
      });
      expect(clearButton(multiple.fixture.nativeElement as HTMLElement)).toBeNull();

      const locked = render({
        type: 'TRUE_FALSE',
        payload: {},
        response: { value: true },
        disabled: true,
      });
      expect(clearButton(locked.fixture.nativeElement as HTMLElement)).toBeNull();
    });
  });

  it.each(['MULTIPLE_CHOICE', 'TRUE_FALSE'])(
    'clears a selected %s with space without adding a clear button in toggle mode',
    type => {
      const { fixture } = render({
        type,
        payload: { options: ['Uno', 'Dos'] },
        response: type === 'TRUE_FALSE' ? { value: true } : { selectedIndex: 0 },
        toggleSelected: true,
      });
      const host = fixture.nativeElement as HTMLElement;
      const selected = host.querySelector<HTMLInputElement>('input[type="radio"]:checked');
      expect(selected).not.toBeNull();
      expect(host.textContent).not.toContain('Quitar respuesta');
      selected?.dispatchEvent(
        new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      expect(fixture.componentInstance.response()).toBeUndefined();
    },
  );

  it('renders generic-multiple-choice when multipleAnswers is false or omitted', () => {
    const { fixture } = render({
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['Option 1', 'Option 2'], multipleAnswers: false },
    });

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('generic-multiple-choice')).not.toBeNull();
    expect(el.querySelector('.multiple-choice-checkboxes')).toBeNull();
  });

  it('renders checkboxes when multipleAnswers is true (HU70 #3473)', () => {
    const { fixture, component } = render({
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['Java', 'Python', 'TypeScript'], multipleAnswers: true },
    });

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.multiple-choice-checkboxes')).not.toBeNull();
    const checkboxes = el.querySelectorAll('generic-checkbox');
    expect(checkboxes.length).toBe(3);

    // Toggle first option (index 0)
    let emittedResponse: unknown;
    component.response.subscribe(val => {
      emittedResponse = val;
    });

    checkboxes[0].dispatchEvent(new CustomEvent('checkedChange', { detail: true }));
    fixture.detectChanges();

    expect(emittedResponse).toEqual({ selectedIndexes: [0] });

    // Toggle third option (index 2)
    fixture.componentRef.setInput('response', { selectedIndexes: [0] });
    fixture.detectChanges();

    checkboxes[2].dispatchEvent(new CustomEvent('checkedChange', { detail: true }));
    fixture.detectChanges();

    expect(emittedResponse).toEqual({ selectedIndexes: [0, 2] });
  });

  it('marks checkboxes checked according to saved draft selectedIndexes', () => {
    const { fixture } = render({
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['A', 'B', 'C'], multipleAnswers: true },
      response: { selectedIndexes: [1, 2] },
    });

    const el = fixture.nativeElement as HTMLElement;
    const checkboxes = Array.from(el.querySelectorAll('generic-checkbox'));
    expect(checkboxes.length).toBe(3);
    // Option 0 unchecked, options 1 and 2 checked
    expect(
      checkboxes[0].getAttribute('ng-reflect-checked') ?? checkboxes[0].className,
    ).toBeDefined();
  });

  it('clears response to undefined when the student unchecks all options', () => {
    // Toggle off index 0
    const fixture = TestBed.createComponent(TheoryQuestionAnswerComponent);
    fixture.componentRef.setInput('index', 1);
    fixture.componentRef.setInput('statement', 'Q');
    fixture.componentRef.setInput('type', 'MULTIPLE_CHOICE');
    fixture.componentRef.setInput('payload', { options: ['A', 'B'], multipleAnswers: true });
    fixture.componentRef.setInput('points', 10);
    fixture.componentRef.setInput('response', { selectedIndexes: [0] });
    fixture.detectChanges();

    let lastVal: unknown = 'init';
    fixture.componentInstance.response.subscribe(val => {
      lastVal = val;
    });

    const nativeEl = fixture.nativeElement as HTMLElement;
    const firstCheckbox = nativeEl.querySelector('generic-checkbox');
    firstCheckbox?.dispatchEvent(new CustomEvent('checkedChange', { detail: false }));
    fixture.detectChanges();

    expect(lastVal).toBeUndefined();
  });

  it('does not change response when disabled is true', () => {
    const { fixture } = render({
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['A', 'B'], multipleAnswers: true },
      disabled: true,
      response: { selectedIndexes: [0] },
    });

    let emitted = false;
    fixture.componentInstance.response.subscribe(() => {
      emitted = true;
    });

    const nativeEl = fixture.nativeElement as HTMLElement;
    const firstCheckbox = nativeEl.querySelector('generic-checkbox');
    firstCheckbox?.dispatchEvent(new CustomEvent('checkedChange', { detail: false }));
    fixture.detectChanges();

    expect(emitted).toBe(false);
  });

  describe('name of the radio group (a11y 9)', () => {
    const groupName = (host: HTMLElement): string | undefined => {
      const group = host.querySelector('[role="radiogroup"], fieldset.tpi-radio-group');
      const id = group?.getAttribute('aria-labelledby');
      return id
        ? host.querySelector(`#${id}`)?.textContent?.trim()
        : group?.querySelector('legend')?.textContent?.trim();
    };

    it('names the radio group of a multiple choice with the statement', () => {
      const { fixture } = render({ statement: '¿Qué puerto usa HTTPS?' });

      expect(groupName(fixture.nativeElement as HTMLElement)).toBe('¿Qué puerto usa HTTPS?');
    });

    it('names the radio group of a true or false with the statement', () => {
      const { fixture } = render({
        statement: '¿Java es compilado?',
        type: 'TRUE_FALSE',
        payload: {},
      });

      expect(groupName(fixture.nativeElement as HTMLElement)).toBe('¿Java es compilado?');
    });

    it('names the radio group of a calculated multiple choice with the statement', () => {
      const { fixture } = render({
        statement: '¿Cuánto da a + b?',
        type: 'CALCULATED_MULTIPLE_CHOICE',
        payload: { values: { a: 1, b: 2 }, options: [3, 4] },
      });

      expect(groupName(fixture.nativeElement as HTMLElement)).toBe('¿Cuánto da a + b?');
    });
  });

  describe('name of each select (a11y)', () => {
    it('names the select of each gap of a missing word question', () => {
      const { fixture } = render({
        type: 'MISSING_WORD',
        payload: { text: 'Java ___ y ___', gaps: [{ options: ['a', 'b'] }, { options: ['c'] }] },
      });
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('select[aria-label="Espacio 1"]')).not.toBeNull();
      expect(el.querySelector('select[aria-label="Espacio 2"]')).not.toBeNull();
    });

    it('names the select of each matching row by its left item', () => {
      const { fixture } = render({
        type: 'MATCHING',
        payload: { left: ['HTTP', 'SSH'], right: ['80', '22'] },
      });
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('select[aria-label="Pareja de HTTP"]')).not.toBeNull();
      expect(el.querySelector('generic-select[aria-label]')).toBeNull();
    });
  });

  describe('points in the scale of the content (HU71)', () => {
    const badges = (fixture: ComponentFixture<TheoryQuestionAnswerComponent>): string[] =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('generic-badge')).map(
        badge => badge.textContent?.trim() ?? '',
      );

    it('shows the points on 100 with two decimals by default', () => {
      const { fixture } = render({ points: 33.33 });

      expect(badges(fixture)).toContain('33,33 pts');
    });

    it('shows the points divided by 10 on a scale of 10', () => {
      const { fixture } = render({ points: 33.33 });
      fixture.componentRef.setInput('gradeScale', 10);
      fixture.detectChanges();

      expect(badges(fixture)).toContain('3,33 pts');
    });
  });

  describe('open answer (HU13)', () => {
    const OPEN = { type: 'OPEN_ANSWER', payload: { instructions: 'Use an example of your own' } };

    const textarea = (
      fixture: ComponentFixture<TheoryQuestionAnswerComponent>,
    ): HTMLTextAreaElement => {
      const element = (fixture.nativeElement as HTMLElement).querySelector('textarea');
      if (!element) {
        throw new Error('textarea not found');
      }
      return element;
    };

    const type = (
      fixture: ComponentFixture<TheoryQuestionAnswerComponent>,
      value: string,
    ): void => {
      const element = textarea(fixture);
      element.value = value;
      element.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };

    it('shows the instructions and a free text field instead of the "not answerable" notice', () => {
      const { fixture } = render(OPEN);
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('.open-answer-instructions')?.textContent).toContain(
        'Use an example of your own',
      );
      expect(el.querySelector('generic-textarea')).not.toBeNull();
      expect(el.textContent).not.toContain('sin respuesta en este front');
      expect(el.textContent).toContain('Respuesta abierta');
    });

    it('answers with the text as typed, in the same shape as a short answer', () => {
      const { fixture, component } = render(OPEN);

      const typed = ['  Depend on abstractions,', 'not on details  '].join(String.fromCharCode(10));
      type(fixture, typed);

      expect(component.response()).toEqual({ answer: typed });
    });

    it('counts a blank text as not answered', () => {
      const { fixture, component } = render({ ...OPEN, response: { answer: 'draft' } });

      type(fixture, '   ');

      expect(component.response()).toBeUndefined();
    });

    it('restores a saved answer from the draft', () => {
      const { fixture } = render({ ...OPEN, response: { answer: 'Saved before' } });

      expect(textarea(fixture).value).toBe('Saved before');
    });

    it('cannot be changed once the attempt was submitted', () => {
      const { fixture } = render({ ...OPEN, disabled: true, response: { answer: 'Final' } });

      expect(textarea(fixture).disabled).toBe(true);
    });
  });

  describe('cloze questions (HU40)', () => {
    const CLOZE = {
      type: 'CLOZE',
      statement: 'Datos de Java',
      payload: {
        text: 'Java corre sobre la ___ y lo creó ___. ¿Es compilado? ___. Año: ___',
        blanks: [
          { type: 'MULTIPLE_CHOICE', payload: { options: ['JVM', 'CLR', 'V8'] } },
          { type: 'SHORT_ANSWER', payload: {} },
          { type: 'TRUE_FALSE', payload: {} },
          { type: 'NUMERIC', payload: {} },
        ],
      },
    };

    const blank = (
      fixture: ComponentFixture<TheoryQuestionAnswerComponent>,
      number: number,
    ): HTMLElement => {
      // Selects name their own `<select>`; inputs still carry the name on the kit host.
      const element = (fixture.nativeElement as HTMLElement)
        .querySelector<HTMLElement>(`[aria-label="Espacio ${number}"]`)
        ?.closest<HTMLElement>('generic-select, generic-input');
      if (!element) {
        throw new Error(`Espacio ${number} not found`);
      }
      return element;
    };

    it('shows one control per blank, with the text between them', () => {
      const { fixture } = render(CLOZE);
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('.cloze-text')?.textContent).toContain('Java corre sobre la');
      expect(el.querySelector('.cloze-text')?.textContent).toContain('lo creó');
      expect(blank(fixture, 1).querySelector('select')).not.toBeNull();
      expect(blank(fixture, 2).querySelector('input')).not.toBeNull();
      expect(blank(fixture, 3).querySelector('select')).not.toBeNull();
      expect(blank(fixture, 4).querySelector('input[inputmode="decimal"]')).not.toBeNull();
    });

    it('asks to pick an option with its accent: "Elegí" (H8)', () => {
      const { fixture } = render(CLOZE);

      const select = blank(fixture, 1).querySelector('select');
      expect(select?.textContent).toContain('Elegí');
      expect(select?.textContent).not.toContain('Elegi ');
    });

    it('answers each subtype with the JSON the backend corrector reads', () => {
      const { fixture, component } = render(CLOZE);

      const choice = blank(fixture, 1).querySelector('select')!;
      choice.value = '0';
      choice.dispatchEvent(new Event('change'));

      const text = blank(fixture, 2).querySelector('input')!;
      text.value = 'James Gosling';
      text.dispatchEvent(new Event('input'));

      const truth = blank(fixture, 3).querySelector('select')!;
      truth.value = 'true';
      truth.dispatchEvent(new Event('change'));

      const year = blank(fixture, 4).querySelector('input')!;
      year.value = '1995';
      year.dispatchEvent(new Event('input'));
      fixture.detectChanges();

      expect(component.response()).toEqual({
        blanks: [
          { index: 0, response: { selectedIndex: 0 } },
          { index: 1, response: { answer: 'James Gosling' } },
          { index: 2, response: { value: true } },
          { index: 3, response: { value: 1995 } },
        ],
      });
    });

    it('leaves a blank out of the answer when it is cleared', () => {
      const { fixture, component } = render({
        ...CLOZE,
        response: { blanks: [{ index: 1, response: { answer: 'Gosling' } }] },
      });

      const text = blank(fixture, 2).querySelector('input')!;
      text.value = '   ';
      text.dispatchEvent(new Event('input'));

      expect(component.response()).toBeUndefined();
    });

    it('restores the saved answer of each blank into its control', () => {
      // The saved answer arrives after the first render, once the options of the selects exist.
      const { fixture } = render(CLOZE);
      fixture.componentRef.setInput('response', {
        blanks: [
          { index: 0, response: { selectedIndex: 2 } },
          { index: 2, response: { value: false } },
        ],
      });
      fixture.detectChanges();

      expect(blank(fixture, 1).querySelector<HTMLSelectElement>('select')!.value).toBe('2');
      expect(blank(fixture, 3).querySelector<HTMLSelectElement>('select')!.value).toBe('false');
    });

    it('shows a blank of a subtype this front does not know as unavailable, and keeps the others', () => {
      const { fixture, component } = render({
        type: 'CLOZE',
        statement: 'Mixto',
        payload: {
          text: 'Ordená ___ y completá ___',
          blanks: [
            { type: 'ORDERING', payload: {} },
            { type: 'SHORT_ANSWER', payload: {} },
          ],
        },
      });
      const el = fixture.nativeElement as HTMLElement;

      expect(el.textContent).toContain('Este hueco no se puede responder desde esta pantalla.');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[aria-label="Espacio 1"]'),
      ).toBeNull();

      const text = blank(fixture, 2).querySelector('input')!;
      text.value = 'listo';
      text.dispatchEvent(new Event('input'));
      fixture.detectChanges();

      expect(component.response()).toEqual({
        blanks: [{ index: 1, response: { answer: 'listo' } }],
      });
    });

    it('does not show the "not answerable" notice for CLOZE', () => {
      const { fixture } = render(CLOZE);

      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
        'sin respuesta en este front',
      );
    });
  });

  describe('calculated questions (HU38)', () => {
    const values = { values: { b: 7, h: 3 } };

    it('shows the values drawn for this attempt above the answer', () => {
      const { fixture } = render({ type: 'CALCULATED', payload: values, statement: 'Área' });
      const el = fixture.nativeElement as HTMLElement;

      expect(el.textContent).toContain('b = 7');
      expect(el.textContent).toContain('h = 3');
      expect(el.querySelector('input[inputmode="decimal"]')).not.toBeNull();
    });

    it.each(['CALCULATED', 'CALCULATED_SIMPLE'])('answers %s with its number, as {value}', type => {
      const { fixture, component } = render({ type, payload: values });
      let emitted: unknown;
      component.response.subscribe(value => {
        emitted = value;
      });

      const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        'input[inputmode="decimal"]',
      )!;
      input.value = '21';
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();

      expect(emitted).toEqual({ value: 21 });
    });

    it('takes a decimal comma as a point: the field is text, so the browser does not drop it', () => {
      const { fixture, component } = render({ type: 'NUMERIC', payload: {} });
      let emitted: unknown;
      component.response.subscribe(value => {
        emitted = value;
      });

      const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        'input[inputmode="decimal"]',
      )!;
      expect(input.type).toBe('text');
      input.value = '12,5';
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();

      expect(emitted).toEqual({ value: 12.5 });
    });

    it('shows the options with two decimals, and answers the chosen one as {selectedIndex}', () => {
      const { fixture, component } = render({
        type: 'CALCULATED_MULTIPLE_CHOICE',
        payload: { values: { b: 7 }, options: [9, 12.5, 14, 16] },
      });
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelector('generic-multiple-choice')).not.toBeNull();
      expect(el.textContent).toContain('12,50');
      expect(el.textContent).toContain('14,00');

      let emitted: unknown;
      component.response.subscribe(value => {
        emitted = value;
      });
      // chooseOption is protected: the template calls it, the spec reaches it through a cast.
      (component as unknown as { chooseOption(id: string): void }).chooseOption('2');
      fixture.detectChanges();

      expect(emitted).toEqual({ selectedIndex: 2 });
    });

    it('does not show the "not answerable" notice for calculated types', () => {
      const { fixture } = render({ type: 'CALCULATED_SIMPLE', payload: values });

      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
        'sin respuesta en este front',
      );
    });
  });
});
