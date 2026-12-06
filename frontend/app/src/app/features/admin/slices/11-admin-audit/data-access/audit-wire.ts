import { AuditEntry, AuditEntryWire, AuditPage, AuditPageWire } from './admin-audit.models';
import { isPlainObject } from './audit-diff.view';

/** Prefix of the row id given to an entry the backend sent without `event_id`. */
export const UNIDENTIFIED_ENTRY_PREFIX = 'unidentified-';

/**
 * Reads one page of `GET /backoffice/audit` as it travels (S3-17).
 *
 * The audit requests skip the case converter (`skipCaseConversion()`): it would also rename the
 * keys inside `payload`, `old_value` and `new_value`, which are data the ADMIN must read as they
 * were stored. Only the wire names are mapped here, one by one. A body that is not an object, or a
 * backend that predates S3-13 and does not send the entity fields, reads as empty or null.
 *
 * @param body response body
 */
export function toAuditPage(body: unknown): AuditPage {
  const page = isPlainObject(body) ? (body as AuditPageWire) : {};
  return {
    items: Array.isArray(page.items)
      ? page.items
          .filter((item): item is AuditEntryWire => isPlainObject(item))
          .map((item, position) => toAuditEntry(item, position))
      : null,
    total: typeof page.total === 'number' ? page.total : null,
    nextOffset: typeof page.next_offset === 'number' ? page.next_offset : null,
    sortApplied: page.sort_applied !== false,
  };
}

/**
 * Maps one wire entry to the front model, keeping the data keys untouched.
 *
 * The backend mapper may leave `event_id`, `event_type` or `occurred_at` null. Such an entry is
 * still shown, never dropped from an audit trail: it gets a row id from its position on the page,
 * and an empty type and moment, which the screen shows as "—".
 *
 * @param wire entry as it travels
 * @param position index of the entry on its page, for the row id of an entry without `event_id`
 */
export function toAuditEntry(wire: AuditEntryWire, position = 0): AuditEntry {
  return {
    eventId: textOf(wire.event_id) || `${UNIDENTIFIED_ENTRY_PREFIX}${position}`,
    eventType: textOf(wire.event_type),
    occurredAt: textOf(wire.occurred_at),
    correlationId: wire.correlation_id ?? null,
    actorId: wire.actor_id ?? null,
    actorKind: wire.actor_kind ?? null,
    actorName: wire.actor_name ?? null,
    reason: wire.reason ?? null,
    courseId: wire.course_id ?? null,
    role: wire.role ?? null,
    source: wire.source ?? null,
    payload: isPlainObject(wire.payload) ? wire.payload : null,
    entityType: wire.entity_type ?? null,
    entityKey: wire.entity_key ?? null,
    summaryLabel: wire.summary_label ?? null,
    oldValue: wire.old_value ?? null,
    newValue: wire.new_value ?? null,
  };
}

/** A wire text as it came, or empty when it is missing or not a text. */
function textOf(value: unknown): string {
  return typeof value === 'string' ? value : '';
}
