import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpGuideItemView, HelpGuideListComponent } from './help-guide-list.component';

const GUIDES: readonly HelpGuideItemView[] = [
  {
    id: 'community-search-feed',
    number: null,
    title: 'Cómo buscar y recorrer publicaciones',
    purpose: 'Encontrar preguntas de tu cohorte.',
    tone: 'info',
    icon: 'search',
    scheme: 'community-search-feed.svg',
  },
  {
    id: 'explore-course',
    number: null,
    title: 'Explorar un curso',
    purpose: 'Recorrer el contenido de un curso.',
    tone: 'warning',
    icon: 'book',
    scheme: null,
  },
];

const MANUAL_GUIDE: HelpGuideItemView = {
  id: '12.3',
  number: '12.3',
  chapter: 'Monitoreo',
  title: 'Revisar las alertas',
  purpose: 'Lista las alertas.',
  tone: 'info',
  icon: 'trending-up',
  scheme: 'category-monitoring.svg',
};

describe('HelpGuideListComponent', () => {
  let fixture: ComponentFixture<HelpGuideListComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HelpGuideListComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(HelpGuideListComponent);
  });

  describe('flat guides', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('guides', GUIDES);
    });

    it('draws one row per guide in the list layout, each a single link to its article', () => {
      fixture.componentRef.setInput('layout', 'list');
      fixture.detectChanges();
      const rows = host().querySelectorAll('ul.rows > li');
      expect(rows.length).toBe(2);
      const link = rows[0].querySelector('a');
      expect(link?.getAttribute('href')).toContain('article=community-search-feed');
      expect(link?.textContent).toContain('Cómo buscar y recorrer publicaciones');
      expect(link?.textContent).toContain('Encontrar preguntas de tu cohorte.');
      expect(rows[0].querySelectorAll('a').length).toBe(1);
    });

    it('shows the scheme when the guide has one and the icon panel when it does not', () => {
      fixture.componentRef.setInput('layout', 'list');
      fixture.detectChanges();
      const rows = host().querySelectorAll('ul.rows > li');
      const scheme = rows[0].querySelector('img');
      expect(scheme?.getAttribute('src')).toBe('assets/help/schemes/community-search-feed.svg');
      expect(scheme?.getAttribute('alt')).toBe('');
      expect(rows[1].querySelector('img')).toBeNull();
      expect(rows[1].querySelector('generic-icon')).not.toBeNull();
    });

    it('tints each guide with its tone', () => {
      fixture.componentRef.setInput('layout', 'list');
      fixture.detectChanges();
      const tones = [...host().querySelectorAll('ul.rows .thumb')].map(thumb =>
        thumb.getAttribute('data-tone'),
      );
      expect(tones).toEqual(['info', 'warning']);
    });

    it('draws one card per guide in the cards layout with a read button as its only link', () => {
      fixture.componentRef.setInput('layout', 'cards');
      fixture.detectChanges();
      const cards = host().querySelectorAll('ul.cards > li');
      expect(cards.length).toBe(2);
      const links = cards[0].querySelectorAll('a');
      expect(links.length).toBe(1);
      expect(links[0].getAttribute('href')).toContain('article=community-search-feed');
      expect(links[0].textContent).toContain('Leer guía');
      // The accessible name says which guide the button opens.
      expect(links[0].getAttribute('aria-label')).toContain('Cómo buscar y recorrer publicaciones');
      expect(cards[0].querySelector('h3')?.textContent).toContain(
        'Cómo buscar y recorrer publicaciones',
      );
    });

    it('draws no number or chapter line for a hand-written guide', () => {
      fixture.componentRef.setInput('layout', 'cards');
      fixture.detectChanges();
      expect(host().querySelector('.eyebrow')).toBeNull();
    });
  });

  describe('manual guides', () => {
    it('draws the number and the chapter over the title, in cards and in rows', () => {
      fixture.componentRef.setInput('guides', [MANUAL_GUIDE]);
      for (const layout of ['cards', 'list'] as const) {
        fixture.componentRef.setInput('layout', layout);
        fixture.detectChanges();
        expect(host().querySelector('.eyebrow .number')?.textContent).toBe('12.3');
        expect(host().querySelector('.eyebrow .chapter')?.textContent).toBe('Monitoreo');
        expect(host().querySelector('img')?.getAttribute('src')).toBe(
          'assets/help/schemes/category-monitoring.svg',
        );
        expect(host().querySelector('a')?.getAttribute('href')).toContain('article=12.3');
      }
    });
  });
});
