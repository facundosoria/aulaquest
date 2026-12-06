import { describe, expect, it } from 'vitest';
import { counterText } from './counter-text';

describe('counterText', () => {
  it('fills {used} and {max}, every time they appear', () => {
    expect(counterText('{used} of {max} ({used})', 3, 500)).toBe('3 of 500 (3)');
  });

  it('leaves the max empty when there is none and ignores missing markers', () => {
    expect(counterText('{used} de {max}', 3, undefined)).toBe('3 de ');
    expect(counterText('sin marcadores', 3, 5)).toBe('sin marcadores');
  });
});
