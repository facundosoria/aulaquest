import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GenericTimeChart } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { telemetryFixture } from '../../data-access/evidence-telemetry.testing';
import { EvidenceTelemetryChartsComponent } from './evidence-telemetry-charts.component';
import { EvidenceTimeChartStub } from './evidence-time-chart.testing';
import { disclosureToggle } from '../../../../../../testing/disclosure.testing';

describe('Evidence distribution group presentation', () => {
  let fixture: ComponentFixture<EvidenceTelemetryChartsComponent>;

  beforeEach(() => {
    TestBed.overrideComponent(EvidenceTelemetryChartsComponent, {
      remove: { imports: [GenericTimeChart] },
      add: { imports: [EvidenceTimeChartStub] },
    });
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
  });

  it('uses each group color on its leading border instead of a separate dot in both views', () => {
    const component = fixture.componentInstance;
    for (const view of ['pie', 'bar']) {
      component.chartView.set(view);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const groups = root.querySelectorAll<HTMLElement>('.event-group');
      expect(groups.length).toBe(component.groups().length);
      expect(root.querySelector('.event-group__swatch')).toBeNull();
      groups.forEach((group, index) => {
        expect(group.style.getPropertyValue('border-inline-start-color')).toBe(
          component.groups()[index].color,
        );
        expect(disclosureToggle(group)?.textContent).toContain(component.groups()[index].name);
      });
    }
  });
});
