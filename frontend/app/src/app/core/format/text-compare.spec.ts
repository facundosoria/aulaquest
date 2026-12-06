import { describe, expect, it } from 'vitest';

import { DEFAULT_COMPARE_LOCALE, compareText, textCollator } from './text-compare';

describe('compareText', () => {
  it('puts ñ after n in Spanish and treats it like n in English', () => {
    const names = ['Ñu', 'Nube', 'Oso'];

    expect([...names].sort((a, b) => compareText(a, b, 'es-AR'))).toEqual(['Nube', 'Ñu', 'Oso']);
    expect([...names].sort((a, b) => compareText(a, b, 'en'))).toEqual(['Ñu', 'Nube', 'Oso']);
  });

  it('ignores case and accents when asked to', () => {
    expect(compareText('álvaro', 'Alvaro', 'es-AR', { sensitivity: 'base' })).toBe(0);
    expect(compareText('álvaro', 'Alvaro', 'es-AR')).not.toBe(0);
  });

  it('orders numbers inside text when asked to', () => {
    const files = ['legajo 10', 'legajo 9'];

    expect(files.sort((a, b) => compareText(a, b, 'es-AR', { numeric: true }))).toEqual([
      'legajo 9',
      'legajo 10',
    ]);
  });

  it('defaults to the locale of the default language', () => {
    expect(DEFAULT_COMPARE_LOCALE).toBe('es-AR');
    expect(compareText('b', 'a')).toBeGreaterThan(0);
  });

  it('builds one collator per locale and options', () => {
    expect(textCollator('es-AR')).toBe(textCollator('es-AR'));
    expect(textCollator('es-AR', { numeric: true })).not.toBe(textCollator('es-AR'));
  });
});
