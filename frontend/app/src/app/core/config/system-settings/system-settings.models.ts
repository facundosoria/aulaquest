/**
 * System settings (HU19, SYS-01..08), owned by the Backoffice. Values are per organization: the
 * gateway sends the organization of the token and the Backoffice answers that organization's values.
 *
 * Wire contract (snake_case, the case converter maps it to camelCase):
 * - `GET /api/backoffice/system-settings` → `SystemSetting[]`, any signed-in user.
 * - `PUT /api/backoffice/system-settings/{key}` with `{ value }` → the updated `SystemSetting`,
 *   ADMIN only. An invalid value answers 400 with the ErrorApi body.
 */

/** Setting keys, by the name the front uses for each one. */
export const SYSTEM_SETTING_KEYS = {
  language: 'SYS-01',
  timeZone: 'SYS-02',
  dateTimeFormat: 'SYS-03',
  numberLocale: 'SYS-04',
  reportLimits: 'SYS-05',
  institutionalDomain: 'SYS-06',
  organizationLogo: 'SYS-07',
  organizationFavicon: 'SYS-08',
  defaultChartType: 'SYS-09',
} as const;

export type SystemSettingKey = (typeof SYSTEM_SETTING_KEYS)[keyof typeof SYSTEM_SETTING_KEYS];

/** Image types accepted for the organization logo (SYS-07). */
export const ORGANIZATION_LOGO_TYPES = ['image/svg+xml', 'image/png', 'image/webp'] as const;

export type OrganizationLogoType = (typeof ORGANIZATION_LOGO_TYPES)[number];

/** Largest organization logo the platform accepts, in bytes (512 KB). */
export const MAX_ORGANIZATION_LOGO_BYTES = 512 * 1024;

/** `accept` of the logo picker: the MIME types plus their extensions for the file dialog. */
export const ORGANIZATION_LOGO_ACCEPT = `${ORGANIZATION_LOGO_TYPES.join(',')},.svg,.png,.webp`;

/** Image types accepted for the organization favicon (SYS-08). */
export const ORGANIZATION_FAVICON_TYPES = [
  'image/svg+xml',
  'image/png',
  'image/webp',
  'image/x-icon',
  'image/vnd.microsoft.icon',
] as const;

export type OrganizationFaviconType = (typeof ORGANIZATION_FAVICON_TYPES)[number];

/** Largest organization favicon the platform accepts, in bytes (512 KB). */
export const MAX_ORGANIZATION_FAVICON_BYTES = 512 * 1024;

/** `accept` of the favicon picker: the MIME types plus their extensions for the file dialog. */
export const ORGANIZATION_FAVICON_ACCEPT = `${ORGANIZATION_FAVICON_TYPES.join(',')},.ico,.svg,.png,.webp`;

/** Languages the platform ships dictionaries for (SYS-01). */
export const SUPPORTED_LANGUAGES = ['es', 'en', 'pt'] as const;

export type SystemLanguage = (typeof SUPPORTED_LANGUAGES)[number];

/**
 * Locales the front can format numbers and dates with (SYS-04). Angular pipes and
 * `formatNumber` / `formatDate` read the locale data registered with `registerLocaleData`,
 * not `Intl`: `core/i18n/provide-i18n.ts` registers `es-AR` and `en` ships with Angular.
 * Any other locale throws NG0701 when drawn, so adding one means registering its data first.
 */
export const SUPPORTED_NUMBER_LOCALES = ['es-AR', 'en-US'] as const;

export type SystemNumberLocale = (typeof SUPPORTED_NUMBER_LOCALES)[number];

/** Initial visualization types supported for accessible charts across the platform (SYS-09). */
export const SUPPORTED_CHART_TYPES = ['donut', 'bar', 'bar-horizontal', 'table'] as const;

export type DefaultChartType = (typeof SUPPORTED_CHART_TYPES)[number];

/** Date range limits of the reports, in days (SYS-05). */
export interface ReportLimits {
  minDays: number;
  defaultDays: number;
  maxDays: number;
}

/** One setting as the backend returns it. */
export interface SystemSetting {
  /** Setting identifier, e.g. "SYS-03". */
  key: string;
  /** Current value: text for SYS-01..04, an object for SYS-05. */
  value: unknown;
  /** Current version, incremented on every change. */
  version: number;
}

/** One setting with its value typed by its key, as `PUT /system-settings/{key}` answers it. */
export interface TypedSystemSetting<K extends SystemSettingKey> extends SystemSetting {
  key: K;
  value: SystemSettingValueMap[K];
}

/** The settings already typed, one field per key. */
export interface SystemSettings {
  language: SystemLanguage;
  timeZone: string;
  /**
   * Date and time pattern, e.g. "dd/MM/yyyy HH:mm". The backend validates it with Java's
   * `DateTimeFormatter` and the front formats it with Angular `DatePipe`; both read the letters
   * the backend allows (`d`, `M`, `y`, `H`, `m`) the same way. Others such as `a`, `E` or `u`
   * mean different things in each, so they must not be allowed on one side only.
   */
  dateTimeFormat: string;
  /** Locale used to format numbers, one of `SUPPORTED_NUMBER_LOCALES`. */
  numberLocale: SystemNumberLocale;
  reportLimits: ReportLimits;
  /** Institutional email domains accepted in user self-registration (SYS-06). */
  institutionalDomains: string[];
  /** Primary institutional domain (first in list or default, backward compatibility). */
  institutionalDomain: string;
  /**
   * Logo of the active organization, shown in the shell (SYS-07): null when none is
   * configured, or a base64 data URL of an accepted image type.
   */
  organizationLogo: string | null;
  /**
   * Favicon of the active organization, shown in the browser tab (SYS-08): null when none is
   * configured, or a base64 data URL of an accepted image type.
   */
  organizationFavicon: string | null;
  /** Default chart visualization type for accessible charts across the platform (SYS-09). */
  defaultChartType: DefaultChartType;
}

/** The value type each key accepts in `PUT /system-settings/{key}`. */
export interface SystemSettingValueMap {
  'SYS-01': SystemLanguage;
  'SYS-02': string;
  'SYS-03': string;
  'SYS-04': SystemNumberLocale;
  'SYS-05': ReportLimits;
  'SYS-06': string[];
  'SYS-07': string | null;
  'SYS-08': string | null;
  'SYS-09': DefaultChartType;
}

/**
 * Values used while the settings have not arrived (signed out, loading or a failed request),
 * and for any key that comes back missing or invalid. They match the seed of the backend.
 */
export const DEFAULT_SYSTEM_SETTINGS: SystemSettings = {
  language: 'es',
  timeZone: 'America/Argentina/Cordoba',
  dateTimeFormat: 'dd/MM/yyyy HH:mm',
  numberLocale: 'es-AR',
  reportLimits: { minDays: 7, defaultDays: 30, maxDays: 180 },
  // No default institution: an organization without domains accepts any email (PAR-26 `[]`).
  institutionalDomains: [],
  institutionalDomain: '',
  organizationLogo: null,
  organizationFavicon: null,
  defaultChartType: 'donut',
};

const isNonBlankString = (value: unknown): value is string =>
  typeof value === 'string' && value.trim().length > 0;

/** An IANA time zone `Intl` accepts; any other one makes the date formatters throw. */
const isTimeZone = (value: unknown): value is string => {
  if (!isNonBlankString(value)) return false;
  try {
    new Intl.DateTimeFormat(undefined, { timeZone: value });
    return true;
  } catch {
    return false;
  }
};

/**
 * A locale the front has data for. A tag `Intl` accepts (e.g. "pt-BR") is not enough:
 * without registered data the Angular formatters throw NG0701.
 */
const isNumberLocale = (value: unknown): value is SystemNumberLocale =>
  (SUPPORTED_NUMBER_LOCALES as readonly unknown[]).includes(value);

const isLanguage = (value: unknown): value is SystemLanguage =>
  (SUPPORTED_LANGUAGES as readonly unknown[]).includes(value);

/** Whether `value` is one of the supported default chart visualization types (SYS-09). */
export const isDefaultChartType = (value: unknown): value is DefaultChartType =>
  (SUPPORTED_CHART_TYPES as readonly unknown[]).includes(value);

/**
 * The date and time patterns the backend accepts for SYS-03 (`SystemSettingRules`): day, month
 * and year, optional hour, minute, second and am/pm letters, and plain separators, up to 40
 * characters. Any value it stores is kept; anything else (other letters, quoted text) falls back.
 */
const DATE_TIME_PATTERN = /^(?=.*d)(?=.*M)(?=.*y)[dMyHhmsa /.:,-]+$/;
const MAX_DATE_TIME_PATTERN_LENGTH = 40;

const isDateTimeFormat = (value: unknown): value is string =>
  typeof value === 'string' &&
  value.length <= MAX_DATE_TIME_PATTERN_LENGTH &&
  DATE_TIME_PATTERN.test(value);

/** Base64 data URL of an accepted image type, the only logo form the form saves. */
const ORGANIZATION_LOGO_PATTERN = /^data:image\/(?:svg\+xml|png|webp);base64,[A-Za-z0-9+/]+={0,2}$/;

/** Decoded byte size of a base64 data URL, without allocating the bytes. */
function base64Bytes(value: string): number {
  const base64 = value.slice(value.indexOf(',') + 1);
  const padding = base64.endsWith('==') ? 2 : base64.endsWith('=') ? 1 : 0;
  return Math.floor((base64.length * 3) / 4) - padding;
}

/**
 * An organization logo (SYS-07): null when none is configured, or a base64 data URL of an
 * accepted image type no larger than `MAX_ORGANIZATION_LOGO_BYTES`. Anything else falls
 * back to no logo, so the shell never renders an untrusted source.
 */
export const isOrganizationLogo = (value: unknown): value is string | null => {
  if (value === null) return true;
  if (typeof value !== 'string') return false;
  // No trimming: the guard vouches for the exact value it lets through.
  return ORGANIZATION_LOGO_PATTERN.test(value) && base64Bytes(value) <= MAX_ORGANIZATION_LOGO_BYTES;
};

const ORGANIZATION_FAVICON_PATTERN =
  /^data:image\/(?:svg\+xml|png|webp|x-icon|vnd\.microsoft\.icon);base64,[A-Za-z0-9+/]+={0,2}$/;

/**
 * An organization favicon (SYS-08): null when none is configured, or a base64 data URL of an
 * accepted image type (SVG, PNG, WebP, ICO) no larger than `MAX_ORGANIZATION_FAVICON_BYTES`.
 */
export const isOrganizationFavicon = (value: unknown): value is string | null => {
  if (value === null) return true;
  if (typeof value !== 'string') return false;
  return (
    ORGANIZATION_FAVICON_PATTERN.test(value) && base64Bytes(value) <= MAX_ORGANIZATION_FAVICON_BYTES
  );
};

const isPositiveInteger = (value: unknown): value is number =>
  typeof value === 'number' && Number.isInteger(value) && value > 0;

const isReportLimits = (value: unknown): value is ReportLimits => {
  if (typeof value !== 'object' || value === null) return false;
  const { minDays, defaultDays, maxDays } = value as Partial<ReportLimits>;
  return (
    isPositiveInteger(minDays) &&
    isPositiveInteger(defaultDays) &&
    isPositiveInteger(maxDays) &&
    minDays <= defaultDays &&
    defaultDays <= maxDays
  );
};

/** Strips leading '@', trims, and converts to lowercase. */
export function normalizeDomainString(raw: string): string {
  let trimmed = raw.trim().toLowerCase();
  while (trimmed.startsWith('@')) {
    trimmed = trimmed.slice(1).trim();
  }
  return trimmed;
}

/**
 * Domain pattern (SYS-06, e.g. institucion.edu): labels of letters, digits and inner hyphens,
 * separated by dots, with at least one dot. RFC 1123 / ICANN: the TLD must start with a letter.
 */
export const INSTITUTIONAL_DOMAIN_PATTERN =
  /^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9])?$/i;

export const isInstitutionalDomain = (value: unknown): value is string => {
  if (typeof value !== 'string') return false;
  const normalized = normalizeDomainString(value);
  return normalized.length > 0 && INSTITUTIONAL_DOMAIN_PATTERN.test(normalized);
};

/**
 * Parses raw institutional domains from backend representation:
 * - string[] (e.g. from JSON deserialized array)
 * - JSON string representation (e.g. '["institucion.edu", "frc.utn.edu.ar"]')
 * - legacy plain string (e.g. "institucion.edu")
 * Returns deduplicated, valid domains; an empty list is a valid answer (no restriction), and
 * null only when the value lists entries but none is valid, or is not a list at all.
 */
export function parseInstitutionalDomains(value: unknown): string[] | null {
  let rawList: unknown[] = [];
  if (Array.isArray(value)) {
    rawList = value;
  } else if (typeof value === 'string') {
    const trimmed = value.trim();
    if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
      try {
        const parsed: unknown = JSON.parse(trimmed);
        if (Array.isArray(parsed)) {
          rawList = parsed;
        }
      } catch {
        rawList = [trimmed];
      }
    } else if (trimmed.length > 0) {
      rawList = [trimmed];
    }
  }

  const validDomains: string[] = [];
  for (const item of rawList) {
    if (typeof item === 'string') {
      const normalized = normalizeDomainString(item);
      if (INSTITUTIONAL_DOMAIN_PATTERN.test(normalized) && !validDomains.includes(normalized)) {
        validDomains.push(normalized);
      }
    }
  }

  if (validDomains.length > 0) return validDomains;
  return rawList.length === 0 && isEmptyDomainList(value) ? [] : null;
}

/** An empty array, or its JSON text: what the backend sends for an organization without domains. */
function isEmptyDomainList(value: unknown): boolean {
  if (Array.isArray(value)) return value.length === 0;
  return typeof value === 'string' && /^\[\s*\]$/.test(value.trim());
}

/**
 * Types the list the backend returns. Each key falls back to its default on its own,
 * so one bad value never hides the others.
 */
export function toSystemSettings(entries: readonly SystemSetting[] | undefined): SystemSettings {
  // A body that is not a list (e.g. wrapped in an object) counts as nothing arrived,
  // and an item that is not an object is skipped instead of breaking every key.
  const list = Array.isArray(entries)
    ? (entries as readonly unknown[]).filter(
        (entry): entry is SystemSetting => typeof entry === 'object' && entry !== null,
      )
    : [];
  const byKey = new Map(list.map(entry => [entry.key, entry.value]));
  const pick = <T>(
    key: SystemSettingKey,
    isValid: (value: unknown) => value is T,
    fallback: T,
  ): T => {
    const value = byKey.get(key);
    return isValid(value) ? value : fallback;
  };

  const rawDomainValue = byKey.get(SYSTEM_SETTING_KEYS.institutionalDomain);
  const parsedDomains =
    parseInstitutionalDomains(rawDomainValue) ?? DEFAULT_SYSTEM_SETTINGS.institutionalDomains;

  return {
    language: pick(SYSTEM_SETTING_KEYS.language, isLanguage, DEFAULT_SYSTEM_SETTINGS.language),
    timeZone: pick(SYSTEM_SETTING_KEYS.timeZone, isTimeZone, DEFAULT_SYSTEM_SETTINGS.timeZone),
    dateTimeFormat: pick(
      SYSTEM_SETTING_KEYS.dateTimeFormat,
      isDateTimeFormat,
      DEFAULT_SYSTEM_SETTINGS.dateTimeFormat,
    ),
    numberLocale: pick(
      SYSTEM_SETTING_KEYS.numberLocale,
      isNumberLocale,
      DEFAULT_SYSTEM_SETTINGS.numberLocale,
    ),
    reportLimits: pick(
      SYSTEM_SETTING_KEYS.reportLimits,
      isReportLimits,
      DEFAULT_SYSTEM_SETTINGS.reportLimits,
    ),
    institutionalDomains: parsedDomains,
    institutionalDomain: parsedDomains[0] ?? DEFAULT_SYSTEM_SETTINGS.institutionalDomain,
    organizationLogo: pick(
      SYSTEM_SETTING_KEYS.organizationLogo,
      isOrganizationLogo,
      DEFAULT_SYSTEM_SETTINGS.organizationLogo,
    ),
    organizationFavicon: pick(
      SYSTEM_SETTING_KEYS.organizationFavicon,
      isOrganizationFavicon,
      DEFAULT_SYSTEM_SETTINGS.organizationFavicon,
    ),
    defaultChartType: pick(
      SYSTEM_SETTING_KEYS.defaultChartType,
      isDefaultChartType,
      DEFAULT_SYSTEM_SETTINGS.defaultChartType,
    ),
  };
}
