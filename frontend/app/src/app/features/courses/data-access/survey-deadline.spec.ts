import {
  SURVEY_GRACE_DAYS,
  firstOverdueSurvey,
  isSurveyOverdue,
  pickPendingSurvey,
  surveyDaysLeft,
  surveyReminderKey,
} from './survey-deadline';

const ARCHIVED = '2026-11-10T12:00:00Z';
const at = (iso: string): Date => new Date(iso);

describe('survey deadline', () => {
  it('gives five days of grace', () => {
    expect(SURVEY_GRACE_DAYS).toBe(5);
  });

  it('counts the days left, a started day as one', () => {
    expect(surveyDaysLeft(ARCHIVED, at('2026-11-10T12:00:00Z'))).toBe(5);
    expect(surveyDaysLeft(ARCHIVED, at('2026-11-10T18:00:00Z'))).toBe(5);
    expect(surveyDaysLeft(ARCHIVED, at('2026-11-12T12:00:00Z'))).toBe(3);
    expect(surveyDaysLeft(ARCHIVED, at('2026-11-14T13:00:00Z'))).toBe(1);
  });

  it('is over exactly when the fifth day is complete', () => {
    expect(surveyDaysLeft(ARCHIVED, at('2026-11-15T11:59:59Z'))).toBe(1);
    expect(surveyDaysLeft(ARCHIVED, at('2026-11-15T12:00:00Z'))).toBe(0);
    expect(surveyDaysLeft(ARCHIVED, at('2026-12-31T00:00:00Z'))).toBe(0);
  });

  it('does not report more than the grace period when the clock is behind', () => {
    // A device clock before the archive reads as the full period, not as a negative count.
    expect(surveyDaysLeft(ARCHIVED, at('2026-11-01T00:00:00Z'))).toBe(5);
  });

  it('cannot measure without a valid archive date', () => {
    expect(surveyDaysLeft(undefined, new Date())).toBeNull();
    expect(surveyDaysLeft('', new Date())).toBeNull();
    expect(surveyDaysLeft('not a date', new Date())).toBeNull();
  });

  it('never blocks a survey whose date is unknown', () => {
    expect(isSurveyOverdue({ archivedAt: 'not a date' }, new Date())).toBe(false);
  });

  it('knows whether a survey is overdue', () => {
    expect(isSurveyOverdue({ archivedAt: ARCHIVED }, at('2026-11-12T12:00:00Z'))).toBe(false);
    expect(isSurveyOverdue({ archivedAt: ARCHIVED }, at('2026-11-16T12:00:00Z'))).toBe(true);
  });

  it('finds the first overdue survey among the pending ones', () => {
    const recent = { id: 'recent', archivedAt: '2026-11-14T12:00:00Z' };
    const old = { id: 'old', archivedAt: '2026-11-01T12:00:00Z' };

    expect(firstOverdueSurvey([recent, old], at('2026-11-15T12:00:00Z'))?.id).toBe('old');
    expect(firstOverdueSurvey([recent], at('2026-11-15T12:00:00Z'))).toBeUndefined();
    expect(firstOverdueSurvey(undefined, new Date())).toBeUndefined();
  });

  it('picks the wording of the reminder from the days left', () => {
    expect(surveyReminderKey(5)).toBe('surveys.banner.descriptionSoon');
    expect(surveyReminderKey(2)).toBe('surveys.banner.descriptionSoon');
    expect(surveyReminderKey(1)).toBe('surveys.banner.descriptionSoonOne');
    expect(surveyReminderKey(0)).toBe('surveys.banner.description');
    // Without a date nothing is promised or enforced: the line is neutral, not "mandatory".
    expect(surveyReminderKey(null)).toBe('surveys.banner.descriptionNoDeadline');
  });

  describe('pickPendingSurvey', () => {
    const now = at('2026-11-15T12:00:00Z');
    const survey = (
      id: string,
      archivedAt?: string | null,
    ): { id: string; archivedAt?: string | null } => ({
      id,
      archivedAt,
    });

    it('is nothing without pending surveys', () => {
      expect(pickPendingSurvey([], now)).toBeUndefined();
      expect(pickPendingSurvey(null, now)).toBeUndefined();
    });

    it('puts an overdue survey before the others, whatever the order of the backend', () => {
      const picked = pickPendingSurvey(
        [survey('recent', '2026-11-14T12:00:00Z'), survey('old', '2026-11-01T12:00:00Z')],
        now,
      );
      expect(picked?.id).toBe('old');
    });

    it('takes the oldest one while none is overdue', () => {
      const picked = pickPendingSurvey(
        [survey('newer', '2026-11-14T12:00:00Z'), survey('older', '2026-11-12T12:00:00Z')],
        now,
      );
      expect(picked?.id).toBe('older');
    });

    it('leaves a survey without a valid date for last, and never throws on it', () => {
      const surveys = [
        survey('none'),
        survey('null', null),
        survey('bad', 'not a date'),
        survey('dated', '2026-11-14T12:00:00Z'),
      ];
      expect(pickPendingSurvey(surveys, now)?.id).toBe('dated');
      expect(pickPendingSurvey(surveys.slice(0, 3), now)?.id).toBe('none');
    });
  });
});
