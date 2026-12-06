#!/usr/bin/env node
/**
 * `OverlayFocusDirective` is matched implicitly by CSS selector
 * (`generic-modal, generic-drawer`): nothing stops a component from hosting
 * one of those tags without importing it, or importing it without ever using
 * the tags (Angular would warn NG8113 at build time for the latter, but
 * nothing catches the former). This re-runs the manual check from the #351
 * review on every `npm run lint:all` / `npm run verify`.
 *
 * Run directly: `node scripts/check-overlay-focus-coverage.mjs`
 */
import { readFile, readdir } from 'node:fs/promises';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const SRC_ROOT = fileURLToPath(new URL('../src/app', import.meta.url));
// A tag, not a string reference: a component may name the selectors inside code (`closest(...)`).
const OVERLAY_TAG_PATTERN = /<generic-(?:modal|drawer)[\s>/]/;
const DIRECTIVE_IMPORT_PATTERN = /OverlayFocusDirective/;

async function collectComponentFiles(dir, out = []) {
  for (const entry of await readdir(dir, { withFileTypes: true })) {
    if (entry.name === 'node_modules' || entry.name.startsWith('.')) continue;
    const path = join(dir, entry.name);
    if (entry.isDirectory()) {
      await collectComponentFiles(path, out);
    } else if (entry.name.endsWith('.component.ts') && !entry.name.endsWith('.spec.ts')) {
      out.push(path);
    }
  }
  return out;
}

/** The template a component.ts uses: inline, or its sibling .html file. */
async function templateOf(componentPath) {
  const source = await readFile(componentPath, 'utf-8');
  try {
    const html = await readFile(componentPath.replace(/\.ts$/, '.html'), 'utf-8');
    return source + html;
  } catch {
    return source;
  }
}

const componentFiles = await collectComponentFiles(SRC_ROOT);

const missing = [];
const unused = [];
for (const path of componentFiles) {
  if (path.endsWith('overlay-focus.directive.ts')) continue;
  const [source, template] = await Promise.all([readFile(path, 'utf-8'), templateOf(path)]);
  const hasOverlayTag = OVERLAY_TAG_PATTERN.test(template);
  const importsDirective = DIRECTIVE_IMPORT_PATTERN.test(source);
  if (hasOverlayTag && !importsDirective) missing.push(path);
  if (importsDirective && !hasOverlayTag) unused.push(path);
}

if (missing.length > 0 || unused.length > 0) {
  if (missing.length > 0) {
    console.error(
      'Hosts <generic-modal>/<generic-drawer> but does not import OverlayFocusDirective:',
    );
    for (const path of missing) console.error(`  ${path}`);
  }
  if (unused.length > 0) {
    console.error('Imports OverlayFocusDirective but never hosts an overlay (NG8113):');
    for (const path of unused) console.error(`  ${path}`);
  }
  process.exit(1);
}

console.log(`OverlayFocusDirective coverage OK (${componentFiles.length} components checked).`);
