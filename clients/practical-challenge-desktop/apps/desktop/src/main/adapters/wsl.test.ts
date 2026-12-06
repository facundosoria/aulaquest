import { describe, expect, it } from 'vitest';
import type { CommandResult, CommandRunner } from './exec';
import { checkWsl2, parseWslList } from './wsl';

const utf16 = (text: string): Buffer =>
  Buffer.concat([Buffer.from([0xff, 0xfe]), Buffer.from(text, 'utf16le')]);

const result = (overrides: Partial<CommandResult> = {}): CommandResult => ({
  exitCode: 0,
  stdout: Buffer.alloc(0),
  stderr: Buffer.alloc(0),
  ...overrides,
});

const LIST =
  '  NAME              STATE           VERSION\r\n* Ubuntu            Running         2\r\n  docker-desktop    Stopped         2\r\n';

/** Scripted runner: first call lists distros, second is the VM start probe. */
function scripted(
  list: CommandResult,
  probe?: CommandResult,
): { run: CommandRunner; calls: string[][] } {
  const calls: string[][] = [];
  const run: CommandRunner = (_file, args) => {
    calls.push([...args]);
    return Promise.resolve(calls.length === 1 ? list : (probe ?? result()));
  };
  return { run, calls };
}

describe('parseWslList', () => {
  it('parses the table and ignores the header', () => {
    expect(parseWslList(LIST)).toEqual([
      { name: 'Ubuntu', version: 2 },
      { name: 'docker-desktop', version: 2 },
    ]);
  });

  it('handles localized, multi-word states', () => {
    const es = '  NOMBRE   ESTADO   VERSIÓN\r\n* Debian   En ejecución   1\r\n';
    expect(parseWslList(es)).toEqual([{ name: 'Debian', version: 1 }]);
  });

  it('returns nothing for help text', () => {
    expect(parseWslList('Windows Subsystem for Linux has no installed distributions.')).toEqual([]);
  });
});

describe('checkWsl2', () => {
  it('is ok when a WSL2 distro boots', async () => {
    const { run, calls } = scripted(result({ stdout: utf16(LIST) }));
    expect(await checkWsl2(run)).toEqual({ status: 'ok' });
    expect(calls[1]).toEqual(['-d', 'Ubuntu', '--exec', 'true']);
  });

  it('is missing when wsl.exe does not exist', async () => {
    const { run } = scripted(result({ exitCode: null, failure: 'not-found' }));
    expect((await checkWsl2(run)).status).toBe('missing');
  });

  it('is missing when there is no WSL2 distro', async () => {
    const onlyV1 = '  NAME  STATE  VERSION\r\n* Debian  Stopped  1\r\n';
    const { run, calls } = scripted(result({ stdout: utf16(onlyV1) }));
    expect((await checkWsl2(run)).status).toBe('missing');
    expect(calls).toHaveLength(1);
  });

  it('is broken, with the real message, when the VM fails to start', async () => {
    const message = 'WSL2 failed to start.\r\nError: 0x8007000e ERROR_NO_SYSTEM_RESOURCES\r\n';
    const { run } = scripted(
      result({ stdout: utf16(LIST) }),
      result({ exitCode: 4294967295, stdout: utf16(message), failure: 'failed' }),
    );
    const report = await checkWsl2(run);
    expect(report.status).toBe('broken');
    expect(report.detail).toContain('ERROR_NO_SYSTEM_RESOURCES');
  });

  it('is broken with a generic message when the VM start times out', async () => {
    const { run } = scripted(
      result({ stdout: utf16(LIST) }),
      result({ exitCode: null, failure: 'timeout' }),
    );
    const report = await checkWsl2(run);
    expect(report.status).toBe('broken');
    expect(report.detail).toContain('did not start');
  });

  it('is broken when listing times out', async () => {
    const { run } = scripted(result({ exitCode: null, failure: 'timeout' }));
    expect((await checkWsl2(run)).status).toBe('broken');
  });

  it('prefers a user distro over docker-desktop for the probe', async () => {
    const dockerFirst =
      '  NAME  STATE  VERSION\r\n  docker-desktop  Stopped  2\r\n  Ubuntu  Stopped  2\r\n';
    const { run, calls } = scripted(result({ stdout: utf16(dockerFirst) }));
    await checkWsl2(run);
    expect(calls[1]?.[1]).toBe('Ubuntu');
  });
});
