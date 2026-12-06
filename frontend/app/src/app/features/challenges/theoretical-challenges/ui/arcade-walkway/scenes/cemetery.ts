import { ART, SceneArt } from '../scene-types';

/** The scene of the CEMETERY world (see its CREDITS.md in `cemetery/`). */
export const CEMETERY_SCENE: SceneArt = {
  key: 'CEMETERY',
  backdrop: '#0b0a1e',
  layers: [
    { image: `${ART}/cemetery/background/layer-1.png`, depth: 0.1 },
    { image: `${ART}/cemetery/background/layer-2.png`, depth: 0.3 },
    { image: `${ART}/cemetery/background/layer-3.png`, depth: 0.6 },
    { image: `${ART}/cemetery/background/layer-4.png`, depth: 1 },
  ],
  characters: [4, 8, 4, 4].map((frames, index) => ({
    idle: { image: `${ART}/cemetery/characters/npc-${index + 1}-idle.png`, frames },
    portrait: `${ART}/cemetery/portraits/npc-${index + 1}.png`,
    facesRight: index === 0 || index === 3,
    scale: index === 3 ? 1.15 : 1,
  })),
  charactersFaceRight: false,
  player: {
    idle: { image: `${ART}/cemetery/characters/player-idle.png`, frames: 4 },
    walk: { image: `${ART}/cemetery/characters/player-walk.png`, frames: 6 },
  },
  // The 96 px frames at the scale of the 224 px background.
  spriteSize: 42.9,
  // A smaller pet fits the scale of the cemetery props and its characters.
  petSize: 24,
  floor: 17.9,
  door: null,
  sign: {
    board: '#0c1020',
    edge: '#77687b',
    ink: '#eee5f3',
    accent: '#bd92ec',
    accentInk: '#0e0f14',
    // Text-free Victorian wood and silver, prepared from the approved references.
    art: {
      board: `${ART}/cemetery/panels/victorian-frame.png`,
      boardSlice: 48,
      ribbon: `${ART}/cemetery/panels/victorian-header.png`,
      ribbonSlice: 0,
      // The ink of the title on the ribbon and its outline, for the contrast the art does not give.
      ribbonInk: '#eee5f3',
      ribbonOutline: '#0c1020',
    },
  },
  matchingBaseHeight: 14,
  props: {
    // One background pixel of the 224 px cemetery: 100 / 224. The platform tiles are 32 px crops of the pack's tileset, at its own scale.
    pixel: 0.446,
    chestClosed: `${ART}/cemetery/props/tombstone-pending.svg`,
    chestOpen: `${ART}/cemetery/props/tombstone-lit.svg`,
    plank: `${ART}/cemetery/props/plank.png`,
    bottle: `${ART}/cemetery/props/bottle.png`,
    anchor: `${ART}/cemetery/props/anchor.png`,
    box: `${ART}/cemetery/props/matching-item.png`,
    barrel: `${ART}/cemetery/props/matching-base.png`,
  },
  terrain: {
    // Each question stands on a platform of 0 to 2 levels: a flat step, a low one and a high one.
    pattern: [0, 1, 2, 1, 0],
    // A level is one 32 px tile: 32 × 100 / 224.
    levelStep: 14.3,
    platformTop: `${ART}/cemetery/props/platform-top.png`,
    platformFill: `${ART}/cemetery/props/platform-soil.svg`,
    platformTopLeft: `${ART}/cemetery/props/platform-top-left.png`,
    platformTopRight: `${ART}/cemetery/props/platform-top-right.png`,
    platformLeft: `${ART}/cemetery/props/platform-soil.svg`,
    platformRight: `${ART}/cemetery/props/platform-soil.svg`,
    ladder: `${ART}/cemetery/props/ladder.png`,
    ladderWidth: 14,
    // The fog of the crypt's pit: an animated bank over a dark violet gradient, the graveyard's sky above it.
    pit: {
      surface: `${ART}/cemetery/props/pit-surface.png`,
      top: '#3b3566',
      bottom: '#0b0a1e',
      above: '#1c1a36',
    },
  },
  finale: {
    image: `${ART}/cemetery/ferryman/dock.png`,
    // The 112 px crypt at one background pixel per 100 / 224 cqh: 112 × 100 / 224.
    size: 50,
    // The crypt stands on the ground, so it does not sink.
    sink: 0,
    // Ground level: the player walks onto the crypt's base, like the door.
    deckLevel: 0,
    // The deck starts at the left edge of the base; the player submits at the door (56 of 112 px).
    deckFrom: 0.04,
    helmAt: 0.5,
  },
};
