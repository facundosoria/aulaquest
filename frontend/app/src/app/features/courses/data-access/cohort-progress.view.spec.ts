import { RoadmapCohortProgress, RoadmapXpTimeline } from './cohort-progress.models';
import { toProgressView, toXpTimelineView } from './cohort-progress.view';

const progress = (overrides: Partial<RoadmapCohortProgress> = {}): RoadmapCohortProgress => ({
  courseId: 'cohort-1',
  roadmapId: 'roadmap-1',
  generatedAt: '2026-10-25T18:00:00Z',
  status: 'AVAILABLE',
  totalEnrolled: 38,
  activeLast7Days: 29,
  xp: { total: 31160, average: 820, median: 790, p10: 200, p90: 1500 },
  nodes: { completedPctAverage: 46.3, byStatus: { completed: 120, enabled: null, blocked: null } },
  period: null,
  ...overrides,
});

const timeline = (overrides: Partial<RoadmapXpTimeline> = {}): RoadmapXpTimeline => ({
  courseId: 'cohort-1',
  generatedAt: '2026-10-25T18:00:00Z',
  granularity: 'week',
  from: '2026-08-03',
  to: '2026-10-25',
  status: 'AVAILABLE',
  points: [
    { period: '2026-W42', xpTotal: 900, activeStudents: 25 },
    { period: '2026-W43', xpTotal: 1200, activeStudents: 29 },
  ],
  ...overrides,
});

describe('toProgressView', () => {
  it('toProgressView_available_showsEachNumberAsRoadmapSentIt', () => {
    // GIVEN / WHEN
    const view = toProgressView(progress());

    // THEN
    expect(view.averageProgressPercent).toEqual({ kind: 'value', value: 46.3 });
    expect(view.averageXp).toEqual({ kind: 'value', value: 820 });
    expect(view.activeLast7Days).toEqual({ kind: 'value', value: 29 });
    expect(view.totalEnrolled).toBe(38);
    expect(view.blockReason).toBeNull();
  });

  it('toProgressView_realZeros_areValuesNotMissingNumbers', () => {
    // GIVEN: active real data with nobody active this week and no progress yet
    const zeros = progress({
      activeLast7Days: 0,
      xp: { total: 0, average: 0, median: 0, p10: 0, p90: 0 },
      nodes: { completedPctAverage: 0, byStatus: { completed: 0, enabled: null, blocked: null } },
    });

    // WHEN
    const view = toProgressView(zeros);

    // THEN
    expect(view.averageProgressPercent).toEqual({ kind: 'value', value: 0 });
    expect(view.averageXp).toEqual({ kind: 'value', value: 0 });
    expect(view.activeLast7Days).toEqual({ kind: 'value', value: 0 });
  });

  it('toProgressView_noData_explainsEveryNumberWithOneReason', () => {
    // GIVEN: Roadmap sends the whole block as null and keeps only the enrollments
    const noData = progress({
      status: 'NO_DATA',
      activeLast7Days: null,
      xp: null,
      nodes: null,
    });

    // WHEN
    const view = toProgressView(noData);

    // THEN
    expect(view.blockReason).toBe('noData');
    expect(view.averageProgressPercent).toEqual({ kind: 'noData' });
    expect(view.averageXp).toEqual({ kind: 'noData' });
    expect(view.activeLast7Days).toEqual({ kind: 'noData' });
  });

  it('toProgressView_insufficientSample_hidesTheStatisticsButKeepsTheEnrollmentCount', () => {
    // GIVEN: below the minimum sample, `xp` and the averages are null but the counts stay
    const small = progress({
      status: 'INSUFFICIENT_SAMPLE',
      totalEnrolled: 3,
      activeLast7Days: null,
      xp: null,
      nodes: {
        completedPctAverage: null,
        byStatus: { completed: 7, enabled: null, blocked: null },
      },
    });

    // WHEN
    const view = toProgressView(small);

    // THEN
    expect(view.blockReason).toBe('insufficientSample');
    expect(view.averageXp).toEqual({ kind: 'insufficientSample' });
    expect(view.totalEnrolled).toBe(3);
  });

  it('toProgressView_availableButNoNodesToMeasure_isUnavailableNeverZero', () => {
    // GIVEN: nobody sees nodes, so Roadmap cannot average the progress
    const noNodes = progress({
      nodes: {
        completedPctAverage: null,
        byStatus: { completed: 0, enabled: null, blocked: null },
      },
    });

    // WHEN
    const view = toProgressView(noNodes);

    // THEN
    expect(view.averageProgressPercent).toEqual({ kind: 'unavailable' });
    expect(view.blockReason).toBeNull();
  });
});

describe('toXpTimelineView', () => {
  it('toXpTimelineView_availableWeeks_giveLabelsRangesAndTheValuesAsSent', () => {
    // GIVEN / WHEN
    const view = toXpTimelineView(timeline(), 'es-AR');

    // THEN
    expect(view).toEqual({
      kind: 'ready',
      rows: [
        {
          period: '2026-W42',
          week: 42,
          label: '12 oct',
          rangeText: '12 oct – 18 oct',
          xp: 900,
          activeStudents: 25,
        },
        {
          period: '2026-W43',
          week: 43,
          label: '19 oct',
          rangeText: '19 oct – 25 oct',
          xp: 1200,
          activeStudents: 29,
        },
      ],
    });
  });

  it('toXpTimelineView_weeksOutOfOrder_areSortedByDateNotByText', () => {
    // GIVEN: the week 1 of 2026 starts in 2025, after the week 52 of 2025
    const shuffled = timeline({
      points: [
        { period: '2026-W01', xpTotal: 10, activeStudents: 1 },
        { period: '2025-W52', xpTotal: 20, activeStudents: 2 },
        { period: '2025-W51', xpTotal: 30, activeStudents: 3 },
      ],
    });

    // WHEN
    const view = toXpTimelineView(shuffled, 'es-AR');

    // THEN
    expect(view.kind === 'ready' ? view.rows.map(row => row.period) : []).toEqual([
      '2025-W51',
      '2025-W52',
      '2026-W01',
    ]);
  });

  it('toXpTimelineView_weekWithoutMovements_isARealZeroAndStays', () => {
    // GIVEN
    const withGap = timeline({
      points: [
        { period: '2026-W42', xpTotal: 0, activeStudents: 0 },
        { period: '2026-W43', xpTotal: 500, activeStudents: 7 },
      ],
    });

    // WHEN
    const view = toXpTimelineView(withGap, 'es-AR');

    // THEN
    expect(view.kind === 'ready' ? view.rows[0].xp : null).toBe(0);
  });

  it('toXpTimelineView_everyWeekAtZeroWithRealActivity_isStillASeries', () => {
    // GIVEN
    const allZero = timeline({
      points: [
        { period: '2026-W42', xpTotal: 0, activeStudents: 3 },
        { period: '2026-W43', xpTotal: 0, activeStudents: 4 },
      ],
    });

    // WHEN / THEN
    expect(toXpTimelineView(allZero, 'es-AR').kind).toBe('ready');
  });

  it('toXpTimelineView_noData_hasNoPointsAndSaysSo', () => {
    // GIVEN
    const empty = timeline({ status: 'NO_DATA', points: [] });

    // WHEN / THEN
    expect(toXpTimelineView(empty, 'es-AR')).toEqual({ kind: 'noData' });
  });

  it('toXpTimelineView_insufficientSample_isNotFilledWithZeros', () => {
    // GIVEN: the weeks come with null values
    const hidden = timeline({
      status: 'INSUFFICIENT_SAMPLE',
      points: [
        { period: '2026-W42', xpTotal: null, activeStudents: null },
        { period: '2026-W43', xpTotal: null, activeStudents: null },
      ],
    });

    // WHEN / THEN
    expect(toXpTimelineView(hidden, 'es-AR')).toEqual({ kind: 'insufficientSample' });
  });

  it('toXpTimelineView_availableWithAMissingXp_isUnavailableNotZero', () => {
    // GIVEN: a contradiction in the answer must not become a 0
    const broken = timeline({
      points: [{ period: '2026-W43', xpTotal: null, activeStudents: 2 }],
    });

    // WHEN / THEN
    expect(toXpTimelineView(broken, 'es-AR')).toEqual({ kind: 'unavailable' });
  });

  it('toXpTimelineView_periodThatIsNotAnIsoWeek_isUnavailable', () => {
    // GIVEN
    const odd = timeline({ points: [{ period: 'semana-43', xpTotal: 5, activeStudents: 1 }] });

    // WHEN / THEN
    expect(toXpTimelineView(odd, 'es-AR')).toEqual({ kind: 'unavailable' });
  });

  it('toXpTimelineView_availableWithoutPoints_isUnavailable', () => {
    // GIVEN: Roadmap sends no points only with NO_DATA
    const none = timeline({ points: [] });

    // WHEN / THEN
    expect(toXpTimelineView(none, 'es-AR')).toEqual({ kind: 'unavailable' });
  });

  it('toXpTimelineView_activeStudentsMissing_staysNullInsteadOfZero', () => {
    // GIVEN
    const partial = timeline({
      points: [{ period: '2026-W43', xpTotal: 5, activeStudents: null }],
    });

    // WHEN
    const view = toXpTimelineView(partial, 'es-AR');

    // THEN
    expect(view.kind === 'ready' ? view.rows[0].activeStudents : 'x').toBeNull();
  });
});
