#!/usr/bin/env node
/**
 * Publishes the result of the LOCAL verification as a GitHub commit status named `local-verify`.
 * It costs no Actions minutes: the developer's machine is the CI, GitHub only records the outcome.
 *
 * Branch protection can then require the `local-verify` status, so a push made with --no-verify
 * (no status) cannot be merged.
 *
 * Usage (normally called by .husky/pre-push after `npm run verify` passed):
 *   node scripts/harness/report-status.mjs [sha ...]   # defaults to HEAD
 *
 * The status is only posted when tracked files are clean, so it always describes the pushed code.
 * A commit must exist on GitHub before it can receive a status, so this waits for the push.
 */
import { execFileSync } from 'node:child_process';
import { appendFileSync, mkdirSync } from 'node:fs';

const CONTEXT = 'local-verify';
const run = (cmd, args) => execFileSync(cmd, args, { encoding: 'utf8' }).trim();
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

function log(message) {
  mkdirSync('.harness', { recursive: true });
  appendFileSync('.harness/status.log', `${new Date().toISOString()} ${message}\n`);
  console.log(`[report-status] ${message}`);
}

try {
  const dirty = run('git', ['status', '--porcelain', '--untracked-files=no']);
  if (dirty) {
    log(
      'Tracked files have uncommitted changes: verification does not describe the pushed code. No status posted (commit or stash, then run npm run verify:push).',
    );
    process.exit(0);
  }

  const shas =
    process.argv.slice(2).length > 0 ? process.argv.slice(2) : [run('git', ['rev-parse', 'HEAD'])];
  const repo = run('gh', ['repo', 'view', '--json', 'nameWithOwner', '-q', '.nameWithOwner']);

  for (const sha of shas) {
    const tree = run('git', ['rev-parse', '--short=8', `${sha}^{tree}`]);
    let exists = false;
    for (let attempt = 0; attempt < 24 && !exists; attempt++) {
      try {
        run('gh', ['api', `repos/${repo}/commits/${sha}`, '--silent']);
        exists = true;
      } catch {
        await sleep(5000); // waits up to ~2 min for the push to land
      }
    }
    if (!exists) {
      log(`${sha.slice(0, 8)} never reached GitHub. No status posted.`);
      continue;
    }
    run('gh', [
      'api',
      '-X',
      'POST',
      `repos/${repo}/statuses/${sha}`,
      '-f',
      'state=success',
      '-f',
      `context=${CONTEXT}`,
      '-f',
      `description=npm run verify passed locally (tree ${tree}) ${new Date().toISOString().slice(0, 16)}Z`,
    ]);
    log(`${sha.slice(0, 8)} -> ${CONTEXT}: success`);
  }
} catch (error) {
  log(`Could not post the status: ${error.message.split('\n')[0]}. Run npm run verify:push later.`);
}
