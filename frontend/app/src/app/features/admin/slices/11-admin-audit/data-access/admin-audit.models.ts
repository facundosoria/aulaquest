import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../../core/pagination';

/** Page size requested to `GET /backoffice/audit` (the backend accepts 1 to 100): the dense-table default. */
export const AUDIT_PAGE_SIZE: number = PAGE_SIZE.dense;

/** Rows per page the ADMIN can pick on both audit tabs; every value is within the backend range (1 to 100). */
export const AUDIT_PAGE_SIZE_OPTIONS: number[] = PAGE_SIZE_OPTIONS.dense;

/** Page size of the export requests: the largest one the backend accepts. */
export const AUDIT_EXPORT_PAGE_SIZE = 100;

/** Most records one export downloads, so a broad filter cannot flood the browser. */
export const MAX_EXPORT_ROWS = 1000;

/**
 * One record of the administrative audit history, as returned by the
 * Backoffice from its own history (FX-03). `eventId`, `eventType` and
 * `occurredAt` are always set: an entry the backend sent without them gets a
 * row id from its position and empty texts (`toAuditEntry`).
 *
 * `payload`, `oldValue` and `newValue` are data, not wire fields: their keys arrive exactly as
 * the backend stored them (`param_key`, `initialLives`...) and are never renamed (S3-17).
 */
export interface AuditEntry {
  eventId: string;
  eventType: string;
  /** ISO-8601 timestamp set by the producer of the audited action. */
  occurredAt: string;
  correlationId?: string | null;
  actorId?: string | null;
  /** Kind of principal recorded by the backend (`PERSON`, `SERVICE`, `SYSTEM`). */
  actorKind?: string | null;
  /** Author name as it was when the action happened. */
  actorName?: string | null;
  reason?: string | null;
  courseId?: string | null;
  role?: string | null;
  source?: string | null;
  payload?: Record<string, unknown> | null;
  /** Kind of entity (`AuditEntityTypes` of BE #215, e.g. `GLOBAL_PARAMETER`); null before S3-13. */
  entityType?: string | null;
  /** Readable key of the entity (e.g. `PAR-13`), never a UUID. */
  entityKey?: string | null;
  /** Entity name as it was when the action happened, else its key. */
  summaryLabel?: string | null;
  /** Value before the change, as JSON; null when the entity was created. */
  oldValue?: unknown;
  /** Value after the change, as JSON. */
  newValue?: unknown;
}

/** One page of the history: `{ items, total, nextOffset }`. */
export interface AuditPage {
  items: AuditEntry[] | null;
  /** Total records matching the filters; `null` when the backend does not report it. */
  total: number | null;
  /** Offset of the next page; `null` on the last page. */
  nextOffset: number | null;
  /** False when a large history prevents sorting by name; missing means no reported fallback. */
  sortApplied?: boolean;
}

/**
 * One record as it travels (`AuditEntryDto`, snake_case). The audit is read without the case
 * converter, so the data keys inside `payload`, `old_value` and `new_value` stay as they are;
 * {@link toAuditEntry} maps the wire names explicitly instead.
 */
export interface AuditEntryWire {
  /** The backend mapper may leave these three null; `toAuditEntry` gives them a value. */
  event_id?: string | null;
  event_type?: string | null;
  occurred_at?: string | null;
  correlation_id?: string | null;
  actor_id?: string | null;
  actor_kind?: string | null;
  actor_name?: string | null;
  reason?: string | null;
  course_id?: string | null;
  role?: string | null;
  source?: string | null;
  payload?: Record<string, unknown> | null;
  entity_type?: string | null;
  entity_key?: string | null;
  summary_label?: string | null;
  old_value?: unknown;
  new_value?: unknown;
}

/** One page as it travels (`AuditPageDto`). */
export interface AuditPageWire {
  items?: AuditEntryWire[] | null;
  total?: number | null;
  next_offset?: number | null;
  sort_applied?: boolean | null;
}

/**
 * Filters typed by the ADMIN. Dates keep the `datetime-local` input format
 * (`yyyy-MM-ddTHH:mm`, local time); an empty string means "no filter".
 */
export interface AuditFilters {
  /** Exact parameter key (`PAR-13`); the search box sends {@link AuditFilters.q} instead. */
  resource: string;
  /** Free text the backend matches in part against the key, the name and the author. */
  q?: string;
  actorId: string;
  eventType: string;
  /** UI entity / topic grouping; optional for backward compatibility with dashboard widgets. */
  entity?: string;
  /** Exact entity types, as a comma-separated list; independent of the UI grouping. */
  entityType?: string;
  courseId?: string;
  from: string;
  to: string;
}

/** Filters with every field empty: the whole history. */
export const EMPTY_AUDIT_FILTERS: AuditFilters = {
  resource: '',
  actorId: '',
  eventType: '',
  entity: '',
  entityType: '',
  courseId: '',
  from: '',
  to: '',
};

/** Everything that defines one request: the applied filters and the page offset. */
export interface AuditQuery {
  filters: AuditFilters;
  offset: number;
  /** Rows per page; {@link AUDIT_PAGE_SIZE} when missing. */
  pageSize?: number;
  /** Order asked to the backend (`entity_name,asc`); newest first when missing. */
  sort?: string;
}

/** Columns of the parameter history the backend can order by, by the name of its wire field. */
export const AUDIT_SORT_FIELDS: Readonly<Record<string, string>> = {
  occurredAt: 'occurred_at',
  resourceKey: 'entity_key',
  resource: 'entity_name',
  actor: 'actor_name',
  action: 'event_type',
  kind: 'entity_type',
};

/**
 * File format of an audit export. JSON and CSV are saved in the browser from the records on
 * screen (up to {@link MAX_EXPORT_ROWS}); the PDF is generated by the Backoffice export job.
 */
export type AuditExportFormat = 'json' | 'csv' | 'pdf';

/** Records of one export, and whether the {@link MAX_EXPORT_ROWS} cap cut it short. */
export interface AuditExport {
  entries: AuditEntry[];
  truncated: boolean;
}
