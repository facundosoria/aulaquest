import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { BlankSettings } from '../../data-access/inline-workbench';

import { InlineBlankModalComponent } from './inline-blank-modal.component';

describe('InlineBlankModalComponent', () => {
  let fixture: ComponentFixture<InlineBlankModalComponent>;
  let saved: BlankSettings[];
  let removed: number;
  let closed: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InlineBlankModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(InlineBlankModalComponent);
    fixture.componentRef.setInput('number', 2);
    fixture.componentRef.setInput('line', 6);
    fixture.componentRef.setInput('correct', 'a + b');
    fixture.componentRef.setInput('alternatives', ['a - b']);
    fixture.componentRef.setInput('open', true);
    saved = [];
    removed = 0;
    closed = 0;
    fixture.componentInstance.saved.subscribe(settings => saved.push(settings));
    fixture.componentInstance.removed.subscribe(() => removed++);
    fixture.componentInstance.closed.subscribe(() => closed++);
    fixture.detectChanges();
  });

  const buttonWithText = (text: string): HTMLButtonElement => {
    const button = Array.from(elementOf(fixture).querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes(text),
    );
    if (!button) throw new Error(`No button with text ${text}`);
    return button;
  };

  /** The field where one alternative is typed: the second text field, after the correct answer. */
  const entry = (): HTMLInputElement => {
    const field = elementOf(fixture).querySelectorAll<HTMLInputElement>('generic-input input')[1];
    if (!field) throw new Error('No entry field');
    return field;
  };

  const typeEntry = (text: string): void => {
    entry().value = text;
    entry().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  const pressEnter = (): void => {
    entry().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
  };

  const entries = (): string[] =>
    Array.from(elementOf(fixture).querySelectorAll('.entry-text')).map(
      item => item.textContent?.trim() ?? '',
    );

  it('shows the blank, where it is and what it saved', () => {
    const text = textOf(fixture);

    expect(text).toContain('Configurar el hueco 2');
    expect(text).toContain('Solo lo ves vos · línea 6');
    expect(text).toContain('Opciones incorrectas');
    expect(elementOf(fixture).querySelector<HTMLInputElement>('input')?.value).toBe('a + b');
    expect(entries()).toEqual(['a - b']);
    expect(elementOf(fixture).querySelector('textarea')).toBeNull();
  });

  it('adds the wrong options one at a time, with Enter or with the button', () => {
    typeEntry('a * b');
    pressEnter();
    expect(entries()).toEqual(['a - b', 'a * b']);
    expect(entry().value).toBe('');

    typeEntry('  a / b ');
    buttonWithText('Agregar').click();
    fixture.detectChanges();
    expect(entries()).toEqual(['a - b', 'a * b', 'a / b']);

    buttonWithText('Guardar').click();
    expect(saved).toEqual([{ correct: 'a + b', alternatives: ['a - b', 'a * b', 'a / b'] }]);
  });

  it('refuses a repeated alternative or the correct answer, and ignores an empty one', () => {
    pressEnter();
    expect(entries()).toEqual(['a - b']);

    typeEntry('a - b');
    pressEnter();
    expect(entries()).toEqual(['a - b']);
    expect(textOf(fixture)).toContain('Ya está en la lista.');

    typeEntry('a + b');
    pressEnter();
    expect(entries()).toEqual(['a - b']);
    expect(textOf(fixture)).toContain('Es igual a la respuesta correcta.');
  });

  it('removes an alternative from the list', () => {
    const remove = elementOf(fixture).querySelector<HTMLButtonElement>(
      'button[aria-label="Quitar: a - b"]',
    );
    if (!remove) throw new Error('No remove button');
    remove.click();
    fixture.detectChanges();

    expect(entries()).toEqual([]);
  });

  it('saves what is typed and not added yet along with the list', () => {
    typeEntry('a * b');
    buttonWithText('Guardar').click();

    expect(saved).toEqual([{ correct: 'a + b', alternatives: ['a - b', 'a * b'] }]);
  });

  it('refuses an options blank without a wrong option and says it on the field', () => {
    fixture.componentInstance.removeAlternative('a - b');
    fixture.detectChanges();
    buttonWithText('Guardar').click();
    fixture.detectChanges();

    expect(saved).toEqual([]);
    expect(textOf(fixture)).toContain(
      'Agregá al menos una opción incorrecta distinta de la correcta.',
    );
  });

  it('refuses an empty correct answer and accepts a written blank without alternatives', () => {
    fixture.componentRef.setInput('mode', 'FREE_TEXT');
    fixture.detectChanges();
    const input = elementOf(fixture).querySelector<HTMLInputElement>('input');
    if (!input) throw new Error('No input');
    expect(textOf(fixture)).toContain('Otras respuestas aceptadas');

    input.value = '  ';
    input.dispatchEvent(new Event('input'));
    fixture.componentInstance.removeAlternative('a - b');
    fixture.detectChanges();
    buttonWithText('Guardar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Escribí la respuesta correcta.');

    input.value = 'a+b';
    input.dispatchEvent(new Event('input'));
    buttonWithText('Guardar').click();
    expect(saved).toEqual([{ correct: 'a+b', alternatives: [] }]);
  });

  it('says how the student answers, only to read, and where it is changed', () => {
    expect(textOf(fixture)).toContain('Cómo se responde este desafío');
    expect(textOf(fixture)).toContain('El alumno elige entre opciones');
    expect(textOf(fixture)).toContain('ve una lista con la respuesta correcta');
    expect(textOf(fixture)).toContain(
      'Vale igual para todos los huecos. Para cambiarlo, cerrá esta ventana y usá la pestaña «Respuesta».',
    );
    expect(elementOf(fixture).querySelector('.mode button, .mode input')).toBeNull();
  });

  it('keeps what was added while open when the page hands the saved values again', () => {
    typeEntry('a * b');
    pressEnter();
    typeEntry('sin agregar');

    // The page recomputes the blank (the code or the key changed) and hands a new list.
    fixture.componentRef.setInput('alternatives', ['a - b']);
    fixture.detectChanges();

    expect(entries()).toEqual(['a - b', 'a * b']);
    expect(entry().value).toBe('sin agregar');
  });

  it('shows the alternatives of an older challenge without repeats', () => {
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('mode', 'FREE_TEXT');
    fixture.componentRef.setInput('alternatives', ['a+b', ' a+b ', '', 'b+a']);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('El alumno escribe el código');
    expect(textOf(fixture)).toContain('Otras respuestas aceptadas');
    expect(entries()).toEqual(['a+b', 'b+a']);
  });

  it('marks the field invalid while it says why an alternative was refused', () => {
    expect(entry().getAttribute('aria-invalid')).toBeNull();

    typeEntry('a - b');
    pressEnter();
    expect(entry().getAttribute('aria-invalid')).toBe('true');

    typeEntry('a / b');
    expect(entry().getAttribute('aria-invalid')).toBeNull();
  });

  it('asks before removing the blank, in the same dialog', () => {
    buttonWithText('Eliminar hueco').click();
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('¿Eliminar el hueco 2?');
    expect(textOf(fixture)).toContain('El fragmento vuelve a ser parte del código');
    buttonWithText('Cancelar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Configurar el hueco 2');

    buttonWithText('Eliminar hueco').click();
    fixture.detectChanges();
    buttonWithText('Sí, eliminar').click();
    expect(removed).toBe(1);
    expect(saved).toEqual([]);
  });

  it('starts again from the saved values each time it opens', () => {
    typeEntry('otra');
    pressEnter();
    typeEntry('sin agregar');
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    expect(entries()).toEqual(['a - b']);
    expect(entry().value).toBe('');
  });
});
