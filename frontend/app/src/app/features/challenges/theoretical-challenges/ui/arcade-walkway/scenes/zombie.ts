import { ART, SceneArt } from '../scene-types';

/** The scene of the ZOMBIE world (see its CREDITS.md in `zombie/`). */
export const ZOMBIE_SCENE: SceneArt = {
  key: 'ZOMBIE',
  backdrop: '#4e5440',
  layers: [
    { image: `${ART}/zombie/background/layer-1.png`, depth: 0.05 },
    { image: `${ART}/zombie/background/layer-2.png`, depth: 0.25 },
    { image: `${ART}/zombie/background/layer-3.png`, depth: 0.6 },
    { image: `${ART}/zombie/background/layer-4.png`, depth: 1 },
  ],
  characters: [4, 6, 6, 6].map((frames, index) => ({
    idle: { image: `${ART}/zombie/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/zombie/portraits/npc-${index + 1}.png`,
    facesRight: index === 3,
    scale: index === 0 ? 1.35 : 1,
  })),
  charactersFaceRight: false,
  // The heroine of the pack, aiming to the right, for a student without a pet.
  player: {
    idle: { image: `${ART}/zombie/characters/player-idle.png`, frames: 3 },
    walk: { image: `${ART}/zombie/characters/player-walk.png`, frames: 3 },
  },
  // The 64 px frames at the scale of the 176 px background.
  spriteSize: 36.4,
  // A pet pixel is 2 background pixels of the 176 px town: 24 × 2 × 100 / 176.
  petSize: 27.3,
  floor: 17,
  door: null,
  sign: {
    board: '#34421f',
    edge: '#121808',
    ink: '#e6efc8',
    accent: '#b6f03c',
    accentInk: '#121808',
    // The board of planks and the dark ribbon, drawn for this scene.
    art: {
      board: `${ART}/zombie/props/sign-board.png`,
      boardSlice: 12,
      ribbon: `${ART}/zombie/props/sign-ribbon.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#10141c',
      ribbonOutline: '#ffffff',
    },
  },
  matchingBaseHeight: 12,
  props: {
    // One art pixel is 1 background pixel of the 176 px town: 100 / 176. Two would make a 32 px
    // tile 36 cqh tall, taller than two levels of the town.
    pixel: 0.568,
    chestClosed: `${ART}/zombie/props/quarantine-pending.png`,
    chestOpen: `${ART}/zombie/props/quarantine-answered.png`,
    plank: `${ART}/zombie/props/plank.png`,
    bottle: `${ART}/zombie/props/bottle.png`,
    anchor: `${ART}/zombie/props/anchor.png`,
    box: `${ART}/zombie/props/matching-item.png`,
    barrel: `${ART}/zombie/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 176.
    levelStep: 18.2,
    platformTop: `${ART}/zombie/props/platform-top.png`,
    platformFill: `${ART}/zombie/props/platform-fill.png`,
    platformTopLeft: `${ART}/zombie/props/platform-top-left.png`,
    platformTopRight: `${ART}/zombie/props/platform-top-right.png`,
    platformLeft: `${ART}/zombie/props/platform-left.png`,
    platformRight: `${ART}/zombie/props/platform-right.png`,
    ladder: `${ART}/zombie/props/ladder.png`,
    ladderWidth: 14,
    // The acid: the sea of the pirate island recolored to toxic green, with the town's dark below it.
    pit: {
      surface: `${ART}/zombie/props/pit-surface.png`,
      sparkle: `${ART}/zombie/props/pit-sparkle.png`,
      top: '#9bc23a',
      bottom: '#2e4a12',
      above: '#1d2415',
    },
  },
  finale: {
    image: `${ART}/zombie/rescue-hd/beacon/beacon_idle.png`,
    // The 80 px shelter at one background pixel per art pixel: 80 × 100 / 176.
    size: 45.5,
    // The shelter stands on the floor line, so nothing goes under it.
    sink: 0,
    // The shelter stands on the ground, like a big door.
    deckLevel: 0,
    // The shelter starts at its left wall, and the player submits at its door, in the middle.
    deckFrom: 0,
    helmAt: 0.5,
  },
};
