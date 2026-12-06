import { ART, SceneArt } from '../scene-types';

/** The scene of the DESERT world (see its CREDITS.md in `pyramids/`). */
export const DESERT_SCENE: SceneArt = {
  key: 'DESERT',
  backdrop: '#ffe0c6',
  layers: [
    { image: `${ART}/pyramids/background/layer-1.png`, depth: 0.02 },
    { image: `${ART}/pyramids/background/layer-2.png`, depth: 0.04 },
    { image: `${ART}/pyramids/background/layer-3.png`, depth: 0.1 },
    { image: `${ART}/pyramids/background/layer-4.png`, depth: 0.2 },
    { image: `${ART}/pyramids/background/layer-5.png`, depth: 0.35 },
    { image: `${ART}/pyramids/background/layer-6.png`, depth: 0.6 },
    { image: `${ART}/pyramids/background/layer-7.png`, depth: 1 },
  ],
  characters: [4, 2, 4].map((frames, index) => ({
    idle: { image: `${ART}/pyramids/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/pyramids/portraits/npc-${index + 1}.png`,
  })),
  charactersFaceRight: false,
  // The Egyptian, for a student without a pet.
  player: {
    idle: { image: `${ART}/pyramids/characters/player-idle.png`, frames: 2 },
    walk: { image: `${ART}/pyramids/characters/player-walk.png`, frames: 4 },
  },
  // The 80 px frames at the scale of the 250 px background.
  spriteSize: 32,
  // A pet pixel is 3 background pixels of the 250 px desert: 24 × 3 × 100 / 250.
  petSize: 28.8,
  floor: 20,
  door: null,
  sign: {
    board: '#e2bc70',
    edge: '#6b4420',
    ink: '#3d2410',
    // Dark ink on a light board: the outline is the papyrus, not the dark border.
    outline: '#e2bc70',
    accent: '#12506a',
    accentInk: '#fff6e0',
    // The papyrus board and the gold ribbon of the pyramids, drawn with the desert's palette.
    art: {
      board: `${ART}/pyramids/panels/results_frame.png`,
      question: `${ART}/pyramids/panels/question_frame_v2.png`,
      questionRibbon: `${ART}/pyramids/panels/header_banner_v2.png`,
      resultsBoard: `${ART}/pyramids/panels/results_frame_v2.png`,
      resultsRibbon: `${ART}/pyramids/panels/results_banner_v2.png`,
      boardSlice: 12,
      ribbon: `${ART}/pyramids/panels/header_banner.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#10141c',
      ribbonOutline: '#ffffff',
    },
  },
  matchingBaseHeight: 16,
  props: {
    // One art pixel is 2 background pixels of the 250 px desert, as the desert's own grain: 100 / 250 × 2.
    pixel: 0.8,
    chestClosed: `${ART}/pyramids/props/obelisk-pending.png`,
    chestOpen: `${ART}/pyramids/props/obelisk-answered.png`,
    plank: `${ART}/pyramids/props/plank.png`,
    bottle: `${ART}/pyramids/props/bottle.png`,
    anchor: `${ART}/pyramids/props/anchor.png`,
    box: `${ART}/pyramids/props/matching-item.png`,
    barrel: `${ART}/pyramids/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 250 × 2.
    levelStep: 25.6,
    platformTop: `${ART}/pyramids/props/sand-platform-top.png`,
    platformFill: `${ART}/pyramids/props/sand-platform-fill.png`,
    platformTopLeft: `${ART}/pyramids/props/sand-platform-top.png`,
    platformTopRight: `${ART}/pyramids/props/sand-platform-top.png`,
    platformLeft: `${ART}/pyramids/props/sand-platform-fill.png`,
    platformRight: `${ART}/pyramids/props/sand-platform-fill.png`,
    ladder: `${ART}/pyramids/props/ladder.png`,
    ladderWidth: 14,
    // The quicksand: the sand of the desert in a pit, swirling, over a dark sand going down.
    pit: {
      surface: `${ART}/pyramids/props/pit-surface.png`,
      top: '#d28916',
      bottom: '#4e3d45',
      above: '#ffc292',
    },
  },
  finale: {
    image: `${ART}/pyramids/sphinx-event/sphinx_closed.png`,
    // The 64 px pyramid entrance at 2 background pixels per art pixel: 64 × 100 / 250 × 2.
    size: 51.2,
    // It stands on the sand, so nothing goes under it.
    sink: 0,
    // Ground level: the player walks onto the base and hands in at the door.
    deckLevel: 0,
    // The base starts at its left corner, and the player submits at the door, in the middle.
    deckFrom: 0,
    helmAt: 0.5,
  },
};
