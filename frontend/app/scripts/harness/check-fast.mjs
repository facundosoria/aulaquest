#!/usr/bin/env node
/**
 * Fast local gate: runs ESLint, Stylelint and Prettier only on the files that changed.
 *
 * Usage:
 *   node scripts/harness/check-fast.mjs            # staged + unstaged + untracked files
 *   node scripts/harness/check-fast.mjs --staged   # only staged files (pre-commit)
 *   node scripts/harness/check-fast.mjs a.ts b.css # explicit files (editor hooks)
 *
 * It is the first line of defence; CI runs the full `npm run verify` as the last one.
 * ESLint errors block; warnings do not, the same as `lint:all`, so existing warnings in a file
 * never block whoever touches it.
 */
import { execFileSync, spawnSync } from 'node:child_process';
import { existsSync } from 'node:fs';

const args = process.argv.slice(2);
const stagedOnly = args.includes('--staged');
const explicit = args.filter(arg => !arg.startsWith('--'));

function git(...gitArgs) {
  return execFileSync('git', gitArgs, { encoding: 'utf8' })
    .split('\n')
    .map(line => line.trim())
    .filter(Boolean);
}

function changedFiles() {
  if (explicit.length > 0) return explicit;
  if (stagedOnly) return git('diff', '--cached', '--name-only', '--diff-filter=ACMR');
  return [
    ...new Set([
      ...git('diff', '--name-only', '--diff-filter=ACMR', 'HEAD'),
      ...git('ls-files', '--others', '--exclude-standard'),
    ]),
  ];
}

const files = changedFiles()
  .map(file => file.replaceAll('\\', '/'))
  .filter(file => existsSync(file) && file.startsWith('src/'));

const scriptFiles = files.filter(file => /\.(ts|html)$/.test(file));
const styleFiles = files.filter(file => /\.(css|scss)$/.test(file));
const formatFiles = files.filter(file => /\.(ts|html|css|scss|json|md)$/.test(file));

// The caches live in node_modules/.cache: `ng serve` and `ng build` delete every folder in
// .angular/cache except their own. Stylelint and Prettier share cache files with `lint:all`.
// Angular's lint builder appends the project name to its cache location, so its cache lives under
// node_modules/.cache/eslint/app while the direct ESLint CLI cache below is a file. Keep the
// remaining cache paths in sync with `lint:all` in package.json.
// Typed rules depend on other files, which the ESLint cache does not track, so a type change
// elsewhere can leave a stale pass locally. CI starts without the cache folder and runs lint cold.
const ESLINT_CACHE = [
  '--cache',
  '--cache-strategy=content',
  '--cache-location=node_modules/.cache/eslint/.eslintcache',
];
const STYLELINT_CACHE = [
  '--cache',
  '--cache-strategy=content',
  '--cache-location=node_modules/.cache/stylelint/.stylelintcache',
];
// Prettier 3 keys its cache on file content by default.
const PRETTIER_CACHE = ['--cache', '--cache-location=node_modules/.cache/prettier/.prettiercache'];

// Each step: [label, command, flags, files].
const steps = [
  scriptFiles.length > 0 && ['eslint', 'eslint', ESLINT_CACHE, scriptFiles],
  styleFiles.length > 0 && ['stylelint', 'stylelint', STYLELINT_CACHE, styleFiles],
  formatFiles.length > 0 && ['prettier', 'prettier', ['--check', ...PRETTIER_CACHE], formatFiles],
  scriptFiles.length > 0 && [
    'ui-kit',
    'node:scripts/harness/check-ui-kit-usage.mjs',
    [],
    scriptFiles,
  ],
  scriptFiles.length > 0 && [
    'i18n',
    'node:scripts/harness/check-i18n-literals.mjs',
    [],
    scriptFiles,
  ],
  styleFiles.length > 0 && ['tokens', 'node:scripts/harness/check-tokens.mjs', [], styleFiles],
].filter(Boolean);

if (steps.length === 0) {
  console.log('[check:fast] No changed source files to check.');
  process.exit(0);
}

const NPX_BATCH_SIZE = 40;

let failed = false;
for (const [label, command, flags, targets] of steps) {
  console.log(`[check:fast] ${label} (${targets.length} file(s))`);
  // On Windows npx runs through cmd.exe, whose command line caps at ~8 KB: a merge that
  // stages a hundred files overflows it, so the files go in batches. Node processes also hit
  // the Windows argument limit on large merges.
  for (let i = 0; i < targets.length; i += NPX_BATCH_SIZE) {
    const batch = targets.slice(i, i + NPX_BATCH_SIZE);
    const result = command.startsWith('node:')
      ? spawnSync('node', [command.slice(5), ...flags, ...batch], { stdio: 'inherit' })
      : spawnSync('npx', ['--no-install', command, ...flags, ...batch], {
          stdio: 'inherit',
          shell: process.platform === 'win32',
        });
    if (result.status !== 0) failed = true;
  }
}

if (failed) {
  console.error('\n[check:fast] FAILED. Fix the errors above (do not bypass the hooks).');
  process.exit(1);
}
console.log('[check:fast] OK');
