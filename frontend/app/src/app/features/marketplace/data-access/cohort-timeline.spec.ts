import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { cohortTimeline } from './cohort-timeline';

const i18n = spanishI18n();

describe('cohortTimeline', () => {
  const today = new Date(2026, 9, 1, 18, 30);

  it('reports an upcoming cohort with the days left to start', () => {
    expect(cohortTimeline(i18n, '2026-10-11', '2026-12-01', today)).toEqual({
      phase: 'upcoming',
      percent: 0,
      label: 'Empieza en 10 días',
    });
  });

  it('says "Empieza mañana" one day before the start', () => {
    expect(cohortTimeline(i18n, '2026-10-02', '2026-12-01', today)?.label).toBe('Empieza mañana');
  });

  it('reports an ongoing cohort with the elapsed percent and the days left', () => {
    expect(cohortTimeline(i18n, '2026-09-01', '2026-10-31', today)).toEqual({
      phase: 'ongoing',
      percent: 50,
      label: 'En curso · faltan 30 días',
    });
  });

  it('uses singular and "termina hoy" near the end', () => {
    expect(cohortTimeline(i18n, '2026-09-01', '2026-10-02', today)?.label).toBe(
      'En curso · falta 1 día',
    );
    expect(cohortTimeline(i18n, '2026-09-01', '2026-10-01', today)).toEqual({
      phase: 'ongoing',
      percent: 100,
      label: 'En curso · termina hoy',
    });
  });

  it('counts the start day itself as ongoing at 0%', () => {
    expect(cohortTimeline(i18n, '2026-10-01', '2026-10-11', today)?.percent).toBe(0);
  });

  it('treats a single-day cohort on that day as 100%', () => {
    expect(cohortTimeline(i18n, '2026-10-01', '2026-10-01', today)?.percent).toBe(100);
  });

  it('reports a finished cohort at 100%', () => {
    expect(cohortTimeline(i18n, '2026-03-01', '2026-07-31', today)).toEqual({
      phase: 'finished',
      percent: 100,
      label: 'Finalizada',
    });
  });

  it('ignores the time part of ISO date-times', () => {
    expect(
      cohortTimeline(i18n, '2026-09-01T00:00:00Z', '2026-10-31T23:59:59Z', today)?.percent,
    ).toBe(50);
  });

  it('returns null for missing, malformed or inverted periods', () => {
    expect(cohortTimeline(i18n, '', '2026-10-31', today)).toBeNull();
    expect(cohortTimeline(i18n, '01/09/2026', '2026-10-31', today)).toBeNull();
    expect(cohortTimeline(i18n, '2026-10-31', '2026-09-01', today)).toBeNull();
  });
});
