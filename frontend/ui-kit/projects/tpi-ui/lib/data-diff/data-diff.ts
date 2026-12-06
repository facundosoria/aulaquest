import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
} from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { diffLines, diffRows, LineDiffEntry } from '../diff/diff';

/** Status of a field comparison. */
export type DiffStatus = 'added' | 'modified' | 'deleted' | 'unchanged';

/** Represents one compared row/field in the diff. */
export interface GenericDiffRow {
  readonly field: string;
  readonly fieldLabel?: string;
  readonly beforeValue: unknown;
  readonly afterValue: unknown;
  readonly changed: boolean;
  readonly status: DiffStatus;
}

/** Check if value is present (not null and not undefined). */
function isPresent(value: unknown): boolean {
  return value !== null && value !== undefined;
}

/** Check if value is a plain object (not null, not array). */
function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** Deep or value equality check. */
function sameValue(a: unknown, b: unknown): boolean {
  return deepEqual(a ?? null, b ?? null);
}

/**
 * Structural equality that ignores key order, compares `Date` by time and `Map`/`Set` by
 * content, and never throws (unlike `JSON.stringify` on a `BigInt`).
 */
function deepEqual(a: unknown, b: unknown): boolean {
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
      [...a].every(([key, value]) => b.has(key) && deepEqual(value, b.get(key)))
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
      a.every((value, i) => deepEqual(value, b[i]))
    );
  }
  const left = a as Record<string, unknown>;
  const right = b as Record<string, unknown>;
  const keys = Object.keys(left);
  return (
    keys.length === Object.keys(right).length &&
    keys.every(key => key in right && deepEqual(left[key], right[key]))
  );
}

/** Format a single value for display. */
export function formatDiffValue(value: unknown, fallbackIfMissing = '—'): string {
  if (value === undefined) return fallbackIfMissing;
  if (value === null) return 'null';
  if (typeof value === 'string') return value === '' ? '""' : value;
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  try {
    return value instanceof Date ? value.toISOString() : JSON.stringify(value);
  } catch {
    return String(value);
  }
}

/** Texts of {@link GenericDataDiff}: headings, status badges and placeholders. */
export interface GenericDataDiffLabels {
  /** Note shown when the diff is a creation. */
  readonly newRecord: string;
  /** Note shown when the diff is a deletion. */
  readonly deletedRecord: string;
  /** Heading of the previous-state column. */
  readonly before: string;
  /** Heading of the current-state column. */
  readonly after: string;
  /** Heading of the current-state column for a creation. */
  readonly initialValue: string;
  /** Heading of the field column. */
  readonly field: string;
  /** Heading of the status column. */
  readonly status: string;
  /** Badge of an added field. */
  readonly added: string;
  /** Badge of a modified field. */
  readonly modified: string;
  /** Badge of a deleted field. */
  readonly deleted: string;
  /** Badge of an unchanged field. */
  readonly unchanged: string;
  /** Placeholder for the previous value of an added field. */
  readonly noPreviousValue: string;
  /** Placeholder for the current value of a deleted field. */
  readonly deletedValue: string;
  /** Field label of a scalar comparison. */
  readonly value: string;
  /** Separator of unchanged lines hidden by `onlyDifferences`; `{count}` is the line count. */
  readonly hiddenLines: string;
}

/** Spanish defaults used when `labels` does not override a text. */
const DEFAULT_DIFF_LABELS: GenericDataDiffLabels = {
  newRecord: 'Nuevo registro (valores iniciales)',
  deletedRecord: 'Registro eliminado',
  before: 'Antes',
  after: 'Después',
  initialValue: 'Valor inicial',
  field: 'Campo',
  status: 'Estado',
  added: 'Agregado',
  modified: 'Modificado',
  deleted: 'Eliminado',
  unchanged: 'Sin cambios',
  noPreviousValue: 'Sin valor previo',
  deletedValue: 'Eliminado',
  value: 'Valor',
  hiddenLines: 'Se omiten {count} línea(s) sin cambios',
};
/** One row of the side-by-side text diff: a removed and/or an added line facing each other. */
export interface GenericTextDiffPair {
  readonly before?: LineDiffEntry;
  readonly after?: LineDiffEntry;
}

/** What `GenericDataDiff` compares: records/scalars (`data`), two texts (`text`) or two row sets. */
export type GenericDataDiffKind = 'data' | 'text' | 'rows';

/** Reads a text out of the `before`/`after` inputs; non-strings are formatted. */
function asText(value: unknown): string {
  if (value === null || value === undefined) return '';
  return typeof value === 'string' ? value : formatDiffValue(value);
}

/**
 * GenericDataDiff
 *
 * Unified diff viewer. By default it compares two objects or scalars (before & after), displaying
 * field-by-field differences with accessible table markup, explicit text badges (WCAG 1.4.1), and
 * creation/deletion states. `kind="text"` compares two texts line by line and `kind="rows"` two
 * row sets (see `diffRows`); both render inline (one column) or side by side (`mode="split"`).
 */
@Component({
  selector: 'generic-data-diff',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge],
  templateUrl: './data-diff.html',
  styleUrl: './data-diff.css',
})
export class GenericDataDiff {
  /** Previous state object or scalar. Null/undefined denotes newly created entity. */
  readonly before = input<unknown>(null);

  /** Current/updated state object or scalar. Null/undefined denotes deleted entity. */
  readonly after = input.required<unknown>();

  /** Optional map translating object keys to human-readable field labels. */
  readonly fieldLabels = input<Record<string, string>>({});

  /** Accessible caption for the comparison table. */
  readonly caption = input.required<string>();

  /** Overrides for headings, badges and placeholders. Defaults are Spanish. */
  readonly labels = input<Partial<GenericDataDiffLabels>>({});

  /** Labels with the defaults filled in. */
  protected readonly text = computed<GenericDataDiffLabels>(() => ({
    ...DEFAULT_DIFF_LABELS,
    ...this.labels(),
  }));

  /**
   * What is compared. `data` (default): objects or scalars. `text`: `before` and `after` are texts
   * compared line by line. `rows`: they are arrays of records matched by `rowKey`.
   */
  readonly kind = input<GenericDataDiffKind>('data');

  /** `kind="rows"` only: column (or index when omitted) that identifies a row across both sets. */
  readonly rowKey = input<string | undefined>(undefined);

  /** `kind="text"` with `onlyDifferences`: unchanged lines kept around each change. */
  readonly context = input(3);

  /** Presentation mode: 'table' | 'split' | 'inline'. Default 'table'. */
  readonly mode = input<'table' | 'split' | 'inline'>('table');

  /** When true, hides unchanged rows. Default false. */
  readonly onlyDifferences = input(false, { transform: booleanAttribute });

  /** Whether this diff represents a creation (no previous state). */
  readonly isCreation = computed<boolean>(() =>
    // A row set that is still loading (both sides absent) is not a creation.
    this.kind() === 'rows'
      ? !isPresent(this.before()) && isPresent(this.after())
      : !isPresent(this.before()),
  );

  /** Whether this diff represents a complete deletion (no new state). */
  readonly isDeletion = computed<boolean>(
    () => isPresent(this.before()) && !isPresent(this.after()),
  );

  /** All computed diff rows. */
  readonly allRows = computed<GenericDiffRow[]>(() => {
    if (this.kind() === 'rows') return this.rowSetRows();
    const prev = this.before();
    const next = this.after();
    const labels = this.fieldLabels();

    const isPrevObj = isPlainObject(prev);
    const isNextObj = isPlainObject(next);

    // If both are objects or one is an object and the other is null/undefined
    if (
      (isPrevObj || prev === null || prev === undefined) &&
      (isNextObj || next === null || next === undefined) &&
      (isPrevObj || isNextObj)
    ) {
      const prevObj = (isPrevObj ? prev : {}) as Record<string, unknown>;
      const nextObj = (isNextObj ? next : {}) as Record<string, unknown>;

      const allKeys = new Set([...Object.keys(nextObj), ...Object.keys(prevObj)]);
      if (allKeys.size === 0) {
        return [this.scalarRow(prev, next, labels)];
      }

      return Array.from(allKeys).map(key => {
        const hasPrev = isPrevObj && Object.hasOwn(prevObj, key);
        const hasNext = isNextObj && Object.hasOwn(nextObj, key);
        const beforeVal = hasPrev ? prevObj[key] : undefined;
        const afterVal = hasNext ? nextObj[key] : undefined;

        let status: DiffStatus;
        if (!hasPrev && hasNext) {
          status = 'added';
        } else if (hasPrev && !hasNext) {
          status = 'deleted';
        } else if (!sameValue(beforeVal, afterVal)) {
          status = 'modified';
        } else {
          status = 'unchanged';
        }

        const isCreationEntity = !isPresent(prev);
        const changed = !isCreationEntity && status !== 'unchanged';

        return {
          field: key,
          fieldLabel: labels[key] ?? key,
          beforeValue: beforeVal,
          afterValue: afterVal,
          changed,
          status: isCreationEntity ? 'added' : status,
        };
      });
    }

    // Scalar or primitive comparison
    return [this.scalarRow(prev, next, labels)];
  });

  /** Rows filtered according to onlyDifferences setting. */
  readonly visibleRows = computed<GenericDiffRow[]>(() => {
    const rows = this.allRows();
    if (!this.onlyDifferences()) return rows;
    return rows.filter(r => r.changed || r.status !== 'unchanged');
  });

  /** Lines kept by `onlyDifferences` plus how many unchanged lines were hidden before each. */
  private readonly textSlice = computed(() => {
    const lines = diffLines(asText(this.before()), asText(this.after()));
    const gaps = new Map<LineDiffEntry, number>();
    if (!this.onlyDifferences()) return { lines, gaps };
    const context = Math.max(0, this.context());
    const keep = new Set<number>();
    lines.forEach((line, index) => {
      if (line.type === 'unchanged') return;
      for (
        let i = Math.max(0, index - context);
        i <= Math.min(lines.length - 1, index + context);
        i++
      ) {
        keep.add(i);
      }
    });
    let hidden = 0;
    const kept: LineDiffEntry[] = [];
    lines.forEach((line, index) => {
      if (!keep.has(index)) {
        hidden++;
        return;
      }
      if (hidden > 0) gaps.set(line, hidden);
      hidden = 0;
      kept.push(line);
    });
    return { lines: kept, gaps };
  });

  /** Every line of the text diff (`kind="text"`), narrowed to the changes when `onlyDifferences`. */
  readonly textLines = computed<LineDiffEntry[]>(() => this.textSlice().lines);

  /** Text of the separator shown before `line` when unchanged lines were hidden, else `''`. */
  protected gapLabel(line: LineDiffEntry | undefined): string {
    const count = line ? this.textSlice().gaps.get(line) : undefined;
    return count ? this.text().hiddenLines.replace('{count}', String(count)) : '';
  }

  /** The text diff laid out for two columns: a removed run faces the added run that follows it. */
  readonly textPairs = computed<GenericTextDiffPair[]>(() => {
    const pairs: GenericTextDiffPair[] = [];
    const lines = this.textLines();
    let i = 0;
    while (i < lines.length) {
      const line = lines[i];
      if (line.type === 'unchanged') {
        pairs.push({ before: line, after: line });
        i++;
        continue;
      }
      const removed: LineDiffEntry[] = [];
      const added: LineDiffEntry[] = [];
      while (i < lines.length && lines[i].type === 'removed') removed.push(lines[i++]);
      while (i < lines.length && lines[i].type === 'added') added.push(lines[i++]);
      for (let k = 0; k < Math.max(removed.length, added.length); k++) {
        pairs.push({ before: removed[k], after: added[k] });
      }
    }
    return pairs;
  });

  /** Whether the compared texts have no differing line. */
  readonly textUnchanged = computed(() => this.textLines().every(l => l.type === 'unchanged'));

  /** `kind="rows"`: the changed rows of two row sets as one diff row per added/removed row or cell. */
  private readonly rowSetRows = computed<GenericDiffRow[]>(() => {
    const toRows = (value: unknown) =>
      Array.isArray(value) ? (value as Record<string, unknown>[]) : [];
    const entries = diffRows(toRows(this.before()), toRows(this.after()), {
      key: this.rowKey(),
    });
    const rows: GenericDiffRow[] = [];
    for (const entry of entries) {
      if (entry.type === 'changed') {
        for (const change of entry.changes ?? []) {
          const status: DiffStatus =
            change.type === 'changed' ? 'modified' : change.type === 'added' ? 'added' : 'deleted';
          rows.push({
            field: `${entry.key}\u0000${change.key}`,
            fieldLabel: `${entry.key} · ${change.key}`,
            beforeValue: change.before,
            afterValue: change.after,
            changed: true,
            status,
          });
        }
      } else {
        const added = entry.type === 'added';
        rows.push({
          field: entry.key,
          fieldLabel: entry.key,
          beforeValue: entry.before,
          afterValue: entry.after,
          changed: true,
          status: added ? 'added' : 'deleted',
        });
      }
    }
    return rows;
  });

  /** Accessible name of the sign column cell of a text line (colour is never the only signal). */
  protected lineSign(type: LineDiffEntry['type']): string {
    return type === 'added' ? '+' : type === 'removed' ? '-' : '';
  }

  protected lineName(type: LineDiffEntry['type']): string {
    return type === 'added'
      ? this.text().added
      : type === 'removed'
        ? this.text().deleted
        : this.text().unchanged;
  }

  private scalarRow(prev: unknown, next: unknown, labels: Record<string, string>): GenericDiffRow {
    const isCreationEntity = !isPresent(prev);
    let status: DiffStatus;
    if (isCreationEntity) {
      status = 'added';
    } else if (!isPresent(next)) {
      status = 'deleted';
    } else if (!sameValue(prev, next)) {
      status = 'modified';
    } else {
      status = 'unchanged';
    }

    const changed = !isCreationEntity && status !== 'unchanged';

    return {
      field: 'value',
      fieldLabel: labels['value'] ?? this.text().value,
      beforeValue: prev,
      afterValue: next,
      changed,
      status,
    };
  }

  protected format(val: unknown, status: DiffStatus, isBefore: boolean): string {
    if (isBefore && status === 'added') {
      return this.text().noPreviousValue;
    }
    if (!isBefore && status === 'deleted') {
      return this.text().deletedValue;
    }
    return formatDiffValue(val);
  }
}
