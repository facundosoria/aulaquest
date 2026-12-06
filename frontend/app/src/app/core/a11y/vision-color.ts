import { hexToHsv, normalizeHex } from '../accent/accent-color';

/**
 * Tones a custom color is mapped to in color blind mode. They are ui-kit tokens that the kit
 * remaps and checks under `data-vision` (ui-kit#106, ui-kit#142): they stay distinct from each
 * other for protanopia, deuteranopia and tritanopia, in light and dark.
 */
const SAFE_TONES = {
  primary: 'var(--accent-primary-fill)',
  success: 'var(--accent-success-fill)',
  danger: 'var(--accent-danger-fill)',
  gold: 'var(--accent-gold-fill)',
} as const;

/** Below this saturation a color reads as gray, which every type of color blindness sees. */
const GRAY_SATURATION = 0.15;

/**
 * The color blind safe tone closest to `color`, picked by hue: reds and pinks go to danger,
 * oranges and yellows to gold, greens and teals to success, blues and violets to primary.
 * Grays and values that are not a hex color are returned as they are.
 */
export function colorBlindSafe(color: string | null | undefined): string | null {
  if (!color) return null;
  const hex = normalizeHex(color);
  if (!hex) return color;
  const { h, s } = hexToHsv(hex);
  if (s < GRAY_SATURATION) return color;
  if (h < 20 || h >= 290) return SAFE_TONES.danger;
  if (h < 70) return SAFE_TONES.gold;
  if (h < 180) return SAFE_TONES.success;
  return SAFE_TONES.primary;
}
