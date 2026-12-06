import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { ManageMarketHeaderComponent } from './manage-market-header.component';

describe('ManageMarketHeaderComponent', () => {
  let fixture: ComponentFixture<ManageMarketHeaderComponent>;

  async function render(
    section: 'store' | 'goals' | 'auctions' | 'chests' | 'movements',
    options: { courseName?: string | null } = {},
  ): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ManageMarketHeaderComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ManageMarketHeaderComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput(
      'courseName',
      options.courseName === undefined ? 'Programación II · Comisión 2' : options.courseName,
    );
    fixture.componentRef.setInput('section', section);
    fixture.detectChanges();
  }

  afterEach(() => TestBed.resetTestingModule());

  function tabs(): HTMLAnchorElement[] {
    return Array.from(elementOf(fixture).querySelectorAll<HTMLAnchorElement>('nav a'));
  }

  it('links the sections of the professor market, in order', async () => {
    await render('store');
    expect(tabs().map(tab => tab.textContent?.trim())).toEqual([
      'Catálogo',
      'Subastas',
      'Metas colectivas',
      'Cofres',
      'Movimientos',
    ]);
    expect(tabs().map(tab => tab.getAttribute('href'))).toEqual([
      '/courses/C1/market',
      '/courses/C1/market/auctions',
      '/courses/C1/market/goals',
      '/courses/C1/market/chests',
      '/courses/C1/market/movements',
    ]);
  });

  it('marks the current section and names it with the course in the page heading', async () => {
    await render('auctions');
    const current = tabs().filter(tab => tab.getAttribute('aria-current') === 'page');
    expect(current.map(tab => tab.textContent?.trim())).toEqual(['Subastas']);
    expect(elementOf(fixture).querySelector('h1')?.textContent?.trim()).toBe(
      'Subastas · Programación II · Comisión 2',
    );
    expect(textOf(fixture)).toContain('Tienda del curso');
  });

  function heading(): string | undefined {
    return elementOf(fixture).querySelector('h1')?.textContent?.trim();
  }

  it('falls back to a generic course name while its own name loads', async () => {
    await render('movements', { courseName: null });
    expect(heading()).toBe('Movimientos · Curso');
  });

  it('puts the title and the tabs on one row, with no course switcher', async () => {
    await render('store');
    const row = Array.from(elementOf(fixture).querySelector('header.head')?.children ?? []);

    expect(row.map(child => child.className.split(' ')[0] || child.tagName.toLowerCase())).toEqual([
      'eyebrow',
      'tabs',
    ]);
    expect(row[1].querySelector('nav')).not.toBeNull();
    expect(elementOf(fixture).querySelector('app-course-switcher')).toBeNull();
  });

  it('encodes the course id once in the section links', async () => {
    await render('store');
    fixture.componentRef.setInput('courseId', 'C 1');
    fixture.detectChanges();
    expect(tabs()[1].getAttribute('href')).toBe('/courses/C%201/market/auctions');
  });
});
