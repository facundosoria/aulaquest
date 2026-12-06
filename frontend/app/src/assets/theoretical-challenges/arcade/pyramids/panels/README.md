# Desert panels

Original PNG files supplied by the project owner: `question_frame.png`,
`results_frame.png` and `header_banner.png`. Copied without modification.

The walkway uses the dark panel for questions and the papyrus panel for delivery
and results. CSS border-image slices preserve the corners as the content grows;
all three images use pixelated rendering. Other worlds retain their existing art.

## Question panel v2

`question_frame_v2.png` and `header_banner_v2.png` refine the supplied references
using the built-in image editing tool. The original files and the results art
remain available. The frame removes the competing central crest, simplifies
the side inscriptions, and pairs with a symmetrical, taller title plaque.

The generated sheet was cropped, reduced using nearest-neighbor, and given a
clean alpha threshold by `work/prepare_desert_panels_v2.py` outside the repository.
Runtime rendering stays pixelated. Text remains HTML for translations and zoom.

### Editing prompt

Edit the supplied Egyptian pixel-art game UI assets into a production asset sheet
with TWO distinct separated elements on transparent background, no text, no mockup.
Preserve exactly their golden sandstone material, muted turquoise inlays, cartoon
pixel-art look, moderate shading and dark charcoal reading area. Top element: a
complete rectangular question frame, about 900x430 proportion (2.1:1), thinner
quieter side columns with 3 sparse hieroglyphs each, restrained turquoise corner
inlays, plain clean top sandstone edge with NO central scarab or wings (the separate
plaque will occupy the top center), generous unbroken dark charcoal interior.
Bottom element: a detached symmetrical Egyptian rigid papyrus title plaque, about
480x100 proportion, higher and substantial with turquoise end bands, stepped
sandstone corners, small discreet Egyptian details at ends, completely blank
generous golden center for a runtime title. Leave large transparent space between
elements for cropping. Entire each element visible with no clipping. Crisp
nearest-neighbor pixel-art, no lettering, no characters, no new motif or modern UI.
These are subtle refinements of the references, not a redesign.

## Results panel v2

`results_frame_v2.png` (533 × 173) and `results_banner_v2.png` (609 × 80)
were refined from the supplied results frame and the question panel v2 references
with the built-in image editing tool. The processing script is
`work/prepare_desert_results_v2.py` outside the repository; it crops the two pieces,
reduces them with nearest-neighbor and cleans the alpha edge. They are consumed
by the Desert delivery and results panels. The question panel keeps its own assets.

The runtime frame uses 48/48/28/48 slices at a common scale, with tiled vertical
edges. The banner preserves its decorated ends and lets the blank middle stretch.
Titles, scores, grades, rewards and buttons remain live HTML.

### Results editing prompt

Refine the supplied Egyptian pixel-art UI assets for a game's final results panel,
preserving their exact golden sandstone, turquoise, restrained hieroglyphs and
cartoon pixel-art identity. Produce TWO separated complete UI assets on a
TRANSPARENT sheet, no lettering, no UI text, no characters. TOP: a symmetrical
complete rectangular results frame, approximate aspect ratio 2.2:1, clean warm
light papyrus interior, coherent stepped sandstone corners, sparse hieroglyphs
on side columns, turquoise corner inlays, consistent stone thickness, simple top
edge WITHOUT wings or central scarab (a separate title plaque will overlap it).
All edges and corners fully visible, no cropping. BOTTOM, separated by clear
transparent space: a complete wide ceremonial Egyptian title plaque approximate
ratio 5.5:1, warm papyrus center with ample blank text space, strong sandstone
stepped symmetrical ends and restrained turquoise inlays, slightly more monumental
than the supplied banner but the same visual language. No center ornaments or
wings taking text space. Sharp pixel-art with a regular coarse pixel grid,
nearest neighbor, no smoothing, no elaborate rendering or new palette. Design
the frame so its corners can stay fixed in a 9-slice layout and the blank edges
tile cleanly. This is a refinement of existing game art, not a new style.
