import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { GenericTimeChart } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { EvidenceDrilldown } from '../../data-access/evidence-drilldown';
import {
  EVIDENCE_GROUP_COLORS,
  evidenceEventColor,
} from '../../data-access/evidence-dashboard-options';
import { telemetryFixture } from '../../data-access/evidence-telemetry.testing';
import { EvidenceTelemetryChartsComponent } from './evidence-telemetry-charts.component';
import { EvidenceTimeChartStub } from './evidence-time-chart.testing';

/** Composition surface: one doughnut/bar over recorded envelopes plus expandable groups. */
describe('EvidenceTelemetryChartsComponent', () => {
  let fixture: ComponentFixture<EvidenceTelemetryChartsComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.overrideComponent(EvidenceTelemetryChartsComponent, {
      remove: { imports: [GenericTimeChart] },
      add: { imports: [EvidenceTimeChartStub] },
    });
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe(): void {
          /* Renderer lifecycle is tested in the kit. */
        }
        unobserve(): void {
          /* Shared observations are not retained. */
        }
        disconnect(): void {
          /* Renderer lifecycle is tested in the kit. */
        }
      },
    );
    TestBed.configureTestingModule({
      imports: [EvidenceTelemetryChartsComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceTelemetryChartsComponent);
    fixture.componentRef.setInput('data', telemetryFixture());
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
  });

  it('renders one composition chart and the expandable groups, never chart pagination', () => {
    expect(root().querySelectorAll('.composition generic-time-chart').length).toBe(1);
    expect(root().querySelector('generic-pagination')).toBeNull();
    expect(root().querySelectorAll('.event-group').length).toBe(
      fixture.componentInstance.groups().length,
    );
    expect(root().textContent).toContain('Distribución de eventos');
    expect(root().textContent).not.toContain('evidencePanel.');
  });

  it('maps each recorded type to its localized name, group color and tooltip', () => {
    const component = fixture.componentInstance;
    const [datum] = component.chartData();
    expect(component.distribution().length).toBe(1);
    expect(component.total()).toBe(3);
    expect(datum.selection.type).toBe('FILE_CHANGED');
    expect(datum.color).toBe(evidenceEventColor('FILE_CHANGED'));
    expect(datum.color).toBe(EVIDENCE_GROUP_COLORS.workspace);
    expect(datum.name).not.toContain('FILE_CHANGED');
    expect(datum.tooltip).toContain(datum.name);
    expect(datum.tooltip).toContain('3');
    expect(datum.tooltip).toContain('100');
  });

  it('retains compact named group disclosures and exact event actions', () => {
    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    expect(root().querySelectorAll('.overview-group generic-disclosure').length).toBe(
      fixture.componentInstance.groups().length,
    );
    expect(root().querySelector('.overview-group')?.textContent).toContain(
      fixture.componentInstance.groups()[0].name,
    );
    expect(root().querySelector('.composition-compact')).not.toBeNull();
    const selected = vi.fn();
    fixture.componentInstance.recordsSelected.subscribe(selected);
    root().querySelector<HTMLButtonElement>('.overview-event-mix button')!.click();
    expect(selected).toHaveBeenCalledWith(fixture.componentInstance.chartData()[0].selection);
  });

  it('switches between a plain doughnut and a static descending bar ranking', () => {
    const component = fixture.componentInstance;
    const pie = component.compositionOptions();
    expect((pie.series as { type: string }[])[0].type).toBe('pie');
    expect((pie.series as { label: { show: boolean } }[])[0].label.show).toBe(false);

    component.chartView.set('bar');
    fixture.detectChanges();
    const bar = component.compositionOptions();
    expect((bar.series as { type: string }[])[0].type).toBe('bar');
    expect(component.barHeight()).toBeGreaterThanOrEqual(320);
  });

  it('summarizes groups and names each selection action readably', () => {
    const component = fixture.componentInstance;
    const [group] = component.groups();
    expect(component.groupTotal(group.items)).toBe(3);
    expect(component.groupSummary(group.items)).not.toContain('evidencePanel.');
    const [datum] = group.items;
    expect(component.share(datum)).toContain('100');
    expect(component.recordAction(datum)).toContain(datum.name);
    expect(component.recordAction(datum)).not.toContain('evidencePanel.');
  });

  it('emits the exact selection from points and accessible controls', () => {
    const component = fixture.componentInstance;
    const selected: EvidenceDrilldown[] = [];
    component.recordsSelected.subscribe(selection => selected.push(selection));
    const selection = component.chartData()[0].selection;

    component.select(selection);
    component.selectPoint({ seriesId: 'composition', dataIndex: 0, data: { selection } });
    component.selectPoint({ seriesId: 'composition', dataIndex: 0, data: null });

    expect(selected[0]).toEqual(selection);
    expect(selected[1]).toEqual(selection);
    expect(selected.length).toBe(2);
  });

  it('renders an empty distribution without inventing categories', () => {
    fixture.componentRef.setInput('data', { ...telemetryFixture(), series: [] });
    fixture.detectChanges();
    expect(root().querySelector('.composition generic-time-chart')).toBeNull();
    expect(root().textContent).not.toContain('evidencePanel.');
  });
});
