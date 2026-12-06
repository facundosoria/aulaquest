import { type ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { BadgeIconTier } from '../../data-access/badges/badges.models';
import { BadgeTierPickerComponent } from './badge-tier-picker.component';

describe('BadgeTierPickerComponent', () => {
  function render(tier: BadgeIconTier | null = null): {
    fixture: ComponentFixture<BadgeTierPickerComponent>;
    el: HTMLElement;
    emitted: (BadgeIconTier | null)[];
  } {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(BadgeTierPickerComponent);
    fixture.componentRef.setInput('tier', tier);
    const emitted: (BadgeIconTier | null)[] = [];
    fixture.componentInstance.tierChange.subscribe(value => emitted.push(value));
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, emitted };
  }

  const chips = (el: HTMLElement): HTMLButtonElement[] => [
    ...el.querySelectorAll<HTMLButtonElement>('.tier-chip'),
  ];

  it('offers the original colors and the six metals, each with its name', () => {
    const { el } = render();

    expect(chips(el).map(chip => chip.textContent?.trim())).toEqual([
      'Original',
      'Bronce',
      'Plata',
      'Oro',
      'Platino',
      'Esmeralda',
      'Rubí',
    ]);
  });

  it('marks the chosen metal, and the original colors when there is none', () => {
    const none = render(null);
    expect(chips(none.el).map(chip => chip.getAttribute('aria-pressed'))[0]).toBe('true');

    TestBed.resetTestingModule();
    const gold = render('GOLD');
    expect(chips(gold.el).map(chip => chip.getAttribute('aria-pressed'))).toEqual([
      'false',
      'false',
      'false',
      'true',
      'false',
      'false',
      'false',
    ]);
  });

  it('emits the metal that was clicked, and null for the original colors', () => {
    const { el, emitted } = render('GOLD');

    chips(el)[6].click();
    chips(el)[0].click();

    expect(emitted).toEqual(['RUBY', null]);
  });
});
