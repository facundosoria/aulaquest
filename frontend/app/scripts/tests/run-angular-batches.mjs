#!/usr/bin/env node
/** Run the same Angular specs as CI in bounded, sequential bundles on memory-limited machines.
 * No configuration or hooks are bypassed. Logs and a complete file manifest stay in test-results.
 */
import { execFileSync, spawn } from 'node:child_process';
import { closeSync, mkdirSync, openSync, readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';

const batchSize = Number(process.env.ANGULAR_TEST_BATCH_SIZE ?? 90);
if (!Number.isInteger(batchSize) || batchSize < 1 || batchSize > 150)
  throw new Error('ANGULAR_TEST_BATCH_SIZE must be an integer between 1 and 150');
const scopes = (process.env.ANGULAR_TEST_SCOPES ?? '').split(',').filter(Boolean);
const files = [
  ...new Set(
    execFileSync(
      'git',
      ['ls-files', '--cached', '--others', '--exclude-standard', '--', 'src/**/*.spec.ts'],
      { encoding: 'utf8' },
    )
      .trim()
      .split(/\r?\n/)
      .filter(Boolean),
  ),
]
  .filter(file => !scopes.length || scopes.some(scope => file.startsWith(scope)))
  .sort((a, b) => {
    const priority = path =>
      /features\/(roadmap|harbor)\/|core\/layout\/character-modal\//.test(path) ? 0 : 1;
    return priority(a) - priority(b) || a.localeCompare(b);
  });
if (!files.length) throw new Error('No Angular specs matched the requested scopes');
const output = resolve(process.env.ANGULAR_TEST_OUTPUT ?? 'test-results/angular-batches');
mkdirSync(output, { recursive: true });
const batches = Array.from({ length: Math.ceil(files.length / batchSize) }, (_, i) =>
  files.slice(i * batchSize, (i + 1) * batchSize),
);
const report = {
  commit: execFileSync('git', ['rev-parse', 'HEAD'], { encoding: 'utf8' }).trim(),
  started: new Date().toISOString(),
  totalFiles: files.length,
  totalBatches: batches.length,
  results: [],
};
const save = () =>
  writeFileSync(resolve(output, 'summary.json'), JSON.stringify(report, null, 2) + '\n');
save();
for (const [index, batch] of batches.entries()) {
  const log = resolve(output, `batch-${String(index + 1).padStart(2, '0')}.log`);
  const descriptor = openSync(log, 'w');
  const started = Date.now();
  process.stdout.write(
    `Batch ${index + 1}/${batches.length}: ${batch.length} files (${batch[0]})\n`,
  );
  const options = (process.env.NODE_OPTIONS ?? '')
    .replace(/--max-old-space-size(?:=|\s+)\d+/g, '')
    .trim();
  let code;
  try {
    code = await new Promise((accept, reject) => {
      const child = spawn(
        process.execPath,
        [
          resolve('node_modules/@angular/cli/bin/ng.js'),
          'test',
          '--no-watch',
          ...batch.map(file => `--include=${file}`),
        ],
        {
          stdio: ['ignore', descriptor, descriptor],
          env: {
            ...process.env,
            CI: '1',
            NG_BUILD_MAX_WORKERS: '1',
            NG_BUILD_CHUNKS_ROLLDOWN: '0',
            NG_BUILD_PARALLEL_TS: '0',
            VITEST_MAX_WORKERS: '1',
            NODE_OPTIONS: `${options} --max-old-space-size=4096`.trim(),
          },
        },
      );
      child.once('error', reject);
      child.once('exit', (status, signal) => accept(status ?? signal ?? 1));
    });
  } finally {
    closeSync(descriptor);
  }
  const text = readFileSync(log, 'utf8').replace(/\x1b\[[0-9;]*m/g, '');
  const summary =
    text
      .split(/\r?\n/)
      .filter(line => /^\s*Tests\s+/.test(line))
      .at(-1) ?? '';
  const result = {
    batch: index + 1,
    files: batch,
    code,
    seconds: Math.round((Date.now() - started) / 1000),
    passed: Number(summary.match(/(\d+) passed/)?.[1] ?? 0),
    failed: Number(summary.match(/(\d+) failed/)?.[1] ?? 0),
    skipped: Number(summary.match(/(\d+) skipped/)?.[1] ?? 0),
    failedFiles: [
      ...new Set(
        [...text.matchAll(/FAIL\s+(?:\|[^|]+\|\s*)?(src\/[^\s]+\.spec\.ts)/g)].map(
          match => match[1],
        ),
      ),
    ],
    log,
  };
  report.results.push(result);
  save();
  process.stdout.write(
    `Batch ${index + 1}: exit ${code}; ${result.passed} passed, ${result.failed} failed (${result.seconds}s)\n`,
  );
  // A shared compilation failure must be fixed before recompiling every remaining bundle.
  if (code !== 0 && !/Test Files/.test(text)) {
    process.stderr.write(`Compilation/runner failure; inspect ${log}\n`);
    break;
  }
}
report.finished = new Date().toISOString();
save();
process.exitCode =
  report.results.length !== batches.length || report.results.some(result => result.code !== 0)
    ? 1
    : 0;
