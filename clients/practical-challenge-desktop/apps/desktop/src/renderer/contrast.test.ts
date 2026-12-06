import { describe, expect, it, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { AA_NON_TEXT, AA_TEXT, contrastRatio, parseHex, parseTokens } from './contrast';
import { applyAppearance } from './appearance';
import { parseAppearance } from '../shared/appearance';

const tokensCss = readFileSync(
  fileURLToPath(new URL('./styles/tokens.css', import.meta.url)),
  'utf8',
);
const platformThemeCss = readFileSync(
  fileURLToPath(new URL('./styles/platform-theme.css', import.meta.url)),
  'utf8',
).replace(/\/\*[\s\S]*?\*\//g, '');
const appearanceCss = readFileSync(
  fileURLToPath(new URL('./styles/appearance.css', import.meta.url)),
  'utf8',
).replace(/\/\*[\s\S]*?\*\//g, '');

function selectBlocks(css: string, selectors: readonly string[]): string[] {
  return selectors.map((selector) => {
    const bodies = [...css.matchAll(/([^{}]+)\{([^{}]+)\}/g)]
      .filter((match) => match[1]?.split(',').some((part) => part.trim() === selector))
      .map((match) => match[2] ?? '');
    if (bodies.length === 0) throw new Error(`Missing CSS selector: ${selector}`);
    return bodies.join('\n');
  });
}
const appBlock = selectBlocks(appearanceCss, [':root[data-appearance]'])[0] ?? '';

function composeTokens(bodies: readonly string[]): Readonly<Record<string, string>> {
  return parseTokens(bodies.join('\n'), parseTokens(tokensCss));
}

function renderedTokens(
  variant: string,
  bodies: readonly string[],
  accent = 'default',
): Readonly<Record<string, string>> {
  const [view, theme, palette] = variant.split(' · ');
  const appearance = parseAppearance(`${theme}:${view}:${palette}:${accent}`);
  if (appearance === undefined) throw new Error(`Invalid test appearance: ${variant}`);
  const tokens = composeTokens(bodies);
  const properties: Record<string, string> = {};
  const root = Object.assign(new EventTarget(), {
    dataset: {},
    style: {
      removeProperty: (name: string) => {
        Reflect.deleteProperty(properties, name.slice(2));
      },
      setProperty: (name: string, value: string) => {
        properties[name.slice(2)] = value;
      },
    },
  });
  vi.stubGlobal('document', { documentElement: root });
  vi.stubGlobal('getComputedStyle', () => ({
    getPropertyValue: (name: string) => properties[name.slice(2)] ?? tokens[name.slice(2)] ?? '',
  }));
  try {
    applyAppearance(appearance);
    return {
      ...tokens,
      ...properties,
      accent: properties['accent-primary-fill'] ?? tokens['accent'] ?? '',
      focus: properties['accent-link'] ?? '',
    };
  } finally {
    vi.unstubAllGlobals();
  }
}

const VARIANTS: Record<string, readonly string[]> = {};
for (const view of ['arcade', 'sober']) {
  for (const theme of ['light', 'dark']) {
    for (const palette of ['electric', 'neon']) {
      const selectors = [':root'];
      if (theme === 'dark') selectors.push(":root[data-theme='dark']");
      if (palette === 'neon' && view === 'arcade') {
        selectors.push(
          `:root:not([data-appearance='sober'])[data-palette='neon'][data-theme='${theme}']`,
        );
      }
      if (view === 'sober') {
        selectors.push(":root[data-appearance='sober']");
        if (theme === 'dark') selectors.push(":root[data-appearance='sober'][data-theme='dark']");
      }
      VARIANTS[`${view} · ${theme} · ${palette}`] = [
        ...selectBlocks(platformThemeCss, selectors),
        appBlock,
      ];
    }
  }
}

it('ignores unrelated blocks and rejects missing selectors', () => {
  const selectors = [':root', ":root[data-theme='dark']"];
  expect(selectBlocks(`.unrelated { color: red; } ${platformThemeCss}`, selectors)).toEqual(
    selectBlocks(platformThemeCss, selectors),
  );
  expect(() => selectBlocks(platformThemeCss, ['.missing'])).toThrow('Missing CSS selector');
});

it('keeps link states and custom accents readable on both surfaces', () => {
  const flowCss = readFileSync(new URL('./styles/flow.css', import.meta.url), 'utf8');
  for (const state of ['hover', 'active']) {
    const body = selectBlocks(flowCss, [`.link:${state}`]).join('\n');
    expect(body).toContain('color: var(--accent-link)');
  }
  for (const [variant, bodies] of Object.entries(VARIANTS)) {
    for (const accent of ['ffffff', '000000', '10b981', 'f59e0b', '8f1f7c']) {
      const tokens = renderedTokens(variant, bodies, accent);
      for (const surface of ['surface', 'surface-2']) {
        expect(
          contrastRatio(tokens['accent-link'] ?? '', tokens[surface] ?? ''),
        ).toBeGreaterThanOrEqual(AA_TEXT);
      }
      expect(
        contrastRatio(tokens['accent-ink'] ?? '', tokens['accent'] ?? ''),
      ).toBeGreaterThanOrEqual(AA_TEXT);
    }
  }
});

it('composites live tints over the current surface rather than the legacy fallback', () => {
  const tokens = parseTokens('--bg-surface: #ffffff; --badge-bg: rgba(0, 0, 0, 0.5);', {
    surface: '#000000',
  });
  expect(tokens['badge-bg']).toBe('#808080');
});

/** Pairs that carry text (4.5:1). */
const TEXT_PAIRS: readonly (readonly [fg: string, bg: string])[] = [
  ['fg', 'bg'],
  ['fg', 'surface'],
  ['fg', 'surface-2'],
  ['fg', 'code-bg'],
  ['muted', 'bg'],
  ['muted', 'surface'],
  ['muted', 'surface-2'],
  ['muted', 'code-bg'],
  ['accent-link', 'surface'],
  ['accent-link', 'surface-2'],
  // Primary button label on an accent fill.
  ['accent-ink', 'accent'],
  // Status text: banners (title in fg, body in muted) and status colour used as text on a surface.
  ['fg', 'ok-bg'],
  ['fg', 'warn-bg'],
  ['fg', 'bad-bg'],
  ['fg', 'info-bg'],
  ['muted', 'ok-bg'],
  ['muted', 'warn-bg'],
  ['muted', 'bad-bg'],
  ['muted', 'info-bg'],
  ['ok', 'surface'],
  ['text-danger', 'bg'],
  ['text-danger', 'surface'],
  ['text-danger', 'surface-2'],
  ['text-danger', 'code-bg'],
  ['text-danger', 'bad-bg'],
  ['fail', 'surface'],
];

/** Parts of a control that must be perceivable (3:1): borders, focus rings and glyphs. */
const NON_TEXT_PAIRS: readonly (readonly [fg: string, bg: string])[] = [
  ['border', 'bg'],
  ['border', 'surface'],
  ['border', 'surface-2'],
  ['border', 'code-bg'],
  ['focus', 'bg'],
  ['focus', 'surface'],
  ['focus', 'surface-2'],
  ['focus', 'code-bg'],
  // Primary buttons are identified by their AA text, not by the decorative fill edge.
  ['bad', 'bg'],
  ['bad', 'surface'],
  ['bad', 'surface-2'],
  ['ok', 'surface'],
  ['warn', 'surface'],
  ['info', 'surface'],
  // Glyphs on a solid status fill (.banner__icon, .checklist__mark).
  ['on-status', 'ok'],
  ['on-status', 'warn'],
  ['on-status', 'bad'],
  ['on-status', 'info'],
];

describe('live design tokens across all appearance variants', () => {
  for (const [variantName, bodies] of Object.entries(VARIANTS)) {
    describe(variantName, () => {
      const palette = renderedTokens(variantName, bodies);

      it('defines the status tokens, their tints and the danger text colour', () => {
        for (const name of ['ok', 'ok-bg', 'warn', 'warn-bg', 'bad', 'bad-bg', 'info', 'info-bg']) {
          expect(palette[name], name).toBeDefined();
        }
        expect(palette['text-danger']).toBeDefined();
      });

      for (const [fg, bg] of TEXT_PAIRS) {
        it(`${fg} on ${bg} passes AA for text`, () => {
          const a = palette[fg];
          const b = palette[bg];
          expect(a, fg).toBeDefined();
          expect(b, bg).toBeDefined();
          expect(contrastRatio(a ?? '', b ?? '')).toBeGreaterThanOrEqual(AA_TEXT);
        });
      }

      for (const [fg, bg] of NON_TEXT_PAIRS) {
        it(`${fg} on ${bg} passes AA for non-text`, () => {
          const a = palette[fg];
          const b = palette[bg];
          expect(a, fg).toBeDefined();
          expect(b, bg).toBeDefined();
          expect(contrastRatio(a ?? '', b ?? '')).toBeGreaterThanOrEqual(AA_NON_TEXT);
        });
      }
    });
  }

  it('keeps the decorative divider below the control-edge threshold on purpose', () => {
    const soberLight = composeTokens(VARIANTS['sober · light · electric'] ?? []);
    expect(contrastRatio(soberLight['divider'] ?? '', soberLight['bg'] ?? '')).toBeLessThan(
      AA_NON_TEXT,
    );
  });
});

/**
 * The pairs the stylesheets really use: every rule that sets a text colour and a background from
 * tokens is a pair that must pass AA across all live variants.
 */
describe('pairs used by the stylesheets', () => {
  const read = (path: string): string =>
    readFileSync(fileURLToPath(new URL(path, import.meta.url)), 'utf8').replace(
      /\/\*[\s\S]*?\*\//g,
      '',
    );
  const css = `${read('./styles.css')}
${read('./styles/flow.css')}`;

  const pairs = new Set<string>();
  for (const match of css.matchAll(/[^{}]+\{([^{}]*)\}/g)) {
    const body = match[1] ?? '';
    const fg = /(?:^|[;\s])color\s*:\s*var\(--([a-z0-9-]+)\)/.exec(body)?.[1];
    const bg = /background(?:-color)?\s*:\s*var\(--([a-z0-9-]+)\)/.exec(body)?.[1];
    if (fg !== undefined && bg !== undefined) pairs.add(`${fg}|${bg}`);
  }

  it('finds the pairs of the stylesheets (the parser is not silently empty)', () => {
    expect(pairs.size).toBeGreaterThan(8);
    expect(pairs.has('on-status|warn')).toBe(true);
  });

  for (const [variantName, bodies] of Object.entries(VARIANTS)) {
    describe(variantName, () => {
      const palette = renderedTokens(variantName, bodies);
      for (const pair of pairs) {
        const [fg = '', bg = ''] = pair.split('|');
        const threshold = fg === 'on-status' ? AA_NON_TEXT : AA_TEXT;
        it(`${fg} on ${bg} passes AA`, () => {
          const a = palette[fg];
          const b = palette[bg];
          expect(a, fg).toBeDefined();
          expect(b, bg).toBeDefined();
          expect(contrastRatio(a ?? '', b ?? '')).toBeGreaterThanOrEqual(threshold);
        });
      }
    });
  }
});

describe('contrastRatio', () => {
  it('is 21:1 for black on white and 1:1 for equal colours', () => {
    expect(contrastRatio('#000000', '#ffffff')).toBeCloseTo(21, 5);
    expect(contrastRatio('#336699', '#336699')).toBeCloseTo(1, 5);
  });

  it('is symmetric and accepts short hex', () => {
    expect(contrastRatio('#fff', '#000')).toBeCloseTo(contrastRatio('#000', '#fff'), 8);
    expect(parseHex('#abc')).toEqual([170, 187, 204]);
  });

  it('rejects things that are not a hex colour', () => {
    expect(() => parseHex('rgb(0,0,0)')).toThrow();
  });
});
