import { ART, SceneArt } from '../scene-types';

/** The scene of the CYBERPUNK world (see its CREDITS.md in `cyberpunk/`). */
export const CYBERPUNK_SCENE: SceneArt = {
  key: 'CYBERPUNK',
  machineSkin: 'chrome',
  backdrop: '#0b0a26',
  layers: [
    { image: `${ART}/cyberpunk/background/layer-1.png`, depth: 0.1 },
    { image: `${ART}/cyberpunk/background/layer-2.png`, depth: 0.3 },
    { image: `${ART}/cyberpunk/background/layer-3.png`, depth: 0.6 },
    // The floor layer: depth 1, so the platforms stand on the ground at the same speed.
    { image: `${ART}/cyberpunk/background/layer-4.png`, depth: 1 },
  ],
  characters: [4, 3, 2, 4].map((frames, index) => ({
    idle: { image: `${ART}/cyberpunk/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/cyberpunk/portraits/npc-${index + 1}.png`,
  })),
  charactersFaceRight: false,
  player: {
    idle: { image: `${ART}/cyberpunk/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/cyberpunk/characters/player-walk.png`, frames: 8 },
  },
  // The 96 px frames at 1.3 times the scale of the 224 px background.
  spriteSize: 55.7,
  // The 224 px city has bigger pixels: a pet pixel is 2 of them.
  petSize: 21.4,
  floor: 14.5,
  // The elevator at the end replaces the door.
  door: null,
  sign: {
    board: '#160c33',
    edge: '#ff2fd1',
    ink: '#e8f6ff',
    // The neon border would glow around the light ink: the outline is the dark board.
    outline: '#160c33',
    // Violet, not the neon cyan: the buttons and the title bar of the signs stay in the scene's magenta and violet.
    accent: '#b377ff',
    accentInk: '#160c33',
    // The supplied holographic frame is split into fixed corners and independent title plates.
    art: {
      board: `${ART}/cyberpunk/panels/results-frame-9slice.png`,
      question: `${ART}/cyberpunk/panels/question-frame-9slice.png`,
      questionRibbon: `${ART}/cyberpunk/panels/question-header.png`,
      resultsBoard: `${ART}/cyberpunk/panels/results-frame-9slice.png`,
      resultsRibbon: `${ART}/cyberpunk/panels/results-header.png`,
      boardSlice: 48,
      ribbon: `${ART}/cyberpunk/panels/results-header.png`,
      ribbonSlice: 60,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#ffffff',
      ribbonOutline: '#10141c',
    },
  },
  matchingBaseHeight: 10,
  props: {
    // One background pixel of the 224 px city: 100 / 224 (as the island does).
    pixel: 0.446,
    chestClosed: `${ART}/cyberpunk/props/chest-closed.png`,
    chestOpen: `${ART}/cyberpunk/props/chest-open.png`,
    plank: `${ART}/cyberpunk/props/plank.png`,
    bottle: `${ART}/cyberpunk/props/bottle.png`,
    anchor: `${ART}/cyberpunk/props/anchor.png`,
    box: `${ART}/cyberpunk/props/matching-item.png`,
    barrel: `${ART}/cyberpunk/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 224.
    levelStep: 14.3,
    platformTop: `${ART}/cyberpunk/props/platform-top.png`,
    platformFill: `${ART}/cyberpunk/props/platform-fill.png`,
    platformTopLeft: `${ART}/cyberpunk/props/platform-top-left.png`,
    platformTopRight: `${ART}/cyberpunk/props/platform-top-right.png`,
    platformLeft: `${ART}/cyberpunk/props/platform-left.png`,
    platformRight: `${ART}/cyberpunk/props/platform-right.png`,
    ladder: `${ART}/cyberpunk/props/ladder.png`,
    ladderWidth: 14,
    // The void with the lights of the city: the surface blinks in place, over a dark gradient.
    pit: {
      surface: `${ART}/cyberpunk/props/pit-surface.png`,
      top: '#1a1040',
      bottom: '#05040f',
      above: '#0b0a26',
    },
  },
  finale: {
    image: `${ART}/cyberpunk/props/finale.png`,
    imageLit: `${ART}/cyberpunk/props/finale-lit.png`,
    // The 96 px terminal at one background pixel per 0.446 cqh: 96 × 100 / 224.
    size: 42.9,
    // The terminal stands on the ground, so it does not sink.
    sink: 0,
    // Ground level: the player stands in front of the terminal.
    deckLevel: 0,
    deckFrom: 0.05,
    helmAt: 0.15,
    // The data packet is 14 art pixels wide, as many background pixels: 14 × 100 / 224. The data slot
    // is in the middle of the box, a little under a quarter of the way up.
    envelope: { image: `${ART}/cyberpunk/props/packet.png`, width: 6.2, slotX: 0.5, slotY: 0.23 },
  },
};
