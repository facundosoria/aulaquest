// @vitest-environment jsdom
import '@angular/compiler';
import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { describe, expect, it } from 'vitest';

import {
  DEFAULT_SYSTEM_SETTINGS,
  MAX_ORGANIZATION_FAVICON_BYTES,
  MAX_ORGANIZATION_LOGO_BYTES,
  SUPPORTED_CHART_TYPES,
  SUPPORTED_NUMBER_LOCALES,
  SystemSettings,
  toSystemSettings,
} from '../../../../../core/config/system-settings';

import {
  CHART_TYPE_OPTION_KEYS,
  DATE_TIME_FORMATS,
  MAX_TRUSTED_DEVICES,
  NUMBER_LOCALES,
  NUMBER_LOCALE_NAME_KEYS,
  ReportLimitsDraft,
  SystemSettingsDraft,
  applyTimeCycle,
  changedSettings,
  dirtyFields,
  extractTimeCycle,
  formatDatePreview,
  formatNumberPreview,
  isDirty,
  isSelectableTimeCycle,
  organizationFaviconType,
  organizationLogoType,
  parseDomainInputs,
  parseTrustedDevices,
  readOrganizationFavicon,
  readOrganizationLogo,
  rebaseDraft,
  sameDomains,
  sameTrustedDevices,
  toDraft,
  validateInstitutionalDomain,
  validateInstitutionalDomains,
  validateNewDomainInput,
  validateOrganizationFaviconFile,
  validateOrganizationLogoFile,
  validateReportLimits,
  validateTrustedDevices,
  withCurrent,
  zoneOffset,
} from './system-settings-form';

registerLocaleData(localeEsAr, 'es-AR');

const limits = (minDays: string, defaultDays: string, maxDays: string): ReportLimitsDraft => ({
  minDays,
  defaultDays,
  maxDays,
});

describe('system settings form', () => {
  it('offers only the number locales the front can format, each with a name', () => {
    expect(NUMBER_LOCALES).toEqual(SUPPORTED_NUMBER_LOCALES);
    expect(Object.keys(NUMBER_LOCALE_NAME_KEYS).sort()).toEqual([...NUMBER_LOCALES].sort());
  });

  it('maps every supported chart type to a translation key', () => {
    expect(Object.keys(CHART_TYPE_OPTION_KEYS)).toEqual([...SUPPORTED_CHART_TYPES]);
  });

  it('offers only date formats the front keeps once saved', () => {
    for (const pattern of DATE_TIME_FORMATS) {
      const saved = toSystemSettings([{ key: 'SYS-03', value: pattern, version: 1 }]);
      expect(saved.dateTimeFormat).toBe(pattern);
    }
  });

  describe('time cycle', () => {
    it('defaults to the 24-hour clock', () => {
      expect(extractTimeCycle(DEFAULT_SYSTEM_SETTINGS.dateTimeFormat)).toBe('24h');
      expect(extractTimeCycle(DATE_TIME_FORMATS[0])).toBe('24h');
    });

    it.each([
      ['dd/MM/yyyy HH:mm', '24h'],
      ['d/M/yy H:mm', '24h'],
      ['dd/MM/yyyy hh:mm a', '12h'],
      ['d/M/yy h:mm a', '12h'],
      ['dd/MM/yyyy', 'none'],
      ['yyyy-MM-dd', 'none'],
    ])('reads the cycle of %s as %s', (pattern, cycle) => {
      expect(extractTimeCycle(pattern)).toBe(cycle);
    });

    it.each([
      ['dd/MM/yyyy HH:mm', 'dd/MM/yyyy hh:mm a'],
      ['dd/MM/yyyy HH:mm:ss', 'dd/MM/yyyy hh:mm:ss a'],
      ['d/M/yy H:mm', 'd/M/yy h:mm a'],
      ['dd/MM/yyyy HH', 'dd/MM/yyyy hh a'],
    ])('switches %s to the 12-hour %s', (pattern, twelveHour) => {
      expect(applyTimeCycle(pattern, '12h')).toBe(twelveHour);
    });

    it.each([
      ['dd/MM/yyyy hh:mm a', 'dd/MM/yyyy HH:mm'],
      ['dd/MM/yyyy hh:mm:ss a', 'dd/MM/yyyy HH:mm:ss'],
      ['dd/MM/yyyy h:mm a', 'dd/MM/yyyy H:mm'],
      ['a hh:mm dd/MM/yyyy', 'HH:mm dd/MM/yyyy'],
      ['dd/MM/yyyy a hh:mm', 'dd/MM/yyyy HH:mm'],
    ])('switches %s to the 24-hour %s, without a stray day period', (pattern, twentyFourHour) => {
      expect(applyTimeCycle(pattern, '24h')).toBe(twentyFourHour);
    });

    it('leaves a date-only pattern untouched, whatever the cycle', () => {
      expect(applyTimeCycle('dd/MM/yyyy', '12h')).toBe('dd/MM/yyyy');
      expect(applyTimeCycle('dd/MM/yyyy', '24h')).toBe('dd/MM/yyyy');
    });

    it('is idempotent: a pattern already in the cycle comes back as it was', () => {
      expect(applyTimeCycle('dd/MM/yyyy HH:mm', '24h')).toBe('dd/MM/yyyy HH:mm');
      expect(applyTimeCycle('dd/MM/yyyy hh:mm a', '12h')).toBe('dd/MM/yyyy hh:mm a');
    });

    it('keeps every offered format inside the offered list, and gets it back on the way back', () => {
      for (const pattern of DATE_TIME_FORMATS) {
        expect(DATE_TIME_FORMATS).toContain(applyTimeCycle(pattern, '12h'));
        expect(DATE_TIME_FORMATS).toContain(applyTimeCycle(pattern, '24h'));

        const cycle = extractTimeCycle(pattern);
        if (!isSelectableTimeCycle(cycle)) continue;
        const other = cycle === '24h' ? '12h' : '24h';
        expect(applyTimeCycle(applyTimeCycle(pattern, other), cycle)).toBe(pattern);
      }
    });

    it('accepts only the 12h and 24h cycles from the selector', () => {
      expect(isSelectableTimeCycle('12h')).toBe(true);
      expect(isSelectableTimeCycle('24h')).toBe(true);
      expect(isSelectableTimeCycle('none')).toBe(false);
      expect(isSelectableTimeCycle('')).toBe(false);
    });
  });

  it('starts the draft from the saved settings, with the limits as text', () => {
    expect(toDraft(DEFAULT_SYSTEM_SETTINGS)).toEqual({
      organizationLogo: '',
      organizationFavicon: '',
      language: 'es',
      timeZone: 'America/Argentina/Cordoba',
      dateTimeFormat: 'dd/MM/yyyy HH:mm',
      numberLocale: 'es-AR',
      reportLimits: limits('7', '30', '180'),
      institutionalDomains: [],
      institutionalDomain: '',
      viewMode: 'cards',
      pageSize: 10,
      defaultChartType: 'donut',
    });
  });

  it('keeps a saved value that is not among the offered ones first', () => {
    expect(withCurrent(['a', 'b'], 'b')).toEqual(['a', 'b']);
    expect(withCurrent(['a', 'b'], 'z')).toEqual(['z', 'a', 'b']);
  });

  it('reads the offset of a time zone and falls back to UTC for an unknown one', () => {
    expect(zoneOffset('America/Argentina/Cordoba')).toBe('-0300');
    expect(zoneOffset('UTC')).toBe('+0000');
    expect(zoneOffset('Mars/Olympus')).toBe('+0000');
  });

  it('previews a date in the chosen pattern and zone', () => {
    expect(formatDatePreview('dd/MM/yyyy HH:mm', 'America/Argentina/Cordoba', 'es-AR')).toBe(
      '25/10/2026 14:45',
    );
    expect(formatDatePreview('yyyy-MM-dd HH:mm', 'UTC', 'en-US')).toBe('2026-10-25 17:45');
  });

  it('previews a number in the chosen locale', () => {
    expect(formatNumberPreview('es-AR')).toBe('1.234.567,89');
    expect(formatNumberPreview('en-US')).toBe('1,234,567.89');
    expect(formatNumberPreview('not a locale!')).toBeNull();
  });

  it('accepts report limits in order and within range', () => {
    expect(validateReportLimits(limits('7', '30', '180'))).toEqual({});
    expect(validateReportLimits(limits('1', '1', '366'))).toEqual({});
  });

  it('rejects days that are not whole numbers between 1 and 366', () => {
    expect(validateReportLimits(limits('0', '30', '180')).minDays).toBe(
      'admin.settings.errors.days',
    );
    expect(validateReportLimits(limits('7', '7.5', '180')).defaultDays).toBe(
      'admin.settings.errors.days',
    );
    expect(validateReportLimits(limits('7', '30', '367')).maxDays).toBe(
      'admin.settings.errors.days',
    );
    expect(validateReportLimits(limits('', '30', '180')).minDays).toBe(
      'admin.settings.errors.days',
    );
  });

  it('rejects report limits out of order, on both fields of the broken rule', () => {
    expect(validateReportLimits(limits('10', '5', '180'))).toEqual({
      minDays: 'admin.settings.errors.minAboveDefault',
      defaultDays: 'admin.settings.errors.defaultBelowMin',
    });
    expect(validateReportLimits(limits('7', '200', '180'))).toEqual({
      defaultDays: 'admin.settings.errors.defaultAboveMax',
      maxDays: 'admin.settings.errors.maxBelowDefault',
    });
    expect(validateReportLimits(limits('90', '30', '60'))).toEqual({
      minDays: 'admin.settings.errors.minAboveMax',
      defaultDays: 'admin.settings.errors.defaultBelowMin',
      maxDays: 'admin.settings.errors.maxBelowMin',
    });
  });

  it('names the changed settings in the order the form shows them', () => {
    const draft = {
      ...toDraft(DEFAULT_SYSTEM_SETTINGS),
      numberLocale: 'en-US',
      timeZone: 'UTC',
      reportLimits: limits('7', '30', ' 180 '),
    };

    expect(dirtyFields(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual(['timeZone', 'numberLocale']);
    expect(
      dirtyFields({ ...draft, reportLimits: limits('7', '45', '180') }, DEFAULT_SYSTEM_SETTINGS),
    ).toEqual(['timeZone', 'numberLocale', 'reportLimits']);
  });

  it('reads the offset in force at a given instant', () => {
    expect(zoneOffset('Europe/Madrid', new Date(Date.UTC(2026, 6, 1)))).toBe('+0200');
    expect(zoneOffset('Europe/Madrid', new Date(Date.UTC(2026, 0, 15)))).toBe('+0100');
  });

  it('lists only the changed settings, with the limits as numbers', () => {
    const draft = {
      ...toDraft(DEFAULT_SYSTEM_SETTINGS),
      dateTimeFormat: 'yyyy-MM-dd HH:mm',
      reportLimits: limits('7', ' 14 ', '180'),
    };

    expect(changedSettings(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([
      { key: 'SYS-03', field: 'dateTimeFormat', value: 'yyyy-MM-dd HH:mm' },
      {
        key: 'SYS-05',
        field: 'reportLimits',
        value: { minDays: 7, defaultDays: 14, maxDays: 180 },
      },
    ]);
  });

  it('lists nothing and is not dirty when the draft matches the saved settings', () => {
    const draft = toDraft(DEFAULT_SYSTEM_SETTINGS);

    expect(changedSettings(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([]);
    expect(isDirty(draft, DEFAULT_SYSTEM_SETTINGS)).toBe(false);
    expect(isDirty({ ...draft, language: 'en' }, DEFAULT_SYSTEM_SETTINGS)).toBe(true);
    expect(
      isDirty({ ...draft, reportLimits: limits('7', '', '180') }, DEFAULT_SYSTEM_SETTINGS),
    ).toBe(true);
  });

  it('carries only the edited fields over to newly saved settings', () => {
    const draft: SystemSettingsDraft = {
      ...toDraft(DEFAULT_SYSTEM_SETTINGS),
      dateTimeFormat: 'yyyy-MM-dd HH:mm',
      defaultChartType: 'bar',
    };
    const next: SystemSettings = {
      ...DEFAULT_SYSTEM_SETTINGS,
      numberLocale: 'en-US',
      language: 'en',
    };

    expect(rebaseDraft(draft, DEFAULT_SYSTEM_SETTINGS, next)).toEqual({
      ...toDraft(next),
      dateTimeFormat: 'yyyy-MM-dd HH:mm',
      defaultChartType: 'bar',
    });
    expect(rebaseDraft(toDraft(DEFAULT_SYSTEM_SETTINGS), DEFAULT_SYSTEM_SETTINGS, next)).toEqual(
      toDraft(next),
    );
  });

  it('tracks defaultChartType in dirtyFields and changedSettings as SYS-09', () => {
    const draft: SystemSettingsDraft = {
      ...toDraft(DEFAULT_SYSTEM_SETTINGS),
      defaultChartType: 'bar-horizontal',
    };

    expect(dirtyFields(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual(['defaultChartType']);
    expect(changedSettings(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([
      { key: 'SYS-09', field: 'defaultChartType', value: 'bar-horizontal' },
    ]);
  });

  it('reads a limit typed as "07" or " 30 " as the saved number, as the save does', () => {
    const draft = {
      ...toDraft(DEFAULT_SYSTEM_SETTINGS),
      reportLimits: limits('07', ' 30 ', '180'),
    };

    expect(dirtyFields(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([]);
    expect(changedSettings(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([]);
  });

  it('accepts valid domain names and rejects invalid ones', () => {
    expect(
      validateInstitutionalDomains(['institucion.edu', 'frc.utn.edu.ar', 'gmail.com']),
    ).toBeNull();
    expect(validateInstitutionalDomains([])).toBeNull();
    expect(validateInstitutionalDomains(['valid.edu', ''])).toBe(
      'admin.settings.errors.domainInvalid',
    );
    expect(validateInstitutionalDomains(['nodots'])).toBe('admin.settings.errors.domainInvalid');
    expect(validateInstitutionalDomains(['user@domain.com'])).toBe(
      'admin.settings.errors.domainInvalid',
    );
    expect(validateInstitutionalDomain('institucion.edu')).toBeNull();
    expect(validateInstitutionalDomain('')).toBe('admin.settings.errors.domainRequired');
  });

  it('validates new candidate domain inputs, stripping leading @', () => {
    expect(validateNewDomainInput('@frc.utn.edu.ar', ['institucion.edu'])).toBeNull();
    expect(validateNewDomainInput('gmail.com', ['institucion.edu'])).toBeNull();
    expect(validateNewDomainInput('', ['institucion.edu'])).toBe(
      'admin.settings.errors.domainRequired',
    );
    expect(validateNewDomainInput('@invalid', ['institucion.edu'])).toBe(
      'admin.settings.errors.domainInvalid',
    );
    expect(validateNewDomainInput('@institucion.edu', ['institucion.edu'])).toBe(
      'admin.settings.errors.domainAlreadyAdded',
    );
    expect(validateNewDomainInput('INSTITUCION.EDU', ['institucion.edu'])).toBe(
      'admin.settings.errors.domainAlreadyAdded',
    );
  });

  it('parses comma and whitespace separated domain inputs', () => {
    expect(parseDomainInputs('frc.utn.edu.ar, @gmail.com, outlook.com')).toEqual([
      'frc.utn.edu.ar',
      'gmail.com',
      'outlook.com',
    ]);
    expect(parseDomainInputs('  @institucion.edu   custom.edu.ar  ')).toEqual([
      'institucion.edu',
      'custom.edu.ar',
    ]);
  });

  it('compares domain lists case-insensitively with sameDomains', () => {
    expect(
      sameDomains(['institucion.edu', 'gmail.com'], ['@INSTITUCION.EDU', '  GMAIL.COM  ']),
    ).toBe(true);
    expect(sameDomains(['institucion.edu'], ['institucion.edu', 'gmail.com'])).toBe(false);
  });

  it('treats uppercase and trimmed domains as clean if they match saved value case-insensitively', () => {
    const saved: SystemSettings = {
      ...DEFAULT_SYSTEM_SETTINGS,
      institutionalDomains: ['institucion.edu'],
      institutionalDomain: 'institucion.edu',
    };
    const draft = { ...toDraft(saved), institutionalDomains: ['  @INSTITUCION.EDU  '] };

    expect(dirtyFields(draft, saved)).toEqual([]);
    expect(changedSettings(draft, saved)).toEqual([]);
  });

  it('saves an empty list as SYS-06 when the organization had domains: no restriction', () => {
    const saved: SystemSettings = {
      ...DEFAULT_SYSTEM_SETTINGS,
      institutionalDomains: ['institucion.edu'],
      institutionalDomain: 'institucion.edu',
    };
    const draft = { ...toDraft(saved), institutionalDomains: [] as string[] };

    expect(dirtyFields(draft, saved)).toEqual(['institutionalDomains']);
    expect(changedSettings(draft, saved)).toEqual([
      { key: 'SYS-06', field: 'institutionalDomains', value: [] },
    ]);
  });

  it('includes institutionalDomains in changedSettings and dirtyFields, normalized to lowercase', () => {
    const draft = {
      ...toDraft(DEFAULT_SYSTEM_SETTINGS),
      institutionalDomains: ['  @NUEVA-INSTITUCION.EDU  ', 'gmail.com'],
    };

    expect(dirtyFields(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual(['institutionalDomains']);
    expect(changedSettings(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([
      {
        key: 'SYS-06',
        field: 'institutionalDomains',
        value: ['nueva-institucion.edu', 'gmail.com'],
      },
    ]);
  });

  it('saves the organization logo as SYS-07 and clears it with null', () => {
    const logo = 'data:image/png;base64,iVBORw0KGgo=';
    const draft = { ...toDraft(DEFAULT_SYSTEM_SETTINGS), organizationLogo: logo };

    expect(dirtyFields(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual(['organizationLogo']);
    expect(changedSettings(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([
      { key: 'SYS-07', field: 'organizationLogo', value: logo },
    ]);

    const saved: SystemSettings = { ...DEFAULT_SYSTEM_SETTINGS, organizationLogo: logo };
    expect(dirtyFields(toDraft(saved), saved)).toEqual([]);
    expect(changedSettings(toDraft(DEFAULT_SYSTEM_SETTINGS), saved)).toEqual([
      { key: 'SYS-07', field: 'organizationLogo', value: null },
    ]);
  });

  it('accepts only SVG, PNG and WebP logos up to 512 KB', () => {
    const file = (name: string, type: string, size?: number): File => {
      const picked = new File(['x'], name, { type });
      if (size !== undefined) Object.defineProperty(picked, 'size', { value: size });
      return picked;
    };

    expect(validateOrganizationLogoFile(file('logo.svg', 'image/svg+xml'))).toBeNull();
    expect(validateOrganizationLogoFile(file('logo.png', 'image/png'))).toBeNull();
    expect(validateOrganizationLogoFile(file('logo.webp', 'image/webp'))).toBeNull();
    expect(validateOrganizationLogoFile(file('logo.gif', 'image/gif'))).toBe(
      'admin.settings.errors.logoFormat',
    );
    expect(
      validateOrganizationLogoFile(file('logo.png', 'image/png', MAX_ORGANIZATION_LOGO_BYTES)),
    ).toBeNull();
    expect(
      validateOrganizationLogoFile(file('logo.png', 'image/png', MAX_ORGANIZATION_LOGO_BYTES + 1)),
    ).toBe('admin.settings.errors.logoTooLarge');
    expect(validateOrganizationLogoFile(file('logo.png', 'image/png', 0))).toBe(
      'admin.settings.errors.logoEmpty',
    );
  });

  it('falls back to the extension when the browser reports no type', () => {
    const untyped = (name: string): File => new File(['x'], name, { type: '' });

    expect(organizationLogoType(untyped('logo.svg'))).toBe('image/svg+xml');
    expect(organizationLogoType(untyped('LOGO.PNG'))).toBe('image/png');
    expect(organizationLogoType(untyped('logo.webp'))).toBe('image/webp');
    expect(organizationLogoType(untyped('logo.gif'))).toBeNull();
    expect(organizationLogoType(untyped('logo'))).toBeNull();
    expect(validateOrganizationLogoFile(untyped('logo.png'))).toBeNull();
    // A reported type wins over the extension.
    expect(organizationLogoType(new File(['x'], 'logo.png', { type: 'image/gif' }))).toBeNull();
  });

  it('reads a picked logo as a base64 data URL of the validated type', async () => {
    await expect(
      readOrganizationLogo(new File(['png'], 'logo.png', { type: 'image/png' }), 'image/png'),
    ).resolves.toMatch(/^data:image\/png;base64,/);
    await expect(
      readOrganizationLogo(new File(['<svg/>'], 'logo.svg', { type: '' }), 'image/svg+xml'),
    ).resolves.toMatch(/^data:image\/svg\+xml;base64,/);
  });

  it('saves the organization favicon as SYS-08 and clears it with null', () => {
    const favicon = 'data:image/x-icon;base64,AAABAA==';
    const draft = { ...toDraft(DEFAULT_SYSTEM_SETTINGS), organizationFavicon: favicon };

    expect(dirtyFields(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual(['organizationFavicon']);
    expect(changedSettings(draft, DEFAULT_SYSTEM_SETTINGS)).toEqual([
      { key: 'SYS-08', field: 'organizationFavicon', value: favicon },
    ]);

    const saved: SystemSettings = { ...DEFAULT_SYSTEM_SETTINGS, organizationFavicon: favicon };
    expect(dirtyFields(toDraft(saved), saved)).toEqual([]);
    expect(changedSettings(toDraft(DEFAULT_SYSTEM_SETTINGS), saved)).toEqual([
      { key: 'SYS-08', field: 'organizationFavicon', value: null },
    ]);
  });

  it('accepts only SVG, PNG, WebP and ICO favicons up to 512 KB', () => {
    const file = (name: string, type: string, size?: number): File => {
      const picked = new File(['x'], name, { type });
      if (size !== undefined) Object.defineProperty(picked, 'size', { value: size });
      return picked;
    };

    expect(validateOrganizationFaviconFile(file('fav.ico', 'image/x-icon'))).toBeNull();
    expect(validateOrganizationFaviconFile(file('fav.svg', 'image/svg+xml'))).toBeNull();
    expect(validateOrganizationFaviconFile(file('fav.png', 'image/png'))).toBeNull();
    expect(validateOrganizationFaviconFile(file('fav.webp', 'image/webp'))).toBeNull();
    expect(validateOrganizationFaviconFile(file('fav.gif', 'image/gif'))).toBe(
      'admin.settings.errors.faviconFormat',
    );
    expect(
      validateOrganizationFaviconFile(
        file('fav.ico', 'image/x-icon', MAX_ORGANIZATION_FAVICON_BYTES),
      ),
    ).toBeNull();
    expect(
      validateOrganizationFaviconFile(
        file('fav.ico', 'image/x-icon', MAX_ORGANIZATION_FAVICON_BYTES + 1),
      ),
    ).toBe('admin.settings.errors.faviconTooLarge');
    expect(validateOrganizationFaviconFile(file('fav.ico', 'image/x-icon', 0))).toBe(
      'admin.settings.errors.faviconEmpty',
    );
  });

  it('falls back to the extension for favicons when the browser reports no type', () => {
    const untyped = (name: string): File => new File(['x'], name, { type: '' });

    expect(organizationFaviconType(untyped('favicon.ico'))).toBe('image/x-icon');
    expect(organizationFaviconType(untyped('favicon.svg'))).toBe('image/svg+xml');
    expect(organizationFaviconType(untyped('FAVICON.PNG'))).toBe('image/png');
    expect(organizationFaviconType(untyped('favicon.webp'))).toBe('image/webp');
    expect(organizationFaviconType(untyped('favicon.gif'))).toBeNull();
  });

  it('reads a picked favicon as a base64 data URL of the validated type', async () => {
    await expect(
      readOrganizationFavicon(
        new File(['ico'], 'favicon.ico', { type: 'image/x-icon' }),
        'image/x-icon',
      ),
    ).resolves.toMatch(/^data:image\/x-icon;base64,/);
  });
});

describe('trusted devices (PAR-27)', () => {
  it('allows up to 10 devices, the maximum the backend accepts', () => {
    expect(MAX_TRUSTED_DEVICES).toBe(10);
  });

  it.each([
    ['0', 0],
    ['1', 1],
    ['5', 5],
    ['10', 10],
    [' 7 ', 7],
    ['07', 7],
  ])('reads %j as %d devices', (text, expected) => {
    expect(parseTrustedDevices(text)).toBe(expected);
    expect(validateTrustedDevices(text)).toBeNull();
  });

  it.each(['', '   ', '-1', '11', '100', '5.5', '5,5', '1e1', 'abc', '+3', '0x5'])(
    'rejects %j as a number of devices',
    text => {
      expect(parseTrustedDevices(text)).toBeNull();
      expect(validateTrustedDevices(text)).toBe('admin.settings.errors.trustedDevices');
    },
  );

  it('compares a typed value with the saved one as numbers, like the report limits', () => {
    expect(sameTrustedDevices('5', 5)).toBe(true);
    expect(sameTrustedDevices(' 05 ', 5)).toBe(true);
    expect(sameTrustedDevices('0', 0)).toBe(true);
    expect(sameTrustedDevices('6', 5)).toBe(false);
    expect(sameTrustedDevices('', 0)).toBe(false);
    expect(sameTrustedDevices('abc', 5)).toBe(false);
  });
});
