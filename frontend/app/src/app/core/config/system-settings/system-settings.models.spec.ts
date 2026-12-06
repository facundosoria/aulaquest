import '@angular/compiler';
import { formatDate, formatNumber, registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { beforeAll, describe, expect, it } from 'vitest';

import {
  DEFAULT_SYSTEM_SETTINGS,
  MAX_ORGANIZATION_FAVICON_BYTES,
  MAX_ORGANIZATION_LOGO_BYTES,
  SUPPORTED_CHART_TYPES,
  SUPPORTED_NUMBER_LOCALES,
  SystemSetting,
  isDefaultChartType,
  isOrganizationFavicon,
  isOrganizationLogo,
  parseInstitutionalDomains,
  toSystemSettings,
} from './system-settings.models';

describe('parseInstitutionalDomains', () => {
  it('reads an empty list, as an array or as JSON text, as no restriction', () => {
    expect(parseInstitutionalDomains([])).toEqual([]);
    expect(parseInstitutionalDomains('[]')).toEqual([]);
    expect(parseInstitutionalDomains(' [ ] ')).toEqual([]);
  });

  it('keeps rejecting what is not a usable list', () => {
    expect(parseInstitutionalDomains(['not-a-domain'])).toBeNull();
    expect(parseInstitutionalDomains('   ')).toBeNull();
    expect(parseInstitutionalDomains(42)).toBeNull();
  });

  it('has no default institution: the defaults carry no domain', () => {
    expect(DEFAULT_SYSTEM_SETTINGS.institutionalDomains).toEqual([]);
    expect(DEFAULT_SYSTEM_SETTINGS.institutionalDomain).toBe('');
  });
});

describe('toSystemSettings', () => {
  const entry = (key: string, value: unknown): SystemSetting => ({ key, value, version: 1 });

  it('answers the defaults when nothing arrived', () => {
    expect(toSystemSettings(undefined)).toEqual(DEFAULT_SYSTEM_SETTINGS);
    expect(toSystemSettings([])).toEqual(DEFAULT_SYSTEM_SETTINGS);
  });

  it('types every key the backend returns', () => {
    const settings = toSystemSettings([
      entry('SYS-01', 'en'),
      entry('SYS-02', 'UTC'),
      entry('SYS-03', 'yyyy-MM-dd'),
      entry('SYS-04', 'en-US'),
      entry('SYS-05', { minDays: 1, defaultDays: 14, maxDays: 90 }),
      entry('SYS-06', ['institucion.edu', 'frc.utn.edu.ar', 'gmail.com']),
      entry('SYS-07', 'data:image/png;base64,iVBORw0KGgo='),
      entry('SYS-08', 'data:image/x-icon;base64,AAABAA=='),
      entry('SYS-09', 'bar'),
    ]);

    expect(settings).toEqual({
      language: 'en',
      timeZone: 'UTC',
      dateTimeFormat: 'yyyy-MM-dd',
      numberLocale: 'en-US',
      reportLimits: { minDays: 1, defaultDays: 14, maxDays: 90 },
      institutionalDomains: ['institucion.edu', 'frc.utn.edu.ar', 'gmail.com'],
      institutionalDomain: 'institucion.edu',
      organizationLogo: 'data:image/png;base64,iVBORw0KGgo=',
      organizationFavicon: 'data:image/x-icon;base64,AAABAA==',
      defaultChartType: 'bar',
    });
  });

  it('falls back key by key, keeping the valid ones', () => {
    const settings = toSystemSettings([entry('SYS-01', 'fr'), entry('SYS-03', 'yyyy-MM-dd')]);

    expect(settings.language).toBe('es');
    expect(settings.dateTimeFormat).toBe('yyyy-MM-dd');
    expect(settings.institutionalDomains).toEqual(DEFAULT_SYSTEM_SETTINGS.institutionalDomains);
    expect(settings.institutionalDomain).toBe(DEFAULT_SYSTEM_SETTINGS.institutionalDomain);
  });

  it('keeps valid institutional domains and falls back on invalid ones', () => {
    expect(toSystemSettings([entry('SYS-06', ['custom.edu.ar'])]).institutionalDomains).toEqual([
      'custom.edu.ar',
    ]);
    expect(toSystemSettings([entry('SYS-06', 'custom.edu.ar')]).institutionalDomains).toEqual([
      'custom.edu.ar',
    ]);
    expect(
      toSystemSettings([entry('SYS-06', '["custom.edu.ar", "gmail.com"]')]).institutionalDomains,
    ).toEqual(['custom.edu.ar', 'gmail.com']);
    expect(
      toSystemSettings([entry('SYS-06', ['  @CUSTOM.EDU.AR  ', '@GMAIL.COM'])])
        .institutionalDomains,
    ).toEqual(['custom.edu.ar', 'gmail.com']);
    for (const invalid of [
      '',
      '   ',
      'notadomain',
      'user@domain.com',
      'http://domain.com',
      '192.168.1.1',
      'dominio.123',
      [],
      ['invalid-domain'],
    ]) {
      expect(toSystemSettings([entry('SYS-06', invalid)]).institutionalDomains).toEqual(
        DEFAULT_SYSTEM_SETTINGS.institutionalDomains,
      );
      expect(toSystemSettings([entry('SYS-06', invalid)]).institutionalDomain).toBe(
        DEFAULT_SYSTEM_SETTINGS.institutionalDomain,
      );
    }
  });

  it('ignores a blank text value', () => {
    expect(toSystemSettings([entry('SYS-03', '   ')]).dateTimeFormat).toBe('dd/MM/yyyy HH:mm');
    expect(toSystemSettings([entry('SYS-06', '   ')]).institutionalDomains).toEqual([]);
  });

  it('answers the defaults when the body is not a list', () => {
    const wrapped = { content: [entry('SYS-01', 'en')] } as unknown as SystemSetting[];

    expect(toSystemSettings(wrapped)).toEqual(DEFAULT_SYSTEM_SETTINGS);
  });

  it('rejects a time zone Intl does not know, so the date formatters never throw', () => {
    expect(toSystemSettings([entry('SYS-02', 'America/Cordova')]).timeZone).toBe(
      DEFAULT_SYSTEM_SETTINGS.timeZone,
    );
    expect(toSystemSettings([entry('SYS-02', 'Europe/Madrid')]).timeZone).toBe('Europe/Madrid');
  });

  // Valid for Intl and accepted by the backend, but the front has no locale data for them.
  for (const locale of ['es-ES', 'es-MX', 'pt-BR', 'es_AR!', 'en']) {
    it(`falls back to the default number locale for ${locale}`, () => {
      expect(toSystemSettings([entry('SYS-04', locale)]).numberLocale).toBe(
        DEFAULT_SYSTEM_SETTINGS.numberLocale,
      );
    });
  }

  it('keeps every supported number locale', () => {
    for (const locale of SUPPORTED_NUMBER_LOCALES) {
      expect(toSystemSettings([entry('SYS-04', locale)]).numberLocale).toBe(locale);
    }
  });

  describe('with the locale data the app registers', () => {
    // Same registration as core/i18n/provide-i18n.ts; `en` ships with Angular.
    beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

    for (const locale of SUPPORTED_NUMBER_LOCALES) {
      it(`formats numbers and dates with ${locale} without NG0701`, () => {
        expect(() => formatNumber(1234567.89, locale)).not.toThrow();
        expect(() => formatDate('2026-10-17T18:00:00Z', 'dd/MM/yyyy HH:mm', locale)).not.toThrow();
      });
    }
  });

  it('skips items that are not objects instead of breaking every key', () => {
    const settings = toSystemSettings([
      null,
      'SYS-01',
      entry('SYS-03', 'yyyy-MM-dd'),
    ] as unknown as SystemSetting[]);
    expect(settings.dateTimeFormat).toBe('yyyy-MM-dd');
    expect(settings.language).toBe(DEFAULT_SYSTEM_SETTINGS.language);
  });

  // Rejected by the backend too: other letters, quoted text, no date part or too long.
  for (const pattern of [
    'EEE dd/MM/yyyy',
    "dd 'de' MM yyyy",
    'HH:mm',
    'foo',
    `dd/MM/yyyy${' '.repeat(31)}`,
  ]) {
    it(`falls back to the default date format for "${pattern}"`, () => {
      expect(toSystemSettings([entry('SYS-03', pattern)]).dateTimeFormat).toBe(
        DEFAULT_SYSTEM_SETTINGS.dateTimeFormat,
      );
    });
  }

  // Accepted by the backend (SystemSettingRules), so the front must keep them, not the default.
  for (const pattern of ['yyyy-MM-dd HH.mm', 'dd/MM/yyyy HH:mm:ss', 'dd/MM/yyyy hh:mm a']) {
    it(`keeps the date format the backend accepts: ${pattern}`, () => {
      expect(toSystemSettings([entry('SYS-03', pattern)]).dateTimeFormat).toBe(pattern);
    });
  }

  const invalidReportLimits: [string, unknown][] = [
    ['min above max', { minDays: 200, defaultDays: 30, maxDays: 180 }],
    ['default outside the range', { minDays: 7, defaultDays: 365, maxDays: 180 }],
    ['a decimal', { minDays: 7.5, defaultDays: 30, maxDays: 180 }],
    ['a zero', { minDays: 0, defaultDays: 30, maxDays: 180 }],
    ['a missing field', { minDays: 7, maxDays: 180 }],
    ['text instead of an object', '7-30-180'],
  ];

  for (const [description, value] of invalidReportLimits) {
    it(`rejects report limits with ${description}`, () => {
      expect(toSystemSettings([entry('SYS-05', value)]).reportLimits).toEqual(
        DEFAULT_SYSTEM_SETTINGS.reportLimits,
      );
    });
  }

  it('keeps a valid organization logo and falls back to none for anything else', () => {
    const logo = 'data:image/webp;base64,UklGRg==';
    expect(toSystemSettings([entry('SYS-07', logo)]).organizationLogo).toBe(logo);
    expect(toSystemSettings([entry('SYS-07', null)]).organizationLogo).toBeNull();

    for (const value of [
      'https://cdn.example/logo.png',
      'data:image/gif;base64,R0lGODlh',
      'data:image/png,not-base64',
      'javascript:alert(1)',
      '',
      'not a logo',
    ]) {
      expect(toSystemSettings([entry('SYS-07', value)]).organizationLogo).toBeNull();
    }
  });

  it('rejects a logo larger than 512 KB', () => {
    const oversized = `data:image/png;base64,${'A'.repeat(Math.ceil(MAX_ORGANIZATION_LOGO_BYTES / 3) * 4)}`;
    expect(isOrganizationLogo(oversized)).toBe(false);
    expect(toSystemSettings([entry('SYS-07', oversized)]).organizationLogo).toBeNull();
  });

  it('keeps a valid organization favicon and falls back to none for anything else', () => {
    const ico = 'data:image/x-icon;base64,AAABAA==';
    expect(toSystemSettings([entry('SYS-08', ico)]).organizationFavicon).toBe(ico);
    expect(toSystemSettings([entry('SYS-08', null)]).organizationFavicon).toBeNull();

    for (const value of [
      'https://cdn.example/favicon.ico',
      'data:image/gif;base64,R0lGODlh',
      'data:image/png,not-base64',
      'javascript:alert(1)',
      '',
      'not a favicon',
    ]) {
      expect(toSystemSettings([entry('SYS-08', value)]).organizationFavicon).toBeNull();
    }
  });

  it('rejects a favicon larger than 512 KB', () => {
    const oversized = `data:image/x-icon;base64,${'A'.repeat(Math.ceil(MAX_ORGANIZATION_FAVICON_BYTES / 3) * 4)}`;
    expect(isOrganizationFavicon(oversized)).toBe(false);
    expect(toSystemSettings([entry('SYS-08', oversized)]).organizationFavicon).toBeNull();
  });

  it('keeps every supported default chart type and falls back to donut for anything else', () => {
    for (const chartType of SUPPORTED_CHART_TYPES) {
      expect(isDefaultChartType(chartType)).toBe(true);
      expect(toSystemSettings([entry('SYS-09', chartType)]).defaultChartType).toBe(chartType);
    }

    for (const invalid of ['line', 'pie', 'DONUT', '', null, 42]) {
      expect(isDefaultChartType(invalid)).toBe(false);
      expect(toSystemSettings([entry('SYS-09', invalid)]).defaultChartType).toBe('donut');
    }
  });
});
