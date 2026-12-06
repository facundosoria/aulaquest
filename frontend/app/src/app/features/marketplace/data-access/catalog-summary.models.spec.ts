import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';

import { SystemSettingsService } from '../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../core/format';
import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { lastUpdatedLabel } from './catalog-summary.models';

const i18n = spanishI18n();
const format = { date: (): string => '15/08/2026' };

describe('catalog summary labels', () => {
  describe('lastUpdatedLabel', () => {
    const today = new Date(2026, 9, 1, 9, 0);

    it('says today, yesterday or the days elapsed', () => {
      expect(lastUpdatedLabel(i18n, format, '2026-10-01T23:10:00', today)).toBe('Actualizada hoy');
      expect(lastUpdatedLabel(i18n, format, '2026-09-30T08:00:00', today)).toBe('Actualizada ayer');
      expect(lastUpdatedLabel(i18n, format, '2026-09-21T08:00:00', today)).toBe(
        'Actualizada hace 10 días',
      );
    });

    it('shows the date when the change is a month old or more', () => {
      expect(lastUpdatedLabel(i18n, format, '2026-08-15T08:00:00', today)).toBe(
        'Actualizada el 15/08/2026',
      );
    });

    it('returns an empty label without a valid timestamp', () => {
      expect(lastUpdatedLabel(i18n, format, null, today)).toBe('');
      expect(lastUpdatedLabel(i18n, format, 'ayer', today)).toBe('');
    });

    it('keeps the written calendar day of a zoneless timestamp with the real formatter', () => {
      registerLocaleData(localeEsAr, 'es-AR');
      TestBed.configureTestingModule({
        providers: [{ provide: SystemSettingsService, useValue: createSystemSettingsStub() }],
      });
      const realFormat = TestBed.inject(RegionalFormatService);

      // 22:30 zoneless must not roll over to the 16th in zones behind UTC (e.g. Cordoba).
      expect(lastUpdatedLabel(i18n, realFormat, '2026-08-15T22:30:00', today)).toBe(
        'Actualizada el 15/08/2026',
      );
    });
  });
});
