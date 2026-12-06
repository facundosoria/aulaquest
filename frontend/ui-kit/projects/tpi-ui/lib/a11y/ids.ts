let nextId = 0;

/** Unique id base for one component instance, e.g. `generic-input-3`. */
export function uniqueId(prefix: string): string {
  return `${prefix}-${++nextId}`;
}

/**
 * Space-separated id list for `aria-describedby`, skipping the falsy entries. `null` when nothing
 * is left, so an attribute binding drops the attribute instead of rendering it empty.
 */
export function idList(...ids: (string | false)[]): string | null {
  return ids.filter(Boolean).join(' ') || null;
}
