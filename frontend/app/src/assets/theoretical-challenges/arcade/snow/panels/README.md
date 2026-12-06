# Snow question and results panels

Source: the project owner's `nieve_teleferico_pack.zip`. Extracted from the supplied
PNGs without generated replacement panel artwork.

`ice-frame-9slice.png` is a 126×121 atlas: columns 39/48/39, rows 48/48/25. Fixed
corners and unobstructed strips exclude the baked-in portrait, answer area and
buttons. Results and delivery share the same edges for a consistent identity;
their title comes from the results PNG. This avoids stretching large decorative
trees or baked-in controls from that reference into a responsive form.

Headers are 373×88 and 429×98, with fixed end caps; portrait enclosure is 64×64.
The interior navy tile is opaque. Texts, questions and controls remain live Angular
content. Preparation uses nearest-neighbor in `work/prepare_snow_panels.py` outside
the repository. Runtime rendering stays pixelated.
