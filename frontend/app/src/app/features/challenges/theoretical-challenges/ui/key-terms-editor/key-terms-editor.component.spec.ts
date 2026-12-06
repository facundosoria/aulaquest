import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { KeyTerm, MAX_KEY_TERMS, MAX_SYNONYMS } from '../../data-access/corrector-inputs.models';

import { KeyTermsEditorComponent } from './key-terms-editor.component';

describe('KeyTermsEditorComponent', () => {
  let fixture: ComponentFixture<KeyTermsEditorComponent>;
  let saved: KeyTerm[][];
  let cancelled: number;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  /** Buttons by what they say: their text, or their accessible name when they only show an icon. */
  const buttons = (text: string): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll('button')).filter(
      button =>
        (button.textContent?.trim() ?? '').includes(text) ||
        (button.getAttribute('aria-label') ?? '').includes(text),
    );
  const click = (text: string, index = 0): void => {
    buttons(text)[index].click();
    fixture.detectChanges();
  };
  const inputs = (): HTMLInputElement[] => Array.from(host().querySelectorAll('input'));
  const type = (input: HTMLInputElement, value: string): void => {
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };
  const press = (input: HTMLInputElement, key: string): void => {
    input.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    fixture.detectChanges();
  };
  const save = (): KeyTerm[] => {
    click('Aplicar a todas las entregas');
    return saved.at(-1)!;
  };
  /** Opens the field of a new term and types in it. */
  const typeTerm = (value: string): void => {
    if (inputs().length === 0) click('Nuevo término');
    type(inputs()[0], value);
  };

  const start = (initial: KeyTerm[], own = false): void => {
    fixture.componentRef.setInput('initial', initial);
    fixture.componentRef.setInput('own', own);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(KeyTermsEditorComponent);
    saved = [];
    cancelled = 0;
    fixture.componentInstance.saved.subscribe(terms => saved.push(terms));
    fixture.componentInstance.cancelled.subscribe(() => cancelled++);
  });

  it('shows the starting terms and says where they come from', () => {
    start([{ term: 'interceptor', synonyms: ['middleware'] }]);

    expect(host().textContent).toContain('interceptor');
    expect(host().textContent).toContain('middleware');
    expect(host().textContent).toContain('Son los términos que usó la corrección');

    start([{ term: 'interceptor', synonyms: [] }], true);
    expect(host().textContent).toContain('Son los términos que guardaste');
  });

  it('puts the terms the answer has and lacks in their own sections', () => {
    fixture.componentRef.setInput('matched', ['CPU']);
    fixture.componentRef.setInput('missing', ['sube']);
    start([
      { term: 'cpu', synonyms: [] },
      { term: 'sube', synonyms: ['aumenta'] },
    ]);

    expect(host().textContent).toContain('Encontrados');
    expect(host().textContent).toContain('Faltan');
    expect(host().querySelectorAll('[data-state="found"]')).toHaveLength(1);
    expect(host().querySelectorAll('[data-state="missing"]')).toHaveLength(1);
    expect(host().querySelector('[data-state="synonym"]')?.textContent).toContain('aumenta');

    // A term added now, or one the result does not name, is not checked: its own section.
    expect(host().textContent).not.toContain('Sin revisar');
    typeTerm('nuevo');
    click('Agregar el término');
    expect(host().querySelectorAll('[data-state="new"]')).toHaveLength(1);
    expect(host().textContent).toContain('Sin revisar');
    expect(host().querySelector('section:last-of-type')?.textContent).toContain('nuevo');
  });

  it('closes the open field with Escape without letting it reach the screen around', () => {
    start([{ term: 'signal', synonyms: [] }]);
    const outer: string[] = [];
    host().addEventListener('keydown', event => outer.push(event.key));

    click('Agregar un sinónimo a signal');
    press(inputs()[0], 'Escape');

    expect(inputs()).toHaveLength(0);
    expect(outer).toEqual([]);
  });

  it('shows one section when the answer has no result to tell the terms apart', () => {
    start([{ term: 'cpu', synonyms: [] }]);

    expect(host().textContent).not.toContain('Encontrados');
    expect(host().textContent).not.toContain('Faltan');
    expect(host().querySelectorAll('[data-state="new"]')).toHaveLength(1);
  });

  it('shows no field until one is asked for', () => {
    start([{ term: 'signal', synonyms: [] }]);

    expect(inputs()).toHaveLength(0);
  });

  it('removes a term and saves the rest', () => {
    start([
      { term: 'signal', synonyms: [] },
      { term: 'aplicación', synonyms: [] },
    ]);

    click('Quitar el término aplicación');

    expect(save()).toEqual([{ term: 'signal', synonyms: [] }]);
  });

  it('adds a typed term once, trimmed and without repeating another', () => {
    start([{ term: 'Signal', synonyms: [] }]);

    typeTerm('  computed  ');
    click('Agregar el término');
    typeTerm('signal');
    click('Agregar el término');
    typeTerm('   ');

    expect(buttons('Agregar el término')[0].disabled).toBe(true);
    expect(save()).toEqual([
      { term: 'Signal', synonyms: [] },
      { term: 'computed', synonyms: [] },
    ]);
  });

  it('adds a term with Enter and closes the field with Escape', () => {
    start([]);
    expect(host().textContent).toContain('No hay términos');

    typeTerm('effect');
    press(inputs()[0], 'Enter');
    expect(inputs()[0].value).toBe('');

    press(inputs()[0], 'Escape');
    expect(inputs()).toHaveLength(0);
    expect(save()).toEqual([{ term: 'effect', synonyms: [] }]);
  });

  it('adds and removes synonyms, without the term itself or repeated ones', () => {
    start([{ term: 'interceptor', synonyms: ['middleware'] }]);
    click('Agregar un sinónimo a interceptor');

    type(inputs()[0], 'filtro');
    click('Agregar un sinónimo a interceptor');
    type(inputs()[0], 'Interceptor');
    click('Agregar un sinónimo a interceptor');
    type(inputs()[0], 'MIDDLEWARE');
    click('Agregar un sinónimo a interceptor');

    expect(save()).toEqual([{ term: 'interceptor', synonyms: ['middleware', 'filtro'] }]);

    click('Quitar el sinónimo middleware de interceptor');
    expect(save()).toEqual([{ term: 'interceptor', synonyms: ['filtro'] }]);
  });

  it('opens one field at a time and closes it without adding', () => {
    start([
      { term: 'a', synonyms: [] },
      { term: 'b', synonyms: [] },
    ]);

    click('Agregar un sinónimo a a');
    click('Agregar un sinónimo a b');
    expect(inputs()).toHaveLength(1);

    click('Nuevo término');
    expect(inputs()).toHaveLength(1);

    click('Dejar de agregar');
    expect(inputs()).toHaveLength(0);
    expect(save()).toEqual([
      { term: 'a', synonyms: [] },
      { term: 'b', synonyms: [] },
    ]);
  });

  it('stops at the most synonyms a term takes', () => {
    const synonyms = Array.from({ length: MAX_SYNONYMS }, (_, i) => `s${i}`);
    start([{ term: 'term', synonyms }]);

    expect(buttons('Agregar un sinónimo a term')).toHaveLength(0);
    expect(save()[0].synonyms).toHaveLength(MAX_SYNONYMS);
  });

  it('stops at the most terms a question takes', () => {
    start(Array.from({ length: MAX_KEY_TERMS }, (_, i) => ({ term: `t${i}`, synonyms: [] })));

    expect(buttons('Nuevo término')[0].disabled).toBe(true);
    expect(host().textContent).toContain('Llegaste al máximo de 50 términos.');
  });

  it('caps what can be typed at the longest term the corrector takes', () => {
    start([]);
    typeTerm('');

    expect(inputs()[0].maxLength).toBe(100);
  });

  it('does not change the starting terms while editing', () => {
    const initial = [{ term: 'signal', synonyms: ['señal'] }];
    start(initial);

    click('Agregar un sinónimo a signal');
    type(inputs()[0], 'otra');
    click('Agregar un sinónimo a signal');
    click('Quitar el término signal');

    expect(initial).toEqual([{ term: 'signal', synonyms: ['señal'] }]);
  });

  it('cancels, and blocks every action while saving', () => {
    start([{ term: 'signal', synonyms: [] }]);
    click('Cancelar');
    expect(cancelled).toBe(1);

    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();

    expect(buttons('Guardando...')).toHaveLength(1);
    expect(buttons('Cancelar')[0].disabled).toBe(true);
    expect(buttons('Quitar el término signal')[0].disabled).toBe(true);
    expect(buttons('Nuevo término')[0].disabled).toBe(true);
  });

  it('shows why the save failed', () => {
    start([]);
    fixture.componentRef.setInput('error', 'Revisá la conexión y volvé a intentarlo.');
    fixture.detectChanges();

    expect(host().textContent).toContain('No se pudieron guardar los términos');
    expect(host().textContent).toContain('Revisá la conexión');
  });
});
