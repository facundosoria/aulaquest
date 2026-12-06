import { I18nPort } from '../../../../core/i18n';

/**
 * Options of the My character panel: the values `avatar-preview.html` and the modular
 * character config understand.
 */

export interface AvatarOption {
  value: string;
  /** Dictionary key of the label; the class based ones also carry their parts. */
  label: string;
  /** Letter of a numbered piece (`Arquetipo A`). */
  letter?: string;
  /** Dictionary key of the character class a piece is named after. */
  cls?: string;
  /**
   * Colour the swatch shows when it differs from the stored value. The "original" hair keeps the
   * model's own texture, so it stores no tint (`#ffffff`) while the hair it leaves untouched is
   * black: the swatch must show that black, never the white sentinel.
   */
  swatch?: string;
}

const CHARACTER_CLASSES: AvatarOption[] = [
  { value: 'Knight', label: 'avatarPanel.class.Knight' },
  { value: 'Barbarian', label: 'avatarPanel.class.Barbarian' },
  { value: 'Mage', label: 'avatarPanel.class.Mage' },
  { value: 'Ranger', label: 'avatarPanel.class.Ranger' },
  { value: 'Rogue', label: 'avatarPanel.class.Rogue' },
  { value: 'Skeleton_Warrior', label: 'avatarPanel.class.Skeleton_Warrior' },
  { value: 'Skeleton_Mage', label: 'avatarPanel.class.Skeleton_Mage' },
  { value: 'Skeleton_Rogue', label: 'avatarPanel.class.Skeleton_Rogue' },
  { value: 'Skeleton_Minion', label: 'avatarPanel.class.Skeleton_Minion' },
  { value: 'Mannequin', label: 'avatarPanel.class.Mannequin' },
];

export const ARCHETYPE_OPTIONS: AvatarOption[] = CHARACTER_CLASSES.map((c, i) => ({
  ...c,
  label: 'avatarPanel.archetype',
  letter: 'ABCDEFGHIJK'[i],
  cls: c.label,
}));

export const HEAD_OPTIONS: AvatarOption[] = CHARACTER_CLASSES.map((c, i) => ({
  ...c,
  label: 'avatarPanel.head',
  letter: 'ABCDEFGHIJK'[i],
  cls: c.label,
}));

const WITH_HOOD: AvatarOption = {
  value: 'Rogue_Hooded',
  label: 'avatarPanel.opt.WITH_HOOD.Rogue_Hooded',
};

export const TORSO_OPTIONS: AvatarOption[] = [
  ...CHARACTER_CLASSES.map((c, i) => ({
    ...c,
    label: 'avatarPanel.torso',
    letter: 'ABCDEFGHIJK'[i],
    cls: c.label,
  })),
  WITH_HOOD,
];

export const PANTS_OPTIONS: AvatarOption[] = [
  ...CHARACTER_CLASSES.map((c, i) => ({
    ...c,
    label: 'avatarPanel.pants',
    letter: 'ABCDEFGHIJK'[i],
    cls: c.label,
  })),
  { value: 'Rogue_Hooded', label: 'avatarPanel.opt.PANTS_OPTIONS.Rogue_Hooded' },
];

export const HAIR_OPTIONS: AvatarOption[] = [
  { value: 'default', label: 'avatarPanel.opt.HAIR_OPTIONS.default' },
  { value: 'mage', label: 'avatarPanel.opt.HAIR_OPTIONS.mage' },
  { value: 'ranger', label: 'avatarPanel.opt.HAIR_OPTIONS.ranger' },
  { value: 'knight', label: 'avatarPanel.opt.HAIR_OPTIONS.knight' },
  { value: 'rogue', label: 'avatarPanel.opt.HAIR_OPTIONS.rogue' },
  { value: 'none', label: 'avatarPanel.opt.HAIR_OPTIONS.none' },
];

export const BEARD_OPTIONS: AvatarOption[] = [
  { value: 'none', label: 'avatarPanel.opt.BEARD_OPTIONS.none' },
  { value: 'long', label: 'avatarPanel.opt.BEARD_OPTIONS.long' },
  { value: 'short', label: 'avatarPanel.opt.BEARD_OPTIONS.short' },
  { value: 'mask', label: 'avatarPanel.opt.BEARD_OPTIONS.mask' },
];

/**
 * Subset of character classes that own a distinct 3D footwear mesh below `cutoffY = 0.15`.
 * Classes sharing the same geometry/UVs (`Ranger`, `Rogue`, `Skeleton_Rogue`, `Skeleton_Minion`)
 * and the `sneakers` alias are omitted to avoid duplicate visual options in the selector.
 */
const UNIQUE_SHOE_CLASSES: AvatarOption[] = CHARACTER_CLASSES.filter(c =>
  ['Knight', 'Barbarian', 'Mage', 'Skeleton_Warrior', 'Skeleton_Mage', 'Mannequin'].includes(
    c.value,
  ),
);

export const SHOES_OPTIONS: AvatarOption[] = UNIQUE_SHOE_CLASSES.map((c, i) => ({
  ...c,
  label: 'avatarPanel.shoes',
  letter: 'ABCDEF'[i],
  cls: c.label,
}));

export const BACK_OPTIONS: AvatarOption[] = [
  { value: 'none', label: 'avatarPanel.opt.BACK_OPTIONS.none' },
  { value: 'cape', label: 'avatarPanel.opt.BACK_OPTIONS.cape' },
  { value: 'backpack', label: 'avatarPanel.opt.BACK_OPTIONS.backpack' },
  { value: 'keyboard_back', label: 'avatarPanel.opt.BACK_OPTIONS.keyboard_back' },
  { value: 'giant_usb', label: 'avatarPanel.opt.BACK_OPTIONS.giant_usb' },
  { value: 'guitar', label: 'avatarPanel.opt.BACK_OPTIONS.guitar' },
  { value: 'shield_badge.gltf', label: 'avatarPanel.opt.BACK_OPTIONS.shield_badge_gltf' },
  {
    value: 'shield_badge_color.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.shield_badge_color_gltf',
  },
  { value: 'shield_round.gltf', label: 'avatarPanel.opt.BACK_OPTIONS.shield_round_gltf' },
  {
    value: 'shield_round_barbarian.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.shield_round_barbarian_gltf',
  },
  {
    value: 'shield_round_color.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.shield_round_color_gltf',
  },
  { value: 'shield_spikes.gltf', label: 'avatarPanel.opt.BACK_OPTIONS.shield_spikes_gltf' },
  {
    value: 'shield_spikes_color.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.shield_spikes_color_gltf',
  },
  { value: 'shield_square.gltf', label: 'avatarPanel.opt.BACK_OPTIONS.shield_square_gltf' },
  {
    value: 'shield_square_color.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.shield_square_color_gltf',
  },
  {
    value: 'Skeleton_Shield_Large_A.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.Skeleton_Shield_Large_A_gltf',
  },
  {
    value: 'Skeleton_Shield_Large_B.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.Skeleton_Shield_Large_B_gltf',
  },
  {
    value: 'Skeleton_Shield_Small_A.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.Skeleton_Shield_Small_A_gltf',
  },
  {
    value: 'Skeleton_Shield_Small_B.gltf',
    label: 'avatarPanel.opt.BACK_OPTIONS.Skeleton_Shield_Small_B_gltf',
  },
];

export const HEAD_ITEM_OPTIONS: AvatarOption[] = [
  { value: 'none', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.none' },
  { value: 'headphones', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.headphones' },
  { value: 'propeller_hat', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.propeller_hat' },
  { value: 'saiyan_scouter', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.saiyan_scouter' },
  { value: 'gamer_glasses', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.gamer_glasses' },
  { value: 'bear_hat', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.bear_hat' },
  { value: 'helmet', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.helmet' },
  { value: 'skel_helmet', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.skel_helmet' },
  { value: 'skel_mage_hat', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.skel_mage_hat' },
  { value: 'skel_hood', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.skel_hood' },
  { value: 'star_orbit', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.star_orbit' },
  { value: 'flower_antennae', label: 'avatarPanel.opt.HEAD_ITEM_OPTIONS.flower_antennae' },
];

export const PET_OPTIONS: AvatarOption[] = [
  { value: 'none', label: 'avatarPanel.opt.PET_OPTIONS.none' },
  { value: 'ovni', label: 'avatarPanel.opt.PET_OPTIONS.ovni' },
  { value: 'drone', label: 'avatarPanel.opt.PET_OPTIONS.drone' },
  { value: 'owl', label: 'avatarPanel.opt.PET_OPTIONS.owl' },
  { value: 'bat', label: 'avatarPanel.opt.PET_OPTIONS.bat' },
  { value: 'ghost', label: 'avatarPanel.opt.PET_OPTIONS.ghost' },
  { value: 'demon', label: 'avatarPanel.opt.PET_OPTIONS.demon' },
  { value: 'alpaking', label: 'avatarPanel.opt.PET_OPTIONS.alpaking' },
  { value: 'dragon', label: 'avatarPanel.opt.PET_OPTIONS.dragon' },
  { value: 'chicken', label: 'avatarPanel.opt.PET_OPTIONS.chicken' },
  { value: 'fox', label: 'avatarPanel.opt.PET_OPTIONS.fox' },
  { value: 'robot', label: 'avatarPanel.opt.PET_OPTIONS.robot' },
  { value: 'alien', label: 'avatarPanel.opt.PET_OPTIONS.alien' },
  { value: 'cactoro', label: 'avatarPanel.opt.PET_OPTIONS.cactoro' },
  { value: 'demon_walk', label: 'avatarPanel.opt.PET_OPTIONS.demon_walk' },
  { value: 'ninja', label: 'avatarPanel.opt.PET_OPTIONS.ninja' },
  { value: 'penguin', label: 'avatarPanel.opt.PET_OPTIONS.penguin' },
  { value: 'robot_v2', label: 'avatarPanel.opt.PET_OPTIONS.robot_v2' },
  { value: 'snowman', label: 'avatarPanel.opt.PET_OPTIONS.snowman' },
  { value: 'yeti', label: 'avatarPanel.opt.PET_OPTIONS.yeti' },
  { value: 'zombie', label: 'avatarPanel.opt.PET_OPTIONS.zombie' },
];

const HAND_BASE: AvatarOption[] = [
  { value: 'none', label: 'avatarPanel.opt.HAND_BASE.none' },
  { value: 'mouse_gamer', label: 'avatarPanel.opt.HAND_BASE.mouse_gamer' },
  { value: 'rubber_duck', label: 'avatarPanel.opt.HAND_BASE.rubber_duck' },
  { value: 'mate_argentino', label: 'avatarPanel.opt.HAND_BASE.mate_argentino' },
  { value: 'energy_can', label: 'avatarPanel.opt.HAND_BASE.energy_can' },
  { value: 'pokeball', label: 'avatarPanel.opt.HAND_BASE.pokeball' },
  { value: 'keyboard_gamer', label: 'avatarPanel.opt.HAND_BASE.keyboard_gamer' },
];

const HAND_WEAPONS: AvatarOption[] = [
  { value: 'sword_1handed.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.sword_1handed_gltf' },
  { value: 'sword_2handed.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.sword_2handed_gltf' },
  { value: 'axe_1handed.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.axe_1handed_gltf' },
  { value: 'axe_2handed.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.axe_2handed_gltf' },
  { value: 'dagger.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.dagger_gltf' },
  { value: 'staff.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.staff_gltf' },
  { value: 'wand.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.wand_gltf' },
  { value: 'bow_withString.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.bow_withString_gltf' },
  { value: 'crossbow_1handed.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.crossbow_1handed_gltf' },
  { value: 'Skeleton_Blade.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.Skeleton_Blade_gltf' },
  { value: 'Skeleton_Axe.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.Skeleton_Axe_gltf' },
  { value: 'Skeleton_Staff.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.Skeleton_Staff_gltf' },
  { value: 'Skeleton_Crossbow.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.Skeleton_Crossbow_gltf' },
  { value: 'mug_full.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.mug_full_gltf' },
  { value: 'mug_empty.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.mug_empty_gltf' },
  { value: 'smokebomb.gltf', label: 'avatarPanel.opt.HAND_WEAPONS.smokebomb_gltf' },
  {
    value: 'puzzlecube_complete.gltf',
    label: 'avatarPanel.opt.HAND_WEAPONS.puzzlecube_complete_gltf',
  },
];

export const HAND_RIGHT_OPTIONS: AvatarOption[] = [...HAND_BASE, ...HAND_WEAPONS];
export const HAND_LEFT_OPTIONS: AvatarOption[] = [...HAND_BASE, ...HAND_WEAPONS];

export interface ColorSwatch {
  hex: string;
  /**
   * Colour the swatch shows when it is not the stored value. `hex` is what the editor saves, so
   * "original" stays `#ffffff` (no tint over the model's texture) even though the hair and beard it
   * leaves untouched are black.
   */
  swatch?: string;
  /** Dictionary key of the colour name. */
  name: string;
}

export const HAIR_COLORS: ColorSwatch[] = [
  { hex: '#ffffff', swatch: '#1E1726', name: 'avatarPanel.color.original' },
  { hex: '#1E1726', name: 'avatarPanel.color.black' },
  { hex: '#6B4226', name: 'avatarPanel.color.brown' },
  { hex: '#E6C27A', name: 'avatarPanel.color.blond' },
  { hex: '#C2502A', name: 'avatarPanel.color.redhead' },
  { hex: '#CFCAD6', name: 'avatarPanel.color.gray' },
];

export const SHOES_COLORS: ColorSwatch[] = [
  { hex: '#ffffff', name: 'avatarPanel.color.white' },
  { hex: '#18181b', name: 'avatarPanel.color.black' },
  { hex: '#dc2626', name: 'avatarPanel.color.red' },
  { hex: '#2563eb', name: 'avatarPanel.color.blue' },
  { hex: '#16a34a', name: 'avatarPanel.color.green' },
  { hex: '#eab308', name: 'avatarPanel.color.yellow' },
];

export const BACKPACK_COLORS: ColorSwatch[] = [
  { hex: '#2563eb', name: 'avatarPanel.color.blue' },
  { hex: '#dc2626', name: 'avatarPanel.color.red' },
  { hex: '#1f2937', name: 'avatarPanel.color.black' },
  { hex: '#16a34a', name: 'avatarPanel.color.green' },
  { hex: '#7c3aed', name: 'avatarPanel.color.purple' },
  { hex: '#ea580c', name: 'avatarPanel.color.orange' },
];

export const STAR_COLORS: AvatarOption[] = [
  { value: 'yellow', label: 'avatarPanel.star.yellow' },
  { value: 'blue', label: 'avatarPanel.star.blue' },
  { value: 'green', label: 'avatarPanel.star.green' },
  { value: 'red', label: 'avatarPanel.star.red' },
];

/**
 * Label of an option in the active language.
 * @param i18n translation port, read in the active language
 * @param option the option
 * @returns its text
 */
export const avatarOptionLabel = (i18n: I18nPort, option: AvatarOption): string =>
  i18n.has(option.label)
    ? i18n.t(option.label, {
        letter: option.letter ?? '',
        class: option.cls ? i18n.t(option.cls) : '',
      })
    : option.label;
