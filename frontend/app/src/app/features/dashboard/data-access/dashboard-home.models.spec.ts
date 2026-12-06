import {
  TimelineActivity,
  filterTimelineActivities,
  toRecentCourseCard,
} from './dashboard-home.models';

const MSI_COURSE = '2026 - Metodología de Sistemas II';
const PROG_COURSE = '2026 - Programación IV';

function activity(partial: Partial<TimelineActivity> & { id: string }): TimelineActivity {
  return {
    dateLabel: 'lunes, 1 de enero de 2026',
    title: 'Actividad',
    courseName: MSI_COURSE,
    status: 'open',
    statusLabel: 'Abierto',
    kind: 'Vencimiento de Tarea',
    reward: '+10 XP',
    actionLabel: 'Resolver',
    ...partial,
  };
}

describe('filterTimelineActivities', () => {
  const activities: readonly TimelineActivity[] = [
    activity({ id: 'overdue-msi', status: 'overdue', title: 'T1', courseName: MSI_COURSE }),
    activity({ id: 'open-msi', status: 'open', title: 'Sprint 1', courseName: MSI_COURSE }),
    activity({ id: 'urgent-prog', status: 'urgent', title: 'TP1', courseName: PROG_COURSE }),
  ];

  it('returns everything without filters', () => {
    expect(filterTimelineActivities(activities, '', 'date', '').map(item => item.id)).toEqual([
      'overdue-msi',
      'open-msi',
      'urgent-prog',
    ]);
  });

  it('keeps only overdue activities for the critical filter', () => {
    expect(
      filterTimelineActivities(activities, 'overdue', 'date', '').map(item => item.id),
    ).toEqual(['overdue-msi']);
  });

  it('excludes overdue activities for the upcoming filter', () => {
    expect(
      filterTimelineActivities(activities, 'upcoming', 'date', '').map(item => item.id),
    ).toEqual(['open-msi', 'urgent-prog']);
  });

  it('matches the query against title, course and kind', () => {
    expect(filterTimelineActivities(activities, '', 'date', 'tp1').map(item => item.id)).toEqual([
      'urgent-prog',
    ]);
    expect(
      filterTimelineActivities(activities, '', 'date', 'programación').map(item => item.id),
    ).toEqual(['urgent-prog']);
    expect(
      filterTimelineActivities(activities, '', 'date', '  SPRINT ').map(item => item.id),
    ).toEqual(['open-msi']);
  });

  it('sorts by course keeping the source order for dates', () => {
    expect(filterTimelineActivities(activities, '', 'course', '').map(item => item.id)).toEqual([
      'overdue-msi',
      'open-msi',
      'urgent-prog',
    ]);
  });
});

describe('toRecentCourseCard', () => {
  const cohort = {
    id: 'cohort-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE' as const,
    startDate: '2026-03-02',
    endDate: '2026-07-31',
  };

  it('maps the cohort id, name and date range', () => {
    expect(toRecentCourseCard(cohort)).toEqual({
      cohortId: 'cohort-1',
      name: 'Programación IV',
      period: 'mar 2026 – jul 2026',
    });
  });

  it('prefers the display name from the cohort settings', () => {
    const card = toRecentCourseCard({ ...cohort, settings: { displayName: 'Prog IV - Noche' } });
    expect(card.name).toBe('Prog IV - Noche');
  });

  it('keeps the known date when the other one is missing or malformed', () => {
    expect(toRecentCourseCard({ ...cohort, endDate: '' }).period).toBe('mar 2026');
    expect(toRecentCourseCard({ ...cohort, startDate: 'n/a', endDate: '' }).period).toBe('');
  });
});
