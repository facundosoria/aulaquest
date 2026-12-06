# Archived Lava titan event assets

These superseded prototypes are not rendered or preloaded. Only the altar images in `v2/altar/` remain in use; the active event is the curtain in `../curtain/`. The V2 prototype was copied from the user-supplied `lava_titan_pack_v2.zip`. All 40 runtime PNGs retain their original bytes, RGBA channels, dimensions and pivots. Previews and the sample mascot are excluded from runtime. The earlier `finale/` assets are retained as the V1 source but are no longer rendered or preloaded.

## Alignment and lifecycle

- Titan canvas: 448 by 252, pivot [210, 226].
- Altar canvas: 264 by 192, pivot [132, 188].
- Surface effects: 480 by 160, alignment [240, 80]. This baseline coincides with the existing floor/lava line.
- The approved altar approach position is preserved: half the pet canvas plus a 16-source-pixel gap before the altar canvas.
- The titan emerges on the approach side of the altar, bringing its palm within reach of the pet. Its world pivot never travels sideways.
- Asset dimensions, pivots, layers, animation frame durations and seat anchors are read from the V2 manifest.
- The existing confirmation and delivery lifecycle remain responsible for submission. The cinematic starts after successful submission, uses the existing skip action, and is bypassed for reduced motion.

## Timeline

The runtime lasts 5740 ms. The altar activates first; surface waves precede emergence at 720 ms. Rise ends at 1640 ms, followed by hand extension. Boarding occupies the manifest interval 2260-2640 ms. A stable `hand_hold_01` is kept throughout that interval to avoid the supplied hold loop moving the palm underneath a boarding pet. Lift starts at 2840 ms, lowering at 3400 ms. The pet returns during 3820-4200 ms; sinking begins only at 4200 ms. The titan and its contact lip disappear by 5110 ms, followed by the final dissipating wave before the existing correction tour resumes.

## Source limitations

The pack explicitly reports reused/reordered V1 titan poses. This integration does not claim new hand-drawn in-between frames or fully fluid body motion.

`environment/contact_front_01.png` through `contact_front_04.png` contain a dark rectangular fill beneath the wave, reaching the bottom canvas edge. Rendering their full canvas would recreate the unwanted pool. CSS exposes only the irregular upper lip around the torso (`inset(0 22% 42% 22%)`), without modifying source pixels, stretching the artwork or adding an opaque backdrop. No old pool, eruption or smoke is used.

The optional hand overlay is not rendered: the pack does not provide pose-specific overlays for lift/lower, and a fixed overlay would misalign with the palm.

## Validation

All 40 production PNGs were checked against manifest dimensions, transparency and byte hashes. Timeline tests cover stable boarding, the return-before-sink boundary, cleanup and production-only sources. Integration tests cover single submission, failure, skipping, real pet positioning and reduced motion. Browser visual approval remains separate from those checks.
