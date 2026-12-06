import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ConfidenceLabel } from '../../evidence-panel.models';
import { EvidenceConfidenceBreakdownComponent } from './evidence-confidence-breakdown.component';

describe('EvidenceConfidenceBreakdownComponent', () => {
  let fixture: ComponentFixture<EvidenceConfidenceBreakdownComponent>;
  let component: EvidenceConfidenceBreakdownComponent;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EvidenceConfidenceBreakdownComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(EvidenceConfidenceBreakdownComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('confidenceCounts', { ATTESTED: 3, CORROBORATED: 1 });
    fixture.detectChanges();
  });

  it('counts the three labels even when one is missing, and sizes the bar by them', () => {
    expect(component.counts()).toEqual({ ATTESTED: 3, CORROBORATED: 1, CLIENT_REPORTED: 0 });
    expect(component.confidenceWidth('ATTESTED')).toBe('75%');
    expect(host.querySelectorAll('.summary__ckey').length).toBe(3);
  });

  it('toggles the filter on a card and off when that card is already active', () => {
    const emitted: (ConfidenceLabel | null)[] = [];
    component.confidenceFilterChanged.subscribe(label => emitted.push(label));

    host.querySelector<HTMLButtonElement>('.summary__ckey')?.click();
    fixture.componentRef.setInput('confidenceFilter', 'ATTESTED');
    fixture.detectChanges();
    host.querySelector<HTMLButtonElement>('.summary__ckey')?.click();

    expect(emitted).toEqual(['ATTESTED', null]);
  });
});
