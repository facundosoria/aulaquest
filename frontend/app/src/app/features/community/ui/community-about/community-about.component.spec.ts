// @vitest-environment jsdom
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CommunityAboutComponent } from './community-about.component';

const STATS = {
  posts: 12,
  questionsUnanswered: 3,
  activeParticipants: 5,
  medianFirstResponseSeconds: null,
};

describe('CommunityAboutComponent', () => {
  let fixture: ComponentFixture<CommunityAboutComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommunityAboutComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CommunityAboutComponent);
  });

  it('hides the rules section when there is no description', () => {
    fixture.componentRef.setInput('name', 'Programación IV');
    fixture.componentRef.setInput('description', null);
    fixture.detectChanges();

    expect(root().querySelector('.about-name')?.textContent).toContain('Programación IV');
    expect(root().querySelector('.rules')).toBeNull();
  });

  it('shows the rules section when a description is provided', () => {
    fixture.componentRef.setInput('name', 'Programación IV');
    fixture.componentRef.setInput('description', 'Espacio para consultas sobre la cátedra.');
    fixture.detectChanges();

    expect(root().querySelector('.about-name')?.textContent).toContain('Programación IV');
    const rulesSection = root().querySelector('.rules');
    expect(rulesSection).not.toBeNull();
    expect(rulesSection?.querySelector('.rules-body')?.textContent).toContain(
      'Espacio para consultas sobre la cátedra.',
    );
  });

  it('shows the four numbers, with a dash while there is no median', () => {
    fixture.componentRef.setInput('stats', {
      posts: 12,
      questionsUnanswered: 3,
      activeParticipants: 5,
      medianFirstResponseSeconds: null,
    });
    fixture.detectChanges();
    const values = Array.from(root().querySelectorAll('.stat-value')).map(v =>
      v.textContent?.trim(),
    );

    expect(values.slice(0, 3)).toEqual(['12', '3', '5']);
    expect(values[3]).toContain('—');
  });

  describe('first response help', () => {
    const helpButton = (): HTMLElement | null =>
      root().querySelector('.stat:last-child app-help-hint button');

    it('does not call the median stat by its statistical name', () => {
      fixture.componentRef.setInput('stats', { ...STATS, medianFirstResponseSeconds: 300 });
      fixture.detectChanges();
      const label = root().querySelector('.stat:last-child .stat-label');

      expect(label?.textContent?.trim()).toBe('Primera respuesta');
      expect(label?.textContent).not.toContain('mediana');
    });

    it('shows the help button beside the stat, outside the term and any heading', () => {
      fixture.componentRef.setInput('stats', { ...STATS, medianFirstResponseSeconds: 300 });
      fixture.detectChanges();
      const button = helpButton();

      expect(button).not.toBeNull();
      expect(button?.getAttribute('aria-label')).toBe('Ayuda: Primera respuesta');
      expect(button?.closest('h1, h2, h3, h4, h5, h6, dt')).toBeNull();
    });

    it('keeps the help and the hidden text when there is no median yet', () => {
      fixture.componentRef.setInput('stats', { ...STATS, medianFirstResponseSeconds: null });
      fixture.detectChanges();

      expect(helpButton()?.getAttribute('aria-label')).toBe('Ayuda: Primera respuesta');
      expect(root().querySelector('.stat:last-child .stat-value')?.textContent).toContain('—');
      expect(root().querySelector('.stat:last-child .visually-hidden')?.textContent).toContain(
        'Todavía no hay respuestas',
      );
    });
  });

  it('keeps the rest of the block when the numbers fail', () => {
    fixture.componentRef.setInput('name', 'Programación IV');
    fixture.componentRef.setInput('statsFailed', true);
    fixture.detectChanges();

    expect(root().querySelector('generic-callout')).not.toBeNull();
    expect(root().querySelector('.stats')).toBeNull();
  });
});
