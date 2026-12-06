import { AuditEntry } from './admin-audit.models';

/** One line of the before/after comparison. */
export interface AuditDiffRow {
  /** Key of the value inside an object (as stored, e.g. `initialLives`); null for a plain value. */
  field: string | null;
  /** Value before the change, as text; null when the entity did not exist yet. */
  before: string | null;
  /** Value after the change, as text; null when the field was removed. */
  after: string | null;
  /** Whether this line changed. */
  changed: boolean;
}

/** Most characters of a value shown in the table summary; the drawer shows it whole. */
const SUMMARY_VALUE_LENGTH = 24;

/** Text of a stored empty string, so a cell or a summary never looks blank or ends in `→`. */
export const EMPTY_TEXT = '""';

/** Whether an entry carries a before/after comparison (BE #215); older entries do not. */
export function hasChange(entry: AuditEntry): boolean {
  return isPresent(entry.newValue) || isPresent(entry.oldValue);
}

/** Whether an entry records the creation of its entity: it has an after and no before. */
export function isCreation(entry: AuditEntry): boolean {
  return !isPresent(entry.oldValue) && isPresent(entry.newValue);
}

/** Whether an entry records the removal of its value: it has a before and no after. */
export function isRemoval(entry: AuditEntry): boolean {
  return isPresent(entry.oldValue) && !isPresent(entry.newValue);
}

/**
 * Lines of the before/after comparison of an entry.
 *
 * Two objects (e.g. PAR-12 `{initialLives, maxLives}`), or an object against nothing (a creation
 * or a removal), are compared key by key: the keys of the new value first, in their order, then
 * the keys only the old one had. Anything else (numbers, texts, lists, or an object against a
 * plain value) is one line with the whole value, and so are two objects without a single key
 * between them, so the comparison is never left empty.
 *
 * Values are compared with their type: `3` and `"3"` differ, and are then shown as JSON so the
 * ADMIN sees why. A creation (no before) marks no line as changed: there was no earlier value to
 * change, so every field of a new definition is a value it starts with, not a change.
 */
export function diffRows(oldValue: unknown, newValue: unknown): AuditDiffRow[] {
  const before = isPresent(oldValue) ? oldValue : null;
  const after = isPresent(newValue) ? newValue : null;
  const previousObject = isPlainObject(before) ? before : null;
  const nextObject = isPlainObject(after) ? after : null;
  const comparesByKey =
    (before === null || previousObject !== null) &&
    (after === null || nextObject !== null) &&
    (previousObject !== null || nextObject !== null);
  if (!comparesByKey) {
    return [wholeValueRow(before, after)];
  }
  const fields = new Set([...Object.keys(nextObject ?? {}), ...Object.keys(previousObject ?? {})]);
  if (fields.size === 0) {
    return [wholeValueRow(before, after)];
  }
  return [...fields].map(field => {
    const hadField = previousObject !== null && Object.hasOwn(previousObject, field);
    const hasField = nextObject !== null && Object.hasOwn(nextObject, field);
    const previous = hadField ? previousObject[field] : undefined;
    const next = hasField ? nextObject[field] : undefined;
    const [previousText, nextText] = textPair(previous, next);
    return {
      field,
      before: previousObject === null ? null : previousText,
      after: nextText,
      changed: previousObject !== null && (hadField !== hasField || !sameValue(previous, next)),
    };
  });
}

/** One line with the whole values, for anything that is not compared key by key. */
function wholeValueRow(before: unknown, after: unknown): AuditDiffRow {
  const [previous, next] = textPair(before, after);
  return {
    field: null,
    before: previous,
    after: next,
    changed: before !== null && !sameValue(before, after),
  };
}

/**
 * Short form of a change for the table row: `3 → 5` for a plain value, the new value alone for
 * a creation (`before` null), the old value alone for a removal (`after` null), and null for an
 * object change (the row then offers the full comparison only).
 */
export function changeSummary(
  entry: AuditEntry,
): { before: string | null; after: string | null } | null {
  if (!hasChange(entry) || isPlainObject(entry.newValue) || isPlainObject(entry.oldValue)) {
    return null;
  }
  const [before, after] = textPair(entry.oldValue, entry.newValue);
  return {
    before: before === null ? null : clip(before),
    after: after === null ? null : clip(after),
  };
}

/** How many lines of an object change differ, for the summary "Campos que cambiaron: N". */
export function changedFieldCount(entry: AuditEntry): number {
  return diffRows(entry.oldValue, entry.newValue).filter(row => row.changed).length;
}

/** How many fields a created object starts with, for the summary "Campos del nuevo registro: N". */
export function createdFieldCount(entry: AuditEntry): number {
  return fieldCount(entry.newValue);
}

/** How many fields a removed object had, for the summary "Campos quitados: N". */
export function removedFieldCount(entry: AuditEntry): number {
  return fieldCount(entry.oldValue);
}

/**
 * A stored value as the ADMIN reads it: texts as they are (an empty one as `""`), numbers and
 * booleans as written, and lists or objects as compact JSON (their keys untouched).
 */
export function valueText(value: unknown): string {
  if (typeof value === 'string') return value === '' ? EMPTY_TEXT : value;
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  return JSON.stringify(value) ?? String(value);
}

/**
 * i18n key of the status a diff line shows. A line that did not change is never added or removed;
 * a field the previous state lacked is added before it can read as removed.
 */
export function changeStatusKey(changed: boolean, added: boolean, removed: boolean): string {
  const prefix = 'admin.backoffice.audit.detail.';
  if (!changed) return prefix + 'unchanged';
  if (added) return prefix + 'added';
  return prefix + (removed ? 'removed' : 'changed');
}

/** Whether a value is a JSON object (not null, not a list). */
export function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Texts of a before and an after; null for a missing one. Two values of different types that
 * read the same (`3` and `"3"`, `[1]` and `"[1]"`) are shown as JSON, so the quotes tell them apart.
 */
function textPair(before: unknown, after: unknown): [string | null, string | null] {
  const previous = isPresent(before) ? valueText(before) : null;
  const next = isPresent(after) ? valueText(after) : null;
  if (previous !== null && previous === next && !sameValue(before, after)) {
    return [JSON.stringify(before), JSON.stringify(after)];
  }
  return [previous, next];
}

/** Whether two stored values are equal, type included; a missing value equals a stored null. */
function sameValue(a: unknown, b: unknown): boolean {
  return JSON.stringify(a ?? null) === JSON.stringify(b ?? null);
}

function fieldCount(value: unknown): number {
  return isPlainObject(value) ? Object.keys(value).length : 0;
}

/** Cuts a long value by characters, not UTF-16 units, so an emoji is never split in half. */
function clip(text: string): string {
  const characters = Array.from(text);
  return characters.length > SUMMARY_VALUE_LENGTH
    ? `${characters.slice(0, SUMMARY_VALUE_LENGTH - 1).join('')}…`
    : text;
}

function isPresent(value: unknown): boolean {
  return value !== null && value !== undefined;
}
