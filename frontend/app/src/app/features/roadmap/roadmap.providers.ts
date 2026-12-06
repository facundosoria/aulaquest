import type { Provider } from '@angular/core';

import { BadgesDataPort } from './data-access/badges/badges-data.port';
import { HttpBadgesAdapter } from './data-access/badges-http/http-badges.adapter';
import { ChallengePoolStore } from './data-access/challenge-pool/challenge-pool.store';
import { CourseParametersStore } from './data-access/course-parameters/course-parameters.store';
import { GroupProgressDataPort } from './data-access/group-progress/group-progress-data.port';
import { HttpGroupProgressAdapter } from './data-access/group-progress/http-group-progress.adapter';
import { HttpRoadmapAdapter } from './data-access/roadmap-http/http-roadmap.adapter';
import { RoadmapDataPort } from './data-access/roadmap/roadmap-data.port';
import { RoadmapSelection } from './data-access/roadmap/roadmap-selection';
import { RoadmapStore } from './data-access/roadmap/roadmap.store';
import { RecoveryStore } from './data-access/recovery/recovery.store';
import { RANKING_PROVIDERS } from '../ranking/ranking.providers';

/**
 * Data-access ports shared by every route that reads roadmap data. The ranking lives on its own
 * sibling route (`/ranking`, not nested under `/roadmap`), so it does not inherit the roadmap
 * route injector: both routes spread this list instead of redeclaring the adapters, keeping a
 * single source of truth (changing an adapter here changes it for both).
 */
export const ROADMAP_DATA_PROVIDERS: Provider[] = [
  { provide: RoadmapDataPort, useClass: HttpRoadmapAdapter },
  ...RANKING_PROVIDERS,
  // Badges catalog (T-20.4): wired to HttpBadgesAdapter against tpi-roadmap (/api/roadmap/courses/{courseId}/badges).
  { provide: BadgesDataPort, useClass: HttpBadgesAdapter },
  // Progress of a group for the teacher (HU-45, T-45.3): GET /api/roadmap/courses/{courseId}/groups/{groupId}/progress.
  { provide: GroupProgressDataPort, useClass: HttpGroupProgressAdapter },
  // No BankDataPort here: its in-memory adapter is a test fixture, never a production fallback.
  // Non-primary roadmap picked for the teacher map (T-57.3), shared by the store and the adapter.
  RoadmapSelection,
];

/**
 * Providers scoped to the roadmap feature (registered on the parent route, so the app
 * config does not need to know about them).
 *
 * `RoadmapDataPort` points at the real backend (`HttpRoadmapAdapter`, phase 6): wired
 * against `tpi-roadmap`'s actual `/api/roadmap` contract.
 *
 * `BadgesDataPort` points at `HttpBadgesAdapter` (HU-20, T-20.4) against `tpi-roadmap`'s
 * `/courses/{courseId}/badges` endpoints.
 *
 * `ChallengePoolStore` (HU-47) reads `tpi-roadmap`'s `/courses/{courseId}/challenge-pool`
 * endpoint with `httpResource`.
 *
 * BankDataPort is deliberately not registered. Production progress uses the HTTP ports;
 * the legacy bank mock must be provided explicitly by an isolated test or demo.
 *
 * `RoadmapStore` and `ChallengePoolStore` are listed here on purpose: they depend on the ports
 * and on each other, so they must be instantiated by this route injector and not by the root one.
 */
export const ROADMAP_PROVIDERS: Provider[] = [
  ...ROADMAP_DATA_PROVIDERS,
  RoadmapStore,
  ChallengePoolStore,
  CourseParametersStore,
  RecoveryStore,
];
