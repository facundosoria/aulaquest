#!/usr/bin/env node
/**
 * Design-token gate for component CSS (docs/design/SKILL.md: "Styles come from tokens").
 *
 * Flags, in src/**\/*.css:
 *   - color      hex / rgb() / rgba() / hsl() / hsla() literals
 *   - font-size  literal sizes (px, rem, em, %, pt) instead of --fs-* tokens
 *   - font-family families that do not go through var(--font-*)
 *   - unknown-token  var(--x) that is not defined by @2026-p4-fe/ui or declared in src/
 *
 * Existing debt lives in .harness/tokens-baseline.json (a ratchet): a file may keep its current
 * count but never exceed it, and new files start at zero. Lower the baseline as features migrate.
 *
 * A violation is accepted only with a reference to a UI-kit issue on the same or previous line:
 *   color: #ff00aa; / * ui-kit#123 * /
 *
 * Usage:
 *   node scripts/harness/check-tokens.mjs                 # check (CI / pre-push)
 *   node scripts/harness/check-tokens.mjs a.css b.css      # check only these files
 *   node scripts/harness/check-tokens.mjs --update         # rewrite baseline (only ever lowers it)
 *   node scripts/harness/check-tokens.mjs --init           # write baseline from scratch
 */
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

import { readKitTokenDeclarations, stripCssComments } from './kit-tokens.mjs';

const ROOT = process.cwd();
const BASELINE_FILE = join(ROOT, '.harness', 'tokens-baseline.json');
const UI_DIR = join(ROOT, 'node_modules', '@2026-p4-fe', 'ui');

const args = process.argv.slice(2);
const update = args.includes('--update');
const init = args.includes('--init');
const explicit = args.filter(arg => !arg.startsWith('--'));

function walk(dir, out = []) {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) walk(full, out);
    else if (full.endsWith('.css')) out.push(full);
  }
  return out;
}

const toRel = file => file.replace(ROOT, '').replaceAll('\\', '/').replace(/^\//, '');
const stripComments = stripCssComments;

// --- known custom properties: from the UI kit (any css under the package) + declared inside src/ ---
function declaredProps(text) {
  return [...stripComments(text).matchAll(/(--[\w-]+)\s*:/g)].map(match => match[1]);
}
const known = new Set();
const srcFiles = walk(join(ROOT, 'src'));
for (const file of srcFiles) declaredProps(readFileSync(file, 'utf8')).forEach(p => known.add(p));
const kitTokens = readKitTokenDeclarations(UI_DIR);
// Without the kit every kit token would read as unknown and the report would list false
// violations (audit #1314, M-01): an incomplete node_modules is an environment failure.
if (kitTokens.length === 0) {
  console.error(
    `[check:tokens] No tokens found in ${toRel(UI_DIR)}. Is @2026-p4-fe/ui installed? Run: npm run auth`,
  );
  process.exit(2);
}
for (const { name } of kitTokens) known.add(name);
// Properties set at runtime from TypeScript (style.setProperty('--x', ...) / [style.--x]).
for (const file of walkTs(join(ROOT, 'src'))) {
  const text = readFileSync(file, 'utf8');
  for (const match of text.matchAll(/(--[a-z][\w-]*)/g)) known.add(match[1]);
}

function walkTs(dir, out = []) {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) walkTs(full, out);
    else if (/\.(ts|html)$/.test(full) && !full.endsWith('.spec.ts')) out.push(full);
  }
  return out;
}

const COLOR = /#[0-9a-fA-F]{3,8}\b|\b(?:rgb|rgba|hsl|hsla)\(/;
const FONT_SIZE = /^font-size\s*:\s*([^;]+)/;
const FONT_FAMILY = /^font-family\s*:\s*([^;]+)/;

function scan(file) {
  const raw = readFileSync(file, 'utf8');
  const rawLines = raw.split('\n');
  const lines = stripComments(raw).split('\n');
  const counts = {};
  const bump = (category, line, detail) => {
    const exempt =
      /ui-kit#\d+/.test(rawLines[line] ?? '') || /ui-kit#\d+/.test(rawLines[line - 1] ?? '');
    if (exempt) return;
    counts[category] = (counts[category] ?? 0) + 1;
    (scan.details ??= []).push(`${toRel(file)}:${line + 1} [${category}] ${detail}`);
  };

  // One entry per declaration so `a { color: red; font-size: 13px }` on a single line is fully checked.
  const declarations = lines.flatMap((text, index) =>
    text.includes('{') || text.includes('}') || text.split(';').length > 2
      ? text.split(/[;{}]/).map(part => [part, index])
      : [[text, index]],
  );

  declarations.forEach(([text, index]) => {
    const line = text.trim();
    // Custom property declarations are where tokens are *defined*; never flag the value of --x: ...
    if (/^--[\w-]+\s*:/.test(line)) return;

    // Strip var(--x, fallback) fallbacks only for the color check target; keep original for the rest.
    if (COLOR.test(line.replace(/url\([^)]*\)/g, ''))) bump('color', index, line);

    const size = FONT_SIZE.exec(line);
    if (size && !/var\(|^inherit|^initial|^unset|^revert/.test(size[1].trim())) {
      bump('font-size', index, line);
    }
    const family = FONT_FAMILY.exec(line);
    if (family && !/var\(|^inherit|^initial|^unset|^revert/.test(family[1].trim())) {
      bump('font-family', index, line);
    }
    for (const match of line.matchAll(/var\(\s*(--[\w-]+)/g)) {
      if (!known.has(match[1])) bump('unknown-token', index, match[1]);
    }
  });
  return counts;
}

const files = (
  explicit.length > 0
    ? explicit
        .map(file => join(ROOT, file))
        .filter(file => file.endsWith('.css') && existsSync(file))
    : srcFiles
).filter(file => toRel(file).startsWith('src/'));

const current = {};
for (const file of files) {
  scan.details = [];
  const counts = scan(file);
  if (Object.keys(counts).length > 0) {
    current[toRel(file)] = { counts, details: scan.details };
  }
}

const strip = map =>
  Object.fromEntries(Object.entries(map).map(([file, value]) => [file, value.counts]));

if (init || update) {
  const previous = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};
  const next = {};
  for (const [file, value] of Object.entries(strip(current))) {
    next[file] = {};
    for (const [category, count] of Object.entries(value)) {
      const old = previous[file]?.[category];
      // --update only ever lowers the baseline; --init takes the current state.
      next[file][category] = init || old === undefined ? count : Math.min(old, count);
    }
  }
  mkdirSync(join(ROOT, '.harness'), { recursive: true });
  const sorted = Object.fromEntries(Object.entries(next).sort(([a], [b]) => a.localeCompare(b)));
  writeFileSync(BASELINE_FILE, `${JSON.stringify(sorted, null, 2)}\n`);
  const total = Object.values(sorted)
    .flatMap(v => Object.values(v))
    .reduce((a, b) => a + b, 0);
  console.log(
    `[check:tokens] Baseline written: ${Object.keys(sorted).length} file(s), ${total} violation(s).`,
  );
  process.exit(0);
}

const baseline = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};
const regressions = [];
let improved = 0;

for (const file of files.map(toRel)) {
  const now = current[file]?.counts ?? {};
  const allowed = baseline[file] ?? {};
  for (const category of new Set([...Object.keys(now), ...Object.keys(allowed)])) {
    const have = now[category] ?? 0;
    const limit = allowed[category] ?? 0;
    if (have > limit) {
      regressions.push({
        file,
        category,
        have,
        limit,
        details: current[file].details.filter(d => d.includes(`[${category}]`)),
      });
    } else if (have < limit) {
      improved += limit - have;
    }
  }
}

if (regressions.length > 0) {
  console.error('\n[check:tokens] New design-token violations (baseline exceeded):\n');
  for (const r of regressions) {
    console.error(`  ${r.file}  ${r.category}: ${r.have} (allowed ${r.limit})`);
    r.details.slice(0, 6).forEach(d => console.error(`      ${d}`));
  }
  console.error(
    '\nUse tokens from @2026-p4-fe/ui (--tpi-*, --fs-*, --font-*). If the token/color/size does not exist,' +
      '\nopen an issue in 2026-P4-FE/2026-PIV-TPI-UI-KIT (npm run ui-kit:issue) and tag the line with /* ui-kit#N */.\n',
  );
  process.exit(1);
}
if (improved > 0 && explicit.length === 0) {
  console.log(
    `[check:tokens] ${improved} violation(s) fixed below baseline. Run: node scripts/harness/check-tokens.mjs --update`,
  );
}
console.log('[check:tokens] OK');
