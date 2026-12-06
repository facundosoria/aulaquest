import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { contrastRatio } from '../theme/accent-color';
import { COURSE_COLOR_NAMES, WIDGET_ACCENT_NAMES } from '../types';

describe('Aula Quest widget design tokens', () => {
  const theme = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;
  const flat = theme.replace(/\(\s+/g, '(').replace(/\s+\)/g, ')');

  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = flat.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(flat.slice(start, flat.indexOf('}', start)));
      start = flat.indexOf(`${selector} {`, start + 1);
    }
    expect(bodies.length, `${selector} block in theme.css`).toBeGreaterThan(0);
    return bodies.join('\n');
  };

  const tokensOf = (css: string): Record<string, string> =>
    Object.fromEntries([...css.matchAll(/(--[\w-]+):\s*([^;]+);/g)].map(m => [m[1], m[2].trim()]));

  const light = tokensOf(block("html[data-theme='light']"));
  const dark = tokensOf(block("html[data-theme='dark']"));

  it('defines all neutral, status, and course tokens in both light and dark themes', () => {
    const required = [
      '--bg',
      '--card',
      '--line',
      '--ctl',
      '--text',
      '--muted',
      '--btn-border',
      '--on-accent',
      '--warn',
      '--warn-soft',
      '--danger',
      '--success',
      '--shadow-pop',
      ...COURSE_COLOR_NAMES.flatMap(c => [`--course-${c}`, `--course-${c}-bg`]),
    ];

    for (const name of required) {
      expect(light[name], `light ${name}`).toBeTruthy();
      expect(dark[name], `dark ${name}`).toBeTruthy();
    }
  });

  it('defines base, ink, and soft tokens for each of the five selectable accents in both themes', () => {
    for (const accent of WIDGET_ACCENT_NAMES) {
      for (const suffix of ['', '-ink', '-soft']) {
        const name = `--accent-${accent}${suffix}`;
        expect(light[name], `light ${name}`).toMatch(/^#[0-9a-f]{6}$/i);
        expect(dark[name], `dark ${name}`).toMatch(/^#[0-9a-f]{6}$/i);
      }

      const selectorBlock = block(`[data-accent='${accent}']`);
      expect(flat).toContain(`:root[data-accent='${accent}']`);
      expect(selectorBlock).toContain(`--accent: var(--accent-${accent});`);
      expect(selectorBlock).toContain(`--accent-ink: var(--accent-${accent}-ink);`);
      expect(selectorBlock).toContain(`--accent-soft: var(--accent-${accent}-soft);`);
    }
  });

  it('meets WCAG 2.2 AA contrast for neutrals, accents, and status tokens on --card', () => {
    for (const [themeName, palette] of [
      ['light', light],
      ['dark', dark],
    ] as const) {
      const card = palette['--card'];
      const onAccent = palette['--on-accent'];

      expect(
        contrastRatio(palette['--text'], card),
        `${themeName} --text on --card`,
      ).toBeGreaterThanOrEqual(4.5);
      expect(
        contrastRatio(palette['--muted'], card),
        `${themeName} --muted on --card`,
      ).toBeGreaterThanOrEqual(4.5);
      expect(
        contrastRatio(palette['--ctl'], card),
        `${themeName} --ctl on --card`,
      ).toBeGreaterThanOrEqual(3);

      for (const status of ['--warn', '--danger', '--success']) {
        expect(
          contrastRatio(palette[status], card),
          `${themeName} ${status} on --card`,
        ).toBeGreaterThanOrEqual(4.5);
      }

      for (const accent of WIDGET_ACCENT_NAMES) {
        const base = palette[`--accent-${accent}`];
        const ink = palette[`--accent-${accent}-ink`];
        expect(
          contrastRatio(onAccent, base),
          `${themeName} --on-accent on --accent-${accent}`,
        ).toBeGreaterThanOrEqual(4.5);
        expect(
          contrastRatio(ink, card),
          `${themeName} --accent-${accent}-ink on --card`,
        ).toBeGreaterThanOrEqual(4.5);
      }
    }
  });

  it('defines distinct Sobrio and Arcade widget surface tokens', () => {
    const root = tokensOf(block(':root'));
    const sober = tokensOf(block("html[data-appearance='sober']"));

    expect(root['--cell-h']).toBe('200px');
    expect(root['--widget-radius']).toBe('2px');
    expect(root['--widget-border-width']).toBe('2px');
    expect(root['--widget-title-font']).toBe('var(--font-display)');

    expect(sober['--widget-radius']).toBe('var(--radius-lg)');
    expect(sober['--widget-border-width']).toBe('0px');
    expect(sober['--widget-title-font']).toBe('var(--font-sans)');
  });
});
