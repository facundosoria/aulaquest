/** A recommended accent colour, as in the redesign mock. */
export interface AccentPreset {
  readonly id: string;
  /** i18n key of the palette name. */
  readonly labelKey: string;
  readonly hex: string;
  /** Second stop of the swatch gradient. */
  readonly to: string;
}

/** The mock's "Paletas recomendadas". The first one is the default accent. */
export const ACCENT_PRESETS: readonly AccentPreset[] = [
  { id: 'cyber', labelKey: 'core.accentPresets.cyber', hex: '#0284c7', to: '#38bdf8' },
  { id: 'neon', labelKey: 'core.accentPresets.neon', hex: '#8f1f7c', to: '#f43f5e' },
  { id: 'hacker', labelKey: 'core.accentPresets.hacker', hex: '#10b981', to: '#047857' },
  { id: 'gold', labelKey: 'core.accentPresets.gold', hex: '#f59e0b', to: '#d97706' },
  { id: 'violet', labelKey: 'core.accentPresets.violet', hex: '#8b5cf6', to: '#6d28d9' },
];

export const DEFAULT_ACCENT = ACCENT_PRESETS[0].hex;

/** `#rrggbb` (lower case) from `rgb`, `#rgb`, `rrggbb` or `#rrggbb`; `null` if it is not a colour. */
export function normalizeHex(value: string | null | undefined): string | null {
  const raw = (value ?? '').trim().replace(/^#/, '');
  if (!/^[0-9a-fA-F]{3}$|^[0-9a-fA-F]{6}$/.test(raw)) return null;
  const full =
    raw.length === 3
      ? raw
          .split('')
          .map(c => c + c)
          .join('')
      : raw;
  return `#${full.toLowerCase()}`;
}

function channels(hex: string): [number, number, number] {
  const n = parseInt(hex.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

/** Perceived brightness (YIQ), 0 to 255. */
export function brightness(hex: string): number {
  const [r, g, b] = channels(hex);
  return (r * 299 + g * 587 + b * 114) / 1000;
}

/** WCAG relative luminance, 0 (black) to 1 (white). */
function luminance(hex: string): number {
  const [r, g, b] = channels(hex).map(c => {
    const v = c / 255;
    return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

const LIGHT_TEXT = '#ffffff';
const DARK_TEXT = '#0f172a';

/**
 * Text colour that stays readable on top of `hex`: white or dark ink, whichever has the higher
 * WCAG contrast. A mid green or sky blue takes dark text, where white would read below 3:1.
 */
export function contrastOn(hex: string): string {
  const fill = luminance(hex);
  const onWhite = 1.05 / (fill + 0.05);
  const onDark = (fill + 0.05) / (luminance(DARK_TEXT) + 0.05);
  return onWhite >= onDark ? LIGHT_TEXT : DARK_TEXT;
}

/** Rail background of the shell: the accent mixed into the theme's dark base. */
export function sidebarBackground(hex: string, theme: string): string {
  const base = theme === 'light' ? '#1e293b' : '#12141c';
  // Very light colours wash the rail out, so they get a lighter tint.
  const tint = brightness(hex) >= 200 ? 14 : 22;
  return `color-mix(in srgb, ${hex} ${tint}%, ${base})`;
}

export interface Hsv {
  /** Hue, 0 to 360. */
  h: number;
  /** Saturation, 0 to 1. */
  s: number;
  /** Value, 0 to 1. */
  v: number;
}

export function hexToHsv(hex: string): Hsv {
  const [r, g, b] = channels(hex).map(c => c / 255);
  const max = Math.max(r, g, b);
  const d = max - Math.min(r, g, b);
  let h = 0;
  if (d !== 0) {
    if (max === r) h = ((g - b) / d) % 6;
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    // Not rounded: whole degrees would make hex to HSV and back drift by one unit.
    h *= 60;
    if (h < 0) h += 360;
  }
  return { h, s: max === 0 ? 0 : d / max, v: max };
}

export function hsvToHex({ h, s, v }: Hsv): string {
  const f = (n: number): number => {
    const k = (n + h / 60) % 6;
    return v - v * s * Math.max(0, Math.min(k, 4 - k, 1));
  };
  return (
    '#' +
    [f(5), f(3), f(1)]
      .map(c =>
        Math.round(c * 255)
          .toString(16)
          .padStart(2, '0'),
      )
      .join('')
  );
}

/** Grays stay as they are: below this saturation there is no hue to keep. */
const GRAY_SATURATION = 0.15;
const MAX_SATURATION = 0.8;
const MIN_VALUE = 0.5;
const MAX_VALUE = 0.85;

/**
 * The accent a person picked, kept within a range that sits well with the palette: the same hue,
 * with the saturation capped and the brightness taken to a middle band, so a neon green or a pure
 * yellow does not glare and a muddy brown does not go dull. The kit still adjusts the contrast.
 *
 * @param hex colour as `#rrggbb`
 * @returns the moderated colour, or `hex` when it is not a colour or is a gray
 */
export function moderateAccent(hex: string): string {
  const value = normalizeHex(hex);
  if (!value) return hex;
  const { h, s, v } = hexToHsv(value);
  if (s < GRAY_SATURATION) return value;
  return hsvToHex({
    h,
    s: Math.min(s, MAX_SATURATION),
    v: Math.min(MAX_VALUE, Math.max(MIN_VALUE, v)),
  });
}
