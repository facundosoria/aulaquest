import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { buildClearing, CLEARING_TOP, updateClearing } from './clearing';
import { createMarbleTexture } from './marble';
import { buildMeadow, ISLAND } from './meadow';
import { fbm, valueNoise } from './noise';

describe('noise', () => {
  it('is deterministic and stays in range', () => {
    expect(valueNoise(3.3, 7.1)).toBe(valueNoise(3.3, 7.1));
    for (const [x, y] of [
      [0, 0],
      [12.5, -4.2],
      [-80, 33],
    ] as const) {
      expect(valueNoise(x, y)).toBeGreaterThanOrEqual(0);
      expect(valueNoise(x, y)).toBeLessThanOrEqual(1);
      expect(fbm(x, y)).toBeGreaterThanOrEqual(0);
    }
  });
});

describe('createMarbleTexture', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('gives no texture, and no error, where the canvas has no 2D context', () => {
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);

    expect(createMarbleTexture()).toBeNull();
  });

  it('paints a small texture where it can', () => {
    const putImageData = vi.fn();
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
      createImageData: (w: number, h: number) => ({ data: new Uint8ClampedArray(w * h * 4) }),
      putImageData,
    } as unknown as RenderingContext);

    const texture = createMarbleTexture();

    expect(texture?.image).toMatchObject({ width: 256, height: 128 });
    expect(texture?.colorSpace).toBe(THREE.SRGBColorSpace);
    expect(putImageData).toHaveBeenCalledTimes(1);
  });
});

describe('buildMeadow', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('gives nothing, and no error, when the hexagon kit cannot be loaded', async () => {
    vi.stubGlobal('fetch', () => Promise.reject(new Error('offline')));

    await expect(buildMeadow(() => false)).resolves.toBeNull();
    vi.unstubAllGlobals();
  });

  it('keeps the island around the podium and the list beside it', () => {
    // The pedestals reach x = -4.3 and the list stands up to x = 9.6.
    expect(ISLAND.cx - ISLAND.rx).toBeLessThan(-5);
    expect(ISLAND.cx + ISLAND.rx).toBeGreaterThan(9.6);
  });
});

describe('ceremony clearing', () => {
  it('keeps flag seams attached and restores still cloth with reduced motion', () => {
    const group = buildClearing();
    const cloth = group.children.find(child => child.name === 'ceremony-flag') as THREE.Mesh;
    updateClearing(group, 2);
    const positions = cloth.geometry.getAttribute('position');
    const rest = cloth.geometry.getAttribute('restPosition');
    let moving = false;
    for (let i = 0; i < positions.count; i++) {
      if (rest.getY(i) > 0.72) expect(Math.abs(positions.getZ(i))).toBeLessThan(0.00001);
      if (Math.abs(positions.getZ(i)) > 0.001) moving = true;
    }
    expect(moving).toBe(true);
    updateClearing(group, 0);
    for (let i = 0; i < positions.count; i++) expect(positions.getZ(i)).toBe(0);
  });
  it('supports all podium feet on a timber deck and leaves the entrance open', () => {
    const group = buildClearing();
    group.updateMatrixWorld(true);
    const deck = group.getObjectByName('ceremony-deck')!;
    const bounds = new THREE.Box3().setFromObject(deck);
    expect(bounds.max.y).toBeCloseTo(CLEARING_TOP);
    expect(bounds.min.x).toBeLessThan(-4.95);
    expect(bounds.max.x).toBeGreaterThan(4.95);
    expect(bounds.max.z).toBeGreaterThan(2.1);
  });
});
