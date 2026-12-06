import { ART, SceneArt } from '../scene-types';

/** The scene of the PIRATE_ISLAND world (see its CREDITS.md in `pirate-island/`). */
export const PIRATE_ISLAND_SCENE: SceneArt = {
  key: 'PIRATE_ISLAND',
  backdrop: '#ddc6a1',
  layers: [
    { image: `${ART}/pirate-island/background/layer-1.png`, depth: 0.05 },
    { image: `${ART}/pirate-island/background/layer-2.png`, depth: 0.2 },
    { image: `${ART}/pirate-island/background/layer-3.png`, depth: 0.5 },
    { image: `${ART}/pirate-island/background/layer-4.png`, depth: 1 },
  ],
  characters: [9, 8, 8, 5].map((frames, index) => ({
    idle: { image: `${ART}/pirate-island/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/pirate-island/portraits/npc-${index + 1}.png`,
  })),
  charactersFaceRight: false,
  // The pirate of the pack, for a student without a pet.
  player: {
    idle: { image: `${ART}/pirate-island/characters/player-idle.png`, frames: 5 },
    walk: { image: `${ART}/pirate-island/characters/player-walk.png`, frames: 6 },
  },
  // The 80 px frames at the scale of the 180 px background: 80 × 100 / 180.
  spriteSize: 44.4,
  // A pet pixel is 2 background pixels of the 180 px island: 24 × 2 × 100 / 180.
  petSize: 26.7,
  // The floor is one row of 32 px tiles: 32 × 100 / 180.
  floor: 17.8,
  door: null,
  sign: {
    board: '#10141c',
    edge: '#33323d',
    ink: '#fff1d6',
    accent: '#ffd88a',
    accentInk: '#33323d',
    // The green board and the paper ribbon of the pack's Wood and Paper UI.
    art: {
      board: `${ART}/pirate-island/props/sign-board.png`,
      boardSlice: 12,
      ribbon: `${ART}/pirate-island/props/sign-ribbon.png`,
      question: `${ART}/pirate-island/panels/marco_preguntas.png`,
      resultsBoard: `${ART}/pirate-island/panels/marco_resultados.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#10141c',
      ribbonOutline: '#ffffff',
    },
  },
  matchingBaseHeight: 19,
  props: {
    // One background pixel of the 180 px island: 100 / 180.
    pixel: 0.556,
    chestClosed: `${ART}/pirate-island/props/chest-closed.png`,
    chestOpen: `${ART}/pirate-island/props/chest-open.png`,
    plank: `${ART}/pirate-island/props/plank.png`,
    bottle: `${ART}/pirate-island/props/bottle.png`,
    anchor: `${ART}/pirate-island/props/anchor.png`,
    box: `${ART}/pirate-island/props/matching-item.png`,
    barrel: `${ART}/pirate-island/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 180.
    levelStep: 17.8,
    platformTop: `${ART}/pirate-island/props/platform-top.png`,
    platformFill: `${ART}/pirate-island/props/platform-fill.png`,
    platformTopLeft: `${ART}/pirate-island/props/platform-top-left.png`,
    platformTopRight: `${ART}/pirate-island/props/platform-top-right.png`,
    platformLeft: `${ART}/pirate-island/props/platform-left.png`,
    platformRight: `${ART}/pirate-island/props/platform-right.png`,
    ladder: `${ART}/pirate-island/props/ladder.png`,
    ladderWidth: 14,
    // The sea: the pack's water surface over a deep blue, the sky's cream above it in a pit.
    pit: {
      surface: `${ART}/pirate-island/props/sea-top.png`,
      sparkle: `${ART}/pirate-island/props/sea-sparkle.png`,
      top: '#4f8db0',
      bottom: '#244a63',
      above: '#f5f1de',
    },
  },
  finale: {
    image: `${ART}/pirate-island/event/chest_closed.png`,
    // The chest rests on the shore; the event component renders the boat separately.
    size: 20,
    sink: 0,
    deckLevel: 0,
    deckFrom: 0,
    helmAt: 0.5,
    water: false,
    seal: `${ART}/pirate-island/props/seal.png`,
  },
};
