import {
  type AvatarModularConfig,
  sanitizeModularConfig,
} from '../../../harbor/data-access/avatar-config';
import type { Biome } from '../world-gen/world-types';

/**
 * Archibaldo, the guide of every course and every biome: always the same mage, built like the
 * student's avatar (same KayKit pieces), with a long light-grey beard. Each biome only adds an
 * accessory of its own (a mate in the meadow, a cutlass on the pirate island...). The teacher does
 * not change him.
 */

/** Props of a biome that are not avatar pieces: the 3D engine loads their models. */
export type MentorProp = 'cutlass';

/** What each biome adds to the guide: an avatar piece and/or props the engine attaches. */
export interface BiomeAccessory {
  /** Avatar pieces (right hand or head: the left hand holds the book). */
  config: Partial<AvatarModularConfig>;
  props: MentorProp[];
}

const ACCESSORIES: Record<Biome, BiomeAccessory> = {
  meadow: { config: { rightHandItem: 'mate_argentino' }, props: [] },
  desert: { config: { rightHandItem: 'staff.gltf' }, props: [] },
  snow: { config: { headItem: 'bear_hat' }, props: [] },
  lava: { config: { headItem: 'helmet' }, props: [] },
  space: { config: { headItem: 'star_orbit' }, props: [] },
  japan: { config: { rightHandItem: 'mug_full.gltf' }, props: [] },
  zombie: { config: { headItem: 'skel_mage_hat' }, props: [] },
  cemetery: { config: { headItem: 'skel_mage_hat' }, props: [] },
  cyberpunk: { config: { headItem: 'gamer_glasses' }, props: [] },
  pirate: { config: {}, props: ['cutlass'] },
};

/**
 * The accessory a biome gives the guide.
 * @param biome world biome
 * @returns avatar pieces and props
 */
export function biomeAccessory(biome: Biome): BiomeAccessory {
  return ACCESSORIES[biome] ?? { config: {}, props: [] };
}

/**
 * The modular avatar the 3D engine builds for Archibaldo (same pieces as the student's avatar):
 * the mage's robe and a long light-grey beard, plus the biome's accessory. The book is added apart.
 * @param biome world biome, for its accessory; none outside a world (the profile preview)
 * @returns the full avatar configuration
 */
export function mentorAvatarConfig(biome?: Biome): AvatarModularConfig {
  return sanitizeModularConfig({
    characterClass: 'Mage',
    headStyle: 'Mage',
    topStyle: 'Mage',
    pantsStyle: 'Mage',
    shoesStyle: 'Mage',
    hairColor: '#d4d4d8',
    beardStyle: 'long',
    beardColor: '#d4d4d8',
    showCape: false,
    backItem: 'none',
    headItem: 'none',
    pet: 'none',
    rightHandItem: 'none',
    leftHandItem: 'none',
    ...(biome ? biomeAccessory(biome).config : {}),
  });
}
