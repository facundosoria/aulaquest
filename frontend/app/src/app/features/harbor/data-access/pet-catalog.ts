// Catalog of pet GLBs and flight profiles.
// Source of truth: mock (js/avatar-modular-builder.js PET_GLB_MAP and orbits).
// Excluded on request: frog, dragonfly, salamander, bull and dog.

export interface PetGlb {
  file: string;
  type: 'flying' | 'ground';
  /** Max edge of the rescaled Box3 (m). */
  targetSize: number;
}

export const PET_GLB: Record<string, PetGlb> = {
  ovni: { file: 'Ovni.glb', type: 'flying', targetSize: 0.38 },
  drone: { file: 'Drone.glb', type: 'flying', targetSize: 0.32 },
  ghost: { file: 'Ghost.glb', type: 'flying', targetSize: 0.4 },
  demon: { file: 'Demon.glb', type: 'flying', targetSize: 0.4 },
  bat: { file: 'Bat.glb', type: 'flying', targetSize: 0.4 },
  alpaking: { file: 'Alpaking.glb', type: 'flying', targetSize: 0.42 },
  dragon: { file: 'Dragon.glb', type: 'flying', targetSize: 0.42 },
  fox: { file: 'Fox.glb', type: 'ground', targetSize: 0.4 },
  robot: { file: 'Robot.glb', type: 'ground', targetSize: 0.42 },
  alien: { file: 'AlienPet2.glb', type: 'ground', targetSize: 0.4 },
  cactoro: { file: 'Cactoro.glb', type: 'ground', targetSize: 0.42 },
  demon_walk: { file: 'DemonWalk.glb', type: 'ground', targetSize: 0.4 },
  ninja: { file: 'Ninja.glb', type: 'ground', targetSize: 0.4 },
  penguin: { file: 'penguin.glb', type: 'ground', targetSize: 0.38 },
  robot_v2: { file: 'RobotV2.glb', type: 'ground', targetSize: 0.42 },
  snowman: { file: 'snowman.glb', type: 'ground', targetSize: 0.4 },
  yeti: { file: 'Yeti.glb', type: 'ground', targetSize: 0.45 },
  zombie: { file: 'ZombiePet.glb', type: 'ground', targetSize: 0.4 },
};

/** Orbit local to the player (radius r, height h, in m): above the head, without clipping. */
export interface FlightProfile {
  r: number;
  h: number;
}

export const FLIGHT_PROFILES: Record<string, FlightProfile> = {
  ovni: { r: 0.9, h: 2.22 },
  drone: { r: 0.84, h: 2.07 },
  ghost: { r: 0.84, h: 2.07 },
  demon: { r: 0.84, h: 2.07 },
  owl: { r: 0.84, h: 2.07 },
  bat: { r: 0.84, h: 2.07 },
  alpaking: { r: 0.84, h: 2.07 },
  dragon: { r: 0.84, h: 2.07 },
};

/**
 * Picks clips from the GLB animation following the mock rules:
 * ground → walk + idle (no headlow/hitreact); flying → flying_idle/idle (no fast).
 */
export function pickAnimationClip(
  names: string[],
  type: 'flying' | 'ground',
): { walk: string | null; idle: string | null } | string | null {
  if (type === 'ground') {
    const crawl = names.find(n => /crawl/i.test(n));
    if (crawl) {
      // Crawler pet (like the zombie): permanently on the ground, both moving and idle
      return { walk: crawl, idle: crawl };
    }
    const walk = names.find(n => /walk/i.test(n)) ?? names.find(n => /run/i.test(n)) ?? null;
    const idle =
      names.find(n => /idle/i.test(n) && !/headlow|hitreact/i.test(n)) ??
      names.find(n => /stand/i.test(n)) ??
      names.find(n => /idle/i.test(n)) ??
      names[0] ??
      null;
    return { walk, idle };
  }
  return (
    names.find(n => /flying_idle|idle/i.test(n) && !/fast/i.test(n)) ??
    names.find(n => /flying/i.test(n) && !/fast|attack|death|hit/i.test(n)) ??
    names.find(n => /flying_idle|idle/i.test(n)) ??
    names[0] ??
    null
  );
}
