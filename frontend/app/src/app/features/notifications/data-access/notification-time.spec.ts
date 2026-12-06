import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';

import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
} from '../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../core/format/regional-format.service';
import type { UserNotification } from './models/notification.model';
import { absoluteTime, dayLabel, groupByDay, relativeTime } from './notification-time';

registerLocaleData(localeEsAr);

/** 23/10/2026 18:00 UTC, 15:00 in Córdoba (UTC-3): fixed instants keep the specs zone-independent. */
const NOW = new Date('2026-10-23T18:00:00Z');

function ago(ms: number): string {
  return new Date(NOW.getTime() - ms).toISOString();
}

function notice(id: string, createdAt: string, isRead = false): UserNotification {
  return { id, userId: 'u', title: id, body: '', isRead, createdAt, targetUrl: null };
}

describe('notification time', () => {
  let settings: SystemSettingsStub;
  let format: RegionalFormatService;

  beforeEach(() => {
    settings = createSystemSettingsStub();
    TestBed.configureTestingModule({
      providers: [{ provide: SystemSettingsService, useValue: settings }],
    });
    format = TestBed.inject(RegionalFormatService);
  });

  describe('relativeTime', () => {
    it('says "now" for a notice that just arrived', () => {
      expect(relativeTime(ago(10_000), NOW, 'es', format)).toBe('Ahora');
    });

    it('counts minutes and hours, capitalized', () => {
      expect(relativeTime(ago(4 * 60_000), NOW, 'es', format)).toBe('Hace 4 minutos');
      expect(relativeTime(ago(3 * 3_600_000), NOW, 'es', format)).toBe('Hace 3 horas');
    });

    it('abbreviates the units in the short style', () => {
      expect(relativeTime(ago(4 * 60_000), NOW, 'es', format, 'short')).toBe('Hace 4 min');
    });

    it('says "yesterday" for the previous calendar day', () => {
      // 20:00 of the 22nd in Córdoba
      expect(relativeTime('2026-10-22T23:00:00Z', NOW, 'es', format)).toBe('Ayer');
    });

    it('counts the calendar day in the SYS-02 zone, not in the browser one', () => {
      // 02:00 UTC of the 23rd is 23:00 of the 22nd in Córdoba: yesterday there, today in UTC
      expect(relativeTime('2026-10-23T02:00:00Z', NOW, 'es', format)).toBe('Ayer');
      settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, timeZone: 'UTC' });
      expect(relativeTime('2026-10-23T02:00:00Z', NOW, 'es', format)).toBe('Hace 16 horas');
    });

    it('shows the date with the SYS-03 pattern once the notice is a week old', () => {
      expect(relativeTime('2026-10-01T13:00:00Z', NOW, 'es', format)).toBe('01/10/2026');
      settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, dateTimeFormat: 'yyyy-MM-dd HH:mm' });
      expect(relativeTime('2026-10-01T13:00:00Z', NOW, 'es', format)).toBe('2026-10-01');
    });

    it('returns an unreadable date as it came', () => {
      expect(relativeTime('not a date', NOW, 'es', format)).toBe('not a date');
      expect(absoluteTime('not a date', format)).toBe('not a date');
    });
  });

  describe('absoluteTime', () => {
    it('writes the SYS-03 date and time in the SYS-02 zone', () => {
      expect(absoluteTime('2026-10-23T17:30:00Z', format)).toBe('23/10/2026 14:30');
    });

    it('follows a 12-hour SYS-03', () => {
      settings.settings.set({
        ...DEFAULT_SYSTEM_SETTINGS,
        dateTimeFormat: 'dd/MM/yyyy hh:mm a',
        numberLocale: 'en-US',
      });
      expect(absoluteTime('2026-10-23T17:30:00Z', format)).toBe('23/10/2026 02:30 PM');
    });
  });

  describe('dayLabel', () => {
    it('names today and yesterday', () => {
      expect(dayLabel(new Date('2026-10-23T11:00:00Z'), NOW, 'es', format)).toBe('hoy');
      expect(dayLabel(new Date('2026-10-22T11:00:00Z'), NOW, 'es', format)).toBe('ayer');
    });

    it('shows older days as a date with the SYS-03 pattern, year included', () => {
      expect(dayLabel(new Date('2026-10-01T15:00:00Z'), NOW, 'es', format)).toBe('01/10/2026');
      expect(dayLabel(new Date('2025-10-01T15:00:00Z'), NOW, 'es', format)).toBe('01/10/2025');
    });

    it('moves the limit between yesterday and today with the SYS-02 zone', () => {
      const early = new Date('2026-10-23T02:00:00Z');
      expect(dayLabel(early, NOW, 'es', format)).toBe('ayer');
      settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, timeZone: 'UTC' });
      expect(dayLabel(early, NOW, 'es', format)).toBe('hoy');
    });
  });

  describe('groupByDay', () => {
    it('groups consecutive notices of the same day and counts their unread ones', () => {
      const groups = groupByDay(
        [
          notice('a', '2026-10-23T17:00:00Z'),
          notice('b', '2026-10-23T12:00:00Z', true),
          notice('c', '2026-10-22T21:00:00Z'),
        ],
        NOW,
        'es',
        format,
      );

      expect(
        groups.map(group => [group.label, group.items.map(item => item.id), group.unread]),
      ).toEqual([
        ['hoy', ['a', 'b'], 1],
        ['ayer', ['c'], 1],
      ]);
    });

    it('keys each group with its SYS-02 day', () => {
      const groups = groupByDay([notice('a', '2026-10-23T02:00:00Z')], NOW, 'es', format);

      expect(groups.map(group => group.key)).toEqual(['2026-10-22']);
    });

    it('keeps a notice with an unreadable date in the group before it', () => {
      const groups = groupByDay(
        [notice('a', '2026-10-23T17:00:00Z'), notice('b', 'broken')],
        NOW,
        'es',
        format,
      );

      expect(groups.length).toBe(1);
      expect(groups[0].items.map(item => item.id)).toEqual(['a', 'b']);
    });

    it('returns no groups for an empty page', () => {
      expect(groupByDay([], NOW, 'es', format)).toEqual([]);
    });
  });
});
