import {
  ITEM_ICON_CHEST_KINDS,
  ITEM_SPRITES,
  applyItemVariant,
  hexToRgb,
  hsvToHex,
  rgbToHsv,
  type ItemKind,
} from '@2026-p4-fe/ui';

import { isItemTint, type ItemIconColor, type ItemTint } from '../../data-access/item-icon';

// TODO(ui-kit#408): replace free-tint rendering with the kit tint input when available.
// The kit's pixel-art item sprites, read as data: the markup for an item in the colour the
// professor chose (one of the kit's palettes or a free tint), and its pixel runs, which the flat
// tinted icon and the 3D icon draw.

/** The sprites are drawn on a 20 by 20 grid (`viewBox="0 0 20 20"`). */
export const SPRITE_GRID = 20;

/** Shapes the tiered kinds grow through, as the kit draws them. */
const MAX_TIER: Readonly<Partial<Record<ItemKind, number>>> = {
  shield: 4,
  heart: 3,
  'xp-boost': 3,
  'coins-boost': 3,
};

/**
 * The kit's `azure` ramp, darkest first. A free tint is laid through the kit's own palette slots:
 * the sprite is first painted azure, then each azure step is swapped for the same step of the
 * tint's ramp, so the highlights and rims the kit keeps stay as they are. Read on first use, not
 * at import, so the kit module (or a test's mock of it) has finished loading.
 */
let azureRamp: readonly string[] | undefined;
function azureRampOf(): readonly string[] {
  azureRamp ??= kitAzureRamp();
  return azureRamp;
}

/** Read the kit's five palette slots by comparing two variants of its own tiered sprites. */
function kitAzureRamp(): readonly string[] {
  const colours = new Set<string>();
  for (const [kind, maxTier] of Object.entries(MAX_TIER)) {
    for (let tier = 1; tier <= maxTier; tier++) {
      const sprite = ITEM_SPRITES[`${kind}${tier}`];
      if (!sprite) continue;
      const azure =
        applyItemVariant(sprite, kind as ItemKind, 'azure').match(/#[0-9a-f]{6}/gi) ?? [];
      const contrast =
        applyItemVariant(sprite, kind as ItemKind, 'crimson').match(/#[0-9a-f]{6}/gi) ?? [];
      azure.forEach((hex, index) => {
        if (hex !== contrast[index]) colours.add(hex.toLowerCase());
      });
    }
  }
  return [...colours].sort((a, b) => hsvOf(a).v - hsvOf(b).v);
}

/** One run of pixels of the sprite: a filled rectangle of one colour. */
export interface PixelRun {
  readonly x: number;
  readonly y: number;
  readonly width: number;
  readonly height: number;
  readonly color: string;
}

/**
 * Kinds the kit recolours through a palette of its own without tiers, like chests: the AI token
 * (`AI_TOKEN_PALETTE` in the kit). A free tint is laid on them the way it is on a chest.
 */
function isPaletteKind(kind: ItemKind): boolean {
  return kind === 'ai-token' || (ITEM_ICON_CHEST_KINDS as readonly ItemKind[]).includes(kind);
}

/** Item kinds a free tint recolours: the ones the kit paints through its five-step ramps. */
export function isTintableKind(kind: ItemKind): boolean {
  return MAX_TIER[kind] !== undefined || isPaletteKind(kind);
}

/**
 * Five steps of one colour, darkest first, with the picked colour as the middle one: the shadow,
 * the shade, the colour, the light and the shine of a sprite.
 * @param tint the picked colour, `#rrggbb`
 * @returns five `#rrggbb` colours
 */
export function tintRamp(tint: ItemTint): readonly string[] {
  const rgb = hexToRgb(tint) ?? { r: 0, g: 0, b: 0 };
  const { h, s, v } = rgbToHsv(rgb.r, rgb.g, rgb.b);
  const clamp = (value: number): number => Math.min(100, Math.max(0, value));
  return [
    hsvToHex(h, clamp(s + 10), clamp(v * 0.32)),
    hsvToHex(h, clamp(s + 5), clamp(v * 0.58)),
    hsvToHex(h, s, v),
    hsvToHex(h, clamp(s * 0.78), clamp(v + (100 - v) * 0.55)),
    hsvToHex(h, clamp(s * 0.38), clamp(v + (100 - v) * 0.9)),
  ].map(hex => hex.toLowerCase());
}

/**
 * The sprite markup the kit draws for an item, in the chosen colour: the kit's own catalog and
 * rules (tier clamped to the kind's range; chest kinds ignore it). A free tint on a kind the kit
 * does not ramp keeps the kit's own colours. Nothing for a kind the kit has no sprite for.
 */
export function itemSpriteMarkup(
  kind: ItemKind,
  tier: number,
  picked: ItemIconColor,
): string | undefined {
  const color = isItemTint(picked) ? readableTint(picked) : picked;
  const max = MAX_TIER[kind];
  const shape = max ? Math.min(max, Math.max(1, Math.round(tier) || 1)) : undefined;
  const sprite = ITEM_SPRITES[shape ? `${kind}${shape}` : kind];
  if (!sprite) return undefined;
  if (!isItemTint(color)) return applyItemVariant(sprite, kind, color);
  if (!isTintableKind(kind)) return sprite;
  if (MAX_TIER[kind] === undefined) return tintedChest(sprite, kind, color);
  const ramp = tintRamp(color);
  return applyItemVariant(sprite, kind, 'azure').replace(/#[0-9a-f]{6}/gi, hex => {
    const step = azureRampOf().indexOf(hex.toLowerCase());
    // A step the tint ramp has no match for (a kit ramp longer than five) keeps the kit colour.
    return step === -1 ? hex : (ramp[step] ?? hex);
  });
}

/**
 * Reads the pixel runs of a sprite. The kit writes each colour as one path of `M x y h w v h H x z`
 * rectangles, one per horizontal run of pixels.
 */
export function parsePixelRuns(markup: string): PixelRun[] {
  const runs: PixelRun[] = [];
  for (const path of markup.matchAll(/<path d="([^"]+)" fill="(#[0-9a-f]{6})"/gi)) {
    const [, d, color] = path;
    for (const rect of d.matchAll(/M(\d+) (\d+)h(\d+)v(\d+)H\d+z/g)) {
      runs.push({
        x: Number(rect[1]),
        y: Number(rect[2]),
        width: Number(rect[3]),
        height: Number(rect[4]),
        color: color.toLowerCase(),
      });
    }
  }
  return runs;
}

/**
 * A chest in a free tint. The kit recolours chests by luminance through ramps it does not export,
 * so the chest is painted `azure` the kit's way and every colour that palette changed (the metal
 * and the wood's cast) is turned to the tint's hue, scaled by how far the tint is from azure. What
 * azure left alone (outlines, shine) stays as the kit draws it.
 */
function tintedChest(sprite: string, kind: ItemKind, tint: ItemTint): string {
  const hexes = /#[0-9a-f]{6}/gi;
  const percent = (value: number): number => Math.min(100, Math.max(0, value));
  const source = [...sprite.matchAll(hexes)].map(match => match[0].toLowerCase());
  const azure = [...applyItemVariant(sprite, kind, 'azure').matchAll(hexes)].map(match =>
    match[0].toLowerCase(),
  );
  const target = hsvOf(tint);
  const reference = hsvOf(azureRampOf()[2] ?? tint);
  const recolour = new Map<string, string>();
  source.forEach((hex, index) => {
    const painted = azure[index];
    if (!painted || painted === hex || recolour.has(hex)) return;
    const { s, v } = hsvOf(painted);
    recolour.set(
      hex,
      hsvToHex(
        target.h,
        percent((s * target.s) / Math.max(1, reference.s)),
        percent((v * target.v) / Math.max(1, reference.v)),
      ).toLowerCase(),
    );
  });
  return sprite.replace(hexes, hex => recolour.get(hex.toLowerCase()) ?? hex);
}

/** Lowest HSV value (percent) a free tint is drawn with: darker tints turned the art into a black blot. */
export const MIN_TINT_VALUE = 40;

/**
 * The tint lifted to {@link MIN_TINT_VALUE} when it is darker, keeping its hue and saturation, so
 * a near-black pick still shows the drawing instead of a black silhouette.
 */
export function readableTint(tint: ItemTint): ItemTint {
  const { h, s, v } = hsvOf(tint);
  return v >= MIN_TINT_VALUE ? tint : (hsvToHex(h, s, MIN_TINT_VALUE).toLowerCase() as ItemTint);
}

function hsvOf(hex: string): { h: number; s: number; v: number } {
  const rgb = hexToRgb(hex) ?? { r: 0, g: 0, b: 0 };
  return rgbToHsv(rgb.r, rgb.g, rgb.b);
}
