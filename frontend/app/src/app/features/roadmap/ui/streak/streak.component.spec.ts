import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { englishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { StreakComponent } from './streak.component';

/**
 * HU-73, T-73.3: the student's streak HUD. The current streak rides on the institutional
 * `generic-streak-flame` (real value, no fixed number) and the best streak reads as text.
 */
describe('StreakComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideSpanishI18n()] }));

  function render(current: number, max: number): ComponentFixture<StreakComponent> {
    const fixture = TestBed.createComponent(StreakComponent);
    fixture.componentRef.setInput('current', current);
    fixture.componentRef.setInput('max', max);
    fixture.detectChanges();
    return fixture;
  }

  function flameOf(fixture: ComponentFixture<StreakComponent>): Element | null {
    return (fixture.nativeElement as HTMLElement).querySelector('generic-streak-flame');
  }

  it('shows the institutional flame with the real current streak', () => {
    const fixture = render(4, 9);

    const flame = flameOf(fixture);
    expect(flame).not.toBeNull();
    // The kit renders the number and its unit as text, not only as an icon (CA4, accessibility).
    expect(flame?.textContent).toContain('4');
    expect(flame?.textContent).toContain('días');
  });

  it('lights the flame while the streak is alive and dims it at zero', () => {
    expect(flameOf(render(4, 9))?.classList.contains('inactive')).toBe(false);
    expect(flameOf(render(0, 9))?.classList.contains('inactive')).toBe(true);
  });

  it('shows the best streak only when there is one', () => {
    const withBest = render(4, 9);
    expect(
      (withBest.nativeElement as HTMLElement).querySelector('.streak-max')?.textContent?.trim(),
    ).toBe('máx. 9');

    const withoutBest = render(4, 0);
    expect((withoutBest.nativeElement as HTMLElement).querySelector('.streak-max')).toBeNull();
  });

  it('leaves the accessible name on the kit flame, which exposes it as a status region', () => {
    // The wrapper is a plain span: naming it again would either be ignored by assistive tech
    // (WCAG 4.1.2) or announce the same thing twice (skill accessibility §1.3).
    const host = render(4, 9).nativeElement as HTMLElement;

    expect(host.querySelector('.streak')?.hasAttribute('aria-label')).toBe(false);
    expect(host.querySelector('generic-streak-flame')?.getAttribute('role')).toBe('status');
  });

  it('gives the flame a localised accessible name that also carries the best streak', () => {
    // The kit's own default label is Spanish-only and misses the best streak, so the component
    // feeds it one translated and complete.
    const flame = flameOf(render(3, 7));

    expect(flame?.getAttribute('aria-label')).toBe('3 días de racha. Racha máxima: 7 días');
  });

  it('leaves the best streak out, drawn and announced, where the screen turns it off', () => {
    const fixture = TestBed.createComponent(StreakComponent);
    fixture.componentRef.setInput('current', 3);
    fixture.componentRef.setInput('max', 7);
    fixture.componentRef.setInput('showBest', false);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.streak-max')).toBeNull();
    expect(flameOf(fixture)?.getAttribute('aria-label')).toBe('3 días de racha');
  });

  it('announces a neutral lost-streak label instead of the kit default when the streak is gone', () => {
    const flame = flameOf(render(0, 5));

    expect(flame?.getAttribute('aria-label')).toBe('Sin racha');
  });

  it('names the HUD in English too, instead of the Spanish-only default of the kit', () => {
    TestBed.overrideProvider(I18nPort, { useValue: englishI18n() });
    const host = render(3, 7).nativeElement as HTMLElement;

    const expected = '3 day streak. Best streak: 7 days';
    expect(host.querySelector('generic-streak-flame')?.getAttribute('aria-label')).toBe(expected);
    expect(host.querySelector('.streak-max')?.textContent?.trim()).toBe('best 7');
  });

  it('updates the flame and the best streak when the inputs change', () => {
    const fixture = render(1, 1);

    fixture.componentRef.setInput('current', 6);
    fixture.componentRef.setInput('max', 12);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(flameOf(fixture)?.textContent).toContain('6');
    expect(host.querySelector('.streak-max')?.textContent?.trim()).toBe('máx. 12');
    expect(host.querySelector('generic-streak-flame')?.getAttribute('aria-label')).toBe(
      '6 días de racha. Racha máxima: 12 días',
    );
  });

  it('keeps the record on hover over the flame where the best streak is not drawn', () => {
    const fixture = render(2, 5);
    fixture.componentRef.setInput('showBest', false);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.streak-max')).toBeNull();
    // The flame sits inside the tooltip that holds the record.
    expect(host.querySelector('generic-tooltip generic-streak-flame')).not.toBeNull();
  });

  it('adds no tooltip where the best streak is off and there is no record yet', () => {
    const fixture = render(2, 0);
    fixture.componentRef.setInput('showBest', false);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('generic-tooltip')).toBeNull();
  });
});
