import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryQuestionViewComponent } from './theory-question-view.component';

describe('TheoryQuestionViewComponent bank previews', () => {
  let fixture: ComponentFixture<TheoryQuestionViewComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (type: string, payload: unknown): HTMLElement => {
    fixture = TestBed.createComponent(TheoryQuestionViewComponent);
    fixture.componentRef.setInput('statement', 'Preview question');
    fixture.componentRef.setInput('type', type);
    fixture.componentRef.setInput('payload', payload);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('previews the ordering items in their authored order without editing actions', () => {
    const element = render('ORDERING', { items: ['Initialize', 'Execute', 'Close'] });
    const items = [...element.querySelectorAll('.ordering-list li')];
    expect(items.map(item => item.textContent?.trim())).toEqual(['Initialize', 'Execute', 'Close']);
    expect(element.querySelector('generic-button')).toBeNull();
  });

  it('renders an empty ordering list when an old payload has no items', () => {
    const element = render('ORDERING', {});
    expect(element.querySelector('.ordering-list')).not.toBeNull();
    expect(element.querySelectorAll('.ordering-list li')).toHaveLength(0);
  });

  it.each(['MATCHING', 'RANDOM_MATCHING'])('shows both columns for a %s question', type => {
    const element = render(type, { left: ['TCP', 'UDP'], right: ['Reliable', 'Datagrams'] });
    const columns = element.querySelectorAll('.matching-column');
    expect(columns).toHaveLength(2);
    expect([...columns[0].querySelectorAll('li')].map(item => item.textContent?.trim())).toEqual([
      'TCP',
      'UDP',
    ]);
    expect([...columns[1].querySelectorAll('li')].map(item => item.textContent?.trim())).toEqual([
      'Reliable',
      'Datagrams',
    ]);
    expect(element.querySelector('select')).toBeNull();
  });

  it.each(['MATCHING', 'RANDOM_MATCHING'])('tolerates missing columns in a %s payload', type => {
    const element = render(type, {});
    expect(element.querySelectorAll('.matching-column')).toHaveLength(2);
    expect(element.querySelectorAll('.matching-column li')).toHaveLength(0);
  });

  it('preserves missing-word prose around disabled gap controls', () => {
    const element = render('MISSING_WORD', {
      text: 'Java runs on ___ and uses ___.',
      gaps: [{ options: ['JVM', 'CLR'] }, { options: ['Bytecode', 'Assembly'] }],
    });
    const controls = element.querySelectorAll('select');
    expect(controls).toHaveLength(2);
    expect([...controls].every(control => control.disabled)).toBe(true);
    expect([...controls[0].options].map(option => option.textContent?.trim())).toEqual([
      'JVM',
      'CLR',
    ]);
    expect([...controls[1].options].map(option => option.textContent?.trim())).toEqual([
      'Bytecode',
      'Assembly',
    ]);
    expect(element.querySelector('.missing-word-text')?.textContent).toContain('Java runs on');
    expect(element.querySelector('.missing-word-text')?.textContent).toContain('and uses');
  });

  it('shows missing-word prose even when gap metadata is absent', () => {
    const element = render('MISSING_WORD', { text: 'A legacy ___ payload' });
    expect(element.querySelectorAll('select')).toHaveLength(0);
    expect(element.querySelector('.missing-word-text')?.textContent).toContain('A legacy');
    expect(element.querySelector('.missing-word-text')?.textContent).toContain('payload');
  });

  it('handles a missing-word payload with no text', () => {
    const element = render('MISSING_WORD', {});
    expect(element.querySelector('.missing-word-text')).not.toBeNull();
    expect(element.querySelectorAll('select')).toHaveLength(0);
  });

  it('displays a numeric answer field as disabled in the bank preview', () => {
    const element = render('NUMERIC', {});
    const control = element.querySelector<HTMLInputElement>('input[type="number"]');
    expect(control).not.toBeNull();
    expect(control?.disabled).toBe(true);
    expect(control?.value).toBe('');
  });

  it('displays a short-answer field without exposing an answer or allowing input', () => {
    const element = render('SHORT_ANSWER', {});
    const control = element.querySelector('input');
    expect(control).not.toBeNull();
    expect(control?.disabled).toBe(true);
    expect(control?.value).toBe('');
  });

  it('previews true and false as unselected disabled options', () => {
    const element = render('TRUE_FALSE', {});
    const radios = element.querySelectorAll<HTMLInputElement>('input[type="radio"]');
    expect(radios).toHaveLength(2);
    expect([...radios].every(radio => radio.disabled)).toBe(true);
    expect([...radios].every(radio => !radio.checked)).toBe(true);
    expect(element.textContent).toContain('Verdadero');
    expect(element.textContent).toContain('Falso');
  });

  it('handles a single-choice question without saved options', () => {
    const element = render('MULTIPLE_CHOICE', {});
    expect(element.querySelector('generic-multiple-choice')).not.toBeNull();
    expect(element.querySelectorAll('input[type="radio"]')).toHaveLength(0);
  });

  it('shows calculated variable ranges before an attempt draws concrete values', () => {
    const element = render('CALCULATED', {
      variables: [
        { name: 'x', min: -2.5, max: 4.25 },
        { name: 'y', min: 1, max: 10 },
      ],
    });
    const variables = element.querySelector('.calculated-values');
    expect(variables?.textContent).toContain('x entre -2,5 y 4,25');
    expect(variables?.textContent).toContain('y entre 1 y 10');
    expect(element.querySelector<HTMLInputElement>('input')?.disabled).toBe(true);
  });

  it('prefers the values drawn for an attempt over the bank ranges', () => {
    const element = render('CALCULATED_SIMPLE', {
      values: { x: 2.5 },
      variables: [{ name: 'x', min: 1, max: 10 }],
    });
    expect(element.querySelector('.calculated-values')?.textContent).toContain('x = 2,5');
    expect(element.querySelector('.calculated-values')?.textContent).not.toContain('entre');
    expect(element.querySelector<HTMLInputElement>('input')?.disabled).toBe(true);
  });

  it('renders a calculated question without variable metadata', () => {
    const element = render('CALCULATED', {});
    expect(element.querySelector('.calculated-values')).toBeNull();
    expect(element.querySelector<HTMLInputElement>('input')?.disabled).toBe(true);
  });

  it('formats calculated options with two decimals and never marks one correct', () => {
    const element = render('CALCULATED_MULTIPLE_CHOICE', { options: [12.5, -3, 0] });
    expect(element.textContent).toContain('12,50');
    expect(element.textContent).toContain('-3,00');
    expect(element.textContent).toContain('0,00');
    const radios = element.querySelectorAll<HTMLInputElement>('input[type="radio"]');
    expect(radios).toHaveLength(3);
    expect([...radios].every(radio => radio.disabled && !radio.checked)).toBe(true);
  });

  it('reacts when the preview changes from ordering to matching', () => {
    const element = render('ORDERING', { items: ['First', 'Second'] });
    fixture.componentRef.setInput('type', 'MATCHING');
    fixture.componentRef.setInput('payload', { left: ['TCP'], right: ['Reliable'] });
    fixture.detectChanges();
    expect(element.querySelector('.ordering-list')).toBeNull();
    expect(element.querySelector('.matching-columns')?.textContent).toContain('TCP');
    expect(element.querySelector('.matching-columns')?.textContent).toContain('Reliable');
  });

  it('updates displayed points when the content scale changes', () => {
    const element = render('TRUE_FALSE', {});
    fixture.componentRef.setInput('points', 25);
    fixture.detectChanges();
    expect(element.textContent).toContain('25,00');
    fixture.componentRef.setInput('gradeScale', 10);
    fixture.detectChanges();
    expect(element.textContent).toContain('2,50');
    expect(element.textContent).not.toContain('25,00');
  });
});
