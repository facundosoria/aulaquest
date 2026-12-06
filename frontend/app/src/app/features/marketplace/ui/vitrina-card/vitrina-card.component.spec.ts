import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { GenericBadge, GenericTooltip } from '@2026-p4-fe/ui';
import { vi } from 'vitest';

import { FakeResizeObserver } from '../../../../core/testing/fake-resize-observer';

import { CohortRole, CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { CohortCatalogSummaryState } from '../../data-access/catalog-summary.models';
import { VitrinaCardComponent } from './vitrina-card.component';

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

describe('VitrinaCardComponent', () => {
  function actionOf(el: HTMLElement): { text: string; describes: boolean } {
    const action = el.querySelector('.vit-action');
    const link = el.querySelector('.vit-name a');
    return {
      text: action?.textContent?.trim() ?? '',
      describes: !!action?.id && link?.getAttribute('aria-describedby') === action.id,
    };
  }

  let fixture: ComponentFixture<VitrinaCardComponent>;

  function render(item: CourseCohortItem, summary?: CohortCatalogSummaryState): HTMLElement {
    fixture.componentRef.setInput('cohort', item);
    fixture.componentRef.setInput('summary', summary);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 4, 1));
    FakeResizeObserver.latest = undefined;
    vi.stubGlobal('ResizeObserver', FakeResizeObserver);
    await TestBed.configureTestingModule({
      imports: [VitrinaCardComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(VitrinaCardComponent);
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('links the name to the cohort catalog and shows the status badge', () => {
    const el = render(cohort());
    const badge = fixture.debugElement.query(By.directive(GenericBadge)).injector.get(GenericBadge);

    expect(el.querySelector('.vit-name a')?.getAttribute('href')).toBe('/courses/c-1/market');
    expect(el.querySelector('generic-badge')?.textContent).toContain('Activo');
    expect(String(badge.tone())).toBe('success');
  });

  it('tints the card with the course color', () => {
    const card = render(cohort({ settings: { color: '#ff5500' } })).querySelector<HTMLElement>(
      '.vit-card',
    )!;

    expect(card.style.getPropertyValue('--cohort-color')).not.toBe('');
  });

  it('offers the full name in a tooltip only once the title is clamped', () => {
    const el = render(cohort({ courseBaseName: 'Programación IV con un nombre muy largo' }));
    const tooltip = fixture.debugElement
      .query(By.directive(GenericTooltip))
      .injector.get(GenericTooltip);
    const link = el.querySelector<HTMLElement>('.vit-name a')!;

    expect(link.closest('generic-tooltip')).not.toBeNull();
    expect(tooltip.text()).toBe('Programación IV con un nombre muy largo');
    expect(tooltip.disabled()).toBe(true);

    Object.defineProperty(link, 'scrollHeight', { configurable: true, value: 63 });
    Object.defineProperty(link, 'clientHeight', { configurable: true, value: 42 });
    FakeResizeObserver.latest?.report();
    fixture.detectChanges();

    expect(tooltip.disabled()).toBe(false);
  });

  it('measures the clamp again when the name changes inside the same fixed-height title', async () => {
    const el = render(cohort());
    const tooltip = fixture.debugElement
      .query(By.directive(GenericTooltip))
      .injector.get(GenericTooltip);
    const link = el.querySelector<HTMLElement>('.vit-name a')!;

    Object.defineProperty(link, 'scrollHeight', { configurable: true, value: 63 });
    Object.defineProperty(link, 'clientHeight', { configurable: true, value: 42 });
    render(cohort({ courseBaseName: 'Programación IV con un nombre muy largo' }));
    await fixture.whenStable();

    expect(tooltip.disabled()).toBe(false);

    Object.defineProperty(link, 'scrollHeight', { configurable: true, value: 42 });
    render(cohort({ courseBaseName: 'Programación IV' }));
    await fixture.whenStable();

    expect(tooltip.disabled()).toBe(true);
  });

  it('keeps the blocks in the same order on every card', () => {
    const el = render(cohort(), {
      courseId: 'c-1',
      activeOffers: 2,
      inactiveOffers: 0,
      lastUpdatedAt: null,
    });

    expect(
      Array.from(el.querySelector('.vit-card')!.children).map(child => child.className),
    ).toEqual(['vit-head', 'vit-body', 'vit-foot']);
    expect(
      Array.from(el.querySelector('.vit-body')!.children).map(child => child.className),
    ).toEqual(['vit-stock', 'vit-meta']);
  });

  it('shows the period with an en dash and the professor role on the meta line', () => {
    const el = render(cohort({ professorRole: CohortRole.Manager }));

    expect(el.querySelector('.vit-meta .vit-period')?.textContent).toContain(
      '01/03/2026 – 31/07/2026',
    );
    expect(el.querySelector('.vit-meta .vit-role')?.textContent?.trim()).toBe('Gestor');
    expect(el.textContent).not.toContain('Solo lectura');
  });

  it('has the kit studs frame and no progress bar: the kit has no neutral tone for it', () => {
    const el = render(cohort());

    expect(el.querySelector('.vit-card')?.classList).toContain('tpi-studs');
    expect(el.querySelector('generic-progress')).toBeNull();
  });

  it('is one link per card, described by its action', () => {
    const el = render(cohort(), {
      courseId: 'c-1',
      activeOffers: 1,
      inactiveOffers: 0,
      lastUpdatedAt: null,
    });

    expect(el.querySelectorAll('a').length).toBe(1);
    expect(el.querySelector('.vit-name a')?.getAttribute('href')).toBe('/courses/c-1/market');
    expect(actionOf(el)).toEqual({ text: 'Gestionar vitrina', describes: true });
  });

  it('bolds only the numbers of the offers summary', () => {
    const el = render(cohort(), {
      courseId: 'c-1',
      activeOffers: 6,
      inactiveOffers: 1,
      lastUpdatedAt: null,
    });

    expect(Array.from(el.querySelectorAll('.vit-stock b')).map(b => b.textContent)).toEqual([
      '6',
      '1',
    ]);
    expect(el.querySelector('.vit-stock')?.textContent).toContain('1 pausada o vencida');
  });

  it('invites to publish when the vitrina has no offers', () => {
    const el = render(cohort(), {
      courseId: 'c-1',
      activeOffers: 0,
      inactiveOffers: 0,
      lastUpdatedAt: null,
    });

    expect(el.querySelector('.vit-stock')?.textContent).toContain('Todavía no publicaste ofertas');
    expect(actionOf(el)).toEqual({ text: 'Armar vitrina', describes: true });
  });

  describe('empty vitrina text', () => {
    const empty: CohortCatalogSummaryState = {
      courseId: 'c-1',
      activeOffers: 0,
      inactiveOffers: 0,
      lastUpdatedAt: null,
    };

    it('tells a student there are no offers instead of asking them to publish', () => {
      fixture.componentRef.setInput('enterMode', true);
      const el = render(cohort(), empty);
      const stock = el.querySelector('.vit-stock')?.textContent ?? '';

      expect(stock).toContain('Todavía no hay ofertas en este curso');
      expect(stock).not.toContain('publicaste');
    });

    it('tells a student the same in the list layout', () => {
      fixture.componentRef.setInput('view', 'list');
      fixture.componentRef.setInput('enterMode', true);
      const el = render(cohort(), empty);
      const stock = el.querySelector('.vit-stock')?.textContent ?? '';

      expect(stock).toContain('Todavía no hay ofertas en este curso');
      expect(stock).not.toContain('publicaste');
    });

    it('keeps inviting the professor to publish', () => {
      fixture.componentRef.setInput('enterMode', false);
      const el = render(cohort(), empty);
      const stock = el.querySelector('.vit-stock')?.textContent ?? '';

      expect(stock).toContain('Todavía no publicaste ofertas');
      expect(stock).not.toContain('en este curso');
    });

    it('counts the active offers for both the student and the professor', () => {
      for (const enterMode of [true, false]) {
        fixture.componentRef.setInput('enterMode', enterMode);
        const el = render(cohort(), { ...empty, activeOffers: 3 });
        const stock = el.querySelector('.vit-stock')?.textContent ?? '';

        expect(stock).toContain('3');
        expect(stock).toContain('ofertas activas');
        expect(stock).not.toContain('Todavía no');
      }
    });
  });

  it('summarizes active and paused offers and when it was updated', () => {
    const today = new Date();
    const iso = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-${String(today.getDate()).padStart(2, '0')}`;
    const el = render(cohort(), {
      courseId: 'c-1',
      activeOffers: 3,
      inactiveOffers: 2,
      lastUpdatedAt: iso,
    });

    expect(el.querySelector('.vit-stock')?.textContent).toContain('3 ofertas activas');
    expect(el.querySelector('.vit-stock')?.textContent).toContain('2 pausadas');
    expect(el.querySelector('.vit-stock')?.textContent).not.toContain('Actualizada');
    expect(el.querySelector('.vit-meta .vit-updated')?.textContent?.trim()).toBe('Actualizada hoy');
    expect(actionOf(el).text).toBe('Gestionar vitrina');
  });

  it('shows a dash when the summary is unavailable and keeps an empty block while it loads', () => {
    expect(render(cohort(), null).querySelector('.vit-stock')?.textContent).toContain('—');
    expect(render(cohort(), undefined).querySelector('.vit-stock')?.textContent?.trim()).toBe('');
  });

  describe('course progress', () => {
    function progressText(item: CourseCohortItem): string {
      return render(item).querySelector('.vit-progress-text')?.textContent?.trim() ?? '';
    }

    it('counts the days left of an ongoing cohort', () => {
      const el = render(cohort());

      expect(el.querySelector('.vit-meta .vit-progress-text')?.textContent).toContain(
        'En curso · faltan 91 días',
      );
    });

    it('announces the start date of a draft cohort', () => {
      expect(
        progressText(cohort({ status: 'DRAFT', startDate: '2027-03-01', endDate: '2027-07-31' })),
      ).toBe('Arranca el 01/03/2027');
    });

    it('formats the start date when the backend sends a datetime', () => {
      expect(
        progressText(
          cohort({
            status: 'DRAFT',
            startDate: '2027-03-01T00:00:00',
            endDate: '2027-07-31T00:00:00',
          }),
        ),
      ).toBe('Arranca el 01/03/2027');
    });

    it('says the course is over for an archived cohort', () => {
      expect(progressText(cohort({ status: 'ARCHIVED' }))).toBe('Cursada terminada');
    });
  });

  it('marks a cohort that cannot be managed as read-only and offers to view its vitrina', () => {
    for (const item of [
      cohort({ professorRole: CohortRole.ReadOnlyProfessor }),
      cohort({ status: 'ARCHIVED' }),
    ]) {
      const el = render(item);

      expect(el.querySelector('.vit-tags')?.textContent).toContain('Solo lectura');
      expect(actionOf(el)).toEqual({ text: 'Ver vitrina', describes: true });
      expect(el.querySelectorAll('a').length).toBe(1);
      expect(el.querySelector('.vit-name a')?.getAttribute('href')).toBe('/courses/c-1/market');
    }
  });

  it('ends the card with the action label and no button', () => {
    const el = render(cohort());

    expect(el.querySelector('.vit-foot .vit-action')).not.toBeNull();
    expect(el.querySelectorAll('button').length).toBe(0);
  });

  it('marks the list layout', () => {
    fixture.componentRef.setInput('view', 'list');
    const el = render(cohort());

    expect(el.querySelector('.vit-card')?.classList).toContain('is-list');
  });

  describe('student enter mode (A13–A16)', () => {
    it('shows the coin balance and makes the CTA a focusable link', () => {
      fixture.componentRef.setInput('enterMode', true);
      fixture.componentRef.setInput('balance', 420);
      const el = render(cohort({ settings: { color: '#3b82f6' } }));

      expect(el.querySelector('.vit-name a')).toBeNull();
      expect(el.querySelector('.vit-wallet')?.textContent).toContain('420 monedas');
      const cta = el.querySelector<HTMLAnchorElement>('.vit-foot a.vit-action');
      expect(cta?.getAttribute('href')).toBe('/courses/c-1/market');
      expect(cta?.textContent).toContain('Entrar a la tienda');
      expect(cta?.getAttribute('tabindex')).toBeNull();
      expect(cta?.getAttribute('aria-label')).toContain('Programación IV');
    });

    it('uses singular "moneda" when the student has exactly 1 coin', () => {
      fixture.componentRef.setInput('enterMode', true);
      fixture.componentRef.setInput('balance', 1);
      const el = render(cohort());

      expect(el.querySelector('.vit-wallet')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        '1 moneda',
      );
    });
  });
});
