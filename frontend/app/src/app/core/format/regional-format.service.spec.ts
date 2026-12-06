import '@angular/compiler';
import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { Injector } from '@angular/core';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';

import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
  SystemSettings,
} from '../config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../config/system-settings/system-settings.testing';
import { RegionalFormatService } from './regional-format.service';

/** 20/10/2026 17:30 UTC, 14:30 in Córdoba. */
const INSTANT = '2026-10-20T17:30:00Z';

describe('RegionalFormatService', () => {
  let settings: SystemSettingsStub;
  let service: RegionalFormatService;

  const useSettings = (changes: Partial<SystemSettings>): void =>
    settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, ...changes });

  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  beforeEach(() => {
    settings = createSystemSettingsStub();
    const injector = Injector.create({
      providers: [{ provide: SystemSettingsService, useValue: settings }, RegionalFormatService],
    });
    service = injector.get(RegionalFormatService);
  });

  it('formats with the defaults while the settings have not arrived', () => {
    expect(service.dateTime(INSTANT)).toBe('20/10/2026 14:30');
    expect(service.date(INSTANT)).toBe('20/10/2026');
    expect(service.time(INSTANT)).toBe('14:30');
    expect(service.number(1234.5)).toBe('1.234,5');
    expect(service.numberLocale()).toBe('es-AR');
    expect(service.numberSeparators()).toEqual({
      thousand: '.',
      decimal: ',',
      csvDelimiter: ';',
    });
  });

  describe('a day stored as midnight UTC', () => {
    it('keeps its day in date(), whatever the SYS-02 zone', () => {
      // GIVEN a backend that stores a calendar day as the instant 00:00 UTC (Córdoba is UTC-3)
      expect(service.date('2026-10-20T00:00:00Z')).toBe('20/10/2026');
      expect(service.date('2026-10-20T00:00:00.000Z')).toBe('20/10/2026');
      expect(service.date('2026-10-20T00:00:00+00:00')).toBe('20/10/2026');
    });

    it('is still a real instant in dateTime() and time()', () => {
      expect(service.dateTime('2026-10-20T00:00:00Z')).toBe('19/10/2026 21:00');
      expect(service.time('2026-10-20T00:00:00Z')).toBe('21:00');
    });

    it('does not turn another early-morning UTC instant into a stored day', () => {
      expect(service.date('2026-10-20T00:30:00Z')).toBe('19/10/2026');
    });

    it('lets an explicit zone win', () => {
      expect(service.date('2026-10-20T00:00:00Z', 'America/Argentina/Cordoba')).toBe('19/10/2026');
    });
  });

  describe('time in another zone', () => {
    it('reads the clock of the zone it is given instead of SYS-02, with the SYS-03 time', () => {
      // 17:30 UTC: 14:30 in Córdoba (SYS-02), 02:30 of the next day in Tokyo
      expect(service.time(INSTANT)).toBe('14:30');
      expect(service.time(INSTANT, 'Asia/Tokyo')).toBe('02:30');
    });

    it('writes that clock in 12 hours when SYS-03 says so', () => {
      useSettings({ dateTimeFormat: 'dd/MM/yyyy hh:mm a', numberLocale: 'en-US' });

      expect(service.time(INSTANT, 'Asia/Tokyo')).toBe('02:30 AM');
    });
  });

  describe('calendarDay and todayKey', () => {
    it('answers the key of a stored day, and the SYS-02 day of a real instant', () => {
      expect(service.calendarDay('2026-10-20')).toBe('2026-10-20');
      expect(service.calendarDay('2026-10-20T00:00:00Z')).toBe('2026-10-20');
      expect(service.calendarDay('2026-10-20T00:30:00Z')).toBe('2026-10-19');
      expect(service.calendarDay(null)).toBe('');
    });

    it('answers today in the SYS-02 zone, not in the browser one', () => {
      // 02:30 UTC is still the 19th in Córdoba
      expect(service.todayKey(new Date('2026-10-20T02:30:00Z'))).toBe('2026-10-19');
      useSettings({ timeZone: 'Asia/Tokyo' });
      expect(service.todayKey(new Date('2026-10-20T02:30:00Z'))).toBe('2026-10-20');
    });
  });

  it('follows SYS-03 as soon as an ADMIN changes it (HU19, scenario 1)', () => {
    useSettings({ dateTimeFormat: 'yyyy-MM-dd HH:mm' });

    expect(service.dateTime(INSTANT)).toBe('2026-10-20 14:30');
    expect(service.date(INSTANT)).toBe('2026-10-20');
  });

  it('shows the time with the time part of SYS-03', () => {
    useSettings({ dateTimeFormat: 'dd/MM/yyyy hh:mm a', numberLocale: 'en-US' });

    expect(service.time(INSTANT)).toBe('02:30 PM');
  });

  it('shows the time with seconds in the pattern of SYS-03', () => {
    expect(service.timeWithSeconds('2026-10-20T17:30:05Z')).toBe('14:30:05');

    useSettings({ dateTimeFormat: 'dd/MM/yyyy hh:mm a', numberLocale: 'en-US' });

    expect(service.timeWithSeconds('2026-10-20T17:30:05Z')).toBe('02:30:05 PM');
  });

  it('reads the day in the zone it is given instead of SYS-02', () => {
    // 01:00 UTC is still the previous day in Córdoba (22:00), and a real moment, not a stored day.
    expect(service.date('2026-10-24T01:00:00Z')).toBe('23/10/2026');
    expect(service.date('2026-10-24T01:00:00Z', 'UTC')).toBe('24/10/2026');
  });

  it('moves the instant to the SYS-02 zone', () => {
    useSettings({ timeZone: 'UTC' });

    expect(service.dateTime(INSTANT)).toBe('20/10/2026 17:30');
  });

  it('keys a day in the SYS-02 zone and answers today and yesterday there', () => {
    useSettings({ timeZone: 'America/Argentina/Buenos_Aires' });

    expect(service.dayKey('2026-10-20T00:30:00Z')).toBe('2026-10-19');
    expect(service.todayAndYesterdayKeys(new Date('2026-10-20T01:00:00Z'))).toEqual({
      today: '2026-10-19',
      yesterday: '2026-10-18',
    });
  });

  it('computes yesterday from the civil date, across a daylight saving change', () => {
    // Madrid went back to winter time on 2026-10-25 (that day lasts 25 hours).
    useSettings({ timeZone: 'Europe/Madrid' });

    expect(service.todayAndYesterdayKeys(new Date('2026-10-25T23:30:00Z'))).toEqual({
      today: '2026-10-26',
      yesterday: '2026-10-25',
    });
    expect(service.todayAndYesterdayKeys(new Date('2026-10-25T12:00:00Z'))).toEqual({
      today: '2026-10-25',
      yesterday: '2026-10-24',
    });
  });

  it('uses the SYS-04 separators for numbers', () => {
    useSettings({ numberLocale: 'en-US' });

    expect(service.number(1234.5, '1.2-2')).toBe('1,234.50');
    expect(service.numberLocale()).toBe('en-US');
    expect(service.numberSeparators()).toEqual({
      thousand: ',',
      decimal: '.',
      csvDelimiter: ',',
    });
  });

  it('falls back to dd/MM/yyyy for the date when SYS-03 has no date part (HU19 CA3)', () => {
    useSettings({ dateTimeFormat: 'HH:mm' });

    expect(service.date(INSTANT)).toBe('20/10/2026');
  });
});
