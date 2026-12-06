import { PlatformOverview, platformRiskCounts } from './platform-overview.models';

const overview = (
  riskDistribution: PlatformOverview['riskDistribution'],
): Pick<PlatformOverview, 'riskDistribution'> => ({ riskDistribution });

describe('platformRiskCounts', () => {
  it('platformRiskCounts_availableBlock_returnsTheEnrollmentsOfEachLevel', () => {
    // GIVEN
    const snapshot = overview({
      status: 'AVAILABLE',
      enrollments: 30,
      levels: { RED: 4, YELLOW: 6, GREEN: 20 },
    });

    // WHEN
    const counts = platformRiskCounts(snapshot);

    // THEN
    expect(counts).toEqual({ high: 4, medium: 6, low: 20 });
  });

  it('platformRiskCounts_levelMissingFromTheMap_countsItAsZero', () => {
    // GIVEN
    const snapshot = overview({ status: 'AVAILABLE', enrollments: 5, levels: { GREEN: 5 } });

    // WHEN
    const counts = platformRiskCounts(snapshot);

    // THEN
    expect(counts).toEqual({ high: 0, medium: 0, low: 5 });
  });

  it('platformRiskCounts_insufficientSample_returnsNullInsteadOfZeros', () => {
    // GIVEN
    const snapshot = overview({ status: 'INSUFFICIENT_SAMPLE', enrollments: null, levels: null });

    // WHEN / THEN
    expect(platformRiskCounts(snapshot)).toBeNull();
  });

  it('platformRiskCounts_noData_returnsNull', () => {
    // GIVEN
    const snapshot = overview({ status: 'NO_DATA', enrollments: null, levels: null });

    // WHEN / THEN
    expect(platformRiskCounts(snapshot)).toBeNull();
  });

  it('platformRiskCounts_availableWithoutLevels_returnsNull', () => {
    // GIVEN
    const snapshot = overview({ status: 'AVAILABLE', enrollments: null, levels: null });

    // WHEN / THEN
    expect(platformRiskCounts(snapshot)).toBeNull();
  });

  it('platformRiskCounts_snapshotNotReadYet_returnsNull', () => {
    // WHEN / THEN
    expect(platformRiskCounts(undefined)).toBeNull();
  });
});
