/** One difficulty of PAR-01 with the XP it grants in the cohort. */
export interface DifficultyOption {
  readonly key: string;
  readonly xp: number;
}

/** Base PAR-01 keys, used as a safe fallback while the endpoint loads or is unavailable. */
export const BASE_DIFFICULTY_OPTIONS: readonly DifficultyOption[] = [
  { key: 'easy', xp: 100 },
  { key: 'medium', xp: 250 },
  { key: 'hard', xp: 500 },
];

/** Effective parameters the node editor consumes. */
export interface CourseParameters {
  readonly difficultyOptions: readonly DifficultyOption[];
  readonly maxRetries: number | null;
  readonly resolutionTimeHours: number | null;
}

/** Wire shape: `difficulty_options` is a map keyed by PAR-01 difficulty key. */
export interface BackendDifficultyOption {
  readonly key: string;
  readonly xp: number;
}

export interface BackendEffectiveParameters {
  readonly difficultyOptions?: Record<string, number> | null;
  readonly maxRetries?: number | null;
  readonly resolutionTimeHours?: number | null;
}
