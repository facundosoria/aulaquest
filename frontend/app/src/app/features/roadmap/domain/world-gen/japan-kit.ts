/**
 * Feudal Japan biome catalog: which models play which roles in the generated world,
 * and how each model is fitted (scale, lift, origin offset) onto a hex tile (~2 units wide).
 * Centralizes asset transforms to maintain consistency between world generation and the 3D engine.
 */

import { G } from './auto-tiler';

export const JAPAN_DIR = `${G}/decoration/japan`;
const glb = (name: string): string => `${JAPAN_DIR}/${name}.glb`;
const gltf = (name: string): string => `${JAPAN_DIR}/${name}.gltf`;

export const JAPAN_KIT = {
  torii: glb('torii_gate'),
  pagoda: glb('pagoda'),
  vending: glb('vending_machine'),
  panda: glb('panda'),
  cityDistant: glb('city_distant'),
  apartment: glb('apartment'),

  tree: gltf('Tree_RedPlum'),
  lantern: gltf('StoneLantern'),
  danglo: gltf('Sweets_RiceDumpling_Spring'),
  house: gltf('House_4x5'),
  fence: gltf('Fence_Wood'),
  boxes: gltf('WoodenBox_Stack'),
  barrel: gltf('Barrel'),
  marketFlat: gltf('MarketStall_Table_Flat'),
  marketTiered: gltf('MarketStall_Table_Tiered'),

  decor: [
    gltf('Tree_RedPlum'),
    gltf('StoneLantern'),
    gltf('WoodenBox_Stack'),
    gltf('Barrel'),
    gltf('Fence_Wood'),
    gltf('MarketStall_Table_Flat'),
    gltf('Sweets_RiceDumpling_Spring'),
    glb('vending_machine'),
    `${G}/decoration/nature/rock_single_A.gltf`,
  ],
  annexes: [gltf('House_4x5'), gltf('MarketStall_Table_Flat'), gltf('MarketStall_Table_Tiered')],
} as const;

export interface JapanFit {
  /** Uniform scale multiplier */
  s: number;
  /** Vertical lift */
  lift: number;
  /** Origin offset adjustment for models with offset origins */
  childOffset?: { x: number; z: number };
}

export const JAPAN_FIT: Record<string, JapanFit> = {
  [JAPAN_KIT.torii]: { s: 3.2, lift: 0.22 },
  [JAPAN_KIT.pagoda]: { s: 0.00024, lift: 0.05, childOffset: { x: 20245, z: -5772 } },
  [JAPAN_KIT.tree]: { s: 0.4, lift: 0 },
  [JAPAN_KIT.lantern]: { s: 0.5, lift: 0 },
  [JAPAN_KIT.house]: { s: 0.3, lift: 0 },
  [JAPAN_KIT.marketFlat]: { s: 0.45, lift: 0 },
  [JAPAN_KIT.marketTiered]: { s: 0.45, lift: 0 },
  [JAPAN_KIT.boxes]: { s: 0.45, lift: 0 },
  [JAPAN_KIT.barrel]: { s: 0.45, lift: 0 },
  [JAPAN_KIT.fence]: { s: 0.45, lift: 0 },
  [JAPAN_KIT.danglo]: { s: 0.5, lift: 0 },
  [JAPAN_KIT.vending]: { s: 0.13, lift: 1.05, childOffset: { x: -7.646, z: -0.666 } },
  [JAPAN_KIT.panda]: { s: 0.0038, lift: 0 },
};

export function isJapanProp(model: string): boolean {
  return model.startsWith(JAPAN_DIR);
}

export function japanFitOf(model: string): JapanFit {
  return JAPAN_FIT[model] ?? { s: 1.0, lift: 0 };
}
