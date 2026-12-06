import * as THREE from 'three';
import { roundHex } from '../domain/world-gen/hex-terrain-data';
import type { WorldLayout } from '../domain/world-gen/world-gen';

export interface OceanShore {
  texture: THREE.DataTexture;
  origin: THREE.Vector2;
  size: THREE.Vector2;
  distanceScale: number;
}

type ShoreLayout = Pick<WorldLayout, 'terrain' | 'tiles' | 'roads' | 'islets'>;

/** Rasterize hex land once, then a two-pass distance transform keeps large worlds inexpensive. */
export function buildOceanShore(
  layout: ShoreLayout | null,
  sx: number,
  sz: number,
): OceanShore | null {
  if (!layout) return null;
  const land = [
    ...(layout.terrain ? layout.terrain.cells.filter(c => c.surface !== 'water') : layout.tiles),
    ...layout.roads,
    ...layout.islets,
  ];
  if (!land.length) return null;
  const keys = new Set(land.map(p => `${p.q},${p.r}`));
  let minX = Infinity,
    minZ = Infinity,
    maxX = -Infinity,
    maxZ = -Infinity;
  for (const p of land) {
    const x = sx * (p.q + p.r / 2),
      z = sz * p.r;
    minX = Math.min(minX, x);
    maxX = Math.max(maxX, x);
    minZ = Math.min(minZ, z);
    maxZ = Math.max(maxZ, z);
  }
  const distanceScale = 20;
  const margin = distanceScale + sx;
  const origin = new THREE.Vector2(minX - margin, minZ - margin);
  const size = new THREE.Vector2(maxX - minX + margin * 2, maxZ - minZ + margin * 2);
  const width = Math.min(384, Math.max(16, Math.ceil(size.x / 0.65)));
  const height = Math.min(384, Math.max(16, Math.ceil(size.y / 0.65)));
  const dx = size.x / width,
    dz = size.y / height,
    diagonal = Math.hypot(dx, dz);
  const distances = new Float32Array(width * height).fill(distanceScale);
  const pixels = new Uint8Array(width * height * 4);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const r = (origin.y + (y + 0.5) * dz) / sz;
      const tile = roundHex((origin.x + (x + 0.5) * dx) / sx - r / 2, r);
      const i = y * width + x;
      const dry = keys.has(`${tile.q},${tile.r}`);
      if (dry) distances[i] = 0;
      pixels[i * 4 + 1] = dry ? 0 : 255;
      pixels[i * 4 + 3] = 255;
    }
  }
  // Preserve even a narrow outlying islet when a very large map requires coarse texels.
  for (const p of land) {
    const x = Math.min(width - 1, Math.max(0, Math.floor((sx * (p.q + p.r / 2) - origin.x) / dx)));
    const y = Math.min(height - 1, Math.max(0, Math.floor((sz * p.r - origin.y) / dz)));
    const i = y * width + x;
    distances[i] = 0;
    pixels[i * 4 + 1] = 0;
  }
  for (let y = 0; y < height; y++)
    for (let x = 0; x < width; x++) {
      const i = y * width + x;
      if (x) distances[i] = Math.min(distances[i], distances[i - 1] + dx);
      if (y) {
        distances[i] = Math.min(distances[i], distances[i - width] + dz);
        if (x) distances[i] = Math.min(distances[i], distances[i - width - 1] + diagonal);
        if (x + 1 < width)
          distances[i] = Math.min(distances[i], distances[i - width + 1] + diagonal);
      }
    }
  for (let y = height - 1; y >= 0; y--)
    for (let x = width - 1; x >= 0; x--) {
      const i = y * width + x;
      if (x + 1 < width) distances[i] = Math.min(distances[i], distances[i + 1] + dx);
      if (y + 1 < height) {
        distances[i] = Math.min(distances[i], distances[i + width] + dz);
        if (x) distances[i] = Math.min(distances[i], distances[i + width - 1] + diagonal);
        if (x + 1 < width)
          distances[i] = Math.min(distances[i], distances[i + width + 1] + diagonal);
      }
      pixels[i * 4] = Math.round(Math.min(1, distances[i] / distanceScale) * 255);
    }
  const texture = new THREE.DataTexture(pixels, width, height);
  texture.minFilter = THREE.LinearFilter;
  texture.magFilter = THREE.LinearFilter;
  texture.generateMipmaps = false;
  texture.needsUpdate = true;
  return { texture, origin, size, distanceScale };
}
