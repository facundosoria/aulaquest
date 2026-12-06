# Snow cablecar finale

Technical sprites prepared from the event reference in `nieve_teleferico_pack.zip`
with the built-in image editing tool. The concept sheet is not a runtime background.
Preparation script: `work/prepare_snow_cablecar.py` outside the repository.
Both cabin states have identical 128×160 canvases, alpha, shell and hanger; only
doorway rectangle (36,83)–(92,147) changes. Wheel axle and sway pivot are y=29/160.
Station is 128×160, avalanche 256×96. The hanging bell is separate from its post.
The existing locally synthesized arcade bell is reused. All images have real alpha
and use nearest-neighbor. Geometry and pivots are in `manifest.json`.

3900ms after successful delivery: arrival 350–1150ms, open doors, boarding
1300–2100ms, close at 2250ms, departure 2300–3550ms. Avalanche starts at 2200ms
behind the actors, with decorative particles and a 2px/540ms world-layer shake.
It never reaches the player's ground plane, has no collisions or damage, and does
not change the original pet sprite or its scale. Existing skip/Escape, reduced
motion, duplicate guarding, error recovery, correction camera, grades and rewards
remain with the parent. The visual component has no question or service calls.

`outputs/snow-cablecar-preview.gif` is an independent asset/movement preview,
not a browser capture or an end-to-end visual verification.

## Built-in image editing prompt

Extract/reconstruct only the indispensable technical sprites for this approved
snowy cable-car event, faithfully preserving its red rectangular gondola with dark
blue glass, gray hanger/wheels, snowy cream roof, and simple dark wooden snow-covered
station with golden hanging bell. No new visual style or redesign. Side view 2D
coarse pixel art matching this reference, crisp nearest neighbor, no scenery or
text. Layout FOUR distinct assets in TWO rows, with generous transparent gaps:
TOP LEFT one COMPLETE red gondola with CLOSED doors, no passenger, includes full
gray vertical hanger and wheels, no cable extending away from hanger; TOP RIGHT
the EXACT SAME gondola, identical position, outline, size and hanger, doors OPEN
and dark empty passenger compartment, no passenger. Both cabinas must be same scale
and geometry. BOTTOM LEFT a small snow-roofed wooden station post with crossbeam
and attached golden hanging bell, a small unlettered cable-car icon sign, grounded
base; no person, no cabin or cable. BOTTOM RIGHT a white/ice-blue avalanche cloud
bank, wide horizontal swelling pixel-art snow plume, isolated with transparent
edges and no mountain or background. All sprites entirely visible, on truly
transparent alpha outside objects. Keep the main glass/door opening as a simple
rectangular region so runtime original pet sprites can appear inside. No human
pose, no animal or mascot included, no instructions, labels, panels or frames.
No new colors beyond the reference. The snow plume is just a background effect,
not a scene. Make every asset complete and separated so it can be cropped.
