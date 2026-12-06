#!/usr/bin/env node
// Registers the display-language packs that are bundled in the IDE image.
//
// code-server (VS Code) only offers another display language when `<user-data-dir>/languagepacks.json`
// lists a language pack for it. The file is normally written when a pack is installed from the
// Extensions view; the IDE has no marketplace, and the user data dir is on tmpfs, so the entrypoint
// writes it on every start from the packs that sit in the extensions dir. The format is the one
// VS Code's `NativeLanguagePackService` writes (`src/vs/platform/languagePacks/node/languagePacks.ts`):
//   { "<languageId>": { hash, label, extensions: [{ extensionIdentifier: { id }, version }],
//                       translations: { "<id>": "<absolute path of the translation file>" } } }
// and `resolveNLSConfiguration` needs `translations.vscode` to exist, or it falls back to English.
//
// It also changes the language of a running IDE: code-server re-reads `User/argv.json` (its `locale`)
// on every page load, so writing that file and reloading the editor is all it takes.
//
// Usage: node langpacks.mjs <extensions dir> <user data dir>
//        node langpacks.mjs --set-language <user data dir> <es|en|pt-br>
import { createHash } from 'node:crypto';
import {
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  renameSync,
  writeFileSync,
} from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

/** The languages the app offers, as the IDE names them (`pt-br`, not `pt`). */
export const IDE_LANGUAGES = ['es', 'en', 'pt-br'];

/** The language of the IDE for each language of the app. */
export const IDE_LANGUAGE_OF_APP = { es: 'es', en: 'en', pt: 'pt-br' };

function readManifest(directory) {
  try {
    return JSON.parse(readFileSync(join(directory, 'package.json'), 'utf8'));
  } catch {
    return undefined;
  }
}

/** Builds the content of `languagepacks.json` from the extension folders in `extensionsDir`. */
export function buildLanguagePacks(extensionsDir) {
  const packs = {};
  const folders = existsSync(extensionsDir) ? readdirSync(extensionsDir).sort() : [];
  for (const folder of folders) {
    const location = join(extensionsDir, folder);
    const manifest = readManifest(location);
    const localizations = manifest?.contributes?.localizations;
    if (
      !Array.isArray(localizations) ||
      typeof manifest.publisher !== 'string' ||
      typeof manifest.name !== 'string' ||
      typeof manifest.version !== 'string'
    ) {
      continue;
    }
    const id = `${manifest.publisher}.${manifest.name}`.toLowerCase();
    for (const localization of localizations) {
      const language = localization?.languageId;
      if (typeof language !== 'string' || !Array.isArray(localization.translations)) continue;
      const pack = (packs[language] ??= {
        hash: '',
        label: localization.localizedLanguageName ?? localization.languageName,
        extensions: [],
        translations: {},
      });
      if (!pack.extensions.some((extension) => extension.extensionIdentifier.id === id)) {
        pack.extensions.push({ extensionIdentifier: { id }, version: manifest.version });
      }
      for (const translation of localization.translations) {
        if (typeof translation?.id === 'string' && typeof translation.path === 'string') {
          pack.translations[translation.id] = join(location, translation.path);
        }
      }
    }
  }
  for (const pack of Object.values(packs)) {
    const hash = createHash('md5');
    for (const extension of pack.extensions) {
      hash.update(extension.extensionIdentifier.id).update(extension.version);
    }
    pack.hash = hash.digest('hex');
  }
  return packs;
}

/** The language the IDE is asked for: only the three the app offers, anything else is English. */
export function ideLanguageOf(value) {
  return IDE_LANGUAGES.includes(value) ? value : 'en';
}

/** The content of `User/argv.json`: code-server re-reads its `locale` on every page load. */
export function argvJsonFor(language) {
  return `${JSON.stringify({ locale: ideLanguageOf(language) }, null, 2)}\n`;
}

/**
 * Writes `User/argv.json` with the language. Returns false when the language is not one of ours. The
 * file is written next to it and renamed over it, so a helper killed half way (the app's `timeout`)
 * leaves the old file or the new one, never a cut one.
 */
export function setLanguage(userDataDir, language) {
  if (!IDE_LANGUAGES.includes(language)) return false;
  const userDir = join(userDataDir, 'User');
  mkdirSync(userDir, { recursive: true });
  const target = join(userDir, 'argv.json');
  writeFileSync(`${target}.tmp`, argvJsonFor(language));
  renameSync(`${target}.tmp`, target);
  return true;
}

function main() {
  const args = process.argv.slice(2);
  if (args[0] === '--set-language') {
    const [, userDataDir, language] = args;
    if (userDataDir === undefined || !setLanguage(userDataDir, language)) {
      console.error('usage: langpacks.mjs --set-language <user data dir> <es|en|pt-br>');
      process.exit(64);
    }
    console.log(`tpi-ide: display language set to ${language}`);
    return;
  }
  const [extensionsDir, userDataDir] = args;
  if (extensionsDir === undefined || userDataDir === undefined) {
    console.error('usage: langpacks.mjs <extensions dir> <user data dir>');
    process.exit(64);
  }
  const packs = buildLanguagePacks(extensionsDir);
  mkdirSync(userDataDir, { recursive: true });
  writeFileSync(join(userDataDir, 'languagepacks.json'), `${JSON.stringify(packs, null, 2)}\n`);
  console.log(`tpi-ide: language packs registered: ${Object.keys(packs).join(', ') || 'none'}`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();
