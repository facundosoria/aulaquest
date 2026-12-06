import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { DomainConsumption } from '../../data-access/ai-consumption.models';
import { DomainsRankingCardsComponent } from './domains-ranking-cards.component';

const SAMPLE_ITEMS: DomainConsumption[] = [
  {
    domain: 'tutor',
    calls: 1500,
    tokensIn: 50000,
    tokensOut: 20000,
    costUsd: '60.0000',
    avgCostPerCallUsd: '0.0400',
    errors: 0,
    errorRatePct: '0.00',
  },
  {
    domain: 'rag',
    calls: 300,
    tokensIn: 10000,
    tokensOut: 5000,
    costUsd: '15.0000',
    avgCostPerCallUsd: '0.0500',
    errors: 1,
    errorRatePct: '0.33',
  },
];

describe('DomainsRankingCardsComponent', () => {
  let fixture: ComponentFixture<DomainsRankingCardsComponent>;
  let component: DomainsRankingCardsComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DomainsRankingCardsComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(DomainsRankingCardsComponent);
    component = fixture.componentInstance;
  });

  it('renders a card for each domain with formatted metrics', () => {
    fixture.componentRef.setInput('items', SAMPLE_ITEMS);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const cards = host.querySelectorAll('generic-card');
    expect(cards.length).toBe(2);

    expect(cards[0].textContent).toContain('Tutor');
    expect(cards[0].textContent).toContain('US$ 60,00');
    expect(cards[1].textContent).toContain('Búsqueda en el material');
    expect(cards[1].textContent).toContain('US$ 15,00');
  });

  it('emits detailRequested when clicking the detail button', () => {
    fixture.componentRef.setInput('items', SAMPLE_ITEMS);
    fixture.detectChanges();

    let emitted: string | undefined;
    component.detailRequested.subscribe(domain => {
      emitted = domain;
    });

    const host = fixture.nativeElement as HTMLElement;
    const btn = host.querySelector<HTMLElement>('footer generic-button button');
    btn?.click();

    expect(emitted).toBe('tutor');
  });
});
