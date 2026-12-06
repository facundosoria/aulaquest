import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';

import { DEFAULT_SYSTEM_SETTINGS, SystemSettingsService } from '../config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../format/regional-format.service';
import { localTimeIn } from './profile-place.util';

/** 20/10/2026 17:30 UTC: 02:30 of the next day in Tokyo. */
const NOW = Date.parse('2026-10-20T17:30:00Z');

describe('localTimeIn', () => {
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

  it('reads the clock of the person zone with the SYS-03 time, in 24 hours by default', () => {
    expect(localTimeIn('Asia/Tokyo', format, NOW)).toBe('02:30');
    expect(localTimeIn('America/Argentina/Cordoba', format, NOW)).toBe('14:30');
  });

  it('writes the clock in 12 hours only when SYS-03 says so, not because of the language', () => {
    settings.settings.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      dateTimeFormat: 'dd/MM/yyyy hh:mm a',
      numberLocale: 'en-US',
    });

    expect(localTimeIn('Asia/Tokyo', format, NOW)).toBe('02:30 AM');
  });

  it('says nothing without a zone or with one the browser does not know', () => {
    expect(localTimeIn(null, format, NOW)).toBeNull();
    expect(localTimeIn(undefined, format, NOW)).toBeNull();
    expect(localTimeIn('Nowhere/Zone', format, NOW)).toBeNull();
  });
});
