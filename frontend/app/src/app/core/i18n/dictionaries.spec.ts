import { describe, expect, it } from 'vitest';

import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import pt from '../../../assets/i18n/pt.json';

/** Flattens a nested dictionary into dot-separated keys, e.g. `navbar.items.chat`. */
function flattenKeys(node: unknown, prefix = ''): string[] {
  if (typeof node !== 'object' || node === null) return [prefix];
  return Object.entries(node).flatMap(([key, value]) =>
    flattenKeys(value, prefix ? `${prefix}.${key}` : key),
  );
}

/** Flat key -> text of a dictionary. */
function flattenEntries(node: unknown, prefix = ''): [string, string][] {
  if (typeof node !== 'object' || node === null) return [[prefix, String(node)]];
  return Object.entries(node).flatMap(([key, value]) =>
    flattenEntries(value, prefix ? `${prefix}.${key}` : key),
  );
}

/** Names of the `{{ name }}` placeholders of a text, sorted and without repeats. */
function placeholdersOf(text: string): string[] {
  const names = [...text.matchAll(/\{\{\s*([\w.]+)\s*\}\}/g)].map(match => match[1]);
  return [...new Set(names)].sort();
}

describe('translation dictionaries', () => {
  const esKeys = flattenKeys(es).sort();
  const enKeys = flattenKeys(en).sort();
  const ptKeys = flattenKeys(pt).sort();

  it('define the same keys in every language', () => {
    expect(enKeys).toEqual(esKeys);
    expect(ptKeys).toEqual(esKeys);
  });

  it.each([
    ['English', en],
    ['Portuguese', pt],
  ])(
    'never use a {{ placeholder }} in %s that the Spanish text does not take',
    (_language, dictionary) => {
      // Spanish is the source of the values a call passes. English may leave one out (plural words
      // like `lateWord` only Spanish needs), but a name Spanish lacks would show up unfilled.
      const spanish = new Map(flattenEntries(es));
      const unknown = flattenEntries(dictionary)
        .filter(([key, text]) => {
          const source = spanish.get(key);
          if (source === undefined) return false;
          const allowed = placeholdersOf(source);
          return placeholdersOf(text).some(name => !allowed.includes(name));
        })
        .map(([key]) => key);
      expect(unknown).toEqual([]);
    },
  );

  it('have no empty translations', () => {
    for (const dictionary of [es, en, pt]) {
      const values = JSON.stringify(dictionary).match(/:\s*""/g);
      expect(values).toBeNull();
    }
  });

  it('have no Unicode replacement characters', () => {
    for (const dictionary of [es, en, pt]) {
      expect(JSON.stringify(dictionary)).not.toContain('\uFFFD');
    }
  });

  it('write the percentages of the Portuguese teacher panel without a space', () => {
    // docs/i18n-pt-glossary.md, style rules: "Percentages: `70%`, no space". The check covers the
    // teacher panel group only: other groups still hold older texts with the space.
    const spaced = flattenEntries(pt)
      .filter(([key, text]) => key.startsWith('admin.teacherPanel.') && /\d\s%/.test(text))
      .map(([key]) => key);
    expect(spaced).toEqual([]);
  });

  describe('practical frontend authoring keys', () => {
    const requiredKeys = [
      'practicalFrontend.label',
      'practicalFrontend.options.none',
      'practicalFrontend.options.angular',
      'practicalFrontend.options.typescript',
      'practicalFrontend.options.javascript',
      'practicalFrontend.options.static',
      'practicalFrontend.rejected',
      'practicalFrontend.badge',
      'practicalFrontend.emptyFolder',
      'contentPage.missing.frontendFile',
    ];

    it('exist in both Spanish and English dictionaries', () => {
      for (const key of requiredKeys) {
        expect(esKeys).toContain(key);
        expect(enKeys).toContain(key);
        expect(ptKeys).toContain(key);
      }
    });

    it('interpolates {{ path }} in contentPage.missing.frontendFile for both languages', () => {
      expect(es.contentPage.missing.frontendFile).toContain('{{ path }}');
      expect(en.contentPage.missing.frontendFile).toContain('{{ path }}');
      expect(pt.contentPage.missing.frontendFile).toContain('{{ path }}');
    });

    it('interpolates {{ kind }} in practicalFrontend.badge and practicalFrontend.emptyFolder for both languages', () => {
      expect(es.practicalFrontend.badge).toContain('{{ kind }}');
      expect(en.practicalFrontend.badge).toContain('{{ kind }}');
      expect(es.practicalFrontend.emptyFolder).toContain('{{ kind }}');
      expect(en.practicalFrontend.emptyFolder).toContain('{{ kind }}');
      expect(pt.practicalFrontend.badge).toContain('{{ kind }}');
      expect(pt.practicalFrontend.emptyFolder).toContain('{{ kind }}');
    });
  });
});
