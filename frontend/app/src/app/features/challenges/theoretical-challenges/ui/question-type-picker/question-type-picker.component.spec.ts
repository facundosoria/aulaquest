import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericTooltip } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryItemType } from '../../data-access/theory-bank.models';
import {
  QUESTION_TYPE_PRIORITY,
  QuestionTypeChoice,
  QuestionTypePickerComponent,
} from './question-type-picker.component';

describe('QuestionTypePickerComponent (HU122)', () => {
  let fixture: ComponentFixture<QuestionTypePickerComponent>;

  /** One row per type of the priority list, given in the reverse order to prove the sort. */
  const CHOICES: QuestionTypeChoice[] = [...QUESTION_TYPE_PRIORITY]
    .reverse()
    .map(type => ({ type, title: `Título ${type}`, description: `Descripción ${type}` }));

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const rows = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('[role="radio"]'));

  const rowOf = (type: TheoryItemType): HTMLButtonElement =>
    rows().find(row => row.getAttribute('aria-label') === `Título ${type}`)!;

  const setInputs = (values: Record<string, unknown>): void => {
    for (const [name, value] of Object.entries(values)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  const key = (row: HTMLElement, name: string): void => {
    row.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }));
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(QuestionTypePickerComponent);
    setInputs({ choices: CHOICES, value: null, label: 'Tipos de pregunta' });
  });

  it('lists every type in the priority order, with no pagination', () => {
    expect(rows().map(row => row.getAttribute('aria-label'))).toEqual(
      QUESTION_TYPE_PRIORITY.map(type => `Título ${type}`),
    );
    expect(host().querySelector('generic-pagination')).toBeNull();
  });

  it('is one radio group with a radio per type and no aria-pressed', () => {
    const group = host().querySelector('[role="radiogroup"]');

    expect(group?.getAttribute('aria-label')).toBe('Tipos de pregunta');
    expect(rows()).toHaveLength(QUESTION_TYPE_PRIORITY.length);
    expect(host().querySelector('[aria-pressed]')).toBeNull();
  });

  it('groups the six most used apart from the other types', () => {
    const labels = Array.from(host().querySelectorAll('.group-label')).map(l =>
      l.textContent?.trim(),
    );

    expect(labels).toEqual(['Más usados', 'Otros tipos']);
    expect(host().querySelectorAll('.group')[0].querySelectorAll('[role="radio"]')).toHaveLength(6);
  });

  it('shows the name and the description of each type while expanded', () => {
    expect(rowOf('TRUE_FALSE').textContent).toContain('Descripción TRUE_FALSE');
  });

  it('points each radio to its own description while expanded, and to none when collapsed', () => {
    const ids = rows().map(row => row.getAttribute('aria-describedby'));

    expect(new Set(ids).size).toBe(QUESTION_TYPE_PRIORITY.length);
    for (const row of rows()) {
      const type = row.getAttribute('aria-label')!.replace('Título ', '');
      const target = host().querySelector(`#${row.getAttribute('aria-describedby')}`);
      expect(target?.textContent?.trim()).toBe(`Descripción ${type}`);
    }

    setInputs({ collapsed: true });
    expect(rows().every(row => !row.hasAttribute('aria-describedby'))).toBe(true);
  });

  it('shows only the icon while collapsed, keeping the accessible name', () => {
    setInputs({ collapsed: true });

    expect(host().querySelector('.type-row .type-text')).toBeNull();
    expect(rowOf('TRUE_FALSE')).toBeDefined();
  });

  describe('tooltips of the rail', () => {
    const tipsEnabled = (): boolean[] =>
      fixture.debugElement
        .queryAll(By.directive(GenericTooltip))
        .map(tip => !(tip.componentInstance as GenericTooltip).disabled());

    it('are off while expanded, where the name is written', () => {
      expect(tipsEnabled().every(on => !on)).toBe(true);
    });

    it('wait after folding until the pointer leaves the list, so none opens mid-animation', () => {
      setInputs({ collapsed: true });
      expect(tipsEnabled().every(on => !on)).toBe(true);

      host().querySelector('.type-list')!.dispatchEvent(new Event('pointerleave'));
      fixture.detectChanges();

      expect(tipsEnabled().every(on => on)).toBe(true);
    });

    it('wake up with the keyboard too', () => {
      setInputs({ collapsed: true });

      key(rowOf('TRUE_FALSE'), 'ArrowDown');

      expect(tipsEnabled().every(on => on)).toBe(true);
    });

    it('work from the start when the rail opens already folded', () => {
      fixture = TestBed.createComponent(QuestionTypePickerComponent);
      setInputs({ choices: CHOICES, value: 'TRUE_FALSE', collapsed: true });

      expect(tipsEnabled().every(on => on)).toBe(true);
    });
  });

  it('emits the type of the row clicked and checks it once it is the value', () => {
    const picked = vi.fn();
    fixture.componentInstance.picked.subscribe(picked);

    rowOf('TRUE_FALSE').click();
    expect(picked).toHaveBeenCalledExactlyOnceWith('TRUE_FALSE');

    setInputs({ value: 'TRUE_FALSE' });

    expect(rowOf('TRUE_FALSE').getAttribute('aria-checked')).toBe('true');
    expect(rowOf('TRUE_FALSE').classList.contains('selected')).toBe(true);
    expect(rowOf('MULTIPLE_CHOICE').getAttribute('aria-checked')).toBe('false');
  });

  it('keeps one tab stop: the checked radio, or the first one when none is', () => {
    expect(rows().filter(row => row.tabIndex === 0)).toEqual([rowOf('TRUE_FALSE')]);

    setInputs({ value: 'CLOZE' });

    expect(rows().filter(row => row.tabIndex === 0)).toEqual([rowOf('CLOZE')]);
  });

  it('moves and picks with the arrow keys, wrapping around', () => {
    const picked = vi.fn();
    fixture.componentInstance.picked.subscribe(picked);
    setInputs({ value: 'TRUE_FALSE' });

    key(rowOf('TRUE_FALSE'), 'ArrowDown');
    expect(picked).toHaveBeenLastCalledWith('MULTIPLE_CHOICE');

    key(rowOf('TRUE_FALSE'), 'ArrowUp');
    expect(picked).toHaveBeenLastCalledWith(QUESTION_TYPE_PRIORITY.at(-1));
  });

  it('disables every other type of an existing question', () => {
    setInputs({ value: 'TRUE_FALSE', locked: true });

    expect(rowOf('TRUE_FALSE').disabled).toBe(false);
    expect(rowOf('MULTIPLE_CHOICE').disabled).toBe(true);
  });
});
