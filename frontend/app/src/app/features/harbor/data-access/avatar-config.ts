/**
 * Modular 3D character configuration shared across 3D views (`/harbor` and `/roadmap`).
 *
 * Shared `localStorage` contract (`MODULAR_CONFIG_KEY` = `'modular_character_config'`):
 * - Stores only non-sensitive visual character appearance ids and 3D mesh tint colors
 *   (never authentication tokens, roles, or session state — compliant with AGENTS.md #10).
 * - `sanitizeModularConfig` normalizes legacy editor payloads into valid current options.
 */
import { DEFAULT_AVATAR_DANCE, sanitizeAvatarDance, type AvatarDanceId } from './avatar-dances';

export const MODULAR_CONFIG_KEY = 'modular_character_config';

export const VALID_CLASSES = [
  'Knight',
  'Barbarian',
  'Mage',
  'Ranger',
  'Rogue',
  'Skeleton_Warrior',
  'Skeleton_Mage',
  'Skeleton_Rogue',
  'Skeleton_Minion',
  'Mannequin',
] as const;

export type CharacterClass = (typeof VALID_CLASSES)[number];

export interface AvatarModularConfig {
  /** Saved with the global avatar: stable catalog id, shared across the student's courses. */
  danceId: AvatarDanceId;
  characterClass: string;
  headStyle: string;
  hairStyle: string;
  hairColor: string;
  beardStyle: string;
  beardColor: string;
  topStyle: string;
  pantsStyle: string;
  shoesStyle: string;
  shoesColor: string;
  showCape: boolean;
  backItem: string;
  backpackColor: string;
  guitarColor: string;
  headItem: string;
  starOrbitColor: string;
  chickenVariant: string;
  robotVariant: string;
  pet: string;
  rightHandItem: string;
  leftHandItem: string;
  showHelmet?: boolean;
  showHat?: boolean;
}

export type StoredModularConfig = Partial<Record<keyof AvatarModularConfig, unknown>>;

/* ui-review: domain 3D avatar mesh tint colors (in-game character data, not UI theme tokens) */
const DEFAULTS: AvatarModularConfig = {
  danceId: DEFAULT_AVATAR_DANCE,
  characterClass: 'Knight',
  headStyle: 'Knight',
  hairStyle: 'default',
  hairColor: '#ffffff',
  beardStyle: 'none',
  beardColor: '#ffffff',
  topStyle: 'Knight',
  pantsStyle: 'Knight',
  shoesStyle: 'Knight',
  shoesColor: '#ffffff',
  showCape: true,
  backItem: 'backpack',
  backpackColor: '#2563eb',
  guitarColor: 'A',
  headItem: 'headphones',
  starOrbitColor: 'yellow',
  chickenVariant: 'A',
  robotVariant: 'A',
  pet: 'drone',
  rightHandItem: 'mouse_gamer',
  leftHandItem: 'mate_argentino',
};

const text = (v: unknown, fb: string): string => (typeof v === 'string' && v.length > 0 ? v : fb);

/** Sanitizes a raw config (any editor version) into usable values. */
export function sanitizeModularConfig(
  raw: StoredModularConfig | null | undefined,
): AvatarModularConfig {
  const c: AvatarModularConfig = { ...DEFAULTS };
  if (raw && typeof raw === 'object') {
    for (const k of Object.keys(DEFAULTS) as (keyof AvatarModularConfig)[]) {
      const v = raw[k];
      if (v !== undefined && v !== null) (c[k] as unknown) = v;
    }
    if (raw.showHelmet !== undefined) c.showHelmet = raw.showHelmet === true;
    if (raw.showHat !== undefined) c.showHat = raw.showHat === true;
  }

  // Migration: retired hooded head → Rogue (keeps the torso when it was full-hooded).
  if (c.characterClass === 'Rogue_Hooded') {
    if (!raw?.topStyle) c.topStyle = 'Rogue_Hooded';
    c.characterClass = 'Rogue';
  }
  if (c.headStyle === 'Rogue_Hooded') c.headStyle = 'Rogue';
  if (!VALID_CLASSES.includes(c.characterClass as CharacterClass)) c.characterClass = 'Knight';
  if (!c.headStyle) c.headStyle = c.characterClass;
  if (!c.hairStyle) c.hairStyle = 'default';
  if (!c.beardStyle) {
    c.beardStyle =
      c.characterClass === 'Barbarian' ? 'long' : c.characterClass === 'Ranger' ? 'short' : 'none';
  }
  if (!c.topStyle) c.topStyle = c.characterClass;
  if (!c.pantsStyle) c.pantsStyle = c.characterClass;
  if (!c.shoesStyle) c.shoesStyle = c.characterClass;
  if (!c.shoesColor) c.shoesColor = '#ffffff';
  if (!c.hairColor) c.hairColor = '#ffffff';
  if (!c.beardColor) c.beardColor = '#ffffff';

  c.showCape ??= c.backItem === 'cape';
  if (!c.backItem) c.backItem = c.showCape ? 'cape' : 'backpack';
  // Quivers are now back badges.
  if (c.backItem === 'quiver' || c.backItem === 'Skeleton_Quiver.gltf')
    c.backItem = 'shield_badge.gltf';
  if (!c.backpackColor) c.backpackColor = '#2563eb';
  if (c.guitarColor !== 'A' && c.guitarColor !== 'B') c.guitarColor = 'A';
  if (c.chickenVariant !== 'A' && c.chickenVariant !== 'B') c.chickenVariant = 'A';
  if (c.robotVariant !== 'A' && c.robotVariant !== 'B') c.robotVariant = 'A';
  if (!c.headItem) {
    c.headItem = c.showHelmet === true ? 'helmet' : c.showHat === true ? 'bear_hat' : 'headphones';
  }
  // Migration: 4 orbit ids (one per color) → a single id + starOrbitColor.
  const legacy = /^star_orbit_(yellow|blue|green|red)$/.exec(String(c.headItem));
  if (legacy) {
    c.headItem = 'star_orbit';
    c.starOrbitColor = legacy[1];
  }
  if (!['yellow', 'blue', 'green', 'red'].includes(c.starOrbitColor)) c.starOrbitColor = 'yellow';
  if (c.headItem === 'mining_helmet') c.headItem = 'none';
  if (c.backItem === 'laptop_bag') c.backItem = 'backpack';
  if (['frog', 'dragonfly', 'salamander', 'dog', 'bull'].includes(c.pet)) c.pet = 'none';
  if (!c.pet) c.pet = 'drone';
  c.rightHandItem ??= 'mouse_gamer';
  c.leftHandItem ??= 'mate_argentino';
  // Shields are back-only now: drop them when held in hand.
  for (const field of ['rightHandItem', 'leftHandItem'] as const) {
    if (/shield/i.test(c[field])) c[field] = 'none';
  }
  if (c.rightHandItem.includes('spellbook')) c.rightHandItem = 'keyboard_gamer';
  if (c.leftHandItem.includes('spellbook')) c.leftHandItem = 'keyboard_gamer';

  c.danceId = sanitizeAvatarDance(c.danceId);
  c.characterClass = text(c.characterClass, 'Knight');
  return c;
}

/** Reads the config saved by the city; `null` when the student has no character yet. */
export function readModularConfig(): AvatarModularConfig | null {
  try {
    const raw = localStorage.getItem(MODULAR_CONFIG_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as StoredModularConfig;
    if (!parsed || typeof parsed !== 'object') return null;
    return sanitizeModularConfig(parsed);
  } catch {
    // Corrupt storage reads as absent: the page shows the explicit-empty path.
    return null;
  }
}
