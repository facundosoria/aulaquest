import { InjectionToken } from '@angular/core';

export interface EvidenceTelemetryQuery {
  readonly fromTs: string;
  readonly toTs: string;
  readonly bucketSeconds: number;
}

/** Strict UTC calendar instants; invalid drafts never replace the applied range. */
export function isEvidenceTelemetryRange(fromTs: string, toTs: string): boolean {
  const valid = (value: string): boolean => {
    const parsed = Date.parse(value);
    return (
      /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?Z$/.test(value) &&
      Number.isFinite(parsed) &&
      new Date(parsed).toISOString().slice(0, 19) === value.slice(0, 19)
    );
  };
  const difference = Date.parse(toTs) - Date.parse(fromTs);
  return valid(fromTs) && valid(toTs) && difference > 0 && difference <= 86_400_000;
}

/** Leave room for partial first/last buckets within the API's 500-bucket limit. */
export function evidenceTelemetryBucketSeconds(fromTs: string, toTs: string): number {
  const duration = Date.parse(toTs) - Date.parse(fromTs);
  return (
    [60, 120, 300, 600].find(
      (seconds): boolean => Math.ceil(duration / (seconds * 1000)) + 1 <= 500,
    ) ?? 600
  );
}

/** Query params are not case-converted by the shared response/body interceptor. */
export function evidenceTelemetryParams(
  query: EvidenceTelemetryQuery,
): Record<string, string | number> {
  return { from_ts: query.fromTs, to_ts: query.toTs, bucket_seconds: query.bucketSeconds };
}

export const EVIDENCE_UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Native charts use the ordinary authorized evidence API, never a Grafana session. */
export const EVIDENCE_TELEMETRY_CONFIG = new InjectionToken<{ readonly enabled: boolean }>(
  'Evidence telemetry configuration',
  { providedIn: 'root', factory: (): { readonly enabled: boolean } => ({ enabled: true }) },
);
