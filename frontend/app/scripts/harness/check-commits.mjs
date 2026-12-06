#!/usr/bin/env node
/**
 * Validates every commit message of the branch against the commit-msg rules and lists declared
 * bypasses (`Harness-Bypass:` trailer). Runs inside `npm run verify`, so skipping the local
 * commit-msg hook with --no-verify is still caught before the push.
 *
 * The base is origin/main for release/* and hotfix/* branches, origin/develop otherwise.
 */
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const git = (...args) => execFileSync('git', args, { encoding: 'utf8' }).trim();

const branch = git('rev-parse', '--abbrev-ref', 'HEAD');
const base = /^(release|hotfix)\//.test(branch) ? 'origin/main' : 'origin/develop';

try {
  git('rev-parse', '--verify', base);
} catch {
  console.warn(`[check:commits] ${base} not found locally (run git fetch). Skipping.`);
  process.exit(0);
}

const commits = git('log', '--no-merges', '--format=%H', `${base}..HEAD`)
  .split('\n')
  .filter(Boolean);
const dir = mkdtempSync(join(tmpdir(), 'commits-'));
const failed = [];
const bypasses = [];

for (const sha of commits) {
  const message = git('log', '-1', '--format=%B', sha);
  const file = join(dir, `${sha}.txt`);
  writeFileSync(file, message);
  const result = spawnSync('node', ['scripts/harness/commit-msg.mjs', file], { encoding: 'utf8' });
  if (result.status !== 0) failed.push(`${sha.slice(0, 8)}: ${result.stderr.trim()}`);
  const trailer = /^Harness-Bypass:\s*(.+)$/im.exec(message);
  if (trailer) bypasses.push(`${sha.slice(0, 8)}: ${trailer[1]}`);
}

if (bypasses.length > 0) {
  console.warn(`[check:commits] Declared bypasses:\n  ${bypasses.join('\n  ')}`);
}
if (failed.length > 0) {
  console.error(
    `[check:commits] ${failed.length} commit(s) break the rules:\n${failed.join('\n')}`,
  );
  process.exit(1);
}
console.log(`[check:commits] OK (${commits.length} commit(s) vs ${base})`);
