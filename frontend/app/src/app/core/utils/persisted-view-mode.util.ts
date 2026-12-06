import { ViewMode } from '@2026-p4-fe/ui';

export type { ViewMode };

/** Storage key where the user's/admin's default view mode preference is saved. */
export const DEFAULT_VIEW_MODE_STORAGE_KEY = 'tpi.view.defaultMode';

/**
 * Returns the globally configured default view mode ('cards' or 'list'), or null if unconfigured.
 */
export function readConfiguredDefaultViewMode(): ViewMode | null {
  try {
    const stored = localStorage.getItem(DEFAULT_VIEW_MODE_STORAGE_KEY);
    return stored === 'cards' || stored === 'list' ? stored : null;
  } catch {
    return null;
  }
}

/**
 * Returns the globally configured default view mode ('cards' or 'list').
 * Defaults to 'cards' when storage is unreadable, empty or invalid.
 */
export function readDefaultViewMode(): ViewMode {
  return readConfiguredDefaultViewMode() ?? 'cards';
}

/**
 * Persists the globally configured default view mode.
 *
 * @param mode default layout to remember ('cards' or 'list')
 */
export function persistDefaultViewMode(mode: ViewMode): void {
  try {
    localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, mode);
  } catch {
    // Persistence is optional.
  }
}

/**
 * Layout (cards or list) a screen remembered in a previous visit.
 *
 * Checks in order:
 * 1. The layout previously remembered for this specific screen (`key`).
 * 2. The user's globally configured default view mode preference (`tpi.view.defaultMode`), if set.
 * 3. The screen's initial `fallback` layout (or 'cards' when none was specified).
 *
 * @param key per-screen storage key
 * @param fallback layout of a first visit when no global default is set
 */
export function readPersistedViewMode(key: string, fallback?: ViewMode): ViewMode {
  try {
    const stored = localStorage.getItem(key);
    if (stored === 'cards' || stored === 'list') {
      return stored;
    }
    const configured = readConfiguredDefaultViewMode();
    if (configured !== null) {
      return configured;
    }
    return fallback ?? 'cards';
  } catch {
    return fallback ?? 'cards';
  }
}

/**
 * Remembers the layout of a screen. The layout keeps working when browser storage is
 * unavailable (private windows, blocked site data), so a failure is not reported.
 *
 * @param key per-screen storage key
 * @param mode layout to remember
 */
export function persistViewMode(key: string, mode: ViewMode): void {
  try {
    localStorage.setItem(key, mode);
  } catch {
    // Persistence is optional.
  }
}
