import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { setLocale, t, tn } from '.';
import { es, type MessageKey } from './es';

beforeEach(() => {
  setLocale('es');
});

afterEach(() => {
  setLocale('es');
});

describe('t', () => {
  it('fills placeholders and leaves a missing one visible', () => {
    expect(t('app.stepOf', { n: 2, name: 'Vincular' })).toBe('Paso 2 de 5: Vincular');
    expect(t('app.stepOf', { n: 2 })).toBe('Paso 2 de 5: {name}');
  });

  it('returns the text unchanged without params', () => {
    expect(t('checks.ok.title')).toBe('Tu equipo está listo');
  });

  it('chooses singular or plural by count', () => {
    expect(tn('checks.ok.banner.one', 'checks.ok.banner.many', 1)).toBe('1 verificación correcta');
    expect(tn('checks.ok.banner.one', 'checks.ok.banner.many', 10)).toBe(
      '10 verificaciones correctas',
    );
    expect(tn('checks.ok.banner.one', 'checks.ok.banner.many', 0)).toBe(
      '0 verificaciones correctas',
    );
  });
});

describe('plurals', () => {
  it('has a one/many pair for every counted message', () => {
    for (const key of Object.keys(es)) {
      if (!key.endsWith('.many')) continue;
      expect(key.replace(/\.many$/, '.one') in es, key).toBe(true);
    }
  });

  it.each([
    ['checks.ok.all', 0, 'Ver las 0 verificaciones'],
    ['checks.ok.all', 1, 'Ver la verificación'],
    ['checks.ok.all', 2, 'Ver las 2 verificaciones'],
    ['checks.ok.notApplicable', 0, '0 no aplican en este modo'],
    ['checks.ok.notApplicable', 1, '1 no aplica en este modo'],
    ['checks.ok.notApplicable', 2, '2 no aplican en este modo'],
    ['checks.fail.rest', 0, '0 verificaciones correctas o que no aplican'],
    ['checks.fail.rest', 1, '1 verificación correcta o que no aplica'],
    ['checks.fail.rest', 2, '2 verificaciones correctas o que no aplican'],
  ] as const)('%s with n=%i', (base, n, expected) => {
    expect(tn(`${base}.one` as MessageKey, `${base}.many` as MessageKey, n)).toBe(expected);
  });
});

describe('the catalog', () => {
  const entries = Object.entries(es) as [MessageKey, string][];

  it('has no empty message', () => {
    for (const [key, text] of entries) expect(text.trim(), key).not.toBe('');
  });

  it('only uses placeholders made of letters', () => {
    for (const [key, text] of entries) {
      for (const match of text.matchAll(/\{([^}]*)\}/g)) {
        expect(match[1], key).toMatch(/^[a-zA-Z]+$/);
      }
    }
  });

  it('gives instructions in voseo, not in tuteo', () => {
    const tuteo = /\b(puedes|haz|abre|escribe|pulsa|intenta)\b/i;
    for (const [key, text] of entries) expect(text, key).not.toMatch(tuteo);
  });
});
