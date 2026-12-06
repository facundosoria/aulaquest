import { ART, SceneArt } from '../scene-types';

/** The scene of the MEDIEVAL world (see its CREDITS.md in `castle/`). */
export const MEDIEVAL_SCENE: SceneArt = {
  key: 'MEDIEVAL',
  backdrop: '#0f2229',
  layers: [
    { image: `${ART}/castle/background/layer-1.png`, depth: 0.55 },
    // The floor: it moves with the world, so the platforms stay on it.
    { image: `${ART}/castle/background/layer-2.png`, depth: 1 },
  ],
  characters: [1, 2, 3, 4].map(n => ({
    idle: {
      image: `${ART}/castle/characters/npc-${n}-idle.png`,
      frames: [7, 8, 6, 4][n - 1],
    },
    portrait: `${ART}/castle/portraits/npc-${n}.png`,
  })),
  charactersFaceRight: false,
  player: {
    idle: { image: `${ART}/castle/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/castle/characters/player-walk.png`, frames: 12 },
  },
  // The 128 px frames at 1.25 times the scale of the 304 px background.
  spriteSize: 52.6,
  // A pet pixel is 3 background pixels of the 304 px castle.
  petSize: 23.7,
  floor: 12,
  // The gate is the finale now, drawn big on the ground.
  door: null,
  sign: {
    board: '#4f5160',
    edge: '#1f2027',
    ink: '#f1ead8',
    accent: '#f0b94e',
    accentInk: '#1f2027',
    // The stone board and the red cloth ribbon of the castle's props.
    art: {
      board: `${ART}/castle/props/sign-board.png`,
      boardSlice: 12,
      ribbon: `${ART}/castle/props/sign-ribbon.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#10141c',
      ribbonOutline: '#ffffff',
    },
  },
  props: {
    // Two background pixels of the 304 px castle per art pixel: 2 × 100 / 304.
    pixel: 0.658,
    chestClosed: `${ART}/castle/props/chest-closed.png`,
    chestOpen: `${ART}/castle/props/chest-open.png`,
    plank: `${ART}/castle/props/plank.png`,
    bottle: `${ART}/castle/props/bottle.png`,
    anchor: `${ART}/castle/props/anchor.png`,
    box: `${ART}/castle/props/box.png`,
    barrel: `${ART}/castle/props/barrel.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 2 × 100 / 304.
    levelStep: 21.1,
    platformTop: `${ART}/castle/props/platform-top.png`,
    platformFill: `${ART}/castle/props/platform-fill.png`,
    platformTopLeft: `${ART}/castle/props/platform-top-left.png`,
    platformTopRight: `${ART}/castle/props/platform-top-right.png`,
    platformLeft: `${ART}/castle/props/platform-left.png`,
    platformRight: `${ART}/castle/props/platform-right.png`,
    ladder: `${ART}/castle/props/ladder.png`,
    ladderWidth: 14,
    // The moat: the dark water of the pack's sea over a deep blue-green, the castle's dark above it.
    pit: {
      surface: `${ART}/castle/props/pit-surface.png`,
      sparkle: `${ART}/castle/props/pit-sparkle.png`,
      top: '#1f3a40',
      bottom: '#0a1518',
      above: '#0f2229',
    },
  },
  finale: {
    image: `${ART}/castle/props/finale.png`,
    // The 128 px gate at one background pixel per art pixel: 128 × 100 / 304.
    size: 42.1,
    // The gate stands on the floor line, so nothing goes under it.
    sink: 0,
    // The gate stands on the ground, like a big door.
    deckLevel: 0,
    // The gate starts at the left edge of its door frame, and the player submits in the middle.
    deckFrom: 0.125,
    helmAt: 0.5,
  },
};
