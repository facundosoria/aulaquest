import { PortError } from '@tpi/core';
import { describe, expect, it } from 'vitest';
import { createDevIdeImageSource } from './dev-ide-image';
import type { CommandResult, CommandRunner } from './exec';

const ID = `sha256:${'b'.repeat(64)}`;

const ok = (stdout = ''): CommandResult => ({
  exitCode: 0,
  stdout: Buffer.from(stdout),
  stderr: Buffer.alloc(0),
});
const failed = (stderr: string): CommandResult => ({
  exitCode: 1,
  stdout: Buffer.alloc(0),
  stderr: Buffer.from(stderr),
  failure: 'failed',
});

function source(replies: CommandResult[], buildIfMissing: boolean, packaged = false) {
  const calls: string[][] = [];
  const run: CommandRunner = (_file, args) => {
    calls.push([...args]);
    return Promise.resolve(replies.shift() ?? failed('unexpected call'));
  };
  return {
    image: createDevIdeImageSource({
      run,
      contextDir: 'images/ide',
      buildIfMissing,
      ...(packaged ? { packaged } : {}),
    }),
    calls,
  };
}

describe('dev IDE image source', () => {
  it('prepares the current agent artifacts before a forced rebuild and shares that build', async () => {
    const order: string[] = [];
    let finishPreparation!: () => void;
    const preparation = new Promise<void>((resolve) => {
      finishPreparation = resolve;
    });
    const image = createDevIdeImageSource({
      contextDir: 'images/ide',
      buildIfMissing: true,
      rebuild: true,
      prepareBuild: () => {
        order.push('prepare');
        return preparation;
      },
      run: (_file, args) => {
        order.push(args[0] ?? 'unknown');
        return Promise.resolve(ok(args[0] === 'build' ? 'built' : ID));
      },
    });
    const first = image.resolve();
    const second = image.resolve();
    expect(order).toEqual(['prepare']);
    finishPreparation();
    await expect(first).resolves.toBe(`tpi-ide@${ID}`);
    await expect(second).resolves.toBe(`tpi-ide@${ID}`);
    expect(order.filter((step) => step === 'prepare' || step === 'build')).toEqual([
      'prepare',
      'build',
    ]);
  });

  it('does not build after cancellation while agent artifacts are being prepared', async () => {
    const calls: string[][] = [];
    let finishPreparation!: () => void;
    let preparationSignal: AbortSignal | undefined;
    const preparation = new Promise<void>((resolve) => {
      finishPreparation = resolve;
    });
    const image = createDevIdeImageSource({
      contextDir: 'images/ide',
      buildIfMissing: true,
      rebuild: true,
      prepareBuild: (signal) => {
        preparationSignal = signal;
        return preparation;
      },
      run: (_file, args) => {
        calls.push([...args]);
        return Promise.resolve(ok(ID));
      },
    });
    const resolving = image.resolve();
    image.cancel?.();
    expect(preparationSignal?.aborted).toBe(true);
    finishPreparation();
    await expect(resolving).rejects.toMatchObject({ code: 'unavailable' });
    expect(calls).toEqual([]);
  });

  it('rejects aborted preparation even with a valid old image and rebuilds on retry', async () => {
    const calls: string[][] = [];
    let preparations = 0;
    let rejectPreparation!: (error: Error) => void;
    const pending = new Promise<void>((_resolve, reject) => {
      rejectPreparation = reject;
    });
    const image = createDevIdeImageSource({
      contextDir: 'images/ide',
      buildIfMissing: true,
      rebuild: true,
      requiredLabel: { key: 'tpi.ide.telemetry-agent', value: '2' },
      prepareBuild: () => {
        preparations += 1;
        return preparations === 1 ? pending : Promise.resolve();
      },
      run: (_file, args) => {
        calls.push([...args]);
        return Promise.resolve(ok(args[0] === 'build' ? 'built' : `${ID}|2`));
      },
    });
    const resolving = image.resolve();
    image.cancel?.();
    rejectPreparation(new PortError('unknown', 'Preparing the telemetry agent failed.'));
    await expect(resolving).rejects.toMatchObject({ code: 'unavailable' });
    expect(calls).toEqual([]);
    await expect(image.resolve()).resolves.toBe(`tpi-ide@${ID}`);
    expect(preparations).toBe(2);
    expect(calls[0]?.[0]).toBe('build');
  });

  it('references the local image by its immutable id', async () => {
    const { image, calls } = source([ok(`${ID}\n`)], false);
    expect(await image.resolve()).toBe(`tpi-ide@${ID}`);
    expect(calls).toEqual([['image', 'inspect', '--format', '{{.Id}}', 'tpi-ide:dev']]);
  });

  it('refuses to build in a non-development path and says how to build it', async () => {
    const { image, calls } = source([failed('Error: No such image: tpi-ide:dev')], false);
    await expect(image.resolve()).rejects.toMatchObject({
      code: 'not-found',
      message: expect.stringContaining('npm run ide:build') as unknown,
    });
    expect(calls).toHaveLength(1);
  });

  it('names another image and its build command when asked to (the egress proxy)', async () => {
    const run: CommandRunner = () => Promise.resolve(failed('Error: No such image'));
    const image = createDevIdeImageSource({
      run,
      contextDir: 'images/egress-proxy',
      tag: 'tpi-egress-proxy:dev',
      label: 'egress proxy',
      buildCommand: 'npm run egress:build',
      buildIfMissing: false,
    });
    await expect(image.resolve()).rejects.toMatchObject({
      code: 'not-found',
      message: expect.stringMatching(
        /egress proxy image tpi-egress-proxy:dev.*npm run egress:build/,
      ) as unknown,
    });
  });

  it('builds a missing image in development, then resolves it', async () => {
    const { image, calls } = source([failed('No such image'), ok('built'), ok(ID)], true);
    expect(await image.resolve()).toBe(`tpi-ide@${ID}`);
    expect(calls[1]).toEqual([
      'build',
      '--platform=linux/amd64',
      '--quiet',
      '--tag',
      'tpi-ide:dev',
      'images/ide',
    ]);
  });

  it('rebuilds an old image when a required agent bundle label is absent', async () => {
    const calls: string[][] = [];
    let prepared = 0;
    const replies = [ok(`${ID}|`), ok('built'), ok(`${ID}|2`)];
    const image = createDevIdeImageSource({
      run: (_file, args) => {
        calls.push([...args]);
        if (args[0] === 'build') expect(prepared).toBe(1);
        return Promise.resolve(replies.shift() ?? failed('unexpected call'));
      },
      contextDir: 'images/ide',
      buildIfMissing: true,
      requiredLabel: { key: 'tpi.ide.telemetry-agent', value: '2' },
      prepareBuild: () => {
        prepared += 1;
        return Promise.resolve();
      },
    });

    await expect(image.resolve()).resolves.toBe(`tpi-ide@${ID}`);
    expect(prepared).toBe(1);
    expect(calls[0]).toEqual([
      'image',
      'inspect',
      '--format',
      '{{.Id}}|{{index .Config.Labels "tpi.ide.telemetry-agent"}}',
      'tpi-ide:dev',
    ]);
  });

  it('rebuilds once per process when asked to, so a stale local image is never used', async () => {
    const calls: string[][] = [];
    const replies = [ok('built'), ok(ID), ok(ID)];
    const run: CommandRunner = (_file, args) => {
      calls.push([...args]);
      return Promise.resolve(replies.shift() ?? failed('unexpected call'));
    };
    const image = createDevIdeImageSource({
      run,
      contextDir: 'images/ide',
      buildIfMissing: true,
      rebuild: true,
    });
    expect(await image.resolve()).toBe(`tpi-ide@${ID}`);
    expect(await image.resolve()).toBe(`tpi-ide@${ID}`);
    expect(calls.map((c) => c[0])).toEqual(['build', 'image', 'image']);
  });

  it('says the app is not installed correctly, not how to build, when it is packaged', async () => {
    const { image } = source([failed('Error: No such image: tpi-ide:dev')], false, true);
    const error = await image.resolve().catch((caught: unknown) => caught);
    expect(error).toMatchObject({ code: 'not-found' });
    expect((error as Error).message).toBe(
      'El entorno de la evaluación no está bien instalado. Reinstalá la app o contactá a soporte.',
    );
    expect((error as Error).message).not.toContain('npm run');
  });

  describe('a rebuild that fails', () => {
    function rebuilding(replies: CommandResult[]) {
      const warnings: string[] = [];
      const calls: string[][] = [];
      const run: CommandRunner = (_file, args) => {
        calls.push([...args]);
        return Promise.resolve(replies.shift() ?? failed('unexpected call'));
      };
      const image = createDevIdeImageSource({
        run,
        contextDir: 'images/ide',
        buildIfMissing: true,
        rebuild: true,
        onWarning: (message) => warnings.push(message),
      });
      return { image, calls, warnings };
    }

    it('does not block the start when a good local image exists: it warns and uses it', async () => {
      const t = rebuilding([failed('step 4 failed: network unreachable'), ok(ID), ok(ID), ok(ID)]);
      expect(await t.image.resolve()).toBe(`tpi-ide@${ID}`);
      expect(t.warnings).toHaveLength(1);
      expect(t.warnings[0]).toMatch(/rebuilding the IDE image failed/i);
      expect(t.warnings[0]).toContain('step 4 failed');
      // Not retried by the next resolve of the same run (the build is slow and would fail again).
      expect(await t.image.resolve()).toBe(`tpi-ide@${ID}`);
      expect(t.calls.map((c) => c[0])).toEqual(['build', 'image', 'image', 'image']);
    });

    it('still fails when there is no local image to fall back to', async () => {
      const t = rebuilding([failed('step 4 failed'), failed('No such image')]);
      await expect(t.image.resolve()).rejects.toThrow(/Building the IDE image failed: step 4/);
      expect(t.warnings).toEqual([]);
    });
  });

  describe('concurrent resolves and cancellation', () => {
    /** A runner whose `docker build` stays pending until the test settles it or aborts it. */
    function slowBuild() {
      const calls: string[][] = [];
      let finishBuild: (() => void) | undefined;
      let aborted = false;
      const run: CommandRunner = (_file, args, options) => {
        calls.push([...args]);
        if (args[0] === 'build') {
          return new Promise<CommandResult>((resolve) => {
            finishBuild = () => {
              resolve(ok('built'));
            };
            options?.signal?.addEventListener('abort', () => {
              aborted = true;
              resolve({
                exitCode: null,
                stdout: Buffer.alloc(0),
                stderr: Buffer.alloc(0),
                failure: 'aborted',
              });
            });
          });
        }
        return Promise.resolve(ok(ID));
      };
      const image = createDevIdeImageSource({
        run,
        contextDir: 'images/ide',
        buildIfMissing: true,
        rebuild: true,
      });
      return { image, calls, finish: () => finishBuild?.(), wasAborted: () => aborted };
    }

    it('shares one docker build between concurrent resolves', async () => {
      const t = slowBuild();
      const first = t.image.resolve();
      const second = t.image.resolve();
      await new Promise((done) => setImmediate(done));
      t.finish();
      expect(await Promise.all([first, second])).toEqual([`tpi-ide@${ID}`, `tpi-ide@${ID}`]);
      expect(t.calls.filter((c) => c[0] === 'build')).toHaveLength(1);
    });

    it('cancels an in-flight build instead of waiting for it, and builds again afterwards', async () => {
      const t = slowBuild();
      const pending = t.image.resolve();
      await new Promise((done) => setImmediate(done));
      t.image.cancel?.();
      await expect(pending).rejects.toMatchObject({ code: 'unavailable' });
      expect(t.wasAborted()).toBe(true);
      // Nothing is left memoized: the next run builds again.
      const again = t.image.resolve();
      await new Promise((done) => setImmediate(done));
      t.finish();
      expect(await again).toBe(`tpi-ide@${ID}`);
      expect(t.calls.filter((c) => c[0] === 'build')).toHaveLength(2);
    });

    it('cancelling with nothing in flight does nothing', () => {
      const t = slowBuild();
      expect(() => {
        t.image.cancel?.();
      }).not.toThrow();
    });
  });

  it('never rebuilds on the production path, whatever else is set', async () => {
    const { image, calls } = source([ok(ID)], false);
    expect(await image.resolve()).toBe(`tpi-ide@${ID}`);
    expect(calls.map((c) => c[0])).toEqual(['image']);
  });

  it('reports a failed build and an image that is still missing afterwards', async () => {
    const broken = source([failed('No such image'), failed('step 3 failed')], true);
    await expect(broken.image.resolve()).rejects.toThrow(/Building the IDE image failed: step 3/);
    const ghost = source([failed('No such image'), ok(), failed('No such image')], true);
    await expect(ghost.image.resolve()).rejects.toMatchObject({ code: 'not-found' });
  });

  it('distinguishes an unreachable daemon, a missing CLI and an odd id', async () => {
    const down = source([failed('Cannot connect to the Docker daemon')], true);
    await expect(down.image.resolve()).rejects.toMatchObject({ code: 'unavailable' });
    const missing = source(
      [{ exitCode: null, stdout: Buffer.alloc(0), stderr: Buffer.alloc(0), failure: 'not-found' }],
      true,
    );
    await expect(missing.image.resolve()).rejects.toMatchObject({ code: 'unavailable' });
    const odd = source([ok('latest'), ok('built'), ok('latest')], true);
    await expect(odd.image.resolve()).rejects.toMatchObject({ code: 'not-found' });
  });
});
