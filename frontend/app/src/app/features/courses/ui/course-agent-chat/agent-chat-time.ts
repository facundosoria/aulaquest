/**
 * A message's creation time in a form every browser reads, or `null` when it is not a date.
 * The backend sends microseconds and some browsers only parse milliseconds, so the extra digits go.
 */
export function messageInstant(iso: string): string | null {
  const normalized = iso.replace(/(\.\d{3})\d+/, '$1');
  return Number.isNaN(new Date(normalized).getTime()) ? null : normalized;
}
