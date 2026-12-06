import type { Provider } from '@angular/core';

import { ChallengePoolStore } from '../data-access/challenge-pool/challenge-pool.store';
import { CourseParametersStore } from '../data-access/course-parameters/course-parameters.store';
import { HttpRoadmapAdapter } from '../data-access/roadmap-http/http-roadmap.adapter';
import { RoadmapDataPort } from '../data-access/roadmap/roadmap-data.port';
import { RoadmapSelection } from '../data-access/roadmap/roadmap-selection';
import { RoadmapStore } from '../data-access/roadmap/roadmap.store';
import { RecoveryStore } from '../data-access/recovery/recovery.store';

/**
 * What a page outside `/roadmap` needs to edit a cohort's roadmap with the embeds: the HTTP port
 * of `tpi-roadmap`, one `RoadmapStore` shared by the whole page and the Motor challenge pool of
 * the node dialogs. Provide it on the route of the page, so every section of it shares the store.
 */
export function provideRoadmapEditor(): Provider[] {
  return [
    { provide: RoadmapDataPort, useClass: HttpRoadmapAdapter },
    RoadmapSelection,
    RoadmapStore,
    ChallengePoolStore,
    CourseParametersStore,
    RecoveryStore,
  ];
}
