import { describe, expect, it } from 'vitest';
import {
  binaryInteractiveCommand,
  decodeOutput,
  interactiveCommand,
  runCommand,
  streamCommand,
  summarize,
} from './exec';

describe('decodeOutput', () => {
  it('decodes UTF-16LE with a BOM (wsl.exe)', () => {
    const buffer = Buffer.concat([Buffer.from([0xff, 0xfe]), Buffer.from('Ubuntu 2', 'utf16le')]);
    expect(decodeOutput(buffer)).toBe('Ubuntu 2');
  });

  it('decodes UTF-16LE without a BOM', () => {
    expect(decodeOutput(Buffer.from('  NAME  STATE', 'utf16le'))).toBe('  NAME  STATE');
  });

  it('decodes plain UTF-8', () => {
    expect(decodeOutput(Buffer.from('27.1.0 ñ', 'utf8'))).toBe('27.1.0 ñ');
  });
});

describe('summarize', () => {
  it('flattens whitespace and truncates long output', () => {
    expect(summarize('a\n  b\t c')).toBe('a b c');
    expect(summarize('x'.repeat(10), 4)).toBe('xxxx...');
  });
});

describe('runCommand', () => {
  it('captures stdout and a zero exit code', async () => {
    const result = await runCommand(process.execPath, ['-e', 'process.stdout.write("hi")']);
    expect(result.exitCode).toBe(0);
    expect(result.failure).toBeUndefined();
    expect(result.stdout.toString()).toBe('hi');
  });

  it('reports a non-zero exit code as failed', async () => {
    const result = await runCommand(process.execPath, ['-e', 'process.exit(3)']);
    expect(result).toMatchObject({ exitCode: 3, failure: 'failed' });
  });

  it('reports a missing executable as not-found', async () => {
    const result = await runCommand('tpi-definitely-not-a-command', []);
    expect(result.failure).toBe('not-found');
  });

  it('reports a timeout', async () => {
    const result = await runCommand(process.execPath, ['-e', 'setTimeout(()=>{},5000)'], {
      timeoutMs: 200,
    });
    expect(result.failure).toBe('timeout');
  });

  it('merges the extra environment into the child only', async () => {
    const result = await runCommand(
      process.execPath,
      ['-e', 'process.stdout.write(process.env.TPI_TEST_VAR ?? "none")'],
      { env: { TPI_TEST_VAR: 'yes' } },
    );
    expect(result.stdout.toString()).toBe('yes');
    expect(process.env.TPI_TEST_VAR).toBeUndefined();
  });

  it('reports a cancelled run as aborted and not as a timeout', async () => {
    const controller = new AbortController();
    const pending = runCommand(process.execPath, ['-e', 'setTimeout(()=>{},10000)'], {
      signal: controller.signal,
    });
    setTimeout(() => {
      controller.abort();
    }, 50);
    const result = await pending;
    expect(result.failure).toBe('aborted');
    expect(result.exitCode).toBeNull();
  });
});

describe('streamCommand', () => {
  it('delivers stdout and stderr chunks and settles with the exit code', async () => {
    const out: string[] = [];
    const errs: string[] = [];
    const handle = streamCommand(
      process.execPath,
      ['-e', 'process.stdout.write("a");process.stderr.write("b")'],
      { onStdout: (c) => out.push(c.toString()), onStderr: (c) => errs.push(c.toString()) },
    );
    expect(await handle.done).toEqual({ exitCode: 0 });
    expect(out.join('')).toBe('a');
    expect(errs.join('')).toBe('b');
  });

  it('reports a non-zero exit as failed and a missing executable as not-found', async () => {
    const noop = { onStdout: () => undefined, onStderr: () => undefined };
    const failed = streamCommand(process.execPath, ['-e', 'process.exit(2)'], noop);
    expect(await failed.done).toEqual({ exitCode: 2, failure: 'failed' });
    const missing = streamCommand('tpi-definitely-not-a-command', [], noop);
    expect(await missing.done).toEqual({ exitCode: null, failure: 'not-found' });
  });

  it('settles without failure once stopped', async () => {
    const noop = { onStdout: () => undefined, onStderr: () => undefined };
    const handle = streamCommand(process.execPath, ['-e', 'setTimeout(()=>{},10000)'], noop);
    handle.stop();
    const result = await handle.done;
    expect(result.failure).toBeUndefined();
  });
});

describe('interactiveCommand', () => {
  it('feeds stdin to the child and reads its answer until EOF', async () => {
    const out: string[] = [];
    const handle = interactiveCommand(
      process.execPath,
      ['-e', 'process.stdin.on("data", (d) => process.stdout.write(d.toString().toUpperCase()))'],
      { onStdout: (c) => out.push(c.toString()), onStderr: () => undefined },
    );
    handle.write('hello');
    handle.endInput();
    expect(await handle.done).toEqual({ exitCode: 0 });
    expect(out.join('')).toBe('HELLO');
  });

  it('settles without failure once stopped, and tolerates writes after that', async () => {
    const noop = { onStdout: () => undefined, onStderr: () => undefined };
    const handle = interactiveCommand(process.execPath, ['-e', 'setTimeout(()=>{},10000)'], noop);
    handle.stop();
    expect((await handle.done).failure).toBeUndefined();
    expect(() => {
      handle.write('late');
      handle.endInput();
    }).not.toThrow();
  });

  it('reports a missing executable as not-found', async () => {
    const handle = interactiveCommand('tpi-definitely-not-a-command', [], {
      onStdout: () => undefined,
      onStderr: () => undefined,
    });
    expect(await handle.done).toEqual({ exitCode: null, failure: 'not-found' });
  });

  it('delivers stderr while the child runs', async () => {
    const errs: string[] = [];
    const handle = interactiveCommand(process.execPath, ['-e', 'process.stderr.write("oops")'], {
      onStdout: () => undefined,
      onStderr: (chunk) => errs.push(chunk.toString()),
    });
    handle.endInput();

    expect(await handle.done).toEqual({ exitCode: 0 });
    expect(errs.join('')).toBe('oops');
  });
});

describe('binaryInteractiveCommand', () => {
  const noop = { onStdout: () => undefined, onStderr: () => undefined };

  it('feeds binary chunks and reads stdout and stderr until EOF', async () => {
    const out: Buffer[] = [];
    const errs: Buffer[] = [];
    const handle = binaryInteractiveCommand(
      process.execPath,
      [
        '-e',
        'process.stdin.on("data", (d) => process.stdout.write(d)); process.stderr.write("err")',
      ],
      { onStdout: (chunk) => out.push(chunk), onStderr: (chunk) => errs.push(chunk) },
    );
    const chunk = Buffer.from([0, 1, 2, 255, 128, 10, 13]);
    handle.onDrain(() => undefined);

    expect(handle.write(chunk)).toBe(true);
    handle.endInput();

    expect(await handle.done).toEqual({ exitCode: 0 });
    expect(Buffer.concat(out)).toEqual(chunk);
    expect(Buffer.concat(errs).toString()).toBe('err');
  });

  it('reports failed, not-found and stopped outcomes', async () => {
    const failed = binaryInteractiveCommand(process.execPath, ['-e', 'process.exit(2)'], noop);
    expect(await failed.done).toEqual({ exitCode: 2, failure: 'failed' });

    const missing = binaryInteractiveCommand('tpi-definitely-not-a-command', [], noop);
    expect(await missing.done).toEqual({ exitCode: null, failure: 'not-found' });

    const stopped = binaryInteractiveCommand(
      process.execPath,
      ['-e', 'setTimeout(()=>{},10000)'],
      noop,
    );
    stopped.stop();
    expect((await stopped.done).failure).toBeUndefined();
    // A write after the stop must not throw: the child is gone and its pipe is closed.
    expect(() => {
      stopped.write(Buffer.alloc(8));
      stopped.endInput();
    }).not.toThrow();
  });

  it('notifies when stdin drains after backpressure', async () => {
    const handle = binaryInteractiveCommand(
      process.execPath,
      [
        '-e',
        'process.stdin.pause(); setTimeout(() => process.stdin.resume(), 100); process.stdin.on("data", () => {})',
      ],
      noop,
    );
    const drained = new Promise<void>((resolve) => {
      handle.onDrain(resolve);
    });

    expect(handle.write(Buffer.alloc(1024 * 1024))).toBe(false);
    await Promise.race([
      drained,
      new Promise<never>((_resolve, reject) => {
        setTimeout(() => {
          reject(new Error('stdin did not drain'));
        }, 5000);
      }),
    ]);
    handle.endInput();
    expect((await handle.done).failure).toBeUndefined();
  });

  it('never lets a broken pipe crash the app when the child is already gone', async () => {
    const unhandled: unknown[] = [];
    const onUnhandled = (reason: unknown): void => {
      unhandled.push(reason);
    };
    process.on('unhandledRejection', onUnhandled);
    try {
      const handle = binaryInteractiveCommand(process.execPath, ['-e', 'process.exit(0)'], noop);
      await handle.done;
      expect(handle.write(Buffer.alloc(1024 * 1024))).toBe(false);
      await new Promise((resolve) => setTimeout(resolve, 50));
      expect(unhandled).toEqual([]);
    } finally {
      process.off('unhandledRejection', onUnhandled);
    }
  });
});
