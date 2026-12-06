import { open, readFile } from 'node:fs/promises';
import { isAbsolute, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import { prepare } from './safety.mjs';
import { run } from './runner.mjs';

export async function main(args, env = process.env, io = {}) {
  const { read = readFile, openReport = path => open(path, 'wx', 0o600), execute = run,
    load = url => import(url), output = text => process.stdout.write(text) } = io;
  if (args.length !== 4 || args[0] !== '--run' || args[2] !== '--report'
      || env.ASSESSMENT_LOAD_AUTHORIZED !== 'isolated') {
    output('Opt-in required: ASSESSMENT_LOAD_AUTHORIZED=isolated node cli.mjs --run <external-manifest> --report <external-report>\n');
    return 2;
  }
  const controller = new AbortController();
  const stop = () => controller.abort();
  process.once('SIGINT', stop);
  process.once('SIGTERM', stop);
  let destination;
  try {
    if (resolve(args[1]) === resolve(args[3])) throw new Error('Report would overwrite fixture');
    const prepared = prepare(JSON.parse(await read(args[1], 'utf8')), env);
    const adapters = {};
    for (const [kind, key] of [['accounting', 'ASSESSMENT_LOAD_ACCOUNTING_ADAPTER'],
      ['readers', 'ASSESSMENT_LOAD_READER_ADAPTER']]) {
      if (env[key]) {
        if (!isAbsolute(env[key])) throw new Error('Adapter path must be absolute');
        const module = await load(pathToFileURL(env[key]).href);
        if (typeof module.default !== 'function') throw new Error('Adapter must export a default function');
        adapters[kind] = module.default;
      }
    }
    destination = await openReport(args[3]);
    const report = await execute(prepared, { ...adapters, signal: controller.signal });
    await destination.writeFile(`${JSON.stringify(report, null, 2)}\n`);
    output('Sanitized report written. External acceptance gates remain required.\n');
    return report.stopped || Object.values(report.gates).includes('FAIL') ? 1 : 0;
  } catch {
    // Never echo crypto/parser/HTTP/adapter errors: they can contain tokens or private fixture data.
    output('Load validation failed. Check isolated fixture, injected credentials, adapters and output path privately.\n');
    return 2;
  } finally {
    await destination?.close();
    process.removeListener('SIGINT', stop);
    process.removeListener('SIGTERM', stop);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  process.exitCode = await main(process.argv.slice(2));
}
