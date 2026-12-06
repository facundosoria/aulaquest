# Space rocket finale

Source: user-supplied `espacio_cohete_astronauta_pack_v1.zip` and `PROMPT_AGENTE_COHETE_ESPACIO.md`. Only the 35 production PNGs and their manifest are used. No preview or sample mascot is loaded. Original PNG pixels, dimensions, transparency and hashes are preserved.

## Scope and placement

The existing floor, layer-5, platform textures, panels, terrain definition, collisions and world bounds are unchanged. The legacy rocket image is replaced only in the SPACE finale rendering branch; its existing interaction point and ground level remain.

The rocket stands immediately left of the player's existing meeting point, and the astronaut waits left of the rocket. This keeps the crew separated, fits the existing end-of-level ground and leaves room on screen for the C turn without extending the map. Source scale stays uniform between 0.5 and 0.7. All rocket states use one flight-center transform: the initial center height compensates the difference between ground pivot [128,286] and rotation center [128,160], so liftoff never switches pivots.

## Sequence

The registered-delivery lifecycle starts the 5070 ms cinematic once. Assets preload while the player answers questions. The astronaut approaches and enters first, followed by the actual runtime pet. The pet's uniform boarding scale fits the aperture without changing its species or sprite. Both crew nodes stay alive but hidden once inside.

Opening uses the supplied blended intermediates in a quick 180 ms pass, as permitted by the prompt's artistic note. Closing starts at 1660 ms after the pet finishes boarding, avoiding the prompt's overlapping nominal 1570 ms close start. The door is shut before ignition at 2000 ms. The supplied front overlay is limited to the doorway area to avoid doubling the whole hull outline.

The rocket and flame share a transformed parent. The flame origin [48,8] attaches to the nozzle [128,270]. Smoke stays at the original ground emission point. Vertical launch begins at 2620 ms. The 3250-4150 ms arc follows the supplied C formula with continuous position and tangent speed at both joins. Exit accelerates smoothly to clear the viewport at a constant height. Trail particles retain the nozzle world coordinates at their individual birth times and fade over their own lifetime.

Completion and the existing skip action use the normal reverse correction tour, without duplicate submission. Reduced motion uses the existing direct-review path. No scores, answers, rewards or navigation routes are changed.

## Validation and limitations

Tests cover pivots, continuous trajectory joins, nozzle attachment, stationary trail emission, safe door timing, multiple heights, real flying/ground pets, single delivery, failure, skipping, reduced motion and frame cleanup. Existing Lava and Japan tests guard the shared lifecycle. The original Space assets are hash-checked separately to ensure the floor/UI were not overwritten.

Door intermediates are blended source images, not hand-drawn animation. Integrated screenshots and video remain pending because the saved browser policy blocks observation of localhost:4200. Unit tests and source previews are not a substitute for in-game visual approval.
