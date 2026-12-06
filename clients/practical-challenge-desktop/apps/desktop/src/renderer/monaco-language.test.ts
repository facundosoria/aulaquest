import { describe, expect, it } from 'vitest';
import {
  applyMonacoLanguage,
  monacoLanguageAtLoad,
  monacoLanguageFor,
  type MonacoNlsGlobals,
} from './monaco-language';

const loadedTable = (): MonacoNlsGlobals => ({
  _VSCODE_NLS_MESSAGES: ['{0} ({1})', 'entrada'],
  _VSCODE_NLS_LANGUAGE: 'es',
});

describe('the language of the code editor', () => {
  it.each([
    ['es', 'es'],
    ['en', 'en'],
    ['pt', 'en'],
  ] as const)('gives the app in %s an editor in %s', (locale, expected) => {
    expect(monacoLanguageFor(locale)).toBe(expected);
  });

  it('is Spanish only when the app is Spanish: Portuguese gets the editor in English', () => {
    expect(monacoLanguageFor('pt')).toBe('en');
    expect(monacoLanguageFor('en')).toBe('en');
    expect(monacoLanguageFor('es')).toBe('es');
  });

  it('is the language of the saved choice when the editor loads, Spanish when there is none', () => {
    expect(monacoLanguageAtLoad).toBe('es');
  });
});

describe('applyMonacoLanguage', () => {
  it('keeps the Spanish table for Spanish', () => {
    const globals = loadedTable();
    applyMonacoLanguage('es', globals);
    expect(globals._VSCODE_NLS_MESSAGES).toEqual(['{0} ({1})', 'entrada']);
    expect(globals._VSCODE_NLS_LANGUAGE).toBe('es');
  });

  it('drops the table for English, so Monaco falls back to the English text of its code', () => {
    const globals = loadedTable();
    applyMonacoLanguage('en', globals);
    expect('_VSCODE_NLS_MESSAGES' in globals).toBe(false);
    expect('_VSCODE_NLS_LANGUAGE' in globals).toBe(false);
  });

  it('does nothing when there is no table to drop', () => {
    const globals: MonacoNlsGlobals = {};
    expect(() => {
      applyMonacoLanguage('en', globals);
    }).not.toThrow();
  });
});
