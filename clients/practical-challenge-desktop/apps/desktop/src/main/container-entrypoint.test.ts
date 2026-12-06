import { spawn, spawnSync } from 'node:child_process';
import { createServer, type Server } from 'node:net';
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  APP_CONTAINER_UID,
  DISPLAY_REMEDIATION,
  DISPLAY_REMEDIATION_NETWORK,
  SANDBOX_REMEDIATION,
  hardeningArgs,
} from '@tpi/core';
import { afterEach, describe, expect, it } from 'vitest';

const read = (path: string): string =>
  readFileSync(fileURLToPath(new URL(`../../../../${path}`, import.meta.url)), 'utf8');

const entrypoint = read('docker/desktop/entrypoint.sh');
const asAppUser = read('docker/desktop/as-app-user.sh');
const dockerfile = read('docker/desktop/Dockerfile');

/** The shell lines that run, without comments. */
const code = (script: string): string =>
  script
    .split('\n')
    .filter((line) => !line.trimStart().startsWith('#'))
    .join('\n');

describe('docker/desktop/entrypoint.sh', () => {
  it('checks the WSLg display BEFORE starting Electron, which exits without a window otherwise', () => {
    const check = entrypoint.indexOf('/tmp/.X11-unix/X');
    const exec = entrypoint.indexOf('exec /opt/electron/electron');
    expect(check).toBeGreaterThan(-1);
    expect(check).toBeLessThan(exec);
  });

  it('prints the same remediation as the display requirement check', () => {
    expect(entrypoint).toContain(DISPLAY_REMEDIATION);
  });

  it('prints the same network display remediation as the display requirement check', () => {
    expect(entrypoint).toContain(DISPLAY_REMEDIATION_NETWORK);
  });

  it('keeps the Chromium sandbox: Electron never gets --no-sandbox', () => {
    expect(code(entrypoint)).not.toContain('--no-sandbox');
  });

  it('passes --disable-dev-shm-usage, which the 64 MB /dev/shm of the app command depends on', () => {
    // --shm-size=64m (APP_CONTAINER_HARDENING) is only safe because Chromium then keeps its shared
    // memory files in /tmp (256m) instead of /dev/shm; without this flag renderers can crash.
    expect(code(entrypoint)).toContain('--disable-dev-shm-usage');
  });

  it('becomes the app user before anything else when started as root', () => {
    const drop = code(entrypoint).indexOf('exec /usr/local/bin/tpi-as-app-user "$0"');
    expect(drop).toBeGreaterThan(-1);
    expect(drop).toBeLessThan(code(entrypoint).indexOf('/tmp/.X11-unix/X'));
  });

  it('refuses to start without a usable namespace sandbox and says how to fix the command', () => {
    const probe = entrypoint.indexOf('unshare --user');
    expect(probe).toBeGreaterThan(-1);
    expect(probe).toBeLessThan(entrypoint.indexOf('exec /opt/electron/electron'));
    expect(entrypoint).toContain(SANDBOX_REMEDIATION);
  });
});

describe('docker/desktop/entrypoint.sh refusing the browser mode', () => {
  const run = (env: Record<string, string>) =>
    spawnSync(
      'sh',
      [fileURLToPath(new URL('../../../../docker/desktop/entrypoint.sh', import.meta.url))],
      {
        env: { PATH: process.env['PATH'] ?? '/usr/bin:/bin', ...env },
        encoding: 'utf8',
      },
    );

  it('exits 8 with a clear message when TPI_UI=web, before anything else starts', () => {
    const result = run({ TPI_UI: 'web' });
    expect(result.status).toBe(8);
    expect(result.stderr).toContain('browser mode is no longer supported');
    expect(result.stderr).toContain('docs/container-mode.md');
  });

  it('keeps no browser-mode wiring: no web port check, no headless platform, no web host', () => {
    const text = code(entrypoint);
    expect(text).not.toContain('TPI_WEB_');
    expect(text).not.toContain('headless');
    expect(text).not.toContain('exit 7');
  });

  it('does not refuse other TPI_UI values', () => {
    expect(run({ TPI_UI: 'desktop' }).status).not.toBe(8);
  });
});

describe('docker/desktop/entrypoint.sh display pre-check', () => {
  const script = fileURLToPath(
    new URL('../../../../docker/desktop/entrypoint.sh', import.meta.url),
  );
  /** Async, because the fake X server of a test lives in this same process. */
  const run = (display: string) =>
    new Promise<{ status: number | null; stderr: string }>((resolve) => {
      const child = spawn('sh', [script], {
        env: { PATH: process.env['PATH'] ?? '/usr/bin:/bin', DISPLAY: display },
      });
      let stderr = '';
      child.stderr.on('data', (chunk: Buffer) => {
        stderr += chunk.toString();
      });
      child.on('close', (status) => {
        resolve({ status, stderr });
      });
    });
  const servers: Server[] = [];
  afterEach(() => {
    for (const server of servers.splice(0)) server.close();
  });
  /** A TCP listener on a free port: the display number is the port minus 6000 (any digits count). */
  const listen = (): Promise<number> =>
    new Promise((resolve) => {
      const server = createServer((socket) => socket.end());
      servers.push(server);
      server.listen(0, '127.0.0.1', () => {
        const address = server.address();
        resolve(typeof address === 'object' && address !== null ? address.port : 0);
      });
    });
  const freePort = async (): Promise<number> => {
    const port = await listen();
    servers.pop()?.close();
    return port;
  };

  it('exits 3 with the WSLg text for a local display without a socket', async () => {
    const result = await run(':97');
    expect(result.status).toBe(3);
    expect(result.stderr).toContain('TPI Assessment cannot start: no display.');
    expect(result.stderr).toContain(DISPLAY_REMEDIATION);
  });

  it('exits 3 with the XQuartz text for a network display nobody listens on', async () => {
    const port = await freePort();
    const result = await run(`127.0.0.1:${String(port - 6000)}`);
    expect(result.status).toBe(3);
    expect(result.stderr).toContain('TPI Assessment cannot start: no display.');
    expect(result.stderr).toContain(DISPLAY_REMEDIATION_NETWORK);
    expect(result.stderr).not.toContain('WSLg');
  });

  it('rejects a TCP listener that does not speak X11', async () => {
    const port = await listen();
    const result = await run(`127.0.0.1:${String(port - 6000)}`);
    expect(result.status).toBe(3);
    expect(result.stderr).toContain(DISPLAY_REMEDIATION_NETWORK);
  });
});

describe.skipIf(process.platform !== 'linux' || !process.env['TPI_TEST_XVFB'])(
  'real X11 authorization',
  () => {
    it.each([true, false])(
      'accepts authorized X11=%s as the app user before the sandbox',
      async (allowed) => {
        const scratch = mkdtempSync(join(tmpdir(), 'tpi-x11-'));
        const auth = join(scratch, 'authority');
        const displayNumber = 200 + Math.floor(Math.random() * 300);
        const display = `127.0.0.1:${String(displayNumber)}`;
        const cookie = '0123456789abcdef0123456789abcdef';
        const added = spawnSync('xauth', ['-f', auth, 'add', display, '.', cookie]);
        expect(added.status).toBe(0);
        const server = spawn(
          process.env['TPI_TEST_XVFB'] ?? 'Xvfb',
          [
            `:${String(displayNumber)}`,
            '-screen',
            '0',
            '640x480x24',
            '-listen',
            'tcp',
            '-auth',
            auth,
            '-noreset',
          ],
          { stdio: ['ignore', 'ignore', 'pipe'] },
        );
        let serverErrors = '';
        server.stderr.on('data', (chunk: Buffer) => {
          serverErrors += chunk.toString();
        });
        try {
          let ready = false;
          for (let i = 0; i < 50; i++) {
            if (
              spawnSync('xdpyinfo', ['-display', display], {
                env: { ...process.env, XAUTHORITY: auth },
                timeout: 1_000,
              }).status === 0
            ) {
              ready = true;
              break;
            }
            await new Promise((resolve) => setTimeout(resolve, 100));
          }
          expect(ready, serverErrors).toBe(true);
          expect(existsSync(auth)).toBe(true);
          const result = spawnSync(
            'sh',
            [fileURLToPath(new URL('../../../../docker/desktop/entrypoint.sh', import.meta.url))],
            {
              env: {
                PATH: process.env['PATH'],
                DISPLAY: display,
                XAUTHORITY: allowed ? auth : '/dev/null',
              },
              encoding: 'utf8',
              timeout: 10_000,
            },
          );
          if (allowed) {
            expect(result.stderr).not.toContain('no display');
            expect([4, 127]).toContain(result.status);
          } else {
            expect(result.status).toBe(3);
            expect(result.stderr).toContain(DISPLAY_REMEDIATION_NETWORK);
          }
        } finally {
          if (server.exitCode === null) {
            server.kill();
            await new Promise((resolve) => server.once('close', resolve));
          }
          rmSync(scratch, { recursive: true, force: true });
        }
      },
      15_000,
    );
  },
);

describe('docker/desktop/as-app-user.sh', () => {
  it('switches to the app uid with the Docker socket group and no capabilities left', () => {
    const lines = code(asAppUser);
    expect(lines).toContain('setpriv');
    expect(lines).toContain(`--reuid=${String(APP_CONTAINER_UID)}`);
    expect(lines).toContain(`--regid=${String(APP_CONTAINER_UID)}`);
    expect(lines).toContain('stat -c %g /var/run/docker.sock');
    expect(lines).toContain('--inh-caps=-all');
  });
});

describe('docs/container-mode.md', () => {
  it('documents every hardening flag in its run command (the docs never drift from the code)', () => {
    const docs = read('docs/container-mode.md');
    for (const arg of hardeningArgs()) expect(docs).toContain(arg);
    expect(docs).not.toMatch(/^\s*--no-sandbox/m);
  });
});

describe('docker/desktop/Dockerfile', () => {
  it('creates the app user with the uid the hardening expects and owns /data for fresh volumes', () => {
    expect(dockerfile).toContain(`--uid ${String(APP_CONTAINER_UID)}`);
    expect(dockerfile).toMatch(/chown \d+:\d+ \/data/);
  });

  it('ships no setuid sandbox helper (the namespace sandbox is the only one used)', () => {
    expect(dockerfile).toContain('rm -f /opt/electron/chrome-sandbox');
  });
});
