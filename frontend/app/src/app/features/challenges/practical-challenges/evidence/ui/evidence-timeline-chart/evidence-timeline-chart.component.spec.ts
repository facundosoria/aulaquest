import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  EvidenceTimelineChartComponent,
  TimelineChartDot,
  TimelineChartGapBand,
} from './evidence-timeline-chart.component';

const DOT: TimelineChartDot = {
  key: 'e1',
  rowIndex: 0,
  position: 0,
  label: '1',
  confidence: 'ATTESTED',
  selected: true,
  highlighted: false,
  ariaLabel: 'Evento 1',
};

const GAP: TimelineChartGapBand = {
  key: 'g1',
  rowIndex: 1,
  label: 'Sin explicación',
  shortLabel: 'Hueco',
  ariaLabel: 'Hueco sin explicación',
  unexplained: true,
  position: 40,
  width: 20,
};

describe('EvidenceTimelineChartComponent', () => {
  let fixture: ComponentFixture<EvidenceTimelineChartComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EvidenceTimelineChartComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(EvidenceTimelineChartComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('ticks', [
      { key: 't0', position: 0, label: '10:00', edge: 'start' },
    ]);
    fixture.componentRef.setInput('sessionBands', [
      { key: 's1', label: 'Sesión s1', position: 0, width: 100 },
    ]);
    fixture.componentRef.setInput('gapBands', [GAP]);
    fixture.componentRef.setInput('dots', [DOT]);
    fixture.componentRef.setInput('trackWidth', 672);
    fixture.detectChanges();
  });

  it('draws the lanes at their positions and marks the confidence of each dot', () => {
    expect(host.querySelector<HTMLElement>('.timeline__chart')?.style.width).toBe('672px');
    expect(host.querySelector('.timeline__band')?.textContent).toContain('Sesión s1');
    expect(host.querySelector('.timeline__gap-band--unexplained')).not.toBeNull();
    const dot = host.querySelector('.timeline__dot');
    expect(dot?.getAttribute('aria-current')).toBe('true');
    expect(dot?.querySelector('.timeline__dot-mark--attested')).not.toBeNull();
  });

  it('asks for the row of the dot or gap that was clicked', () => {
    const requested: number[] = [];
    fixture.componentInstance.rowRequested.subscribe(row => requested.push(row));

    host.querySelector<HTMLButtonElement>('.timeline__dot')?.click();
    host.querySelector<HTMLButtonElement>('.timeline__gap-band')?.click();

    expect(requested).toEqual([0, 1]);
  });
});
