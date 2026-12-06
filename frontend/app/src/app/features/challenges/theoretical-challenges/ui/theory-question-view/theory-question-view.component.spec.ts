import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, beforeEach } from 'vitest';

import { TheoryQuestionViewComponent } from './theory-question-view.component';

describe('TheoryQuestionViewComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  describe('open answer (HU13)', () => {
    const render = (payload: unknown): HTMLElement => {
      const fixture = TestBed.createComponent(TheoryQuestionViewComponent);
      fixture.componentRef.setInput('statement', 'Explain dependency inversion');
      fixture.componentRef.setInput('type', 'OPEN_ANSWER');
      fixture.componentRef.setInput('payload', payload);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    it('previews the instructions and a disabled free text field, as the student will see it', () => {
      const el = render({ instructions: 'Use an example of your own' });

      expect(el.querySelector('.open-answer-instructions')?.textContent).toContain(
        'Use an example of your own',
      );
      expect(el.querySelector('textarea')?.disabled).toBe(true);
      expect(el.textContent).toContain('Respuesta abierta');
    });

    it('still renders the field when the payload carries no instructions', () => {
      const el = render({});

      expect(el.querySelector('.open-answer-instructions')).toBeNull();
      expect(el.querySelector('textarea')).not.toBeNull();
    });
  });

  describe('cloze questions (HU40)', () => {
    const render = (payload: unknown): HTMLElement => {
      const fixture = TestBed.createComponent(TheoryQuestionViewComponent);
      fixture.componentRef.setInput('statement', 'Datos de Java');
      fixture.componentRef.setInput('type', 'CLOZE');
      fixture.componentRef.setInput('payload', payload);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    const CONTRACT_PAYLOAD = {
      text: 'Java corre sobre la ___ y lo creó ___. ¿Es compilado? ___. Año: ___',
      blanks: [
        { type: 'MULTIPLE_CHOICE', payload: { options: ['JVM', 'CLR', 'V8'] } },
        { type: 'SHORT_ANSWER', payload: {} },
        { type: 'TRUE_FALSE', payload: {} },
        { type: 'NUMERIC', payload: {} },
      ],
    };

    /** The kit host of a blank: selects name their own `<select>`, inputs still name the host. */
    const control = (el: HTMLElement, number: number): HTMLElement | null =>
      el
        .querySelector<HTMLElement>(`[aria-label="Espacio ${number}"]`)
        ?.closest<HTMLElement>('generic-select, generic-input') ?? null;

    it('names the select of a blank itself, not its kit host', () => {
      const el = render(CONTRACT_PAYLOAD);

      expect(el.querySelector('select[aria-label="Espacio 1"]')).not.toBeNull();
      expect(el.querySelector('generic-select[aria-label]')).toBeNull();
    });

    it('renders one disabled control per blank, with the text between them', () => {
      const el = render(CONTRACT_PAYLOAD);

      expect(el.querySelector('.cloze-text')?.textContent).toContain('Java corre sobre la');
      expect(el.querySelector('.cloze-text')?.textContent).toContain('¿Es compilado?');
      expect(control(el, 1)?.querySelectorAll('option').length).toBe(3);
      expect(control(el, 1)?.querySelector('select')?.disabled).toBe(true);
      expect(control(el, 2)?.querySelector('input')?.disabled).toBe(true);
      expect(control(el, 3)?.querySelector('select')?.disabled).toBe(true);
      expect(
        control(el, 4)?.querySelector<HTMLInputElement>('input[type="number"]')?.disabled,
      ).toBe(true);
      expect(control(el, 5)).toBeNull();
    });

    it('shows a blank of an unknown subtype as unavailable, without breaking the rest', () => {
      const el = render({
        text: 'Uno ___ dos ___',
        blanks: [
          { type: 'ORDERING', payload: {} },
          { type: 'SHORT_ANSWER', payload: {} },
        ],
      });

      expect(el.textContent).toContain('Hueco no editable aquí');
      expect(el.querySelectorAll('.cloze-unavailable')).toHaveLength(1);
      expect(el.querySelector('.cloze-unavailable')?.getAttribute('title')).toBe(
        'Este hueco no se puede responder desde esta pantalla.',
      );
      expect(control(el, 1)).toBeNull();
      expect(control(el, 2)?.querySelector('input')).not.toBeNull();
    });

    it('shows the blank as unavailable when the payload has no type at all (old items)', () => {
      const el = render({ text: 'Uno ___', blanks: [{ payload: {} }] });

      expect(el.textContent).toContain('Hueco no editable aquí');
      expect(el.querySelector('.cloze-unavailable')?.getAttribute('title')).toBe(
        'Este hueco no se puede responder desde esta pantalla.',
      );
    });
  });

  describe('calculated questions (HU38)', () => {
    const render = (type: string, payload: unknown): HTMLElement => {
      const fixture = TestBed.createComponent(TheoryQuestionViewComponent);
      fixture.componentRef.setInput('statement', 'Un rectángulo de base {b}');
      fixture.componentRef.setInput('type', type);
      fixture.componentRef.setInput('payload', payload);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    it('shows the values drawn for the attempt as name = value chips', () => {
      const el = render('CALCULATED', { values: { b: 7, h: 2.5 } });

      expect(el.textContent).toContain('b = 7');
      expect(el.textContent).toContain('h = 2,5');
      expect(el.querySelector('input[type="number"]')).not.toBeNull();
    });

    it('lists the range of each variable in the bank, where no value is drawn yet', () => {
      const el = render('CALCULATED_SIMPLE', {
        variables: [{ name: 'x', min: 1, max: 10, type: 'DECIMAL' }],
      });

      expect(el.textContent).toContain('x entre 1 y 10');
    });

    it('shows the options of a calculated multiple choice with two decimals, disabled', () => {
      const el = render('CALCULATED_MULTIPLE_CHOICE', { values: { b: 7 }, options: [9, 12.5] });

      expect(el.textContent).toContain('12,50');
      expect(el.querySelector('generic-multiple-choice')).not.toBeNull();
    });

    it('says the options are drawn per attempt when the payload does not carry them', () => {
      const el = render('CALCULATED_MULTIPLE_CHOICE', { variables: [] });

      expect(el.querySelector('generic-multiple-choice')).toBeNull();
      expect(el.textContent).toContain('Las opciones se calculan para cada intento');
    });
  });

  describe('code the student reads to answer', () => {
    it('shows the code of the statement as a code block, never as a raw fence', () => {
      const fixture = TestBed.createComponent(TheoryQuestionViewComponent);
      fixture.componentRef.setInput('statement', '¿Qué imprime?\n\n```java\nprint(6);\n```');
      fixture.componentRef.setInput('type', 'MULTIPLE_CHOICE');
      fixture.componentRef.setInput('payload', { options: ['6', '3'] });
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('.question-header generic-code-block')).not.toBeNull();
      expect(el.textContent).not.toContain('```');
      expect(el.querySelector('generic-multiple-choice .question')?.textContent?.trim()).toBe(
        '¿Qué imprime?',
      );
    });
  });

  describe('statement shown once', () => {
    const render = (type: string, payload: unknown): HTMLElement => {
      const fixture = TestBed.createComponent(TheoryQuestionViewComponent);
      fixture.componentRef.setInput('statement', '¿Cómo se dice hola en otros idiomas?');
      fixture.componentRef.setInput('type', type);
      fixture.componentRef.setInput('payload', payload);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    for (const [type, payload] of [
      ['MULTIPLE_CHOICE', { options: ['hello', 'chau'] }],
      ['CALCULATED_MULTIPLE_CHOICE', { values: { b: 7 }, options: [9, 12.5] }],
    ] as const) {
      it(`keeps the repeated statement of a ${type} only for screen readers`, () => {
        const el = render(type, payload);
        const choice = el.querySelector('generic-multiple-choice');

        // The header shows the statement; inside the choice it only names the radio group.
        expect(el.querySelector('.question-statement')?.textContent).toContain('hola');
        expect(choice?.classList.contains('named-choice')).toBe(true);
        expect(choice?.querySelector('.question')?.textContent).toContain('hola');
      });
    }

    it('names the true or false radio group with the statement', () => {
      const el = render('TRUE_FALSE', {});
      const group = el.querySelector('generic-radio-group');

      expect(group?.classList.contains('named-choice')).toBe(true);
      expect(group?.querySelector('legend')?.textContent).toContain('hola');
    });

    it('names each select of a missing word question by its gap', () => {
      const el = render('MISSING_WORD', {
        text: 'Hola ___ y ___',
        gaps: [{ options: ['a', 'b'] }, { options: ['c', 'd'] }],
      });

      expect(el.querySelector('select[aria-label="Espacio 1"]')).not.toBeNull();
    });
  });
});
