import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { MonthConsumption } from '../../data-access/ai-consumption.models';
import { MonthMetricsComponent } from './month-metrics.component';

const MONTH: MonthConsumption = {
  month: '2026-10',
  costUsd: '16.7500',
  calls: 12345,
  tokensIn: 1234567,
  tokensOut: 89012,
  ceilingUsd: '50.0000',
  ceilingUsedPct: '33.50',
  projectedCloseUsd: '33.1000',
  isPartial: true,
};

describe('MonthMetricsComponent', () => {
  let fixture: ComponentFixture<MonthMetricsComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [MonthMetricsComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(MonthMetricsComponent);
  });

  function render(month: MonthConsumption = MONTH): void {
    fixture.componentRef.setInput('month', month);
    fixture.detectChanges();
  }

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const stats = (): HTMLElement[] => Array.from(element().querySelectorAll('ul.stats li'));
  const statNamed = (label: string): { value: () => string; hint: () => string } | undefined => {
    const item = stats().find(li => li.querySelector('.k')?.textContent?.trim() === label);
    const text = (selector: string): string =>
      item?.querySelector(selector)?.textContent?.trim() ?? '';
    return item && { value: () => text('.v'), hint: () => text('.hint') };
  };

  it('says which month the data belongs to', () => {
    // GIVEN the month the service measured
    // WHEN
    render();

    // THEN
    expect(element().textContent).toContain('Datos de Octubre de 2026');
  });

  it('titles the block with a second-level heading and keeps the stats a list', () => {
    // GIVEN the month the service measured
    // WHEN the block renders
    render();

    // THEN the heading keeps the order of the page, and the list keeps its role without bullets
    const heading = element().querySelector('[role="heading"]');
    expect(heading?.textContent).toContain('Datos de Octubre de 2026');
    expect(heading?.getAttribute('aria-level')).toBe('2');
    expect(element().querySelector('ul.stats')?.getAttribute('role')).toBe('list');
  });

  it('shows the calls and the tokens grouped by the language of the user', () => {
    // GIVEN
    // WHEN
    render();

    // THEN
    expect(statNamed('Llamadas')?.value()).toBe('12.345');
    expect(statNamed('Tokens de entrada')?.value()).toBe('1.234.567');
    expect(statNamed('Tokens de salida')?.value()).toBe('89.012');
  });

  it('marks the current month as partial and shows its linear projection', () => {
    // GIVEN a month that has not ended
    // WHEN
    render();

    // THEN
    expect(element().textContent).toContain('Mes en curso (parcial)');
    expect(statNamed('Proyección de cierre')?.value()).toBe('US$ 33,10');
    expect(statNamed('Proyección de cierre')?.hint()).toBe(
      'Estimación lineal hasta el fin de mes.',
    );
    // The hint is visible text, not a tooltip a keyboard or a screen reader cannot reach
    expect(stats().some(li => li.hasAttribute('title'))).toBe(false);
    expect(stats().length).toBe(4);
  });

  it('marks a past month as closed and leaves its projection out, since it is the cost itself', () => {
    // GIVEN a month that already ended
    // WHEN
    render({ ...MONTH, isPartial: false, projectedCloseUsd: MONTH.costUsd });

    // THEN
    expect(element().textContent).toContain('Mes cerrado');
    expect(element().textContent).not.toContain('Mes en curso');
    expect(statNamed('Proyección de cierre')).toBeUndefined();
    expect(stats().length).toBe(3);
  });

  describe('columns by the width of the block', () => {
    /**
     * The rules of one container query of the component's stylesheet. jsdom does not evaluate
     * container queries, so the layout is checked where it is written: in the style the component
     * ships.
     *
     * @param maxWidth the `max-width` of the container query.
     * @returns the text between the braces of that query.
     */
    function containerRules(maxWidth: string): string {
      const css = Array.from(document.head.querySelectorAll('style'))
        .map(style => style.textContent ?? '')
        .find(text => text.includes('.stats.closed'));
      const opening = `@container (max-width: ${maxWidth})`;
      const start = css?.indexOf(opening) ?? -1;
      if (!css || start < 0) {
        throw new Error(`The stylesheet has no "${opening}" query`);
      }
      let depth = 0;
      for (let at = css.indexOf('{', start); at < css.length; at++) {
        depth += css[at] === '{' ? 1 : css[at] === '}' ? -1 : 0;
        if (depth === 0) {
          return css.slice(css.indexOf('{', start) + 1, at);
        }
      }
      throw new Error(`The "${opening}" query is not closed`);
    }

    /**
     * The `grid-template-columns` a selector gets inside a block of rules.
     *
     * @param rules the text of a container query.
     * @param selector the selector, as written in the stylesheet.
     * @returns the columns, or `undefined` when the selector has no rule there.
     */
    function columnsOf(rules: string, selector: string): string | undefined {
      const escaped = selector.replace(/\./g, '\\.');
      const rule = new RegExp(`${escaped}(?:\\[[^\\]]*\\])*\\s*\\{([^}]*)\\}`).exec(rules);
      return /grid-template-columns:\s*([^;]+)/.exec(rule?.[1] ?? '')?.[1].trim();
    }

    it('keeps the three figures of a closed month in a row at 36 rem, where two columns leave one alone', () => {
      // GIVEN a closed month, which draws three figures
      render({ ...MONTH, isPartial: false, projectedCloseUsd: MONTH.costUsd });

      // WHEN the block is 36 rem wide or less
      const rules = containerRules('36rem');

      // THEN the closed month keeps three columns, and the open one takes two rows of two
      expect(element().querySelector('ul.stats')?.classList.contains('closed')).toBe(true);
      expect(columnsOf(rules, '.stats.closed')).toBe('repeat(3, minmax(0, 1fr))');
      expect(columnsOf(rules, '.stats')).toBe('repeat(2, minmax(0, 1fr))');
    });

    it('keeps one column for every figure at 24 rem, closed month included', () => {
      // GIVEN the narrowest block
      render({ ...MONTH, isPartial: false, projectedCloseUsd: MONTH.costUsd });

      // WHEN
      const rules = containerRules('24rem');

      // THEN
      expect(columnsOf(rules, '.stats')).toBe('minmax(0, 1fr)');
      expect(columnsOf(rules, '.stats.closed')).toBe('minmax(0, 1fr)');
    });
  });

  it('has its help beside the heading, out of the heading itself', () => {
    // GIVEN / WHEN
    render();

    // THEN
    const button = element().querySelector<HTMLButtonElement>(
      'app-help-hint button[aria-haspopup]',
    );
    expect(button?.getAttribute('aria-label')).toBe('Ayuda: Datos del mes');
    expect(button?.closest("h1, h2, h3, [role='heading']")).toBeNull();
  });
});
