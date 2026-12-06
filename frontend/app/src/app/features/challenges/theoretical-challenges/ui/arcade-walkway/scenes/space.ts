import { ART, SceneArt } from '../scene-types';

/** The scene of the SPACE world (see its CREDITS.md in `space/`). */
export const SPACE_SCENE: SceneArt = {
  key: 'SPACE',
  machineSkin: 'chrome',
  backdrop: '#100810',
  layers: [
    { image: `${ART}/space/background/layer-1.png`, depth: 0.05 },
    { image: `${ART}/space/background/layer-2.png`, depth: 0.15 },
    { image: `${ART}/space/background/layer-3.png`, depth: 0.3 },
    { image: `${ART}/space/background/layer-4.png`, depth: 0.5 },
  ],
  characters: [1, 2, 3].map(n => ({
    idle: { image: `${ART}/space/characters/npc-${n}-idle.png`, frames: 4 },
    portrait: `${ART}/space/portraits/npc-${n}.png`,
  })),
  charactersFaceRight: false,
  // The alien, for a student without a pet.
  player: {
    idle: { image: `${ART}/space/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/space/characters/player-walk.png`, frames: 4 },
  },
  // The 64 px frames at the scale of the 160 px background.
  spriteSize: 40,
  // A pet pixel is 2 background pixels of the 160 px sky: 24 × 2 × 100 / 160.
  petSize: 30,
  floor: 17.5,
  door: null,
  sign: {
    board: '#0e1430',
    edge: '#8fa8ff',
    ink: '#e9eeff',
    // The light border would blur the light ink: the outline is the dark board.
    outline: '#0e1430',
    accent: '#ffe066',
    accentInk: '#0e1430',
    // The metal board and the dark ribbon of the pack's palette (see its CREDITS.md).
    art: {
      board: `${ART}/space/props/sign-board.png`,
      boardSlice: 12,
      ribbon: `${ART}/space/props/sign-ribbon.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#ffffff',
      ribbonOutline: '#10141c',
    },
  },
  matchingBaseHeight: 10,
  props: {
    // One background pixel of the 160 px sky: 100 / 160.
    pixel: 0.625,
    chestClosed: `${ART}/space/props/handshake-flag.png`,
    chestOpen: `${ART}/space/props/handshake-flag.png`,
    plank: `${ART}/space/props/plank.png`,
    bottle: `${ART}/space/props/bottle.png`,
    anchor: `${ART}/space/props/anchor.png`,
    box: `${ART}/space/props/matching-item.png`,
    barrel: `${ART}/space/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 160.
    levelStep: 20,
    platformTop: `${ART}/space/props/platform-top.png`,
    platformFill: `${ART}/space/props/platform-fill.png`,
    platformTopLeft: `${ART}/space/props/platform-top-left.png`,
    platformTopRight: `${ART}/space/props/platform-top-right.png`,
    platformLeft: `${ART}/space/props/platform-left.png`,
    platformRight: `${ART}/space/props/platform-right.png`,
    ladder: `${ART}/space/props/ladder.png`,
    ladderWidth: 14,
    // The void with twinkling stars: a deep violet fading to black, with the stars over it.
    pit: {
      surface: `${ART}/space/props/pit-surface.png`,
      sparkle: `${ART}/space/props/pit-sparkle.png`,
      top: '#1c0f22',
      bottom: '#050208',
      above: '#100810',
    },
  },
  finale: {
    image: `${ART}/space/props/finale.png`,
    // The 96 px rocket at one background pixel per 0.625 cqh: 96 × 100 / 160.
    size: 60,
    // The rocket stands on the ground, so it does not sink.
    sink: 0,
    // Ground level: the player walks onto the launch pad, like the door.
    deckLevel: 0,
    // The deck starts at the pad's left edge (10 of 96 px); the player submits at the hatch (48 of 96 px).
    deckFrom: 0.104,
    helmAt: 0.5,
  },
};
