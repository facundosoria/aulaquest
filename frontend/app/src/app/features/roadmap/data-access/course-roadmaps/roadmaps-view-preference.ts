import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';

/** Layout of the course roadmaps screen the teacher picked (list-views §1). */
export type RoadmapsViewPreference = 'cards' | 'list';

const STORAGE_KEY = 'tpi.view.roadmap.course-roadmaps';

/** Reads the layout picked in a previous visit; `list` (dense management data) by default. */
export function readRoadmapsView(): RoadmapsViewPreference {
  return readPersistedViewMode(STORAGE_KEY, 'list');
}

/** Remembers the layout. Storage failures are ignored. */
export function storeRoadmapsView(view: RoadmapsViewPreference): void {
  persistViewMode(STORAGE_KEY, view);
}
