import { describe, expect, it } from 'vitest';
import { contrastRatio, mix } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * `accent` and `accentHeader` promise WCAG AA with any color the consumer passes. The extreme
 * accents below are the worst cases. Everything the CSS decides is read from `disclosure.css`
 * (the shares of accent that are mixed in, the tokens they are mixed with, and which text and
 * focus-ring tokens the tinted header remaps), and the colours from `theme.css`. So raising a
 * share, changing a base token or deleting a remap fails here, instead of passing with numbers
 * copied into the spec.
 */
describe('disclosure accent contrast', () => {
  const read = (path: string): string => readFileSync(path, 'utf8') as string;
  const themeCss = read('projects/tpi-ui/lib/styles/theme.css');
  const disclosureCss = read('projects/tpi-ui/lib/disclosure/disclosure.css');

  // --- theme.css: the colours -------------------------------------------------------------------

  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = themeCss.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(themeCss.slice(start, themeCss.indexOf('}', start)));
      start = themeCss.indexOf(`${selector} {`, start + 1);
    }
    expect(bodies.length, `${selector} block in theme.css`).toBeGreaterThan(0);
    return bodies.join('\n');
  };
  /** Raw values, a hex colour or a `var(--other)` reference, merged in the order given. */
  const rawTokens = (selectors: string[]): Record<string, string> =>
    Object.assign(
      {},
      ...selectors.map(selector =>
        Object.fromEntries(
          [...block(selector).matchAll(/(--[\w-]+):\s*(#[0-9a-fA-F]{6}|var\(--[\w-]+\))/g)].map(
            m => [m[1], m[2]],
          ),
        ),
      ),
    );
  /** The hex colour of a token, following `var()` references. */
  const colour = (tokens: Record<string, string>, name: string): string => {
    let value = tokens[name];
    for (let hops = 0; value?.startsWith('var(') && hops < 5; hops++) {
      value = tokens[value.slice(4, -1)];
    }
    expect(value, `${name} resolves to a colour`).toMatch(/^#[0-9a-f]{6}$/i);
    return value;
  };

  // --- disclosure.css: the decisions ------------------------------------------------------------

  /** Body of the first rule whose selector list contains `selector`. */
  const rule = (selector: string): string => {
    const at = disclosureCss.indexOf(selector);
    expect(at, `${selector} in disclosure.css`).toBeGreaterThanOrEqual(0);
    const open = disclosureCss.indexOf('{', at);
    return disclosureCss.slice(open + 1, disclosureCss.indexOf('}', open));
  };
  const one = (text: string, pattern: RegExp, what: string): RegExpMatchArray => {
    const found = text.match(pattern);
    expect(found, what).not.toBeNull();
    return found as RegExpMatchArray;
  };

  const chip = rule('.has-accent > .head > .order');
  const chipText = one(chip, /\n\s*color:\s*var\((--[\w-]+)\)/, 'chip text colour')[1];
  const chipFill = one(
    chip,
    /background:\s*color-mix\(in srgb, var\(--disclosure-accent\) (\d+)%,\s*var\((--[\w-]+)\)\)/,
    'chip background mix',
  );
  const chipBorder = one(
    chip,
    /border:[^;]*color-mix\(in srgb, var\(--disclosure-accent\) (\d+)%,\s*var\((--[\w-]+)\)\)/,
    'chip border mix',
  );

  const header = rule('.has-accent-header > .head {');
  const lightHeader = rule(":host-context([data-theme='light']) .has-accent-header > .head");
  const darkTint = Number(one(header, /--disclosure-header-tint:\s*(\d+)%/, 'dark tint')[1]) / 100;
  const lightTint =
    Number(one(lightHeader, /--disclosure-header-tint:\s*(\d+)%/, 'light tint')[1]) / 100;
  /** What the tinted header remaps, or `null` when it leaves the theme's own token in place. */
  const remap = (property: string): string | null =>
    header.match(new RegExp(`${property}:\\s*var\\((--[\\w-]+)\\)`))?.[1] ?? null;
  const mutedToken = remap('--text-muted');
  const ringToken = remap('--focus-ring-color');

  // --- the checks ---------------------------------------------------------------------------------

  const light = ":root[data-theme='light']";
  const dark = ":root[data-theme='dark']";
  const sober = ":root[data-appearance='sober']";
  const soberDark = ":root[data-appearance='sober'][data-theme='dark']";

  const themes: Record<string, { selectors: string[]; tint: number }> = {
    'arcade light': { selectors: [light], tint: lightTint },
    'arcade dark': { selectors: [dark], tint: darkTint },
    'sober light': { selectors: [light, sober], tint: lightTint },
    'sober dark': { selectors: [dark, sober, soberDark], tint: darkTint },
  };

  const accents: Record<string, string> = {
    white: '#ffffff',
    black: '#000000',
    red: '#ff0000',
    green: '#00ff00',
    blue: '#0000ff',
    yellow: '#ffff00',
    magenta: '#ff00ff',
    cyan: '#00ffff',
    grey: '#808080',
  };

  it('reads the shares and the remaps it checks from the stylesheet', () => {
    expect(lightTint).toBeGreaterThan(darkTint);
    expect(Number(chipFill[1])).toBeGreaterThan(0);
    expect(Number(chipBorder[1])).toBeGreaterThan(0);
  });

  it('keeps remapping muted text and the focus ring on the tinted header', () => {
    // Without these the header would use the theme's own tokens, which the tint can push below AA.
    expect(mutedToken, '--text-muted remap').not.toBeNull();
    expect(ringToken, '--focus-ring-color remap').not.toBeNull();
  });

  for (const [themeName, { selectors, tint }] of Object.entries(themes)) {
    describe(themeName, () => {
      const t = rawTokens(selectors);
      const c = (name: string): string => colour(t, name);
      /** Effective colour: the remapped token if the header remaps it, otherwise the theme's. */
      const effective = (remapped: string | null, themeToken: string): string =>
        c(remapped ?? themeToken);

      for (const [accentName, accent] of Object.entries(accents)) {
        it(`keeps the order chip and icon tile at AA with a ${accentName} accent`, () => {
          const fill = mix(accent, c(chipFill[2]), Number(chipFill[1]) / 100);
          expect(contrastRatio(c(chipText), fill), 'text on chip').toBeGreaterThanOrEqual(4.5);
          const border = mix(accent, c(chipBorder[2]), Number(chipBorder[1]) / 100);
          expect(
            contrastRatio(border, c('--bg-surface')),
            'chip border on the surface',
          ).toBeGreaterThanOrEqual(3);
        });

        // The header is transparent when `flush`, so it can sit on the page, on a surface, or on the
        // hover surface; all three are the worst case of some layout.
        for (const ground of ['--bg-app', '--bg-surface', '--bg-surface-alt']) {
          it(`keeps the tinted header at AA over ${ground} with a ${accentName} accent`, () => {
            const tinted = mix(accent, c(ground), tint);
            expect(
              contrastRatio(c('--text-primary'), tinted),
              'text on header',
            ).toBeGreaterThanOrEqual(4.5);
            expect(
              contrastRatio(effective(mutedToken, '--text-muted'), tinted),
              'muted text on header',
            ).toBeGreaterThanOrEqual(4.5);
            expect(
              contrastRatio(effective(ringToken, '--focus-ring-color'), tinted),
              'focus ring on header',
            ).toBeGreaterThanOrEqual(3);
          });
        }
      }
    });
  }

  describe('section appearance', () => {
    const sectionHead = rule('.shell.is-section.is-open > .head {');
    const sectionHover = rule('.shell.is-section.is-open > .head:has(> .title .toggle:hover)');
    const sectionBorder = rule('.shell.is-section.is-open {');
    const restTint =
      Number(
        one(
          sectionHead,
          /background:\s*color-mix\(in srgb, var\(--accent-primary\) (\d+)%/,
          'section rest tint',
        )[1],
      ) / 100;
    const hoverTint =
      Number(
        one(
          sectionHover,
          /background:\s*color-mix\(in srgb, var\(--accent-primary\) (\d+)%/,
          'section hover tint',
        )[1],
      ) / 100;
    const sectionMuted = sectionHead.match(/--text-muted:\s*var\((--[\w-]+)\)/)?.[1] ?? null;
    const sectionRing = sectionHead.match(/--focus-ring-color:\s*var\((--[\w-]+)\)/)?.[1] ?? null;

    it('derives the border from --accent-primary, keeps the bar at full strength and remaps muted text and focus ring', () => {
      expect(sectionBorder).toContain(
        'border-color: color-mix(in srgb, var(--accent-primary) 50%, var(--bg-surface))',
      );
      expect(sectionHead).toContain('border-left: 4px solid var(--accent-primary)');
      expect(sectionMuted).not.toBeNull();
      expect(sectionRing).not.toBeNull();
    });

    for (const [themeName, { selectors }] of Object.entries(themes)) {
      it(`keeps the bar, text, muted text, and focus ring above contrast thresholds in ${themeName}`, () => {
        const t = rawTokens([':root', ...selectors]);
        const c = (name: string): string => colour(t, name);
        const accent = c('--accent-primary');
        const surface = c('--bg-surface');
        const text = c('--text-primary');
        const muted = c(sectionMuted ?? '--text-muted');
        const ring = c(sectionRing ?? '--focus-ring-color');

        expect(contrastRatio(accent, surface), 'bar on surface').toBeGreaterThanOrEqual(3);

        for (const [sampleName, accentSample] of [
          ['theme', accent],
          ...Object.entries(accents),
        ] as const) {
          for (const [label, share] of [
            ['rest', restTint],
            ['hover', hoverTint],
          ] as const) {
            const headBg = mix(accentSample, surface, share);
            expect(
              contrastRatio(text, headBg),
              `text on ${label} (${sampleName})`,
            ).toBeGreaterThanOrEqual(4.5);
            expect(
              contrastRatio(muted, headBg),
              `muted text on ${label} (${sampleName})`,
            ).toBeGreaterThanOrEqual(4.5);
            expect(
              contrastRatio(ring, headBg),
              `focus ring on ${label} (${sampleName})`,
            ).toBeGreaterThanOrEqual(3);
          }
        }
      });
    }
  });
});
