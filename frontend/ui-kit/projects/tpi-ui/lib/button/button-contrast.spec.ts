import { describe, expect, it } from 'vitest';
import { contrastRatio } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * Text on a filled button must reach WCAG AA (4.5:1) in every theme and appearance, also while
 * hovered: kit.css applies `filter: brightness(1.08)` to the whole button, so both the fill and the
 * text get lighter, which lowers the contrast of white text on a lightened fill. Reading the tokens from theme.css means a changed colour fails here.
 */
describe('filled button contrast', () => {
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
  const brighten = (hex: string): string =>
    '#' +
    [1, 3, 5]
      .map(i => Math.min(255, Math.round(parseInt(hex.slice(i, i + 2), 16) * 1.08)))
      .map(v => v.toString(16).padStart(2, '0'))
      .join('');

  const light = ":root[data-theme='light']";
  const dark = ":root[data-theme='dark']";
  const sober = ":root[data-appearance='sober']";
  const soberDark = ":root[data-appearance='sober'][data-theme='dark']";
  const neon = (theme: string) =>
    `:root:not([data-appearance='sober'])[data-palette='neon'][data-theme='${theme}']`;
  const variants = ['primary', 'secondary', 'gold', 'success', 'danger'];
  const cbLight = "html:root[data-vision='colorblind']";
  const cbDark = "html:root[data-vision='colorblind'][data-theme='dark']";

  // The secondary button is bordered, not filled; its tokens still fill badges and avatars.
  const filledButtons = variants.filter(variant => variant !== 'secondary');
  const kitRules = () =>
    [
      ...(readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string)
        .replace(/\/\*[\s\S]*?\*\//g, '')
        .matchAll(/([^{}]+)\{([^{}]*)\}/g),
    ].map(m => ({
      selectors: m[1].split(',').map(s => s.trim()),
      body: m[2].trim(),
    }));

  // The hover checks below model `brightness(1.08)`; a variant hovered any other way would pass
  // here while failing on screen, so kit.css must hover every filled variant exactly like that.
  it('hovers every filled variant only with brightness(1.08)', () => {
    const rules = kitRules();
    for (const variant of filledButtons) {
      const hovers = rules.filter(rule => rule.selectors.includes(`.tpi-btn-${variant}:hover`));
      expect(
        hovers.map(rule => rule.body),
        `.tpi-btn-${variant}:hover in kit.css`,
      ).toEqual(['filter: brightness(1.08);']);
    }
  });

  it('draws the secondary button as primary text on a transparent, bordered background', () => {
    const body = kitRules().find(rule => rule.selectors.includes('.tpi-btn-secondary'))?.body;
    expect(body).toContain('background: transparent;');
    expect(body).toContain('color: var(--text-primary);');
    expect(body).toContain('border-color: var(--border-control);');
  });

  it('marks the secondary hover with the highlight border, not only a near-page fill', () => {
    const body = kitRules().find(rule => rule.selectors.includes('.tpi-btn-secondary:hover'))?.body;
    expect(body).toContain('border-color: var(--border-highlight);');
  });

  it('draws the gold button with the secondary look in sober', () => {
    const rule = (selector: string) =>
      kitRules().find(r => r.selectors.includes(`:root[data-appearance='sober'] ${selector}`))
        ?.body;
    expect(rule('.tpi-btn-gold')).toContain('background: transparent;');
    expect(rule('.tpi-btn-gold')).toContain('border-color: var(--border-control);');
    expect(rule('.tpi-btn-gold:hover')).toContain('filter: none;');
  });

  // The secondary button and the search bar draw their outline with --border-control, so it must
  // reach WCAG 1.4.11 (3:1) on every surface they can sit on.
  it.each([
    ['arcade light', [light]],
    ['arcade dark', [dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [dark, sober, soberDark]],
    ['colorblind arcade light', [light, cbLight]],
    ['colorblind arcade dark', [dark, cbLight, cbDark]],
    ['colorblind sober light', [light, sober, cbLight]],
    ['colorblind sober dark', [dark, sober, soberDark, cbLight, cbDark]],
  ] as const)('keeps the field border at 3:1 or more on every surface in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    const border = theme['--border-control'];
    expect(border, '--border-control as #rrggbb').toMatch(/^#[0-9a-fA-F]{6}$/);
    for (const surface of ['--bg-app', '--bg-surface', '--bg-surface-alt']) {
      expect(
        contrastRatio(border, theme[surface]),
        `--border-control on ${surface}`,
      ).toBeGreaterThanOrEqual(3);
    }
  });

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [dark, sober, soberDark]],
    ['colorblind arcade light', [light, cbLight]],
    ['colorblind arcade dark', [dark, cbLight, cbDark]],
    ['colorblind sober light', [light, sober, cbLight]],
    ['colorblind sober dark', [dark, sober, soberDark, cbLight, cbDark]],
  ] as const)('keeps every variant at 4.5:1 or more in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    for (const variant of variants) {
      const fill = theme[`--accent-${variant}-fill`];
      const text = theme[`--on-accent-${variant}`];
      // Only #rrggbb tokens are parsed; anything else must fail with a clear message, not NaN maths.
      expect(fill, `--accent-${variant}-fill as #rrggbb`).toMatch(/^#[0-9a-fA-F]{6}$/);
      expect(text, `--on-accent-${variant} as #rrggbb`).toMatch(/^#[0-9a-fA-F]{6}$/);
      expect(contrastRatio(fill, text), `${variant} ${fill} / ${text}`).toBeGreaterThanOrEqual(4.5);
      expect(
        contrastRatio(theme['--text-primary'], theme['--bg-surface']),
        'neutral solid',
      ).toBeGreaterThanOrEqual(4.5);
      expect(
        contrastRatio(brighten(fill), brighten(text)),
        `${variant} hover ${fill} / ${text}`,
      ).toBeGreaterThanOrEqual(4.5);
    }
  });
});
