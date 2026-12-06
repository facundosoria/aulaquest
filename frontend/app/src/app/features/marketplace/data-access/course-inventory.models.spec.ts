import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';

import { SystemSettingsService } from '../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../core/format';
import { BackendInventoryItem } from '../../accounting/data-access/accounting-http/backend-accounting.dto';
import { formatDay, toCourseInventoryView } from './course-inventory.models';

function item(overrides: Partial<BackendInventoryItem>): BackendInventoryItem {
  return {
    itemInstanceId: 'i-1',
    itemName: 'Escudo rúnico',
    itemType: 'SHIELD',
    applicableChallengeScope: 'ALL',
    usableInExams: true,
    status: 'AVAILABLE',
    createdDatetime: '2026-09-30T12:00:00Z',
    ...overrides,
  };
}

const i18n = spanishI18n();
let settings: SystemSettingsStub;
let format: RegionalFormatService;

beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

beforeEach(() => {
  settings = createSystemSettingsStub();
  TestBed.configureTestingModule({
    providers: [{ provide: SystemSettingsService, useValue: settings }],
  });
  format = TestBed.inject(RegionalFormatService);
});

describe('toCourseInventoryView', () => {
  it('labels the type and status and formats the purchase day', () => {
    expect(toCourseInventoryView(i18n, format, [item({})])).toEqual([
      {
        id: 'i-1',
        name: 'Escudo rúnico',
        typeLabel: 'Escudo',
        status: { label: 'Disponible', tone: 'success' },
        acquiredOn: '30/09/2026',
      },
    ]);
  });

  it('lists usable items first and the newest first within a status', () => {
    const rows = toCourseInventoryView(i18n, format, [
      item({ itemInstanceId: 'consumed', status: 'CONSUMED' }),
      item({ itemInstanceId: 'old', createdDatetime: '2026-09-01T10:00:00Z' }),
      item({ itemInstanceId: 'equipped', status: 'EQUIPPED' }),
      item({ itemInstanceId: 'new', createdDatetime: '2026-09-29T10:00:00Z' }),
    ]);

    expect(rows.map(row => row.id)).toEqual(['new', 'old', 'equipped', 'consumed']);
  });

  it('shows the raw code of an item type it does not know', () => {
    expect(
      toCourseInventoryView(i18n, format, [item({ itemType: 'MYSTERY_BOX' })])[0]?.typeLabel,
    ).toBe('MYSTERY_BOX');
  });

  it('does not mutate the backend list', () => {
    const items = [
      item({ itemInstanceId: 'b', status: 'CONSUMED' }),
      item({ itemInstanceId: 'a' }),
    ];

    toCourseInventoryView(i18n, format, items);

    expect(items.map(i => i.itemInstanceId)).toEqual(['b', 'a']);
  });

  it('falls back to the raw status code with neutral tone for unknown statuses', () => {
    const rows = toCourseInventoryView(i18n, format, [
      item({ status: 'EXPIRED' as unknown as BackendInventoryItem['status'] }),
    ]);

    expect(rows[0]?.status).toEqual({ label: 'EXPIRED', tone: 'neutral' });
  });

  it('handles empty or missing createdDatetime gracefully without crashing sort or format', () => {
    const rows = toCourseInventoryView(i18n, format, [
      item({ itemInstanceId: 'no-date', createdDatetime: '' }),
      item({ itemInstanceId: 'with-date', createdDatetime: '2026-09-30T12:00:00Z' }),
    ]);

    expect(rows.map(r => r.id)).toEqual(['with-date', 'no-date']);
    expect(rows[1]?.acquiredOn).toBe('');
  });
});

describe('formatDay', () => {
  it('formats a yyyy-MM-dd day as written', () => {
    expect(formatDay('2026-09-30', format)).toBe('30/09/2026');
  });

  it('shows a zoned timestamp in the SYS-02 day, not the UTC one', () => {
    // 01:30 UTC is still the previous day in Cordoba (UTC-3).
    expect(formatDay('2026-10-01T01:30:00Z', format)).toBe('30/09/2026');
    expect(formatDay('2026-09-30T22:30:00-03:00', format)).toBe('30/09/2026');
  });

  it('moves a zoned timestamp to the next day in a zone ahead of UTC', () => {
    settings.settings.update(current => ({ ...current, timeZone: 'Asia/Tokyo' }));

    // 20:00 UTC is 05:00 of the next day in Tokyo (UTC+9).
    expect(formatDay('2026-09-30T20:00:00Z', format)).toBe('01/10/2026');
  });

  it.each(['America/Argentina/Cordoba', 'Asia/Tokyo'])(
    'keeps the written day of an unzoned datetime at 00:00:00 and 23:59:59 in %s',
    timeZone => {
      settings.settings.update(current => ({ ...current, timeZone }));

      expect(formatDay('2026-09-30T00:00:00', format)).toBe('30/09/2026');
      expect(formatDay('2026-09-30T23:59:59', format)).toBe('30/09/2026');
    },
  );

  it('follows a configurable SYS-03 pattern (12h or 24h) for the day', () => {
    settings.settings.update(current => ({ ...current, dateTimeFormat: 'yyyy-MM-dd hh:mm a' }));
    expect(formatDay('2026-09-30T23:59:59', format)).toBe('2026-09-30');
    expect(formatDay('2026-10-01T01:30:00Z', format)).toBe('2026-09-30');

    settings.settings.update(current => ({ ...current, dateTimeFormat: 'MM/dd/yyyy HH:mm' }));
    expect(formatDay('2026-09-30T00:00:00', format)).toBe('09/30/2026');
  });

  it('returns an empty label for missing or malformed values', () => {
    expect(formatDay(null, format)).toBe('');
    expect(formatDay('ayer', format)).toBe('');
  });
});
