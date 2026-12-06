import { spawnSync } from 'node:child_process';
import { build } from 'esbuild';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('node:child_process', () => ({ spawnSync: vi.fn() }));
vi.mock('esbuild', () => ({ build: vi.fn() }));

const originalArgv = process.argv;
beforeEach(() => {
  vi.resetModules();
  vi.mocked(spawnSync).mockReset().mockReturnValue({
    status: 0,
    signal: null,
    pid: 1,
    output: [],
    stdout: '',
    stderr: '',
  });
  vi.mocked(build).mockClear();
  vi.stubEnv('TPI_RUNTIME', '');
  vi.stubEnv('TPI_PACKAGED_TARGET', '');
  process.argv = originalArgv.slice(0, 2);
  vi.spyOn(process, 'exit').mockImplementation((code) => {
    throw new Error(`build exited ${String(code)}`);
  });
});
afterEach(() => {
  process.argv = originalArgv;
  vi.restoreAllMocks();
  vi.unstubAllEnvs();
});

const run = async (code = 0): Promise<void> => {
  await expect(import('../../scripts/build')).rejects.toThrow(`build exited ${code}`);
};

describe('release build pipeline', () => {
  it('checks production container inputs before Vite and its output after Vite', async () => {
    vi.stubEnv('TPI_RUNTIME', 'container');
    await run();
    expect(build).toHaveBeenCalledWith(
      expect.objectContaining({
        entryPoints: ['scripts/check-packaged-build.ts'],
      }),
    );
    expect(spawnSync).toHaveBeenCalledTimes(3);
    expect(vi.mocked(spawnSync).mock.calls[0]?.[1]).toEqual(['out/packaging-check.mjs']);
    expect(vi.mocked(spawnSync).mock.calls[1]?.[1]).toEqual([
      expect.stringContaining('electron-vite'),
      'build',
    ]);
    expect(vi.mocked(spawnSync).mock.calls[2]?.[1]).toEqual([
      'out/packaging-check.mjs',
      '--bundle',
    ]);
  });

  it.each(['argument', 'environment'])(
    'also checks packaged container builds selected by %s',
    async (mode) => {
      vi.stubEnv('TPI_RUNTIME', 'container');
      if (mode === 'argument') process.argv.push('--packaged');
      else vi.stubEnv('TPI_PACKAGED_TARGET', '1');
      await run();
      expect(vi.mocked(spawnSync).mock.calls[0]?.[1]).toEqual([
        'out/packaging-check.mjs',
        '--packaged',
      ]);
      expect(vi.mocked(spawnSync).mock.calls[2]?.[1]).toEqual([
        'out/packaging-check.mjs',
        '--packaged',
        '--bundle',
      ]);
    },
  );

  it.each(['argument', 'environment'])(
    'does not impose Docker release image checks on a VM packaged build selected by %s',
    async (mode) => {
      vi.stubEnv('TPI_RUNTIME', 'vm');
      if (mode === 'argument') process.argv.push('--packaged');
      else vi.stubEnv('TPI_PACKAGED_TARGET', '1');
      await run();
      expect(build).not.toHaveBeenCalled();
      expect(spawnSync).toHaveBeenCalledTimes(1);
      expect(vi.mocked(spawnSync).mock.calls[0]?.[1]).toEqual([
        expect.stringContaining('electron-vite'),
        'build',
      ]);
    },
  );

  it('does not impose release images on an ordinary development build', async () => {
    await run();
    expect(build).not.toHaveBeenCalled();
    expect(spawnSync).toHaveBeenCalledTimes(1);
  });

  it('does not build when the input check fails', async () => {
    vi.stubEnv('TPI_RUNTIME', 'container');
    vi.mocked(spawnSync).mockReturnValueOnce({
      status: 1,
      signal: null,
      pid: 1,
      output: [],
      stdout: '',
      stderr: '',
    });
    await run(1);
    expect(spawnSync).toHaveBeenCalledTimes(1);
  });

  it('does not report success when the bundle check fails', async () => {
    vi.stubEnv('TPI_RUNTIME', 'container');
    const success = { status: 0, signal: null, pid: 1, output: [], stdout: '', stderr: '' };
    vi.mocked(spawnSync)
      .mockReturnValueOnce(success)
      .mockReturnValueOnce(success)
      .mockReturnValueOnce({ ...success, status: 1 });
    await run(1);
  });
});
