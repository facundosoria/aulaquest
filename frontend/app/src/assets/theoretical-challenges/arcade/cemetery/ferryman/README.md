# Victorian ghost ferryman

Prepared from the project owner's `cementerio_barquero_victoriano (1).zip`.
The archive explicitly identifies its event images as nontransparent references,
not runtime sprites. The built-in image editing tool reconstructed separate assets
from those references while preserving the hood, blue lantern, purple robe, wooden
boat, dock and bronze bell. `work/prepare_cemetery_ferryman.py` outside the repository
crops and normalizes them with nearest-neighbor. Geometry and alpha ranges are in
`manifest.json`. Transparent exterior pixels are retained; water is an opaque tile.

The boat has a 256×160 canvas with waterline pivot (128,156), dock 128×80 with deck
pivot (77,44), and bell 64×112 with ground pivot (32,112). The hanging bell and its
fixed post are separate, matching canvases. Fog keeps continuous alpha.
`bell.wav` is a quiet 0.8-second additive-synthesis bell, created locally by the
processing script; no network sound or additional audio service is involved.

## Sequence

3800ms, only after the existing delivery has registered successfully:

- 0–400ms: ring the bell.
- 400–1300ms: boat approaches from the right through mist.
- 1300–2100ms: translate the original pet sprite into the boat; no human boarding pose.
- 2100–3500ms: boat and pet depart together to the right, out to sea behind fog.
- 3500–3800ms: finish and release the existing correction camera.

The parent owns submission, single-submit guarding, errors, skip/Escape, reduced
motion, grading and rewards. The visual component has no service calls. The boat
and gunwale partially occlude the passenger. Scale is capped by available viewport
space. The boat and its front gunwale are mirrored together: the ferryman stands
on the right looking out to sea, leaving the passenger space beside the dock on
the left. The original pet faces right and keeps its existing appearance and size.
All runtime sprites render pixelated.

The foreground grass/soil ends at the same world coordinate where water begins.
The first fifth of the dock overlaps solid land and the remaining four fifths
span water; the deck pivot stays aligned with the player's existing ground level.
Both parent foreground and child water use the shared shoreline geometry helpers.

`outputs/cemetery-ferryman-preview.gif` is an independent sprite/timeline preview,
not a browser screenshot or end-to-end visual validation. The preview uses the
existing chicken sprite and cemetery backdrop for scale reference.

## Asset editing prompt

Extract/reconstruct five production sprites from these approved Victorian cemetery
game references, preserving faithfully the existing hooded spectral ferryman, dark
blue/purple tattered robe, small cyan eyes, hanging cyan-blue lantern, wooden curved
boat, bronze bell and aged wooden dock. Do not redesign or add characters. Genuine
coarse pixel art, side view, nearest-neighbor sharp edges. No text, no labels, no
borders, no background scenes, transparent alpha outside each sprite. Layout exactly
THREE HORIZONTAL ROWS with wide transparent gutters: ROW ONE: a SINGLE complete boat
WITH hooded ferryman, lantern, oar and curved stern, fully visible with margins,
occupying central portion of row, facing left; keep empty passenger area to the
RIGHT of the ferryman for a runtime nonhuman pet. NO pet included. ROW TWO: TWO
widely separated sprites: LEFT a short wooden dock platform with supporting pilings
(NO bell or pole attached); RIGHT the complete bronze hanging bell and its separate
wooden overhead post from reference, whole post visible. ROW THREE: TWO widely
separated sprites: LEFT a short seamless-looking strip of blue cemetery water with
small cyan ripples (just water, opaque rectangle allowed); RIGHT a low spectral
blue-gray fog bank with transparent soft edges. All five assets fully visible and
separate. Maintain reference proportions; no human passenger or rescue poses. Boat
must be single coherent complete sprite suitable for interpolated horizontal
movement. Dark front gunwale should allow runtime pet occlusion. Pixel art only,
moderate detail matching original world. Output generous transparent separation so
every asset can be cropped independently.
