import { formatDate } from '@angular/common';

import { formatInstant } from '../../../../../core/format';
import { I18nPort } from '../../../../../core/i18n';
import { CsvColumn } from '../../../../../core/services/export.service';

import { AuditEntry } from './admin-audit.models';
import { auditReasonLabel, rawReasonOf } from './audit-diff.labels';
import { isPlainObject } from './audit-diff.view';
import {
  NO_AUTHOR_LABEL_KEY,
  auditActorLabelKey,
  entityTypeLabelKey,
  serviceRoleLabelKey,
} from './audit-event-types';

/** Local-time format of the audit timestamps; largest unit first, so text sort is chronological. */
export const AUDIT_TIMESTAMP_FORMAT = 'yyyy-MM-dd HH:mm:ss';

/** Placeholder for a value the backend did not report. */
export const MISSING_VALUE = '—';

/** Account ids are UUIDs; a person must never be read as one on screen. */
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Name shown for a person whose account could not be named (also the export default). */
export const UNNAMED_PERSON = 'Usuario sin nombre';

/** Whether a value is an account id, which the ADMIN must not be shown as it is. */
export function isUuid(value: string | null | undefined): boolean {
  return UUID_PATTERN.test(value?.trim() ?? '');
}

/** How a person is named: the names already read, and the texts for when there is none. */
export interface PersonNaming {
  /** Fallback for an account that could not be named. */
  unnamed: string;
  /** True while names are still being read, so the cell waits instead of saying "unnamed". */
  resolving: boolean;
}

/**
 * Text for an id that names a person: the name when it is known; for an account id never the id
 * itself ("…" while its name is being read, the unnamed text otherwise); any other code as it came.
 *
 * @param id actor or resource id of the entry
 * @param names names read so far, by account id
 * @param naming texts for the cases without a name
 */
export function personLabel(
  id: string | null | undefined,
  names: ReadonlyMap<string, string>,
  naming: PersonNaming,
): string {
  const value = id?.trim() ?? '';
  if (value === '') {
    return MISSING_VALUE;
  }
  if (!isUuid(value)) {
    return value;
  }
  // A name made only of spaces (an account without names) is no name: it falls back like a missing one.
  const name = names.get(value)?.trim();
  if (name) {
    return name;
  }
  return naming.resolving ? '…' : naming.unnamed;
}

/** Account ids an entry names (its actor and, when it is an account id, its resource). */
export function personIdsOf(entries: AuditEntry[]): string[] {
  const ids = new Set<string>();
  for (const entry of entries) {
    for (const id of [entry.actorId, resourceOf(entry)]) {
      if (id && isUuid(id)) {
        ids.add(id.trim());
      }
    }
  }
  return [...ids];
}

/** One audit record flattened for the CSV export. */
export type AuditExportRow = Record<string, unknown> & {
  occurredAt: string;
  actor: string;
  role: string;
  action: string;
  resource: string;
  source: string;
  reason: string;
  entityType: string;
  /** Value before the change, as stored (JSON in the cell); null for a creation. */
  before: unknown;
  /** Value after the change, as stored. */
  after: unknown;
  detail: Record<string, unknown> | null;
};

/**
 * Columns of the audit CSV, with i18n keys for the headers. The resource holds the stable key
 * (`entityKey`, e.g. `PAR-12`): the file is for filtering and joining, and a key does not change
 * when the parameter is renamed. The table on screen shows the stored name (`summaryLabel`)
 * followed by that same key, so a row of the file can be found on screen.
 */
export const AUDIT_CSV_COLUMNS: CsvColumn<AuditExportRow>[] = [
  { key: 'occurredAt', header: 'admin.backoffice.audit.export.columns.occurredAt' },
  { key: 'actor', header: 'admin.backoffice.audit.export.columns.actor' },
  { key: 'role', header: 'admin.backoffice.audit.export.columns.role' },
  { key: 'action', header: 'admin.backoffice.audit.export.columns.action' },
  { key: 'resource', header: 'admin.backoffice.audit.export.columns.resource' },
  { key: 'source', header: 'admin.backoffice.audit.export.columns.source' },
  { key: 'entityType', header: 'admin.backoffice.audit.export.columns.entityType' },
  { key: 'reason', header: 'admin.backoffice.audit.export.columns.reason' },
  { key: 'before', header: 'admin.backoffice.audit.export.columns.before' },
  { key: 'after', header: 'admin.backoffice.audit.export.columns.after' },
  { key: 'detail', header: 'admin.backoffice.audit.export.columns.detail' },
];

/** A cell a spreadsheet would run as a formula (`=`, `+`, `-`, `@`, tab or carriage return). */
const FORMULA_START = /^[=+\-@\t\r]/;

/** A plain number, which a spreadsheet reads as a number even with a leading sign. */
const PLAIN_NUMBER = /^[+-]?\d+([.,]\d+)?$/;

/**
 * Audited resource of an entry: its `entityKey` (BE #215), never a UUID. An entry without one
 * comes from an older backend, whose payload has no fixed shape, so the known keys are tried in
 * order. The payload arrives with its keys as stored (S3-17): `resource`, `param_key` (a
 * parameter change), then `target_key`; the camelCase forms are still read for older rows.
 */
export function resourceOf(entry: AuditEntry): string {
  const entityKey = entry.entityKey?.trim();
  if (entityKey) {
    return entityKey;
  }
  const payload = entry.payload ?? {};
  for (const key of ['resource', 'param_key', 'paramKey', 'target_key', 'targetKey']) {
    const value = payload[key];
    if (typeof value === 'string' && value.trim() !== '') {
      return value;
    }
  }
  return MISSING_VALUE;
}

/** Pattern of the synthetic key the backend writes when a cohort has no historic label yet. */
const GENERIC_COHORT_KEY_PATTERN = /^COH-[0-9a-f]{8}$/i;

/**
 * Returns `summaryLabel` only when it carries a human-readable name. For `COURSE_COHORT` entries
 * without a directory name, the backend populates `summary_label` with `entity_key` (`COH-XXXXXXXX`),
 * which must not block client-side course fallbacks.
 */
export function meaningfulSummaryLabel(
  entry: Pick<AuditEntry, 'entityType' | 'entityKey' | 'summaryLabel'>,
): string {
  const label = entry.summaryLabel?.trim() ?? '';
  // An id where a name belongs (`summaryLabel` = UUID) names nothing: the key is used instead.
  if (label === '' || isUuid(label)) {
    return '';
  }
  if (entry.entityType === 'COURSE_COHORT') {
    const key = entry.entityKey?.trim() ?? '';
    if (
      (key !== '' && label.toLowerCase() === key.toLowerCase()) ||
      GENERIC_COHORT_KEY_PATTERN.test(label)
    ) {
      return '';
    }
  }
  return label;
}

/** Reads `course_name` / `courseName` stored inside an audit snapshot when present. */
function snapshotCourseName(entry: Pick<AuditEntry, 'oldValue' | 'newValue'>): string {
  for (const raw of [entry.newValue, entry.oldValue]) {
    if (!isPlainObject(raw)) {
      continue;
    }
    for (const field of ['course_name', 'courseName']) {
      const value = raw[field];
      if (typeof value === 'string' && value.trim() !== '') {
        return value.trim();
      }
    }
  }
  return '';
}

/**
 * Resolves the display label of a `COURSE_COHORT` audit entry without ever returning an internal
 * `COH-XXXXXXXX` code: real historic label -> live course catalog -> snapshot name -> empty.
 */
export function courseCohortDisplayName(
  entry: Pick<
    AuditEntry,
    'entityType' | 'entityKey' | 'summaryLabel' | 'courseId' | 'oldValue' | 'newValue'
  >,
  courseNames: ReadonlyMap<string, string>,
): string {
  const summaryLabel = meaningfulSummaryLabel(entry);
  if (summaryLabel !== '') {
    return summaryLabel;
  }
  const courseId = entry.courseId?.trim() ?? '';
  const catalogName = courseId !== '' ? (courseNames.get(courseId)?.trim() ?? '') : '';
  if (catalogName !== '') {
    return catalogName;
  }
  return snapshotCourseName(entry);
}

/**
 * Name of the audited resource as a person reads it: the label the backend sends with the entry
 * (a parameter's catalog name), else its key from {@link resourceOf}. A UUID label is skipped.
 */
export function resourceNameOf(entry: AuditEntry): string {
  const label = meaningfulSummaryLabel(entry);
  return label !== '' ? label : resourceOf(entry);
}

/**
 * Key of the entity (`PAR-13`) when the entry is titled by its name, so the ADMIN can match it
 * against the "Recurso" filter and the CSV, which use the key; empty when the title is the key.
 */
export function resourceKeyOf(entry: AuditEntry): string {
  const name = meaningfulSummaryLabel(entry);
  const key = entry.entityKey?.trim() ?? '';
  return name !== '' && key !== '' && key !== name ? key : '';
}

/**
 * Formats an audit timestamp with {@link AUDIT_TIMESTAMP_FORMAT}, or returns the raw value when it
 * cannot be parsed. With a time zone (SYS-02) it shows the same hour as the table; without one, the
 * browser's.
 *
 * @param value ISO-8601 timestamp of the entry
 * @param locale locale of the app
 * @param timeZone IANA zone of SYS-02, e.g. `America/Argentina/Cordoba`
 */
export function formatAuditTimestamp(value: string, locale: string, timeZone?: string): string {
  if (timeZone) {
    return formatInstant(value, AUDIT_TIMESTAMP_FORMAT, locale, timeZone);
  }
  try {
    return formatDate(value, AUDIT_TIMESTAMP_FORMAT, locale);
  } catch {
    return value;
  }
}

/**
 * A text cell a spreadsheet would read as a formula, made literal with a leading `'` (OWASP CSV
 * injection). Texts typed by an ADMIN (a reason, a text parameter) reach the file as they are.
 * Numbers and anything else pass untouched.
 *
 * @param value cell value
 */
export function csvSafe(value: unknown): unknown {
  if (typeof value !== 'string' || !FORMULA_START.test(value) || PLAIN_NUMBER.test(value)) {
    return value;
  }
  return `'${value}`;
}

/** Options controlling how an audit actor is formatted for table, drawer, or CSV. */
export interface ActorDisplayOptions {
  names?: ReadonlyMap<string, string>;
  naming?: PersonNaming;
  translate?: (key: string) => string;
  /** Used for non-system/service entries with an id when the caller supplies the pre-resolved name. */
  unresolvedPerson?: () => string;
  /** Value returned when no actor identifier or historic name is present (e.g. '' or MISSING_VALUE). */
  empty?: string;
}

/**
 * Resolves the display label of an audit actor using one precedence across table, drawer, and CSV:
 * platform/service actor label -> historic actor name -> resolved person name -> empty placeholder.
 */
export function auditActorDisplay(
  entry: Pick<AuditEntry, 'actorId' | 'actorName' | 'actorKind'>,
  options: ActorDisplayOptions = {},
): string {
  const {
    names = new Map<string, string>(),
    naming = { unnamed: UNNAMED_PERSON, resolving: false },
    translate,
    unresolvedPerson,
    empty = MISSING_VALUE,
  } = options;
  const actorId = entry.actorId?.trim() ?? '';
  const systemOrServiceKey = auditActorLabelKey(actorId, entry.actorKind);
  if (systemOrServiceKey) {
    if (translate) {
      return translate(systemOrServiceKey);
    }
    const kind = entry.actorKind?.trim() ?? '';
    return actorId !== '' ? actorId : kind !== '' ? kind : empty;
  }
  const historicName = entry.actorName?.trim();
  if (historicName) {
    return historicName;
  }
  if (actorId === '') {
    return empty;
  }
  if (unresolvedPerson) {
    return unresolvedPerson();
  }
  return personLabel(entry.actorId, names, naming);
}

/** Translates a known entity type when `i18n` is provided, falling back to its raw code or `—`. */
export function auditEntityTypeDisplay(
  entityType: string | null | undefined,
  i18n?: I18nPort,
): string {
  const value = entityType?.trim() ?? '';
  if (value === '') {
    return MISSING_VALUE;
  }
  const key = entityTypeLabelKey(value);
  return key && i18n?.has(key) ? i18n.t(key) : value;
}

/** Formats an entry's reason using the shared fallback and translation rules. */
export function auditReasonDisplay(entry: AuditEntry, i18n?: I18nPort): string {
  const raw = rawReasonOf(entry);
  if (raw === null) {
    return MISSING_VALUE;
  }
  return i18n ? auditReasonLabel(i18n, raw) : raw;
}

/**
 * Flattens one entry into the CSV row: the same values as the table, with the
 * full correlation id and the whole payload as detail. Text cells go through {@link csvSafe}.
 *
 * @param entry audit record
 * @param locale locale of the app, for the timestamp
 * @param naming names read so far and the unnamed text; without it an account id reads as unnamed
 * @param timeZone zone of SYS-02, so the file shows the hour the table shows
 * @param i18n optional translator for system/service actors, entity types, and backend reasons
 */
export function toAuditExportRow(
  entry: AuditEntry,
  locale: string,
  naming: { names: ReadonlyMap<string, string>; unnamed: string; noAuthor?: string } = {
    names: new Map(),
    unnamed: UNNAMED_PERSON,
  },
  timeZone?: string,
  i18n?: I18nPort,
): AuditExportRow {
  const person = { unnamed: naming.unnamed, resolving: false };
  const isNoAuthor = auditActorLabelKey(entry.actorId, entry.actorKind) === NO_AUTHOR_LABEL_KEY;
  const translate = i18n ? (key: string): string => i18n.t(key) : undefined;
  const actor =
    !i18n && isNoAuthor && naming.noAuthor
      ? naming.noAuthor
      : auditActorDisplay(entry, { names: naming.names, naming: person, translate });
  const roleServiceKey = i18n ? serviceRoleLabelKey(entry.role) : null;
  const rawRole = entry.role?.trim() ?? '';
  const role =
    i18n && roleServiceKey ? i18n.t(roleServiceKey) : rawRole === '' ? MISSING_VALUE : rawRole;
  return {
    occurredAt: formatAuditTimestamp(entry.occurredAt, locale, timeZone),
    actor: csvSafe(actor) as string,
    role: csvSafe(role) as string,
    action: csvSafe(entry.eventType) as string,
    resource: csvSafe(personLabel(resourceOf(entry), naming.names, person)) as string,
    source: csvSafe(entry.source ?? MISSING_VALUE) as string,
    reason: csvSafe(auditReasonDisplay(entry, i18n)) as string,
    entityType: csvSafe(auditEntityTypeDisplay(entry.entityType, i18n)) as string,
    before: csvSafe(entry.oldValue ?? null),
    after: csvSafe(entry.newValue ?? null),
    detail: entry.payload ?? null,
  };
}
