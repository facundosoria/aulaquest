#!/usr/bin/env node
/**
 * UI patterns gate: deviations from the UI standards of docs/audits/ui-standardization (README,
 * section 5.1) that are cheap to find in a template. Same ratchet model as check-ui-kit-usage:
 * a file keeps the count it has in .harness/ui-patterns-baseline.json but never exceeds it, and a
 * new file starts at zero. A `ui-kit#N` reference on the same or the previous line accepts a line.
 *
 * No rule is active by default and this script is not part of `lint:all` or `check:fast`, so it
 * blocks nothing yet. Rules are switched on with `--rules`, to measure or to write a baseline.
 *
 * Usage:
 *   node scripts/harness/check-ui-patterns.mjs --rules all              # report, never fails
 *   node scripts/harness/check-ui-patterns.mjs --rules select-name,spinner-label
 *   node scripts/harness/check-ui-patterns.mjs --rules select-name --check   # ratchet, exit 1
 *   node scripts/harness/check-ui-patterns.mjs --rules select-name --init    # write baseline
 *   node scripts/harness/check-ui-patterns.mjs --rules select-name --update  # only lowers it
 *   node scripts/harness/check-ui-patterns.mjs --stale-refs             # needs the cache file
 *
 * `--stale-refs` reads .harness/ui-kit-issues.json and never the network. The cache is written by
 * hand from `gh issue list -R 2026-P4-FE/2026-PIV-TPI-UI-KIT --state all --json number,state`.
 */
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

import {
  RULE_NAMES,
  normalizeIssueCache,
  readKitInputs,
  scanSource,
  staleKitRefs,
} from './ui-patterns-rules.mjs';

const ROOT = process.cwd();
const BASELINE_FILE = join(ROOT, '.harness', 'ui-patterns-baseline.json');
const ISSUES_CACHE = join(ROOT, '.harness', 'ui-kit-issues.json');
const KIT_TYPES = join(ROOT, 'node_modules', '@2026-p4-fe', 'ui', 'types', '2026-p4-fe-ui.d.ts');

const args = process.argv.slice(2);
const flagValue = name => {
  const index = args.indexOf(name);
  return index === -1 ? undefined : args[index + 1];
};
const init = args.includes('--init');
const update = args.includes('--update');
const check = args.includes('--check');
const staleRefs = args.includes('--stale-refs');
const requested = flagValue('--rules');
const rules =
  requested === undefined ? [] : requested === 'all' ? RULE_NAMES : requested.split(',');
const unknown = rules.filter(rule => !RULE_NAMES.includes(rule));
if (unknown.length > 0) {
  console.error(`[check:ui-patterns] Unknown rule(s): ${unknown.join(', ')}`);
  console.error(`Available: ${RULE_NAMES.join(', ')}`);
  process.exit(2);
}

const toRel = file => file.replace(ROOT, '').split('\\').join('/').replace(/^\//, '');

function walk(dir, out = []) {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) walk(full, out);
    else if (/\.(html|ts)$/.test(full) && !/\.(spec|stories)\.ts$/.test(full)) out.push(full);
  }
  return out;
}

const files = walk(join(ROOT, 'src', 'app'));
const kitInputs = existsSync(KIT_TYPES) ? readKitInputs(readFileSync(KIT_TYPES, 'utf8')) : {};
const cache =
  staleRefs && existsSync(ISSUES_CACHE)
    ? normalizeIssueCache(JSON.parse(readFileSync(ISSUES_CACHE, 'utf8')))
    : null;

if (staleRefs && cache === null) {
  console.log('[check:ui-patterns] No .harness/ui-kit-issues.json: stale-kit-ref skipped.');
}

// current[file][rule] = { count, details }
const current = {};
for (const file of files) {
  const rel = toRel(file);
  const source = readFileSync(file, 'utf8');
  const found = [
    ...scanSource(source, { file: rel, kitInputs }, rules),
    ...(cache === null ? [] : staleKitRefs(source, cache)),
  ];
  for (const item of found) {
    const entry = ((current[rel] ??= {})[item.rule] ??= { count: 0, details: [] });
    entry.count += 1;
    entry.details.push(`${rel}:${item.line} ${item.message}`);
  }
}

const activeRules = [...rules, ...(cache === null ? [] : ['stale-kit-ref'])];
if (activeRules.length === 0) {
  console.log('[check:ui-patterns] No rule is active. Use --rules <names|all> or --stale-refs.');
  process.exit(0);
}

const baseline = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};

if (init || update) {
  const next = {};
  for (const [file, byRule] of Object.entries(baseline)) {
    for (const [rule, count] of Object.entries(byRule)) {
      // Rules that are not being written keep what they had.
      if (!activeRules.includes(rule)) (next[file] ??= {})[rule] = count;
    }
  }
  for (const [file, byRule] of Object.entries(current)) {
    for (const [rule, { count }] of Object.entries(byRule)) {
      const old = baseline[file]?.[rule];
      // `--update` only lowers: a file or rule with no entry is a new deviation, and only `--init` accepts it.
      if (init) (next[file] ??= {})[rule] = count;
      else if (old !== undefined) (next[file] ??= {})[rule] = Math.min(old, count);
    }
  }
  mkdirSync(join(ROOT, '.harness'), { recursive: true });
  const sorted = Object.fromEntries(Object.entries(next).sort(([a], [b]) => a.localeCompare(b)));
  writeFileSync(BASELINE_FILE, `${JSON.stringify(sorted, null, 2)}\n`);
  const total = Object.values(sorted)
    .flatMap(Object.values)
    .reduce((a, b) => a + b, 0);
  console.log(
    `[check:ui-patterns] Baseline written: ${Object.keys(sorted).length} file(s), ${total} deviation(s).`,
  );
  process.exit(0);
}

const totals = Object.fromEntries(activeRules.map(rule => [rule, 0]));
const regressions = [];
let improved = 0;
for (const file of new Set([...Object.keys(current), ...Object.keys(baseline)])) {
  for (const rule of activeRules) {
    const have = current[file]?.[rule]?.count ?? 0;
    const limit = baseline[file]?.[rule] ?? 0;
    totals[rule] += have;
    if (have > limit)
      regressions.push({ file, rule, have, limit, details: current[file][rule].details });
    else if (have < limit) improved += limit - have;
  }
}

console.log('[check:ui-patterns] Deviations found per rule:');
for (const [rule, total] of Object.entries(totals)) console.log(`  ${rule}: ${total}`);

if (check && regressions.length > 0) {
  console.error('\n[check:ui-patterns] Deviations added over the baseline:\n');
  for (const r of regressions) {
    console.error(`  ${r.file}  ${r.rule}: ${r.have} (allowed ${r.limit})`);
    r.details.slice(0, 6).forEach(detail => console.error(`      ${detail}`));
  }
  console.error('\nFix them, or tag a known kit gap with `ui-kit#N` (npm run ui-kit:issue).\n');
  process.exit(1);
}
if (check && improved > 0) {
  console.log(`[check:ui-patterns] ${improved} deviation(s) below baseline. Run it with --update.`);
}
if (check) console.log('[check:ui-patterns] OK');
