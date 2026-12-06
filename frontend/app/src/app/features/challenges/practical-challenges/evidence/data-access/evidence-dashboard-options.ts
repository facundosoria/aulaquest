import type { EChartsOption } from 'echarts';

import { EvidenceDistributionEntry } from './evidence-dashboard';
import { EvidenceDrilldown } from './evidence-drilldown';
import { EvidenceGroup, evidenceEventGroup } from '../evidence-catalog';

/**
 * Identity colors only, from the process screen palette (declared by the evidence page), so the
 * ring agrees with the trail: the tutor is pink there and here, the workspace sky, executions
 * lime. The tutor is not an error, so no group wears the danger tone.
 */
export const EVIDENCE_GROUP_COLORS: Readonly<Record<EvidenceGroup, string>> = {
  connection: 'var(--evidence-orange)',
  workspace: 'var(--evidence-sky)',
  execution: 'var(--evidence-lime)',
  ai: 'var(--evidence-pink)',
  quality: 'var(--tpi-text-secondary)',
};

/** Every type inherits its catalog group's color. */
export function evidenceEventColor(type: string): string {
  return EVIDENCE_GROUP_COLORS[evidenceEventGroup(type)];
}

export interface EvidenceChartDatum {
  readonly name: string;
  readonly value: number;
  readonly color: string;
  readonly selection: EvidenceDrilldown;
  readonly tooltip: string;
}

/** Composition of recorded envelopes, not time spent, productivity or independent real-world actions. */
export function evidenceCompositionOptions(items: readonly EvidenceChartDatum[]): EChartsOption {
  return {
    animation: false,
    tooltip: {
      trigger: 'item',
      renderMode: 'richText',
      confine: true,
      enterable: false,
      transitionDuration: 0,
      backgroundColor: 'var(--tpi-surface)',
      borderColor: 'var(--tpi-border)',
      textStyle: { color: 'var(--tpi-text)' },
      formatter: (params: unknown): string => (params as { data: EvidenceChartDatum }).data.tooltip,
    },
    series: [
      {
        id: 'event-composition',
        type: 'pie',
        // ECharts' Doughnut Chart, retaining tooltip-only names and subtle type boundaries.
        radius: ['48%', '84%'],
        center: ['50%', '50%'],
        padAngle: 0,
        minAngle: 0,
        stillShowZeroSum: false,
        label: { show: false },
        labelLine: { show: false },
        emphasis: {
          scale: false,
          focus: 'none',
          label: { show: false },
          itemStyle: { opacity: 1 },
        },
        itemStyle: { borderRadius: 0, borderColor: 'var(--tpi-surface)', borderWidth: 1 },
        data: items.map(item => ({
          ...item,
          itemStyle: {
            color: item.color,
          },
          // Avoid ECharts' implicit color lifting, which cannot parse CSS color-mix values.
          emphasis: {
            itemStyle: {
              color: item.color,
              opacity: 1,
              borderColor: 'var(--tpi-text)',
              borderWidth: 2,
            },
          },
        })),
      },
    ],
  };
}

/** Static horizontal Bar Race-inspired ranking, with the category names on the axis. */
export function evidenceCompositionBarOptions(items: readonly EvidenceChartDatum[]): EChartsOption {
  // Stable ties retain catalog order; sorting must not mutate the shared doughnut/legend data.
  const ranked = [...items].sort((first, second) => second.value - first.value);
  return {
    animation: false,
    grid: { left: 8, right: 40, top: 8, bottom: 8, containLabel: true },
    tooltip: {
      trigger: 'item',
      renderMode: 'richText',
      confine: true,
      enterable: false,
      transitionDuration: 0,
      backgroundColor: 'var(--tpi-surface)',
      borderColor: 'var(--tpi-border)',
      textStyle: { color: 'var(--tpi-text)' },
      formatter: (params: unknown): string => (params as { data: EvidenceChartDatum }).data.tooltip,
    },
    xAxis: {
      type: 'value',
      min: 0,
      max: 'dataMax',
      show: false,
    },
    // Category names on the axis: each bar is identified by text, not only by its color.
    yAxis: {
      type: 'category',
      inverse: true,
      show: true,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: 'var(--tpi-text-secondary)' },
      data: ranked.map(item => item.name),
    },
    series: [
      {
        id: 'event-composition-bars',
        type: 'bar',
        barCategoryGap: '22%',
        barMaxWidth: 48,
        label: {
          show: true,
          position: 'right',
          distance: 8,
          color: 'var(--tpi-text)',
          fontWeight: 700,
          valueAnimation: false,
        },
        // Hover reveals the tooltip without dimming other bars or lifting their colors.
        emphasis: { disabled: true, focus: 'none' },
        data: ranked.map(item => ({
          ...item,
          itemStyle: { color: item.color },
        })),
      },
    ],
  };
}

export function evidenceDistributionTotal(items: readonly EvidenceDistributionEntry[]): number {
  return items.reduce((sum, item) => sum + item.value, 0);
}

export function evidenceSelectionFromPoint(data: unknown): EvidenceDrilldown | undefined {
  if (!data || typeof data !== 'object' || !('selection' in data)) return undefined;
  return (data as { selection: EvidenceDrilldown }).selection;
}
