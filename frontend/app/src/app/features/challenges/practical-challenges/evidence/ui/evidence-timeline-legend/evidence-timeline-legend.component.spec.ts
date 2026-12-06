import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { EvidenceTimelineLegendComponent } from './evidence-timeline-legend.component';

describe('EvidenceTimelineLegendComponent', () => {
  let fixture: ComponentFixture<EvidenceTimelineLegendComponent>;
  let host: HTMLElement;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EvidenceTimelineLegendComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(EvidenceTimelineLegendComponent);
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);
    fixture.detectChanges();
  });

  it('explains the three confidence marks and the two gap bands', () => {
    const entries = host.querySelectorAll('.timeline__legend span');

    expect(entries.length).toBe(5);
    expect(entries[0].textContent).toContain(i18n.t('evidencePanel.confidence.labels.attested'));
    expect(entries[1].textContent).toContain(
      i18n.t('evidencePanel.confidence.labels.corroborated'),
    );
    expect(entries[2].textContent).toContain(
      i18n.t('evidencePanel.confidence.labels.clientReported'),
    );
    expect(entries[3].textContent).toContain(i18n.t('evidencePanel.timeline.gapBreak'));
    expect(entries[4].textContent).toContain(i18n.t('evidencePanel.timeline.gapUnexplained'));
  });

  it('renders each mark with the class that carries its meaning', () => {
    expect(host.querySelector('.timeline__legend-mark--server')).not.toBeNull();
    expect(host.querySelector('.timeline__legend-mark--match')).not.toBeNull();
    expect(host.querySelector('.timeline__legend-swatch--break')).not.toBeNull();
    expect(host.querySelector('.timeline__legend-swatch--unexplained')).not.toBeNull();
  });
});
