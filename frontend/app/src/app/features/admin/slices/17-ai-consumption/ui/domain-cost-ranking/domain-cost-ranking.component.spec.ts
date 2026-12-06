import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { DomainConsumption } from '../../data-access/ai-consumption.models';
import { DomainCostRankingComponent } from './domain-cost-ranking.component';

function costItem(domain: DomainConsumption['domain'], costUsd: string): DomainConsumption {
  return {
    domain,
    calls: 10,
    tokensIn: 100,
    tokensOut: 50,
    costUsd,
    avgCostPerCallUsd: '0.1000',
    errors: 0,
    errorRatePct: '0.00',
  };
}

const SAMPLE_ITEMS: DomainConsumption[] = [
  costItem('agent', '40.0000'),
  costItem('tutor', '60.0000'),
];

describe('DomainCostRankingComponent', () => {
  let fixture: ComponentFixture<DomainCostRankingComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  /** Text of each hidden row: name, cost and share. */
  const rows = (): string[] =>
    Array.from(host().querySelectorAll('.legend li')).map(
      li => `${li.querySelector('.name')?.textContent} ${li.querySelector('.share')?.textContent}`,
    );

  function render(items: readonly DomainConsumption[]): void {
    fixture.componentRef.setInput('items', items);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DomainCostRankingComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(DomainCostRankingComponent);
  });

  it('lists the functions biggest first, each with its share written out', () => {
    render(SAMPLE_ITEMS);

    expect(rows()).toEqual(['Tutor 60 %', 'Asistente del cuaderno 40 %']);
  });

  it('draws the donut of the shares', () => {
    render(SAMPLE_ITEMS);

    expect(host().querySelector<HTMLElement>('.donut')?.style.background).toContain(
      'conic-gradient',
    );
  });

  it('lists the biggest three and folds the rest into "Otras", so the page fits', () => {
    render([
      costItem('tutor', '50.0000'),
      costItem('evaluator', '20.0000'),
      costItem('moderation', '10.0000'),
      costItem('generator', '8.0000'),
      costItem('agent', '6.0000'),
      costItem('rag', '4.0000'),
      costItem('platform', '2.0000'),
    ]);

    expect(rows().length).toBe(4);
    expect(rows()[3]).toBe('Otras 20 %');
  });

  it('adds together the entries that carry the same name instead of repeating it', () => {
    render([
      costItem('tutor', '90.0000'),
      costItem('brand_new' as DomainConsumption['domain'], '6.0000'),
      costItem('brand_new' as DomainConsumption['domain'], '4.0000'),
    ]);

    expect(rows()).toEqual(['Tutor 90 %', 'Otro dominio 10 %']);
  });

  it('keeps an unknown domain apart from the cost that is truly unattributed', () => {
    render([
      costItem('unattributed', '6.0000'),
      costItem('brand_new' as DomainConsumption['domain'], '4.0000'),
    ]);

    expect(rows()).toEqual(['Sin funcionalidad informada 60 %', 'Otro dominio 40 %']);
  });

  it('keeps every function, with its cost and share, in a list for screen readers', () => {
    render([
      costItem('tutor', '50.0000'),
      costItem('evaluator', '20.0000'),
      costItem('moderation', '10.0000'),
      costItem('generator', '8.0000'),
      costItem('agent', '6.0000'),
    ]);

    const texts = Array.from(host().querySelectorAll('.tpi-sr-only li')).map(li => li.textContent);
    expect(texts.length).toBe(5);
    expect(texts[3]).toBe('Generador teóricos: US$ 8,00 (8,51 %)');
  });

  it('names the block with a second-level heading', () => {
    render(SAMPLE_ITEMS);

    const heading = host().querySelector('[role="heading"]');
    expect(heading?.textContent).toContain('Participación en el costo');
    expect(heading?.getAttribute('aria-level')).toBe('2');
  });

  it('says where the figures come from and links to the table of features', () => {
    render(SAMPLE_ITEMS);

    expect(host().querySelector('.source')?.textContent).toContain('Costo registrado');
    expect(host().querySelector('a')?.getAttribute('href')).toBe('/admin/ai-consumption/domains');
  });

  it('link_withThePeriodOfTheFigures_opensTheTableOnThatPeriod', () => {
    // GIVEN the ranking of September, a closed month
    fixture.componentRef.setInput('period', { from: '2026-09-01', to: '2026-09-30' });

    // WHEN
    render(SAMPLE_ITEMS);

    // THEN the link carries the month instead of landing on the default last week
    expect(host().querySelector('a')?.getAttribute('href')).toBe(
      '/admin/ai-consumption/domains?from=2026-09-01&to=2026-09-30',
    );
  });

  it('shows the empty notice when all domain costs are zero', () => {
    render([costItem('tutor', '0.0000')]);

    expect(rows().length).toBe(0);
    expect(host().textContent).toContain('Sin costo en el período');
  });
});
