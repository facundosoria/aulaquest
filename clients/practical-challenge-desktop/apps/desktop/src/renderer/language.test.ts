// @vitest-environment jsdom
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_LOCALE, LOCALE_STORAGE_KEY, getLocale, setLocale } from './i18n';
import { applyStaticTexts, initLanguageSelector, restoreLocale, showMonacoNote } from './language';

// The page is read from the repository root, where vitest runs (import.meta.url is not a file URL under jsdom).
const html = readFileSync(resolve(process.cwd(), 'apps/desktop/src/renderer/index.html'), 'utf8');

function memoryStorage(initial?: string): {
  getItem: (key: string) => string | null;
  setItem: (key: string, value: string) => void;
  data: Map<string, string>;
} {
  const data = new Map<string, string>(
    initial === undefined ? [] : [[LOCALE_STORAGE_KEY, initial]],
  );
  return {
    data,
    getItem: (key) => data.get(key) ?? null,
    setItem: (key, value) => {
      data.set(key, value);
    },
  };
}

const button = (locale: string): HTMLButtonElement =>
  document.getElementById(`language-${locale}`) as HTMLButtonElement;

beforeEach(() => {
  document.body.innerHTML = /<body[^>]*>([\s\S]*)<\/body>/.exec(html)?.[1] ?? '';
  setLocale(DEFAULT_LOCALE);
});

afterEach(() => {
  setLocale(DEFAULT_LOCALE);
});

describe('restoreLocale', () => {
  it('makes the saved language the current one', () => {
    expect(restoreLocale(memoryStorage('pt'))).toBe('pt');
    expect(getLocale()).toBe('pt');
  });

  it('stays in Spanish when nothing usable was saved', () => {
    expect(restoreLocale(memoryStorage())).toBe('es');
    expect(restoreLocale(memoryStorage('fr'))).toBe('es');
    expect(restoreLocale(undefined)).toBe('es');
  });
});

describe('the selector', () => {
  it('starts with the current language pressed and each button worded in the language it switches to', () => {
    initLanguageSelector(memoryStorage(), vi.fn());
    expect(button('es').getAttribute('aria-pressed')).toBe('true');
    expect(button('en').getAttribute('aria-pressed')).toBe('false');
    expect(button('en').getAttribute('aria-label')).toBe('Cambiar el idioma a English');
    expect(button('pt').title).toBe('Cambiar el idioma a Português');
  });

  it('switches the language, saves it, rewrites the page and tells the caller', () => {
    const storage = memoryStorage();
    const changed = vi.fn();
    initLanguageSelector(storage, changed);

    button('en').click();

    expect(getLocale()).toBe('en');
    expect(storage.data.get(LOCALE_STORAGE_KEY)).toBe('en');
    expect(changed).toHaveBeenCalledWith('en');
    expect(document.documentElement.lang).toBe('en');
    expect(button('en').getAttribute('aria-pressed')).toBe('true');
    expect(button('es').getAttribute('aria-pressed')).toBe('false');
    expect(button('es').getAttribute('aria-label')).toBe('Change the language to Español');
    expect(document.getElementById('removal-title')?.textContent).toBe('Delete the app data');
    expect(document.getElementById('progress-nav')?.getAttribute('aria-label')).toBe('Progress');
    expect(document.getElementById('language-controls')?.getAttribute('aria-label')).toBe(
      'Language',
    );
  });

  it('does nothing when the pressed language is already the current one', () => {
    const changed = vi.fn();
    initLanguageSelector(memoryStorage(), changed);
    button('es').click();
    expect(changed).not.toHaveBeenCalled();
  });

  it('still switches when storage refuses to save', () => {
    const changed = vi.fn();
    initLanguageSelector(
      {
        setItem: () => {
          throw new Error('blocked');
        },
      },
      changed,
    );
    button('pt').click();
    expect(getLocale()).toBe('pt');
    expect(changed).toHaveBeenCalledWith('pt');
  });
});

describe('the fixed texts of the page', () => {
  it.each([
    ['es', 'Borrar los datos de la app', 'Volver', 'Cerrar'],
    ['en', 'Delete the app data', 'Back', 'Close'],
    ['pt', 'Apagar os dados do app', 'Voltar', 'Fechar'],
  ] as const)('are written in %s', (locale, title, back, close) => {
    setLocale(locale);
    applyStaticTexts();
    expect(document.documentElement.lang).toBe(locale);
    expect(document.getElementById('removal-title')?.textContent).toBe(title);
    expect(document.getElementById('data-removal-back')?.textContent).toBe(back);
    expect(document.getElementById('weblink-close')?.textContent).toBe(close);
  });

  it('leaves no Spanish text in index.html outside the professor screen', () => {
    const student = html
      .replace(/<main id="screen-professor"[\s\S]*?<\/main>/, '')
      .replace(/<!--[\s\S]*?-->/g, '');
    expect(student).not.toMatch(/[áéíóúñ¿¡]/);
  });
});

describe('the note about the code editor language', () => {
  const info = (): HTMLElement => document.getElementById('language-info') as HTMLElement;
  const tip = (): string => document.getElementById('language-info-tip')?.textContent ?? '';

  it.each([
    [
      'es',
      'El editor SQL no soporta el idioma Portugués, se muestra en inglés en cambio. Para cambiar de idioma en el editor SQL se debe reiniciar.',
      'Idioma del editor de código',
    ],
    [
      'en',
      'The SQL editor does not support the Portuguese language, so it is shown in English instead. To change the language of the SQL editor, a restart is needed.',
      'Code editor language',
    ],
    [
      'pt',
      'O editor SQL não suporta o idioma português; em vez disso, é exibido em inglês. Para mudar o idioma do editor SQL, é preciso reiniciar.',
      'Idioma do editor de código',
    ],
  ] as const)('is worded in %s', (locale, note, label) => {
    setLocale(locale);
    applyStaticTexts();
    expect(tip()).toBe(note);
    expect(info().getAttribute('aria-label')).toBe(label);
  });

  it('looks the same whatever the app language: changing it never marks the icon', () => {
    for (const locale of ['en', 'pt', 'es'] as const) {
      setLocale(locale);
      applyStaticTexts();
      expect(info().dataset['pending']).toBeUndefined();
    }
  });

  it('is only there while a code editor is open', () => {
    const box = document.getElementById('language-info-box') as HTMLElement;
    expect(box.hidden).toBe(true);
    showMonacoNote(true);
    expect(box.hidden).toBe(false);
    showMonacoNote(false);
    expect(box.hidden).toBe(true);
  });

  it('closes with Escape', () => {
    initLanguageSelector(memoryStorage(), vi.fn());
    showMonacoNote(true);
    info().focus();
    expect(document.activeElement).toBe(info());
    info().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(document.activeElement).not.toBe(info());
  });
});
