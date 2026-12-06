import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('check-packaged-build script', () => {
  const originalArgv = process.argv;

  beforeEach(() => {
    vi.resetModules();
    process.argv = originalArgv.slice(0, 2);
  });

  afterEach(() => {
    process.argv = originalArgv;
    vi.restoreAllMocks();
    vi.unstubAllEnvs();
  });

  it('exits with code 0 immediately when runtime is vm', async () => {
    vi.stubEnv('TPI_RUNTIME', 'vm');
    process.argv.push('--packaged');
    const exitSpy = vi.spyOn(process, 'exit').mockImplementation((code) => {
      throw new Error(`process.exit(${String(code)})`);
    });

    await expect(import('../../scripts/check-packaged-build')).rejects.toThrow('process.exit(0)');
    expect(exitSpy).toHaveBeenCalledWith(0);
  });

  it('exits with code 0 immediately when runtime is not container', async () => {
    vi.stubEnv('TPI_RUNTIME', '');
    process.argv.push('--packaged');
    const exitSpy = vi.spyOn(process, 'exit').mockImplementation((code) => {
      throw new Error(`process.exit(${String(code)})`);
    });

    await expect(import('../../scripts/check-packaged-build')).rejects.toThrow('process.exit(0)');
    expect(exitSpy).toHaveBeenCalledWith(0);
  });
});
