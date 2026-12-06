import { G } from './auto-tiler';

const DIR = `${G}/decoration/lava`;
/** User-supplied Lava structures; filenames are normalized for case-sensitive hosting. */
export const LAVA_KIT = {
  annex: `${DIR}/anexos_lava.glb`,
  tower: `${DIR}/desafio_lava.glb`,
  castle: `${DIR}/fortaleza_lava.glb`,
} as const;
