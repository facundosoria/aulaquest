# Pixel zombie cop

Extracted from the maintainer's `Pixel Art Zombie Cop Sprite Sheet (1).png`.
Top row: four walking poses and idle 01. Bottom row: idle 02, two alerts and two reaches.

Each frame uses a 64x80 transparent canvas with the foot pivot at (32, 76). All source poses use
the same 0.18 scale and nearest-neighbor sampling. Low-alpha background residue is removed with
an alpha threshold of 128; no poses or colors are generated. Four empty rows below the feet are
compensated at render time. The other rescue artwork is unchanged.

`manifest.json` records the source cells, bounds, pivot and sampling settings.
