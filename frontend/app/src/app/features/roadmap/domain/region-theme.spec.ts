import { describe, expect, it } from 'vitest';

import type { Biome } from '../data-access/roadmap/biomes';
import { NODE_TYPES, type NodeType } from '../data-access/roadmap/roadmap.models';
import { BIOME_LABEL } from '../ui/labels';
import { isLandmarkType, nodeGlyphOf, regionThemeOf, type RegionAccent } from './region-theme';

/** Every biome the backend stores, taken from the editor's own catalog so a new one is covered. */
const BIOMES = Object.keys(BIOME_LABEL) as Biome[];

/** Accents that map to theme tokens; `danger` is deliberately absent (red means a real error). */
const ACCENTS: readonly RegionAccent[] = [
  'primary',
  'secondary',
  'success',
  'gold',
  'warning',
  'neutral',
];

const NEUTRAL_ICON = '🗺️';
const FALLBACK_GLYPH = 'map';

// Region identity on the learning map: each unit is drawn as a region whose icon and accent come
// only from its stored biome. If this mapping drifts, the teacher sees a unit with the wrong icon
// on the map and another one in the list editor, or a region tinted red as if it were an error.
describe('regionThemeOf', () => {
  // Rule: every stored biome has its own icon, the same one the list editor shows (BIOME_LABEL),
  // so a unit looks the same on the map and in the editor (region-theme.ts doc comment).
  // Given every biome in the editor catalog
  // When its region theme is resolved
  // Then the icon matches BIOME_LABEL and is never the neutral map icon
  it('gives every known biome the same icon the list editor uses', () => {
    expect(BIOMES.length).toBeGreaterThan(0);
    for (const biome of BIOMES) {
      const theme = regionThemeOf(biome);
      expect(theme.icon, biome).toBe(BIOME_LABEL[biome].icon);
      expect(theme.icon, biome).not.toBe(NEUTRAL_ICON);
    }
  });

  // Rule: accents map to theme tokens and red stays reserved for real errors (RegionAccent doc).
  // Given every biome in the editor catalog
  // When its accent is read
  // Then it is one of the token-backed accents and never a danger colour
  it('tints every biome with a theme accent and never with the danger colour', () => {
    for (const biome of BIOMES) {
      const { accent } = regionThemeOf(biome);
      expect(ACCENTS, biome).toContain(accent);
      expect(accent as string).not.toBe('danger');
    }
  });

  // Rule: a region without a biome is still a place on the map, just untinted (NEUTRAL theme).
  // Given a unit whose biome is missing
  // When its region theme is resolved
  // Then it gets the neutral map icon and the neutral accent
  it('falls back to the neutral theme when the unit has no biome', () => {
    expect(regionThemeOf(undefined)).toEqual({ icon: NEUTRAL_ICON, accent: 'neutral' });
  });

  // Rule: a region without a biome gets the neutral theme, and a blank biome is no biome
  // (regionThemeOf doc: «a missing or blank biome … falls back to the neutral theme»).
  // Given a unit whose stored biome is an empty or blank string (what a cleared select leaves)
  // When its region theme is resolved
  // Then it gets the neutral map icon and accent, never an empty string without icon or accent
  it('falls back to the neutral theme when the stored biome is an empty string', () => {
    for (const blank of ['', ' ']) {
      expect(regionThemeOf(blank as Biome), JSON.stringify(blank)).toEqual({
        icon: NEUTRAL_ICON,
        accent: 'neutral',
      });
    }
  });

  // Rule: only the backend names are themed; other spellings are unknown, not guessed.
  // Given 3D world biome ids ('meadow', 'lava') and a wrong-case backend name ('forest')
  // When their region theme is resolved
  // Then they all get the neutral theme instead of a broken or borrowed one
  it('treats biome ids it does not know, including other casings, as neutral', () => {
    for (const unknown of ['meadow', 'lava', 'forest', 'PIRATE']) {
      expect(regionThemeOf(unknown as Biome), unknown).toEqual({
        icon: NEUTRAL_ICON,
        accent: 'neutral',
      });
    }
    // 'pirate' is the one lower-case backend name (PIRATE_ISLAND) and must still be themed.
    expect(regionThemeOf('pirate').icon).toBe(BIOME_LABEL.pirate.icon);
  });

  // Rule: an unknown biome falls back to the neutral theme; only own keys of the theme table count
  // (regionThemeOf doc).
  // Given biome strings that collide with Object.prototype keys ('constructor', '__proto__', …)
  // When their region theme is resolved
  // Then they get the neutral theme instead of the prototype member behind that key
  it('falls back to the neutral theme for biome strings such as "constructor" or "__proto__"', () => {
    for (const key of ['constructor', '__proto__', 'toString', 'hasOwnProperty']) {
      expect(regionThemeOf(key as Biome), key).toEqual({ icon: NEUTRAL_ICON, accent: 'neutral' });
    }
  });
});

// Card glyphs: the only visual cue of a node's type on a compact card. A missing or duplicated
// glyph makes a theory reading look like a challenge on the teacher's map.
describe('nodeGlyphOf', () => {
  // Rule: the stored type alone decides the glyph (region-theme.ts doc comment).
  // Given every node type of the catalog (NODE_TYPES)
  // When its glyph is resolved
  // Then each type has its own glyph, distinct from the others and from the fallback
  it('gives every node type its own glyph', () => {
    const glyphs = NODE_TYPES.map(type => nodeGlyphOf(type));

    expect(new Set(glyphs).size).toBe(NODE_TYPES.length);
    for (const glyph of glyphs) {
      expect(glyph).toBeTruthy();
      expect(glyph).not.toBe(FALLBACK_GLYPH);
    }
  });

  // Rule: a card never stays blank, even when its type is missing or comes from a newer backend.
  // Given a node without a type and one with a type the front does not know
  // When their glyph is resolved
  // Then both get the neutral fallback glyph
  it('falls back to a neutral glyph for a missing or unknown type', () => {
    expect(nodeGlyphOf(undefined)).toBe(FALLBACK_GLYPH);
    expect(nodeGlyphOf('start' as NodeType)).toBe(FALLBACK_GLYPH);
  });
});

// Landmarks stay visible when a region is summarised (editor doc, «What the map shows»), so the
// teacher always sees where a unit's boss or milestone is without expanding it.
describe('isLandmarkType', () => {
  // Rule: only boss and milestone are landmarks of a region (region-theme.ts).
  // Given every node type of the catalog plus a missing type
  // When each one is checked
  // Then exactly boss and milestone are landmarks
  it('marks only boss and milestone as landmarks', () => {
    const landmarks = NODE_TYPES.filter(type => isLandmarkType(type));

    expect([...landmarks].sort()).toEqual(['boss', 'milestone']);
    expect(isLandmarkType(undefined)).toBe(false);
  });
});
