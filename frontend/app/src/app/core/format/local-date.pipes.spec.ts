import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';
import { beforeAll, describe, expect, it } from 'vitest';

import { DEFAULT_SYSTEM_SETTINGS, SystemSettingsService } from '../config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../config/system-settings/system-settings.testing';
import { LocalDateTimePipe, LocalDayPipe } from './local-date.pipes';

/** 24/10/2026 18:45 UTC, 15:45 in Córdoba. */
const INSTANT = '2026-10-24T18:45:00Z';

function setup(): {
  day: LocalDayPipe;
  dateTime: LocalDateTimePipe;
  settings: SystemSettingsStub;
} {
  const settings = createSystemSettingsStub();
  TestBed.configureTestingModule({
    providers: [
      { provide: SystemSettingsService, useValue: settings },
      LocalDayPipe,
      LocalDateTimePipe,
    ],
  });
  return {
    day: TestBed.inject(LocalDayPipe),
    dateTime: TestBed.inject(LocalDateTimePipe),
    settings,
  };
}

describe('local date pipes', () => {
  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  it('writes the day with the date part of SYS-03', () => {
    const { day, settings } = setup();
    expect(day.transform(INSTANT)).toBe('24/10/2026');

    settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, dateTimeFormat: 'yyyy-MM-dd HH:mm' });

    expect(day.transform(INSTANT)).toBe('2026-10-24');
  });

  it('reads a midnight-UTC day in UTC so it does not move west of it', () => {
    const { day } = setup();
    expect(day.transform('2026-10-24T00:00:00Z', 'UTC')).toBe('24/10/2026');
  });

  it('writes day and time in 24 hours by default, whatever the language', () => {
    const { dateTime } = setup();
    expect(dateTime.transform(INSTANT)).toBe('24/10/2026 15:45');
  });

  it('writes day and time in 12 hours only when SYS-03 says so', () => {
    const { dateTime, settings } = setup();
    settings.settings.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      dateTimeFormat: 'dd/MM/yyyy hh:mm a',
      numberLocale: 'en-US',
    });

    expect(dateTime.transform(INSTANT)).toBe('24/10/2026 03:45 PM');
  });

  it('returns an empty text for a missing value', () => {
    const { day, dateTime } = setup();
    expect([day.transform(null), dateTime.transform(undefined)]).toEqual(['', '']);
  });
});
