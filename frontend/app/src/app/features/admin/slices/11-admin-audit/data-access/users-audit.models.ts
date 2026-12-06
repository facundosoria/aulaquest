import { PAGE_SIZE } from '../../../../../core/pagination';

/** Page size of the users and access history: the dense-table default. */
export const USERS_AUDIT_PAGE_SIZE: number = PAGE_SIZE.dense;

/** Table column keys mapped to the users-service whole-history sort fields. */
export const USERS_AUDIT_SORT_FIELDS: Readonly<Record<string, string>> = {
  changedAt: 'changed_at',
  actor: 'actor',
  action: 'action',
  kind: 'entity',
  subject: 'subject',
};

/** Server action codes mapped to the existing translated action keys. */
export const USER_AUDIT_ACTIONS = {
  CREATED: 'created',
  REMOVED: 'removed',
  RESTORED: 'restored',
  ROLE_CHANGED: 'roleChanged',
  STATUS_CHANGED: 'statusChanged',
  UNCHANGED: 'unchanged',
  UPDATED: 'updated',
} as const satisfies Readonly<Record<string, UserAuditAction>>;

/**
 * Kinds of record an organization ADMIN can filter by, in the order the filter offers them. Each
 * one is a table of users-service with its own history, and it belongs to the organization.
 */
export const ORGANIZATION_AUDIT_KINDS = [
  'USER',
  'WHITELIST_ENTRY',
  'WHITELIST_REQUEST',
  'STAFF_INVITATION',
  'GIT_PROVIDER_LINK',
] as const;

/**
 * Kinds of record that belong to the platform, not to an organization. The filter no longer offers
 * them, but an old or platform-written entry of one of them still renders with its label.
 */
export const PLATFORM_AUDIT_KINDS = [
  'SERVICE_CLIENT',
  'PLATFORM_SETTINGS',
  'LEGAL_SETTINGS',
] as const;

/** Every kind users-service audits (`AuditEntityType` of tpi-users). */
export const USER_AUDIT_KINDS = [...ORGANIZATION_AUDIT_KINDS, ...PLATFORM_AUDIT_KINDS] as const;

/**
 * One entry of `GET /api/users/admin/audit`: a state of an audited record, who wrote it and when.
 * Every entry but the newest of a record is the state it had right before one of its updates; the
 * newest (`current`) is the state it has now.
 *
 * `snapshot` keeps its keys as users-service stored them (`first_names`, `account_status`...): they
 * are data, read without the case converter. The trace id is left out on purpose: it answers none
 * of the ADMIN's questions.
 */
export interface UserAuditEntry {
  /** Stable id of the row on screen: kind, record and version (`current` for the newest state). */
  rowId: string;
  /** Server-computed action; older responses omit it. */
  action?: keyof typeof USER_AUDIT_ACTIONS;
  /** One of {@link USER_AUDIT_KINDS}, or a kind this screen does not know yet. */
  entityType: string;
  /** Id of the audited record: for `USER`, the affected account. */
  entityId: string | null;
  /** Position in the record's history; null for its current state. */
  version: number | null;
  /** ISO-8601 instant the state was written. */
  changedAt: string;
  /** Account that wrote the state, when it was a person. */
  actorUser: string | null;
  /** Service that wrote the state, when it was a service. */
  actorService: string | null;
  /** The audited columns users-service exposes for this kind (an allowlist: no secrets). */
  snapshot: Record<string, unknown>;
  /** Whether this is the record's current state. */
  current: boolean;
  /** Columns that differ from the previous state; null for the first state of a record. */
  changedFields: string[] | null;
}

/** One page of the history and the number of entries that match, across every page. */
export interface UserAuditPage {
  items: UserAuditEntry[];
  total: number;
}

/**
 * What the Backoffice prints as the PDF of the users and access history
 * (`POST /backoffice/audit/users/export`): the rows of the table, already worded, with the period
 * and the filters they were chosen with.
 */
export interface UsersAuditPdfRequest {
  /** Language of the texts around the table: es, en or pt. */
  language: string;
  /** Period of the rows, as the period select words it. */
  period: string;
  /** Filters of the rows, in words; empty without filters. */
  filters: string;
  /** The rows, in the order of the screen. */
  rows: {
    changedAt: string;
    actor: string;
    action: string;
    kind: string;
    subject: string;
    changes: string;
  }[];
}

/**
 * Everything that defines one request. Dates keep the `datetime-local` format (local time); an
 * empty string means "no bound". `page` is zero-based, as users-service pages.
 */
export interface UserAuditQuery {
  kinds: string[];
  from: string;
  to: string;
  page: number;
  /** Account id of the person who wrote the states; empty or missing for anyone. */
  actor?: string;
  /** Account id whose own changes are asked for (`entity_id`); empty or missing for any. */
  account?: string;
  /** Rows per page; {@link USERS_AUDIT_PAGE_SIZE} when missing. */
  pageSize?: number;
  /** Server field and direction; omitted for changed_at,desc. */
  sort?: string;
}

/** An active account found by the people search, to filter the history by it. */
export interface AuditPerson {
  id: string;
  name: string;
  email: string | null;
  legajo: string | null;
}

/** Most accounts one people search offers. */
export const PEOPLE_SEARCH_SIZE = 8;

/** Accounts a picker lists before anything is typed, so the ADMIN can choose without guessing a name. */
export const PEOPLE_PRELOAD_SIZE = 20;

/** Query parameters of `GET /api/users/admin/audit`, by their wire names. */
export interface UsersAuditParams {
  page: number;
  size: number;
  sort?: string;
  entity?: string;
  entity_id?: string;
  actor?: string;
  from?: string;
  to?: string;
}

/** What the action of an entry is, as the ADMIN reads it. */
export type UserAuditAction =
  'created' | 'removed' | 'restored' | 'roleChanged' | 'statusChanged' | 'updated' | 'unchanged';
