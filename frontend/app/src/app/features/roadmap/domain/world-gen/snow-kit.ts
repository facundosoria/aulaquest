import { G } from './auto-tiler';

const DIR = `${G}/decoration/snow`;
/** User-supplied Hielo structures; lowercase filenames support case-sensitive hosting. */
export const SNOW_KIT = {
  annex: `${DIR}/anexo_hielo.glb`,
  tower: `${DIR}/desafio_hielo.glb`,
  castle: `${DIR}/fortaleza_hielo.glb`,
} as const;
