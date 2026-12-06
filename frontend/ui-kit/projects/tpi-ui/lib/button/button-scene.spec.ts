import { describe, expect, it } from 'vitest';
import { contrastRatio } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * Scene buttons draw their tone as text on the scene fill, also while hovered: kit.css applies
 * `filter: brightness(1.2)` to the whole button, so the near-black fill and the tone both get
 * lighter. A tinted hover fill would drop the danger tone below 4.5:1, which is why it is not
 * used.
 *
 * `brighten()` multiplies the gamma-encoded sRGB channels by 1.2 and clamps. That matches the CSS
 * `brightness()` filter function, which the Filter Effects spec defines in sRGB (the linearRGB
 * default applies to SVG filter primitives, not to the shorthand functions).
 */
describe('scene button contrast', () => {
  const theme = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;
  const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
  const token = (name: string): string => {
    const match = theme.match(new RegExp(`${name}:\\s*(#[0-9a-fA-F]{6});`));
    expect(match, `${name} in theme.css`).toBeTruthy();
    return match![1];
  };
  const brighten = (hex: string): string => {
    const channel = (at: number) =>
      Math.min(255, Math.round(parseInt(hex.slice(at, at + 2), 16) * 1.2))
        .toString(16)
        .padStart(2, '0');
    return `#${channel(1)}${channel(3)}${channel(5)}`;
  };

  it('hovers every scene variant only with brightness(1.2)', () => {
    const rules = [...kit.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
      selectors: m[1].split(',').map(s => s.trim()),
      body: m[2].replace(/\/\*[\s\S]*?\*\//g, '').trim(),
    }));
    for (const variant of ['scene', 'scene-success', 'scene-danger']) {
      const hovers = rules.filter(rule => rule.selectors.includes(`.tpi-btn-${variant}:hover`));
      expect(
        hovers.map(rule => rule.body),
        `.tpi-btn-${variant}:hover in kit.css`,
      ).toEqual(['filter: brightness(1.2);']);
    }
  });

  it.each([
    ['scene', '--arcade-palette-sky'],
    ['scene-success', '--arcade-palette-success'],
    ['scene-danger', '--arcade-palette-danger'],
  ])('keeps %s text at AA on the scene fill, resting and hovered', (_variant, name) => {
    const fill = token('--arcade-palette-bg');
    const tone = token(name);
    expect(contrastRatio(tone, fill), `${name} on ${fill}`).toBeGreaterThanOrEqual(4.5);
    expect(contrastRatio(brighten(tone), brighten(fill)), `${name} hovered`).toBeGreaterThanOrEqual(
      4.5,
    );
  });
});
