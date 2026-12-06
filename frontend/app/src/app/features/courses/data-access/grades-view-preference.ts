import { ViewMode } from '@2026-p4-fe/ui';

import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../core/utils/persisted-view-mode.util';

const STORAGE_KEY = 'tpi.view.courses.grades';

/** The gradebook is dense tabular data, so it opens as a list unless the user picked cards. */
export const DEFAULT_GRADES_VIEW: ViewMode = 'list';

/** Reads the gradebook layout the user picked in a previous visit. */
export function readGradesView(): ViewMode {
  return readPersistedViewMode(STORAGE_KEY, DEFAULT_GRADES_VIEW);
}

/** Remembers the gradebook layout. Storage failures are ignored. */
export function storeGradesView(mode: ViewMode): void {
  persistViewMode(STORAGE_KEY, mode);
}
