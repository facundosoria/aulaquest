import { EvidenceTelemetry } from './evidence-telemetry.models';

export type EvidenceTelemetrySeries = EvidenceTelemetry['series'][number];

export interface EvidenceTelemetryChartBucket {
  readonly fromTs: string;
  readonly toTs: string;
  readonly partial: boolean;
  readonly value: number | null;
}

export function isCountSeries(series: EvidenceTelemetrySeries): boolean {
  return ['events', 'interactions', 'batches'].includes(series.unit);
}

/** Align with the server grid, including clipped first buckets. Never interpolate diagnostics. */
export function evidenceTelemetryChartBuckets(
  data: EvidenceTelemetry,
  series: EvidenceTelemetrySeries,
): readonly EvidenceTelemetryChartBucket[] {
  const width = data.bucketSeconds * 1000;
  const points = new Map(series.points.map(point => [Date.parse(point.bucketTs), point.value]));
  return data.buckets.map(bucket => {
    const gridStart = Math.floor(Date.parse(bucket.fromTs) / width) * width;
    const value = points.get(gridStart);
    return {
      ...bucket,
      // The backend contract defines omitted COUNT buckets as zero for this series only.
      value:
        value !== undefined && Number.isFinite(value) ? value : isCountSeries(series) ? 0 : null,
    };
  });
}
