import { describe, expect, it } from 'vitest';
import { contrastRatio } from './accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The `--category-*` recipe of `lib/styles/categories.md`: a glyph mixed 35 % toward
 * `--text-primary` over a 22 % tint of its category, and a border mixed 50 %. A glyph must keep
 * 4.5:1 and a border 3:1 in every theme and appearance, so the tables of that document cannot
 * drift into a false claim. Dark and sober themes inherit what they do not redefine from the
 * light block, so it goes first.
 */
describe('category colour contrast', () => {
  const css = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;
  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = css.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(css.slice(start, css.indexOf('}', start)));
      start = css.indexOf(`${selector} {`, start + 1);
    }
    expect(bodies.length, `${selector} block in theme.css`).toBeGreaterThan(0);
    return bodies.join('\n');
  };
  const tokens = (selectors: readonly string[]): Record<string, string> =>
    Object.assign(
      {},
      ...selectors.map(selector =>
        Object.fromEntries(
          [...block(selector).matchAll(/(--[\w-]+):\s*(#[0-9a-fA-F]{6});/g)].map(m => [m[1], m[2]]),
        ),
      ),
    );
  /** `color-mix(in srgb, a share%, b)`: a straight average of the encoded channels. */
  const mix = (a: string, b: string, share: number): string =>
    '#' +
    [1, 3, 5]
      .map(i =>
        Math.round(
          parseInt(a.slice(i, i + 2), 16) * share + parseInt(b.slice(i, i + 2), 16) * (1 - share),
        )
          .toString(16)
          .padStart(2, '0'),
      )
      .join('');

  const categories = [1, 2, 3, 4, 5, 6, 7, 8].map(n => {
    const match = new RegExp(`--category-${n}:\\s*(#[0-9a-fA-F]{6});`).exec(css);
    expect(match, `--category-${n} in theme.css`).not.toBeNull();
    return match![1];
  });

  const light = ":root[data-theme='light']";
  const dark = ":root[data-theme='dark']";
  const sober = ":root[data-appearance='sober']";
  const soberDark = ":root[data-appearance='sober'][data-theme='dark']";

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [light, dark]],
    ['sober light', [light, sober]],
    ['sober dark', [light, dark, sober, soberDark]],
  ] as const)('keeps category glyphs at 4.5:1 and borders at 3:1 in %s', (_, selectors) => {
    const theme = tokens(selectors);
    const surface = theme['--bg-surface'];
    const text = theme['--text-primary'];
    for (const category of categories) {
      const glyph = mix(category, text, 0.35);
      const tint = mix(category, surface, 0.22);
      const border = mix(category, text, 0.5);
      expect(contrastRatio(glyph, tint), `${category} glyph`).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(border, surface), `${category} border`).toBeGreaterThanOrEqual(3);
    }
  });
});
