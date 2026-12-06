import { describe, expect, it } from 'vitest';
import { contrastRatio } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The `pill` appearance draws muted text on `--bg-surface-alt` and `--on-accent-primary` on
 * `--accent-primary-fill`. Both must keep WCAG AA (4.5:1) in every theme and appearance.
 * Tokens are read from theme.css, so a changed colour fails here.
 */
describe('filter chips pill contrast', () => {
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
  const tokens = (selectors: string[]): Record<string, string> =>
    Object.assign(
      {},
      ...selectors.map(selector =>
        Object.fromEntries(
          [...block(selector).matchAll(/(--[\w-]+):\s*(#[0-9a-fA-F]{6})/g)].map(m => [m[1], m[2]]),
        ),
      ),
    );

  const light = ":root[data-theme='light']";
  const dark = ":root[data-theme='dark']";
  const sober = ":root[data-appearance='sober']";
  const soberDark = ":root[data-appearance='sober'][data-theme='dark']";

  const themes: Record<string, string[]> = {
    'arcade light': [light],
    'arcade dark': [dark],
    'sober light': [light, sober],
    'sober dark': [dark, sober, soberDark],
  };

  for (const [name, selectors] of Object.entries(themes)) {
    it(`keeps unselected and selected chips at AA in ${name}`, () => {
      const t = tokens(selectors);
      expect(
        contrastRatio(t['--text-muted'], t['--bg-surface-alt']),
        'unselected',
      ).toBeGreaterThanOrEqual(4.5);
      expect(
        contrastRatio(t['--on-accent-primary'], t['--accent-primary-fill']),
        'selected',
      ).toBeGreaterThanOrEqual(4.5);
    });
  }
});
