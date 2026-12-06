import { describe, expect, it } from 'vitest';
import { contrastRatio, mix } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericMarketHeroTone } from './market-hero';

/**
 * Every tone of `GenericMarketHero` takes its gradient and foreground from the theme's token pairs
 * (`--accent-*-fill` / `--on-accent-*`, and `--bg-surface-alt` / `--text-primary` for `neutral`),
 * and remaps `--focus-ring-color` to `--hero-fg` so the dots stay visible on keyboard focus.
 */
describe('market hero contrast', () => {
  const themeCss = (readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string).replace(
    /\r\n/g,
    '\n',
  );
  const heroCss = (
    readFileSync('projects/tpi-ui/lib/market-hero/market-hero.css', 'utf8') as string
  ).replace(/\r\n/g, '\n');
  const flat = themeCss.replace(/\(\s+/g, '(').replace(/\s+\)/g, ')');

  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = flat.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(flat.slice(start, flat.indexOf('}', start)));
      start = flat.indexOf(`${selector} {`, start + 1);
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

  const rule = (selector: string): string => {
    const at = heroCss.indexOf(selector);
    expect(at, `${selector} in market-hero.css`).toBeGreaterThanOrEqual(0);
    const open = heroCss.indexOf('{', at);
    return heroCss.slice(open + 1, heroCss.indexOf('}', open));
  };

  const parseTone = (selector: string) => {
    const body = rule(selector);
    const fromTok = body.match(/--hero-from:\s*var\((--[\w-]+)\)/)?.[1];
    const toMix = body.match(
      /--hero-to:\s*color-mix\(in srgb,\s*var\((--[\w-]+)\)\s*(\d+)%,\s*var\((--[\w-]+)\)\)/,
    );
    const fgTok = body.match(/--hero-fg:\s*var\((--[\w-]+)\)/)?.[1];
    expect(fromTok, `${selector} --hero-from`).toBeTruthy();
    expect(toMix, `${selector} --hero-to`).toBeTruthy();
    expect(fgTok, `${selector} --hero-fg`).toBeTruthy();
    return {
      fromTok: fromTok!,
      toBaseTok: toMix![1],
      toShare: Number(toMix![2]) / 100,
      toMixTok: toMix![3],
      fgTok: fgTok!,
    };
  };

  const toneRules: Record<GenericMarketHeroTone, ReturnType<typeof parseTone>> = {
    primary: parseTone('.hero,\n.tone-primary'),
    secondary: parseTone('.tone-secondary'),
    danger: parseTone('.tone-danger'),
    gold: parseTone('.tone-gold'),
    success: parseTone('.tone-success'),
    neutral: parseTone('.tone-neutral'),
  };

  const light = ":root[data-theme='light']";
  const dark = ":root[data-theme='dark']";
  const sober = ":root[data-appearance='sober']";
  const soberDark = ":root[data-appearance='sober'][data-theme='dark']";
  const neon = (theme: string) =>
    `:root:not([data-appearance='sober'])[data-palette='neon'][data-theme='${theme}']`;
  const cbLight = "html:root[data-vision='colorblind']";
  const cbElecLight =
    "html:root[data-vision='colorblind']:not([data-appearance='sober']):not([data-palette='neon'][data-theme='light']):not([data-theme='dark'])";
  const cbSoberLight =
    "html:root[data-vision='colorblind'][data-appearance='sober']:not([data-theme='dark'])";
  const cbDark = "html:root[data-vision='colorblind'][data-theme='dark']";
  const cbElecDark =
    "html:root[data-vision='colorblind'][data-theme='dark']:not([data-appearance='sober']):not([data-palette='neon'])";

  it('uses no hardcoded hex or rgb literals and remaps the dot focus ring to --hero-fg', () => {
    const clean = heroCss.replace(/\/\*[\s\S]*?\*\//g, '');
    expect(clean).not.toMatch(/#[0-9a-fA-F]{3,8}\b/);
    expect(clean).not.toMatch(/\brgba?\(/i);
    expect(rule('.hero {')).toMatch(/--focus-ring-color:\s*var\(--hero-fg\)/);
    expect(rule('.dot:focus-visible')).toMatch(
      /outline:\s*var\(--focus-ring-width\)\s+solid\s+var\(--focus-ring-color\)/,
    );
    expect(rule('.dot:focus-visible')).toMatch(/outline-offset:\s*var\(--focus-ring-offset\)/);
  });

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [light, dark]],
    ['arcade neon light', [light, neon('light')]],
    ['arcade neon dark', [light, dark, neon('dark')]],
    ['sober light', [light, sober]],
    ['sober dark', [light, dark, sober, soberDark]],
    ['colorblind arcade light', [light, cbLight, cbElecLight]],
    ['colorblind arcade dark', [light, dark, cbDark, cbElecDark]],
    ['colorblind sober light', [light, sober, cbLight, cbSoberLight]],
    ['colorblind sober dark', [light, dark, sober, soberDark, cbDark]],
  ] as const)(
    'keeps all six hero tones and focus rings at WCAG AA in %s',
    (themeName, selectors) => {
      const t = tokens([...selectors]);
      for (const [tone, spec] of Object.entries(toneRules)) {
        const fg = t[spec.fgTok];
        const from = t[spec.fromTok];
        const to = mix(t[spec.toBaseTok], t[spec.toMixTok], spec.toShare);
        expect(contrastRatio(fg, from), `${themeName} ${tone} from`).toBeGreaterThanOrEqual(4.5);
        expect(contrastRatio(fg, to), `${themeName} ${tone} to`).toBeGreaterThanOrEqual(4.5);
        // Focus ring uses --hero-fg, so it exceeds 3:1 non-text contrast across every gradient stop.
        expect(contrastRatio(fg, from), `${themeName} ${tone} ring from`).toBeGreaterThanOrEqual(3);
        expect(contrastRatio(fg, to), `${themeName} ${tone} ring to`).toBeGreaterThanOrEqual(3);
      }
    },
  );
});
