import { describe, expect, it } from 'vitest';
import type { LogFs } from './adapters/file-log';
import { createConsoleLogSink } from './adapters/console-log';
import { createMainLogging } from './main-logging';

function memoryFs(): LogFs & { files: Map<string, string> } {
  const files = new Map<string, string>();
  return {
    files,
    mkdir: () => Promise.resolve(),
    append: (file, data) => {
      files.set(file, (files.get(file) ?? '') + data);
      return Promise.resolve();
    },
    size: (file) => Promise.resolve(files.get(file)?.length),
    rename: () => Promise.resolve(),
    remove: () => Promise.resolve(),
    read: (file) => Promise.resolve(files.get(file) ?? ''),
  };
}

function consoleSpy(): {
  target: Pick<Console, 'debug' | 'info' | 'warn' | 'error'>;
  calls: [string, string][];
} {
  const calls: [string, string][] = [];
  const make =
    (level: string) =>
    (...args: unknown[]): void => {
      calls.push([level, args.map(String).join(' ')]);
    };
  return {
    calls,
    target: { debug: make('debug'), info: make('info'), warn: make('warn'), error: make('error') },
  };
}

describe('createConsoleLogSink', () => {
  it('prints component, message and fields on the matching console method', () => {
    const spy = consoleSpy();
    const sink = createConsoleLogSink(spy.target);
    sink.write({ ts: 't', level: 'warn', component: 'image', message: 'slow', fields: { n: 2 } });
    sink.write({ ts: 't', level: 'error', component: 'x', message: 'bad' });
    expect(spy.calls).toEqual([
      ['warn', '[image] slow {"n":2}'],
      ['error', '[x] bad'],
    ]);
  });
});

describe('createMainLogging', () => {
  const base = {
    dir: 'logs',
    now: () => Date.UTC(2026, 9, 6),
    schedule: (callback: () => void) => {
      void Promise.resolve().then(callback);
      return () => undefined;
    },
  };

  it('writes redacted records to the file and mirrors them to the console in development', async () => {
    const fs = memoryFs();
    const spy = consoleSpy();
    const { log, file } = createMainLogging({
      ...base,
      fs,
      development: true,
      console: spy.target,
      env: {},
    });
    log.child('session').info('renewed with Bearer abcdefghijklmnop');
    await file.flush();
    const written = [...fs.files.values()].join('');
    expect(written).toContain('"component":"session"');
    expect(written).not.toContain('abcdefghijklmnop');
    expect(spy.calls).toHaveLength(1);
    expect(spy.calls[0]?.[1]).not.toContain('abcdefghijklmnop');
  });

  it('a packaged build prints nothing to the console and ignores TPI_LOG_LEVEL', async () => {
    const fs = memoryFs();
    const spy = consoleSpy();
    const { log, file } = createMainLogging({
      ...base,
      fs,
      development: false,
      console: spy.target,
      env: { TPI_LOG_LEVEL: 'debug' },
    });
    log.debug('hidden');
    log.info('shown');
    await file.flush();
    expect(spy.calls).toEqual([]);
    const written = [...fs.files.values()].join('');
    expect(written).toContain('shown');
    expect(written).not.toContain('hidden');
    expect(log.level()).toBe('info');
  });

  it('a container flavour also prints the redacted records, so `docker logs` shows them', async () => {
    const fs = memoryFs();
    const spy = consoleSpy();
    const { log, file } = createMainLogging({
      ...base,
      fs,
      development: false,
      containerConsole: true,
      console: spy.target,
      env: { TPI_LOG_LEVEL: 'debug' },
    });
    log.debug('hidden');
    log.warn('relay failed for Bearer abcdefghijklmnop');
    await file.flush();
    expect(spy.calls).toHaveLength(1);
    expect(spy.calls[0]?.[0]).toBe('warn');
    expect(spy.calls[0]?.[1]).not.toContain('abcdefghijklmnop');
    // Still the packaged level: the environment cannot turn debug on.
    expect(log.level()).toBe('info');
    expect([...fs.files.values()].join('')).toContain('relay failed');
  });

  it('development honours TPI_LOG_LEVEL', () => {
    const { log } = createMainLogging({
      ...base,
      fs: memoryFs(),
      development: true,
      console: consoleSpy().target,
      env: { TPI_LOG_LEVEL: 'debug' },
    });
    expect(log.level()).toBe('debug');
  });
});
