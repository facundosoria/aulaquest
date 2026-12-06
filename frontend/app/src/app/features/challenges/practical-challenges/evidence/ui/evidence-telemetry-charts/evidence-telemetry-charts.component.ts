import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericDisclosure,
  GenericSegmented,
  GenericTimeChart,
  GenericTimeChartSelection,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';

import { evidenceDistribution } from '../../data-access/evidence-dashboard';
import {
  evidenceEventColor,
  evidenceCompositionOptions,
  evidenceCompositionBarOptions,
  evidenceDistributionTotal,
  evidenceSelectionFromPoint,
  EVIDENCE_GROUP_COLORS,
  EvidenceChartDatum,
} from '../../data-access/evidence-dashboard-options';
import { EvidenceDrilldown } from '../../data-access/evidence-drilldown';
import { EvidenceTelemetry } from '../../data-access/evidence-telemetry.models';
import { EVIDENCE_GROUPS, evidenceEventGroup, evidenceEventText } from '../../evidence-catalog';
import { EvidenceEventHelpComponent } from '../evidence-event-help/evidence-event-help.component';

/** Different questions get different visual forms; the existing chronology remains the temporal view. */
@Component({
  selector: 'app-evidence-telemetry-charts',
  imports: [
    GenericButtonStyle,
    GenericDisclosure,
    GenericSegmented,
    GenericTimeChart,
    EvidenceEventHelpComponent,
    TPipe,
  ],
  templateUrl: './evidence-telemetry-charts.component.html',
  styleUrl: './evidence-telemetry-charts.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceTelemetryChartsComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  readonly data = input.required<EvidenceTelemetry>();
  readonly compact = input(false);
  readonly recordsSelected = output<EvidenceDrilldown>();
  readonly distribution = computed(() => evidenceDistribution(this.data()));
  readonly total = computed(() => evidenceDistributionTotal(this.distribution()));
  readonly chartView = signal('pie');
  readonly barHeight = computed(() => Math.max(320, this.chartData().length * 32 + 16));
  readonly viewOptions = computed(() => {
    this.i18n.lang();
    return ['pie', 'bar'].map(value => ({
      value,
      label: this.i18n.t(`evidencePanel.dashboardV2.views.${value}`),
    }));
  });
  readonly chartData = computed(() => {
    this.i18n.lang();
    return [...this.distribution()]
      .sort(
        (a, b) =>
          EVIDENCE_GROUPS.indexOf(evidenceEventGroup(a.eventType)) -
            EVIDENCE_GROUPS.indexOf(evidenceEventGroup(b.eventType)) ||
          this.eventLabel(a.eventType).localeCompare(
            this.eventLabel(b.eventType),
            this.i18n.locale(),
          ),
      )
      .map((item): EvidenceChartDatum => {
        const name = this.eventLabel(item.eventType);
        return {
          ...item,
          name,
          color: evidenceEventColor(item.eventType),
          tooltip: `${name}\n${this.number(item.value)} ${this.i18n.t('evidencePanel.dashboardV2.records')} · ${this.percent(item.share)}`,
        };
      });
  });
  readonly compositionOptions = computed(() =>
    this.chartView() === 'bar'
      ? evidenceCompositionBarOptions(this.chartData())
      : evidenceCompositionOptions(this.chartData()),
  );
  readonly groups = computed(() =>
    EVIDENCE_GROUPS.map(group => ({
      id: group,
      name: this.i18n.t(`evidencePanel.catalog.groups.${group}`),
      color: EVIDENCE_GROUP_COLORS[group],
      items: this.chartData().filter(
        item => evidenceEventGroup(item.selection.type ?? '') === group,
      ),
    })).filter(group => group.items.length),
  );

  groupTotal(items: readonly EvidenceChartDatum[]): number {
    return items.reduce((sum, item) => sum + item.value, 0);
  }
  groupSummary(items: readonly EvidenceChartDatum[]): string {
    const key = items.length === 1 ? 'groupSummaryOne' : 'groupSummary';
    return this.i18n.t(`evidencePanel.dashboardV2.${key}`, {
      count: items.length,
      percent: this.percent(this.groupTotal(items) / this.total()),
    });
  }

  eventLabel(type: string): string {
    const key = `evidencePanel.dashboardV2.types.${type}`;
    return this.i18n.has(key) ? this.i18n.t(key) : evidenceEventText(this.i18n, type);
  }
  number(value: number): string {
    return this.regionalFormat.number(value);
  }
  percent(value: number): string {
    return new Intl.NumberFormat(this.i18n.locale(), {
      style: 'percent',
      maximumFractionDigits: 1,
    }).format(value);
  }
  share(item: EvidenceChartDatum): string {
    return this.percent(this.total() > 0 ? item.value / this.total() : 0);
  }
  recordAction(item: EvidenceChartDatum): string {
    return this.i18n.t('evidencePanel.dashboardV2.selectType', {
      type: item.name,
      count: this.number(item.value),
      percent: this.share(item),
    });
  }
  select(selection: EvidenceDrilldown): void {
    this.recordsSelected.emit(selection);
  }
  selectPoint(point: GenericTimeChartSelection): void {
    const selection = evidenceSelectionFromPoint(point.data);
    if (selection) this.select(selection);
  }
}
