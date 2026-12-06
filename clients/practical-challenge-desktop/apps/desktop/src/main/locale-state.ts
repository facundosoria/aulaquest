// The language the student chose, as the main process knows it. The renderer owns the choice (it
// keeps it in its own storage) and reports it on start and on every change; the main process only
// holds it so the things it creates after that (the IDE container, the editor window) speak it.
import { DEFAULT_LOCALE, isLocale, type Locale } from '../shared/locale';

export interface LocaleState {
  get(): Locale;
  /** Sets the language and tells the listeners; false (and no call) when it is not one of ours. */
  set(value: unknown): boolean;
  /** Calls `listener` after every real change. Returns the function that stops it. */
  subscribe(listener: (locale: Locale) => void): () => void;
}

export function createLocaleState(initial: Locale = DEFAULT_LOCALE): LocaleState {
  let current = initial;
  const listeners = new Set<(locale: Locale) => void>();
  return {
    get: () => current,
    set(value) {
      if (!isLocale(value)) return false;
      if (value === current) return true;
      current = value;
      for (const listener of [...listeners]) listener(value);
      return true;
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
}
