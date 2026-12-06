# Approved Lava curtain transition

Source: user-supplied `lava_arcade_cortina_final_pack.zip` and `PROMPT_AGENTE_LAVA_ARCADE_FINAL.md`, with subsequent user-requested timing and navigation changes.

Only the 54 original PNGs and the manifest are used at runtime. Reference screenshots, mock results and preview videos are excluded. PNG hashes, binary alpha and the 406 by 248 source canvas remain unchanged.

## Current playback

The altar prefetches all frames during the questions. On confirmation the curtain starts while submission runs in parallel. All frames must load before the playback clock starts. The overlay is a direct child of the game viewport, independent of the translated world, with pixelated uniform cover and centered cropping.

The original entrance and full-cover interval are retained. From source time 1480 ms, the downward clearing phase plays at twice its original speed. Playback ends at 1970 ms when source time reaches 2460 ms; the unused transparent tail is omitted. The curtain never waits for delivery or grading and never holds the game behind opaque lava.

On completion, the existing delivery lifecycle starts the normal reverse camera tour once successful submission and actual outcomes are available. The tour reveals the question marks in order and shows the existing result sign at the end, exactly as the other worlds do. The curtain does not call `finishTour`, jump the camera to the start or mount a result sign under cover. If data is late, the curtain still clears on schedule and the scene remains visible until the normal tour can begin.

The approved pet position, altar interaction and preloading are retained. The titan event remains disabled. Skipping removes the curtain without resubmitting or restarting it. Reduced motion follows the existing instant-review path. A failed submission cancels the curtain and restores the existing retry flow. A missing image bypasses the visual effect. Completion, cancellation and destruction release the owned animation frame and image references and remove the overlay component.

## Verification

Tests cover source frame order, shortened exit timing, preloading, wall-time synchronization, fixed completion independent of grading, skip during loading/playback, load failure, single submission, reverse-tour restoration, late outcomes and reduced motion. Japan's finale tests guard the shared lifecycle.

PNG dimensions, hashes, binary alpha and uniform-cover geometry have been checked. Browser captures and visual approval remain pending because the saved browser permission policy blocks observation of the local app. Unit and static checks do not constitute that visual approval.
