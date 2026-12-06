#!/usr/bin/env node
/**
 * i18n keys gate: every literal key a template reads with the `t` pipe (`'a.b' | t`) must exist in
 * es, en and pt. Keys built at runtime (no literal before the pipe) are not seen.
 *
 * Usage: node scripts/harness/check-i18n-keys.mjs
 */
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';

const ROOT = process.cwd();
const LOCALES = ['es', 'en', 'pt'];
const USAGE = /'([A-Za-z0-9_-]+(?:\.[A-Za-z0-9_-]+)+)'\s*\|\s*t\b/g;

function flatten(node, prefix, out) {
  for (const [key, value] of Object.entries(node)) {
    const path = prefix ? `${prefix}.${key}` : key;
    if (value && typeof value === 'object') flatten(value, path, out);
    else out.add(path);
  }
  return out;
}

function walk(dir, out = []) {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) walk(full, out);
    else if (full.endsWith('.html')) out.push(full);
  }
  return out;
}

const dictionaries = Object.fromEntries(
  LOCALES.map(locale => [
    locale,
    flatten(
      JSON.parse(readFileSync(join(ROOT, 'src/assets/i18n', `${locale}.json`), 'utf8')),
      '',
      new Set(),
    ),
  ]),
);

const missing = [];
for (const file of walk(join(ROOT, 'src/app'))) {
  const source = readFileSync(file, 'utf8');
  for (const [, key] of source.matchAll(USAGE)) {
    const lacking = LOCALES.filter(locale => !dictionaries[locale].has(key));
    if (lacking.length)
      missing.push(`${file.replace(`${ROOT}/`, '')}: ${key} (missing in ${lacking.join(', ')})`);
  }
}

if (missing.length) {
  console.error(
    `[check:i18n-keys] ${missing.length} key(s) used in a template and absent from the dictionaries:`,
  );
  for (const line of [...new Set(missing)]) console.error(`  ${line}`);
  process.exit(1);
}
console.log('[check:i18n-keys] OK');
