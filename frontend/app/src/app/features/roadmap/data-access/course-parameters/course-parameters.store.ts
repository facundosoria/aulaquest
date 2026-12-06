import { computed, inject, Injectable } from '@angular/core';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { RoadmapStore } from '../roadmap/roadmap.store';
import {
  BackendEffectiveParameters,
  BASE_DIFFICULTY_OPTIONS,
  CourseParameters,
  DifficultyOption,
} from './course-parameters.models';

/**
 * Effective course parameters for the roadmap editor. Reads the Roadmap endpoint, which
 * resolves the cohort overrides over the global defaults. While it loads or fails, the
 * editor keeps the platform base difficulties so the screen never loses its options.
 *
 * Not `providedIn: 'root'`: it reads `RoadmapStore`, so it lives in the roadmap injector.
 */
@Injectable()
export class CourseParametersStore {
  private readonly http = inject(HttpGenericService);
  private readonly roadmapStore = inject(RoadmapStore);
  private readonly permissions = inject(PermissionsService);

  private readonly resource = this.http.resource<ApiResponse<BackendEffectiveParameters>>(() => {
    // The endpoint asks `roadmap.graph-tools.read`, which a student does not hold: the course
    // page is shared with students, so this store must not turn their visit into a 403. The
    // platform base difficulties stay as the fallback (see parameters).
    if (!this.permissions.can('editRoadmap')) return undefined;
    const id = this.roadmapStore.courseCohortId();
    return id
      ? {
          url: `/roadmap/courses/${encodeURIComponent(id)}/effective-parameters`,
          // A failed read falls back to the platform base (see parameters): no toast.
          context: skipErrorToast(),
        }
      : undefined;
  });

  /** Effective parameters, with the platform base as fallback. */
  readonly parameters = computed<CourseParameters>(() => {
    const raw =
      this.resource.hasValue() && !this.resource.error()
        ? (this.resource.value()?.data ?? null)
        : null;
    return {
      difficultyOptions: difficultyOptionsOf(raw),
      maxRetries: raw?.maxRetries ?? null,
      resolutionTimeHours: raw?.resolutionTimeHours ?? null,
    };
  });

  /** Difficulty options, ordered by XP. */
  readonly difficultyOptions = computed<readonly DifficultyOption[]>(
    () => this.parameters().difficultyOptions,
  );

  /** XP by difficulty key, for the editor preview. */
  readonly xpByDifficulty = computed<Readonly<Record<string, number>>>(() => {
    const result: Record<string, number> = {};
    for (const option of this.difficultyOptions()) result[option.key] = option.xp;
    return result;
  });

  /** PAR-13 retry ceiling, or null when unknown. */
  readonly maxRetries = computed(() => this.parameters().maxRetries);

  /** PAR-20 default for an exam, in minutes, or null when unknown. */
  readonly examTimeLimitMinutes = computed(() => {
    const hours = this.parameters().resolutionTimeHours;
    return hours && hours > 0 ? hours * 60 : null;
  });

  /** XP of a difficulty key, or null when the key is not in PAR-01. */
  xpOf(key: string | undefined): number | null {
    if (!key) return null;
    const normalized =
      key === 'BASIC' ? 'easy' : key === 'MEDIUM' ? 'medium' : key === 'ADVANCED' ? 'hard' : key;
    return this.xpByDifficulty()[normalized] ?? null;
  }
}

function difficultyOptionsOf(raw: BackendEffectiveParameters | null): readonly DifficultyOption[] {
  const map = raw?.difficultyOptions;
  if (!map) return BASE_DIFFICULTY_OPTIONS;
  const options = Object.entries(map)
    .filter(([, xp]) => Number.isInteger(xp) && xp >= 0)
    .map(([key, xp]) => ({ key, xp }));
  return options.length
    ? options.sort((a, b) => a.xp - b.xp || a.key.localeCompare(b.key))
    : BASE_DIFFICULTY_OPTIONS;
}
