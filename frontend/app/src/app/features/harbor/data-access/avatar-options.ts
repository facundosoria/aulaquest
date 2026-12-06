/**
 * Avatar editor option catalog: same values as the city editor
 * (`public/mundo-3d/index.html` selects), with display strings resolved through
 * the `courses.harbor.hud.*` dictionary keys (rendered with the `t` pipe).
 */

export interface AvatarOption {
  value: string;
  /** Dictionary key of the label, under `courses.harbor.hud`. */
  key: string;
}

interface ClassDef {
  value: string;
  /** Key suffix shared by the archetype/head/torso/pants/shoes groups. */
  option: string;
}

const CLASSES: ClassDef[] = [
  { value: 'Knight', option: 'knight' },
  { value: 'Barbarian', option: 'barbarian' },
  { value: 'Mage', option: 'mage' },
  { value: 'Ranger', option: 'ranger' },
  { value: 'Rogue', option: 'rogue' },
  { value: 'Skeleton_Warrior', option: 'skeletonWarrior' },
  { value: 'Skeleton_Mage', option: 'skeletonMage' },
  { value: 'Skeleton_Rogue', option: 'skeletonRogue' },
  { value: 'Skeleton_Minion', option: 'skeletonMinion' },
  { value: 'Mannequin', option: 'mannequin' },
];

export const ARCHETYPE_OPTIONS: AvatarOption[] = CLASSES.map(entry => ({
  value: entry.value,
  key: `courses.harbor.hud.archetype.${entry.option}`,
}));

export const HEAD_OPTIONS: AvatarOption[] = CLASSES.map(entry => ({
  value: entry.value,
  key: `courses.harbor.hud.head.${entry.option}`,
}));

export const TORSO_OPTIONS: AvatarOption[] = [
  ...CLASSES.map(entry => ({
    value: entry.value,
    key: `courses.harbor.hud.torso.${entry.option}`,
  })),
  { value: 'Rogue_Hooded', key: 'courses.harbor.hud.torso.hooded' },
  /** Football shirts: torsos of their own, `gltf/Jersey_*.glb`, built by `create-jerseys.mjs`. */
  { value: 'Jersey_Belgrano', key: 'courses.harbor.hud.torso.jerseyBelgrano' },
  { value: 'Jersey_Independiente', key: 'courses.harbor.hud.torso.jerseyIndependiente' },
  { value: 'Jersey_River', key: 'courses.harbor.hud.torso.jerseyRiver' },
  { value: 'Jersey_MercadoLibre', key: 'courses.harbor.hud.torso.jerseyMercadoLibre' },
];

export const PANTS_OPTIONS: AvatarOption[] = [
  ...CLASSES.map(entry => ({
    value: entry.value,
    key: `courses.harbor.hud.pants.${entry.option}`,
  })),
  { value: 'Rogue_Hooded', key: 'courses.harbor.hud.pants.hooded' },
];

export const HAIR_OPTIONS: AvatarOption[] = [
  { value: 'default', key: 'courses.harbor.hud.hair.default' },
  { value: 'mage', key: 'courses.harbor.hud.hair.mage' },
  { value: 'ranger', key: 'courses.harbor.hud.hair.ranger' },
  { value: 'knight', key: 'courses.harbor.hud.hair.knight' },
  { value: 'rogue', key: 'courses.harbor.hud.hair.rogue' },
  { value: 'none', key: 'courses.harbor.hud.hair.none' },
];

export const BEARD_OPTIONS: AvatarOption[] = [
  { value: 'none', key: 'courses.harbor.hud.beard.none' },
  { value: 'long', key: 'courses.harbor.hud.beard.long' },
  { value: 'short', key: 'courses.harbor.hud.beard.short' },
  { value: 'mask', key: 'courses.harbor.hud.beard.mask' },
];

const UNIQUE_SHOE_CLASSES: ClassDef[] = [
  { value: 'Knight', option: 'knight' },
  { value: 'Barbarian', option: 'barbarian' },
  { value: 'Mage', option: 'mage' },
  { value: 'Skeleton_Warrior', option: 'skeletonWarrior' },
  { value: 'Skeleton_Mage', option: 'skeletonMage' },
  { value: 'Mannequin', option: 'mannequin' },
];

/**
 * Only the 6 classes with distinct 3D footwear meshes:
 * - `Mage`, `Ranger`, `Rogue`, `Rogue_Hooded` and `sneakers` share the same 536-triangle boot mesh.
 * - `Skeleton_Warrior` and `Skeleton_Rogue` share the same 190-triangle boot mesh.
 * - `Skeleton_Mage` and `Skeleton_Minion` share the same 286-triangle skeletal feet mesh.
 */
export const SHOES_OPTIONS: AvatarOption[] = UNIQUE_SHOE_CLASSES.map(entry => ({
  value: entry.value,
  key: `courses.harbor.hud.shoes.${entry.option}`,
}));

const SHOES_MODEL_ALIASES: Record<string, string> = {
  Ranger: 'Mage',
  Rogue: 'Mage',
  Rogue_Hooded: 'Mage',
  sneakers: 'Mage',
  Skeleton_Rogue: 'Skeleton_Warrior',
  Skeleton_Minion: 'Skeleton_Mage',
};

/** Maps any class or legacy shoe id to the canonical unique 3D shoe option in `SHOES_OPTIONS`. */
export function canonicalShoesStyle(style: string | undefined): string {
  if (!style) return 'Knight';
  return SHOES_MODEL_ALIASES[style] ?? style;
}

export const BACK_OPTIONS: AvatarOption[] = [
  { value: 'none', key: 'courses.harbor.hud.back.none' },
  { value: 'cape', key: 'courses.harbor.hud.back.cape' },
  { value: 'backpack', key: 'courses.harbor.hud.back.backpack' },
  { value: 'keyboard_back', key: 'courses.harbor.hud.back.keyboardBack' },
  { value: 'giant_usb', key: 'courses.harbor.hud.back.giantUsb' },
  { value: 'guitar', key: 'courses.harbor.hud.back.guitar' },
  { value: 'shield_badge.gltf', key: 'courses.harbor.hud.back.shieldBadge' },
  { value: 'shield_badge_color.gltf', key: 'courses.harbor.hud.back.shieldBadgeColor' },
  { value: 'shield_round.gltf', key: 'courses.harbor.hud.back.shieldRound' },
  {
    value: 'shield_round_barbarian.gltf',
    key: 'courses.harbor.hud.back.shieldRoundBarbarian',
  },
  { value: 'shield_round_color.gltf', key: 'courses.harbor.hud.back.shieldRoundColor' },
  { value: 'shield_spikes.gltf', key: 'courses.harbor.hud.back.shieldSpikes' },
  { value: 'shield_spikes_color.gltf', key: 'courses.harbor.hud.back.shieldSpikesColor' },
  { value: 'shield_square.gltf', key: 'courses.harbor.hud.back.shieldSquare' },
  { value: 'shield_square_color.gltf', key: 'courses.harbor.hud.back.shieldSquareColor' },
  {
    value: 'Skeleton_Shield_Large_A.gltf',
    key: 'courses.harbor.hud.back.skeletonShieldLargeA',
  },
  {
    value: 'Skeleton_Shield_Large_B.gltf',
    key: 'courses.harbor.hud.back.skeletonShieldLargeB',
  },
  {
    value: 'Skeleton_Shield_Small_A.gltf',
    key: 'courses.harbor.hud.back.skeletonShieldSmallA',
  },
  {
    value: 'Skeleton_Shield_Small_B.gltf',
    key: 'courses.harbor.hud.back.skeletonShieldSmallB',
  },
];

export const HEAD_ITEM_OPTIONS: AvatarOption[] = [
  { value: 'none', key: 'courses.harbor.hud.headItem.none' },
  { value: 'headphones', key: 'courses.harbor.hud.headItem.headphones' },
  { value: 'propeller_hat', key: 'courses.harbor.hud.headItem.propellerHat' },
  { value: 'saiyan_scouter', key: 'courses.harbor.hud.headItem.saiyanScouter' },
  { value: 'gamer_glasses', key: 'courses.harbor.hud.headItem.gamerGlasses' },
  { value: 'bear_hat', key: 'courses.harbor.hud.headItem.bearHat' },
  { value: 'helmet', key: 'courses.harbor.hud.headItem.helmet' },
  { value: 'skel_helmet', key: 'courses.harbor.hud.headItem.skelHelmet' },
  { value: 'skel_mage_hat', key: 'courses.harbor.hud.headItem.skelMageHat' },
  { value: 'skel_hood', key: 'courses.harbor.hud.headItem.skelHood' },
  { value: 'star_orbit', key: 'courses.harbor.hud.headItem.starOrbit' },
  { value: 'flower_antennae', key: 'courses.harbor.hud.headItem.flowerAntennae' },
];

export const PET_OPTIONS: AvatarOption[] = [
  { value: 'none', key: 'courses.harbor.hud.pet.none' },
  { value: 'ovni', key: 'courses.harbor.hud.pet.ovni' },
  { value: 'drone', key: 'courses.harbor.hud.pet.drone' },
  { value: 'owl', key: 'courses.harbor.hud.pet.owl' },
  { value: 'bat', key: 'courses.harbor.hud.pet.bat' },
  { value: 'ghost', key: 'courses.harbor.hud.pet.ghost' },
  { value: 'demon', key: 'courses.harbor.hud.pet.demon' },
  { value: 'alpaking', key: 'courses.harbor.hud.pet.alpaking' },
  { value: 'dragon', key: 'courses.harbor.hud.pet.dragon' },
  { value: 'chicken', key: 'courses.harbor.hud.pet.chicken' },
  { value: 'fox', key: 'courses.harbor.hud.pet.fox' },
  { value: 'robot', key: 'courses.harbor.hud.pet.robot' },
  { value: 'alien', key: 'courses.harbor.hud.pet.alien' },
  { value: 'cactoro', key: 'courses.harbor.hud.pet.cactoro' },
  { value: 'demon_walk', key: 'courses.harbor.hud.pet.demonWalk' },
  { value: 'ninja', key: 'courses.harbor.hud.pet.ninja' },
  { value: 'penguin', key: 'courses.harbor.hud.pet.penguin' },
  { value: 'robot_v2', key: 'courses.harbor.hud.pet.robotV2' },
  { value: 'snowman', key: 'courses.harbor.hud.pet.snowman' },
  { value: 'yeti', key: 'courses.harbor.hud.pet.yeti' },
  { value: 'zombie', key: 'courses.harbor.hud.pet.zombie' },
];

const HAND_BASE: AvatarOption[] = [
  { value: 'none', key: 'courses.harbor.hud.hand.none' },
  { value: 'mouse_gamer', key: 'courses.harbor.hud.hand.mouseGamer' },
  { value: 'rubber_duck', key: 'courses.harbor.hud.hand.rubberDuck' },
  { value: 'mate_argentino', key: 'courses.harbor.hud.hand.mateArgentino' },
  { value: 'energy_can', key: 'courses.harbor.hud.hand.energyCan' },
  { value: 'pokeball', key: 'courses.harbor.hud.hand.pokeball' },
  { value: 'keyboard_gamer', key: 'courses.harbor.hud.hand.keyboardGamer' },
];

const HAND_WEAPONS: AvatarOption[] = [
  { value: 'sword_1handed.gltf', key: 'courses.harbor.hud.weapon.sword1h' },
  { value: 'sword_2handed.gltf', key: 'courses.harbor.hud.weapon.sword2h' },
  { value: 'axe_1handed.gltf', key: 'courses.harbor.hud.weapon.axe1h' },
  { value: 'axe_2handed.gltf', key: 'courses.harbor.hud.weapon.axe2h' },
  { value: 'dagger.gltf', key: 'courses.harbor.hud.weapon.dagger' },
  { value: 'staff.gltf', key: 'courses.harbor.hud.weapon.staff' },
  { value: 'wand.gltf', key: 'courses.harbor.hud.weapon.wand' },
  { value: 'bow_withString.gltf', key: 'courses.harbor.hud.weapon.bow' },
  { value: 'crossbow_1handed.gltf', key: 'courses.harbor.hud.weapon.crossbow' },
  { value: 'Skeleton_Blade.gltf', key: 'courses.harbor.hud.weapon.skeletonBlade' },
  { value: 'Skeleton_Axe.gltf', key: 'courses.harbor.hud.weapon.skeletonAxe' },
  { value: 'Skeleton_Staff.gltf', key: 'courses.harbor.hud.weapon.skeletonStaff' },
  { value: 'Skeleton_Crossbow.gltf', key: 'courses.harbor.hud.weapon.skeletonCrossbow' },
  { value: 'mug_full.gltf', key: 'courses.harbor.hud.weapon.mugFull' },
  { value: 'mug_empty.gltf', key: 'courses.harbor.hud.weapon.mugEmpty' },
  { value: 'smokebomb.gltf', key: 'courses.harbor.hud.weapon.smokebomb' },
  { value: 'puzzlecube_complete.gltf', key: 'courses.harbor.hud.weapon.puzzlecube' },
];

export const HAND_RIGHT_OPTIONS: AvatarOption[] = [...HAND_BASE, ...HAND_WEAPONS];
export const HAND_LEFT_OPTIONS: AvatarOption[] = [...HAND_BASE, ...HAND_WEAPONS];

export interface ColorSwatch {
  hex: string;
  /** Dictionary key of the color name, under `courses.harbor.hud.color`. */
  key: string;
}

/* ui-review: domain 3D avatar customization color swatches (in-game character data, not UI theme tokens) */
export const HAIR_COLORS: ColorSwatch[] = [
  { hex: '#ffffff', key: 'courses.harbor.hud.color.original' },
  { hex: '#1E1726', key: 'courses.harbor.hud.color.black' },
  { hex: '#6B4226', key: 'courses.harbor.hud.color.brown' },
  { hex: '#E6C27A', key: 'courses.harbor.hud.color.blond' },
  { hex: '#C2502A', key: 'courses.harbor.hud.color.redhead' },
  { hex: '#CFCAD6', key: 'courses.harbor.hud.color.gray' },
];

export const SHOES_COLORS: ColorSwatch[] = [
  { hex: '#ffffff', key: 'courses.harbor.hud.color.white' },
  { hex: '#18181b', key: 'courses.harbor.hud.color.black' },
  { hex: '#dc2626', key: 'courses.harbor.hud.color.red' },
  { hex: '#2563eb', key: 'courses.harbor.hud.color.blue' },
  { hex: '#16a34a', key: 'courses.harbor.hud.color.green' },
  { hex: '#eab308', key: 'courses.harbor.hud.color.yellow' },
];

export const BACKPACK_COLORS: ColorSwatch[] = [
  { hex: '#2563eb', key: 'courses.harbor.hud.color.blue' },
  { hex: '#dc2626', key: 'courses.harbor.hud.color.red' },
  { hex: '#1f2937', key: 'courses.harbor.hud.color.black' },
  { hex: '#16a34a', key: 'courses.harbor.hud.color.green' },
  { hex: '#7c3aed', key: 'courses.harbor.hud.color.purple' },
  { hex: '#ea580c', key: 'courses.harbor.hud.color.orange' },
];
