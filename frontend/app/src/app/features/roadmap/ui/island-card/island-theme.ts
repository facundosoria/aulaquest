import type { Biome as WorldBiome } from '../../domain/world-gen/world-types';

/**
 * What each biome of the 3D world makes of the card of its islands: the material it is cut from,
 * the outline of the slab, the fringe that grows or hangs on its top edge, an effect that moves
 * over it and a glow. The card paints all of it from CSS custom properties, so the same card is a
 * wooden board in the meadow, a block of ice in the snow and a neon panel in the cyberpunk.
 *
 * TODO(ui-kit#340): literal colours and drawings, kept here until the kit takes a tone from its
 * caller.
 */
export interface IslandTheme {
  /** Outline of the slab, a CSS `polygon()`. */
  jag: string;
  /** The rim around the face: a CSS background. */
  rim: string;
  /** The face of the slab: a list of CSS background layers. */
  face: string;
  /** The fringe along the top edge: grass, icicles, drips... as the SVG of a tile that repeats. */
  fringe?: string;
  /** The effect over the face: a list of CSS background layers, and the animation that moves it. */
  fx?: string;
  fxAnim?: string;
  /** How visible the effect is, from 0 to 1 (all of it when not set). */
  fxOpacity?: string;
  /** Drawings over the face (cobwebs, bats...): a list of CSS background layers. */
  trim?: string;
  /** The colour of the letters of the tab with the place on the route. */
  tabInk: string;
  /** The colour of the light around the slab. */
  glow?: string;
}

const svgUrl = (svg: string): string => `url("data:image/svg+xml;utf8,${encodeURIComponent(svg)}")`;

const GRAIN = svgUrl(
  `<svg xmlns='http://www.w3.org/2000/svg' width='180' height='180'><filter id='n'><feTurbulence type='fractalNoise' baseFrequency='.85' numOctaves='3' stitchTiles='stitch'/><feColorMatrix values='0 0 0 0 .2  0 0 0 0 .17  0 0 0 0 .13  .9 0 0 0 -.36'/></filter><rect width='100%' height='100%' filter='url(#n)'/></svg>`,
);

/** A cobweb in a top corner of the cemetery card, as the SVG of a square of 64. */
const cobweb = (flip: boolean): string => {
  const x = (n: number): number => (flip ? 64 - n : n);
  return svgUrl(
    `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 64 64'><g fill='none' stroke='#eef0fb' stroke-opacity='.8' stroke-width='1.1'><path d='M${x(0)} 0L${x(60)} 8M${x(0)} 0L${x(44)} 40M${x(0)} 0L${x(8)} 60M${x(0)} 0L${x(56)} 26M${x(0)} 0L${x(26)} 52'/><path d='M${x(20)} 3Q${x(16)} 14 ${x(4)} 20M${x(34)} 6Q${x(26)} 24 ${x(6)} 34M${x(48)} 8Q${x(36)} 36 ${x(8)} 48'/></g></svg>`,
  );
};

/** A little bat that hangs about the cemetery card. */
const BAT = svgUrl(
  "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 20'><path d='M20 10Q16 2 6 4Q10 8 2 12Q10 10 14 16Q18 12 20 14Q22 12 26 16Q30 10 38 12Q30 8 34 4Q24 2 20 10Z' fill='#1b1d2e'/></svg>",
);

/** A light ray from the top that gives volume to any material. */
const RAY = 'linear-gradient(180deg, rgba(255, 255, 255, 0.2), transparent 24%)';

/** The slab chipped at the edges, like a piece of rock. */
const CHIPPED = `polygon(0 14px, 9px 4px, 22px 7px, 14% 0, 31% 5px, 47% 1px, 63% 6px, 79% 0, calc(100% - 20px) 5px, calc(100% - 8px) 3px, 100% 16px, calc(100% - 3px) 38%, 100% 60%, calc(100% - 5px) 82%, calc(100% - 7px) calc(100% - 12px), calc(100% - 22px) 100%, 82% calc(100% - 4px), 61% 100%, 40% calc(100% - 5px), 21% 100%, 9px calc(100% - 6px), 0 calc(100% - 16px), 4px 62%, 0 40%, 5px 22%)`;

/**
 * A slab with round corners, as the polygon that approximates them.
 * @param r radius of the corners in px
 * @returns a CSS `polygon()`
 */
function rounded(r: number): string {
  const steps = 7;
  const pts: string[] = [];
  const px = (v: number): string => `${v.toFixed(1)}px`;
  const end = (v: number): string => `calc(100% - ${v.toFixed(1)}px)`;
  // Clockwise, one quarter of a circle at each corner, from the end of one side to the next.
  for (let i = 0; i <= steps; i++) {
    const t = (Math.PI / 2) * (i / steps);
    pts.push(`${px(r - r * Math.cos(t))} ${px(r - r * Math.sin(t))}`); // top left: left side to top side
  }
  for (let i = 0; i <= steps; i++) {
    const t = (Math.PI / 2) * (i / steps);
    pts.push(`${end(r - r * Math.sin(t))} ${px(r - r * Math.cos(t))}`); // top right: top side to right side
  }
  for (let i = 0; i <= steps; i++) {
    const t = (Math.PI / 2) * (i / steps);
    pts.push(`${end(r - r * Math.cos(t))} ${end(r - r * Math.sin(t))}`); // bottom right: right side to bottom side
  }
  for (let i = 0; i <= steps; i++) {
    const t = (Math.PI / 2) * (i / steps);
    pts.push(`${px(r - r * Math.sin(t))} ${end(r - r * Math.cos(t))}`); // bottom left: bottom side to left side
  }
  return `polygon(${pts.join(', ')})`;
}

/** The soft outline of a dune: a ridge that rises and falls on the top and on the bottom. */
const DUNE = `polygon(0 16px, 6% 9px, 15% 5px, 26% 9px, 38% 3px, 52% 8px, 66% 2px, 80% 8px, 92% 4px, 100% 12px, calc(100% - 3px) 50%, 100% calc(100% - 14px), 90% calc(100% - 5px), 76% calc(100% - 9px), 62% calc(100% - 3px), 48% calc(100% - 8px), 34% calc(100% - 3px), 20% calc(100% - 9px), 8% calc(100% - 4px), 0 calc(100% - 12px), 3px 50%)`;

/** A clod of earth: the corners cut and the lower edge irregular. */
const CLOD = `polygon(0 14px, 12px 0, calc(100% - 12px) 0, 100% 14px, 100% calc(100% - 18px), calc(100% - 10px) calc(100% - 8px), 90% 100%, 70% calc(100% - 6px), 52% 100%, 33% calc(100% - 7px), 14% 100%, 8px calc(100% - 8px), 0 calc(100% - 20px))`;

/** The roots that hang under the grass, as the SVG of a tile that repeats. */
const ROOTS = svgUrl(
  "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 60 22'><path d='M6 0Q9 9 4 18M25 0Q22 11 28 20M45 0Q49 8 43 16' stroke='#2b180a' stroke-opacity='0.5' stroke-width='1.6' fill='none' stroke-linecap='round'/></svg>",
);

/** A few pebbles in the earth. */
const PEBBLES = [
  'radial-gradient(ellipse 6px 4px at 14% 72%, #b9b2a4 0 100%, transparent 100%)',
  'radial-gradient(ellipse 5px 3px at 36% 84%, #a39c8f 0 100%, transparent 100%)',
  'radial-gradient(ellipse 7px 4px at 61% 68%, #b9b2a4 0 100%, transparent 100%)',
  'radial-gradient(ellipse 5px 3px at 79% 86%, #a39c8f 0 100%, transparent 100%)',
  'radial-gradient(ellipse 6px 4px at 92% 70%, #b9b2a4 0 100%, transparent 100%)',
].join(', ');

/** A board with its corners cut. */
const BOARD = `polygon(0 12px, 12px 0, calc(100% - 12px) 0, 100% 12px, 100% calc(100% - 12px), calc(100% - 12px) 100%, 12px 100%, 0 calc(100% - 12px))`;

/** A plate of a ship or a screen, with big cut corners and a notch. */
const PLATE = `polygon(0 18px, 18px 0, 38% 0, calc(38% + 8px) 6px, calc(62% - 8px) 6px, 62% 0, calc(100% - 18px) 0, 100% 18px, 100% calc(100% - 18px), calc(100% - 18px) 100%, calc(62% + 8px) 100%, 62% calc(100% - 6px), calc(38% - 8px) calc(100% - 6px), 38% 100%, 18px 100%, 0 calc(100% - 18px))`;

/** Ice: a block cut in sharp facets. */
const FACETED = `polygon(0 20px, 14px 6px, 9% 12px, 22% 0, 36% 8px, 52% 1px, 68% 9px, 84% 0, calc(100% - 14px) 8px, 100% 22px, calc(100% - 4px) 46%, 100% 70%, calc(100% - 12px) calc(100% - 8px), 88% 100%, 70% calc(100% - 8px), 50% 100%, 30% calc(100% - 9px), 12% 100%, 8px calc(100% - 10px), 0 calc(100% - 22px), 5px 55%, 0 38%)`;

/** Rock torn by lava or a rusty plate torn by the years. */
const TORN = `polygon(0 10px, 8px 3px, 20px 9px, 11% 1px, 27% 8px, 40% 0, 55% 7px, 70% 1px, 86% 8px, calc(100% - 12px) 2px, 100% 14px, calc(100% - 6px) 30%, 100% 52%, calc(100% - 8px) 74%, 100% calc(100% - 10px), calc(100% - 16px) 100%, 90% calc(100% - 7px), 72% 100%, 55% calc(100% - 8px), 36% 100%, 19% calc(100% - 6px), 9px 100%, 0 calc(100% - 14px), 6px 70%, 0 48%, 5px 26%)`;

/** Where the fringe sits on the top edge and how wide the tile that repeats is. */
const FRINGE_BOX: Readonly<
  Partial<Record<WorldBiome, { top: string; height: string; tile: string }>>
> = {
  meadow: { top: '-0.9rem', height: '1.2rem', tile: '6rem' },
  desert: { top: '0.45rem', height: '0.8rem', tile: '3rem' },
  snow: { top: '-0.5rem', height: '2.3rem', tile: '8rem' },
  lava: { top: '0.1rem', height: '1.8rem', tile: '9rem' },
  japan: { top: '-0.35rem', height: '1.1rem', tile: '2.4rem' },
  zombie: { top: '0.1rem', height: '1.9rem', tile: '9rem' },
  cyberpunk: { top: '0.05rem', height: '0.5rem', tile: '5rem' },
};

export const THEMES: Readonly<Record<WorldBiome, IslandTheme>> = {
  // A block of earth with a thin cap of grass, like a cut of its own island: roots under the
  // grass, a few pebbles, and the lower edge irregular like a clod.
  meadow: {
    jag: CLOD,
    tabInk: '#f6efd9',
    rim: 'linear-gradient(180deg, #4d7a26, #3a2411)',
    face: `radial-gradient(circle at 8px 7px, #6fb33a 0 7px, transparent 7.6px) 0 0 / 16px 15px repeat-x, linear-gradient(180deg, #86cc4a 0 7px, transparent 7px), ${ROOTS} 0 14px / 60px 22px repeat-x, ${PEBBLES}, linear-gradient(180deg, #8a5a34, #6a4224 60%, #4f3019)`,
    fringe: `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 100 30' preserveAspectRatio='none'><g stroke='#2a5d1a' stroke-width='1.6' stroke-linejoin='round'><path d='M0 30L3 14L7 30L12 6L17 30L23 12L28 30L34 3L40 30L46 11L51 30L57 5L63 30L69 12L74 30L80 4L86 30L92 10L97 30Z' fill='#5fae3a'/><path d='M5 30L9 18L13 30L26 30L30 19L34 30L48 30L52 17L56 30L72 30L76 18L80 30L90 30L94 20L98 30Z' fill='#8fd45a'/></g></svg>`,
  },

  // Sand: a dune with ripples, a soft ridge on its top and sand blown by the wind.
  desert: {
    jag: DUNE,
    rim: 'linear-gradient(180deg, #e8c27a, #c99445 60%, #9a6c26)',
    face: `${RAY.replace('0.2', '0.28')}, radial-gradient(ellipse at 18% 120%, rgba(185, 130, 50, 0.45), transparent 55%), radial-gradient(ellipse at 90% 110%, rgba(185, 130, 50, 0.35), transparent 50%), repeating-radial-gradient(ellipse at 50% 160%, transparent 0 14px, rgba(170, 115, 40, 0.16) 14px 16px), ${GRAIN} 0 0 / 180px 180px, linear-gradient(175deg, #fbe9b5, #f1d596 55%, #e2bd78)`,
    fringe: `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 120 16' preserveAspectRatio='none'><path d='M0 16Q15 2 30 10T60 8T90 9T120 5V16Z' fill='#f6dfa2' stroke='#c99445' stroke-width='1.4'/><path d='M0 16Q15 8 30 13T60 12T90 13T120 11' fill='none' stroke='#e2bd78' stroke-width='1.6'/></svg>`,
    fx: 'repeating-linear-gradient(172deg, rgba(255, 255, 255, 0.35) 0 1px, transparent 1px 16px)',
    fxAnim: 'island-fx-glint',
    fxOpacity: '0.5',
    tabInk: '#fff4d6',
    glow: 'rgba(255, 200, 90, 0.4)',
  },

  // A block of ice, with snow piled on the top and icicles hanging from it.
  snow: {
    jag: FACETED,
    tabInk: '#0f3a5c',
    rim: 'linear-gradient(160deg, #cfeaff, #7fb8e4 50%, #4a86b8)',
    face: `${RAY}, repeating-linear-gradient(115deg, rgba(255, 255, 255, 0.38) 0 3px, transparent 3px 30px), linear-gradient(165deg, #f6fcff, #d6ecfa 50%, #b3d8f0)`,
    fringe: `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 100 40' preserveAspectRatio='none'><path d='M0 14Q6 2 14 10T30 8T46 12T62 6T80 11T100 9V18H0Z' fill='#ffffff' stroke='#9ccaf0' stroke-width='1.4'/><g fill='#e4f4ff' stroke='#7fb4dc' stroke-width='1.2' stroke-linejoin='round'><path d='M6 16L11 34L16 16Z'/><path d='M26 14L29 26L34 14Z'/><path d='M44 16L49 38L54 16Z'/><path d='M66 14L70 28L75 14Z'/><path d='M84 15L88 31L93 15Z'/></g></svg>`,
    fx: 'repeating-linear-gradient(115deg, rgba(255, 255, 255, 0.5) 0 2px, transparent 2px 36px)',
    fxAnim: 'island-fx-glint',
    glow: 'rgba(130, 200, 255, 0.55)',
  },

  // Black volcanic glass with veins of lava that beat, and lava dripping from its edge.
  lava: {
    jag: TORN,
    tabInk: '#ffffff',
    rim: 'linear-gradient(180deg, #ffb347, #ff6a00 40%, #b32a00)',
    face: `${RAY.replace('0.2', '0.07')}, ${GRAIN} 0 0 / 180px 180px, linear-gradient(170deg, #3a2725, #241716 55%, #130b0b)`,
    fringe: `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 100 34' preserveAspectRatio='none'><path d='M0 0H100V6C96 6 96 20 92 20S88 6 84 6H72C68 6 68 30 64 30S60 6 56 6H44C40 6 40 16 36 16S32 6 28 6H16C12 6 12 26 8 26S4 6 0 6Z' fill='#ff7a1a' stroke='#a63a00' stroke-width='1.4' stroke-linejoin='round'/><path d='M7 8V22M63 8V26M35 8V13' stroke='#ffd27a' stroke-width='1.6' stroke-linecap='round'/></svg>`,
    fx:
      svgUrl(
        `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 240 90' preserveAspectRatio='none'><g fill='none' stroke-linecap='round' stroke-linejoin='round'><path d='M6 74L40 54L70 62L106 30L140 46L172 18L204 36L236 14M70 62L84 82M140 46L152 70M172 18L186 4' stroke='#ff7a1a' stroke-width='6' opacity='.35'/><path d='M6 74L40 54L70 62L106 30L140 46L172 18L204 36L236 14M70 62L84 82M140 46L152 70M172 18L186 4' stroke='#ffb347' stroke-width='2.2'/></g></svg>`,
      ) + ' 0 0 / 100% 100% no-repeat',
    fxAnim: 'island-fx-pulse',
    fxOpacity: '0.5',
    glow: 'rgba(255, 110, 20, 0.6)',
  },

  // A capsule of the cosmos: round, with a nebula, orbits around a planet and stars that twinkle.
  space: {
    jag: rounded(26),
    rim: 'linear-gradient(135deg, #b9a8ff, #6a5cf0 45%, #3a2fb0)',
    face: `${RAY.replace('0.2', '0.1')}, radial-gradient(ellipse at 14% 88%, rgba(255, 80, 190, 0.36), transparent 52%), radial-gradient(ellipse at 88% 14%, rgba(70, 150, 255, 0.4), transparent 56%), radial-gradient(ellipse at 50% 50%, rgba(120, 90, 255, 0.18), transparent 70%), linear-gradient(170deg, #241e5e, #14103a 55%, #0a0822)`,
    fx: `${svgUrl("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 300 90' preserveAspectRatio='none'><g fill='none' stroke='#cfc9ff' stroke-width='1.4' opacity='.45'><ellipse cx='250' cy='20' rx='130' ry='52'/><ellipse cx='250' cy='20' rx='190' ry='76'/><ellipse cx='250' cy='20' rx='70' ry='28'/></g></svg>")} 0 0 / 100% 100% no-repeat, radial-gradient(circle at 12% 30%, #fff 0 1px, transparent 2px), radial-gradient(circle at 34% 72%, #cfc9ff 0 1.2px, transparent 2.2px), radial-gradient(circle at 58% 24%, #fff 0 1px, transparent 2px), radial-gradient(circle at 76% 64%, #fff 0 1.4px, transparent 2.4px), radial-gradient(circle at 92% 82%, #cfc9ff 0 1px, transparent 2px)`,
    fxAnim: 'island-fx-twinkle',
    tabInk: '#ffffff',
    glow: 'rgba(140, 130, 255, 0.6)',
  },

  // Red lacquered wood with a gold edge, under a roof of tiles.
  japan: {
    jag: BOARD,
    tabInk: '#4a2300',
    rim: 'linear-gradient(160deg, #f6d070, #d19a2a 50%, #8a5a0a)',
    face: `${RAY}, repeating-linear-gradient(90deg, rgba(60, 0, 8, 0.28) 0 2px, transparent 2px 7rem), ${GRAIN} 0 0 / 180px 180px, linear-gradient(170deg, #c9303c, #a3202c 55%, #781420)`,
    fringe: `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 20' preserveAspectRatio='none'><path d='M0 4a10 10 0 0 0 20 0a10 10 0 0 0 20 0V0H0Z' fill='#2a2018' stroke='#e6b64a' stroke-width='1.6'/><path d='M0 4a10 10 0 0 0 20 0a10 10 0 0 0 20 0' fill='none' stroke='#8a5a0a' stroke-width='1' transform='translate(0 3)'/></svg>`,
  },

  // A rusty plate with green slime dripping from it.
  zombie: {
    jag: TORN,
    tabInk: '#f3f9da',
    rim: 'linear-gradient(160deg, #6e8a34, #3c4a1c 55%, #232c10)',
    face: `${RAY.replace('0.2', '0.08')}, radial-gradient(circle at 18% 78%, rgba(150, 90, 30, 0.35), transparent 40%), radial-gradient(circle at 84% 30%, rgba(90, 60, 20, 0.35), transparent 38%), ${GRAIN} 0 0 / 180px 180px, linear-gradient(170deg, #6b7a4a, #4a5634 55%, #2f3820)`,
    fringe: `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 100 34' preserveAspectRatio='none'><path d='M0 0H100V7C97 7 97 24 93 24S89 7 86 7H74C70 7 70 32 66 32S62 7 58 7H46C42 7 42 18 38 18S34 7 30 7H18C14 7 14 28 10 28S6 7 3 7H0Z' fill='#8fd62a' stroke='#4a7a10' stroke-width='1.4' stroke-linejoin='round'/><circle cx='10' cy='24' r='2' fill='#d6f27a'/><circle cx='66' cy='28' r='2.2' fill='#d6f27a'/></svg>`,
    fx: 'radial-gradient(circle at 20% 110%, rgba(150, 255, 60, 0.35), transparent 55%), radial-gradient(circle at 85% 110%, rgba(150, 255, 60, 0.25), transparent 50%)',
    fxAnim: 'island-fx-pulse',
    glow: 'rgba(140, 230, 50, 0.45)',
  },

  // Weathered grey stone with a violet mist passing over it, cobwebs in the top corners and bats.
  cemetery: {
    jag: CHIPPED,
    tabInk: '#ffffff',
    rim: 'linear-gradient(160deg, #7a8095, #4b5163 55%, #2c303c)',
    face: `${RAY}, ${GRAIN} 0 0 / 180px 180px, linear-gradient(170deg, #c4cad8, #aeb5c4 50%, #8b92a4)`,
    fx: 'linear-gradient(90deg, transparent, rgba(190, 165, 255, 0.34), transparent) 0 100% / 200% 55% no-repeat',
    fxAnim: 'island-fx-mist',
    glow: 'rgba(170, 140, 255, 0.4)',
    trim: `${cobweb(false)} 0 0 / 64px 64px no-repeat, ${cobweb(true)} 100% 0 / 64px 64px no-repeat, ${BAT} 74% 12px / 30px 16px no-repeat, ${BAT} 83% 26px / 22px 12px no-repeat`,
  },

  // A neon panel: a grid, scan lines moving down, and a glowing cyan and magenta edge.
  cyberpunk: {
    jag: PLATE,
    tabInk: '#ffffff',
    rim: 'linear-gradient(90deg, #00e5ff, #ff3df0)',
    face: `${RAY.replace('0.2', '0.08')}, linear-gradient(rgba(0, 229, 255, 0.1) 1px, transparent 1px) 0 0 / 100% 1.4rem, linear-gradient(90deg, rgba(255, 61, 240, 0.1) 1px, transparent 1px) 0 0 / 1.6rem 100%, linear-gradient(170deg, #1a1f52, #10143a 55%, #080a24)`,
    fringe: `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 60 10' preserveAspectRatio='none'><g stroke-linecap='round'><path d='M0 5H18L22 2H38L42 5H60' fill='none' stroke='#00e5ff' stroke-width='3' opacity='.35'/><path d='M0 5H18L22 2H38L42 5H60' fill='none' stroke='#00e5ff' stroke-width='1.4'/></g></svg>`,
    fx: 'repeating-linear-gradient(0deg, rgba(0, 229, 255, 0.09) 0 1px, transparent 1px 4px)',
    fxAnim: 'island-fx-scan',
    glow: 'rgba(255, 61, 240, 0.5)',
  },

  // Planks of old wood nailed together, with a border of twisted rope.
  pirate: {
    jag: BOARD,
    tabInk: '#3b2410',
    rim: 'repeating-linear-gradient(45deg, #e0bb78 0 4px, #8c6a30 4px 8px)',
    face: `${RAY}, radial-gradient(circle at 5% 12%, #2a1b0c 0 1.6px, transparent 2.4px), radial-gradient(circle at 95% 12%, #2a1b0c 0 1.6px, transparent 2.4px), radial-gradient(circle at 5% 88%, #2a1b0c 0 1.6px, transparent 2.4px), radial-gradient(circle at 95% 88%, #2a1b0c 0 1.6px, transparent 2.4px), repeating-linear-gradient(180deg, transparent 0 2.4rem, rgba(40, 24, 8, 0.5) 2.4rem calc(2.4rem + 2px)), ${GRAIN} 0 0 / 180px 180px, repeating-linear-gradient(3deg, #c39a60 0 8px, #b58a52 8px 12px, #cba56a 12px 18px)`,
  },
};

/**
 * The ring of the emblem of each biome, with what grows on it, the colour of the energy of the bar
 * and the turn of hue that makes the star of the same colour.
 */
interface RingStyle {
  /** The ring itself: a CSS background. */
  ring: string;
  /** What grows on the ring: leaves, icicles, glowing cracks, as the SVG of a square of 100. */
  deco?: string;
  /** The light around the ring. */
  glow: string;
  /** The colour of the energy of the bar. */
  energy: string;
  /** A CSS `filter` that turns the golden star into the colour of the biome. */
  star: string;
}

const LEAF_PATH = 'M0 0C8-9 21-9 28 0C21 9 8 9 0 0Z';

const RINGS: Readonly<Record<WorldBiome, RingStyle>> = {
  // A ring of bark with leaves on it.
  meadow: {
    ring: 'repeating-linear-gradient(45deg, #865932 0 5px, #5d3a1c 5px 9px)',
    deco: `<g fill='#69b83c' stroke='#2b5219' stroke-width='1.4'><path d='${LEAF_PATH}' transform='translate(4 74) rotate(-48) scale(.62)'/><path d='${LEAF_PATH}' transform='translate(14 86) rotate(-16) scale(.55)'/><path d='${LEAF_PATH}' transform='translate(86 14) rotate(-130) scale(.62)'/><path d='${LEAF_PATH}' transform='translate(96 26) rotate(-160) scale(.5)'/></g><path d='M6 78Q14 62 22 70M96 22Q86 36 78 30' fill='none' stroke='#3d7324' stroke-width='2.4' stroke-linecap='round'/>`,
    glow: 'transparent',
    energy: '#79d03a',
    star: 'hue-rotate(0deg)',
  },
  // A ring of sandstone.
  desert: {
    ring: 'linear-gradient(160deg, #f4d79a, #cf9b4a 55%, #8f6528)',
    glow: 'rgba(255, 190, 80, 0.5)',
    energy: '#f5a62f',
    star: 'hue-rotate(0deg)',
  },
  // A ring of ice with frost and icicles.
  snow: {
    ring: 'linear-gradient(160deg, #ffffff, #bfe3ff 45%, #6fb0e6)',
    deco: `<g fill='#ffffff' stroke='#8fc3ec' stroke-width='1.3' stroke-linejoin='round'><path d='M12 34Q18 14 36 8T64 6T88 20Q92 28 90 34L84 28L80 44L75 28L68 34L64 16L59 32L52 12L47 30L40 16L35 32L29 24L25 42L20 28Z'/></g><g fill='#e4f4ff' stroke='#7fb4dc' stroke-width='1.1' stroke-linejoin='round'><path d='M6 50L10 68L14 50Z'/><path d='M88 52L92 70L96 52Z'/><path d='M44 92L48 100L52 92Z'/></g><path d='M92 12l2 5 5 2-5 2-2 5-2-5-5-2 5-2z' fill='#ffffff'/>`,
    glow: 'rgba(120, 200, 255, 0.65)',
    energy: '#4fb4ff',
    star: 'hue-rotate(185deg) saturate(1.1)',
  },
  // A ring of black rock with cracks that glow.
  lava: {
    ring: 'conic-gradient(from 20deg, #4a3330, #1a1010 12%, #5a3d38 24%, #1a1010 38%, #4a3330 52%, #120a0a 66%, #5a3d38 80%, #1a1010)',
    deco: `<g fill='none' stroke-linecap='round' stroke-linejoin='round'><path d='M8 40L20 48L15 60M92 38L80 47L86 60M28 92L36 80L48 87M72 92L64 80L54 87' stroke='#ff7a1a' stroke-width='6' opacity='.4'/><path d='M8 40L20 48L15 60M92 38L80 47L86 60M28 92L36 80L48 87M72 92L64 80L54 87' stroke='#ffc15a' stroke-width='2'/></g><g fill='#ffd27a'><circle cx='20' cy='20' r='1.6'/><circle cx='82' cy='84' r='1.4'/><circle cx='94' cy='62' r='1.2'/></g>`,
    glow: 'rgba(255, 106, 0, 0.75)',
    energy: '#ff8a1a',
    star: 'hue-rotate(0deg)',
  },
  // A metal ring of the cosmos.
  space: {
    ring: 'linear-gradient(135deg, #e2dcff, #8a7bff 48%, #3a2fb0)',
    glow: 'rgba(138, 123, 255, 0.7)',
    energy: '#a78bff',
    star: 'hue-rotate(238deg) saturate(1.2)',
  },
  // A ring of gold.
  japan: {
    ring: 'linear-gradient(160deg, #fbe08a, #d19a2a 50%, #8a5a0a)',
    glow: 'rgba(255, 207, 90, 0.5)',
    energy: '#ff6f9f',
    star: 'hue-rotate(-38deg) saturate(1.15)',
  },
  // A ring with slime.
  zombie: {
    ring: 'linear-gradient(160deg, #b5e04c, #5a8a1c 55%, #2c4210)',
    glow: 'rgba(143, 224, 42, 0.6)',
    energy: '#9be02a',
    star: 'hue-rotate(62deg) saturate(1.1)',
  },
  // A ring of old stone.
  cemetery: {
    ring: 'linear-gradient(160deg, #cfd5e6, #8b92a4 55%, #4b5163)',
    glow: 'rgba(185, 166, 255, 0.5)',
    energy: '#b9a6ff',
    star: 'hue-rotate(238deg) saturate(.7)',
  },
  // A neon ring.
  cyberpunk: {
    ring: 'conic-gradient(from 90deg, #00e5ff, #ff3df0, #00e5ff)',
    glow: 'rgba(255, 61, 240, 0.7)',
    energy: '#00e5ff',
    star: 'hue-rotate(165deg) saturate(1.3)',
  },
  // A ring of rope.
  pirate: {
    ring: 'repeating-linear-gradient(45deg, #ecc984 0 4px, #8c6a30 4px 8px)',
    glow: 'transparent',
    energy: '#f2b84a',
    star: 'hue-rotate(0deg)',
  },
};

/**
 * How far the island sits from the middle of its own image, in percent of the image, measured on
 * the rendered pictures (the middle of what is drawn, leaning on its weight). The emblem is shifted
 * back by it, so the island lands in the middle of the ring whatever the model.
 */
const EMBLEM_SHIFT: Readonly<Record<WorldBiome, readonly [number, number]>> = {
  meadow: [-0.8, 5.5],
  desert: [-0.6, 8.7],
  snow: [1.0, 10.3],
  lava: [1.0, 8.3],
  space: [0.8, 8.9],
  japan: [0.8, 6.2],
  zombie: [1.0, 9.5],
  cemetery: [1.0, 9.2],
  cyberpunk: [1.0, 7.6],
  pirate: [1.2, 6.4],
};

/**
 * The theme of a biome as CSS custom properties.
 * @param biome the biome of the unit in the 3D world
 * @returns the custom properties of the slab of its card
 */
export function islandThemeStyle(biome: WorldBiome): Record<string, string> {
  const theme = THEMES[biome];
  return {
    '--jag': theme.jag,
    '--rim': theme.rim,
    '--face': theme.face,
    '--fringe': theme.fringe ? svgUrl(theme.fringe) : 'none',
    '--fringe-top': FRINGE_BOX[biome]?.top ?? '0',
    '--fringe-h': FRINGE_BOX[biome]?.height ?? '0',
    '--fringe-w': FRINGE_BOX[biome]?.tile ?? '6rem',
    '--trim': theme.trim ?? 'none',
    '--fx': theme.fx ?? 'none',
    '--fx-anim': theme.fxAnim ?? 'none',
    '--fx-opacity': theme.fxOpacity ?? '1',
    '--glow': theme.glow ?? 'transparent',
    '--tab-ink': theme.tabInk,
    '--emblem-dx': `${EMBLEM_SHIFT[biome][0]}%`,
    '--emblem-dy': `${EMBLEM_SHIFT[biome][1]}%`,
    '--ring': RINGS[biome].ring,
    '--ring-deco': RINGS[biome].deco
      ? svgUrl(
          `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 100 100'>${RINGS[biome].deco}</svg>`,
        )
      : 'none',
    '--ring-glow': RINGS[biome].glow,
    '--energy': RINGS[biome].energy,
    '--star-filter': RINGS[biome].star,
  };
}
