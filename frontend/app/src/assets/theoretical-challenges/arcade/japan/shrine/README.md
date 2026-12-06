# Japan shrine integration candidate

Source: user-provided japon_dragon_shrine_pack.zip and PROMPT_AGENTE.md.

The three UI panels are copied without pixel changes. The dragon sheet is divided into its 3 x 3 pose cells, then each visible pose is centered on a 600 x 360 transparent canvas with ground pivot (300, 340). Original crop pixels are preserved. Crops and anchors are recorded in manifest.json. Supporting drum, petals and cloud are rectangular crops of the supplied supporting sheet.

The cinematic uses the existing registered-delivery lifecycle: it starts only after submitted=true, can be skipped by the existing action or Escape, and reduced motion bypasses it. No grading API or response model is changed.

Status: integration candidate. Visual inspection of pose continuity, supporting-effect edges, narrow-screen legibility and in-game panel placement is still required. No claim of artist-approved animation continuity is made.
