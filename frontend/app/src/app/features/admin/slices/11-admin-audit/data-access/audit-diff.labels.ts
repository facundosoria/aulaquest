import { I18nPort } from '../../../../../core/i18n';
import {
  OWNER_MICROSERVICE_KEYS,
  PARAMETER_TYPE_KEYS,
  VALUE_TYPE_KEYS,
  LocalizedOption,
} from '../../01-parameters-catalog/data-access/parameter-definition-creation.models';
import { REPORT_EXPORT_TYPES } from '../../07-admin-dashboard-shell/services/report-export.models';
import { AuditEntry } from './admin-audit.models';
import { isPlainObject, valueText } from './audit-diff.view';
import { isUuid, MISSING_VALUE } from './audit-entry.view';

/** i18n prefix of the comparison texts. */
const DIFF_KEYS = 'admin.backoffice.audit.diff';

/** Separator between the rules of a validation rule set, e.g. "Largo máximo: 20 · Largo mínimo: 5". */
const RULES_SEPARATOR = ' · ';

/** Fields whose value is one of a closed set of codes, with the options that name each code. */
const CODE_FIELDS: ReadonlyMap<string, readonly LocalizedOption[]> = new Map([
  ['ownerMicroservice', OWNER_MICROSERVICE_KEYS],
  ['parameterType', PARAMETER_TYPE_KEYS],
  ['valueType', VALUE_TYPE_KEYS],
]);

/** Status codes of a parameter definition and the key that names each one. */
const STATUS_KEYS: ReadonlyMap<string, string> = new Map([
  ['ACTIVE', 'active'],
  ['INACTIVE', 'inactive'],
  ['DEPRECATED', 'deprecated'],
  ['ARCHIVED', 'archived'],
]);

/** Course membership roles, distinct from the actor's global role. */
const ROLE_KEYS: ReadonlyMap<string, string> = new Map([
  ['GESTOR', 'manager'],
  ['MANAGER', 'manager'],
  ['PROFESSOR', 'professor'],
  ['PROFESSOR_READ_ONLY', 'professorReadOnly'],
]);

/** Stored field names holding a professor identifier, kept hidden when a readable name is present. */
export const PROFESSOR_ID_FIELDS: readonly string[] = ['professor_id', 'professorId'];

/** Stored field names holding a professor display name. */
export const PROFESSOR_NAME_FIELDS: readonly string[] = ['professor_name', 'professorName'];

/** All stored field names representing a professor, shared by labels and diff rows. */
export const PROFESSOR_FIELDS: readonly string[] = [
  ...PROFESSOR_ID_FIELDS,
  ...PROFESSOR_NAME_FIELDS,
];

/** Closed codes added by the Backoffice auditors; unknown codes remain visible verbatim. */
const VALUE_CODES: ReadonlyMap<string, readonly string[]> = new Map([
  [
    'indicator',
    [
      'FAILURE_RATE',
      'INACTIVITY_DAYS',
      'HIGH_RISK_STUDENTS_RATE',
      'DROPOUT_RATE',
      'CSAT_SATISFACTION',
    ],
  ],
  // Synchronous exports and historical unsupported exports also appear in audit snapshots.
  ['exportType', [...REPORT_EXPORT_TYPES, 'PARAMETERS', 'CSAT', 'AI_CONSUMPTION_METRICS']],
  ['format', ['PDF', 'CSV', 'XLSX', 'JSON']],
  ['status', ['APPROVED', 'PENDING_REVIEW', 'RESOLVED', 'DISABLED']],
  ['language', ['es', 'en', 'pt']],
]);

/** Only matching names may replace identifiers; a model name never names its credential. */
const IDENTIFIER_NAMES: ReadonlyMap<string, readonly string[]> = new Map([
  ['id', ['model_name', 'display_name', 'title', 'indicator', 'name']],
  ['credentialId', ['display_name']],
  ['previousActiveModelId', ['previous_active_label']],
  ['courseId', ['course_name']],
  ['alertId', ['title', 'indicator']],
]);

/** Reasons the backend writes itself, in English or as codes, and the key that translates each one. */
const REASON_KEYS: ReadonlyMap<string, string> = new Map([
  ['Initial dynamic parameter definition creation', 'initialDefinition'],
  ['OVERRIDE_REMOVED', 'overrideRemoved'],
  ['ORGANIZATION_PARAMETER_DELETED', 'organizationParameterDeleted'],
  ['Initial organization email domain rules', 'initialOrganizationDomains'],
  ['Changed from system setting SYS-06', 'changedFromSys06'],
]);

/** `param_key` and `paramKey` are the same field: the audit trail may carry either spelling. */
function camelCase(name: string): string {
  return name.replace(/_([a-zA-Z0-9])/g, (_match, letter: string) => letter.toUpperCase());
}

/**
 * Name of a stored field as the ADMIN reads it (`param_key` → "Clave"). A field the dictionary
 * does not know keeps its stored name, so no data of another kind of event is ever hidden.
 */
export function auditFieldLabel(i18n: I18nPort, field: string): string {
  const key = `${DIFF_KEYS}.fields.${camelCase(field)}`;
  return i18n.has(key) ? i18n.t(key) : field;
}

/**
 * A stored value as the ADMIN reads it: a known code by its name (`T01_USERS` → "Usuarios y
 * Autenticación"), a validation rule set as a sentence, anything else as `text`, the plain form
 * the comparison already had.
 *
 * @param field stored name of the field the value belongs to; null for a plain value.
 * @param value the stored value.
 * @param text the plain text of the value, returned when nothing names it better.
 * @param snapshot same-side stored object, used only to name its matching identifiers.
 */
export function auditValueLabel(
  i18n: I18nPort,
  field: string | null,
  value: unknown,
  text: string,
  snapshot?: unknown,
): string {
  if (field === null) return text;
  const name = camelCase(field);
  if (typeof value === 'string' && isUuid(value) && isPlainObject(snapshot)) {
    for (const candidate of IDENTIFIER_NAMES.get(name) ?? []) {
      const label = snapshot[candidate] ?? snapshot[camelCase(candidate)];
      if (typeof label === 'string' && label.trim() && !isUuid(label)) {
        return auditValueLabel(i18n, candidate, label, label);
      }
    }
  }
  if (name === 'courseId' && typeof value === 'string' && isUuid(value)) {
    return i18n.t(`${DIFF_KEYS}.values.unnamedCourse`);
  }
  if (name === 'validationRules' && isPlainObject(value)) {
    return rulesText(i18n, value) ?? text;
  }
  if (name === 'aiEnabled' && typeof value === 'boolean') {
    return i18n.t(DIFF_KEYS + '.ai.' + (value ? 'enabled' : 'disabled'));
  }
  if (
    PROFESSOR_FIELDS.some(candidate => camelCase(candidate) === name) &&
    isUuid(typeof value === 'string' ? value : null)
  ) {
    return i18n.t(DIFF_KEYS + '.professorNameMissing');
  }
  if (name === 'period' && isPlainObject(value)) {
    return periodText(i18n, value);
  }
  if (typeof value === 'boolean') return i18n.t(`${DIFF_KEYS}.values.${value ? 'yes' : 'no'}`);
  if (typeof value !== 'string') return text;
  const roleKey = ROLE_KEYS.get(value);
  if (name === 'role' && roleKey !== undefined) return i18n.t(DIFF_KEYS + '.roles.' + roleKey);
  const option = CODE_FIELDS.get(name)?.find(candidate => candidate.value === value);
  if (option && i18n.has(option.labelKey)) return i18n.t(option.labelKey);
  const code = name === 'format' ? value.toUpperCase() : value;
  if (VALUE_CODES.get(name)?.includes(code)) {
    return i18n.t(`${DIFF_KEYS}.values.${name}.${code}`);
  }
  const statusKey = STATUS_KEYS.get(value);
  if (name === 'status' && statusKey !== undefined) {
    return i18n.t(`${DIFF_KEYS}.statuses.${statusKey}`);
  }
  return text;
}

/** The raw reason text from the entry, falling back to `payload.reason` only when `entry.reason` is absent. */
export function rawReasonOf(
  entry: Pick<AuditEntry, 'reason' | 'payload'> | null | undefined,
): string | null {
  if (!entry) {
    return null;
  }
  const reason = entry.reason ?? entry.payload?.['reason'];
  if (typeof reason !== 'string') {
    return null;
  }
  const trimmed = reason.trim();
  return trimmed === '' ? null : trimmed;
}

/** The reason of a change, translated when it is one the backend writes itself. */
export function auditReasonLabel(i18n: I18nPort, reason: string): string {
  const key = REASON_KEYS.get(reason);
  return key === undefined ? reason : i18n.t(`${DIFF_KEYS}.reasons.${key}`);
}

/** Both period boundaries stay explicit; extra stored fields are preserved for forward compatibility. */
function periodText(i18n: I18nPort, period: Record<string, unknown>): string {
  const fields = new Set(['from', 'to', ...Object.keys(period)]);
  return [...fields]
    .map(field => {
      const value = Object.hasOwn(period, field) ? period[field] : null;
      const text = value == null ? MISSING_VALUE : valueText(value);
      return `${auditFieldLabel(i18n, field)}: ${text}`;
    })
    .join(RULES_SEPARATOR);
}

/** Validation rules as one sentence; null for an empty set, which reads better as `{}`. */
function rulesText(i18n: I18nPort, rules: Record<string, unknown>): string | null {
  const entries = Object.entries(rules);
  if (entries.length === 0) return null;
  return entries
    .map(([rule, limit]) => {
      const key = `${DIFF_KEYS}.rules.${camelCase(rule)}`;
      const name = i18n.has(key) ? i18n.t(key) : rule;
      const shown = Array.isArray(limit) ? limit.map(valueText).join(', ') : valueText(limit);
      return `${name}: ${shown}`;
    })
    .join(RULES_SEPARATOR);
}
