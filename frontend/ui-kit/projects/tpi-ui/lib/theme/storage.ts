/**
 * Reads a value from `localStorage`. Returns `null` when the key is missing, when browser
 * storage is blocked (private mode, sandboxed iframes, policies) or when there is no storage
 * at all (server-side rendering).
 */
export function readStored(key: string): string | null {
  try {
    return globalThis.localStorage?.getItem(key) ?? null;
  } catch {
    return null;
  }
}

/**
 * Writes a value to `localStorage`, or removes the key when `value` is `null`. Never throws:
 * the setting must still apply for this session when browser storage is blocked.
 */
export function writeStored(key: string, value: string | null): void {
  try {
    if (value === null) globalThis.localStorage?.removeItem(key);
    else globalThis.localStorage?.setItem(key, value);
  } catch {
    // Ignored on purpose: persistence is best effort.
  }
}
