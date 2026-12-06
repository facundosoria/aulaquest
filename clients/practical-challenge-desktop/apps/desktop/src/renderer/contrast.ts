// WCAG 2.x contrast helpers. Pure, so the token pairs of stylesheets can be checked by unit tests
// (see `contrast.test.ts`): nothing in the live palette can silently drop below AA.

/** Parses `#rgb` or `#rrggbb`. */
export function parseHex(hex: string): readonly [number, number, number] {
  const match = /^#([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(hex.trim());
  if (match?.[1] === undefined) throw new Error(`Not a hex colour: ${hex}`);
  const digits =
    match[1].length === 3
      ? match[1]
          .split('')
          .map((c) => c + c)
          .join('')
      : match[1];
  const n = Number.parseInt(digits, 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

/** Parses `rgba(r, g, b, a)` or `rgb(r, g, b)`. */
export function parseRgb(color: string): readonly [number, number, number, number] {
  const match = /^rgba?\s*\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*([\d.]+)\s*)?\)$/i.exec(
    color.trim(),
  );
  if (!match) throw new Error(`Not an rgb/rgba colour: ${color}`);
  const r = Number.parseInt(match[1] ?? '0', 10);
  const g = Number.parseInt(match[2] ?? '0', 10);
  const b = Number.parseInt(match[3] ?? '0', 10);
  const a = match[4] !== undefined ? Number.parseFloat(match[4]) : 1;
  return [r, g, b, a];
}

/** Composites a foreground (hex or rgba) over a background (hex). */
export function compositeColor(fg: string, bg: string): string {
  const [br, bgG, bb] = parseHex(bg);
  if (fg.trim().startsWith('#')) return fg.trim();
  const [fr, fgG, fb, a] = parseRgb(fg);
  const r = Math.round(fr * a + br * (1 - a));
  const g = Math.round(fgG * a + bgG * (1 - a));
  const b = Math.round(fb * a + bb * (1 - a));
  const hex = ((1 << 24) + (r << 16) + (g << 8) + b).toString(16).slice(1);
  return `#${hex}`;
}

function channel(value: number): number {
  const s = value / 255;
  return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
}

/** Relative luminance of a colour. */
export function luminance(hex: string): number {
  const [r, g, b] = parseHex(hex);
  return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b);
}

/** Contrast ratio between two colours, 1 to 21. */
export function contrastRatio(a: string, b: string): number {
  const la = luminance(a);
  const lb = luminance(b);
  const [hi, lo] = la >= lb ? [la, lb] : [lb, la];
  return (hi + 0.05) / (lo + 0.05);
}

/** WCAG AA for normal text. */
export const AA_TEXT = 4.5;
/** WCAG AA for large text and for the parts of a control that need to be perceivable. */
export const AA_NON_TEXT = 3;

/**
 * Reads CSS declarations out of a CSS block, composites rgba() values over the surface,
 * and resolves `--name: var(--other);` aliases to the hex they point at.
 */
export function parseTokens(
  block: string,
  baseTokens?: Readonly<Record<string, string>>,
): Readonly<Record<string, string>> {
  const tokens: Record<string, string> = { ...(baseTokens ?? {}) };
  for (const match of block.matchAll(
    /--([a-z0-9-]+)\s*:\s*(#[0-9a-fA-F]{3,6}|rgba?\([^)]+\))\s*;/g,
  )) {
    const [, name, value] = match;
    if (name !== undefined && value !== undefined) tokens[name] = value;
  }
  const surface =
    tokens['bg-surface'] ?? tokens['surface'] ?? tokens['bg-app'] ?? tokens['bg'] ?? '#000000';
  for (const [k, v] of Object.entries(tokens)) {
    if (v.startsWith('rgba') || v.startsWith('rgb')) {
      tokens[k] = compositeColor(v, surface);
    }
  }
  const aliases = [
    ...block.matchAll(
      /--([a-z0-9-]+)\s*:\s*var\(--([a-z0-9-]+)(?:,\s*(?:var\(--([a-z0-9-]+)\)|([^;)]+)))?\)\s*;/g,
    ),
  ];
  for (let pass = 0; pass < 6; pass += 1) {
    for (const [, name, target, fallbackVar, fallbackVal] of aliases) {
      if (name === undefined) continue;
      const value = target !== undefined ? tokens[target] : undefined;
      if (value !== undefined) {
        tokens[name] = value;
      } else if (fallbackVar !== undefined && tokens[fallbackVar] !== undefined) {
        tokens[name] = tokens[fallbackVar];
      } else if (fallbackVal !== undefined && fallbackVal.trim().startsWith('#')) {
        tokens[name] = fallbackVal.trim();
      }
    }
  }
  return tokens;
}
