import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { DimensionRow } from '../../data-access/attempt-feedback.rules';
import { DimensionBreakdownComponent } from './dimension-breakdown.component';

const rows: readonly DimensionRow[] = [
  { dimension: 'CORRECTNESS', state: 'COMPLETED', subScore: 80, weight: 30, contribution: 24 },
  {
    dimension: 'STYLE',
    state: 'PENDING_SANDBOX',
    subScore: null,
    weight: null,
    contribution: null,
  },
];

describe('DimensionBreakdownComponent', () => {
  let fixture: ComponentFixture<DimensionBreakdownComponent>;
  let component: DimensionBreakdownComponent;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DimensionBreakdownComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(DimensionBreakdownComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('rows', rows);
    fixture.detectChanges();
  });

  it('shows the partial score of the completed dimension', () => {
    const view = component.views()[0];

    expect(view.score).toBe(80);
    expect(view.scoreText).toBe('80');
    expect(view.weightText).toBe('30 %');
    expect(view.contributionText).toBe('24');
    expect(view.stateKey).toBeNull();
    expect(host.querySelectorAll('generic-progress').length).toBe(1);
  });

  it('hides the score of a dimension the engine did not grade and explains the state', () => {
    const view = component.views()[1];

    expect(view.score).toBeNull();
    expect(view.scoreText).toBeNull();
    expect(view.weightText).toBeNull();
    expect(view.contributionText).toBeNull();
    expect(view.stateKey).toBe('practicalReview.dimensionState.PENDING_SANDBOX');
    expect(host.querySelectorAll('.state').length).toBe(1);
  });

  it('renders one item per dimension with its translated name', () => {
    expect(host.querySelectorAll('.dimension').length).toBe(2);
    expect(host.textContent).toContain('Correctitud');
    expect(host.textContent).toContain('Estilo');
  });

  it('hides the weight and contribution when the details are disabled', () => {
    fixture.componentRef.setInput('showWeightDetails', false);
    fixture.detectChanges();

    expect(host.textContent).not.toContain('Peso');
    expect(host.textContent).not.toContain('Aporte a la calidad');
  });
});
