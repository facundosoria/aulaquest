/**
 * Custom properties declared by @2026-p4-fe/ui, shared by check-tokens.mjs and the ui-review skill
 * (docs/skills/ui-review) so both read the kit the same way.
 */
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

/** Kit stylesheets that declare tokens, relative to the package folder. */
export const KIT_CSS_FILES = ['theme.css', 'kit.css', join('theme', 'tokens.css')];

/** Blanks CSS comments but keeps line breaks, so line numbers stay valid. */
export const stripCssComments = text =>
  text.replace(/\/\*[\s\S]*?\*\//g, match => match.replace(/[^\n]/g, ' '));

/** Every `--name: value` declared by the kit, in file order (a token may appear more than once). */
export function readKitTokenDeclarations(uiDir) {
  const out = [];
  for (const file of KIT_CSS_FILES) {
    const full = join(uiDir, file);
    if (!existsSync(full)) continue;
    const text = stripCssComments(readFileSync(full, 'utf8'));
    // Same name match as check-tokens' original `(--[\w-]+)\s*:`; the value may be empty.
    for (const match of text.matchAll(/(--[\w-]+)\s*:\s*([^;}]*)/g)) {
      out.push({ name: match[1], value: match[2].trim() });
    }
  }
  return out;
}
