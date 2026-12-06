import { describe, expect, it } from 'vitest';
import { PET_GLB, pickAnimationClip } from './pet-catalog';

describe('pet catalog', () => {
  it('points every pet at a GLB file with a positive target size', () => {
    for (const pet of Object.values(PET_GLB)) {
      expect(pet.file).toMatch(/\.glb$/);
      expect(pet.targetSize).toBeGreaterThan(0);
    }
  });

  it('keeps the default drone entry', () => {
    expect(PET_GLB['drone']).toEqual({ file: 'Drone.glb', type: 'flying', targetSize: 0.32 });
  });
});

describe('pickAnimationClip', () => {
  it('picks walk + idle for ground pets', () => {
    expect(pickAnimationClip(['walk', 'idle', 'headlow_idle'], 'ground')).toEqual({
      walk: 'walk',
      idle: 'idle',
    });
  });

  it('keeps crawlers permanently grounded', () => {
    expect(pickAnimationClip(['crawl', 'idle'], 'ground')).toEqual({
      walk: 'crawl',
      idle: 'crawl',
    });
  });

  it('prefers non-fast idle clips for flying pets', () => {
    expect(pickAnimationClip(['flying_fast', 'flying_idle'], 'flying')).toBe('flying_idle');
  });

  it('returns null for clip-less flying lists', () => {
    expect(pickAnimationClip([], 'flying')).toBeNull();
  });
});
