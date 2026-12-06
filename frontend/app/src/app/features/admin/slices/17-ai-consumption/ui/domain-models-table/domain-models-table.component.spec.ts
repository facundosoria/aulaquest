import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { ModelConsumption } from '../../data-access/ai-consumption.models';
import { DomainModelsTableComponent } from './domain-models-table.component';

const SAMPLE_MODELS: ModelConsumption[] = [
  {
    providerKey: 'openai',
    model: 'gpt-4o',
    calls: 1200,
    tokensIn: 45000,
    tokensOut: 18000,
    costUsd: '55.0000',
    errors: 0,
  },
  {
    providerKey: 'anthropic',
    model: 'claude-3-5-sonnet',
    calls: 300,
    tokensIn: 5000,
    tokensOut: 2000,
    costUsd: '5.0000',
    errors: 1,
  },
];

describe('DomainModelsTableComponent', () => {
  let fixture: ComponentFixture<DomainModelsTableComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DomainModelsTableComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(DomainModelsTableComponent);
  });

  it('renders a row for each model with formatted values', () => {
    fixture.componentRef.setInput('models', SAMPLE_MODELS);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const rows = host.querySelectorAll('.row:not(.head)');
    expect(rows.length).toBe(2);

    expect(rows[0].textContent).toContain('openai');
    expect(rows[0].textContent).toContain('gpt-4o');
    expect(rows[0].textContent).toContain('US$ 55,00');

    expect(rows[1].textContent).toContain('anthropic');
    expect(rows[1].textContent).toContain('claude-3-5-sonnet');
    expect(rows[1].textContent).toContain('US$ 5,00');
  });

  it('shows empty message when no models are reported', () => {
    fixture.componentRef.setInput('models', []);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.card')).toBeNull();
    expect(host.textContent).toContain('No hay modelos registrados');
  });
});
