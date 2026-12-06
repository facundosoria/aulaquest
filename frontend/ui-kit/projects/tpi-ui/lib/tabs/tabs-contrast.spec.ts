import { describe, expect, it } from 'vitest';
import { contrastRatio } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The active tab label is drawn in `--text-primary` (the accent only marks the underline) and must keep WCAG AA (4.5:1) against both
 * `--bg-app` and `--bg-surface` in every theme and appearance. Tokens are read from theme.css,
 * so a changed colour fails here. A user-picked accent cannot lower it.
 */
describe('active tab contrast', () => {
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

  it('styles the active tab label with the text colour, bold weight and an accent underline', () => {
    expect(kit).toMatch(
      /\.tpi-tab\[aria-selected='true'\],\s*\.tpi-tab\[aria-current='page'\]\s*\{[^}]*color:\s*var\(--text-primary\);[^}]*font-weight:\s*700;[^}]*border-color:\s*var\(--border-highlight\);/,
    );
  });

  it('styles the active sub-tab with the text colour, bold weight, surface fill and outline', () => {
    expect(kit).toMatch(
      /\.tpi-tabs-sub \.tpi-tab\[aria-selected='true'\],\s*\.tpi-tabs-sub \.tpi-tab\[aria-current='page'\]\s*\{[^}]*color:\s*var\(--text-primary\);[^}]*font-weight:\s*700;[^}]*background:\s*var\(--bg-surface\);[^}]*border-color:\s*var\(--text-muted\);/,
    );
  });

  it('keeps inactive sub-tabs unoutlined in forced colours', () => {
    expect(kit).toMatch(
      /@media \(forced-colors: active\)\s*\{[^@]*\.tpi-tabs-sub \.tpi-tab\s*\{\s*border-color:\s*Canvas;/,
    );
  });

  it.each([
    ['arcade light', [light]],
    // The light block is also `:root`, so dark themes inherit whatever they do not redeclare.
    ['arcade dark', [light, dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [light, dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [light, dark, sober, soberDark]],
  ] as const)('keeps the active tab text at 4.5:1 or more in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    const text = theme['--text-primary'];
    for (const surface of ['--bg-app', '--bg-surface']) {
      expect(contrastRatio(text, theme[surface]), `${text} / ${surface}`).toBeGreaterThanOrEqual(
        4.5,
      );
    }
  });

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [light, dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [light, dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [light, dark, sober, soberDark]],
  ] as const)('keeps the active sub-tab outline at 3:1 or more in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    const outline = theme['--text-muted'];
    for (const surface of ['--bg-app', '--bg-surface']) {
      expect(
        contrastRatio(outline, theme[surface]),
        `${outline} / ${surface}`,
      ).toBeGreaterThanOrEqual(3);
    }
  });

  it('styles the selected tab of variant="buttons" with the primary fill and its on-colour', () => {
    const tabs = readFileSync('projects/tpi-ui/lib/tabs/tabs.css', 'utf8') as string;
    expect(tabs).toMatch(
      /\.tpi-tabs-buttons \.tpi-tab\[aria-selected='true'\]\s*\{[^}]*background:\s*var\(--accent-primary-fill\);[^}]*color:\s*var\(--on-accent-primary\);/,
    );
  });

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [light, dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [light, dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [light, dark, sober, soberDark]],
  ] as const)(
    'keeps the selected tab of variant="buttons" at 4.5:1 or more in %s',
    (_, selectors) => {
      const theme = tokens([...selectors]);
      const text = theme['--on-accent-primary'];
      const fill = theme['--accent-primary-fill'];
      expect(contrastRatio(text, fill), `${text} / ${fill}`).toBeGreaterThanOrEqual(4.5);
    },
  );
});
