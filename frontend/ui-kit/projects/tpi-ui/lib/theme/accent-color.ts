/** Dark text colour used on top of a light accent fill. */
const DARK_TEXT = '#0f172a';
const LIGHT_TEXT = '#ffffff';

/**
 * Normalises `rgb`, `#rgb`, `rrggbb` or `#rrggbb` to lower case `#rrggbb`.
 * @returns The normalised colour, or `null` when the value is not a hex colour.
 */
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

/** Trims any CSS colour value, including functional colours and custom-property references. */
export function normalizeCssColor(value: string | null | undefined): string | null {
  const raw = (value ?? '').trim();
  return raw || null;
}

function channels(hex: string): [number, number, number] {
  const n = parseInt(hex.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

function toHex([r, g, b]: [number, number, number]): string {
  return '#' + [r, g, b].map(c => Math.round(c).toString(16).padStart(2, '0')).join('');
}

/** WCAG relative luminance of a `#rrggbb` colour, from 0 (black) to 1 (white). */
export function luminance(hex: string): number {
  const [r, g, b] = channels(hex).map(c => {
    const s = c / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** WCAG contrast ratio between two `#rrggbb` colours, from 1 to 21. */
export function contrastRatio(a: string, b: string): number {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

/**
 * Text colour (white or near black) for `fill`: white when it reaches AA (the kit's convention),
 * else near black when it does, else whichever reads better, preferring white when they are close.
 */
export function onColor(fill: string): string {
  const light = contrastRatio(fill, LIGHT_TEXT);
  const dark = contrastRatio(fill, DARK_TEXT);
  if (light >= 4.5) return LIGHT_TEXT;
  if (dark >= 4.5) return DARK_TEXT;
  return light + 0.5 >= dark ? LIGHT_TEXT : DARK_TEXT;
}

/**
 * Fill and text colour for a button-like surface. The text is white or near black, whichever
 * reads best; when that is still under the 4.5:1 of WCAG AA (mid tones such as `#0284c7`), the
 * fill is darkened or lightened just enough, keeping its hue.
 */
export function readableFill(hex: string): { fill: string; on: string } {
  const on = onColor(hex);
  return { fill: ensureContrast(hex, on, 4.5, on === LIGHT_TEXT ? 'darker' : 'lighter'), on };
}

/**
 * Moves `hex` towards white (`lighter`) or black (`darker`), keeping its hue, until it reads
 * at least `min`:1 against `background`. A colour that already passes is returned untouched.
 */
export function ensureContrast(
  hex: string,
  background: string,
  min: number,
  direction: 'lighter' | 'darker',
): string {
  if (contrastRatio(hex, background) >= min) return hex;
  const target: [number, number, number] = direction === 'lighter' ? [255, 255, 255] : [0, 0, 0];
  const base = channels(hex);
  for (let step = 1; step <= 50; step++) {
    const t = step / 50;
    const mixed = toHex(base.map((c, i) => c + (target[i] - c) * t) as [number, number, number]);
    if (contrastRatio(mixed, background) >= min) return mixed;
  }
  return toHex(target);
}

/** Mixes `hex` with `base` in sRGB, `amount` (0 to 1) being the share of `hex`. */
export function mix(hex: string, base: string, amount: number): string {
  const a = channels(hex);
  const b = channels(base);
  return toHex(a.map((c, i) => b[i] + (c - b[i]) * amount) as [number, number, number]);
}

/** `rgba()` string of `hex` with the given alpha. */
export function withAlpha(hex: string, alpha: number): string {
  const [r, g, b] = channels(hex);
  return `rgba(${r}, ${g}, ${b}, ${alpha})`;
}
