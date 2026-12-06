import { describe, expect, it } from 'vitest';
import { contrastRatio } from './accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

describe('semantic warning and gold tokens', () => {
  const css = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;

  const token = (selectors: readonly string[], name: string): string => {
    const body = selectors
      .map(selector => {
        const start = css.lastIndexOf(`${selector} {`);
        expect(start, `${selector} block`).toBeGreaterThanOrEqual(0);
        return css.slice(start, css.indexOf('}', start));
      })
      .join('\n');
    // The cascade lets the last declaration win, so a later block overrides an earlier one.
    const matches = [...body.matchAll(new RegExp(`${name}:\\s*(#[0-9a-fA-F]{6});`, 'g'))];
    expect(matches.length, `${name} in ${selectors.join(', ')}`).toBeGreaterThan(0);
    return matches[matches.length - 1][1];
  };

  it.each([
    ['arcade light', [":root[data-theme='light']"]],
    ['sober light', [":root[data-theme='light']", ":root[data-appearance='sober']"]],
  ] as const)('keeps warning badges distinct from neutral badges in %s', (_, selectors) => {
    expect(token(selectors, '--badge-warning-bg')).not.toBe(token(selectors, '--badge-neutral-bg'));
    expect(token(selectors, '--badge-warning-text')).not.toBe(
      token(selectors, '--badge-neutral-text'),
    );
    expect(
      contrastRatio(
        token(selectors, '--badge-warning-text'),
        token(selectors, '--badge-warning-bg'),
      ),
    ).toBeGreaterThanOrEqual(4.5);
  });

  it.each([
    ['arcade light', [":root[data-theme='light']"]],
    ['sober light', [":root[data-theme='light']", ":root[data-appearance='sober']"]],
  ] as const)('keeps gold semantics independent from the neutral accent in %s', (_, selectors) => {
    expect(token(selectors, '--accent-gold-semantic')).not.toBe('#1e293b');
    // Gold text (coins, stars, prices) must read as AA on both light surfaces.
    for (const surface of ['--bg-surface', '--bg-surface-alt']) {
      expect(
        contrastRatio(token(selectors, '--accent-gold-semantic'), token(selectors, surface)),
        `gold text on ${surface}`,
      ).toBeGreaterThanOrEqual(4.5);
    }
    expect(token(selectors, '--accent-gold-semantic-fill')).not.toBe('#334155');
    expect(
      contrastRatio(
        token(selectors, '--on-accent-gold-semantic'),
        token(selectors, '--accent-gold-semantic-fill'),
      ),
    ).toBeGreaterThanOrEqual(4.5);
  });
});
