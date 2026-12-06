import { attendanceClassDay } from './attendance-class-day';

describe('attendanceClassDay', () => {
  it('writesTheWeekdayAndTheDayAndMonthInSpanish', () => {
    expect(attendanceClassDay('2026-11-21', 'es-AR')).toBe('sábado 21/11');
  });

  it('writesTheMonthFirstInEnglish', () => {
    expect(attendanceClassDay('2026-11-21', 'en')).toBe('Saturday 11/21');
  });

  it('keepsTheStoredDayWhateverTheTimeZone', () => {
    expect(attendanceClassDay('2026-01-01', 'es-AR')).toBe('jueves 1/1');
  });

  it('returnsNullForAnUnreadableDay', () => {
    expect(attendanceClassDay('21/11/2026', 'es-AR')).toBeNull();
    expect(attendanceClassDay('', 'es-AR')).toBeNull();
  });
});
