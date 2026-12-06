import { ART, SceneArt } from '../scene-types';

/** The scene of the LAVA world (see its CREDITS.md in `lava/`). */
export const LAVA_SCENE: SceneArt = {
  key: 'LAVA',
  backdrop: '#2f1f33',
  layers: [
    { image: `${ART}/lava/background/layer-1.png`, depth: 0.2 },
    { image: `${ART}/lava/background/layer-2.png`, depth: 0.5 },
    // The lava floor: it is the ground the actors stand on, so it moves with the world.
    { image: `${ART}/lava/background/layer-3.png`, depth: 1 },
  ],
  characters: [4, 6, 4, 6].map((frames, index) => ({
    idle: { image: `${ART}/lava/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/lava/portraits/npc-${index + 1}.png`,
    facesRight: index === 1,
  })),
  charactersFaceRight: false,
  player: {
    idle: { image: `${ART}/lava/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/lava/characters/player-walk.png`, frames: 12 },
  },
  // The 96 px frames at the scale of the 240 px background.
  spriteSize: 40,
  // A pet pixel is 3 background pixels of the 240 px cavern: 24 × 3 × 100 / 240.
  petSize: 30,
  floor: 21.7,
  door: null,
  sign: {
    board: '#3a0d0d',
    edge: '#ff6a1a',
    ink: '#ffe3c2',
    // The orange border would glow around the light ink: the outline is the dark board.
    outline: '#3a0d0d',
    accent: '#ffb02e',
    accentInk: '#3a0d0d',
    // The basalt board and the red rock ribbon, drawn for this scene.
    art: {
      board: `${ART}/lava/props/sign-board.png`,
      boardSlice: 12,
      ribbon: `${ART}/lava/props/sign-ribbon.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#ffffff',
      ribbonOutline: '#10141c',
    },
  },
  matchingBaseHeight: 15,
  props: {
    // One art pixel is 2 background pixels of the 240 px cavern: 100 / 240 × 2.
    pixel: 0.833,
    chestClosed: `${ART}/lava/props/chest-closed.png`,
    chestOpen: `${ART}/lava/props/chest-open.png`,
    plank: `${ART}/lava/props/plank.png`,
    bottle: `${ART}/lava/props/bottle.png`,
    anchor: `${ART}/lava/props/anchor.png`,
    box: `${ART}/lava/props/matching-item.png`,
    barrel: `${ART}/lava/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 240 × 2.
    levelStep: 26.7,
    platformTop: `${ART}/lava/props/platform-top.png`,
    platformFill: `${ART}/lava/props/platform-fill.png`,
    platformTopLeft: `${ART}/lava/props/platform-top-left.png`,
    platformTopRight: `${ART}/lava/props/platform-top-right.png`,
    platformLeft: `${ART}/lava/props/platform-left.png`,
    platformRight: `${ART}/lava/props/platform-right.png`,
    ladder: `${ART}/lava/props/ladder.png`,
    ladderWidth: 14,
    // The pit: the animated lava over a deep red, the cavern's dark above it.
    pit: {
      surface: `${ART}/lava/props/pit-surface.png`,
      sparkle: `${ART}/lava/props/pit-sparkle.png`,
      top: '#cc3f2c',
      bottom: '#4a0d1c',
      above: '#2a1530',
    },
  },
  finale: {
    image: `${ART}/lava/props/finale.png`,
    // The 64 px portal at 2 background pixels per art pixel: 64 × 100 / 240 × 2.
    size: 53.3,
    // The portal stands on the floor line, so nothing goes under it.
    sink: 0,
    // The portal stands on the ground, like a big door.
    deckLevel: 0,
    // The portal starts at its left side, and the player submits at its middle.
    deckFrom: 0,
    helmAt: 0.5,
  },
};
