import { courseTerm } from './course-term';

describe('courseTerm', () => {
  it('reads March to July as the first term', () => {
    expect(courseTerm('2026-03-02', '2026-07-10')).toEqual({ kind: 'term', year: 2026, term: 1 });
  });

  it('reads August to December as the second term', () => {
    expect(courseTerm('2026-08-03', '2026-12-18')).toEqual({ kind: 'term', year: 2026, term: 2 });
  });

  it('keeps the exact dates of a course that crosses terms or years', () => {
    expect(courseTerm('2026-11-01', '2027-03-01')?.kind).toBe('range');
    expect(courseTerm('2026-02-15', '2026-07-01')?.kind).toBe('range');
    expect(courseTerm('2026-06-01', '2026-09-30')?.kind).toBe('range');
  });

  it('answers null when a date cannot be read', () => {
    expect(courseTerm('', '2026-07-10')).toBeNull();
  });
});
