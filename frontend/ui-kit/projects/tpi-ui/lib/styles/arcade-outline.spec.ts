import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * A black outline disappears on the dark themes, so popups and tiles lost their edge there. Outlines
 * come from --arcade-outline: black on light, the highlight colour on dark.
 */
describe('arcade outline', () => {
  const read = (file: string): string =>
    readFileSync(`projects/tpi-ui/lib/styles/${file}`, 'utf8') as string;
  const theme = read('theme.css');

  it('is black on light and follows the highlight colour on dark', () => {
    expect(theme).toMatch(/\[data-theme='light'\] \{[^}]*--arcade-outline: #000;/);
    expect(theme).toMatch(
      /\[data-theme='dark'\] \{[^}]*--arcade-outline: var\(--border-highlight\);/,
    );
  });

  it('keeps hard-coded black out of borders', () => {
    const offenders = read('kit.css')
      .split(/\r?\n/)
      .filter(
        line => /^\s*border(-color)?:.*#000\b/.test(line) && !line.includes('--arcade-outline'),
      );
    expect(offenders).toEqual([]);
  });
});
