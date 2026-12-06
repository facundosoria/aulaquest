import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { IDE_LANGUAGE } from '../../shared/locale';

/**
 * `images/ide/langpacks.mjs` registers the display-language packs of the IDE image and sets the display
 * language. It writes the registry VS Code reads (`languagepacks.json`), so the format is pinned here
 * without Docker; the image build checks the real packs.
 */
const SCRIPT = fileURLToPath(new URL('../../../../../images/ide/langpacks.mjs', import.meta.url));

interface LanguagePack {
  hash: string;
  label: string;
  extensions: { extensionIdentifier: { id: string }; version: string }[];
  translations: Record<string, string>;
}

const langpacks = (await import(/* @vite-ignore */ pathToFileURL(SCRIPT).href)) as {
  IDE_LANGUAGES: string[];
  IDE_LANGUAGE_OF_APP: Record<string, string>;
  buildLanguagePacks: (extensionsDir: string) => Record<string, LanguagePack>;
  ideLanguageOf: (value: unknown) => string;
  argvJsonFor: (language: unknown) => string;
  setLanguage: (userDataDir: string, language: string) => boolean;
};

let dir: string;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), 'tpi-langpacks-'));
});
afterEach(() => {
  rmSync(dir, { recursive: true, force: true });
});

function pack(folder: string, manifest: Record<string, unknown>): string {
  const location = join(dir, 'extensions', folder);
  mkdirSync(location, { recursive: true });
  writeFileSync(join(location, 'package.json'), JSON.stringify(manifest));
  return location;
}

const argvPath = (): string => join(dir, 'User', 'argv.json');

const spanish = {
  publisher: 'MS-CEINTL',
  name: 'vscode-language-pack-es',
  version: '1.131.0',
  contributes: {
    localizations: [
      {
        languageId: 'es',
        languageName: 'Spanish',
        localizedLanguageName: 'español',
        translations: [
          { id: 'vscode', path: './translations/main.i18n.json' },
          { id: 'vscode.git', path: './translations/extensions/vscode.git.i18n.json' },
        ],
      },
    ],
  },
};

describe('the languages', () => {
  it('match the languages of the app, with Portuguese named the way VS Code names it', () => {
    expect(langpacks.IDE_LANGUAGES).toEqual(['es', 'en', 'pt-br']);
    expect(langpacks.IDE_LANGUAGE_OF_APP).toEqual(IDE_LANGUAGE);
  });

  it('falls back to English for anything else', () => {
    expect(langpacks.ideLanguageOf('pt-br')).toBe('pt-br');
    expect(langpacks.ideLanguageOf('fr')).toBe('en');
    expect(langpacks.ideLanguageOf(undefined)).toBe('en');
    expect(JSON.parse(langpacks.argvJsonFor('fr'))).toEqual({ locale: 'en' });
  });
});

describe('buildLanguagePacks', () => {
  it('lists a pack by its language with the absolute path of every translation file', () => {
    const location = pack('ms-ceintl.vscode-language-pack-es-1.131.0', spanish);

    const packs = langpacks.buildLanguagePacks(join(dir, 'extensions'));

    expect(Object.keys(packs)).toEqual(['es']);
    expect(packs['es']).toMatchObject({
      label: 'español',
      extensions: [
        { extensionIdentifier: { id: 'ms-ceintl.vscode-language-pack-es' }, version: '1.131.0' },
      ],
      translations: {
        vscode: join(location, 'translations/main.i18n.json'),
        'vscode.git': join(location, 'translations/extensions/vscode.git.i18n.json'),
      },
    });
    expect(packs['es']?.hash).toMatch(/^[0-9a-f]{32}$/);
  });

  it('registers several packs, and ignores folders that are not language packs', () => {
    pack('ms-ceintl.vscode-language-pack-es-1.131.0', spanish);
    pack('ms-ceintl.vscode-language-pack-pt-br-1.131.0', {
      ...spanish,
      name: 'vscode-language-pack-pt-BR',
      contributes: {
        localizations: [
          {
            languageId: 'pt-br',
            localizedLanguageName: 'português (Brasil)',
            translations: [{ id: 'vscode', path: './translations/main.i18n.json' }],
          },
        ],
      },
    });
    pack('tpi.tutor-1.0.0', { publisher: 'tpi', name: 'tutor', version: '1.0.0' });
    mkdirSync(join(dir, 'extensions', 'not-an-extension'), { recursive: true });

    const packs = langpacks.buildLanguagePacks(join(dir, 'extensions'));

    expect(Object.keys(packs).sort()).toEqual(['es', 'pt-br']);
    expect(packs['pt-br']?.label).toBe('português (Brasil)');
    expect(packs['es']?.hash).not.toBe(packs['pt-br']?.hash);
  });

  it('gives an empty registry for a missing or empty extensions folder', () => {
    expect(langpacks.buildLanguagePacks(join(dir, 'missing'))).toEqual({});
    mkdirSync(join(dir, 'empty'));
    expect(langpacks.buildLanguagePacks(join(dir, 'empty'))).toEqual({});
  });
});

describe('setLanguage', () => {
  it('writes User/argv.json with the locale code-server re-reads on every page load', () => {
    expect(langpacks.setLanguage(dir, 'pt-br')).toBe(true);
    expect(JSON.parse(readFileSync(argvPath(), 'utf8'))).toEqual({ locale: 'pt-br' });
    expect(langpacks.setLanguage(dir, 'es')).toBe(true);
    expect(JSON.parse(readFileSync(argvPath(), 'utf8'))).toEqual({ locale: 'es' });
    // Written next to it and renamed over it: nothing is left behind.
    expect(existsSync(`${argvPath()}.tmp`)).toBe(false);
  });

  it('refuses a language that is not one of ours and writes nothing', () => {
    expect(langpacks.setLanguage(dir, 'fr')).toBe(false);
    expect(existsSync(argvPath())).toBe(false);
  });
});
