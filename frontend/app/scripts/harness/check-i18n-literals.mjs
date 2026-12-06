#!/usr/bin/env node
/**
 * i18n literals gate (AGENTS.md FORBIDDEN #12): user-facing copy goes through the dictionaries,
 * read with the `t` pipe or `I18nPort`, never written by hand in a .ts or .html file.
 *
 * Counts, per file of src/app (specs, stories, *.testing.ts and help-sources.ts left out), the lines whose
 * string literals or markup carry Spanish (see i18n-literals-rules.mjs). Comments never count.
 * It cannot see copy without accents ("Guardar"), so a pass is not proof that a file is clean.
 *
 * Existing debt lives in .harness/i18n-literals-baseline.json (ratchet, same model as
 * check-ui-kit): a file keeps its current count but never exceeds it; new files start at zero.
 *
 * Accepted exceptions, both with their reason written down:
 *   - a whole file in EXEMPT_FILES below;
 *   - one line, with `i18n-exempt: <reason>` on the same or the previous line
 *     (`// i18n-exempt: proper noun` or `<!-- i18n-exempt: brand name -->`).
 *
 * Usage:
 *   node scripts/harness/check-i18n-literals.mjs            # check everything
 *   node scripts/harness/check-i18n-literals.mjs a.ts       # check only these files
 *   node scripts/harness/check-i18n-literals.mjs --init     # write baseline from scratch
 *   node scripts/harness/check-i18n-literals.mjs --update   # only ever lowers the baseline
 */
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

import { scanSource } from './i18n-literals-rules.mjs';

const ROOT = process.cwd();
const BASELINE_FILE = join(ROOT, '.harness', 'i18n-literals-baseline.json');

/** Files whose Spanish is intended, with the reason. Keep this list short. */
const EXEMPT_FILES = {
  // AGENTS.md FORBIDDEN #12: the agreed Spanish texts shown while the dictionary is loading;
  // problem-details.model.spec.ts keeps them equal to errors.byType of es.json.
  'src/app/core/models/problem-details.model.ts': 'agreed fallback while the dictionary loads',
  // Quiz content, not interface copy: the practice questions in es/en/pt, where the answer key
  // (ordering, matching) compares the very same texts.
  'src/app/features/challenges/theoretical-challenges/data-access/practice-attempt.data.ts':
    'quiz content in three languages, graded against its own texts',
};

/**
 * Files that never reach the screen: specs, stories, test helpers, and the `help-sources.ts` of
 * each slice (the evidence behind each help, read only by its spec and the documentation; its
 * author names are proper nouns).
 */
const SKIPPED = /\.(spec|stories|testing)\.ts$|[\\/]help-sources\.ts$/;

const args = process.argv.slice(2);
const update = args.includes('--update');
const init = args.includes('--init');
const explicit = args.filter(arg => !arg.startsWith('--'));

const toRel = file => file.replace(ROOT, '').replaceAll('\\', '/').replace(/^\//, '');

function walk(dir, out = []) {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) walk(full, out);
    else out.push(full);
  }
  return out;
}

const files = (
  explicit.length > 0
    ? explicit.map(file => join(ROOT, file)).filter(file => existsSync(file))
    : walk(join(ROOT, 'src', 'app'))
)
  .filter(file => /\.(html|ts)$/.test(file) && !SKIPPED.test(file))
  .filter(file => toRel(file).startsWith('src/app/') && !(toRel(file) in EXEMPT_FILES));

const current = {};
for (const file of files) {
  const lines = scanSource(readFileSync(file, 'utf8'), file);
  if (lines.length > 0) current[toRel(file)] = lines;
}

if (init || update) {
  const previous = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};
  const next = {};
  for (const [file, lines] of Object.entries(current)) {
    const old = previous[file];
    if (init || old !== undefined) next[file] = init ? lines.length : Math.min(old, lines.length);
  }
  mkdirSync(join(ROOT, '.harness'), { recursive: true });
  const sorted = Object.fromEntries(Object.entries(next).sort(([a], [b]) => a.localeCompare(b)));
  writeFileSync(BASELINE_FILE, `${JSON.stringify(sorted, null, 2)}\n`);
  const total = Object.values(sorted).reduce((a, b) => a + b, 0);
  console.log(
    `[check:i18n] Baseline written: ${Object.keys(sorted).length} file(s), ${total} line(s).`,
  );
  process.exit(0);
}

const baseline = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};
const regressions = [];
let improved = 0;

for (const file of files.map(toRel)) {
  const have = current[file]?.length ?? 0;
  const limit = baseline[file] ?? 0;
  if (have > limit) regressions.push({ file, have, limit, lines: current[file] });
  else if (have < limit) improved += limit - have;
}

if (regressions.length > 0) {
  console.error('\n[check:i18n] Hand-written Spanish copy added outside the dictionaries:\n');
  for (const r of regressions) {
    console.error(`  ${r.file}: ${r.have} line(s) (allowed ${r.limit})`);
    console.error(`      lines ${r.lines.slice(0, 12).join(', ')}`);
  }
  console.error(
    '\nPut the text in src/assets/i18n/{es,en,pt}.json and read it with the `t` pipe or I18nPort.' +
      '\nA constant map (labels, select options) stores the key and translates it when shown.' +
      '\nOnly if the text is not user-facing copy (a proper noun, test data), mark the line with' +
      '\n`i18n-exempt: <reason>` on the same or the previous line.\n',
  );
  process.exit(1);
}
if (improved > 0 && explicit.length === 0) {
  console.log(
    `[check:i18n] ${improved} line(s) migrated below baseline. Run: npm run check:i18n:update`,
  );
}
console.log('[check:i18n] OK');
