import { type ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GENERIC_ICONS } from '../badge-icons/generic-icons';
import { type BadgeIconOption, BadgeIconPickerComponent } from './badge-icon-picker.component';

const NAMES: Record<string, string> = {
  generic_star: 'Estrella',
  generic_gem: 'Gema',
  generic_lightning: 'Rayo',
  generic_sword: 'Espada',
  generic_medal: 'Medalla',
  generic_book: 'Libro',
};

const OPTIONS: BadgeIconOption[] = Object.entries(NAMES).map(([code, label]) => ({
  code,
  label,
  pixel: GENERIC_ICONS['generic_star'],
}));

describe('BadgeIconPickerComponent', () => {
  function render(inputs: { selected?: string | null; recommended?: string[] } = {}): {
    fixture: ComponentFixture<BadgeIconPickerComponent>;
    el: HTMLElement;
    picked: string[];
  } {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(BadgeIconPickerComponent);
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.componentRef.setInput('selected', inputs.selected ?? null);
    fixture.componentRef.setInput('recommended', inputs.recommended ?? []);
    const picked: string[] = [];
    fixture.componentInstance.picked.subscribe(code => picked.push(code));
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, picked };
  }

  const names = (el: HTMLElement): string[] =>
    [...el.querySelectorAll<HTMLElement>('.icon-option')].map(b => b.getAttribute('aria-label')!);

  it('shows every icon until a reward is chosen', () => {
    const { el } = render();

    expect(names(el)).toHaveLength(OPTIONS.length);
    expect(el.querySelector('.picker-toggle')).toBeNull();
  });

  it('shows only the recommended icons once a reward is chosen, in that order', () => {
    const { el } = render({ recommended: ['generic_lightning', 'generic_gem'] });

    expect(names(el)).toEqual(['Rayo', 'Gema']);
    expect(el.querySelector('.picker-toggle')?.textContent).toContain(`${OPTIONS.length}`);
  });

  it('keeps the chosen icon in view even when it is not a recommended one', () => {
    const { el } = render({ selected: 'generic_book', recommended: ['generic_gem'] });

    expect(names(el)).toEqual(['Libro', 'Gema']);
  });

  it('opens the full list with the recommended first, and goes back', () => {
    const { fixture, el } = render({ recommended: ['generic_lightning'] });

    el.querySelector<HTMLElement>('.picker-toggle')!.click();
    fixture.detectChanges();

    expect(names(el)).toHaveLength(OPTIONS.length);
    expect(names(el)[0]).toBe('Rayo');

    el.querySelector<HTMLElement>('.picker-toggle')!.click();
    fixture.detectChanges();

    expect(names(el)).toEqual(['Rayo']);
  });

  it('goes back to the recommended icons when the reward changes', () => {
    const { fixture, el } = render({ recommended: ['generic_lightning'] });
    el.querySelector<HTMLElement>('.picker-toggle')!.click();
    fixture.detectChanges();
    expect(names(el)).toHaveLength(OPTIONS.length);

    fixture.componentRef.setInput('recommended', ['generic_sword', 'generic_medal']);
    fixture.detectChanges();

    expect(names(el)).toEqual(['Espada', 'Medalla']);
  });

  it('emits the code of the clicked icon and marks the chosen one', () => {
    const { fixture, el, picked } = render({ selected: 'generic_gem' });

    const buttons = [...el.querySelectorAll<HTMLElement>('.icon-option')];
    buttons.find(b => b.getAttribute('aria-label') === 'Espada')!.click();
    fixture.detectChanges();

    expect(picked).toEqual(['generic_sword']);
    expect(
      buttons.find(b => b.getAttribute('aria-label') === 'Gema')!.getAttribute('aria-pressed'),
    ).toBe('true');
  });
});
