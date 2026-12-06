import { describe, expect, it } from 'vitest';
import { buildOceanShore, type OceanShore } from './ocean-shore';

function sample(shore: OceanShore, x: number, z: number): { distance: number; water: number } {
  const { data, width, height } = shore.texture.image;
  if (!data) throw new Error('Missing shore pixels');
  const px = Math.max(
    0,
    Math.min(width - 1, Math.floor(((x - shore.origin.x) / shore.size.x) * width)),
  );
  const pz = Math.max(
    0,
    Math.min(height - 1, Math.floor(((z - shore.origin.y) / shore.size.y) * height)),
  );
  const offset = (pz * width + px) * 4;
  return { distance: (data[offset] / 255) * shore.distanceScale, water: data[offset + 1] / 255 };
}

describe('ocean shoreline field', () => {
  it('measures shallow water from the actual hex coast instead of the island center', () => {
    const shore = buildOceanShore(
      { tiles: [{ q: 0, r: 0 }], roads: [], islets: [] },
      2,
      Math.sqrt(3),
    )!;
    expect(sample(shore, 0, 0).water).toBe(0);
    expect(sample(shore, 2.5, 0).water).toBe(1);
    expect(sample(shore, 2.5, 0).distance).toBeLessThan(3);
    expect(sample(shore, 16, 0).distance).toBeGreaterThan(12);
    shore.texture.dispose();
  });

  it('gives each separate island its own shallows while keeping the channel deep', () => {
    const shore = buildOceanShore(
      {
        tiles: [
          { q: 0, r: 0 },
          { q: 20, r: 0 },
        ],
        roads: [],
        islets: [],
      },
      2,
      Math.sqrt(3),
    )!;
    expect(sample(shore, 2.5, 0).distance).toBeLessThan(3);
    expect(sample(shore, 37.5, 0).distance).toBeLessThan(3);
    expect(sample(shore, 20, 0).distance).toBeGreaterThan(15);
    shore.texture.dispose();
  });

  it('works for translated long maps and caps its allocation', () => {
    const shore = buildOceanShore(
      {
        tiles: [
          { q: 400, r: -100 },
          { q: 1400, r: -100 },
        ],
        roads: [],
        islets: [],
      },
      2,
      Math.sqrt(3),
    )!;
    expect(sample(shore, 700, -100 * Math.sqrt(3)).water).toBe(0);
    expect(sample(shore, 2700, -100 * Math.sqrt(3)).water).toBe(0);
    expect(shore.texture.image.width).toBeLessThanOrEqual(384);
    expect(shore.texture.image.height).toBeLessThanOrEqual(384);
    shore.texture.dispose();
  });

  it('does not allocate an ocean mask without land', () => {
    expect(buildOceanShore(null, 2, Math.sqrt(3))).toBeNull();
    expect(buildOceanShore({ tiles: [], roads: [], islets: [] }, 2, Math.sqrt(3))).toBeNull();
  });
});
