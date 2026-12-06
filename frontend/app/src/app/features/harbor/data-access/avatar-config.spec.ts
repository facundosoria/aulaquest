// @vitest-environment jsdom
import { describe, expect, it } from 'vitest';
import { MODULAR_CONFIG_KEY, readModularConfig, sanitizeModularConfig } from './avatar-config';
import { SHOES_OPTIONS, canonicalShoesStyle } from './avatar-options';

describe('sanitizeModularConfig', () => {
  it('falls back to Knight on unknown class', () => {
    expect(sanitizeModularConfig({ characterClass: 'Ninja' }).characterClass).toBe('Knight');
  });

  it('migrates Rogue_Hooded to Rogue keeping the torso', () => {
    const c = sanitizeModularConfig({ characterClass: 'Rogue_Hooded', headStyle: 'Rogue_Hooded' });
    expect(c.characterClass).toBe('Rogue');
    expect(c.headStyle).toBe('Rogue');
    expect(c.topStyle).toBe('Rogue_Hooded');
  });

  it('defaults missing beard to none and keeps explicit ones', () => {
    // Same as the city: the 'none' default is truthy and never replaced by class.
    expect(sanitizeModularConfig({ characterClass: 'Barbarian' }).beardStyle).toBe('none');
    expect(
      sanitizeModularConfig({ characterClass: 'Barbarian', beardStyle: 'long' }).beardStyle,
    ).toBe('long');
    expect(sanitizeModularConfig({ characterClass: 'Mage' }).beardStyle).toBe('none');
  });

  it('drops hand shields and swaps spellbooks for keyboards', () => {
    const c = sanitizeModularConfig({
      rightHandItem: 'shield_round.gltf',
      leftHandItem: 'spellbook_open',
    });
    expect(c.rightHandItem).toBe('none');
    expect(c.leftHandItem).toBe('keyboard_gamer');
  });

  it('treats corrupt storage as absent', () => {
    localStorage.setItem(MODULAR_CONFIG_KEY, '{invalid json');
    expect(readModularConfig()).toBeNull();
    localStorage.removeItem(MODULAR_CONFIG_KEY);
  });

  it('migrates legacy star orbits to id + color', () => {
    const c = sanitizeModularConfig({ headItem: 'star_orbit_blue' });
    expect(c.headItem).toBe('star_orbit');
    expect(c.starOrbitColor).toBe('blue');
  });

  it('defaults robot variant to A and keeps B', () => {
    expect(sanitizeModularConfig({}).robotVariant).toBe('A');
    expect(sanitizeModularConfig({ robotVariant: 'C' }).robotVariant).toBe('A');
    expect(sanitizeModularConfig({ robotVariant: 'B' }).robotVariant).toBe('B');
  });
});

describe('readModularConfig', () => {
  it('returns null when the student has no character yet', () => {
    localStorage.removeItem(MODULAR_CONFIG_KEY);
    expect(readModularConfig()).toBeNull();
  });

  it('sanitizes what the city saved', () => {
    localStorage.setItem(
      MODULAR_CONFIG_KEY,
      JSON.stringify({ characterClass: 'Mage', pet: 'owl' }),
    );
    const c = readModularConfig();
    expect(c?.characterClass).toBe('Mage');
    expect(c?.pet).toBe('owl');
    expect(c?.topStyle).toBe('Knight');
    localStorage.removeItem(MODULAR_CONFIG_KEY);
  });
});

describe('SHOES_OPTIONS and canonicalShoesStyle', () => {
  it('exposes only the 6 unique 3D footwear models', () => {
    expect(SHOES_OPTIONS.map(option => option.value)).toEqual([
      'Knight',
      'Barbarian',
      'Mage',
      'Skeleton_Warrior',
      'Skeleton_Mage',
      'Mannequin',
    ]);
  });

  it('maps shared and legacy shoe styles to their canonical 3D mesh option', () => {
    expect(canonicalShoesStyle(undefined)).toBe('Knight');
    expect(canonicalShoesStyle('Knight')).toBe('Knight');
    expect(canonicalShoesStyle('Barbarian')).toBe('Barbarian');
    expect(canonicalShoesStyle('Mage')).toBe('Mage');
    expect(canonicalShoesStyle('Ranger')).toBe('Mage');
    expect(canonicalShoesStyle('Rogue')).toBe('Mage');
    expect(canonicalShoesStyle('Rogue_Hooded')).toBe('Mage');
    expect(canonicalShoesStyle('sneakers')).toBe('Mage');
    expect(canonicalShoesStyle('Skeleton_Warrior')).toBe('Skeleton_Warrior');
    expect(canonicalShoesStyle('Skeleton_Rogue')).toBe('Skeleton_Warrior');
    expect(canonicalShoesStyle('Skeleton_Mage')).toBe('Skeleton_Mage');
    expect(canonicalShoesStyle('Skeleton_Minion')).toBe('Skeleton_Mage');
    expect(canonicalShoesStyle('Mannequin')).toBe('Mannequin');
  });
});
