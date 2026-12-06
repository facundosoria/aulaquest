import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ScoreEditRow } from '../../data-access/score-edits';
import { ScoreEditorComponent } from './score-editor.component';

const ROWS: ScoreEditRow[] = [
  {
    key: 'c1|CORRECTNESS',
    caseId: 'c1',
    caseLabel: 'Caso 1',
    dimension: 'CORRECTNESS',
    criterion: 'Corrección',
    evaluator: 62,
    original: 80,
  },
  {
    key: 'c1|READABILITY',
    caseId: 'c1',
    caseLabel: 'Caso 1',
    dimension: 'READABILITY',
    criterion: 'Legibilidad',
    evaluator: 71,
    original: 70,
  },
  {
    key: 'c2|CORRECTNESS',
    caseId: 'c2',
    caseLabel: 'Caso 2',
    dimension: 'CORRECTNESS',
    criterion: 'Corrección',
    evaluator: 58,
    original: 40,
  },
];

describe('ScoreEditorComponent', () => {
  let fixture: ComponentFixture<ScoreEditorComponent>;
  let accepted: Record<string, number>[];
  let closed: number;
  let kept: number;
  let dirty: boolean[];

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const inputs = (): HTMLInputElement[] => [...host().querySelectorAll<HTMLInputElement>('input')];
  const buttonsOf = (root: ParentNode): HTMLButtonElement[] => [
    ...root.querySelectorAll<HTMLButtonElement>('button'),
  ];
  const labelled = (root: ParentNode, text: string): HTMLButtonElement | undefined =>
    buttonsOf(root).find(button => button.textContent?.trim() === text);
  const accept = (): HTMLButtonElement => labelled(host(), 'Aceptar')!;

  /** Types into a score the way a person does: the input event carries the whole text. */
  const type = (index: number, text: string): void => {
    const input = inputs()[index];
    input.value = text;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };

  const press = (index: number, key: string): KeyboardEvent => {
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
    inputs()[index].dispatchEvent(event);
    return event;
  };

  const mount = (current: Record<string, number> = {}): void => {
    fixture = TestBed.createComponent(ScoreEditorComponent);
    fixture.componentRef.setInput('rows', ROWS);
    fixture.componentRef.setInput('current', current);
    fixture.componentRef.setInput('position', 3);
    fixture.componentRef.setInput('total', 3);
    fixture.componentInstance.accepted.subscribe(value => accepted.push(value));
    fixture.componentInstance.closed.subscribe(() => closed++);
    fixture.componentInstance.kept.subscribe(() => kept++);
    fixture.componentInstance.dirtyChange.subscribe(value => dirty.push(value));
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    accepted = [];
    closed = 0;
    kept = 0;
    dirty = [];
    TestBed.configureTestingModule({
      imports: [ScoreEditorComponent],
      providers: [provideSpanishI18n()],
    });
  });

  afterEach(() => vi.useRealTimers());

  it('lists one row per case and criterion with the AI score and the teacher score', () => {
    mount();
    expect(host().textContent).toContain('Modificar puntaje');
    expect(host().textContent).toContain(
      'Puntajes de la última corrida (3 de 3). Escala de 0 a 100.',
    );
    expect(inputs().map(input => input.value)).toEqual(['80', '70', '40']);
    for (const text of ['Caso 1', 'Caso 2', 'Corrección', 'Legibilidad', '62', '71', '58']) {
      expect(host().textContent).toContain(text);
    }
  });

  it('opens on the last accepted score of each row', () => {
    mount({ 'c1|CORRECTNESS': 62 });
    expect(inputs().map(input => input.value)).toEqual(['62', '70', '40']);
  });

  it('names every score for a screen reader and limits it to whole numbers from 0 to 100', () => {
    mount();
    const [first] = inputs();
    expect(first.type).toBe('number');
    expect(first.min).toBe('0');
    expect(first.max).toBe('100');
    expect(first.step).toBe('1');
    expect(first.getAttribute('inputmode')).toBe('numeric');
    expect(host().textContent).toContain('Tu puntaje, Caso 1, Corrección');
  });

  it('keeps "Aceptar" off until a score differs from what the editor opened with', () => {
    mount();
    expect(accept().disabled).toBe(true);
    expect(host().textContent).toContain('Cambiá al menos un puntaje para poder aceptar.');
    expect(host().textContent).toContain('Sin cambios respecto de tus puntajes.');

    type(0, '62');
    expect(accept().disabled).toBe(false);
    expect(host().textContent).toContain('1 puntaje cambiado');
    expect(host().textContent).toContain('Antes: 80');
  });

  it('does not count a score that went back to its original value', () => {
    mount();
    type(0, '62');
    type(0, '80');
    expect(accept().disabled).toBe(true);
    expect(host().textContent).not.toContain('Antes: 80');
    expect(host().textContent).toContain('Sin cambios respecto de tus puntajes.');
  });

  it('compares against what was accepted, so accepted changes can be undone', () => {
    mount({ 'c1|CORRECTNESS': 62 });
    expect(accept().disabled).toBe(true);
    type(0, '80');
    expect(accept().disabled).toBe(false);
  });

  it('accepts with the scores of every row as numbers', () => {
    mount();
    type(0, '62');
    accept().click();
    expect(accepted).toEqual([
      { 'c1|CORRECTNESS': 62, 'c1|READABILITY': 70, 'c2|CORRECTNESS': 40 },
    ]);
  });

  it('refuses a negative score that was pasted, and says so on its row', () => {
    mount();
    type(0, '-5');
    expect(host().textContent).toContain('No puede ser negativo.');
    expect(inputs()[0].getAttribute('aria-invalid')).toBe('true');
    expect(accept().disabled).toBe(true);
    expect(host().textContent).toContain('Corregí los puntajes marcados para poder aceptar.');
    accept().click();
    expect(accepted).toEqual([]);
  });

  it('refuses what is not a whole number from 0 to 100', () => {
    mount();
    for (const text of ['101', '2.5', '']) {
      type(0, text);
      expect(accept().disabled).toBe(true);
    }
    type(0, '100');
    expect(accept().disabled).toBe(false);
    type(0, '0');
    expect(accept().disabled).toBe(false);
  });

  it('keeps a sign, an exponent and a decimal point out of the score', () => {
    mount();
    for (const key of ['-', '+', 'e', 'E', '.', ',']) {
      expect(press(0, key).defaultPrevented).toBe(true);
    }
    for (const key of ['0', '7', 'Backspace', 'Tab', 'ArrowUp']) {
      expect(press(0, key).defaultPrevented).toBe(false);
    }
  });

  it('copies the AI score into one row, or into all of them', () => {
    mount();
    labelled(host(), 'Usar IA')!.click();
    fixture.detectChanges();
    expect(inputs().map(input => input.value)).toEqual(['62', '70', '40']);
    labelled(host(), 'Usar todos los de la IA')!.click();
    fixture.detectChanges();
    expect(inputs().map(input => input.value)).toEqual(['62', '71', '58']);
    expect(host().textContent).toContain('3 puntajes cambiados');
  });

  it('closes right away on "Cancelar" when nothing changed', () => {
    mount();
    labelled(host(), 'Cancelar')!.click();
    fixture.detectChanges();
    expect(closed).toBe(1);
    expect(document.body.textContent).not.toContain('¿Descartar los cambios?');
  });

  it('asks before losing a different draft, and keeps editing on "Seguir editando"', () => {
    mount();
    type(0, '62');
    labelled(host(), 'Cancelar')!.click();
    fixture.detectChanges();
    expect(closed).toBe(0);
    expect(document.body.textContent).toContain('¿Descartar los cambios?');
    expect(document.body.textContent).toContain(
      'Se va a borrar lo que modificaste en los puntajes.',
    );

    labelled(document.body, 'Seguir editando')!.click();
    fixture.detectChanges();
    expect(kept).toBe(1);
    expect(closed).toBe(0);
    expect(inputs()[0].value).toBe('62');
  });

  it('discards the draft on "Descartar"', () => {
    mount();
    type(0, '62');
    labelled(host(), 'Cancelar')!.click();
    fixture.detectChanges();
    labelled(document.body, 'Descartar')!.click();
    fixture.detectChanges();
    expect(closed).toBe(1);
  });

  it('treats Escape like "Cancelar"', () => {
    mount();
    type(0, '62');
    host().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(document.body.textContent).toContain('¿Descartar los cambios?');
    labelled(document.body, 'Seguir editando')!.click();
  });

  it('can be asked to leave from outside, as when the drawer is closed', () => {
    mount();
    fixture.componentInstance.leave();
    expect(closed).toBe(1);
  });

  it('tells whether the draft differs from what it opened with', () => {
    mount();
    fixture.detectChanges();
    type(0, '62');
    type(0, '80');
    expect(dirty).toContain(true);
    expect(dirty[dirty.length - 1]).toBe(false);
  });

  it('puts the focus on the first score when it opens', async () => {
    mount();
    await vi.advanceTimersByTimeAsync(0);
    expect(document.activeElement).toBe(inputs()[0]);
  });
});
