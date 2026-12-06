import { spawn, execFileSync } from 'node:child_process';
import { createWriteStream } from 'node:fs';
import { mkdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { format, resolveConfig } from 'prettier';

// Angular compiles all selected specs before Vitest starts. Bound that compilation on 16 GB hosts;
// every discovered spec still runs, with the repository's unchanged runner, assertions and hooks.
const batchSize = Number(
  process.argv.find(arg => arg.startsWith('--batch-size='))?.split('=')[1] ?? 80,
);
if (!Number.isInteger(batchSize) || batchSize < 1 || batchSize > 100)
  throw new Error('Use --batch-size=1..100');
// A global ignore for generated "evidence/" must not hide tracked feature code with that name.
const files = execFileSync('rg', ['--files', '--no-ignore', 'src', '-g', '*.spec.ts'], {
  encoding: 'utf8',
})
  .trim()
  .split(/\r?\n/)
  .filter(Boolean)
  .map(file => file.replaceAll('\\', '/'))
  .sort();
if (!files.length) throw new Error('No Angular specs discovered');
const outputDirectory = path.resolve('evidence/node-barriers/full-suite-batches');
await mkdir(outputDirectory, { recursive: true });
const formatting = await resolveConfig(path.join(outputDirectory, 'report.json'));
// The global format gate also scans local JSON reports; keep generated evidence gate-compatible.
const persist = async (name, value) =>
  writeFile(
    path.join(outputDirectory, name),
    await format(JSON.stringify(value), { ...formatting, parser: 'json' }),
  );
const report = {
  base: execFileSync('git', ['rev-parse', 'HEAD'], { encoding: 'utf8' }).trim(),
  specCount: files.length,
  batchSize,
  files,
  batches: [],
};
await persist('manifest.json', report);
for (let offset = 0; offset < files.length; offset += batchSize) {
  const selected = files.slice(offset, offset + batchSize);
  const number = report.batches.length + 1;
  const logPath = path.join(outputDirectory, `batch-${String(number).padStart(2, '0')}.log`);
  const log = createWriteStream(logPath);
  const started = Date.now();
  process.stdout.write(
    `Batch ${number}/${Math.ceil(files.length / batchSize)}: ${selected.length} specs (${selected[0]})\n`,
  );
  const child = spawn(
    process.execPath,
    [
      'node_modules/@angular/cli/bin/ng.js',
      'test',
      '--watch=false',
      ...selected.map(file => `--include=${file}`),
    ],
    {
      stdio: ['ignore', 'pipe', 'pipe'],
      env: {
        ...process.env,
        VITEST_MAX_WORKERS: '1',
        NG_BUILD_MAX_WORKERS: '1',
        NODE_OPTIONS: '--max-old-space-size=4096',
        NO_COLOR: '1',
        FORCE_COLOR: '0',
      },
      windowsHide: true,
    },
  );
  let tail = '';
  const consume = chunk => {
    log.write(chunk);
    tail = (tail + chunk.toString()).slice(-150_000);
  };
  child.stdout.on('data', consume);
  child.stderr.on('data', consume);
  const code = await new Promise((resolve, reject) => {
    child.on('error', reject);
    // Wait for stdout/stderr to drain as well as process exit, so the last test summary is retained.
    child.on('close', resolve);
  });
  await new Promise(resolve => log.end(resolve));
  const plain = tail.replace(/\u001b\[[0-9;]*m/g, '');
  const summary = plain
    .split(/\r?\n/)
    .filter(line => /^\s*(Test Files|Tests|Duration)\s/.test(line));
  const batch = {
    number,
    code,
    seconds: Math.round((Date.now() - started) / 1000),
    specs: selected,
    logPath: path.relative(process.cwd(), logPath),
    summary,
  };
  report.batches.push(batch);
  await persist('report.json', report);
  process.stdout.write(`Batch ${number}: exit ${code}, ${batch.seconds}s\n${summary.join('\n')}\n`);
}
const failed = report.batches.filter(batch => batch.code !== 0);
process.stdout.write(
  `${report.specCount} specs assigned exactly once; ${report.batches.length - failed.length}/${report.batches.length} batches passed.\n`,
);
if (failed.length) {
  process.stderr.write(
    `Failed batches: ${failed.map(batch => batch.number).join(', ')}. See ${outputDirectory}\n`,
  );
  process.exitCode = 1;
}
