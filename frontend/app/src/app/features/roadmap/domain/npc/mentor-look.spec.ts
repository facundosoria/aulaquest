import { describe, expect, it } from 'vitest';

import { WORLD_BIOMES } from '../world-gen/world-gen';
import { biomeAccessory, mentorAvatarConfig } from './mentor-look';

describe('Archibaldo, the guide of every course', () => {
  describe('mentorAvatarConfig', () => {
    it('is always the mage, with a long light-grey beard', () => {
      const config = mentorAvatarConfig();
      expect(config.characterClass).toBe('Mage');
      expect(config.headStyle).toBe('Mage');
      expect(config.topStyle).toBe('Mage');
      expect(config.beardStyle).toBe('long');
      expect(config.hairColor).toBe('#d4d4d8');
      expect(config.beardColor).toBe('#d4d4d8');
    });

    it('outside a world (the profile preview) carries no accessory', () => {
      const config = mentorAvatarConfig();
      expect(config.backItem).toBe('none');
      expect(config.headItem).toBe('none');
      expect(config.pet).toBe('none');
      expect(config.rightHandItem).toBe('none');
      expect(config.leftHandItem).toBe('none');
    });

    it('is the same mage in every biome: only the accessory changes', () => {
      const meadow = mentorAvatarConfig('meadow');
      for (const biome of WORLD_BIOMES) {
        const config = mentorAvatarConfig(biome);
        expect(config.characterClass, biome).toBe(meadow.characterClass);
        expect(config.beardStyle, biome).toBe(meadow.beardStyle);
        expect(config.hairColor, biome).toBe(meadow.hairColor);
      }
    });

    it('in a world adds the biome accessory: a mate in the meadow, a bear hat in the snow', () => {
      expect(mentorAvatarConfig('meadow').rightHandItem).toBe('mate_argentino');
      expect(mentorAvatarConfig('snow').headItem).toBe('bear_hat');
      // The left hand always keeps the book
      expect(mentorAvatarConfig('desert').leftHandItem).toBe('none');
    });
  });

  describe('biomeAccessory', () => {
    it('every biome gives the guide something of its own', () => {
      for (const biome of WORLD_BIOMES) {
        const { config, props } = biomeAccessory(biome);
        expect(Object.keys(config).length + props.length, biome).toBeGreaterThan(0);
      }
    });

    it('the pirate island gives a cutlass', () => {
      expect(biomeAccessory('pirate').props).toEqual(['cutlass']);
    });
  });
});
