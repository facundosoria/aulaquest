import { GenericComboboxOption, GenericSelectOption } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../core/i18n';
import { countryName } from '../../../core/utils/profile-place.util';

/** ISO-3166-1 alpha-2 codes; users-service validates against the same standard. */
const COUNTRY_CODES = [
  'AD',
  'AE',
  'AF',
  'AG',
  'AI',
  'AL',
  'AM',
  'AO',
  'AQ',
  'AR',
  'AS',
  'AT',
  'AU',
  'AW',
  'AX',
  'AZ',
  'BA',
  'BB',
  'BD',
  'BE',
  'BF',
  'BG',
  'BH',
  'BI',
  'BJ',
  'BL',
  'BM',
  'BN',
  'BO',
  'BQ',
  'BR',
  'BS',
  'BT',
  'BV',
  'BW',
  'BY',
  'BZ',
  'CA',
  'CC',
  'CD',
  'CF',
  'CG',
  'CH',
  'CI',
  'CK',
  'CL',
  'CM',
  'CN',
  'CO',
  'CR',
  'CU',
  'CV',
  'CW',
  'CX',
  'CY',
  'CZ',
  'DE',
  'DJ',
  'DK',
  'DM',
  'DO',
  'DZ',
  'EC',
  'EE',
  'EG',
  'EH',
  'ER',
  'ES',
  'ET',
  'FI',
  'FJ',
  'FK',
  'FM',
  'FO',
  'FR',
  'GA',
  'GB',
  'GD',
  'GE',
  'GF',
  'GG',
  'GH',
  'GI',
  'GL',
  'GM',
  'GN',
  'GP',
  'GQ',
  'GR',
  'GS',
  'GT',
  'GU',
  'GW',
  'GY',
  'HK',
  'HM',
  'HN',
  'HR',
  'HT',
  'HU',
  'ID',
  'IE',
  'IL',
  'IM',
  'IN',
  'IO',
  'IQ',
  'IR',
  'IS',
  'IT',
  'JE',
  'JM',
  'JO',
  'JP',
  'KE',
  'KG',
  'KH',
  'KI',
  'KM',
  'KN',
  'KP',
  'KR',
  'KW',
  'KY',
  'KZ',
  'LA',
  'LB',
  'LC',
  'LI',
  'LK',
  'LR',
  'LS',
  'LT',
  'LU',
  'LV',
  'LY',
  'MA',
  'MC',
  'MD',
  'ME',
  'MF',
  'MG',
  'MH',
  'MK',
  'ML',
  'MM',
  'MN',
  'MO',
  'MP',
  'MQ',
  'MR',
  'MS',
  'MT',
  'MU',
  'MV',
  'MW',
  'MX',
  'MY',
  'MZ',
  'NA',
  'NC',
  'NE',
  'NF',
  'NG',
  'NI',
  'NL',
  'NO',
  'NP',
  'NR',
  'NU',
  'NZ',
  'OM',
  'PA',
  'PE',
  'PF',
  'PG',
  'PH',
  'PK',
  'PL',
  'PM',
  'PN',
  'PR',
  'PS',
  'PT',
  'PW',
  'PY',
  'QA',
  'RE',
  'RO',
  'RS',
  'RU',
  'RW',
  'SA',
  'SB',
  'SC',
  'SD',
  'SE',
  'SG',
  'SH',
  'SI',
  'SJ',
  'SK',
  'SL',
  'SM',
  'SN',
  'SO',
  'SR',
  'SS',
  'ST',
  'SV',
  'SX',
  'SY',
  'SZ',
  'TC',
  'TD',
  'TF',
  'TG',
  'TH',
  'TJ',
  'TK',
  'TL',
  'TM',
  'TN',
  'TO',
  'TR',
  'TT',
  'TV',
  'TW',
  'TZ',
  'UA',
  'UG',
  'UM',
  'US',
  'UY',
  'UZ',
  'VA',
  'VC',
  'VE',
  'VG',
  'VI',
  'VN',
  'VU',
  'WF',
  'WS',
  'YE',
  'YT',
  'ZA',
  'ZM',
  'ZW',
];

const KNOWN_COUNTRY_CODES: ReadonlySet<string> = new Set(COUNTRY_CODES);

/**
 * A country's name in the locale. A code that is not an ISO 3166-1 one (blank, lowercase or
 * legacy) reads as itself, so the card and the public profile show the same text for it.
 */
export function countryLabel(code: string, locale = 'es-AR'): string {
  return KNOWN_COUNTRY_CODES.has(code) ? countryName(code, locale) : code;
}

/** Country options named and sorted in the given locale (Spanish by default). */
export function countryOptions(locale = 'es-AR'): GenericComboboxOption[] {
  return COUNTRY_CODES.map(code => ({ value: code, label: countryName(code, locale) })).sort(
    (a, b) => a.label.localeCompare(b.label, locale),
  );
}

/** The country whose provinces the profile offers as a list; any other place is typed by hand. */
export const REGION_LIST_COUNTRY = 'AR';

/** Argentine provinces and the autonomous city of Buenos Aires, A to Z. */
const ARGENTINE_PROVINCES: readonly string[] = [
  'Buenos Aires',
  'Catamarca',
  'Chaco',
  'Chubut',
  'Ciudad Autónoma de Buenos Aires',
  'Córdoba',
  'Corrientes',
  'Entre Ríos',
  'Formosa',
  'Jujuy',
  'La Pampa',
  'La Rioja',
  'Mendoza',
  'Misiones',
  'Neuquén',
  'Río Negro',
  'Salta',
  'San Juan',
  'San Luis',
  'Santa Cruz',
  'Santa Fe',
  'Santiago del Estero',
  'Tierra del Fuego',
  'Tucumán',
].sort((a, b) => a.localeCompare(b, 'es'));

/**
 * The province list for a country, or null when its place is typed by hand. A place saved earlier
 * that is not in the list (a city, from before the list held provinces) is kept as an option, so
 * editing never hides it.
 */
export function regionOptions(country: string, current: string): GenericSelectOption[] | null {
  if (country !== REGION_LIST_COUNTRY) return null;
  const names =
    ARGENTINE_PROVINCES.includes(current) || !current
      ? ARGENTINE_PROVINCES
      : [current, ...ARGENTINE_PROVINCES];
  return names.map(name => ({ value: name, label: name }));
}

/**
 * What the place field is called: a province where the list holds provinces, a city elsewhere.
 * A value saved earlier that is not a province (an Argentine "Rosario") still reads as a city.
 */
export function placeLabelKey(
  country: string | null | undefined,
  place: string | null | undefined = null,
): string {
  const isProvince =
    country === REGION_LIST_COUNTRY && (!place || ARGENTINE_PROVINCES.includes(place));
  return isProvince ? 'profile.details.province' : 'profile.details.city';
}

/**
 * The zones the profile offers, each with the translation key of its name under
 * `profile.details.timeZones`. A zone reads as its country, never as an IANA id: one entry per
 * country, with a qualifier only where a country has more than one entry (the United States,
 * Canada, Australia and the Canary Islands, which keep another time from the rest of theirs).
 * Grouped by region, west to east: the platform's own cohorts first, then everywhere its users
 * move to. users-service accepts any IANA id, so a zone saved elsewhere still shows.
 */
const OFFERED_TIME_ZONES: readonly { readonly zone: string; readonly key: string }[] = [
  // South America
  { zone: 'America/Argentina/Cordoba', key: 'argentina' },
  { zone: 'America/Montevideo', key: 'uruguay' },
  { zone: 'America/Sao_Paulo', key: 'brazil' },
  { zone: 'America/Santiago', key: 'chile' },
  { zone: 'America/Asuncion', key: 'paraguay' },
  { zone: 'America/La_Paz', key: 'bolivia' },
  { zone: 'America/Caracas', key: 'venezuela' },
  { zone: 'America/Lima', key: 'peru' },
  { zone: 'America/Bogota', key: 'colombia' },
  { zone: 'America/Guayaquil', key: 'ecuador' },
  // Central America and the Caribbean
  { zone: 'America/Panama', key: 'panama' },
  { zone: 'America/Costa_Rica', key: 'costaRica' },
  { zone: 'America/Guatemala', key: 'guatemala' },
  { zone: 'America/Havana', key: 'cuba' },
  { zone: 'America/Santo_Domingo', key: 'dominicanRepublic' },
  // North America
  { zone: 'America/Mexico_City', key: 'mexico' },
  { zone: 'America/New_York', key: 'usEast' },
  { zone: 'America/Chicago', key: 'usCentral' },
  { zone: 'America/Los_Angeles', key: 'usWest' },
  { zone: 'America/Toronto', key: 'canadaEast' },
  { zone: 'America/Vancouver', key: 'canadaWest' },
  // Europe
  { zone: 'Europe/Lisbon', key: 'portugal' },
  { zone: 'Atlantic/Canary', key: 'canaryIslands' },
  { zone: 'Europe/Madrid', key: 'spain' },
  { zone: 'Europe/London', key: 'unitedKingdom' },
  { zone: 'Europe/Paris', key: 'france' },
  { zone: 'Europe/Berlin', key: 'germany' },
  { zone: 'Europe/Rome', key: 'italy' },
  // Africa, Asia and Oceania
  { zone: 'Africa/Johannesburg', key: 'southAfrica' },
  { zone: 'Asia/Kolkata', key: 'india' },
  { zone: 'Asia/Shanghai', key: 'china' },
  { zone: 'Asia/Tokyo', key: 'japan' },
  { zone: 'Australia/Sydney', key: 'australiaEast' },
  { zone: 'Pacific/Auckland', key: 'newZealand' },
];

/** The zones the profile offers, in the order the combobox lists them. */
export const PROFILE_TIME_ZONES: readonly string[] = OFFERED_TIME_ZONES.map(entry => entry.zone);

const TIME_ZONE_NAME_KEYS: Readonly<Record<string, string>> = Object.fromEntries(
  OFFERED_TIME_ZONES.map(entry => [entry.zone, entry.key]),
);

/** The offered zone every Argentine IANA id stands for: they all keep the same time. */
const ARGENTINA_ZONE = 'America/Argentina/Cordoba';

/**
 * Older names and links of an offered zone (`US/Eastern`, `Asia/Calcutta`, `America/Buenos_Aires`):
 * each is the same zone under another id, so it reads as that country and stands in for that entry
 * instead of being added as an extra one. Only true links are listed: a zone that merely shares an
 * offset with an offered one (Jamaica and Peru, for instance) is another country and is not here.
 */
const ZONE_ALIASES: Readonly<Record<string, string>> = {
  'America/Buenos_Aires': ARGENTINA_ZONE,
  'America/Cordoba': ARGENTINA_ZONE,
  'America/Mendoza': ARGENTINA_ZONE,
  'America/Rosario': ARGENTINA_ZONE,
  'America/Catamarca': ARGENTINA_ZONE,
  'America/Jujuy': ARGENTINA_ZONE,
  'Brazil/East': 'America/Sao_Paulo',
  'Chile/Continental': 'America/Santiago',
  Cuba: 'America/Havana',
  'Mexico/General': 'America/Mexico_City',
  'US/Eastern': 'America/New_York',
  'US/Central': 'America/Chicago',
  'US/Pacific': 'America/Los_Angeles',
  'Canada/Eastern': 'America/Toronto',
  'America/Montreal': 'America/Toronto',
  'Canada/Pacific': 'America/Vancouver',
  Portugal: 'Europe/Lisbon',
  GB: 'Europe/London',
  'Europe/Belfast': 'Europe/London',
  'Asia/Calcutta': 'Asia/Kolkata',
  PRC: 'Asia/Shanghai',
  'Asia/Chongqing': 'Asia/Shanghai',
  'Asia/Harbin': 'Asia/Shanghai',
  Japan: 'Asia/Tokyo',
  'Australia/NSW': 'Australia/Sydney',
  'Australia/ACT': 'Australia/Sydney',
  'Australia/Canberra': 'Australia/Sydney',
  NZ: 'Pacific/Auckland',
};

/** The offered zone a saved one is the same zone as, or `null` when it has none. */
function offeredEquivalent(zone: string): string | null {
  if (zone.startsWith('America/Argentina/')) return ARGENTINA_ZONE;
  return ZONE_ALIASES[zone] ?? null;
}

/**
 * Offset of a zone at an instant as `GMT-03:00`, the one in force then (a zone with daylight
 * saving time changes during the year). `null` when the browser does not know the zone.
 */
export function gmtOffset(zone: string, at: Date = new Date()): string | null {
  try {
    const name = new Intl.DateTimeFormat('en-US', { timeZone: zone, timeZoneName: 'longOffset' })
      .formatToParts(at)
      .find(part => part.type === 'timeZoneName')?.value;
    if (!name) return null;
    return name === 'GMT' ? 'GMT+00:00' : name.replace('−', '-');
  } catch {
    return null;
  }
}

/**
 * The city of an IANA id (`Asia/Tehran` is `Tehran`): all there is to say about a zone that has
 * no country name of its own.
 */
function cityOf(zone: string): string {
  return (zone.split('/').at(-1) ?? zone).replace(/_/g, ' ');
}

/**
 * How a zone reads: `GMT-03:00 · Argentina`. The name is the country, never the IANA id. A saved
 * zone that is not offered reads as its country when it is the same zone as an offered one (any
 * Argentine id, `US/Eastern`, `Asia/Calcutta`...), and as its city otherwise, so a value saved
 * earlier never turns blank.
 */
export function timeZoneLabel(zone: string, i18n: I18nPort, at: Date = new Date()): string {
  const key = TIME_ZONE_NAME_KEYS[offeredEquivalent(zone) ?? zone];
  const nameKey = key ? `profile.details.timeZones.${key}` : null;
  const name = nameKey && i18n.has(nameKey) ? i18n.t(nameKey) : cityOf(zone);
  const offset = gmtOffset(zone, at);
  return offset ? `${offset} · ${name}` : name;
}

/**
 * The offered zones, plus the stored one when it is not among them. A stored zone that is the same
 * zone as an offered one (any Argentine id, `US/Eastern`...) stands in for that entry instead of
 * repeating it, so the list has one "Argentina" and saving without touching the field keeps the
 * stored id. A stored zone with no offered equivalent is listed last, as its city. `at` is the date
 * every offset is read at: pass the one the read view uses, so both show the same offset.
 */
export function timeZoneOptions(
  current: string | null,
  i18n: I18nPort,
  at: Date = new Date(),
): GenericComboboxOption[] {
  let zones: readonly string[] = PROFILE_TIME_ZONES;
  if (current && !zones.includes(current)) {
    const equivalent = offeredEquivalent(current);
    zones = equivalent
      ? zones.map(zone => (zone === equivalent ? current : zone))
      : [...zones, current];
  }
  return zones.map(zone => ({ value: zone, label: timeZoneLabel(zone, i18n, at) }));
}
