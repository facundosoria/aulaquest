# Victorian cemetery panels

Prepared from the project owner's `marco_preguntas.png` and `marco_resultados.png`
references using the built-in image editing tool. These are clean assets without
the scenery, labels and partial controls present in the references.

- `victorian-frame.png`: 499×240, opaque navy reading area and transparent exterior.
- `victorian-header.png`: 319×85, transparent exterior and a completely blank plaque.

`work/prepare_cemetery_panels.py` outside the repository crops the generated sheet,
reduces it with nearest-neighbor and normalizes its alpha. The frame uses
80/48/40/48 slices at a common scale. The skull plaque renders at its original
aspect ratio as one piece; it is not stretched through a border-image center.
Questions, evaluation, navigation and rewards remain existing Angular content.

The subsequently supplied ferryman pack is integrated separately in `../ferryman/`.

## Editing prompt

Clean and extract the approved Victorian cemetery pixel-art UI from these two
references. Preserve the same dark reddish wood, tarnished silver filigree, small
skulls, Gothic ornament and violet candles. NO redesign. Produce TWO complete
separated production assets on transparent background. TOP: one symmetrical
rectangular empty UI frame, about 2:1 aspect ratio, dark navy opaque completely
blank interior, generous reading area; dark wooden corners with small silver
skulls and delicate silver edging; violet candles confined to upper corners;
small restrained silver chains at sides. Keep outer corners and edge widths
coherent, simple repeating wooden edges suitable for 9-slice. Do not put a title
plaque in the top edge; it is a separate asset. BOTTOM: one detached, wide blank
Victorian title plaque, ratio about 5:1, silver scrollwork around a dark navy blank
center, the reference's distinctive central skull sitting ABOVE its top center
with silver bones/filigree. Fully visible, no clipping. Large transparent gap
between two assets. Remove ALL text, partial letters, buttons, portrait outlines,
scenery, tombs and background. No sample text or UI controls anywhere. Genuine
low-resolution 2D pixel art, crisp nearest-neighbor edges, moderate detail matching
references, no photorealism or smoothing. Keep enough empty dark space in title
plaque for runtime dynamic titles.
