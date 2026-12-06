import { ART, SceneArt } from '../scene-types';

/** The scene of the JAPAN world (see its CREDITS.md in `japan/`). */
export const JAPAN_SCENE: SceneArt = {
  key: 'JAPAN',
  machineSkin: 'jade',
  backdrop: '#f6e5bf',
  layers: [
    { image: `${ART}/japan/background/layer-1.png`, depth: 0.02 },
    { image: `${ART}/japan/background/layer-2.png`, depth: 0.08 },
    { image: `${ART}/japan/background/layer-3.png`, depth: 0.15 },
    { image: `${ART}/japan/background/layer-4.png`, depth: 0.25 },
    { image: `${ART}/japan/background/layer-5.png`, depth: 0.45 },
    { image: `${ART}/japan/background/layer-6.png`, depth: 0.7 },
    // The shared foreground has one grass surface above soil, matching the platform tiles.
    { image: `${ART}/pirate-island/background/layer-4.png`, depth: 1 },
  ],
  characters: [4, 4, 1].map((frames, index) => ({
    idle: { image: `${ART}/japan/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/japan/portraits/npc-${index + 1}.png`,
  })),
  charactersFaceRight: false,
  // The ninja, for a student without a pet.
  player: {
    idle: { image: `${ART}/japan/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/japan/characters/player-walk.png`, frames: 4 },
  },
  // The 80 px frames at the scale of the 180 px background.
  spriteSize: 44.4,
  // A pet pixel is 2 background pixels of the 180 px village: 24 × 2 × 100 / 180.
  petSize: 26.7,
  // Match the shared 32 px grass-and-soil foreground baseline.
  floor: 17.8,
  door: null,
  sign: {
    board: '#f3e7d0',
    edge: '#7a1a20',
    ink: '#2a1d1a',
    // Dark ink on a light board: the outline is the paper, not the dark border.
    outline: '#f3e7d0',
    accent: '#b3262e',
    accentInk: '#fff6ea',
    // The paper board and the red ribbon of the pack's shrine palette, framed in wood.
    art: {
      board: `${ART}/japan/shrine/ui/confirmation_panel.png`,
      question: `${ART}/japan/shrine/ui/question_panel.png`,
      resultsBoard: `${ART}/japan/shrine/ui/results_panel.png`,
      boardSlice: 12,
      ribbon: `${ART}/japan/props/sign-ribbon.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#ffffff',
      ribbonOutline: '#10141c',
    },
  },
  matchingBaseHeight: 14,
  props: {
    // One background pixel of the 180 px village: 100 / 180.
    pixel: 0.556,
    chestClosed: `${ART}/japan/props/chest-closed.png`,
    chestOpen: `${ART}/japan/props/chest-open.png`,
    plank: `${ART}/japan/props/plank.png`,
    bottle: `${ART}/japan/props/bottle.png`,
    anchor: `${ART}/japan/props/anchor.png`,
    box: `${ART}/japan/props/matching-item.png`,
    barrel: `${ART}/japan/props/matching-base.png`,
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
    ladder: `${ART}/japan/props/ladder.png`,
    ladderWidth: 14,
    // The pond: the sea of the pirate island recolored to water, with two koi swimming in it.
    pit: {
      surface: `${ART}/japan/props/pit-surface.png`,
      sparkle: `${ART}/japan/props/pit-sparkle.png`,
      top: '#2f7f8c',
      bottom: '#10333d',
      above: '#f6e5bf',
    },
  },
  finale: {
    image: `${ART}/japan/props/finale.png`,
    // The 96 px torii at one background pixel per 0.556 cqh: 96 × 100 / 180.
    size: 53.3,
    // The torii stands on the ground, so it does not sink.
    sink: 0,
    // Ground level: the player walks onto the base of the gate, like the door.
    deckLevel: 0,
    // The deck starts at the left edge of the base; the player submits under the gate (48 of 96 px).
    deckFrom: 0.05,
    helmAt: 0.5,
  },
};
