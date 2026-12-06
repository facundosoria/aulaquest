import {
  dayInStudentZone,
  formatDayText,
  lastIsoWeeksRange,
  parseIsoWeek,
} from './cohort-xp-weeks';

describe('lastIsoWeeksRange', () => {
  it('lastIsoWeeksRange_todayIsSunday_startsEleven_weeksBeforeTheCurrentMonday', () => {
    // GIVEN: Sunday 25 Oct 2026 closes the ISO week 43, which starts on Monday 19 Oct
    // WHEN
    const range = lastIsoWeeksRange('2026-10-25');

    // THEN: twelve weeks, the current one included: W32 (3 Aug) ... W43 (19 Oct)
    expect(range).toEqual({ from: '2026-08-03', to: '2026-10-25' });
  });

  it('lastIsoWeeksRange_todayIsMonday_countsTheNewWeekAsTheCurrentOne', () => {
    // GIVEN / WHEN
    const range = lastIsoWeeksRange('2026-10-26');

    // THEN
    expect(range).toEqual({ from: '2026-08-10', to: '2026-10-26' });
  });

  it('lastIsoWeeksRange_todayIsMidWeek_startsOnAMonday', () => {
    // GIVEN / WHEN
    const range = lastIsoWeeksRange('2026-10-28');

    // THEN
    expect(range).toEqual({ from: '2026-08-10', to: '2026-10-28' });
  });

  it('lastIsoWeeksRange_acrossTheChangeOfYear_goesBackIntoTheOldYear', () => {
    // GIVEN: 5 Jan 2026 is a Monday of the ISO week 2
    // WHEN
    const range = lastIsoWeeksRange('2026-01-05');

    // THEN
    expect(range).toEqual({ from: '2025-10-20', to: '2026-01-05' });
  });

  it('lastIsoWeeksRange_firstDaysOfJanuaryBelongingToLastYearsWeek_usesThatMonday', () => {
    // GIVEN: 4 Jan 2026 is a Sunday of the ISO week 1, which starts on 29 Dec 2025
    // WHEN
    const range = lastIsoWeeksRange('2026-01-04');

    // THEN
    expect(range).toEqual({ from: '2025-10-13', to: '2026-01-04' });
  });

  it('lastIsoWeeksRange_otherAmountOfWeeks_goesBackThatManyMinusOne', () => {
    // GIVEN / WHEN
    const range = lastIsoWeeksRange('2026-10-25', 4);

    // THEN
    expect(range.from).toBe('2026-09-28');
  });
});

describe('dayInStudentZone', () => {
  it('dayInStudentZone_lateNightInUtcButStillYesterdayInBuenosAires_isYesterday', () => {
    // GIVEN: 02:00 UTC of the 26th is 23:00 of the 25th in Buenos Aires
    // WHEN / THEN
    expect(dayInStudentZone(new Date('2026-10-26T02:00:00Z'))).toBe('2026-10-25');
  });

  it('dayInStudentZone_afterMidnightInBuenosAires_isTheNewDay', () => {
    // GIVEN: 03:30 UTC of the 26th is 00:30 of the 26th in Buenos Aires
    // WHEN / THEN
    expect(dayInStudentZone(new Date('2026-10-26T03:30:00Z'))).toBe('2026-10-26');
  });
});

describe('parseIsoWeek', () => {
  it('parseIsoWeek_week43Of2026_startsOnTheMondayThe19th', () => {
    // GIVEN / WHEN
    const week = parseIsoWeek('2026-W43');

    // THEN
    expect(week).toEqual({ year: 2026, week: 43, monday: '2026-10-19', sunday: '2026-10-25' });
  });

  it('parseIsoWeek_week1Of2026_startsInDecemberOfTheYearBefore', () => {
    // GIVEN / WHEN / THEN
    expect(parseIsoWeek('2026-W01')?.monday).toBe('2025-12-29');
  });

  it('parseIsoWeek_week53Of2020_endsInJanuaryOfTheNextYear', () => {
    // GIVEN / WHEN
    const week = parseIsoWeek('2020-W53');

    // THEN
    expect(week?.monday).toBe('2020-12-28');
    expect(week?.sunday).toBe('2021-01-03');
  });

  it('parseIsoWeek_notAnIsoWeek_isNull', () => {
    // GIVEN / WHEN / THEN
    expect(parseIsoWeek('2026-43')).toBeNull();
    expect(parseIsoWeek('2026-10-19')).toBeNull();
    expect(parseIsoWeek('')).toBeNull();
  });
});

describe('formatDayText', () => {
  it('formatDayText_spanishLocale_writesTheDayWithoutMovingItByTheBrowserZone', () => {
    // GIVEN / WHEN / THEN
    expect(formatDayText('2026-10-19', 'es-AR')).toBe('19 oct');
  });

  it('formatDayText_englishLocale_writesTheMonthFirst', () => {
    // GIVEN / WHEN / THEN
    expect(formatDayText('2026-10-19', 'en-US')).toBe('Oct 19');
  });
});
