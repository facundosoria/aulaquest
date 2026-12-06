import { EvidenceTelemetry } from './evidence-telemetry.models';
import { EvidenceTelemetrySeries } from './evidence-telemetry-chart';
import { EvidenceDrilldown } from './evidence-drilldown';

export interface EvidenceDistributionEntry {
  readonly eventType: string;
  readonly value: number;
  readonly share: number;
  readonly selection: EvidenceDrilldown;
}

export interface EvidenceSourceMeasure {
  readonly series: EvidenceTelemetrySeries;
  readonly value: number;
  readonly selection: EvidenceDrilldown;
}

/** Every persisted envelope belongs to exactly one slice. Ledger rows and diagnostics are not envelopes. */
export function evidenceDistribution(
  data: EvidenceTelemetry,
): readonly EvidenceDistributionEntry[] {
  const totals = new Map<string, number>();
  for (const series of (data.series ?? []).filter(series => series.unit === 'events')) {
    totals.set(series.eventType, (totals.get(series.eventType) ?? 0) + seriesTotal(series));
  }
  const total = [...totals.values()].reduce((sum, value) => sum + value, 0);
  return [...totals.entries()]
    .filter(([, value]) => value > 0)
    .sort(([a, av], [b, bv]) => bv - av || a.localeCompare(b))
    .map(([eventType, value]) => ({
      eventType,
      value,
      share: total > 0 ? value / total : 0,
      selection: { type: eventType, ...data.appliedRange },
    }));
}

/** These are separate source records, never a sum of runs or a fabricated number of questions. */
export function evidenceSourceMeasures(
  data: EvidenceTelemetry,
  eventTypes: readonly string[],
): readonly EvidenceSourceMeasure[] {
  return (data.series ?? [])
    .filter(
      series =>
        eventTypes.includes(series.eventType) && ['events', 'interactions'].includes(series.unit),
    )
    .map(series => ({
      series,
      value: seriesTotal(series),
      selection: evidenceSeriesSelection(series, data.appliedRange.fromTs, data.appliedRange.toTs),
    }));
}

export function evidenceTutorMeasures(data: EvidenceTelemetry): readonly EvidenceSourceMeasure[] {
  const ledger = (data.series ?? []).some(series => series.eventType === 'TUTOR_INTERACTION');
  return evidenceSourceMeasures(
    data,
    ledger ? ['TUTOR_INTERACTION'] : ['AI_REQUEST', 'AI_RESPONSE'],
  );
}

function seriesTotal(series: EvidenceTelemetrySeries): number {
  return series.points.reduce(
    (sum, point) => sum + (Number.isFinite(point.value) ? Math.max(0, point.value) : 0),
    0,
  );
}

export function evidenceSeriesSelection(
  series: EvidenceTelemetrySeries,
  fromTs: string,
  toTs: string,
): EvidenceDrilldown {
  return {
    type: series.eventType,
    fromTs,
    toTs,
    stream: series.stream,
    origin: series.origin,
    outcome: series.outcome,
  };
}

/** A carry-in span still selects its original record, not an invented event inside the visible interval. */
export function evidenceSpanSelection(span: EvidenceTelemetry['spans'][number]): EvidenceDrilldown {
  return span.sourceEventId
    ? { type: null, eventId: span.sourceEventId, sessionId: span.sessionId }
    : { type: null, sessionId: span.sessionId, fromTs: span.fromTs, toTs: span.toTs };
}
