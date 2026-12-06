import { isDevMode } from '@angular/core';

import type { RoadmapWorld } from './roadmap-world';

/**
 * Test attempts that never call the backend (HU70 #3473, HU74 spike): they let
 * anyone play a whole quiz, submit it and see a grade with only `ng serve`.
 *
 * This file holds only the ids and the gate. The quizzes, with their answer
 * key, live in `dev-attempts.data.ts` and are loaded with `import()` only
 * when {@link isDevAttempt} says yes, which never happens outside of
 * development mode (review of PR #408): a production build does not take the
 * key to the browser and `/attempts/dev*` is just an attempt that does not exist.
 */

/** Test attempt ID used to preview and interact with solving without engine (HU70 #3473). */
export const DEV_ATTEMPT_ID = 'dev';

/** The forest quiz, in the arcade mode (HU74). */
export const DEV_ARCADE_ATTEMPT_ID = 'dev-arcade';

/** The castle quiz, in the arcade mode (HU74), in the meadow world. */
export const DEV_CASTLE_ATTEMPT_ID = 'dev-arcade-castle';

/** The cyberpunk quiz, in the arcade mode (HU74). */
export const DEV_CYBERPUNK_ATTEMPT_ID = 'dev-arcade-cyberpunk';

/** The cliffs quiz, in the arcade mode (HU74), in the meadow world. */
export const DEV_CLIFFS_ATTEMPT_ID = 'dev-arcade-cliffs';

/** The castle quiz again, in the cemetery world (HU74, spike). */
export const DEV_CEMETERY_ATTEMPT_ID = 'dev-arcade-cemetery';

/** The forest quiz again, in the snow world (HU74, spike). */
export const DEV_SNOW_ATTEMPT_ID = 'dev-arcade-snow';

/** The cliffs quiz again, in the lava world (HU74, spike). */
export const DEV_LAVA_ATTEMPT_ID = 'dev-arcade-lava';

/** The forest quiz again, in the space world (HU74, spike). */
export const DEV_SPACE_ATTEMPT_ID = 'dev-arcade-space';

/** The pirate island quiz, with one question of each walking mechanic, in order (HU74, spike). */
export const DEV_PIRATE_ISLAND_ATTEMPT_ID = 'dev-arcade-pirate-island';

/** Long content across every supported answer type, isolated from the approved demo. */
export const DEV_PIRATE_STRESS_ATTEMPT_ID = 'dev-arcade-pirate-stress';

/** The same stress cases in the meadow world for cross-scene visual checks. */
export const DEV_MEADOW_STRESS_ATTEMPT_ID = 'dev-arcade-meadow-stress';

/** Stable development routes sharing one stress questionnaire across every active world. */
export const DEV_STRESS_ATTEMPTS = [
  { id: DEV_MEADOW_STRESS_ATTEMPT_ID, world: 'MEADOW', label: 'Meadow' },
  { id: 'dev-arcade-desert-stress', world: 'DESERT', label: 'Desert' },
  { id: 'dev-arcade-snow-stress', world: 'SNOW', label: 'Snow' },
  { id: 'dev-arcade-lava-stress', world: 'LAVA', label: 'Lava' },
  { id: 'dev-arcade-space-stress', world: 'SPACE', label: 'Space' },
  { id: 'dev-arcade-zombie-stress', world: 'ZOMBIE', label: 'Zombie' },
  { id: 'dev-arcade-cyberpunk-stress', world: 'CYBERPUNK', label: 'Cyberpunk' },
  { id: 'dev-arcade-cemetery-stress', world: 'CEMETERY', label: 'Cemetery' },
  { id: 'dev-arcade-japan-stress', world: 'JAPAN', label: 'Japan' },
  { id: DEV_PIRATE_STRESS_ATTEMPT_ID, world: 'PIRATE_ISLAND', label: 'Pirate' },
] as const satisfies readonly { id: string; world: RoadmapWorld; label: string }[];

/** The cliffs quiz again, in the Japan world (HU74, spike). */
export const DEV_JAPAN_ATTEMPT_ID = 'dev-arcade-japan';

/** Long prose and options for Japan panel layout checks in development only. */
export const DEV_JAPAN_LONG_ATTEMPT_ID = 'dev-arcade-japan-long';

/** The cyberpunk quiz again, in the zombie world (HU74, spike). */
export const DEV_ZOMBIE_ATTEMPT_ID = 'dev-arcade-zombie';

/** The forest quiz again, in the desert world (HU74, spike). */
export const DEV_PYRAMIDS_ATTEMPT_ID = 'dev-arcade-pyramids';

/** Questions answered by going through doors, in the meadow world (HU74, spike). */
export const DEV_DOORS_ATTEMPT_ID = 'dev-arcade-doors';

/** Missing words built as bridges, with some doors, in the meadow world (HU74, spike). */
export const DEV_BRIDGE_ATTEMPT_ID = 'dev-arcade-bridge';

/** Orderings collected as scrolls, with a bridge and doors, in the cyberpunk world (HU74, spike). */
export const DEV_ORDER_ATTEMPT_ID = 'dev-arcade-order';

/** Matchings delivered as crates to pedestals, with doors, in the Japan world (HU74, spike). */
export const DEV_MATCH_ATTEMPT_ID = 'dev-arcade-match';

/** One question of each machine kind (a calculator, a typewriter, a dialog, a door), in the desert world (HU74, spike). */
export const DEV_MACHINES_ATTEMPT_ID = 'dev-arcade-machines';

/** The same machines as `DEV_MACHINES_ATTEMPT_ID`, in the space world, to see its chrome (HU74, spike). */
export const DEV_MACHINES_SPACE_ATTEMPT_ID = 'dev-arcade-machines-space';

/** One calculated question of each kind (HU38), with its values already drawn, in the classic mode. */
export const DEV_TYPES_ATTEMPT_ID = 'dev-types';

/** The CLOZE and calculated questions of `DEV_TYPES_ATTEMPT_ID`, in the arcade mode (HU74). */
export const DEV_ARCADE_TYPES_ATTEMPT_ID = 'dev-arcade-types';

/**
 * A missing word of seven gaps and a CLOZE of seven blanks (no limit in the arcade), an open
 * answer a professor grades (the attempt ends under review), in the arcade.
 */
export const DEV_MANY_GAPS_ATTEMPT_ID = 'dev-arcade-many-gaps';

/** The ids the route may carry for a test attempt, with the label of the link that opens it. */
export const DEV_ATTEMPT_LINKS: readonly { id: string; label: string }[] = [
  { id: DEV_ATTEMPT_ID, label: 'Probar intento alumno (dev)' },
  { id: DEV_TYPES_ATTEMPT_ID, label: 'Probar preguntas calculadas (dev)' },
  { id: DEV_ARCADE_ATTEMPT_ID, label: 'Probar arcade: pradera (dev)' },
  { id: DEV_CASTLE_ATTEMPT_ID, label: 'Probar arcade: pradera, cuestionario del castillo (dev)' },
  { id: DEV_CYBERPUNK_ATTEMPT_ID, label: 'Probar arcade: cyberpunk (dev)' },
  { id: DEV_CLIFFS_ATTEMPT_ID, label: 'Probar arcade: pradera, otro cuestionario (dev)' },
  { id: DEV_CEMETERY_ATTEMPT_ID, label: 'Probar arcade: cementerio (dev)' },
  { id: DEV_SNOW_ATTEMPT_ID, label: 'Probar arcade: nieve (dev)' },
  { id: DEV_LAVA_ATTEMPT_ID, label: 'Probar arcade: infierno (dev)' },
  { id: DEV_SPACE_ATTEMPT_ID, label: 'Probar arcade: espacio (dev)' },
  { id: DEV_PIRATE_ISLAND_ATTEMPT_ID, label: 'Probar arcade: isla pirata (dev)' },
  ...DEV_STRESS_ATTEMPTS.map(({ id, label }) => ({
    id,
    label: `${label} content stress test (dev)`,
  })),
  { id: DEV_JAPAN_LONG_ATTEMPT_ID, label: 'Probar arcade: Japan long content (dev)' },
  { id: DEV_JAPAN_ATTEMPT_ID, label: 'Probar arcade: japón (dev)' },
  { id: DEV_ZOMBIE_ATTEMPT_ID, label: 'Probar arcade: apocalipsis zombie (dev)' },
  { id: DEV_PYRAMIDS_ATTEMPT_ID, label: 'Probar arcade: desierto (dev)' },
  { id: DEV_DOORS_ATTEMPT_ID, label: 'Probar arcade: puertas (dev)' },
  { id: DEV_BRIDGE_ATTEMPT_ID, label: 'Probar arcade: puente (dev)' },
  { id: DEV_ORDER_ATTEMPT_ID, label: 'Probar arcade: ordenar (dev)' },
  { id: DEV_MATCH_ATTEMPT_ID, label: 'Probar arcade: unir (dev)' },
  { id: DEV_MACHINES_ATTEMPT_ID, label: 'Probar arcade: máquinas (dev)' },
  { id: DEV_MACHINES_SPACE_ATTEMPT_ID, label: 'Probar arcade: máquinas en el espacio (dev)' },
  {
    id: DEV_ARCADE_TYPES_ATTEMPT_ID,
    label: 'Probar arcade: preguntas calculadas y espacios (dev)',
  },
  {
    id: DEV_MANY_GAPS_ATTEMPT_ID,
    label: 'Probar arcade: muchos espacios y respuesta abierta (dev)',
  },
];

/**
 * Angular's build defines this as `false` in a production build, which lets the bundler drop
 * the `import()` below together with the answer keys it brings.
 */
declare const ngDevMode: boolean | null | undefined;

/**
 * The single question "are we in development mode?" of the test attempts. It is an object so
 * a spec can answer "no" (the Angular test builder does not support `vi.mock`).
 */
export const DEV_GATE = {
  /**
   * Whether the test attempts may exist.
   * @returns true in development mode only
   */
  isOpen: (): boolean => isDevMode(),
};

/**
 * Whether the attempt is one of the local test attempts, which never call the backend.
 * Always false outside of development mode, so a production build cannot open one.
 * @param attemptId the attempt from the route
 * @returns true for the test attempts
 */
export const isDevAttempt = (attemptId: string): boolean =>
  DEV_GATE.isOpen() && DEV_ATTEMPT_LINKS.some(link => link.id === attemptId);

/** The module with the quizzes and their keys, once it was loaded. */
export type DevAttemptsData = typeof import('./dev-attempts.data');

let loaded: DevAttemptsData | null = null;

/**
 * The quizzes of the test attempts, if they were loaded already.
 * @returns the module, or null when {@link loadDevAttempts} has not finished or this is not development mode
 */
export const loadedDevAttempts = (): DevAttemptsData | null => (DEV_GATE.isOpen() ? loaded : null);

/**
 * Loads the quizzes of the test attempts, with their answer key.
 * @returns the module; it rejects outside of development mode
 */
export const loadDevAttempts = async (): Promise<DevAttemptsData> => {
  if (DEV_GATE.isOpen() && (typeof ngDevMode === 'undefined' || ngDevMode)) {
    loaded ??= await import('./dev-attempts.data');
    return loaded;
  }
  throw new Error('The test attempts only exist in development mode');
};
