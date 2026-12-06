/** Static Angular asset URLs, rooted under /assets like the other world kits (not API hosts). */
export const DESERT_DUEL_CLASSES = [
  'Ranger',
  'Rogue',
  'Knight',
  'Barbarian',
  'Mage',
  'Skeleton_Warrior',
  'Skeleton_Rogue',
] as const;

export const desertCharacterAsset = (name: (typeof DESERT_DUEL_CLASSES)[number]): string =>
  `/assets/harbor/character-v2/characters/gltf/${name}.glb`;

export const DESERT_DUEL_WEAPONS = [
  { path: '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/pirate/pistol.glb', scale: 0.65 },
  { path: '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/pirate/shotgun.glb', scale: 0.55 },
] as const;

export const DESERT_DUEL_CLIPS = {
  walking: '/assets/roadmap/world/characters/Rig_Medium_MovementBasic.glb',
  general: '/assets/roadmap/world/characters/Rig_Medium_General.glb',
} as const;

export const RAIL_TIME_CAR_ASSET =
  '/assets/roadmap/world-3d/Assets/Vehicles/Delorean-time-machine.glb';
