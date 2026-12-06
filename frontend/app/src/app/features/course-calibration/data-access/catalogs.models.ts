/**
 * Wire types of the calibration catalogs of llm-service: course rubric packs
 * (`/api/llm/courses/{id}/rubric-packs`).
 * Snake_case like the rest of the calibration wire.
 */
import { RubricAnchors, VersionState } from './calibration.models';

/** How long a search box waits after the last key before it asks the server. */
export const SEARCH_DEBOUNCE_MS = 300;

// ---- Rubric packs ----------------------------------------------------------------------------

/** A free dimension of a pack: the teacher names its key. */
export interface PackDimension {
  key: string;
  label: string;
  criterion: string;
  anchors: RubricAnchors;
  weight: number | null;
}

/** A version of a course rubric pack. */
export interface RubricPack {
  id: string;
  family_id: string;
  version: number;
  name: string;
  state: VersionState;
  revision: number;
  dimensions: PackDimension[];
}

/** Limits the backend checks on a pack (422 otherwise). */
export const PACK_KEY_MAX = 64;
export const PACK_LABEL_MAX = 160;
