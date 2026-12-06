#!/usr/bin/env node
/**
 * Double error gate (AGENTS.md FORBIDDEN #14): a request whose screen shows or absorbs its failure
 * carries `skipErrorToast()`; otherwise the person reads the failure twice, the screen's message
 * and the global toast. The other way round, a quiet request is told by its caller, or nobody tells
 * it. See error-toast-rules.mjs for what counts as showing and as quiet.
 *
 * Existing debt lives in .harness/error-toasts-baseline.json (ratchet, same model as check-i18n):
 * a file keeps its current count but never exceeds it; new files start at zero.
 *
 * Accepted exception, with its reason: `error-toast-exempt: <reason>` on the line of the call or on
 * the previous one (for example when the method has a loud branch the caller never takes).
 *
 * Usage:
 *   node scripts/harness/check-error-toasts.mjs            # check everything
 *   node scripts/harness/check-error-toasts.mjs --init     # write baseline from scratch
 *   node scripts/harness/check-error-toasts.mjs --update   # only ever lowers the baseline
 */
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';

import { findDoubleErrors } from './error-toast-rules.mjs';

const ROOT = process.cwd();
const BASELINE_FILE = join(ROOT, '.harness', 'error-toasts-baseline.json');
const SKIPPED = /\.(spec|stories|testing)\.ts$/;
const EXEMPT = /error-toast-exempt:\s*\S/;

const args = process.argv.slice(2);
const update = args.includes('--update');
const init = args.includes('--init');

function walk(dir, out = []) {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) walk(full, out);
    else if (full.endsWith('.ts') && !SKIPPED.test(full)) out.push(full);
  }
  return out;
}

const toRel = file => file.replace(ROOT, '').replaceAll('\\', '/').replace(/^\//, '');
const files = new Map(
  walk(join(ROOT, 'src', 'app')).map(file => [toRel(file), readFileSync(file, 'utf8')]),
);
const readTemplate = path => {
  const full = join(ROOT, path);
  return existsSync(full) ? readFileSync(full, 'utf8') : undefined;
};

const findings = findDoubleErrors(files, readTemplate, ROOT).filter(finding => {
  const lines = files.get(finding.file).split('\n');
  return !EXEMPT.test(lines[finding.line - 1] ?? '') && !EXEMPT.test(lines[finding.line - 2] ?? '');
});

const counts = {};
for (const finding of findings) counts[finding.file] = (counts[finding.file] ?? 0) + 1;

if (init) {
  mkdirSync(dirname(BASELINE_FILE), { recursive: true });
  writeFileSync(BASELINE_FILE, `${JSON.stringify(sortKeys(counts), null, 2)}\n`);
  console.log(
    `[check:error-toasts] baseline written: ${findings.length} finding(s) in ${Object.keys(counts).length} file(s).`,
  );
  process.exit(0);
}

const baseline = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};
const over = Object.entries(counts).filter(([file, count]) => count > (baseline[file] ?? 0));
const improved = Object.entries(baseline).filter(([file, count]) => (counts[file] ?? 0) < count);

if (update) {
  const next = {};
  for (const [file, count] of Object.entries(baseline)) {
    const current = Math.min(count, counts[file] ?? 0);
    if (current > 0) next[file] = current;
  }
  writeFileSync(BASELINE_FILE, `${JSON.stringify(sortKeys(next), null, 2)}\n`);
  console.log(`[check:error-toasts] baseline lowered in ${improved.length} file(s).`);
}

if (over.length) {
  console.error(
    '[check:error-toasts] A request failure is told twice (by its screen and by the global toast) or by nobody:',
  );
  for (const finding of findings.filter(f => over.some(([file]) => file === f.file))) {
    console.error(
      `  ${finding.file}:${finding.line}  ${finding.caller} -> ${finding.target}  (${finding.kind})`,
    );
  }
  console.error(
    '  Told twice: pass `{ context: skipErrorToast() }` (or the quiet option of the method). Told by nobody: say the failure in the handler, or let the toast say it. If either is on purpose, add `error-toast-exempt: <reason>` on that line.',
  );
  process.exit(1);
}
if (improved.length && !update) {
  console.log(
    `[check:error-toasts] ${improved.length} file(s) below baseline. Run: node scripts/harness/check-error-toasts.mjs --update`,
  );
}
console.log('[check:error-toasts] OK');

function sortKeys(object) {
  return Object.fromEntries(Object.entries(object).sort(([a], [b]) => a.localeCompare(b)));
}
