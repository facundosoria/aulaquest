/**
 * In-memory `Storage` for specs that read or write `localStorage`.
 *
 * Node 25+ ships its own global `localStorage`, which is `undefined` unless the process
 * gets `--localstorage-file` and shadows the jsdom one. Stubbing the global with this
 * (`vi.stubGlobal('localStorage', memoryStorage())`) keeps those specs independent of
 * the Node version that runs them.
 */
export function memoryStorage(): Storage {
  const entries = new Map<string, string>();
  return {
    get length(): number {
      return entries.size;
    },
    clear: (): void => entries.clear(),
    getItem: (key: string): string | null => entries.get(key) ?? null,
    key: (index: number): string | null => [...entries.keys()][index] ?? null,
    removeItem: (key: string): void => {
      entries.delete(key);
    },
    setItem: (key: string, value: string): void => {
      entries.set(key, String(value));
    },
  };
}
