import { evidenceTelemetryChartBuckets, isCountSeries } from './evidence-telemetry-chart';
import { telemetryFixture } from './evidence-telemetry.testing';

describe('authoritative telemetry chart buckets', () => {
  it('fills sparse count buckets without summing distinct sources', () => {
    const data = telemetryFixture();
    expect(evidenceTelemetryChartBuckets(data, data.series[0]).map(bucket => bucket.value)).toEqual(
      [3, 0],
    );
    for (const unit of ['events', 'interactions', 'batches'])
      expect(isCountSeries({ ...data.series[0], unit })).toBe(true);
  });

  it('aligns a clipped first bucket with its original UTC grid timestamp', () => {
    const data = telemetryFixture();
    const buckets = [{ ...data.buckets[0], fromTs: '2026-10-01T10:00:30Z', partial: true }];
    expect(evidenceTelemetryChartBuckets({ ...data, buckets }, data.series[0])[0]).toEqual({
      ...buckets[0],
      value: 3,
    });
  });

  it('preserves negative diagnostics and missing samples instead of manufacturing zeros', () => {
    const data = telemetryFixture();
    const series = {
      ...data.series[0],
      unit: 'seconds',
      points: [{ bucketTs: data.buckets[0].fromTs, value: -6 }],
    };
    expect(isCountSeries(series)).toBe(false);
    expect(evidenceTelemetryChartBuckets(data, series).map(bucket => bucket.value)).toEqual([
      -6,
      null,
    ]);
  });
});
