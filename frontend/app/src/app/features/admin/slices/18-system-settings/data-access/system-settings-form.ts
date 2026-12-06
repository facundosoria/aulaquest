import { formatDate } from '@angular/common';

import { readDefaultPageSize } from '../../../../../core/pagination';
import { ViewMode, readDefaultViewMode } from '../../../../../core/utils/persisted-view-mode.util';
import {
  DefaultChartType,
  INSTITUTIONAL_DOMAIN_PATTERN,
  MAX_ORGANIZATION_FAVICON_BYTES,
  MAX_ORGANIZATION_LOGO_BYTES,
  ORGANIZATION_FAVICON_TYPES,
  ORGANIZATION_LOGO_TYPES,
  OrganizationFaviconType,
  OrganizationLogoType,
  ReportLimits,
  SUPPORTED_NUMBER_LOCALES,
  SYSTEM_SETTING_KEYS,
  SystemSettingKey,
  SystemSettingValueMap,
  SystemSettings,
  normalizeDomainString,
} from '../../../../../core/config/system-settings';

export { normalizeDomainString };

/** Longest report period the backend accepts (SystemSettingRules.MAX_PERIOD_DAYS). */
export const MAX_PERIOD_DAYS = 366;

/** Time zones offered first: the ones the platform's cohorts live in, plus UTC. */
export const TIME_ZONES: readonly string[] = [
  'America/Argentina/Cordoba',
  'America/Argentina/Buenos_Aires',
  'America/Montevideo',
  'America/Santiago',
  'America/Sao_Paulo',
  'America/Asuncion',
  'America/La_Paz',
  'America/Lima',
  'America/Bogota',
  'America/Mexico_City',
  'Europe/Madrid',
  'UTC',
];

/**
 * Translation key suffix of each offered time zone, under `admin.settings.timeZones`: the admin
 * reads a city and country, not an IANA id. A zone missing here is shown by its id.
 */
export const TIME_ZONE_NAME_KEYS: Readonly<Record<string, string>> = {
  'America/Argentina/Cordoba': 'cordoba',
  'America/Argentina/Buenos_Aires': 'buenosAires',
  'America/Montevideo': 'montevideo',
  'America/Santiago': 'santiago',
  'America/Sao_Paulo': 'saoPaulo',
  'America/Asuncion': 'asuncion',
  'America/La_Paz': 'laPaz',
  'America/Lima': 'lima',
  'America/Bogota': 'bogota',
  'America/Mexico_City': 'mexicoCity',
  'Europe/Madrid': 'madrid',
  UTC: 'utc',
};

/**
 * Number locales offered: only the ones the front can format (`SUPPORTED_NUMBER_LOCALES`). The
 * backend accepts more, but the front would ignore a locale it has no data for.
 */
export const NUMBER_LOCALES: readonly string[] = SUPPORTED_NUMBER_LOCALES;

/**
 * Translation key suffix of each offered number locale, under `admin.settings.numberLocales`:
 * several locales share the same separators, so the name is what tells them apart.
 */
export const NUMBER_LOCALE_NAME_KEYS: Readonly<Record<string, string>> = {
  'es-AR': 'esAR',
  'en-US': 'enUS',
};

/** Translation key of each default chart type option (SYS-09). */
export const CHART_TYPE_OPTION_KEYS: Readonly<Record<DefaultChartType, string>> = {
  donut: 'admin.settings.fields.defaultChartType.options.donut',
  bar: 'admin.settings.fields.defaultChartType.options.bar',
  'bar-horizontal': 'admin.settings.fields.defaultChartType.options.barHorizontal',
  table: 'admin.settings.fields.defaultChartType.options.table',
};

/** Date patterns offered, so the admin picks how a date looks instead of typing a pattern. */
export const DATE_TIME_FORMATS: readonly string[] = [
  'dd/MM/yyyy HH:mm',
  'dd/MM/yyyy hh:mm a',
  'dd/MM/yyyy',
  'd/M/yy HH:mm',
  'd/M/yy hh:mm a',
  'yyyy-MM-dd HH:mm',
  'yyyy-MM-dd hh:mm a',
  'dd-MM-yyyy HH:mm',
  'dd-MM-yyyy hh:mm a',
];

/**
 * Clock cycle of a date-time pattern: 24-hour (e.g. 14:30), 12-hour (e.g. 02:30 p. m.), or
 * `none` when the pattern shows no time at all, so there is no cycle to choose.
 */
export type TimeCycle = '12h' | '24h' | 'none';

/** The cycles the admin can switch to; `none` only ever comes from the pattern itself. */
export type SelectableTimeCycle = Exclude<TimeCycle, 'none'>;

/** Whether a value picked in the cycle selector is one the form can apply. */
export function isSelectableTimeCycle(value: string): value is SelectableTimeCycle {
  return value === '12h' || value === '24h';
}

/** Clock cycle of a pattern, read from its hour letters (`h` 12-hour, `H` 24-hour). */
export function extractTimeCycle(pattern: string): TimeCycle {
  if (pattern.includes('h')) return '12h';
  if (pattern.includes('H')) return '24h';
  return 'none';
}

/**
 * The pattern switched to the requested cycle. A pattern without time, or already in that
 * cycle, comes back unchanged, so switching back and forth always returns the original.
 */
export function applyTimeCycle(pattern: string, cycle: SelectableTimeCycle): string {
  const current = extractTimeCycle(pattern);
  if (current === 'none' || current === cycle) return pattern;

  if (cycle === '12h') {
    const twelveHour = pattern.replace(/H/g, 'h');
    // The day period goes right after the time (hour, minutes and seconds) it qualifies.
    return pattern.includes('a')
      ? twelveHour
      : twelveHour.replace(/h{1,2}(?::mm(?::ss)?)?/, time => `${time} a`);
  }

  // Back to 24-hour: the day period goes away, and so does the space that joined it.
  return pattern
    .replace(/h/g, 'H')
    .replace(/a+/g, '')
    .replace(/\s{2,}/g, ' ')
    .trim();
}

/** Reference instant of the previews: a two-digit day, month and hour show every pattern letter. */
export const PREVIEW_INSTANT = new Date(Date.UTC(2026, 9, 25, 17, 45));

/** Number the locale preview formats: thousands and decimals at once. */
export const PREVIEW_NUMBER = 1234567.89;

/** Fields of the report limits, as the form edits them. */
export type ReportLimitField = keyof ReportLimits;

/** The report limits as typed in the form: text until they are saved. */
export type ReportLimitsDraft = Record<ReportLimitField, string>;

/** Everything the form edits. */
export interface SystemSettingsDraft {
  /** Base64 data URL of the organization logo; empty when none is configured. */
  organizationLogo: string;
  /** Base64 data URL of the organization favicon; empty when none is configured. */
  organizationFavicon: string;
  language: string;
  timeZone: string;
  dateTimeFormat: string;
  numberLocale: string;
  reportLimits: ReportLimitsDraft;
  institutionalDomains: string[];
  institutionalDomain: string;
  viewMode: ViewMode;
  pageSize: number;
  defaultChartType: DefaultChartType;
}

/**
 * Places an error can show up: one per control, plus `reportLimits` for a rejection of the
 * three limits as a whole (the backend answers one 400 for SYS-05).
 */
export type SystemSettingsField = keyof SystemSettingsDraft | ReportLimitField;

/** Translation key of each field's error, when it has one. */
export type SystemSettingsErrors = Partial<Record<SystemSettingsField, string>>;

/** Starts the form from the active settings. */
export function toDraft(
  settings: SystemSettings,
  viewMode?: ViewMode,
  pageSize?: number,
): SystemSettingsDraft {
  const { minDays, defaultDays, maxDays } = settings.reportLimits;
  const domains = settings.institutionalDomains.map(d => normalizeDomainString(d));
  return {
    organizationLogo: settings.organizationLogo ?? '',
    organizationFavicon: settings.organizationFavicon ?? '',
    language: settings.language,
    timeZone: settings.timeZone,
    dateTimeFormat: settings.dateTimeFormat,
    numberLocale: settings.numberLocale,
    reportLimits: {
      minDays: String(minDays),
      defaultDays: String(defaultDays),
      maxDays: String(maxDays),
    },
    institutionalDomains: domains,
    institutionalDomain: domains[0] ?? '',
    viewMode: viewMode ?? readDefaultViewMode(),
    pageSize: pageSize ?? readDefaultPageSize(),
    defaultChartType: settings.defaultChartType,
  };
}

/** Keeps the saved value first in a list of choices when it is not one of the offered ones. */
export function withCurrent(choices: readonly string[], current: string): readonly string[] {
  return choices.includes(current) ? choices : [current, ...choices];
}

/**
 * Offset of a time zone at an instant (the preview one by default), in the form `formatDate`
 * takes ("-0300"). Falls back to UTC when the browser does not know the zone.
 */
export function zoneOffset(timeZone: string, instant: Date = PREVIEW_INSTANT): string {
  try {
    const name = new Intl.DateTimeFormat('en-US', { timeZone, timeZoneName: 'longOffset' })
      .formatToParts(instant)
      .find(part => part.type === 'timeZoneName')?.value;
    const match = /GMT([+-])(\d{2}):(\d{2})/.exec(name ?? '');
    return match ? `${match[1]}${match[2]}${match[3]}` : '+0000';
  } catch {
    return '+0000';
  }
}

/** How a date looks with a pattern and time zone; null when the pattern cannot be formatted. */
export function formatDatePreview(
  pattern: string,
  timeZone: string,
  locale: string,
): string | null {
  try {
    return formatDate(PREVIEW_INSTANT, pattern, locale, zoneOffset(timeZone));
  } catch {
    return null;
  }
}

/** How a number looks in a locale; null when the browser does not know the locale. */
export function formatNumberPreview(locale: string): string | null {
  try {
    return new Intl.NumberFormat(locale, { minimumFractionDigits: 2 }).format(PREVIEW_NUMBER);
  } catch {
    return null;
  }
}

const parseDays = (text: string): number | null => {
  const trimmed = text.trim();
  if (!/^\d+$/.test(trimmed)) return null;
  const days = Number(trimmed);
  return days >= 1 && days <= MAX_PERIOD_DAYS ? days : null;
};

/** The three report limits, in the order the form shows them. */
export const REPORT_LIMIT_FIELDS: readonly ReportLimitField[] = [
  'minDays',
  'defaultDays',
  'maxDays',
];

/**
 * Checks the report limits the way the backend does (whole days between 1 and 366,
 * min ≤ default ≤ max), so the admin sees the problem before saving. A rule between two
 * limits marks both of them: either one can be the one to fix.
 */
export function validateReportLimits(draft: ReportLimitsDraft): SystemSettingsErrors {
  const errors: SystemSettingsErrors = {};
  for (const field of REPORT_LIMIT_FIELDS) {
    if (parseDays(draft[field]) === null) {
      errors[field] = 'admin.settings.errors.days';
    }
  }
  if (Object.keys(errors).length > 0) return errors;

  const min = Number(draft.minDays);
  const value = Number(draft.defaultDays);
  const max = Number(draft.maxDays);
  if (value < min) {
    errors.minDays = 'admin.settings.errors.minAboveDefault';
    errors.defaultDays = 'admin.settings.errors.defaultBelowMin';
  }
  if (value > max) {
    errors.defaultDays = 'admin.settings.errors.defaultAboveMax';
    errors.maxDays = 'admin.settings.errors.maxBelowDefault';
  }
  if (min > max) {
    errors.minDays = 'admin.settings.errors.minAboveMax';
    errors.maxDays = 'admin.settings.errors.maxBelowMin';
  }
  return errors;
}

/**
 * Most trusted devices a user can have (PAR-27); 0 turns the feature off. Copied by hand from the
 * `validation_rules` seeded by backoffice `V43__par27_trusted_devices_max.sql`: change both together.
 */
export const MAX_TRUSTED_DEVICES = 10;

/** The number of trusted devices typed in the form, or null when it is not a whole 0..10. */
export function parseTrustedDevices(text: string): number | null {
  const trimmed = text.trim();
  if (!/^\d+$/.test(trimmed)) return null;
  const devices = Number(trimmed);
  return devices <= MAX_TRUSTED_DEVICES ? devices : null;
}

/** Checks the maximum of trusted devices the way the backend does (whole number, 0 to 10). */
export function validateTrustedDevices(text: string): string | null {
  return parseTrustedDevices(text) === null ? 'admin.settings.errors.trustedDevices' : null;
}

/**
 * Whether a typed maximum is the saved one, compared as a number like `sameLimit`: "05" is the
 * saved 5, so it does not enable a save that would send nothing.
 */
export function sameTrustedDevices(text: string, saved: number): boolean {
  return parseTrustedDevices(text) === saved;
}

/** Whether two lists of domains have the exact same normalized entries in the same order. */
export function sameDomains(a: readonly string[], b: readonly string[]): boolean {
  if (a.length !== b.length) return false;
  return a.every(
    (domain, index) => normalizeDomainString(domain) === normalizeDomainString(b[index] ?? ''),
  );
}

/**
 * Checks the institutional domains list:
 * - An empty list is valid: the organization then accepts an email of any domain.
 * - Every domain in the list must match INSTITUTIONAL_DOMAIN_PATTERN.
 */
export function validateInstitutionalDomains(domains: readonly string[]): string | null {
  for (const domain of domains) {
    const normalized = normalizeDomainString(domain);
    if (!normalized || !INSTITUTIONAL_DOMAIN_PATTERN.test(normalized)) {
      return 'admin.settings.errors.domainInvalid';
    }
  }
  return null;
}

/**
 * Validates a single candidate domain input to be added:
 * - Cannot be blank.
 * - Must match INSTITUTIONAL_DOMAIN_PATTERN after stripping leading '@'.
 * - Must not already exist in the list.
 */
export function validateNewDomainInput(raw: string, existing: readonly string[]): string | null {
  const normalized = normalizeDomainString(raw);
  if (!normalized) {
    return 'admin.settings.errors.domainRequired';
  }
  if (!INSTITUTIONAL_DOMAIN_PATTERN.test(normalized)) {
    return 'admin.settings.errors.domainInvalid';
  }
  if (existing.some(d => normalizeDomainString(d) === normalized)) {
    return 'admin.settings.errors.domainAlreadyAdded';
  }
  return null;
}

/**
 * Parses domain inputs separated by commas, semicolons or whitespace.
 */
export function parseDomainInputs(raw: string): string[] {
  return raw
    .split(/[,;\s]+/)
    .map(d => normalizeDomainString(d))
    .filter(d => d.length > 0);
}

/**
 * Backward compatibility check for a single domain name.
 */
export function validateInstitutionalDomain(domain: string): string | null {
  const trimmed = normalizeDomainString(domain);
  if (!trimmed) {
    return 'admin.settings.errors.domainRequired';
  }
  if (!INSTITUTIONAL_DOMAIN_PATTERN.test(trimmed)) {
    return 'admin.settings.errors.domainInvalid';
  }
  return null;
}

/**
 * Client-side check of a picked logo, mirroring what the model accepts: an SVG, PNG or
 * WebP file of at most `MAX_ORGANIZATION_LOGO_BYTES`. UX only: the model validates again
 * whatever the backend returns.
 */
export function validateOrganizationLogoFile(file: File): string | null {
  if (!organizationLogoType(file)) {
    return 'admin.settings.errors.logoFormat';
  }
  if (file.size === 0) {
    return 'admin.settings.errors.logoEmpty';
  }
  if (file.size > MAX_ORGANIZATION_LOGO_BYTES) {
    return 'admin.settings.errors.logoTooLarge';
  }
  return null;
}

/** Image type of each logo extension, for files the browser reports without a type. */
const ORGANIZATION_LOGO_EXTENSION_TYPES: Readonly<Record<string, OrganizationLogoType>> = {
  svg: 'image/svg+xml',
  png: 'image/png',
  webp: 'image/webp',
};

/**
 * Accepted image type of a picked logo: the type the browser reports or, when it reports
 * none (some Windows setups leave it empty), the one of its extension. Null if not accepted.
 */
export function organizationLogoType(file: File): OrganizationLogoType | null {
  if (file.type) {
    return (ORGANIZATION_LOGO_TYPES as readonly string[]).includes(file.type)
      ? (file.type as OrganizationLogoType)
      : null;
  }
  const extension = file.name.slice(file.name.lastIndexOf('.') + 1).toLowerCase();
  return ORGANIZATION_LOGO_EXTENSION_TYPES[extension] ?? null;
}

/**
 * Reads a picked logo as a base64 data URL, the form the setting is persisted in. The URL
 * carries the validated `type`, not whatever the browser guessed for the file.
 */
export function readOrganizationLogo(file: File, type: OrganizationLogoType): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = (): void => {
      if (typeof reader.result === 'string') {
        resolve(reader.result.replace(/^data:[^,]*;base64,/, `data:${type};base64,`));
      } else {
        reject(new Error('The logo could not be read as a data URL.'));
      }
    };
    reader.onerror = (): void => reject(reader.error ?? new Error('The logo could not be read.'));
    reader.readAsDataURL(file);
  });
}

/**
 * Client-side check of a picked favicon, mirroring what the model accepts: an SVG, PNG,
 * WebP or ICO file of at most `MAX_ORGANIZATION_FAVICON_BYTES`.
 */
export function validateOrganizationFaviconFile(file: File): string | null {
  if (!organizationFaviconType(file)) {
    return 'admin.settings.errors.faviconFormat';
  }
  if (file.size === 0) {
    return 'admin.settings.errors.faviconEmpty';
  }
  if (file.size > MAX_ORGANIZATION_FAVICON_BYTES) {
    return 'admin.settings.errors.faviconTooLarge';
  }
  return null;
}

const ORGANIZATION_FAVICON_EXTENSION_TYPES: Readonly<Record<string, OrganizationFaviconType>> = {
  svg: 'image/svg+xml',
  png: 'image/png',
  webp: 'image/webp',
  ico: 'image/x-icon',
};

export function organizationFaviconType(file: File): OrganizationFaviconType | null {
  if (file.type) {
    return (ORGANIZATION_FAVICON_TYPES as readonly string[]).includes(file.type)
      ? (file.type as OrganizationFaviconType)
      : null;
  }
  const extension = file.name.slice(file.name.lastIndexOf('.') + 1).toLowerCase();
  return ORGANIZATION_FAVICON_EXTENSION_TYPES[extension] ?? null;
}

export function readOrganizationFavicon(
  file: File,
  type: OrganizationFaviconType,
): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = (): void => {
      if (typeof reader.result === 'string') {
        resolve(reader.result.replace(/^data:[^,]*;base64,/, `data:${type};base64,`));
      } else {
        reject(new Error('The favicon could not be read as a data URL.'));
      }
    };
    reader.onerror = (): void =>
      reject(reader.error ?? new Error('The favicon could not be read.'));
    reader.readAsDataURL(file);
  });
}

/** One pending PUT: the key and the value it sends. */
export interface SettingChange<K extends SystemSettingKey = SystemSettingKey> {
  key: K;
  field: keyof SystemSettingsDraft;
  value: SystemSettingValueMap[K];
}

/**
 * Lists the settings the admin changed, in key order. Call it only on a valid draft:
 * the report limits are read as numbers.
 */
export function changedSettings(
  draft: SystemSettingsDraft,
  saved: SystemSettings,
): SettingChange[] {
  const changes: SettingChange[] = [];
  if (draft.organizationLogo !== (saved.organizationLogo ?? '')) {
    changes.push({
      key: SYSTEM_SETTING_KEYS.organizationLogo,
      field: 'organizationLogo',
      value: draft.organizationLogo || null,
    });
  }
  if (draft.organizationFavicon !== (saved.organizationFavicon ?? '')) {
    changes.push({
      key: SYSTEM_SETTING_KEYS.organizationFavicon,
      field: 'organizationFavicon',
      value: draft.organizationFavicon || null,
    });
  }
  if (draft.language !== saved.language) {
    changes.push({
      key: SYSTEM_SETTING_KEYS.language,
      field: 'language',
      value: draft.language,
    });
  }
  if (draft.timeZone !== saved.timeZone) {
    changes.push({ key: SYSTEM_SETTING_KEYS.timeZone, field: 'timeZone', value: draft.timeZone });
  }
  if (draft.dateTimeFormat !== saved.dateTimeFormat) {
    changes.push({
      key: SYSTEM_SETTING_KEYS.dateTimeFormat,
      field: 'dateTimeFormat',
      value: draft.dateTimeFormat,
    });
  }
  if (draft.numberLocale !== saved.numberLocale) {
    changes.push({
      key: SYSTEM_SETTING_KEYS.numberLocale,
      field: 'numberLocale',
      value: draft.numberLocale,
    });
  }
  const limits: ReportLimits = {
    minDays: Number(draft.reportLimits.minDays),
    defaultDays: Number(draft.reportLimits.defaultDays),
    maxDays: Number(draft.reportLimits.maxDays),
  };
  const savedLimits = saved.reportLimits;
  if (
    limits.minDays !== savedLimits.minDays ||
    limits.defaultDays !== savedLimits.defaultDays ||
    limits.maxDays !== savedLimits.maxDays
  ) {
    changes.push({ key: SYSTEM_SETTING_KEYS.reportLimits, field: 'reportLimits', value: limits });
  }
  if (!sameDomains(draft.institutionalDomains, saved.institutionalDomains)) {
    changes.push({
      key: SYSTEM_SETTING_KEYS.institutionalDomain,
      field: 'institutionalDomains',
      value: draft.institutionalDomains.map(d => normalizeDomainString(d)),
    });
  }
  if (draft.defaultChartType !== saved.defaultChartType) {
    changes.push({
      key: SYSTEM_SETTING_KEYS.defaultChartType,
      field: 'defaultChartType',
      value: draft.defaultChartType,
    });
  }
  return changes;
}

/** The settings the draft changed, valid or not, in the order the form shows them. */
export function dirtyFields(
  draft: SystemSettingsDraft,
  saved: SystemSettings,
): (keyof SystemSettingsDraft)[] {
  const savedDraft = toDraft(saved);
  const fields: (keyof SystemSettingsDraft)[] = [];
  if (draft.organizationLogo !== savedDraft.organizationLogo) fields.push('organizationLogo');
  if (draft.organizationFavicon !== savedDraft.organizationFavicon)
    fields.push('organizationFavicon');
  if (draft.language !== savedDraft.language) fields.push('language');
  if (draft.timeZone !== savedDraft.timeZone) fields.push('timeZone');
  if (draft.dateTimeFormat !== savedDraft.dateTimeFormat) fields.push('dateTimeFormat');
  if (draft.numberLocale !== savedDraft.numberLocale) fields.push('numberLocale');
  if (
    REPORT_LIMIT_FIELDS.some(
      field => !sameLimit(draft.reportLimits[field], saved.reportLimits[field]),
    )
  ) {
    fields.push('reportLimits');
  }
  if (!sameDomains(draft.institutionalDomains, saved.institutionalDomains)) {
    fields.push('institutionalDomains');
  }
  if (draft.defaultChartType !== savedDraft.defaultChartType) {
    fields.push('defaultChartType');
  }
  return fields;
}

/**
 * Whether a typed limit is the saved one, compared as a number like `changedSettings` does:
 * "07" is the saved 7, so it does not enable a save that would send nothing.
 */
function sameLimit(text: string, saved: number): boolean {
  const trimmed = text.trim();
  return trimmed !== '' && Number(trimmed) === saved;
}

/** Whether the draft differs from the saved settings, valid or not. */
export function isDirty(draft: SystemSettingsDraft, saved: SystemSettings): boolean {
  return dirtyFields(draft, saved).length > 0;
}

/**
 * The draft carried over to newly saved settings: each field the admin changed keeps the edit,
 * every other field takes the new saved value. Keeping the whole draft instead would turn a
 * value another admin saved meanwhile into a pending change, and saving would undo it.
 */
export function rebaseDraft(
  draft: SystemSettingsDraft,
  previousSaved: SystemSettings,
  nextSaved: SystemSettings,
): SystemSettingsDraft {
  const next = toDraft(nextSaved, draft.viewMode, draft.pageSize);
  for (const field of dirtyFields(draft, previousSaved)) {
    Object.assign(next, { [field]: draft[field] });
  }
  return next;
}
