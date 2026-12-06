import { describe, expect, it } from 'vitest';
import { worldBackgroundAsset } from './world-background-assets';

describe('worldBackgroundAsset', () => {
  it('requests the selected room background for worlds that use one', () => {
    expect(worldBackgroundAsset('pirate', 'tabletop')).toBe(
      '/assets/roadmap/world/game_store_bg.jpg',
    );
    expect(worldBackgroundAsset('pirate', 'arcade')).toBe('/assets/roadmap/world/arcade_bg.jpg');
    expect(worldBackgroundAsset('space', 'tabletop')).toBe(
      '/assets/roadmap/world/game_store_bg.jpg',
    );
    expect(worldBackgroundAsset('space', 'arcade')).toBe('/assets/roadmap/world/arcade_bg.jpg');
    expect(worldBackgroundAsset('japan', 'tabletop')).toBe(
      '/assets/roadmap/world/game_store_bg.jpg',
    );
    expect(worldBackgroundAsset('japan', 'arcade')).toBe('/assets/roadmap/world/arcade_bg.jpg');
    expect(worldBackgroundAsset('zombie', 'tabletop')).toBe(
      '/assets/roadmap/world/game_store_bg.jpg',
    );
    expect(worldBackgroundAsset('zombie', 'arcade')).toBe('/assets/roadmap/world/arcade_bg.jpg');
    expect(worldBackgroundAsset('cyberpunk', 'tabletop')).toBe(
      '/assets/roadmap/world/game_store_bg.jpg',
    );
    expect(worldBackgroundAsset('cyberpunk', 'arcade')).toBe('/assets/roadmap/world/arcade_bg.jpg');
    expect(worldBackgroundAsset('meadow', 'tabletop')).toBe(
      '/assets/roadmap/world/game_store_bg.jpg',
    );
    expect(worldBackgroundAsset('desert', 'arcade')).toBe('/assets/roadmap/world/arcade_bg.jpg');
  });
});
