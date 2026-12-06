import {
  USER_AUDIT_ACTIONS,
  UserAuditAction,
  UserAuditEntry,
  UserAuditPage,
} from './users-audit.models';
import { isPlainObject } from './audit-diff.view';
import { isUuid } from './audit-entry.view';

/** Snapshot column of the logical-deletion instant. */
const DELETED_AT = 'deleted_at';

/**
 * Columns the screen shows of each kind, in their order. users-service already leaves secrets out
 * (`AuditSnapshots`); this also leaves out the ones that only make sense to the system
 * (`external_user_id`, `generation`, `whitelist_entry_id`).
 */
const VISIBLE_FIELDS: Readonly<Record<string, readonly string[]>> = {
  USER: [
    'first_names',
    'last_names',
    'legajo',
    'email',
    'secondary_email',
    'secondary_email_verified',
    'google_email',
    'role',
    'account_status',
    'email_verified',
    'must_change_password',
    'password_changed_at',
    'github_username',
    DELETED_AT,
  ],
  WHITELIST_ENTRY: ['email', 'role', 'added_by', DELETED_AT],
  WHITELIST_REQUEST: [
    'requested_email',
    'requested_by',
    'reason',
    'status',
    'resolved_by',
    'rejection_reason',
    'resolved_at',
  ],
  STAFF_INVITATION: [
    'email',
    'role',
    'inviter_id',
    'state',
    'expires_at',
    'accepted_at',
    'revoked_at',
  ],
  SERVICE_CLIENT: ['client_id', 'description', DELETED_AT],
  GIT_PROVIDER_LINK: ['user_id', 'provider', 'username', DELETED_AT],
  PLATFORM_SETTINGS: ['git_link_required'],
  LEGAL_SETTINGS: ['min_days_between_versions', 'fallback_locale'],
};

/**
 * Columns that only make sense to the system, whatever the kind: the organization the record
 * belongs to (the ADMIN is already inside it), the id the identity provider knows an account by,
 * the generation counter and the whitelist link. The allowlist above already leaves them out for
 * the known kinds; this keeps them out of a kind the screen does not know yet, which falls back to
 * every column of its snapshot.
 */
const HIDDEN_FIELDS: ReadonlySet<string> = new Set([
  'organization_id',
  'external_user_id',
  'generation',
  'whitelist_entry_id',
]);

/** The column that holds the state of a kind whose life is a sequence of states. */
const STATUS_FIELDS: Readonly<Record<string, string>> = {
  USER: 'account_status',
  STAFF_INVITATION: 'state',
  WHITELIST_REQUEST: 'status',
};

/**
 * Reads one page of `GET /api/users/admin/audit` as it travels. The request skips the case
 * converter, so the snapshot keys stay as stored; the structural names are mapped one by one.
 * A body that is not a page reads as an empty one.
 *
 * @param body response body
 */
export function toUserAuditPage(body: unknown): UserAuditPage {
  const page = isPlainObject(body) ? body : {};
  const items = Array.isArray(page['items']) ? page['items'].filter(isPlainObject) : [];
  return {
    items: items.map(toUserAuditEntry),
    total: typeof page['total'] === 'number' ? page['total'] : 0,
  };
}

function toUserAuditEntry(wire: Record<string, unknown>): UserAuditEntry {
  const entityType = textOf(wire['entity_type']);
  const entityId = textOf(wire['entity_id']) || null;
  const version = typeof wire['version'] === 'number' ? wire['version'] : null;
  const changedFields = wire['changed_fields'];
  const action = wire['action'];
  return {
    rowId: `${entityType}:${entityId ?? ''}:${version ?? 'current'}`,
    entityType,
    entityId,
    ...(isActionCode(action) ? { action } : {}),
    version,
    changedAt: textOf(wire['changed_at']),
    actorUser: textOf(wire['actor_user']) || null,
    actorService: textOf(wire['actor_service']) || null,
    snapshot: isPlainObject(wire['snapshot']) ? wire['snapshot'] : {},
    current: wire['current'] === true,
    changedFields: Array.isArray(changedFields)
      ? changedFields.filter((field): field is string => typeof field === 'string')
      : null,
  };
}

/**
 * What an entry did. The first state of a record is its creation; setting or clearing the deletion
 * instant is a removal or a restore; a role or a state change is named as such; a write that changed
 * no audited column says so instead of looking like a change. The server action is authoritative;
 * this derivation is only for older responses without it.
 *
 * @param entry audit entry
 */
export function userAuditAction(entry: UserAuditEntry): UserAuditAction {
  if (entry.action !== undefined) {
    return USER_AUDIT_ACTIONS[entry.action];
  }
  const changed = entry.changedFields;
  if (changed === null) {
    return 'created';
  }
  if (changed.includes(DELETED_AT)) {
    return isPresent(entry.snapshot[DELETED_AT]) ? 'removed' : 'restored';
  }
  if (entry.entityType === 'USER' && changed.includes('role')) {
    return 'roleChanged';
  }
  const statusField = STATUS_FIELDS[entry.entityType];
  if (statusField !== undefined && changed.includes(statusField)) {
    return 'statusChanged';
  }
  return changed.length === 0 ? 'unchanged' : 'updated';
}

/**
 * The state a stateful record (an account, an invitation, an access request) was left in, as
 * stored: the concrete result of a creation or a status change, e.g. `REVOKED`. Null for any other
 * action or kind, or when the state is not recorded.
 *
 * @param entry audit entry
 */
export function userAuditOutcome(entry: UserAuditEntry): { field: string; code: string } | null {
  const action = userAuditAction(entry);
  const field = STATUS_FIELDS[entry.entityType];
  const code = field === undefined ? undefined : entry.snapshot[field];
  if (
    (action !== 'created' && action !== 'statusChanged') ||
    typeof code !== 'string' ||
    code === ''
  ) {
    return null;
  }
  return { field, code };
}

/**
 * The record an entry is about, by its readable field as it was in that state: an account by its
 * person's names (else its email), an invitation or a whitelist entry by its email, a request by
 * the email it asks for, a service client by its id, a Git link by its user name. Empty for the
 * single settings rows, which the screen names by their area.
 *
 * @param entry audit entry
 */
export function userAuditSubject(entry: UserAuditEntry): string {
  const field = (name: string): string => textOf(entry.snapshot[name]).trim();
  switch (entry.entityType) {
    case 'USER':
      return `${field('first_names')} ${field('last_names')}`.trim() || field('email');
    case 'WHITELIST_ENTRY':
    case 'STAFF_INVITATION':
      return field('email');
    case 'WHITELIST_REQUEST':
      return field('requested_email');
    case 'SERVICE_CLIENT':
      return field('client_id');
    case 'GIT_PROVIDER_LINK':
      return field('provider') ? `${field('username')} (${field('provider')})` : field('username');
    default:
      return '';
  }
}

/**
 * The before/after of an entry, limited to the columns the screen shows. A creation lists the
 * values the record started with. An update compares only its changed columns, and only against
 * the previous state: without it there is no comparison, because an "after" alone would read as a
 * creation. Null when nothing visible changed.
 *
 * @param entry audit entry
 * @param previous the record's state right before the entry, or null when it is not known
 */
export function userAuditChange(
  entry: UserAuditEntry,
  previous: UserAuditEntry | null,
): { oldValue: Record<string, unknown> | null; newValue: Record<string, unknown> } | null {
  const visible = (VISIBLE_FIELDS[entry.entityType] ?? Object.keys(entry.snapshot)).filter(
    field => !HIDDEN_FIELDS.has(field),
  );
  if (entry.changedFields === null) {
    const created = pick(
      entry.snapshot,
      visible.filter(field => isPresent(entry.snapshot[field])),
    );
    return Object.keys(created).length > 0 ? { oldValue: null, newValue: created } : null;
  }
  const fields = visible.filter(field => entry.changedFields?.includes(field));
  if (fields.length === 0 || previous === null) {
    return null;
  }
  return { oldValue: pick(previous.snapshot, fields), newValue: pick(entry.snapshot, fields) };
}

/**
 * Account ids the entries name, to read them by name: the actors and the people inside a snapshot
 * (who added, requested, resolved, invited or linked). System columns hold ids of other things
 * (the organization is a UUID too), so they are never asked for as accounts.
 *
 * @param entries audit entries
 */
export function userAuditPersonIds(entries: UserAuditEntry[]): string[] {
  const ids = new Set<string>();
  for (const entry of entries) {
    const snapshotValues = Object.entries(entry.snapshot)
      .filter(([field]) => !HIDDEN_FIELDS.has(field))
      .map(([, value]) => value);
    for (const value of [entry.actorUser, ...snapshotValues]) {
      if (typeof value === 'string' && isUuid(value)) {
        ids.add(value.trim());
      }
    }
  }
  return [...ids];
}

function pick(
  snapshot: Record<string, unknown>,
  fields: readonly string[],
): Record<string, unknown> {
  return Object.fromEntries(fields.map(field => [field, snapshot[field] ?? null]));
}

function isActionCode(value: unknown): value is keyof typeof USER_AUDIT_ACTIONS {
  return typeof value === 'string' && Object.hasOwn(USER_AUDIT_ACTIONS, value);
}

function textOf(value: unknown): string {
  return typeof value === 'string' ? value : '';
}

function isPresent(value: unknown): boolean {
  return value !== null && value !== undefined && value !== '';
}
