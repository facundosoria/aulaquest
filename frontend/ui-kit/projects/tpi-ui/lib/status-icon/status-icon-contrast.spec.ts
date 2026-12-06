import { describe, expect, it } from 'vitest';
import { contrastRatio } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The solid status icon is a filled shape on whatever surface holds it, so the fill must reach
 * WCAG 1.4.11 (3:1 non-text contrast) against the app and surface backgrounds in every theme and
 * appearance. The glyph on the fill is covered by button-contrast.spec.ts (same token pairs).
 */
describe('solid status icon contrast', () => {
  const css = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;
  // A selector can open more than one block (sober has a font block and a colour block).
  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = css.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(css.slice(start, css.indexOf('}', start)));
      start = css.indexOf(`${selector} {`, start + 1);
    }
    expect(bodies.length, `${selector} block in theme.css`).toBeGreaterThan(0);
    return bodies.join('\n');
  };
  // Later selectors win, as in the cascade: each theme lists the blocks that apply to it.
  const tokens = (selectors: string[]): Record<string, string> =>
    Object.assign(
      {},
      ...selectors.map(selector =>
        Object.fromEntries(
          [...block(selector).matchAll(/(--[\w-]+):\s*(#[0-9a-fA-F]{6});/g)].map(m => [m[1], m[2]]),
        ),
      ),
    );

  const light = ":root[data-theme='light']";
  const dark = ":root[data-theme='dark']";
  const sober = ":root[data-appearance='sober']";
  const soberDark = ":root[data-appearance='sober'][data-theme='dark']";
  const neon = (theme: string) =>
    `:root:not([data-appearance='sober'])[data-palette='neon'][data-theme='${theme}']`;
  // The fills status-icon.css maps the info, success, warning and danger tones to.
  const fills = ['secondary', 'success', 'gold', 'danger'];

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [dark, sober, soberDark]],
  ] as const)('keeps every fill at 3:1 or more against the backgrounds in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    for (const background of ['--bg-app', '--bg-surface']) {
      expect(theme[background], `${background} as #rrggbb`).toMatch(/^#[0-9a-fA-F]{6}$/);
      for (const variant of fills) {
        const fill = theme[`--accent-${variant}-fill`];
        expect(fill, `--accent-${variant}-fill as #rrggbb`).toMatch(/^#[0-9a-fA-F]{6}$/);
        expect(
          contrastRatio(fill, theme[background]),
          `${variant} ${fill} on ${background} ${theme[background]}`,
        ).toBeGreaterThanOrEqual(3);
      }
    }
  });
});
