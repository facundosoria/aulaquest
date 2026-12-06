import {
  evidenceDistribution,
  evidenceSeriesSelection,
  evidenceSourceMeasures,
  evidenceSpanSelection,
  evidenceTutorMeasures,
} from './evidence-dashboard';
import { EvidenceTelemetry } from './evidence-telemetry.models';

const fromTs = '2026-10-01T10:00:00Z';
const toTs = '2026-10-01T10:02:00Z';
const appliedRange = { fromTs, toTs };

type Series = EvidenceTelemetry['series'][number];

/** One recorded series; points carry per-bucket counts so totals are never single-value fixtures. */
const series = (
  eventType: string,
  values: readonly number[],
  extra: Partial<Series> = {},
): Series => ({
  seriesId: `${eventType}:CLIENT:AGENT`,
  group: 'WORKSPACE',
  eventType,
  stream: 'CLIENT',
  origin: 'AGENT',
  outcome: null,
  unit: 'events',
  points: values.map((value, index) => ({
    bucketTs: new Date(Date.UTC(2026, 9, 1, 10, index)).toISOString(),
    value,
  })),
  ...extra,
});

const data = (seriesList: readonly Series[]): EvidenceTelemetry => ({
  projectionVersion: '1',
  groupCatalogVersion: '1',
  generatedAt: toTs,
  snapshotAt: toTs,
  requestedRange: appliedRange,
  appliedRange,
  evidencePeriod: appliedRange,
  bucketSeconds: 60,
  buckets: [],
  freshness: [],
  lanes: [],
  series: seriesList,
  spans: [],
  markers: [],
  clockEpisodes: [],
  mayReceiveLateEvents: false,
});

describe('evidence dashboard aggregation', () => {
  it('sums recorded envelopes per type, keeps true proportions and drops empty slices', () => {
    const distribution = evidenceDistribution(
      data([
        series('FILE_CHANGED', [3, 1]),
        series('HEARTBEAT', [2]),
        series('RUN_STARTED', [0, 0]),
        // Diagnostics and ledger rows are not envelopes and must not enter the shares.
        series('BATCH_SKEW_SIGNED_MEAN', [9], { unit: 'diagnostics' }),
        series('TUTOR_INTERACTION', [7], { unit: 'interactions' }),
      ]),
    );
    expect(distribution.map(entry => [entry.eventType, entry.value])).toEqual([
      ['FILE_CHANGED', 4],
      ['HEARTBEAT', 2],
    ]);
    expect(distribution[0].share).toBeCloseTo(4 / 6, 5);
    expect(distribution[0].selection).toEqual({ type: 'FILE_CHANGED', ...appliedRange });
  });

  it('breaks ties by type name so the order stays stable between renders', () => {
    const distribution = evidenceDistribution(
      data([series('HEARTBEAT', [1]), series('FILE_CHANGED', [1])]),
    );
    expect(distribution.map(entry => entry.eventType)).toEqual(['FILE_CHANGED', 'HEARTBEAT']);
  });

  it('treats a non-finite or negative bucket as no recorded envelope', () => {
    const distribution = evidenceDistribution(data([series('FILE_CHANGED', [Number.NaN, -5, 2])]));
    expect(distribution[0].value).toBe(2);
  });

  it('reads only the requested source types, keeping their exact selection bounds', () => {
    const measures = evidenceSourceMeasures(
      data([
        series('RUN_STARTED', [1]),
        series('RUN_FINISHED', [1]),
        series('AI_REQUEST', [1]),
        series('TUTOR_INTERACTION', [1], { unit: 'interactions' }),
      ]),
      ['RUN_STARTED', 'RUN_FINISHED', 'TUTOR_INTERACTION'],
    );
    expect(measures.map(measure => measure.series.eventType)).toEqual([
      'RUN_STARTED',
      'RUN_FINISHED',
      'TUTOR_INTERACTION',
    ]);
    expect(measures[0].value).toBe(1);
    expect(measures[0].selection).toEqual({
      type: 'RUN_STARTED',
      stream: 'CLIENT',
      origin: 'AGENT',
      outcome: null,
      ...appliedRange,
    });
  });

  it('prefers the tutor ledger over adding signed requests and replies', () => {
    const withLedger = evidenceTutorMeasures(
      data([
        series('AI_REQUEST', [2]),
        series('AI_RESPONSE', [2]),
        series('TUTOR_INTERACTION', [1], { unit: 'interactions' }),
      ]),
    );
    expect(withLedger.map(measure => measure.series.eventType)).toEqual(['TUTOR_INTERACTION']);

    const withoutLedger = evidenceTutorMeasures(
      data([series('AI_REQUEST', [2]), series('AI_RESPONSE', [3])]),
    );
    expect(withoutLedger.map(measure => measure.series.eventType)).toEqual([
      'AI_REQUEST',
      'AI_RESPONSE',
    ]);
  });

  it('retains exact UTC half-open bounds, source and outcome', () => {
    const selected = evidenceSeriesSelection(
      series('TUTOR_INTERACTION', [1], {
        stream: 'STORE',
        origin: 'TUTOR',
        outcome: 'COMPLETED',
      }),
      '2026-10-01T10:00:01.123Z',
      '2026-10-01T10:01:00Z',
    );
    expect(selected).toEqual({
      type: 'TUTOR_INTERACTION',
      stream: 'STORE',
      origin: 'TUTOR',
      outcome: 'COMPLETED',
      fromTs: '2026-10-01T10:00:01.123Z',
      toTs: '2026-10-01T10:01:00Z',
    });
  });

  it('uses a carry-in state source identifier rather than the clipped display start', () => {
    const span = {
      sessionId: 'session',
      axis: 'LIVENESS',
      state: 'ONLINE',
      component: null,
      fromTs,
      toTs,
      sourceEventId: 'before-window',
      precision: 'EVENT_TRANSITION',
      contextBefore: null,
      contextAfter: null,
    };
    expect(evidenceSpanSelection(span)).toEqual({
      type: null,
      eventId: 'before-window',
      sessionId: 'session',
    });
    expect(evidenceSpanSelection({ ...span, sourceEventId: null })).toEqual({
      type: null,
      sessionId: 'session',
      fromTs,
      toTs,
    });
  });
});
