#!/usr/bin/env node
/**
 * UI-kit gate (AGENTS.md FORBIDDEN #11): native controls must come from `@2026-p4-fe/ui`.
 *
 * Flags raw <button>, <table>, <select>, <input>, <textarea>, <dialog> and <progress> in templates
 * (src/app/**\/*.html and inline templates in *.ts) and suggests the Generic* replacement.
 *
 * Existing debt lives in .harness/ui-kit-baseline.json (ratchet, same model as check-tokens):
 * a file keeps its current count but never exceeds it; new files start at zero.
 *
 * A native <button> or <a> carrying the kit's `genericButton` directive (GenericButtonStyle), or a
 * native <button> carrying `genericIconButton` (GenericIconButton), is a kit control, not a raw one.
 *
 * Accepted exception: a reference to a UI-kit issue on the same or previous line, e.g.
 *   <!-- ui-kit#123: GenericXxx does not exist yet -->   or   // TODO(ui-kit#123): replace with GenericXxx
 *
 * Usage:
 *   node scripts/harness/check-ui-kit-usage.mjs            # check everything
 *   node scripts/harness/check-ui-kit-usage.mjs a.html     # check only these files
 *   node scripts/harness/check-ui-kit-usage.mjs --init     # write baseline from scratch
 *   node scripts/harness/check-ui-kit-usage.mjs --update   # only ever lowers the baseline
 */
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const ROOT = process.cwd();
const BASELINE_FILE = join(ROOT, '.harness', 'ui-kit-baseline.json');

const SUGGESTIONS = {
  button: 'GenericButton / GenericIconButton, or <button genericButton> (GenericButtonStyle)',
  table: 'GenericTable',
  select: 'GenericSelect / GenericCombobox / GenericDropdown',
  input:
    'GenericInput / GenericCheckbox / GenericSwitch / GenericRadioGroup / GenericSearchField / GenericOtpInput',
  textarea: 'GenericTextarea',
  dialog: 'GenericModal / GenericDrawer',
  progress: 'GenericProgress / GenericXpBar',
};
const NATIVE_TAG = new RegExp(`<(${Object.keys(SUGGESTIONS).join('|')})(?=[\\s>/])`, 'g');
const STYLED_BY_KIT = /(^|\s)(genericButton|genericIconButton)(?=[\s=>/]|$)/;

/** Text of the start tag that begins at `lines[index]`, column `column`; it may span lines. */
function startTag(lines, index, column) {
  let tag = '';
  let quote = null;
  for (let i = index; i < lines.length; i++) {
    for (const char of i === index ? lines[i].slice(column) : lines[i]) {
      tag += char;
      if (quote) {
        if (char === quote) quote = null;
      } else if (char === '"' || char === "'") {
        quote = char;
      } else if (char === '>') {
        return tag;
      }
    }
    tag += '\n';
  }
  return tag;
}

const args = process.argv.slice(2);
const update = args.includes('--update');
const init = args.includes('--init');
const explicit = args.filter(arg => !arg.startsWith('--'));

const toRel = file => file.replace(ROOT, '').replaceAll('\\', '/').replace(/^\//, '');

function walk(dir, out = []) {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) walk(full, out);
    else if (/\.(html|ts)$/.test(full) && !/\.(spec|stories)\.ts$/.test(full)) out.push(full);
  }
  return out;
}

const files = (
  explicit.length > 0
    ? explicit.map(file => join(ROOT, file)).filter(file => existsSync(file))
    : walk(join(ROOT, 'src', 'app'))
).filter(file => /\.(html|ts)$/.test(file) && !/\.spec\.ts$/.test(file));

function scan(file) {
  const lines = readFileSync(file, 'utf8').split('\n');
  const counts = {};
  const details = [];
  lines.forEach((line, index) => {
    const trimmed = line.trim();
    // Prose in comments (JSDoc, // notes, <!-- -->) is not markup.
    if (/^(\/\/|\*|\/\*|<!--)/.test(trimmed)) return;
    for (const match of line.matchAll(NATIVE_TAG)) {
      const exempt = /ui-kit#\d+/.test(line) || /ui-kit#\d+/.test(lines[index - 1] ?? '');
      if (exempt) continue;
      const tag = match[1];
      if (tag === 'button' && STYLED_BY_KIT.test(startTag(lines, index, match.index))) continue;
      counts[tag] = (counts[tag] ?? 0) + 1;
      details.push(`${toRel(file)}:${index + 1} <${tag}> -> use ${SUGGESTIONS[tag]}`);
    }
  });
  return { counts, details };
}

const current = {};
for (const file of files) {
  const result = scan(file);
  if (Object.keys(result.counts).length > 0) current[toRel(file)] = result;
}

if (init || update) {
  const previous = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};
  const next = {};
  for (const [file, { counts }] of Object.entries(current)) {
    next[file] = {};
    for (const [tag, count] of Object.entries(counts)) {
      const old = previous[file]?.[tag];
      next[file][tag] = init || old === undefined ? count : Math.min(old, count);
    }
  }
  mkdirSync(join(ROOT, '.harness'), { recursive: true });
  const sorted = Object.fromEntries(Object.entries(next).sort(([a], [b]) => a.localeCompare(b)));
  writeFileSync(BASELINE_FILE, `${JSON.stringify(sorted, null, 2)}\n`);
  const total = Object.values(sorted)
    .flatMap(v => Object.values(v))
    .reduce((a, b) => a + b, 0);
  console.log(
    `[check:ui-kit] Baseline written: ${Object.keys(sorted).length} file(s), ${total} native control(s).`,
  );
  process.exit(0);
}

const baseline = existsSync(BASELINE_FILE) ? JSON.parse(readFileSync(BASELINE_FILE, 'utf8')) : {};
const regressions = [];
let improved = 0;

for (const file of files.map(toRel)) {
  const now = current[file]?.counts ?? {};
  const allowed = baseline[file] ?? {};
  for (const tag of new Set([...Object.keys(now), ...Object.keys(allowed)])) {
    const have = now[tag] ?? 0;
    const limit = allowed[tag] ?? 0;
    if (have > limit) {
      regressions.push({
        file,
        tag,
        have,
        limit,
        details: current[file].details.filter(d => d.includes(` <${tag}> `)),
      });
    } else if (have < limit) {
      improved += limit - have;
    }
  }
}

if (regressions.length > 0) {
  console.error('\n[check:ui-kit] Native controls added where @2026-p4-fe/ui has a component:\n');
  for (const r of regressions) {
    console.error(`  ${r.file}  <${r.tag}>: ${r.have} (allowed ${r.limit})`);
    r.details.slice(0, 6).forEach(d => console.error(`      ${d}`));
  }
  console.error(
    '\nImport the Generic* component from @2026-p4-fe/ui. If it (or a variant/input) does not exist,' +
      '\nrun `npm run ui-kit:issue` to open the issue in 2026-P4-FE/2026-PIV-TPI-UI-KIT and mark the line' +
      '\nwith `ui-kit#N` (e.g. <!-- ui-kit#123 -->). Never build a local copy silently.\n',
  );
  process.exit(1);
}
if (improved > 0 && explicit.length === 0) {
  console.log(
    `[check:ui-kit] ${improved} native control(s) migrated below baseline. Run: npm run check:ui-kit:update`,
  );
}
console.log('[check:ui-kit] OK');
