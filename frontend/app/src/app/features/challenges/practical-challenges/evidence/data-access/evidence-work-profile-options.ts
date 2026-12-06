import type { EChartsOption } from 'echarts';

import type { CodePoint, ExternalInsertion } from './evidence-work-profile';

/** The words the chart prints, already translated, so the options stay free of the i18n service. */
export interface WorkProfileLabels {
  readonly lines: string;
  readonly paste: string;
  readonly insertion: string;
  /** Hour and minute of an instant, in the regional format of the user. */
  readonly time: (atMs: number) => string;
}

const MIN_BUBBLE = 12;
const MAX_BUBBLE = 44;

/**
 * The code of the attempt as an area that grows over time. Each paste and each block inserted at once is a
 * bubble on the area, as big as the lines it brought, so a single huge paste stands out from the typing. The
 * marks are also listed as text under the chart, so nothing is readable by color alone. The absences from the
 * app are not drawn: each one is a row of the process.
 */
export function workProfileOptions(
  points: readonly CodePoint[],
  insertions: readonly ExternalInsertion[],
  labels: WorkProfileLabels,
): EChartsOption {
  const instants = lastPerInstant(points);
  const biggest = Math.max(1, ...insertions.map(mark => mark.lines ?? 0));
  return {
    animation: false,
    grid: { left: 8, right: 24, top: 24, bottom: 8, containLabel: true },
    tooltip: {
      trigger: 'axis',
      confine: true,
      formatter: (params: unknown): string => {
        const first = (Array.isArray(params) ? params[0] : params) as { value: number[] };
        const point = instants[Math.round(first.value[0])];
        return point ? `${clock(point.atMs, labels.time)}<br/>${labels.lines}: ${point.lines}` : '';
      },
      backgroundColor: 'var(--tpi-surface)',
      borderColor: 'var(--tpi-border)',
      textStyle: { color: 'var(--tpi-text)' },
    },
    // The horizontal axis follows the order of the changes, not the clock: a long pause takes no room and a
    // block that arrives at once is a steep climb. The time of each change is on the labels and the tooltip.
    xAxis: {
      type: 'value',
      min: 0,
      max: Math.max(1, instants.length - 1),
      minInterval: 1,
      axisLine: { show: false },
      axisTick: { show: false },
      splitLine: { show: false },
      axisLabel: {
        color: 'var(--tpi-text-secondary)',
        formatter: (value: number) => clock(instants[Math.round(value)]?.atMs, labels.time),
      },
    },
    yAxis: {
      type: 'value',
      min: 0,
      name: labels.lines,
      nameTextStyle: { color: 'var(--tpi-text-secondary)', align: 'left' },
      axisLabel: { color: 'var(--tpi-text-secondary)' },
      splitLine: { lineStyle: { color: 'var(--tpi-border)', type: 'dashed', opacity: 0.5 } },
    },
    series: [
      {
        id: 'work-profile-code',
        name: labels.lines,
        type: 'line',
        smooth: 0.2,
        showSymbol: false,
        lineStyle: { width: 2.5, color: 'var(--evidence-sky)' },
        areaStyle: { color: 'var(--evidence-sky)', opacity: 0.18 },
        emphasis: { focus: 'series' },
        data: instants.map((point, index) => ({
          value: [index, point.lines],
          eventId: point.eventId,
        })),
      },
      {
        id: 'work-profile-insertions',
        type: 'scatter',
        name: labels.paste,
        itemStyle: {
          color: 'var(--evidence-pink)',
          opacity: 0.85,
          borderColor: 'var(--tpi-surface)',
          borderWidth: 2,
        },
        data: insertions.map(mark => ({
          value: [indexAt(instants, mark.atMs), linesAt(instants, mark.atMs)],
          eventId: mark.eventId,
          name: mark.type === 'EDITOR_PASTE' ? labels.paste : labels.insertion,
          symbolSize: MIN_BUBBLE + ((MAX_BUBBLE - MIN_BUBBLE) * (mark.lines ?? 0)) / biggest,
        })),
      },
    ],
  };
}

/** Index of the last point at or before an instant, or the first one. */
function indexAt(points: readonly CodePoint[], atMs: number): number {
  let index = 0;
  points.forEach((point, position) => {
    if (point.atMs <= atMs) index = position;
  });
  return index;
}

/** The line count at an instant: the last point at or before it, or the first one. */
function linesAt(points: readonly CodePoint[], atMs: number): number {
  return points[indexAt(points, atMs)]?.lines ?? 0;
}

/** Hour and minute of an instant, for an axis label or the tooltip. */
function clock(atMs: number | undefined, time: (atMs: number) => string): string {
  return atMs === undefined ? '' : time(atMs);
}

/** One point per instant, the last of each: edits in the same millisecond would stack in the tooltip. */
function lastPerInstant(points: readonly CodePoint[]): readonly CodePoint[] {
  return points.filter((point, index) => points[index + 1]?.atMs !== point.atMs);
}
