import {
  cumulativeCode,
  externalInsertions,
  focusAbsences,
  formatDuration,
  totalAbsenceMs,
} from './evidence-work-profile';

const at = (type: string, second: number, preview?: object, eventId?: string): never =>
  ({
    type,
    eventId,
    serverTs: new Date(Date.UTC(2026, 0, 1, 10, 0, second)).toISOString(),
    preview,
  }) as never;

describe('evidence work profile', () => {
  it('pairs each loss of focus with the next gain, in time order', () => {
    const absences = focusAbsences([
      at('APP_FOCUS_GAINED', 30),
      at('APP_FOCUS_LOST', 10),
      at('APP_FOCUS_LOST', 100),
      at('APP_FOCUS_GAINED', 160),
    ]);
    expect(absences.map(absence => absence.durationMs)).toEqual([20000, 60000]);
    expect(totalAbsenceMs(absences)).toBe(80000);
  });

  it('keeps the first start of a repeated loss and ignores a gain with nothing open', () => {
    const absences = focusAbsences([
      at('APP_FOCUS_GAINED', 1),
      at('APP_FOCUS_LOST', 10),
      at('APP_FOCUS_LOST', 20),
      at('APP_FOCUS_GAINED', 40),
    ]);
    expect(absences.length).toBe(1);
    expect(absences[0].durationMs).toBe(30000);
  });

  it('counts an absence still open up to the last event read and marks it open', () => {
    const absences = focusAbsences([at('APP_FOCUS_LOST', 10), at('FILE_CHANGED', 70)]);
    expect(absences[0].toMs).toBeNull();
    expect(absences[0].durationMs).toBe(60000);
    expect(focusAbsences([])).toEqual([]);
  });

  it('accumulates only the lines added by edits and never lowers the line', () => {
    const points = cumulativeCode([
      at('FILE_CHANGED', 30, { detail: 'MODIFY', addedLines: 0, removedLines: 5 }),
      at('FILE_CHANGED', 10, { detail: 'MODIFY', addedLines: 10, removedLines: 0 }),
      at('FILE_CHANGED', 20, { detail: 'MODIFY', addedLines: 4, removedLines: 2 }),
      at('EDITOR_PASTE', 25),
      at('FILE_CHANGED', 40, {}),
    ]);
    expect(points.map(point => point.lines)).toEqual([10, 14, 14, 14]);
  });

  it('keeps the event of each change so a point of the line can go to it', () => {
    const points = cumulativeCode([
      at('FILE_CHANGED', 10, { detail: 'MODIFY', addedLines: 4 }, 'e-1'),
      at('FILE_CHANGED', 20, { detail: 'MODIFY', addedLines: 2 }),
    ]);
    expect(points.map(point => point.eventId)).toEqual(['e-1', null]);
    expect(externalInsertions([at('EDITOR_PASTE', 5, {}, 'p-1')])[0].eventId).toBe('p-1');
  });

  it('does not count the starter loaded when the session opens', () => {
    const points = cumulativeCode([
      at('FILE_CHANGED', 0, { subject: 'a.md', detail: 'CREATE', addedLines: 1500 }),
      at('FILE_CHANGED', 1, { subject: 'b.java', detail: 'CREATE', addedLines: 40 }),
      at('FILE_CHANGED', 60, { subject: 'b.java', detail: 'MODIFY', addedLines: 3 }),
    ]);
    expect(points.map(point => point.lines)).toEqual([0, 0, 3]);
  });

  it('counts a later new file whole and a re-read of a known path only above what it held', () => {
    const points = cumulativeCode([
      at('FILE_CHANGED', 0, { subject: 'b.java', detail: 'CREATE', addedLines: 40 }),
      at('FILE_CHANGED', 100, { subject: 'new.java', detail: 'CREATE', addedLines: 12 }),
      at('FILE_CHANGED', 200, { subject: 'b.java', detail: 'CREATE', addedLines: 40 }),
      at('FILE_CHANGED', 300, { subject: 'b.java', detail: 'CREATE', addedLines: 45 }),
    ]);
    expect(points.map(point => point.lines)).toEqual([0, 12, 12, 17]);
  });

  it('lists the pastes and the blocks inserted at once with their file', () => {
    const marks = externalInsertions([
      at('EDITOR_INSERTION', 20, { subject: 'B.java', lines: 12 }),
      at('EDITOR_PASTE', 10, { subject: 'A.java' }),
      at('FILE_CHANGED', 15),
    ]);
    expect(marks.map(mark => [mark.type, mark.file, mark.lines])).toEqual([
      ['EDITOR_PASTE', 'A.java', null],
      ['EDITOR_INSERTION', 'B.java', 12],
    ]);
    expect(externalInsertions([at('EDITOR_PASTE', 1)])[0].file).toBeNull();
  });

  it('splits a duration in minutes and seconds', () => {
    expect(formatDuration(185000)).toEqual({ minutes: 3, seconds: 5 });
    expect(formatDuration(-5)).toEqual({ minutes: 0, seconds: 0 });
  });
});
