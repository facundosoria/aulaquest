import { describe, expect, it } from 'vitest';

import { layerRenderWindow } from './walkway-render-window';

describe('parallax render window', () => {
  const width = 1280;
  const reach = 520;
  const fullWidth = 100_522;

  it('bounds a long background independently of the length of the level', () => {
    const layer = layerRenderWindow(42_450, width, fullWidth, reach);
    expect(layer.width).toBeLessThanOrEqual(2 * width + reach + 2);
    expect(layer.width).toBeLessThan(fullWidth / 20);
  });

  it('keeps the original texture phase and covers the viewport across window boundaries', () => {
    for (const camera of [-520, -100, 0, 1279.75, 1280, 1280.25, 62_345.25, 98_720]) {
      const layer = layerRenderWindow(camera, width, fullWidth, reach);
      const left = layer.left + layer.translate;
      expect(left).toBeLessThanOrEqual(0);
      expect(left + layer.width).toBeGreaterThanOrEqual(width);
      // Background origin in screen coordinates is unchanged, including fractional motion.
      expect(left + layer.backgroundPosition).toBeCloseTo(-camera, 8);
    }
  });

  it('retains finite shoreline edges instead of extending grass over the water', () => {
    for (const camera of [0, 600, 1200, 1800, 2400]) {
      const coast = 2200;
      const layer = layerRenderWindow(camera, width, coast + reach, reach);
      if (layer.width > 0) {
        expect(layer.left + layer.translate + layer.width).toBe(coast - camera);
      } else {
        expect(camera).toBeGreaterThanOrEqual(coast);
      }
    }
  });

  it('does not resize or rephase the texture for every frame within a window', () => {
    const first = layerRenderWindow(1500, width, fullWidth, reach);
    const next = layerRenderWindow(1500.25, width, fullWidth, reach);
    expect(first.width).toBe(next.width);
    expect(first.backgroundPosition).toBe(next.backgroundPosition);
    expect(first.translate - next.translate).toBeCloseTo(0.25, 8);
  });

  it('keeps integer texture offsets when a responsive viewport has fractional dimensions', () => {
    const layer = layerRenderWindow(1500, 639.7, fullWidth, reach);
    expect(Number.isInteger(layer.translate)).toBe(true);
    expect(Number.isInteger(layer.backgroundPosition)).toBe(true);
  });
});
