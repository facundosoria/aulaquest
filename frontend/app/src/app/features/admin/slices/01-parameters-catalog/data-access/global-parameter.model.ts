export type ParameterStatus = 'CONFIRMED' | 'CANDIDATE' | 'EXTERNAL' | 'SUSPENDED' | 'DEPRECATED';
export type ParameterCategory = 'ECONOMY' | 'EVALUATION' | 'SECURITY' | 'ACADEMIC' | 'OPERATIONS';
export type ParameterOrigin = 'DECLARED' | 'MANUAL';
export type ParameterReadiness = 'READY' | 'PLANNED';
export type ParameterScope = 'PLATFORM' | 'ORGANIZATION';
export type ParameterClassification = 'COURSE' | 'SYSTEM';

/**
 * A global parameter as returned by `GET /api/backoffice/parameters`
 * (backend: ParameterResponseDto). Only `key`, `value` and `version` are
 * always present; the descriptive metadata may be missing.
 */
export interface GlobalParameter {
  key: string;
  name?: string;
  description?: string;
  value: unknown;
  version: number;
  status: ParameterStatus;
  valueType?: string;
  consumers?: string[];
  category?: ParameterCategory;
  parameterType?: ParameterClassification;
  updatedAt?: string;
  sourceTeam?: string;
  dynamic?: boolean;
  origin?: ParameterOrigin;
  readiness?: ParameterReadiness;
  scope?: ParameterScope;
  drift?: boolean;
  ownerMicroservice?: string;
}

/** Known system parameter keys from migration seeds (V35). */
export const SEEDED_SYSTEM_KEYS = new Set<string>([
  'PAR-06',
  'PAR-07',
  'PAR-10',
  'PAR-11',
  'PAR-14',
  'PAR-15',
  'PAR-16',
  'PAR-17',
  'PAR-18',
  'PAR-22',
  'PAR-23',
  'PAR-24',
  'PAR-26',
  'PAR-27',
]);

/**
 * Determines whether a parameter is classified as SYSTEM.
 * Defaults to checking `parameterType === 'SYSTEM'` or the seeded system keys set.
 */
export function isSystemParameter(param: Pick<GlobalParameter, 'key' | 'parameterType'>): boolean {
  if (param.parameterType) {
    return param.parameterType === 'SYSTEM';
  }
  return SEEDED_SYSTEM_KEYS.has(param.key);
}

/**
 * A dynamic parameter is one created after the platform catalog: its key is neither a `PAR-` nor
 * a `SYS-` key (those prefixes are reserved). Backoffice does not send this flag yet, so the
 * screen deduces it from the key.
 */
export function isDynamicParameterKey(key: string | null | undefined): boolean {
  if (typeof key !== 'string') {
    return false;
  }
  const trimmed = key.trim();
  if (trimmed.length === 0) {
    return false;
  }
  return !trimmed.startsWith('PAR-') && !trimmed.startsWith('SYS-');
}

/**
 * Name a person reads for a parameter: the one its catalog declares (a micro's `name`, e.g.
 * "Tope de monedas por ajuste"), else its key. Texts, titles and toasts use it, never the key.
 */
export function parameterDisplayName(param: { key: string; name?: string | null }): string {
  const name = param.name?.trim() ?? '';
  return name !== '' ? name : param.key;
}

/**
 * Code shown beside a parameter's name: its `PAR-`/`SYS-` code. A dynamic key
 * (`t08.coin_grants.max_amount`) is the technical id of the micro that declared it, so it is not
 * shown as a code; the screens show it apart, as its "technical key", and in the edit form.
 */
export function parameterCode(key: string): string {
  const trimmed = key.trim();
  return isDynamicParameterKey(trimmed) ? '' : trimmed;
}

/**
 * Parameters the catalog does not list because the system settings screen (`/admin/settings`)
 * covers them: PAR-26, institutional email domains.
 *
 * PAR-27 stays in the catalog: it is the platform default of the maximum of trusted devices, and
 * the settings screen now edits the organization's own value in Users instead. The catalog is
 * where anyone who reads the parameters sees that default, read-only outside a platform session.
 */
export const PARAMETERS_EDITED_IN_SETTINGS: readonly string[] = ['PAR-26'];

/**
 * External parameters not seeded by Backoffice, shown with default references
 * (RF-CFG-04, Sprint 2). All of them are enabled and editable in the unified catalog.
 */
export const EXTERNAL_PARAMETERS: GlobalParameter[] = [
  {
    key: 'PAR-03',
    // i18n-exempt: static fallback rows, shown only when the registry omits the parameter
    name: 'Monedas por desafío',
    // i18n-exempt: static fallback rows, shown only when the registry omits the parameter
    description: 'Cantidad de monedas otorgadas por completar un desafío',
    value: { mandatory: 100, optional: 50 },
    version: 1,
    status: 'CONFIRMED',
    category: 'ECONOMY',
    parameterType: 'COURSE',
    sourceTeam: 'Tema 09 (Mercado)',
  },
  {
    key: 'PAR-06',
    name: 'Precio de una vida',
    description: 'Costo en monedas para recuperar una vida en el marketplace',
    value: 300,
    version: 1,
    status: 'CONFIRMED',
    category: 'ECONOMY',
    parameterType: 'SYSTEM',
    sourceTeam: 'Tema 09 (Mercado)',
  },
  {
    key: 'PAR-07',
    name: 'Precio de equipamiento',
    // i18n-exempt: static fallback rows, shown only when the registry omits the parameter
    description: 'Costo base de ítems de equipamiento y personalización',
    value: { avatarBorder: 150, badgeGlow: 300, titleColor: 500 },
    version: 1,
    status: 'CONFIRMED',
    category: 'ECONOMY',
    parameterType: 'SYSTEM',
    sourceTeam: 'Tema 09 (Mercado)',
  },
  {
    key: 'PAR-12',
    // i18n-exempt: static fallback rows, shown only when the registry omits the parameter
    name: 'Vidas iniciales y máximo',
    // i18n-exempt: static fallback rows, shown only when the registry omits the parameter
    description: 'Cantidad de vidas iniciales y tope máximo permitido',
    // Same keys Backoffice stores since V31: the update sends them back as is.
    value: { initial_lives: 3, max_lives: 3 },
    version: 1,
    status: 'CONFIRMED',
    category: 'ECONOMY',
    parameterType: 'COURSE',
    sourceTeam: 'Tema 08 (Banco)',
  },
  {
    key: 'PAR-24',
    // i18n-exempt: static fallback rows, shown only when the registry omits the parameter
    name: 'Timeout de inactividad de sesión',
    // i18n-exempt: static fallback rows, shown only when the registry omits the parameter
    description: 'Minutos de inactividad antes de cerrar la sesión automáticamente',
    value: 30,
    version: 1,
    status: 'CONFIRMED',
    category: 'SECURITY',
    parameterType: 'SYSTEM',
    sourceTeam: 'Tema 01 (Usuarios)',
  },
];
