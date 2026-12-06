import { describe, expect, it } from 'vitest';
import {
  contrastRatio,
  ensureContrast,
  luminance,
  mix,
  normalizeHex,
  onColor,
  readableFill,
} from './accent-color';

describe('accent-color', () => {
  it('normalises short, long and prefixed hex colours', () => {
    expect(normalizeHex('#ABC')).toBe('#aabbcc');
    expect(normalizeHex('10B981')).toBe('#10b981');
    expect(normalizeHex(' #10b981 ')).toBe('#10b981');
  });

  it('rejects values that are not hex colours', () => {
    expect(normalizeHex('nope')).toBeNull();
    expect(normalizeHex('#12345')).toBeNull();
    expect(normalizeHex(null)).toBeNull();
    expect(normalizeHex(undefined)).toBeNull();
  });

  it('computes the WCAG luminance and contrast of the extremes', () => {
    expect(luminance('#000000')).toBe(0);
    expect(luminance('#ffffff')).toBeCloseTo(1, 5);
    expect(contrastRatio('#000000', '#ffffff')).toBeCloseTo(21, 1);
    expect(contrastRatio('#ffffff', '#000000')).toBeCloseTo(21, 1);
  });

  it('mixes a colour with a base by the given share', () => {
    expect(mix('#ffffff', '#000000', 0.5)).toBe('#808080');
    expect(mix('#336699', '#000000', 1)).toBe('#336699');
    expect(mix('#336699', '#000000', 0)).toBe('#000000');
  });

  it('picks the text colour that reads best on a fill', () => {
    expect(onColor('#0284c7')).toBe('#ffffff');
    expect(onColor('#f59e0b')).toBe('#0f172a');
    expect(onColor('#ffffff')).toBe('#0f172a');
    expect(onColor('#000000')).toBe('#ffffff');
  });

  it('leaves a fill alone when its text already reaches AA', () => {
    expect(readableFill('#f59e0b')).toEqual({ fill: '#f59e0b', on: '#0f172a' });
    expect(readableFill('#7c3aed')).toEqual({ fill: '#7c3aed', on: '#ffffff' });
  });

  it('nudges a mid-tone fill so its text reaches AA, keeping the text colour', () => {
    const { fill, on } = readableFill('#0284c7');
    expect(on).toBe('#ffffff');
    expect(fill).not.toBe('#0284c7');
    expect(contrastRatio(fill, on)).toBeGreaterThanOrEqual(4.5);
  });

  it('always reaches AA between the fill and its text, for any colour', () => {
    for (const hex of ['#777777', '#808080', '#0284c7', '#ef4444', '#8b5cf6', '#fde047']) {
      const { fill, on } = readableFill(hex);
      expect(contrastRatio(fill, on)).toBeGreaterThanOrEqual(4.5);
    }
  });

  it('keeps a colour that already passes', () => {
    expect(ensureContrast('#0284c7', '#ffffff', 3, 'darker')).toBe('#0284c7');
  });

  it('darkens a colour that is too light for a light surface, keeping its hue', () => {
    const result = ensureContrast('#fde047', '#f2f4f7', 3, 'darker');
    expect(contrastRatio(result, '#f2f4f7')).toBeGreaterThanOrEqual(3);
    expect(result).not.toBe('#fde047');
  });

  it('lightens a colour that is too dark for a dark surface', () => {
    const result = ensureContrast('#1e3a8a', '#0f1117', 3, 'lighter');
    expect(contrastRatio(result, '#0f1117')).toBeGreaterThanOrEqual(3);
  });

  it('falls back to the extreme when the target can not be reached', () => {
    expect(ensureContrast('#777777', '#777777', 21, 'lighter')).toBe('#ffffff');
  });
});
