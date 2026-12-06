import { describe, expect, it } from 'vitest';

import { FakeI18nPort } from './i18n-testing';
import { translateOr } from './translate-or';

describe('translateOr', () => {
  const i18n = new FakeI18nPort({
    'state.PASSED': 'Aprobada',
    'state.unknown': 'Estado sin especificar',
    'state.count': '{{ n }} casos',
  });

  it('reads the sentence of a value the dictionary knows', () => {
    expect(translateOr(i18n, 'state.PASSED', 'state.unknown')).toBe('Aprobada');
  });

  it('reads the fallback for a value it does not know, never the raw value or the key', () => {
    const text = translateOr(i18n, 'state.SOMETHING_NEW', 'state.unknown');

    expect(text).toBe('Estado sin especificar');
    expect(text).not.toContain('SOMETHING_NEW');
  });

  it('passes the params to the sentence that is read', () => {
    expect(translateOr(i18n, 'state.nope', 'state.count', { n: 3 })).toBe('3 casos');
  });
});
