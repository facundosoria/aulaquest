import { PresentationMode } from './content-catalog.models';

/** Where the view the student picked last is remembered between attempts (HU97). */
export const PREFERRED_MODE_KEY = 'tc.preferred-mode';

/**
 * Reads the view the student picked last, in any attempt. Without storage (private window,
 * blocked site data) there is none and the student starts from the classic view.
 * @returns the last picked view, or null when there is none
 */
export function readPreferredMode(): PresentationMode | null {
  try {
    const stored = localStorage.getItem(PREFERRED_MODE_KEY);
    return stored === 'CLASSIC' || stored === 'ARCADE' ? stored : null;
  } catch {
    return null;
  }
}

/**
 * Remembers the view the student picked, so the next attempt offers it first.
 * @param mode the picked view
 */
export function storePreferredMode(mode: PresentationMode): void {
  try {
    localStorage.setItem(PREFERRED_MODE_KEY, mode);
  } catch {
    // Without storage the preference only lasts while the page is open.
  }
}
