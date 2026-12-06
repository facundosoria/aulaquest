# Project-supplied pirate buildings

These three GLBs were supplied by the project owner in the `Piratas` asset folder and copied unchanged. They are additions to the original Quaternius kit; `LICENSE.txt` describes that original kit, not these additions.

| File                         | World role                                       |
| ---------------------------- | ------------------------------------------------ |
| `torre_pirata_tierra.glb`    | Challenge tower (Pirate Gauntlet)                |
| `oficina_costera_tierra.glb` | Annex / reading building (Port Registry & Deeds) |
| `edificio_barco_jefe.glb`    | Final castle (Corsair Keep)                      |

All resources are embedded. At runtime, the existing static-building cache merges compatible meshes without changing geometry or PBR materials. `pirate-buildings.ts` normalizes their footprint, aligns their entrances with the paths and seats them on the hex terrain. Sea ships, tentacles and other original kit assets retain their existing loading and animation.

The final castle additionally uses the shared `final-castle-fit.ts` policy: it targets 7 units high while respecting a maximum width or depth of 6 units. Its broad ship silhouette reaches that width cap first, giving a final height of approximately 6.51 units without stretching the model. Its collider is measured after this adjustment.
