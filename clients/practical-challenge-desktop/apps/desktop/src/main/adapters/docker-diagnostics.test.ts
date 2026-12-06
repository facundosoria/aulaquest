import { describe, expect, it } from 'vitest';
import { fingerprint } from '../diagnostics';
import { collectEngineDiagnostics } from './docker-diagnostics';
import type { CommandRunner } from './exec';

function runner(
  responses: Record<string, { out?: string; code?: number | null; failure?: 'not-found' }>,
): { run: CommandRunner; calls: string[][] } {
  const calls: string[][] = [];
  return {
    calls,
    run: (file, args) => {
      calls.push([file, ...args]);
      const key = args.slice(0, 2).join(' ');
      const response = responses[key] ?? { out: '', code: 1 };
      return Promise.resolve({
        exitCode: response.code ?? 0,
        stdout: Buffer.from(response.out ?? ''),
        stderr: Buffer.alloc(0),
        ...(response.failure === undefined ? {} : { failure: response.failure }),
      });
    },
  };
}

describe('collectEngineDiagnostics', () => {
  it('reports versions, context, engine facts and the labelled resources', async () => {
    const { run, calls } = runner({
      'version --format': { out: 'client=29.8.0 server=29.8.0 api=1.52\n' },
      'context show': { out: 'desktop-linux\n' },
      'info --format': { out: 'OSType=linux MemTotal=8000000000 NCPU=6 Driver=overlayfs\n' },
      'ps -a': { out: 'tpi-ide-s1 localhost:5000/tpi-ide Up 3 minutes\n' },
      'network ls': { out: 'tpi-net-s1\n' },
      'volume ls': { out: 'tpi-ws-s1\n' },
    });
    const lines = await collectEngineDiagnostics({
      run,
      imageRefs: ['localhost:5000/tpi-ide@sha256:abc'],
    });
    const text = lines.join('\n');
    expect(text).toContain('docker version: client=29.8.0 server=29.8.0 api=1.52');
    expect(text).toContain('docker context: desktop-linux');
    expect(text).toContain('OSType=linux MemTotal=8000000000 NCPU=6 Driver=overlayfs');
    expect(text).toContain('tpi-ide-s1 localhost:5000/tpi-ide Up 3 minutes');
    expect(text).toContain('network: tpi-net-s1');
    // A workspace volume is named after the attempt key: only a fingerprint is shown (review F6).
    expect(text).toContain(`volume: tpi-ws#${fingerprint('s1')}`);
    expect(text).not.toContain('tpi-ws-s1');
    // Only read-only commands, never a shell string and never `docker info` without a format.
    for (const call of calls) {
      expect(call[0]).toBe('docker');
      expect(call.join(' ')).not.toMatch(/\b(rm|run|exec|pull|push|stop|kill|prune)\b/);
    }
    expect(calls.some((call) => call[1] === 'info' && call.includes('--format'))).toBe(true);
  });

  it('masks both volumes of a workspace pair with the same fingerprint, and leaves other names alone', async () => {
    const { run } = runner({
      'version --format': { out: 'client=1 server=1 api=1\n' },
      'volume ls': {
        out: 'tpi-ws-secret-attempt-key\ntpi-ws-secret-attempt-key.data\ntpi-tmp-x\n',
      },
    });
    const text = (await collectEngineDiagnostics({ run, imageRefs: [] })).join('\n');
    expect(text).not.toContain('secret-attempt-key');
    expect(text).toContain(`volume: tpi-ws#${fingerprint('secret-attempt-key')}\n`);
    expect(text).toContain(`volume: tpi-ws#${fingerprint('secret-attempt-key')}.data`);
    expect(text).toContain('volume: tpi-tmp-x');
  });

  it('says when the docker CLI cannot be found or the daemon is down', async () => {
    const { run } = runner({
      'version --format': { code: null, failure: 'not-found' },
    });
    const lines = await collectEngineDiagnostics({ run, imageRefs: [] });
    expect(lines.join('\n')).toContain('docker: not found on PATH');
    expect(lines).toHaveLength(1);

    const down = runner({ 'version --format': { code: 1 } });
    expect((await collectEngineDiagnostics({ run: down.run, imageRefs: [] })).join('\n')).toContain(
      'docker version: unavailable (exit 1)',
    );
  });

  it('adds the engine flavour and the tier when asked (DSK-028)', async () => {
    const server = JSON.stringify({
      Platform: { Name: 'Docker Desktop 4.92.0 (240144)' },
      Components: [{ Name: 'Engine', Version: '29.8.0' }],
      Version: '29.8.0',
    });
    const info = JSON.stringify({
      OSType: 'linux',
      MemTotal: 16732622848,
      NCPU: 12,
      ServerVersion: '29.8.0',
      OperatingSystem: 'Docker Desktop (containerized)',
      Name: 'docker-desktop',
      SecurityOptions: [],
      KernelVersion: '6.18.40.1-microsoft-standard-WSL2',
    });
    const calls: string[][] = [];
    const run: CommandRunner = (_file, args) => {
      calls.push([...args]);
      const [a, b] = args;
      const out =
        a === 'version' && args.includes('{{json .Server}}')
          ? server
          : a === 'version'
            ? 'client=29.8.0 server=29.8.0 api=1.56'
            : a === 'info' && args[2]?.startsWith('{"OSType"')
              ? info
              : a === 'info'
                ? 'OSType=linux MemTotal=16732622848 NCPU=12 Driver=overlayfs'
                : a === 'context' && b === 'show'
                  ? 'desktop-linux'
                  : a === 'context' && b === 'inspect'
                    ? '"npipe:////./pipe/dockerDesktopLinuxEngine"'
                    : '';
      return Promise.resolve({ exitCode: 0, stdout: Buffer.from(out), stderr: Buffer.alloc(0) });
    };
    const text = (await collectEngineDiagnostics({ run, imageRefs: [], hostOs: 'windows' })).join(
      '\n',
    );
    expect(text).toContain('engine flavour: Docker Desktop (supported), tier 1');
    expect(text).toContain('engine endpoint: npipe:////./pipe/dockerDesktopLinuxEngine');
    expect(text).toContain('engine rootless: no');
  });

  it('marks each platform image as present or missing', async () => {
    const calls: string[] = [];
    const run: CommandRunner = (_file, args) => {
      calls.push(args.join(' '));
      const present = args.includes('present@sha256:1');
      return Promise.resolve({
        exitCode: args[0] === 'image' ? (present ? 0 : 1) : 0,
        stdout: Buffer.from('x'),
        stderr: Buffer.alloc(0),
      });
    };
    const lines = await collectEngineDiagnostics({
      run,
      imageRefs: ['present@sha256:1', 'absent@sha256:2'],
    });
    expect(lines).toContain('image present@sha256:1: present');
    expect(lines).toContain('image absent@sha256:2: missing');
  });
});
