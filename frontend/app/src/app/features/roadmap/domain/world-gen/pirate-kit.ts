import { G } from './auto-tiler';

const DIR = `${G}/decoration/pirate`;
/** User-supplied land buildings; ocean ships and tentacles keep their existing assets. */
export const PIRATE_KIT = {
  annex: `${DIR}/oficina_costera_tierra.glb`,
  tower: `${DIR}/torre_pirata_tierra.glb`,
  castle: `${DIR}/edificio_barco_jefe.glb`,
} as const;
