import { describe, expect, it } from 'vitest';

import { NotebookInfo, NotebookKey, NotebookLimits } from './notebook.models';
import {
  isAhead,
  notebookCounter,
  notebookCredits,
  notebookKeyChoice,
  notebookKeyNotice,
  notebookLane,
  notebookStudentDailyLimit,
  resetMoment,
} from './notebook-usage';

const limits: NotebookLimits = {
  maxOwnSources: 10,
  maxFileBytes: 20 * 1024 * 1024,
  acceptedTypes: [],
  maxNoteChars: 100_000,
};

/** What a backend before the new fields answers. */
const legacy: NotebookInfo = { available: true, remainingQuestions: 35, dailyQuota: 40, limits };

const key = (patch: Partial<NotebookKey> = {}): NotebookKey => ({
  source: 'course',
  hasKey: false,
  applicable: false,
  reason: null,
  courseProviders: ['openai'],
  ...patch,
});

describe('notebookCounter', () => {
  it('counts the daily questions of a backend without usage, as interactions of the day', () => {
    expect(notebookCounter(legacy, null)).toEqual({
      kind: 'interactions',
      lane: 'COURSE',
      remaining: 35,
      limit: 40,
      period: 'DAILY',
      resetsAt: null,
    });
    // The page counts the last answer before `GET /` reads them again.
    expect(notebookCounter(legacy, 34)).toMatchObject({ remaining: 34 });
  });

  it('takes the interactions of usage, with their period and reset', () => {
    const info: NotebookInfo = {
      ...legacy,
      usage: {
        unlimited: false,
        limit: 100,
        used: 40,
        remaining: 60,
        period: 'WEEKLY',
        resetsAt: '2026-11-23T03:00:00Z',
      },
    };
    expect(notebookCounter(info, 60)).toEqual({
      kind: 'interactions',
      lane: 'COURSE',
      remaining: 60,
      limit: 100,
      period: 'WEEKLY',
      resetsAt: '2026-11-23T03:00:00Z',
    });
  });

  it('shows no counter without a limit, and the own key instead of any count', () => {
    const unlimited: NotebookInfo = {
      ...legacy,
      usage: {
        unlimited: true,
        limit: null,
        used: 3,
        remaining: null,
        period: 'DAILY',
        resetsAt: null,
      },
    };
    expect(notebookCounter(unlimited, null)).toEqual({ kind: 'none' });
    expect(
      notebookCounter(
        { ...legacy, remainingQuestions: null, dailyQuota: null, key: key({ source: 'student' }) },
        null,
      ),
    ).toEqual({ kind: 'ownKey' });
    expect(notebookCounter({ ...legacy, dailyQuota: null }, null)).toEqual({ kind: 'none' });
    expect(notebookCounter(undefined, null)).toEqual({ kind: 'none' });
  });

  it('counts the daily cap of the own key (lane STUDENT_KEY) with its reset', () => {
    const info: NotebookInfo = {
      ...legacy,
      remainingQuestions: null,
      dailyQuota: null,
      key: key({ source: 'student', hasKey: true, applicable: true }),
      usage: {
        unlimited: false,
        lane: 'STUDENT_KEY',
        limit: 300,
        used: 13,
        remaining: 287,
        period: 'DAILY',
        resetsAt: '2026-11-20T03:00:00Z',
      },
    };
    expect(notebookCounter(info, 287)).toEqual({
      kind: 'interactions',
      lane: 'STUDENT_KEY',
      remaining: 287,
      limit: 300,
      period: 'DAILY',
      resetsAt: '2026-11-20T03:00:00Z',
    });
    expect(notebookLane(info)).toBe('STUDENT_KEY');
  });

  it('takes the lane of usage, or else the key that answers', () => {
    expect(notebookLane(undefined)).toBe('COURSE');
    expect(notebookLane(legacy)).toBe('COURSE');
    expect(notebookLane({ ...legacy, key: key({ source: 'student' }) })).toBe('STUDENT_KEY');
    const usage = {
      unlimited: false,
      lane: 'COURSE' as const,
      limit: 40,
      used: 6,
      remaining: 34,
      period: 'DAILY' as const,
      resetsAt: null,
    };
    expect(notebookLane({ ...legacy, usage, key: key({ source: 'student' }) })).toBe('COURSE');
  });
});

describe('notebookCredits', () => {
  const credits = (enforcement: 'ENFORCE' | 'OBSERVE' | 'OFF') =>
    ({ enforcement, availableCredits: '12.50', resetsAt: null }) as const;

  it('shows the credits as the backend wrote them while the course charges them', () => {
    expect(notebookCredits({ ...legacy, credits: credits('ENFORCE') })).toBe('12.50');
    expect(notebookCredits({ ...legacy, credits: credits('OBSERVE') })).toBe('12.50');
  });

  it('hides them when the course does not charge, with an own key, or without credits', () => {
    expect(notebookCredits({ ...legacy, credits: credits('OFF') })).toBeNull();
    expect(
      notebookCredits({ ...legacy, credits: credits('ENFORCE'), key: key({ source: 'student' }) }),
    ).toBeNull();
    expect(notebookCredits(legacy)).toBeNull();
    expect(notebookCredits(undefined)).toBeNull();
  });

  it('hides them on the lane of the own key even when the backend sends them', () => {
    const usage = {
      unlimited: false,
      lane: 'STUDENT_KEY' as const,
      limit: 300,
      used: 0,
      remaining: 300,
      period: 'DAILY' as const,
      resetsAt: null,
    };
    expect(notebookCredits({ ...legacy, usage, credits: credits('ENFORCE') })).toBeNull();
  });
});

describe('notebookKeyNotice', () => {
  it('tells only a missing key and a key of another provider', () => {
    expect(notebookKeyNotice(key({ reason: 'NO_KEY' }))).toBe('noKey');
    expect(notebookKeyNotice(key({ reason: 'PROVIDER_MISMATCH', hasKey: true }))).toBe(
      'providerMismatch',
    );
  });

  it('tells a course with no model for the notebook yet', () => {
    expect(notebookKeyNotice(key({ reason: 'NO_COURSE_MODEL' }))).toBe('noCourseModel');
  });

  it('says nothing when switched off, without key, or while using the own key', () => {
    expect(notebookKeyNotice(key({ reason: 'SWITCH_OFF' }))).toBeNull();
    expect(notebookKeyNotice(key())).toBeNull();
    expect(notebookKeyNotice(undefined)).toBeNull();
    expect(notebookKeyNotice(key({ source: 'student', reason: 'NO_KEY' }))).toBeNull();
  });

  it('tells a chosen own key that is failing, and nothing for the course key chosen on purpose', () => {
    const failing = key({ source: 'student', choice: 'student', reason: 'KEY_FAILING' });
    expect(notebookKeyNotice(failing)).toBe('keyFailing');
    expect(notebookKeyNotice(key({ choice: 'course', reason: 'CHOSEN_COURSE' }))).toBeNull();
  });
});

describe('notebookKeyChoice', () => {
  it('reads the choice, else the key that answers, else the course key', () => {
    expect(notebookKeyChoice(key({ source: 'course', choice: 'student' }))).toBe('student');
    expect(notebookKeyChoice(key({ source: 'student' }))).toBe('student');
    expect(notebookKeyChoice(undefined)).toBe('course');
  });
});

describe('notebookStudentDailyLimit', () => {
  const ownUsage = {
    unlimited: false,
    lane: 'STUDENT_KEY' as const,
    limit: 300,
    used: 0,
    remaining: 300,
    period: 'DAILY' as const,
    resetsAt: null,
  };

  it('takes the cap of the key, whichever key is chosen', () => {
    const info = { ...legacy, key: key({ studentDailyLimit: 200 }) };
    expect(notebookStudentDailyLimit(info)).toBe(200);
  });

  it('falls back to usage only while the own key answers', () => {
    expect(notebookStudentDailyLimit({ ...legacy, usage: ownUsage })).toBe(300);
    const course = { ...ownUsage, lane: 'COURSE' as const, limit: 40 };
    expect(notebookStudentDailyLimit({ ...legacy, usage: course })).toBeNull();
    expect(notebookStudentDailyLimit(undefined)).toBeNull();
  });
});

describe('resetMoment', () => {
  // Wednesday 18 November 2026, 15:00 local time.
  const now = new Date(2026, 10, 18, 15, 0);
  const at = (...parts: [number, number, number, number, number]): string =>
    new Date(...parts).toISOString();

  it('says today, tomorrow, a weekday or a date, in local time', () => {
    expect(resetMoment(at(2026, 10, 19, 0, 0), now, 'es-AR')).toEqual({
      when: 'tomorrow',
      day: '',
      time: '00:00',
    });
    expect(resetMoment(at(2026, 10, 23, 0, 0), now, 'es-AR')).toEqual({
      when: 'weekday',
      day: 'lunes',
      time: '00:00',
    });
    expect(resetMoment(at(2026, 11, 1, 0, 0), now, 'es-AR')).toMatchObject({
      when: 'date',
      day: '1 de diciembre',
    });
    expect(resetMoment(at(2026, 10, 18, 21, 0), now, 'es-AR')).toEqual({
      when: 'today',
      day: '',
      time: '21:00',
    });
  });

  it('says nothing when the backend does not send when, never a guess', () => {
    expect(resetMoment(null, now, 'es-AR')).toBeNull();
    expect(resetMoment('not a date', now, 'es-AR')).toBeNull();
  });
});

describe('isAhead', () => {
  const now = new Date('2026-11-18T15:00:00Z');

  it('is true only for a valid instant later than now', () => {
    expect(isAhead('2026-11-18T16:00:00Z', now)).toBe(true);
    expect(isAhead('2026-11-18T14:00:00Z', now)).toBe(false);
    expect(isAhead(null, now)).toBe(false);
    expect(isAhead('mañana', now)).toBe(false);
  });
});
