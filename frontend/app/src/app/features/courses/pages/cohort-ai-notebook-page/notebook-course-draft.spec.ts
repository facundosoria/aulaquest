import { expect } from 'vitest';

import {
  ceilingOf,
  changeOf,
  draftOf,
  firstDayOf,
  invalidFields,
  wholeNumber,
} from './notebook-course-draft';
import { ownKeyFixture, settingsFixture, withOwnCap } from './notebook-course-settings.testing';

describe('notebook course draft', () => {
  it('reads what rules in the course', () => {
    expect(draftOf(settingsFixture())).toEqual({
      period: 'WEEKLY',
      day: '1',
      hour: '0',
      minute: '00',
      limit: '200',
      files: '10',
      mb: '20',
      links: '10',
      ownCap: '',
      notebookEnabled: true,
      studentKeyEnabled: true,
    });
  });

  it('caps the daily cap of the own key at the institution value, sent as null when equal', () => {
    const settings = withOwnCap(ownKeyFixture());
    const draft = draftOf(settings);
    expect(draft.ownCap).toBe('300');
    expect(changeOf(settings, draft)).toEqual(
      expect.objectContaining({ studentKeyDailyLimit: null }),
    );
    expect(changeOf(settings, { ...draft, ownCap: '120' })).toEqual(
      expect.objectContaining({ studentKeyDailyLimit: 120 }),
    );
    expect(invalidFields(settings, { ...draft, ownCap: '301' })).toEqual(['ownCap']);
    expect(invalidFields(settings, { ...draft, ownCap: '0' })).toEqual(['ownCap']);
    expect(invalidFields(settings, { ...draft, ownCap: '300' })).toEqual([]);
    expect(draftOf(withOwnCap(ownKeyFixture(), 150)).ownCap).toBe('150');
  });

  it('leaves the daily cap of the own key out with a backend that does not have it', () => {
    const settings = ownKeyFixture();
    expect(changeOf(settings, draftOf(settings))).not.toHaveProperty('studentKeyDailyLimit');
    expect(invalidFields(settings, { ...draftOf(settings), ownCap: '' })).toEqual([]);
  });

  it('sends null for what equals the institution, so it keeps following it', () => {
    const settings = ownKeyFixture();
    expect(changeOf(settings, draftOf(settings))).toEqual({
      interactionPeriod: null,
      resetDay: null,
      resetHour: null,
      resetMinute: null,
      interactionLimit: null,
      maxFiles: null,
      maxFileMb: null,
      maxLinksAndNotes: null,
      notebookEnabled: null,
      studentKeyEnabled: null,
    });
  });

  it('sends the period with its day and the hour and minutes apart', () => {
    const settings = ownKeyFixture();
    const draft = {
      ...draftOf(settings),
      period: 'MONTHLY' as const,
      day: '0',
      hour: '8',
      minute: '5',
    };
    expect(changeOf(settings, { ...draft, limit: '800' })).toMatchObject({
      interactionPeriod: 'MONTHLY',
      resetDay: 0,
      resetHour: 8,
      resetMinute: 5,
      interactionLimit: null,
    });
    expect(changeOf(settings, { ...draft, period: 'DAILY', day: '', limit: '30' })).toMatchObject({
      interactionPeriod: 'DAILY',
      resetDay: null,
      interactionLimit: 30,
    });
  });

  it('turns the switches off only as false', () => {
    const settings = ownKeyFixture();
    const draft = {
      ...draftOf(settings),
      notebookEnabled: false,
      studentKeyEnabled: false,
    };
    expect(changeOf(settings, draft)).toMatchObject({
      notebookEnabled: false,
      studentKeyEnabled: false,
    });
  });

  it('has no cap but the upload limit, since the teacher only edits with their own key', () => {
    const settings = ownKeyFixture();
    const high = { ...draftOf(settings), limit: '5000', files: '500', mb: '25' };
    expect(invalidFields(settings, high)).toEqual([]);
    expect(invalidFields(settings, { ...high, mb: '26' })).toEqual(['mb']);
    expect(ceilingOf(settings, 'limit')).toBeNull();
    expect(ceilingOf(settings, 'files')).toBeNull();
    expect(ceilingOf(settings, 'mb')).toBe(25);
    expect(ceilingOf(settings, 'links')).toBeNull();
  });

  it('sends a links and notes top of its own, with no cap but over 0', () => {
    const settings = ownKeyFixture();
    const draft = { ...draftOf(settings), links: '40' };
    expect(changeOf(settings, draft)).toMatchObject({ maxLinksAndNotes: 40, maxFiles: null });
    expect(invalidFields(settings, draft)).toEqual([]);
    expect(invalidFields(settings, { ...draft, links: '0' })).toEqual(['links']);
  });

  it('refuses a bad time, a missing day and a zero', () => {
    const settings = ownKeyFixture();
    const draft = draftOf(settings);
    expect(
      invalidFields(settings, {
        ...draft,
        hour: '24',
        minute: '60',
        day: '',
        limit: '0',
      }),
    ).toEqual(['hour', 'minute', 'day', 'limit']);
  });

  it('reads whole numbers and the first day of each period', () => {
    expect(wholeNumber(' 12 ')).toBe(12);
    expect(wholeNumber('1.5')).toBeNull();
    expect(wholeNumber('-1')).toBeNull();
    expect(firstDayOf('DAILY')).toBe('');
    expect(firstDayOf('MONTHLY')).toBe('1');
  });
});
