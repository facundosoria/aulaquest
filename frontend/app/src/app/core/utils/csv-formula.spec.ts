import { describe, expect, it } from 'vitest';

import { neutralizeCsvFormula } from './csv-formula';

describe('neutralizeCsvFormula', () => {
  it.each(['=1+1', '+5', '-5', '@SUM(A1:A2)', '\tcmd', '\rcmd'])(
    'prefixes an apostrophe to a text that would run as a formula: %j',
    text => {
      expect(neutralizeCsvFormula(text)).toBe(`'${text}`);
    },
  );

  it('neutralizes a hyperlink formula, the typical injection payload', () => {
    expect(neutralizeCsvFormula('=HYPERLINK("http://x","click")')).toBe(
      `'=HYPERLINK("http://x","click")`,
    );
  });

  it('leaves a plain text, an empty text and accents unchanged', () => {
    expect(neutralizeCsvFormula('Román Riquelme')).toBe('Román Riquelme');
    expect(neutralizeCsvFormula('')).toBe('');
    expect(neutralizeCsvFormula('Ñandú')).toBe('Ñandú');
  });

  it('only looks at the first character', () => {
    expect(neutralizeCsvFormula('a=1')).toBe('a=1');
    expect(neutralizeCsvFormula('TP 2 - Recursión')).toBe('TP 2 - Recursión');
    expect(neutralizeCsvFormula('usuario14@example.com')).toBe('usuario14@example.com');
  });

  it('keeps formatted scores that start with a digit', () => {
    expect(neutralizeCsvFormula('85,50')).toBe('85,50');
    expect(neutralizeCsvFormula('0')).toBe('0');
  });

  it('does not neutralize twice a text that already starts with an apostrophe', () => {
    expect(neutralizeCsvFormula(`'=1+1`)).toBe(`'=1+1`);
  });
});
