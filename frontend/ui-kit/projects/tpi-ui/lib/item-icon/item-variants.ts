import type { ItemKind } from './item-icon.models';

/** Colour design of a game item. `default` keeps the original artwork of the kind. */
export type ItemIconVariant = 'default' | 'azure' | 'amethyst' | 'amber' | 'emerald' | 'crimson';

/** Every supported variant identifier, in the order a picker should list them. */
export const ITEM_ICON_VARIANTS: readonly ItemIconVariant[] = [
  'default',
  'azure',
  'amethyst',
  'amber',
  'emerald',
  'crimson',
];

/** Item kinds whose palette can be changed with `variant`. Other kinds ignore it. */
export const ITEM_ICON_VARIANT_KINDS: readonly ItemKind[] = [
  'chest',
  'chest-cheap',
  'chest-iron',
  'chest-emerald',
  'chest-coins',
  'chest-hearts',
  'heart',
  'shield',
  'xp-boost',
  'coins-boost',
  'ai-token',
];

/** Palette ramps, from the darkest outline (0) to the brightest highlight (4). */
const RAMPS: Record<Exclude<ItemIconVariant, 'default'>, readonly string[]> = {
  azure: ['#0b3564', '#146d9b', '#2a97cf', '#3fafe9', '#a7e1f7'],
  amethyst: ['#340a47', '#53106b', '#a221b5', '#da3ed9', '#f451dd'],
  amber: ['#55220a', '#944712', '#de9135', '#f4cc48', '#ffef58'],
  emerald: ['#06361f', '#0f6b3b', '#1f9a55', '#3ccf7a', '#9af2c0'],
  crimson: ['#430505', '#7a1212', '#d62c2c', '#f06060', '#ffb3b3'],
};

interface ChestSourcePalette {
  metal: readonly string[];
  wood: readonly string[];
  gem?: readonly [string, string, string];
  metalFactor?: number;
}

/** The AI lettering and white highlights stay unchanged while the token uses chest ramp tones. */
const AI_TOKEN_PALETTE: ChestSourcePalette = {
  metal: ['#25444a', '#467273', '#588285', '#7fb1b0'],
  wood: [],
  metalFactor: 1,
};

/** Maps the metal and wood source colours listed in issue #312; semantic accents stay unchanged. */
const CHEST_SOURCE_PALETTES: Partial<Record<ItemKind, ChestSourcePalette>> = {
  chest: {
    metal: ['#984908', '#a6600e', '#e9710e', '#fbbd1c', '#ffe338'],
    wood: ['#7a2206', '#942c0e'],
  },
  'chest-coins': {
    metal: ['#984908', '#a6600e', '#fbbd1c', '#ffe338'],
    wood: ['#7a2206', '#942c0e'],
  },
  'chest-cheap': {
    metal: ['#434343', '#595959', '#6b6b6b', '#818181', '#b5b5b5'],
    wood: ['#511c0a', '#60220d', '#7a260b', '#90391f'],
    metalFactor: 1.25,
  },
  'chest-iron': {
    metal: ['#4a4a4a', '#434c55', '#676767', '#6e7881', '#afb5b9', '#d0d9e1'],
    wood: [],
  },
  'chest-emerald': {
    metal: ['#1c5528', '#296b2b', '#54ae6b', '#a0f4c1'],
    wood: ['#34221c', '#4e372f'],
    gem: ['#3cd30d', '#75f01b', '#c0ff34'],
  },
  'chest-hearts': {
    metal: ['#6f1c31', '#c9606f', '#f7a3a0', '#ffe0d6'],
    wood: ['#4a1634', '#6e1e45'],
  },
};

/** Saturated chest material ramps follow the original artwork's colour intensity. */
const CHEST_RAMPS: Record<Exclude<ItemIconVariant, 'default'>, readonly string[]> = {
  azure: ['#11305e', '#1a5c9c', '#2489d6', '#4fb4f2', '#a9e0ff'],
  amethyst: ['#2f0f4f', '#55198c', '#8331c4', '#b45ee6', '#e2b3ff'],
  amber: ['#5c2a06', '#9a4b06', '#dc860c', '#fbbd1c', '#ffe55e'],
  emerald: ['#0d3d22', '#16702f', '#23a443', '#4fd26a', '#a6f5a8'],
  crimson: ['#4d0b12', '#8f1420', '#d0302c', '#f1654a', '#ffb59a'],
};

/** Emerald-chest gem colours, ordered as shadow, core and highlight, separate from its metal. */
const CHEST_GEM_RAMPS: Record<
  Exclude<ItemIconVariant, 'default'>,
  readonly [string, string, string]
> = {
  azure: ['#1f9fd0', '#5fd6ff', '#a8f4ff'],
  amethyst: ['#d63a8a', '#ff6fb8', '#ffc2e0'],
  amber: ['#d48a00', '#ffc21a', '#fff27a'],
  emerald: ['#139a35', '#2fe05a', '#b4ff96'],
  crimson: ['#5e0714', '#c8102e', '#ff9aa5'],
};

interface LuminanceStop {
  colour: string;
  luminance: number;
}

type PaletteVariant = Exclude<ItemIconVariant, 'default'>;

/** Pre-sorted once so rendering a chest does not repeatedly sort the same variant ramp. */
const CHEST_RAMP_STOPS: Record<PaletteVariant, readonly LuminanceStop[]> = {
  azure: sortRamp(CHEST_RAMPS.azure),
  amethyst: sortRamp(CHEST_RAMPS.amethyst),
  amber: sortRamp(CHEST_RAMPS.amber),
  emerald: sortRamp(CHEST_RAMPS.emerald),
  crimson: sortRamp(CHEST_RAMPS.crimson),
};

/** Maps non-chest item colours to their existing palette slots. */
const SOURCE_SLOTS: Partial<Record<ItemKind, Record<string, number>>> = {
  heart: { '#430505': 0, '#d62c2c': 2 },
  shield: {
    '#072e59': 0,
    '#0b3564': 0,
    '#146d9b': 1,
    '#1a5fb9': 1,
    '#2a97cf': 2,
    '#39b3d3': 3,
    '#3fafe9': 3,
  },
  'xp-boost': { '#53106b': 1, '#a221b5': 2, '#da3ed9': 3, '#f451dd': 4 },
  'coins-boost': { '#944712': 1, '#de9135': 2, '#f4cc48': 3, '#ffef58': 4 },
};

/** Whether `value` is one of the supported variant identifiers. */
export function isItemIconVariant(value: unknown): value is ItemIconVariant {
  return ITEM_ICON_VARIANTS.includes(value as ItemIconVariant);
}

/** Whether a value is exactly a six-digit `#rrggbb` tint; shorthand and alpha are rejected. */
export function isItemIconTint(value: unknown): value is string {
  return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value);
}

function tintRamp(tint: string): readonly string[] {
  return [
    mixColours('#000000', tint, 0.32),
    mixColours('#000000', tint, 0.58),
    tint,
    mixColours(tint, '#ffffff', 0.55),
    mixColours(tint, '#ffffff', 0.9),
  ];
}

/** Variants a kind can render. Kinds without palette support only offer `default`. */
export function itemIconVariantsFor(kind: ItemKind): readonly ItemIconVariant[] {
  return ITEM_ICON_VARIANT_KINDS.includes(kind) ? ITEM_ICON_VARIANTS : ['default'];
}

/**
 * Recolours sprite markup in a single pass, so a replaced colour is never replaced again.
 * Colours outside the kind's ramp (highlights, metal rims) keep their original value.
 * A valid six-digit hex tint overrides `variant`; missing or invalid tints use the named palette.
 */
export function applyItemVariant(
  markup: string,
  kind: ItemKind,
  variant: ItemIconVariant,
  tint?: string,
): string {
  const customRamp = isItemIconTint(tint) ? tintRamp(tint.toLowerCase()) : undefined;
  if (variant === 'default' && !customRamp) return markup;
  const namedVariant = variant === 'default' ? 'azure' : variant;

  const chestPalette =
    CHEST_SOURCE_PALETTES[kind] ?? (kind === 'ai-token' ? AI_TOKEN_PALETTE : undefined);
  if (chestPalette) {
    const ramp = customRamp ? sortRamp(customRamp) : CHEST_RAMP_STOPS[namedVariant];
    const metalFactor = chestPalette.metalFactor ?? 0.9;
    const replacements = new Map<string, string>();
    for (const source of chestPalette.metal) {
      replacements.set(source, colourAtLuminance(ramp, luminance(source) * metalFactor));
    }
    for (const source of chestPalette.wood) {
      const rampColour = colourAtLuminance(ramp, luminance(source) * 0.9);
      replacements.set(source, mixColours(source, rampColour, 0.22));
    }
    if (!customRamp) {
      chestPalette.gem?.forEach((source, index) => {
        replacements.set(source, CHEST_GEM_RAMPS[namedVariant][index]);
      });
    }
    return replaceColours(markup, replacements);
  }

  const slots = SOURCE_SLOTS[kind];
  if (!slots) return markup;
  const ramp = customRamp ?? RAMPS[namedVariant];
  return markup.replace(/#[0-9a-f]{6}/gi, hex => {
    const slot = slots[hex.toLowerCase()];
    return slot === undefined ? hex : ramp[slot];
  });
}

function replaceColours(markup: string, replacements: ReadonlyMap<string, string>): string {
  return markup.replace(/#[0-9a-f]{6}/gi, hex => replacements.get(hex.toLowerCase()) ?? hex);
}

function luminance(hex: string): number {
  const red = Number.parseInt(hex.slice(1, 3), 16);
  const green = Number.parseInt(hex.slice(3, 5), 16);
  const blue = Number.parseInt(hex.slice(5, 7), 16);
  return red * 0.2126 + green * 0.7152 + blue * 0.0722;
}

function sortRamp(ramp: readonly string[]): readonly LuminanceStop[] {
  return ramp
    .map(colour => ({ colour, luminance: luminance(colour) }))
    .sort((a, b) => a.luminance - b.luminance);
}

function colourAtLuminance(ramp: readonly LuminanceStop[], target: number): string {
  if (target <= ramp[0].luminance) return ramp[0].colour;
  if (target >= ramp[ramp.length - 1].luminance) return ramp[ramp.length - 1].colour;

  const upperIndex = ramp.findIndex(entry => entry.luminance >= target);
  const lower = ramp[upperIndex - 1];
  const upper = ramp[upperIndex];
  const amount = (target - lower.luminance) / (upper.luminance - lower.luminance);
  return mixColours(lower.colour, upper.colour, amount);
}

function mixColours(first: string, second: string, amount: number): string {
  const channels = [1, 3, 5].map(index => {
    const start = Number.parseInt(first.slice(index, index + 2), 16);
    const end = Number.parseInt(second.slice(index, index + 2), 16);
    return Math.round(start + (end - start) * amount)
      .toString(16)
      .padStart(2, '0');
  });
  return `#${channels.join('')}`;
}
