import type { Island3dNode } from './archipelago-3d.models';

type IslandSpot = Pick<Island3dNode, 'x' | 'z'>;

/**
 * Calm water around the islands and piers, full swell on the open sea.
 * The factor only depends on the island positions, so it is pure and testable.
 */
export function waveCoastalFactor(x: number, z: number, islands: readonly IslandSpot[]): number {
  if (islands.length === 0) return 1.0;
  let minIslandDist = 999;
  for (const island of islands) {
    const distance = Math.hypot(x - island.x, z - island.z);
    if (distance < minIslandDist) minIslandDist = distance;
  }
  // Near islands and piers (d < 4.8), completely calm waters (factor 0.08)
  // In open sea (d > 9.0), full natural undulation.
  const tDistance = Math.max(0, Math.min(1, (minIslandDist - 4.8) / 4.2));
  return 0.08 + 0.92 * (tDistance * tDistance * (3 - 2 * tDistance));
}

/** Height of the stylized sea at a point, without the horizontal displacement. */
export function waveHeight(
  x: number,
  z: number,
  t: number,
  islands: readonly IslandSpot[],
): number {
  const coastalFactor = waveCoastalFactor(x, z, islands);

  // 4 crossed multidirectional wave trains (organic and fluid surface)
  const psi1 = (-0.7 * x - 0.7 * z) * 0.72 - t * 1.25;
  const w1 = Math.sin(psi1);
  const psi2 = (0.8 * x - 0.6 * z) * 1.15 - t * 1.65;
  const w2 = Math.sin(psi2);
  const psi3 = (-0.3 * x + 0.95 * z) * 1.85 - t * 2.4;
  const w3 = Math.sin(psi3);
  const psi4 = (0.6 * x + 0.8 * z) * 2.9 - t * 3.2;
  const w4 = Math.sin(psi4);

  return (0.045 * w1 + 0.03 * w2 + 0.018 * w3 + 0.01 * w4) * coastalFactor;
}

export interface GerstnerWavePoint {
  x: number;
  y: number;
  z: number;
  normHeight: number;
}

/**
 * Gerstner wave with the same four trains as `waveHeight`, adding the subtle horizontal
 * displacement that avoids abrupt folds. `normHeight` is 0 in deep troughs and 1 at crests.
 */
export function gerstnerWave(
  origX: number,
  origZ: number,
  t: number,
  islands: readonly IslandSpot[],
): GerstnerWavePoint {
  const coastalFactor = waveCoastalFactor(origX, origZ, islands);

  // Fine and natural swell components without monstrous crests
  const d1x = -0.7,
    d1z = -0.7,
    k1 = 0.72,
    w1 = 1.25,
    a1 = 0.045 * coastalFactor;
  const d2x = 0.8,
    d2z = -0.6,
    k2 = 1.15,
    w2 = 1.65,
    a2 = 0.03 * coastalFactor;
  const d3x = -0.3,
    d3z = 0.95,
    k3 = 1.85,
    w3 = 2.4,
    a3 = 0.018 * coastalFactor;
  const d4x = 0.6,
    d4z = 0.8,
    k4 = 2.9,
    w4 = 3.2,
    a4 = 0.01 * coastalFactor;

  const psi1 = (d1x * origX + d1z * origZ) * k1 - t * w1;
  const psi2 = (d2x * origX + d2z * origZ) * k2 - t * w2;
  const psi3 = (d3x * origX + d3z * origZ) * k3 - t * w3;
  const psi4 = (d4x * origX + d4z * origZ) * k4 - t * w4;

  const sin1 = Math.sin(psi1),
    cos1 = Math.cos(psi1);
  const sin2 = Math.sin(psi2),
    cos2 = Math.cos(psi2);
  const sin3 = Math.sin(psi3),
    cos3 = Math.cos(psi3);
  const sin4 = Math.sin(psi4),
    cos4 = Math.cos(psi4);

  // Subtle horizontal displacement that avoids abrupt folds
  const q = 0.12;
  const dispX = -q * (d1x * a1 * cos1 + d2x * a2 * cos2 + d3x * a3 * cos3 + d4x * a4 * cos4);
  const dispZ = -q * (d1z * a1 * cos1 + d2z * a2 * cos2 + d3z * a3 * cos3 + d4z * a4 * cos4);

  const height = a1 * sin1 + a2 * sin2 + a3 * sin3 + a4 * sin4;

  // Normalized height (0 in deep troughs, 1 at crests)
  const normHeight = Math.max(0, Math.min(1, (height + 0.08) / 0.16));

  return {
    x: origX + dispX,
    y: height,
    z: origZ + dispZ,
    normHeight,
  };
}
