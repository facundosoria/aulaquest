# Cyberpunk holographic panels

Source: `cyberpunk_ui_option2_pack.zip`, supplied by the project owner.
No generated artwork. `work/prepare_cyberpunk_panels.py` outside the repository
extracts the existing corners, edge strips, headers and portrait enclosure using
nearest-neighbor resizing and a clean alpha threshold.

The two 144×144 frame atlases contain a 3×3 grid of 48px tiles. Both deliberately
share the unobstructed question edges: the results image includes baked-in buttons
and a circular decoration that must not stretch into the live results layout.
Question and results headers are extracted from their respective source images.
All contents, titles and actions remain live Angular controls.

CSS draws each frame with 48px slices and a uniform corner scale. The vertical and
horizontal edges tile rather than stretching the ornaments. The source's inner
navy tile stays opaque for readability over the city. The portrait enclosure is a
separate square behind the existing NPC sprite; neither is stretched with the body.
