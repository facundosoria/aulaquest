import { I18nPort } from '../../../core/i18n';
import { RoadmapXpTimeline } from './cohort-progress.models';
import {
  buildPeriodUnitOptions,
  buildTargetOptions,
  getQueryRangeForSelection,
  thursdayOfIsoWeek,
  transformTimelineForPeriod,
} from './cohort-xp-filter';

describe('cohort-xp-filter', () => {
  const mockI18n: I18nPort = {
    lang: () => 'es',
    locale: () => 'es-AR',
    t: (key: string, params?: Record<string, unknown>) => {
      const countVal =
        typeof params?.['count'] === 'number' || typeof params?.['count'] === 'string'
          ? String(params['count'])
          : '';
      if (key.endsWith('unitWeek')) return 'Semana';
      if (key.endsWith('unitMonth')) return 'Mes';
      if (key.endsWith('unitYear')) return 'Año';
      if (key.endsWith('lastOneWeek')) return 'Última semana';
      if (key.endsWith('lastWeeks')) return `Últimas ${countVal} semanas`;
      if (key.endsWith('lastOneMonth')) return 'Último mes';
      if (key.endsWith('lastMonths')) return `Últimos ${countVal} meses`;
      if (key.endsWith('lastOneYear')) return 'Último año';
      if (key.endsWith('lastYears')) return `Últimos ${countVal} años`;
      const yearVal =
        typeof params?.['year'] === 'number' || typeof params?.['year'] === 'string'
          ? String(params['year'])
          : '';
      if (key.endsWith('yearOption')) return `Año ${yearVal}`;
      return key;
    },
    translate: (key: string) => () => key,
  } as unknown as I18nPort;

  describe('buildPeriodUnitOptions', () => {
    it('returns options for week, month, and year', () => {
      // GIVEN / WHEN
      const options = buildPeriodUnitOptions(mockI18n);

      // THEN
      expect(options).toEqual([
        { value: 'week', label: 'Semana' },
        { value: 'month', label: 'Mes' },
        { value: 'year', label: 'Año' },
      ]);
    });
  });

  describe('buildTargetOptions', () => {
    it('buildTargetOptions_weekWithoutAntiquityLimit_returnsUpTo12Weeks', () => {
      // GIVEN
      const today = '2026-11-10';

      // WHEN
      const options = buildTargetOptions('week', today, undefined, mockI18n);

      // THEN
      expect(options.map(o => o.value)).toEqual(['1', '2', '4', '6', '8', '12']);
      expect(options[0].label).toBe('Última semana');
      expect(options[5].label).toBe('Últimas 12 semanas');
    });

    it('buildTargetOptions_weekWithRecentAntiquity_capsAvailableWeeks', () => {
      // GIVEN: cohort started 10 days ago (~2 weeks elapsed)
      const today = '2026-11-10';
      const cohortStartDate = '2026-10-31';

      // WHEN
      const options = buildTargetOptions('week', today, cohortStartDate, mockI18n);

      // THEN: only 1 and 2 weeks should be offered
      expect(options.map(o => o.value)).toEqual(['1', '2']);
    });

    it('buildTargetOptions_monthWithoutAntiquityLimit_returnsUpTo12Months', () => {
      // GIVEN
      const today = '2026-11-10';

      // WHEN
      const options = buildTargetOptions('month', today, undefined, mockI18n);

      // THEN
      expect(options.map(o => o.value)).toEqual(['1', '2', '3', '6', '12']);
      expect(options[0].label).toBe('Último mes');
      expect(options[4].label).toBe('Últimos 12 meses');
    });

    it('buildTargetOptions_monthWithRecentAntiquity_capsAvailableMonths', () => {
      // GIVEN: cohort started in October 2026 (2 months elapsed)
      const today = '2026-11-10';
      const cohortStartDate = '2026-10-01';

      // WHEN
      const options = buildTargetOptions('month', today, cohortStartDate, mockI18n);

      // THEN
      expect(options.map(o => o.value)).toEqual(['1', '2']);
    });

    it('buildTargetOptions_yearWithoutAntiquityLimit_returnsUpTo5Years', () => {
      // GIVEN
      const today = '2026-11-10';

      // WHEN
      const options = buildTargetOptions('year', today, undefined, mockI18n);

      // THEN
      expect(options.map(o => o.value)).toEqual(['2026', '2025', '2024', '2023', '2022']);
      expect(options[0].label).toBe('Año 2026');
      expect(options[4].label).toBe('Año 2022');
    });

    it('buildTargetOptions_yearWithRecentAntiquity_capsAvailableYears', () => {
      // GIVEN: cohort started in 2025
      const today = '2026-11-10';
      const cohortStartDate = '2025-03-15';

      // WHEN
      const options = buildTargetOptions('year', today, cohortStartDate, mockI18n);

      // THEN: only 2026 and 2025
      expect(options.map(o => o.value)).toEqual(['2026', '2025']);
      expect(options[0].label).toBe('Año 2026');
      expect(options[1].label).toBe('Año 2025');
    });
  });

  describe('getQueryRangeForSelection', () => {
    it('getQueryRangeForSelection_week_computesCorrectMondayRange', () => {
      // GIVEN: 2026-11-10 is Tuesday of W46 (Monday is 2026-11-09)
      const today = '2026-11-10';

      // WHEN: 4 weeks
      const range = getQueryRangeForSelection('week', '4', today);

      // THEN: 3 weeks back from Monday 2026-11-09 -> 2026-10-19
      expect(range).toEqual({
        from: '2026-10-19',
        to: '2026-11-10',
      });
    });

    it('getQueryRangeForSelection_month_computesCorrectMonthRange', () => {
      // GIVEN
      const today = '2026-11-10';

      // WHEN: 3 months (Nov, Oct, Sep -> starts on 2026-09-01)
      const range = getQueryRangeForSelection('month', '3', today);

      // THEN: from 2026-09-01 to 2026-11-10
      expect(range).toEqual({
        from: '2026-09-01',
        to: '2026-11-10',
      });
    });

    it('getQueryRangeForSelection_year_computesCorrectYearRange', () => {
      // GIVEN
      const today = '2026-11-10';

      // WHEN: current year 2026
      const rangeCurrent = getQueryRangeForSelection('year', '2026', today);

      // THEN: from 2026-01-01 to today (2026-11-10)
      expect(rangeCurrent).toEqual({
        from: '2026-01-01',
        to: '2026-11-10',
      });

      // WHEN: past year 2025
      const rangePast = getQueryRangeForSelection('year', '2025', today);

      // THEN: from 2025-01-01 to 2025-12-31
      expect(rangePast).toEqual({
        from: '2025-01-01',
        to: '2025-12-31',
      });
    });
  });

  describe('thursdayOfIsoWeek', () => {
    it('finds Thursday 3 days after Monday', () => {
      // GIVEN: Monday 2025-12-29
      const monday = '2025-12-29';

      // WHEN
      const thursday = thursdayOfIsoWeek(monday);

      // THEN: Thursday is 2026-01-01 (ISO week 1 of 2026!)
      expect(thursday.getUTCFullYear()).toBe(2026);
      expect(thursday.getUTCMonth()).toBe(0);
      expect(thursday.getUTCDate()).toBe(1);
    });
  });

  describe('transformTimelineForPeriod', () => {
    it('returns empty array when status is not AVAILABLE', () => {
      // GIVEN
      const timeline: RoadmapXpTimeline = {
        courseId: 'c1',
        generatedAt: '',
        granularity: 'week',
        from: '2026-01-01',
        to: '2026-01-10',
        status: 'NO_DATA',
        points: [],
      };

      // WHEN
      const result = transformTimelineForPeriod(timeline, 'week', 'es-AR');

      // THEN
      expect(result).toEqual([]);
    });

    it('transforms week timeline with real labels', () => {
      // GIVEN
      const timeline: RoadmapXpTimeline = {
        courseId: 'c1',
        generatedAt: '',
        granularity: 'week',
        from: '2026-10-19',
        to: '2026-11-10',
        status: 'AVAILABLE',
        points: [
          { period: '2026-W43', xpTotal: 1500, activeStudents: null },
          { period: '2026-W44', xpTotal: 2000, activeStudents: null },
        ],
      };

      // WHEN
      const points = transformTimelineForPeriod(timeline, 'week', 'es-AR');

      // THEN
      expect(points.length).toBe(2);
      expect(points[0].xp).toBe(1500);
      expect(points[0].label).toContain('19 oct');
      expect(points[1].xp).toBe(2000);
      expect(points[1].label).toContain('26 oct');
    });

    it('aggregates week points into months correctly using ISO Thursday', () => {
      // GIVEN: 2026-W01 starts on Monday 2025-12-29, but Thursday is 2026-01-01 -> belongs to Jan 2026!
      const timeline: RoadmapXpTimeline = {
        courseId: 'c1',
        generatedAt: '',
        granularity: 'week',
        from: '2025-12-29',
        to: '2026-02-15',
        status: 'AVAILABLE',
        points: [
          { period: '2026-W01', xpTotal: 500, activeStudents: null },
          { period: '2026-W02', xpTotal: 300, activeStudents: null },
        ],
      };

      // WHEN
      const points = transformTimelineForPeriod(timeline, 'month', 'es-AR');

      // THEN: both weeks fall into Jan 2026
      expect(points.length).toBe(1);
      expect(points[0].xp).toBe(800);
      expect(points[0].label.toLowerCase()).toContain('ene');
    });

    it('keeps a month with zero XP that comes from a cross-month ISO week', () => {
      // GIVEN: 2026-W44 (starts in October, ends Nov 1). Roadmap returns W44 with 0 XP for Nov query.
      const timeline: RoadmapXpTimeline = {
        courseId: 'c1',
        generatedAt: '',
        granularity: 'week',
        from: '2026-11-01',
        to: '2026-11-11',
        status: 'AVAILABLE',
        points: [
          { period: '2026-W44', xpTotal: 0, activeStudents: null },
          { period: '2026-W45', xpTotal: 1200, activeStudents: null },
        ],
      };

      // WHEN
      const points = transformTimelineForPeriod(timeline, 'month', 'es-AR');

      // THEN: zero XP is data, so October is kept (32fb1649b2) next to November (W45)
      expect(points.length).toBe(2);
      expect(points[0].xp).toBe(0);
      expect(points[0].label.toLowerCase()).toContain('oct');
      expect(points[1].xp).toBe(1200);
      expect(points[1].label.toLowerCase()).toContain('nov');
    });

    it('aggregates points by year when year is selected', () => {
      // GIVEN
      const timeline: RoadmapXpTimeline = {
        courseId: 'c1',
        generatedAt: '',
        granularity: 'week',
        from: '2026-01-01',
        to: '2026-11-10',
        status: 'AVAILABLE',
        points: [
          { period: '2026-W02', xpTotal: 1000, activeStudents: null },
          { period: '2026-W03', xpTotal: 500, activeStudents: null },
          { period: '2026-W06', xpTotal: 2500, activeStudents: null },
        ],
      };

      // WHEN
      const points = transformTimelineForPeriod(timeline, 'year', 'es-AR');

      // THEN: one point for the whole year (e4d6415e59 aggregates by year, not by month)
      expect(points).toEqual([{ label: '2026', xp: 4000 }]);
    });
  });
});
