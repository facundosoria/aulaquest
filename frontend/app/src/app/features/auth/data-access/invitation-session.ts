/** Case- and whitespace-insensitive email comparison. */
export function isSameEmail(first: string, second: string): boolean {
  return first.trim().toLowerCase() === second.trim().toLowerCase();
}
