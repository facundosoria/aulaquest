import type { Biome } from '../roadmap/biomes';

// TODO(ui-kit#340): the palettes below are literal colours, kept here until GenericModal takes a
// tone from its caller; then the celebration moves to it and this file goes away.

/** The look of the stage a badge is celebrated on, as CSS custom properties. */
export type BiomeStyle = Readonly<Record<string, string>>;

/** How the little specks around the badge move: up like embers or sparks, or down like snow. */
export type BiomeMotion = 'rise' | 'fall';

interface BiomeLook {
  /** Sky or water behind the badge. */
  scene: string;
  /** The specks that rise or fall around the badge. */
  mote: readonly [string, string];
  motion: BiomeMotion;
  /** The backdrop of the biome over the scene: stars, snow, dunes, fog, waves, a grid. */
  fx: string;
  /** Colour of the rays behind the medal; the frame's colour when not set (white on light scenes). */
  rays?: string;
  /** A glow on the frame of the card. */
  glow?: string;
}

/** The card around the stage: a deep shade of the biome with a lighter frame, light text on it. */
const PANELS: Readonly<Record<Biome, { panel: readonly [string, string]; frame: string }>> = {
  Forest: { panel: ['#27472f', '#16301f'], frame: '#8aa84a' },
  Desert: { panel: ['#6d4c22', '#463014'], frame: '#e8be62' },
  Sandstone: { panel: ['#6f3b22', '#481f10'], frame: '#ec9f66' },
  Snow: { panel: ['#33597a', '#203c57'], frame: '#d8ecf9' },
  Nether: { panel: ['#3c1611', '#1a0807'], frame: '#ff7a33' },
  Space: { panel: ['#221a5e', '#0b0826'], frame: '#9a96ff' },
  Japan: { panel: ['#5d3047', '#381c2b'], frame: '#ffbfd0' },
  Cyberpunk: { panel: ['#170c33', '#070a1c'], frame: '#00e5ff' },
  Zombie: { panel: ['#2e4127', '#161f13'], frame: '#a4d870' },
  Cemetery: { panel: ['#3d4250', '#1e2129'], frame: '#b4bbcf' },
  pirate: { panel: ['#1d4d6b', '#0f2f40'], frame: '#e2b45e' },
};

const RADIAL = 'radial-gradient(90% 80% at 50% 62%,';

/** Little round points of one colour, each as [x %, y %, radius px], as stars, snow or embers. */
function dots(color: string, points: readonly (readonly [number, number, number])[]): string {
  return points
    .map(
      ([x, y, r]) =>
        `radial-gradient(circle at ${x}% ${y}%, ${color} 0 ${r}px, transparent ${r + 1}px)`,
    )
    .join(', ');
}

/** Two sets of points, so two biomes with the same kind of speck do not look alike. */
const SCATTER_A = [
  [20, 25, 1],
  [75, 18, 1.5],
  [60, 40, 1],
  [12, 70, 1],
  [88, 62, 1.5],
] as const;
const SCATTER_B = [
  [14, 30, 2],
  [82, 24, 2],
  [28, 78, 1.5],
  [70, 72, 2],
  [50, 14, 1.5],
  [92, 52, 1.5],
  [38, 52, 1],
] as const;

/** A band of ground, mist or sea along the bottom edge of the scene. */
function ground(color: string, height: number): string {
  return `radial-gradient(90% ${height}% at 50% 108%, ${color}, transparent)`;
}

/** One palette per biome the teacher can give a unit, as the 3D world has them. */
const LOOKS: Readonly<Record<Biome, BiomeLook>> = {
  Forest: {
    scene: `${RADIAL} #3f8f5a, #1f5a36 78%)`,
    mote: ['#f0d27a', '#ffffff'],
    motion: 'rise',
    // Fireflies and shafts of light through the trees.
    fx: [
      dots('rgba(255, 238, 150, 0.9)', SCATTER_B),
      'repeating-linear-gradient(100deg, rgba(255, 255, 210, 0.07) 0 2rem, transparent 2rem 5rem)',
    ].join(', '),
  },
  Desert: {
    scene: `${RADIAL} #f1d28d, #d9a95a 80%)`,
    rays: '#ffffff',
    mote: ['#fff3c4', '#ffffff'],
    motion: 'rise',
    // A low sun and two dunes.
    fx: [
      'radial-gradient(circle at 82% 22%, #fffbe0 0 6px, rgba(255, 244, 190, 0.4) 7px 22px, transparent 24px)',
      'radial-gradient(60% 38% at 18% 108%, #c28d44 0 96%, transparent 100%)',
      'radial-gradient(70% 44% at 86% 112%, #b3803a 0 96%, transparent 100%)',
    ].join(', '),
  },
  Sandstone: {
    scene: `${RADIAL} #e49a62, #b3643a 80%)`,
    rays: '#ffffff',
    mote: ['#ffd9a8', '#ffffff'],
    motion: 'rise',
    // Strata of rock and a little dust.
    fx: [
      dots('rgba(255, 226, 190, 0.8)', SCATTER_A),
      'repeating-linear-gradient(180deg, rgba(110, 44, 18, 0.16) 0 5px, transparent 5px 20px)',
    ].join(', '),
  },
  Snow: {
    scene: `${RADIAL} #e2f1fb, #8fb8d6 82%)`,
    rays: '#ffffff',
    mote: ['#ffffff', '#d6ecff'],
    motion: 'fall',
    // Snowflakes of two sizes.
    fx: [dots('#ffffff', SCATTER_B), dots('rgba(255, 255, 255, 0.85)', SCATTER_A)].join(', '),
  },
  Nether: {
    scene: `${RADIAL} #7a2214, #2e0d0a 82%)`,
    mote: ['#ff8a3d', '#ffd27a'],
    motion: 'rise',
    // Embers in the air and lava glowing underneath.
    fx: [dots('rgba(255, 150, 70, 0.9)', SCATTER_B), ground('rgba(255, 110, 40, 0.6)', 38)].join(
      ', ',
    ),
    glow: '0 0 12px #ff6a2a',
  },
  Space: {
    scene: `${RADIAL} #251a5c, #07061c 82%)`,
    mote: ['#ffffff', '#b9b4ff'],
    motion: 'rise',
    // Stars.
    fx: [
      'radial-gradient(circle at 20% 25%, #fff 0 1px, transparent 2px)',
      'radial-gradient(circle at 75% 18%, #fff 0 1.5px, transparent 2px)',
      'radial-gradient(circle at 60% 40%, #cfc9ff 0 1px, transparent 2px)',
      'radial-gradient(circle at 12% 70%, #fff 0 1px, transparent 2px)',
      'radial-gradient(circle at 88% 62%, #fff 0 1.5px, transparent 2px)',
    ].join(', '),
  },
  Japan: {
    scene: `${RADIAL} #f6dbe3, #d98aa3 82%)`,
    rays: '#ffffff',
    mote: ['#ffb7c9', '#ffffff'],
    motion: 'fall',
    // Petals caught in the air.
    fx: [
      dots('rgba(255, 183, 201, 0.95)', SCATTER_B),
      dots('rgba(255, 255, 255, 0.8)', SCATTER_A),
    ].join(', '),
  },
  Cyberpunk: {
    scene: `${RADIAL} #1b0b3a, #070a1c 82%)`,
    mote: ['#00e5ff', '#ff3df0'],
    motion: 'rise',
    fx: [
      'linear-gradient(rgba(0, 229, 255, 0.14) 1px, transparent 1px) 0 0 / 100% 1.4rem',
      'linear-gradient(90deg, rgba(255, 61, 240, 0.12) 1px, transparent 1px) 0 0 / 1.6rem 100%',
    ].join(', '),
    glow: '0 0 14px #00e5ff, 0 0 26px rgba(255, 61, 240, 0.7)',
  },
  Zombie: {
    scene: `${RADIAL} #3f5a35, #18241a 82%)`,
    mote: ['#b6f07a', '#e0ffb0'],
    motion: 'rise',
    // Spores in the air and a green mist along the ground.
    fx: [dots('rgba(182, 240, 122, 0.8)', SCATTER_B), ground('rgba(190, 230, 150, 0.3)', 34)].join(
      ', ',
    ),
  },
  Cemetery: {
    scene: `${RADIAL} #565d70, #272b38 82%)`,
    mote: ['#dfe4ff', '#ffffff'],
    motion: 'rise',
    // A pale moon and mist on the ground.
    fx: [
      'radial-gradient(circle at 80% 20%, #ffffff 0 7px, rgba(224, 228, 255, 0.28) 8px 20px, transparent 22px)',
      ground('rgba(220, 225, 255, 0.3)', 34),
    ].join(', '),
  },
  pirate: {
    scene: `${RADIAL} #4fb3cf, #1f6f95 80%)`,
    mote: ['#f0d27a', '#ffffff'],
    motion: 'rise',
    // Glints on the sea and a line of waves.
    fx: [
      dots('rgba(255, 255, 255, 0.85)', SCATTER_A),
      'radial-gradient(1.6rem 0.6rem at 1.6rem 100%, rgba(255, 255, 255, 0.28) 0 96%, transparent 100%) 0 100% / 3.2rem 1rem repeat-x',
    ].join(', '),
  },
};

/**
 * The stage of a badge in the biome of the unit its node belongs to. A badge that is not tied to a
 * node, or whose unit has no biome, gets the forest the 3D world starts in.
 * @param biome the biome of the unit, when known
 * @returns CSS custom properties for the scene, the backdrop and the specks
 */
export function biomeStyle(biome?: Biome): BiomeStyle {
  const look = LOOKS[biome ?? 'Forest'] ?? LOOKS.Forest;
  const card = PANELS[biome ?? 'Forest'] ?? PANELS.Forest;
  return {
    '--panel-1': card.panel[0],
    '--panel-2': card.panel[1],
    '--frame': card.frame,
    '--scene': look.scene,
    '--scene-fx': look.fx,
    '--rays': look.rays ?? card.frame,
    '--rim-glow': look.glow ?? 'none',
    '--mote': look.mote[0],
    '--mote-2': look.mote[1],
    '--mote-from': look.motion === 'fall' ? '88%' : '30%',
  };
}

/**
 * How the specks around the badge move in a biome: they fall in the snow and with the cherry
 * blossoms, and rise everywhere else.
 * @param biome the biome of the unit, when known
 * @returns the motion
 */
export function biomeMotion(biome?: Biome): BiomeMotion {
  return (LOOKS[biome ?? 'Forest'] ?? LOOKS.Forest).motion;
}
