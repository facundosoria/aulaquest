import { PetKind, StudentPet } from '../../data-access/student-pet';
import { SpriteSheet } from './arcade-scenes';

/** Where the pets' sprites live (see the arcade CREDITS.md). */
const ART = 'assets/theoretical-challenges/arcade/pets';

/**
 * A pet as the arcade modes draw it (its name is `arcadeAssets.pet.<kind>` in the dictionaries): the same animations as a scene's player.
 * Each scene sets its size (`SceneArt.petSize`), so its pixels match the scene's.
 */
export interface PetArt {
  idle: SpriteSheet;
  walk: SpriteSheet;
  /**
   * Empty rows of the 48 px frame under the feet: the sprite goes down this many
   * frame pixels so a walking pet stands on the floor. A flying pet keeps 0 and floats.
   */
  ground: number;
}

/** Most pets leave one pet pixel (2 frame pixels) empty under the feet. */
const GROUND = 2;

/** A pet whose sheets follow the `<file>-idle.png` / `<file>-walk.png` naming, 4 frames each. */
const sheets = (file: string, ground = GROUND): PetArt => ({
  idle: { image: `${ART}/${file}-idle.png`, frames: 4 },
  walk: { image: `${ART}/${file}-walk.png`, frames: 4 },
  ground,
});

/**
 * A 2D pixel art equivalent of each of roadmap's 3D pets, all in the 16 px
 * style of the chicken. A pet roadmap adds later falls back to the scene's
 * character until it is drawn.
 */
export const PET_ART: Readonly<Partial<Record<PetKind, PetArt>>> = {
  DRONE: sheets('drone', 0),
  CHICKEN: sheets('chicken', 1),
  ROBOT: sheets('robot', 1),
  ROBOT_V2: sheets('robot_v2', 1),
  // Roadmap names it ALPAKING but it is a flying creature: it floats like the bat.
  ALPAKING: sheets('alpaking', 0),
  PENGUIN: sheets('penguin'),
  FOX: sheets('fox'),
  BAT: sheets('bat', 0),
  GHOST: sheets('ghost', 0),
  // DEMON flies and DEMON_WALK walks: the sheets were named the other way round.
  DEMON: sheets('flying_demon', 0),
  DEMON_WALK: sheets('demon'),
  ALIEN: sheets('alien'),
  OVNI: sheets('flying_alien', 0),
  OWL: sheets('owl'),
  DRAGON: sheets('dragon'),
  CACTORO: sheets('cactus_man'),
  NINJA: sheets('ninja'),
  SNOWMAN: sheets('snowman'),
  YETI: sheets('yeti'),
  ZOMBIE: sheets('zombie'),
};

/** The B variant of the pets that have one (roadmap admits A and B, only for the chicken and the robot). */
export const PET_ART_B: Readonly<Partial<Record<PetKind, PetArt>>> = {
  CHICKEN: sheets('chicken_b', 1),
  ROBOT: sheets('robot_b', 1),
};

/**
 * The art of the student's pet, if it is drawn.
 * @param pet the student's pet, or null
 * @returns its sprites, or null to use the scene's character
 */
export const petArt = (pet: StudentPet | null | undefined): PetArt | null => {
  if (!pet) return null;
  return (pet.color === 'B' ? PET_ART_B[pet.kind] : undefined) ?? PET_ART[pet.kind] ?? null;
};
