import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { CohortRole, CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { ShopReach } from '../../data-access/shop-reach';
import { ShopCourseCardComponent } from './shop-course-card.component';

function cohort(overrides: Partial<CourseCohortItem> = {}): CourseCohortItem {
  return {
    id: 'c-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-31',
    professorRole: CohortRole.Professor,
    ...overrides,
  };
}

function flat(node: Element | null | undefined): string {
  return node?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
}

describe('ShopCourseCardComponent', () => {
  let fixture: ComponentFixture<ShopCourseCardComponent>;

  function render(
    reach: ShopReach,
    balance: number | null | undefined,
    view: 'cards' | 'list' = 'cards',
  ): HTMLElement {
    fixture.componentRef.setInput('cohort', cohort());
    fixture.componentRef.setInput('reach', reach);
    fixture.componentRef.setInput('balance', balance);
    fixture.componentRef.setInput('view', view);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function cta(): { text: string; variant: string | undefined } {
    const link = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.vit-cta a');
    const variant = Array.from(link?.classList ?? [])
      .find(name => /^tpi-btn-(primary|secondary|ghost)$/.test(name))
      ?.replace('tpi-btn-', '');
    return { text: flat(link), variant };
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ShopCourseCardComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(ShopCourseCardComponent);
  });

  it('frames the course as a kit card titled with its name', () => {
    const el = render({ kind: 'empty' }, 0);

    expect(el.querySelector('article')?.classList).toContain('tpi-card');
    expect(el.querySelector('article')?.classList).toContain('tpi-studs');
    expect(el.querySelector('h2')?.textContent?.trim()).toBe('Programación IV');
  });

  it('reaches the market through a single tab stop: a native link styled as a kit button', () => {
    const el = render({ kind: 'affordable', affordable: 1, total: 2 }, 100);

    const focusable = el.querySelectorAll('article a[href], article button, article [tabindex]');
    expect(focusable.length).toBe(1);
    expect(focusable[0]?.tagName).toBe('A');
    expect(focusable[0]?.getAttribute('href')).toBe('/courses/c-1/market');
    expect(focusable[0]?.classList).toContain('tpi-btn');
  });

  it('counts the published rewards when the balance is unknown, plural and singular', () => {
    expect(flat(render({ kind: 'offers', total: 3 }, null).querySelector('.vit-stock'))).toBe(
      '3 recompensas publicadas',
    );
    expect(flat(render({ kind: 'offers', total: 1 }, null).querySelector('.vit-stock'))).toBe(
      '1 recompensa publicada',
    );
    expect(cta().variant).toBe('primary');
  });

  it('says how many offers the balance reaches', () => {
    const el = render({ kind: 'affordable', affordable: 2, total: 5 }, 120);

    expect(flat(el.querySelector('.vit-stock'))).toBe('Te alcanza para 2 de 5');
  });

  it('gives the cheapest price when none is affordable', () => {
    const el = render({ kind: 'cheapest', price: 60 }, 10);

    expect(flat(el.querySelector('.vit-stock'))).toBe('La más barata cuesta 60');
  });

  it('says there are no rewards, muted, when the vitrina is empty', () => {
    const stock = render({ kind: 'empty' }, 10).querySelector('.vit-stock');

    expect(flat(stock)).toBe('Sin recompensas publicadas');
    expect(stock?.querySelector('.muted')).not.toBeNull();
  });

  it('hides the reach line while it is pending', () => {
    expect(render({ kind: 'pending' }, 10).querySelector('.vit-stock')).toBeNull();
  });

  it('shows a dash with hidden text when the reach is unavailable', () => {
    const stock = render({ kind: 'unavailable' }, 10).querySelector('.vit-stock');

    expect(stock?.querySelector('span[aria-hidden="true"]')?.textContent).toBe('—');
    expect(stock?.querySelector('.visually-hidden')?.textContent).toContain('no disponibles');
  });

  it('shows the balance with the coin art, plural and singular', () => {
    const el = render({ kind: 'empty' }, 1250);

    expect(el.querySelector('.wallet-line svg.vit-coin')).not.toBeNull();
    expect(flat(el.querySelector('.wallet-line'))).toBe('1.250 monedas');

    expect(flat(render({ kind: 'empty' }, 1).querySelector('.wallet-line'))).toBe('1 moneda');
  });

  it('hides the balance while loading and dashes it when unavailable', () => {
    expect(render({ kind: 'empty' }, undefined).querySelector('.wallet-line')).toBeNull();

    const line = render({ kind: 'empty' }, null).querySelector('.wallet-line');
    expect(line?.querySelector('span[aria-hidden="true"]')?.textContent).toBe('—');
    expect(line?.querySelector('.visually-hidden')?.textContent).toContain('Saldo no disponible');
  });

  it('enters the market with a primary action when it has offers', () => {
    render({ kind: 'affordable', affordable: 1, total: 2 }, 100);

    expect(cta()).toEqual({ text: 'Entrar a la tienda de Programación IV', variant: 'primary' });
  });

  it('keeps the single "Entrar a la tienda" label, as a ghost action, when it has no offers (A13)', () => {
    render({ kind: 'empty' }, 100);

    expect(cta()).toEqual({ text: 'Entrar a la tienda de Programación IV', variant: 'ghost' });
  });

  it('keeps the entering action when the reach is unknown', () => {
    render({ kind: 'unavailable' }, null);

    expect(cta()).toEqual({ text: 'Entrar a la tienda de Programación IV', variant: 'primary' });
  });

  it('lays out as a compact row in list view', () => {
    expect(render({ kind: 'empty' }, 1, 'list').querySelector('article')?.classList).toContain(
      'is-list',
    );
    expect(render({ kind: 'empty' }, 1).querySelector('article')?.classList).not.toContain(
      'is-list',
    );
  });
});
