import { describe, expect, it } from 'vitest';
import { contrastRatio } from './accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * `--text-muted` is body-size text (unselected segmented options, code block filenames, hints), so
 * it must keep WCAG AA (4.5:1) on every background it sits on: the surface, the app background
 * (segmented tracks) and `--bg-surface-alt` (code blocks), in every theme and appearance. Dark
 * and sober themes inherit what they do not redefine from the light block, so it goes first.
 */
describe('muted text contrast', () => {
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

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [light, dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [light, dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [light, dark, sober, soberDark]],
  ] as const)('keeps --text-muted at 4.5:1 or more in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    for (const background of ['--bg-surface', '--bg-app', '--bg-surface-alt']) {
      expect(
        contrastRatio(theme['--text-muted'], theme[background]),
        `${theme['--text-muted']} / ${background}`,
      ).toBeGreaterThanOrEqual(4.5);
    }
  });
});
