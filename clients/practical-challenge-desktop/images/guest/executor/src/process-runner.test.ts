import { describe, expect, it } from 'vitest';
import { createMockProcessRunner, createSpawnProcessRunner } from './process-runner';

const node = process.execPath;
const cwd = process.cwd();

describe('createSpawnProcessRunner (real child process)', () => {
  const spawner = createSpawnProcessRunner();

  it('captures stdout and stderr and reports a clean EXIT', async () => {
    const execution = spawner(
      node,
      ['-e', "process.stdout.write('out'); process.stderr.write('err')"],
      { cwd, runId: 'r-1' },
    );
    const result = await execution.completion;
    expect(result.terminatedBy).toBe('EXIT');
    expect(result.exitCode).toBe(0);
    expect(result.stdoutChunks.join('')).toBe('out');
    expect(result.stderrChunks.join('')).toBe('err');
    expect(result.durationMs).toBeGreaterThanOrEqual(0);
  });

  it('propagates a non-zero exit code as EXIT, not as an error', async () => {
    const result = await spawner(node, ['-e', 'process.exit(3)'], { cwd, runId: 'r-2' }).completion;
    expect(result).toMatchObject({ exitCode: 3, terminatedBy: 'EXIT' });
  });

  it('streams chunks to handlers registered after spawn', async () => {
    const execution = spawner(node, ['-e', "setTimeout(() => process.stdout.write('late'), 50)"], {
      cwd,
      runId: 'r-3',
    });
    const seen: string[] = [];
    execution.onStdout((chunk) => seen.push(chunk));
    await execution.completion;
    expect(seen.join('')).toBe('late');
  });

  it('merges options.env over the parent environment', async () => {
    const result = await spawner(
      node,
      ['-e', 'process.stdout.write(process.env.TPI_PROBE ?? "")'],
      { cwd, env: { TPI_PROBE: 'visible' }, runId: 'r-4' },
    ).completion;
    expect(result.stdoutChunks.join('')).toBe('visible');
  });

  it('kills the process on timeout and reports TIMEOUT with exit code 124', async () => {
    const result = await spawner(node, ['-e', 'setInterval(() => {}, 1000)'], {
      cwd,
      timeoutMs: 150,
      runId: 'r-5',
    }).completion;
    expect(result).toMatchObject({ exitCode: 124, terminatedBy: 'TIMEOUT' });
  });

  it('ignores a non-positive timeout instead of killing immediately', async () => {
    const result = await spawner(node, ['-e', 'process.exit(0)'], {
      cwd,
      timeoutMs: 0,
      runId: 'r-6',
    }).completion;
    expect(result.terminatedBy).toBe('EXIT');
  });

  it('cancel() reports CANCELLED with exit code 130, and is idempotent', async () => {
    const execution = spawner(node, ['-e', 'setInterval(() => {}, 1000)'], { cwd, runId: 'r-7' });
    execution.cancel();
    execution.cancel();
    const result = await execution.completion;
    expect(result).toMatchObject({ exitCode: 130, terminatedBy: 'CANCELLED' });
  });

  it('maps a missing executable to DAEMON_ERROR (125) with a readable stderr line', async () => {
    const result = await spawner('definitely-not-a-real-binary-tpi', [], { cwd, runId: 'r-8' })
      .completion;
    expect(result).toMatchObject({ exitCode: 125, terminatedBy: 'DAEMON_ERROR' });
    expect(result.stderrChunks.join('')).toContain('Process spawn failed');
  });
});

describe('createMockProcessRunner', () => {
  it('replays the default Maven-like output with exit code 0', async () => {
    const execution = createMockProcessRunner()('mvn', ['test'], { cwd, runId: 'm-1' });
    const seen: string[] = [];
    execution.onStdout((chunk) => seen.push(chunk));
    const result = await execution.completion;
    expect(result).toMatchObject({ exitCode: 0, terminatedBy: 'EXIT', durationMs: 150 });
    expect(seen.join('')).toContain('BUILD SUCCESS');
    expect(result.stdoutChunks).toEqual(seen);
  });

  it('hands the behavior callback a TEST job built from the spawn arguments', async () => {
    let received: unknown;
    const spawner = createMockProcessRunner((request) => {
      received = request;
      return { stdoutChunks: ['x'], exitCode: 2, durationMs: 7, delayMs: 1 };
    });
    const result = await spawner('mvn', ['-q', 'test'], { cwd: '/ws', runId: 'm-2' }).completion;
    expect(received).toMatchObject({
      runId: 'm-2',
      kind: 'TEST',
      cwd: '/ws',
      command: 'mvn -q test',
    });
    expect(result).toMatchObject({ exitCode: 2, durationMs: 7, stdoutChunks: ['x'] });
  });

  it('delivers stderr chunks to stderr handlers only', async () => {
    const execution = createMockProcessRunner(() => ({
      stdoutChunks: [],
      stderrChunks: ['boom'],
      delayMs: 1,
    }))('mvn', [], { cwd, runId: 'm-3' });
    const out: string[] = [];
    const err: string[] = [];
    execution.onStdout((c) => out.push(c));
    execution.onStderr((c) => err.push(c));
    await execution.completion;
    expect(out).toEqual([]);
    expect(err).toEqual(['boom']);
  });

  it('cancel() before the delay elapses emits nothing and reports CANCELLED (130)', async () => {
    const execution = createMockProcessRunner(() => ({ delayMs: 20 }))('mvn', [], {
      cwd,
      runId: 'm-4',
    });
    const seen: string[] = [];
    execution.onStdout((c) => seen.push(c));
    execution.cancel();
    const result = await execution.completion;
    expect(result).toMatchObject({ exitCode: 130, terminatedBy: 'CANCELLED', stdoutChunks: [] });
    expect(seen).toEqual([]);
  });
});
