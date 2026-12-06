/** Kind of a diff entry. */
export type DiffEntryType = 'added' | 'removed' | 'changed';

/** A flat record: an object (or interface) whose own enumerable keys are compared. */
export type DiffRecord = object;

/** One difference between two flat records. */
export interface RecordDiffEntry {
  /** Property name. */
  readonly key: string;
  readonly type: DiffEntryType;
  /** Previous value. Absent for `added` entries. */
  readonly before?: unknown;
  /** Current value. Absent for `removed` entries. */
  readonly after?: unknown;
}

/** Options of {@link diffRecords}. */
export interface DiffRecordsOptions {
  /** Keys that are never compared nor reported. */
  readonly ignoreKeys?: readonly string[];
}

/** One difference between two row sets. */
export interface RowDiffEntry<T extends DiffRecord = DiffRecord> {
  /** Identity of the row (the value of the key column, or its index when no key is given). */
  readonly key: string;
  readonly type: DiffEntryType;
  /** Previous row. Absent for `added` entries. */
  readonly before?: T;
  /** Current row. Absent for `removed` entries. */
  readonly after?: T;
  /** Cell level differences. Present for `changed` entries only. */
  readonly changes?: readonly RecordDiffEntry[];
}

/** Options of {@link diffRows}. */
export interface DiffRowsOptions<T extends DiffRecord = DiffRecord> {
  /**
   * Row identity: a column name or a function. Without it rows are matched by position, so an
   * inserted row shifts every row after it.
   */
  readonly key?: string | ((row: T, index: number) => string);
  /** Columns that are never compared nor reported. */
  readonly ignoreColumns?: readonly string[];
}

/** Totals of a list of diff entries. */
export interface DiffCounts {
  readonly added: number;
  readonly removed: number;
  readonly changed: number;
}

/** Structural equality: key order is ignored; `Date`, `Map` and `Set` compare by content. */
function sameValue(a: unknown, b: unknown): boolean {
  if (Object.is(a, b)) return true;
  if (typeof a !== 'object' || typeof b !== 'object' || a === null || b === null) return false;
  if (a instanceof Date || b instanceof Date) {
    return a instanceof Date && b instanceof Date && a.getTime() === b.getTime();
  }
  if (a instanceof Map || b instanceof Map) {
    return (
      a instanceof Map &&
      b instanceof Map &&
      a.size === b.size &&
      [...a].every(([key, value]) => b.has(key) && sameValue(value, b.get(key)))
    );
  }
  if (a instanceof Set || b instanceof Set) {
    return a instanceof Set && b instanceof Set && a.size === b.size && [...a].every(v => b.has(v));
  }
  if (Array.isArray(a) || Array.isArray(b)) {
    return (
      Array.isArray(a) &&
      Array.isArray(b) &&
      a.length === b.length &&
      a.every((value, i) => sameValue(value, b[i]))
    );
  }
  const left = a as Record<string, unknown>;
  const right = b as Record<string, unknown>;
  const keys = Object.keys(left);
  return (
    keys.length === Object.keys(right).length &&
    keys.every(key => Object.hasOwn(right, key) && sameValue(left[key], right[key]))
  );
}

/**
 * Compares two flat records.
 *
 * Returns the `removed` and `changed` keys in the order of `before`, followed by the `added` keys
 * in the order of `after`. A key that exists with an `undefined` value counts as present. Values
 * are compared structurally (key order, `Date`, `Map` and `Set` aware). `null` and `undefined`
 * records are treated as empty. Identical records yield `[]`.
 */
export function diffRecords(
  before: DiffRecord | null | undefined,
  after: DiffRecord | null | undefined,
  options: DiffRecordsOptions = {},
): RecordDiffEntry[] {
  const left = (before ?? {}) as Record<string, unknown>;
  const right = (after ?? {}) as Record<string, unknown>;
  const ignored = new Set(options.ignoreKeys);
  const entries: RecordDiffEntry[] = [];

  for (const key of Object.keys(left)) {
    if (ignored.has(key)) continue;
    if (!Object.hasOwn(right, key)) {
      entries.push({ key, type: 'removed', before: left[key] });
    } else if (!sameValue(left[key], right[key])) {
      entries.push({ key, type: 'changed', before: left[key], after: right[key] });
    }
  }
  for (const key of Object.keys(right)) {
    if (ignored.has(key) || Object.hasOwn(left, key)) continue;
    entries.push({ key, type: 'added', after: right[key] });
  }
  return entries;
}

/**
 * Compares two row sets (for example two SQL results or two grading snapshots).
 *
 * Rows are matched by `options.key` (a column or a function) or by position. When a key repeats,
 * the nth occurrence in `before` is matched with the nth occurrence in `after`. The result lists
 * `removed` and `changed` rows in the order of `before`, then `added` rows in the order of
 * `after`. Unchanged rows are omitted. `null` and `undefined` sets are treated as empty.
 */
export function diffRows<T extends DiffRecord = DiffRecord>(
  before: readonly T[] | null | undefined,
  after: readonly T[] | null | undefined,
  options: DiffRowsOptions<T> = {},
): RowDiffEntry<T>[] {
  const left = before ?? [];
  const right = after ?? [];
  const { key, ignoreColumns } = options;
  const identify = (row: T, index: number): string => {
    if (typeof key === 'function') return String(key(row, index));
    if (typeof key === 'string') return String((row as Record<string, unknown> | null)?.[key]);
    return String(index);
  };

  const pending = new Map<string, { row: T; used: boolean }[]>();
  right.forEach((row, index) => {
    const id = identify(row, index);
    const bucket = pending.get(id);
    if (bucket) bucket.push({ row, used: false });
    else pending.set(id, [{ row, used: false }]);
  });

  const entries: RowDiffEntry<T>[] = [];
  left.forEach((row, index) => {
    const id = identify(row, index);
    const match = pending.get(id)?.find(candidate => !candidate.used);
    if (!match) {
      entries.push({ key: id, type: 'removed', before: row });
      return;
    }
    match.used = true;
    const changes = diffRecords(row, match.row, { ignoreKeys: ignoreColumns });
    if (changes.length > 0) {
      entries.push({ key: id, type: 'changed', before: row, after: match.row, changes });
    }
  });
  right.forEach((row, index) => {
    const id = identify(row, index);
    const bucket = pending.get(id);
    const candidate = bucket?.find(item => item.row === row && !item.used);
    if (candidate) {
      candidate.used = true;
      entries.push({ key: id, type: 'added', after: row });
    }
  });
  return entries;
}

/** Counts diff entries by type. */
export function countDiff(entries: readonly { readonly type: DiffEntryType }[]): DiffCounts {
  const counts = { added: 0, removed: 0, changed: 0 };
  for (const entry of entries) counts[entry.type]++;
  return counts;
}

/** One line of a text diff. */
export interface LineDiffEntry {
  readonly type: 'added' | 'removed' | 'unchanged';
  /** Line content without its line break. */
  readonly text: string;
  /** 1-based line number in the previous text. Absent for `added` lines. */
  readonly beforeLine?: number;
  /** 1-based line number in the current text. Absent for `removed` lines. */
  readonly afterLine?: number;
}

/** Above this many LCS cells the middle of the text is reported as one removal plus one addition. */
const MAX_LCS_CELLS = 4_000_000;

/**
 * Compares two texts line by line (longest common subsequence) and returns every line, in order,
 * tagged `unchanged`, `removed` or `added`. `\r\n` and `\n` both split lines, one trailing line break is ignored (`"a"` equals `"a\n"`); `null`, `undefined`
 * and `''` are an empty text (no lines). Identical texts yield only `unchanged` lines. Very large
 * differing regions fall back to a plain replace instead of an exact minimal diff.
 */
export function diffLines(
  before: string | null | undefined,
  after: string | null | undefined,
): LineDiffEntry[] {
  const left = splitLines(before);
  const right = splitLines(after);
  let start = 0;
  while (start < left.length && start < right.length && left[start] === right[start]) start++;
  let endLeft = left.length;
  let endRight = right.length;
  while (endLeft > start && endRight > start && left[endLeft - 1] === right[endRight - 1]) {
    endLeft--;
    endRight--;
  }

  const entries: LineDiffEntry[] = [];
  for (let i = 0; i < start; i++) {
    entries.push({ type: 'unchanged', text: left[i], beforeLine: i + 1, afterLine: i + 1 });
  }
  const midLeft = left.slice(start, endLeft);
  const midRight = right.slice(start, endRight);
  const n = midLeft.length;
  const m = midRight.length;
  const removed = (i: number): LineDiffEntry => ({
    type: 'removed',
    text: midLeft[i],
    beforeLine: start + i + 1,
  });
  const added = (j: number): LineDiffEntry => ({
    type: 'added',
    text: midRight[j],
    afterLine: start + j + 1,
  });

  if ((n + 1) * (m + 1) > MAX_LCS_CELLS) {
    for (let i = 0; i < n; i++) entries.push(removed(i));
    for (let j = 0; j < m; j++) entries.push(added(j));
  } else {
    // lcs[i][j]: length of the longest common subsequence of midLeft[i..] and midRight[j..].
    const width = m + 1;
    const lcs = new Uint32Array((n + 1) * width);
    for (let i = n - 1; i >= 0; i--) {
      for (let j = m - 1; j >= 0; j--) {
        lcs[i * width + j] =
          midLeft[i] === midRight[j]
            ? lcs[(i + 1) * width + j + 1] + 1
            : Math.max(lcs[(i + 1) * width + j], lcs[i * width + j + 1]);
      }
    }
    let i = 0;
    let j = 0;
    while (i < n && j < m) {
      if (midLeft[i] === midRight[j]) {
        entries.push({
          type: 'unchanged',
          text: midLeft[i],
          beforeLine: start + i + 1,
          afterLine: start + j + 1,
        });
        i++;
        j++;
      } else if (lcs[(i + 1) * width + j] >= lcs[i * width + j + 1]) {
        entries.push(removed(i++));
      } else {
        entries.push(added(j++));
      }
    }
    while (i < n) entries.push(removed(i++));
    while (j < m) entries.push(added(j++));
  }

  for (let k = endLeft; k < left.length; k++) {
    entries.push({
      type: 'unchanged',
      text: left[k],
      beforeLine: k + 1,
      afterLine: endRight + (k - endLeft) + 1,
    });
  }
  return entries;
}

function splitLines(text: string | null | undefined): string[] {
  // One trailing line break terminates the last line; it does not start a new empty one.
  return text ? text.replace(/\r?\n$/, '').split(/\r?\n/) : [];
}
