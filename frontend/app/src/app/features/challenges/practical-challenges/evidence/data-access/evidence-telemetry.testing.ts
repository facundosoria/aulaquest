import { EvidenceTelemetry } from './evidence-telemetry.models';

/** Small complete server projection for chart and HTTP contract tests. */
export function telemetryFixture(): EvidenceTelemetry {
  const fromTs = '2026-10-01T10:00:00Z';
  const toTs = '2026-10-01T10:02:00Z';
  return {
    projectionVersion: '1',
    groupCatalogVersion: '1',
    generatedAt: toTs,
    snapshotAt: toTs,
    requestedRange: { fromTs, toTs },
    appliedRange: { fromTs, toTs },
    evidencePeriod: { fromTs, toTs },
    bucketSeconds: 60,
    buckets: [
      { fromTs, toTs: '2026-10-01T10:01:00Z', partial: false },
      { fromTs: '2026-10-01T10:01:00Z', toTs, partial: false },
    ],
    freshness: [],
    mayReceiveLateEvents: false,
    series: [
      {
        seriesId: 'FILE_CHANGED:CLIENT:AGENT',
        group: 'WORKSPACE',
        eventType: 'FILE_CHANGED',
        stream: 'CLIENT',
        origin: 'AGENT',
        outcome: null,
        unit: 'events',
        points: [{ bucketTs: fromTs, value: 3 }],
      },
    ],
    lanes: [],
    spans: [],
    markers: [],
    clockEpisodes: [],
  };
}
