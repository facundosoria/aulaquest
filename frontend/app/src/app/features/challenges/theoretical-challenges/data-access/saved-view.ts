import { ViewMode } from '@2026-p4-fe/ui';

import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';

/**
 * The view of a list the professor chose last (`list-views` skill).
 * @param key the `tpi.view.<feature>.<screen>` key of the screen
 * @returns `cards` when it was saved, otherwise the list
 */
export const savedViewMode = (key: string): ViewMode => {
  return readPersistedViewMode(key, 'list');
};

/**
 * Remembers the view of a list for the next visit.
 * @param key the `tpi.view.<feature>.<screen>` key of the screen
 * @param mode the chosen view
 */
export const saveViewMode = (key: string, mode: ViewMode): void => {
  persistViewMode(key, mode);
};
