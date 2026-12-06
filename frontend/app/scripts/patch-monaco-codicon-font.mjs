import { existsSync } from 'node:fs';
import { readFile, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';

const projectRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const monacoStylesPath = resolve(
  projectRoot,
  'node_modules/monaco-editor/min/vs/editor/editor.main.css',
);

// An install without Monaco (a partial or filtered install) has nothing to patch: never fail it.
if (!existsSync(monacoStylesPath)) {
  console.log('Monaco is not installed; there is no codicon font to strip.');
  process.exit(0);
}

const styles = await readFile(monacoStylesPath, 'utf8');
const embeddedCodiconFont =
  /@font-face\{font-family:codicon;font-display:block;src:url\(data:font\/ttf;base64,[^)]+\) format\("truetype"\)\}/g;
const matches = [...styles.matchAll(embeddedCodiconFont)];

if (matches.length === 0) {
  if (styles.includes('data:font/ttf;base64,') && styles.includes('font-family:codicon')) {
    throw new Error(
      'Monaco Codicon font rule changed; refusing to leave an unverified font in the bundle.',
    );
  }

  console.log('Monaco Codicon font is already external or absent.');
} else if (matches.length !== 1) {
  throw new Error(`Expected one embedded Monaco Codicon font rule, found ${matches.length}.`);
} else {
  await writeFile(monacoStylesPath, styles.replace(embeddedCodiconFont, ''), 'utf8');
  console.log("Removed Monaco's embedded Codicon font; the shared @vscode/codicons font is used.");
}
