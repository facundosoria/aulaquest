import { describe, expect, it } from 'vitest';
import { contrastRatio } from './accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The focus ring is drawn in `--focus-ring-color` and must keep 3:1 (WCAG 1.4.11, non-text
 * contrast) against both `--bg-app` and `--bg-surface` in every theme and appearance. Tokens are
 * read from theme.css, so a changed colour fails here. The ring colour resolves through
 * `--focus-ring-color` to `--accent-primary-fill`, mirroring the cascade.
 */
describe('focus ring', () => {
  const css = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;
  const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = css.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(css.slice(start, css.indexOf('}', start)));
      start = css.indexOf(`${selector} {`, start + 1);
    }
    expect(bodies.length, `${selector} block in theme.css`).toBeGreaterThan(0);
    return bodies.join('\n');
  };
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

  it('defines the ring tokens once, on :root', () => {
    expect(block(':root')).toMatch(/--focus-ring-color:\s*var\(--accent-primary-fill\);/);
    expect(block(':root')).toMatch(/--focus-ring-width:\s*2px;/);
    expect(block(':root')).toMatch(/--focus-ring-offset:\s*2px;/);
  });

  it('gives every focusable control a ring by default, with no specificity', () => {
    expect(kit).toMatch(
      /:where\([^{]*\bbutton\b[^{]*\bsummary\b[^{]*\):focus-visible\s*\{[^}]*outline:\s*var\(--focus-ring-width\)\s+solid\s+var\(--focus-ring-color\);[^}]*outline-offset:\s*var\(--focus-ring-offset\);/,
    );
  });

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [light, dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [light, dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [light, dark, sober, soberDark]],
  ] as const)('keeps the ring at 3:1 or more against the surfaces in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    // `--focus-ring-color` is `var(--accent-primary-fill)` unless a theme overrides it with a hex.
    const ring = theme['--focus-ring-color'] ?? theme['--accent-primary-fill'];
    for (const surface of ['--bg-app', '--bg-surface']) {
      expect(contrastRatio(ring, theme[surface]), `${ring} / ${surface}`).toBeGreaterThanOrEqual(3);
    }
  });
});
