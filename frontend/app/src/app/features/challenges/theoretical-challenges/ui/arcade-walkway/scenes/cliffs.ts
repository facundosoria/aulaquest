import { ART, SceneArt } from '../scene-types';

/**
 * The meadow: the scene of the MEADOW world, and of any world without art, which has no scene of its
 * own (see its CREDITS.md in `cliffs/`). It replaced the forest meadow, which was retired.
 */
export const MEADOW_SCENE: SceneArt = {
  key: 'MEADOW',
  backdrop: '#9ff0e8',
  layers: [
    { image: `${ART}/cliffs/background/layer-1.png`, depth: 0 },
    { image: `${ART}/cliffs/background/layer-2.png`, depth: 0.15 },
    { image: `${ART}/cliffs/background/layer-3.png`, depth: 0.35 },
    { image: `${ART}/cliffs/background/layer-4.png`, depth: 1 },
  ],
  characters: [
    {
      // A compact idle sprite adapted to the meadow's scale.
      idle: { image: `${ART}/cliffs/characters/fukasaku-idle.png`, frames: 4, frameSeconds: 0.5 },
      scale: 0.55,
      portrait: `${ART}/cliffs/portraits/fukasaku.png`,
    },
    {
      idle: { image: `${ART}/cliffs/characters/npc-2-idle.png`, frames: 4 },
      portrait: `${ART}/cliffs/portraits/npc-2.png`,
    },
    {
      idle: { image: `${ART}/cliffs/characters/splinter-idle.png`, frames: 8, frameSeconds: 0.25 },
      scale: 0.55,
      portrait: `${ART}/cliffs/portraits/splinter.png`,
    },
  ],
  finalCharacter: {
    idle: {
      image: `${ART}/cliffs/characters/celestial-bull-idle.png`,
      frames: 8,
      frameSeconds: 0.25,
    },
    scale: 0.55,
    portrait: `${ART}/cliffs/portraits/celestial-bull.png`,
  },
  charactersFaceRight: false,
  player: {
    idle: { image: `${ART}/cliffs/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/cliffs/characters/player-walk.png`, frames: 6 },
  },
  // The 48 px frames at 2.5 times the scale of the 304 px background.
  spriteSize: 39.5,
  // A pet pixel is 3 background pixels of the 304 px cliffs.
  petSize: 23.7,
  floor: 13.8,
  door: null,
  sign: {
    board: '#1d3028',
    edge: '#112024',
    ink: '#e1f9e9',
    accent: '#e6d133',
    accentInk: '#112024',
    // The stone board and the paper ribbon, drawn for this scene.
    art: {
      board: `${ART}/cliffs/props/sign-board.png`,
      boardSlice: 12,
      ribbon: `${ART}/cliffs/props/sign-ribbon.png`,
      ribbonSlice: 20,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#10141c',
      ribbonOutline: '#ffffff',
    },
  },
  matchingBaseHeight: 14,
  props: {
    // One art pixel is 2 background pixels of the 304 px cliffs: 100 / 304 ×2.
    pixel: 0.658,
    chestClosed: `${ART}/cliffs/props/flower-checkpoint-bud.png`,
    chestOpen: `${ART}/cliffs/props/flower-checkpoint-bloom.png`,
    plank: `${ART}/cliffs/props/plank.png`,
    bottle: `${ART}/cliffs/props/bottle.png`,
    anchor: `${ART}/cliffs/props/anchor.png`,
    box: `${ART}/cliffs/props/matching-item.png`,
    barrel: `${ART}/cliffs/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 ×100 / 304 ×2.
    levelStep: 21.06,
    platformTop: `${ART}/cliffs/props/platform-top.png`,
    platformFill: `${ART}/cliffs/props/platform-fill.png`,
    platformTopLeft: `${ART}/cliffs/props/platform-top-left.png`,
    platformTopRight: `${ART}/cliffs/props/platform-top-right.png`,
    platformLeft: `${ART}/cliffs/props/platform-left.png`,
    platformRight: `${ART}/cliffs/props/platform-right.png`,
    ladder: `${ART}/cliffs/props/ladder.png`,
    ladderWidth: 14,
    // The sea at the foot of the cliffs: the water surface over a deep teal, the sky's glow above it.
    pit: {
      surface: `${ART}/cliffs/props/pit-surface.png`,
      sparkle: `${ART}/cliffs/props/pit-sparkle.png`,
      top: '#2f7f86',
      bottom: '#0f2d36',
      above: '#a1f2ec',
    },
  },
  // A mossy wooden mailbox on a post, on the ground: a mailbox reads as "send it" at a glance, where
  // the door of before read as "leave the level". Its slot glows once the quiz is handed in.
  finale: {
    image: `${ART}/cliffs/props/finale.png`,
    imageLit: `${ART}/cliffs/props/finale-lit.png`,
    // The 128 px picture at 1 background pixel per art pixel: 128 ×100 / 304.
    size: 42.1,
    // The post stands on the floor line, so nothing goes under it.
    sink: 0,
    // The mailbox stands on the ground.
    deckLevel: 0,
    // The picture starts at its left edge, and the player submits just before the mailbox.
    deckFrom: 0,
    helmAt: 0.2,
    // The envelope is 22 art pixels wide, as many background pixels: 22 ×100 / 304. The slot is
    // in the middle of the box, a little over half way up.
    envelope: { image: `${ART}/cliffs/props/envelope.png`, width: 7.2, slotX: 0.49, slotY: 0.63 },
  },
};
