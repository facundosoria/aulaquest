import type { PetType } from './help-mascot.pose';

/** Color variant supported by `chicken` and `robot` (`GET /api/roadmap/students/me/pet`). */
export type PetVariant = 'A' | 'B';

/** What it takes to draw one pet: where its model is, how it moves and how big it is. */
export interface PetSpec {
  readonly type: PetType;
  /** URL of the model relative to the app, or `null` when built procedurally (`owl`). */
  readonly url: string | null;
  /**
   * Size the model is fitted to, in scene units. The standard is about 1.1; tall or fragile
   * models (a ghost that stretches, a wide drone) get a bit less so they never leave the stage.
   */
  readonly size: number;
  /** Active color variant (`'A'` or `'B'`) when the pet supports variants. */
  readonly variant?: PetVariant;
}

/** Where the Harbor world keeps its pets (`src/assets/harbor/mascotas`). */
const PETS_BASE = 'assets/harbor/mascotas';
const CHICKEN_BASE = 'assets/harbor/cosmetics/mixed';

const glb = (file: string, type: PetType, size = 1.1): PetSpec => ({
  type,
  url: `${PETS_BASE}/${file}`,
  size,
});

/**
 * Closed catalog of the 20 pets supported by the Harbor dock (`GET /api/roadmap/students/me/pet`).
 *
 * This mirrors `PET_GLB` of the Harbor world (`features/harbor/data-access/pet-catalog.ts`: 18
 * GLB models, flying or ground) plus `chicken` (glTF plushie A/B) and `owl` (built procedurally).
 * It is kept in `core` so `core` does not depend on a feature module. `help-mascot.catalog.spec.ts`
 * compares both and fails as soon as Harbor adds, renames or changes a pet.
 *
 * Any value outside these 20 (such as `'none'` or legacy pets `'dog'`, `'frog'`, `'dragonfly'`,
 * `'salamander'`) resolves to `null` ("no mascot"), never an error.
 */
const PETS: Readonly<Record<string, PetSpec>> = {
  ovni: glb('Ovni.glb', 'fly'),
  drone: glb('Drone.glb', 'fly'),
  ghost: glb('Ghost.glb', 'fly', 1.0),
  demon: glb('Demon.glb', 'fly'),
  // Its wings spread wide: at the standard size it looked bigger than the other pets.
  bat: glb('Bat.glb', 'fly', 0.85),
  alpaking: glb('Alpaking.glb', 'fly'),
  dragon: glb('Dragon.glb', 'fly', 1.15),
  owl: {
    type: 'fly',
    url: null,
    size: 1.2,
  },
  // A long animal seen from the front: fitted by its length it looked tiny next to the others.
  fox: glb('Fox.glb', 'ground', 1.5),
  robot: glb('Robot.glb', 'ground'),
  alien: glb('AlienPet2.glb', 'ground'),
  cactoro: glb('Cactoro.glb', 'ground'),
  demon_walk: glb('DemonWalk.glb', 'ground'),
  ninja: glb('Ninja.glb', 'ground'),
  penguin: glb('penguin.glb', 'ground', 1.05),
  robot_v2: glb('RobotV2.glb', 'ground'),
  snowman: glb('snowman.glb', 'ground', 1.05),
  yeti: glb('Yeti.glb', 'ground'),
  zombie: glb('ZombiePet.glb', 'ground'),
  chicken: {
    type: 'ground',
    url: `${CHICKEN_BASE}/chicken_plushie_A.gltf`,
    size: 1.08,
  },
};

/**
 * The spec of a pet.
 * @param kind lowercase value of the pet identifier
 * @param variant optional color variant (`'A'` or `'B'`, used by `chicken` and `robot`)
 * @returns what is needed to draw it, or `null` when it is not in the 20-pet catalog
 */
export function petSpec(kind: string, variant?: PetVariant | null): PetSpec | null {
  // Own keys only: a `pet` such as "constructor" must not be read from `Object.prototype`.
  if (!Object.hasOwn(PETS, kind)) return null;
  const base = PETS[kind];
  const resolvedVariant: PetVariant = variant === 'B' ? 'B' : 'A';
  if (kind === 'chicken') {
    return {
      ...base,
      url: `${CHICKEN_BASE}/chicken_plushie_${resolvedVariant}.gltf`,
      variant: resolvedVariant,
    };
  }
  if (kind === 'robot') {
    return {
      ...base,
      variant: resolvedVariant,
    };
  }
  return base;
}

/** Pets that can be drawn, for tests and tooling. */
export function drawablePets(): string[] {
  return Object.keys(PETS);
}
