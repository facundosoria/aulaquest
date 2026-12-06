import { ART, SceneArt } from '../scene-types';

/** The scene of the WILD_WEST world (see its CREDITS.md in `wild-west/`). */
export const WILD_WEST_SCENE: SceneArt = {
  key: 'WILD_WEST',
  machineSkin: 'wood',
  backdrop: '#d98cd9',
  layers: [
    { image: `${ART}/wild-west/background/layer-1.png`, depth: 0.02 },
    { image: `${ART}/wild-west/background/layer-2.png`, depth: 0.08 },
    { image: `${ART}/wild-west/background/layer-3.png`, depth: 0.14 },
    { image: `${ART}/wild-west/background/layer-4.png`, depth: 0.25 },
    { image: `${ART}/wild-west/background/layer-5.png`, depth: 0.4 },
    { image: `${ART}/wild-west/background/layer-6.png`, depth: 0.6 },
    // The floor layer: depth 1, so the platforms stand on the ground at the same speed.
    { image: `${ART}/wild-west/background/layer-7.png`, depth: 1 },
  ],
  characters: [4, 2, 2].map((frames, index) => ({
    idle: { image: `${ART}/wild-west/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/wild-west/portraits/npc-${index + 1}.png`,
  })),
  charactersFaceRight: false,
  // The cowboy of the pack.
  player: {
    idle: { image: `${ART}/wild-west/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/wild-west/characters/player-walk.png`, frames: 4 },
  },
  // The 64 px frames at the scale of the 150 px background.
  spriteSize: 42.7,
  // A pet pixel is 2 background pixels of the 150 px canyon: 24 × 2 × 100 / 150.
  petSize: 32,
  floor: 14.7,
  door: null,
  sign: {
    board: '#ead1a0',
    edge: '#4d1a33',
    ink: '#3a2412',
    // Dark ink on a light board: the outline is the parchment, not the dark border.
    outline: '#ead1a0',
    accent: '#9e2a1b',
    accentInk: '#fff4e0',
    // The wooden board and the parchment ribbon, drawn for this scene (see its CREDITS.md).
    art: {
      board: `${ART}/wild-west/props/sign-board.png`,
      boardSlice: 12,
      ribbon: `${ART}/wild-west/props/sign-ribbon.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#10141c',
      ribbonOutline: '#ffffff',
    },
  },
  props: {
    // One background pixel of the 150 px canyon, as the pack's art: 100 / 150.
    pixel: 0.667,
    chestClosed: `${ART}/wild-west/props/chest-closed.png`,
    chestOpen: `${ART}/wild-west/props/chest-open.png`,
    plank: `${ART}/wild-west/props/plank.png`,
    bottle: `${ART}/wild-west/props/bottle.png`,
    anchor: `${ART}/wild-west/props/anchor.png`,
    box: `${ART}/wild-west/props/box.png`,
    barrel: `${ART}/wild-west/props/barrel.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 150.
    levelStep: 21.3,
    platformTop: `${ART}/wild-west/props/platform-top.png`,
    platformFill: `${ART}/wild-west/props/platform-fill.png`,
    platformTopLeft: `${ART}/wild-west/props/platform-top-left.png`,
    platformTopRight: `${ART}/wild-west/props/platform-top-right.png`,
    platformLeft: `${ART}/wild-west/props/platform-left.png`,
    platformRight: `${ART}/wild-west/props/platform-right.png`,
    ladder: `${ART}/wild-west/props/ladder.png`,
    ladderWidth: 14,
    // The canyon: the drifting dust over a rust-to-plum drop, the wall's rock above it.
    pit: {
      surface: `${ART}/wild-west/props/pit-surface.png`,
      sparkle: `${ART}/wild-west/props/pit-sparkle.png`,
      top: '#863c2d',
      bottom: '#4d1a33',
      above: '#732626',
    },
  },
  finale: {
    image: `${ART}/wild-west/props/finale.png`,
    // The 80 px saloon at one background pixel per 0.667 cqh: 80 × 100 / 150.
    size: 53.3,
    // The saloon stands on the ground, so it does not sink.
    sink: 0,
    // Ground level: the player walks onto the boardwalk, like the door.
    deckLevel: 0,
    // The deck starts at the left edge of the facade; the player submits between the doors (40 of 80 px).
    deckFrom: 0.03,
    helmAt: 0.5,
  },
};
