import {
  evidenceTelemetryParams,
  evidenceTelemetryBucketSeconds,
  isEvidenceTelemetryRange,
} from './evidence-telemetry-query';

describe('evidenceTelemetryParams', () => {
  it('uses explicit T1 snake_case query parameters without changing values', () => {
    expect(
      evidenceTelemetryParams({
        fromTs: '2026-10-01T10:00:00Z',
        toTs: '2026-10-01T12:00:00Z',
        bucketSeconds: 60,
      }),
    ).toEqual({
      from_ts: '2026-10-01T10:00:00Z',
      to_ts: '2026-10-01T12:00:00Z',
      bucket_seconds: 60,
    });
  });

  it('checks UTC calendar dates, ordering and the full 24-hour bound', () => {
    expect(isEvidenceTelemetryRange('2026-10-01T10:00:00Z', '2026-10-02T10:00:00Z')).toBe(true);
    for (const [from, to] of [
      ['2026-02-30T10:00:00Z', '2026-03-01T10:00:00Z'],
      ['invalid', '2026-10-01T10:00:00Z'],
      ['2026-10-01T10:00:00+00:00', '2026-10-01T11:00:00Z'],
      ['2026-10-01T10:00:00Z', '2026-10-01T10:00:00Z'],
      ['2026-10-01T10:00:00Z', '2026-10-01T09:00:00Z'],
      ['2026-10-01T10:00:00Z', '2026-10-02T10:00:01Z'],
    ])
      expect(isEvidenceTelemetryRange(from, to)).toBe(false);
  });

  it('bounds requests to at most 500 buckets, including partial intervals', () => {
    expect(evidenceTelemetryBucketSeconds('2026-10-01T10:00:00Z', '2026-10-01T12:00:00Z')).toBe(60);
    expect(evidenceTelemetryBucketSeconds('2026-10-01T10:00:00Z', '2026-10-02T10:00:00Z')).toBe(
      300,
    );
    expect(evidenceTelemetryBucketSeconds('2026-10-01T10:00:00Z', '2026-10-02T00:00:00Z')).toBe(
      120,
    );
  });
});
