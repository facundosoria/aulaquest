import { describe, it, expect, vi } from 'vitest';
import { MacosGuestVmLauncher } from '../src/macos-launcher.js';
import { createMacosVmEngine } from '../src/engine.js';
import { MacosPreflightError } from '../src/preflight.js';
import type { SystemInspector, ProcessRunner, MacosVmProcessHandle } from '../src/types.js';

class FakeSystemInspector implements SystemInspector {
  constructor(private readonly passing: boolean = true) {}

  platform(): string {
    return this.passing ? 'darwin' : 'linux';
  }

  arch(): string {
    return 'arm64';
  }

  release(): string {
    return '23.0.0';
  }

  totalmem(): number {
    return 16 * 1024 * 1024 * 1024;
  }

  freemem(): number {
    return 8 * 1024 * 1024 * 1024;
  }

  cpus(): number {
    return 8;
  }

  checkHvSupport(): Promise<boolean> {
    return Promise.resolve(this.passing);
  }
}

class FakeProcessRunner implements ProcessRunner {
  public spawnedCommand: string | null = null;
  public spawnedArgs: string[] = [];
  public killedWith: (NodeJS.Signals | number | undefined)[] = [];
  private triggerExit:
    ((res: { code: number | null; signal: NodeJS.Signals | null }) => void) | null = null;

  spawn(command: string, args: string[]): MacosVmProcessHandle {
    this.spawnedCommand = command;
    this.spawnedArgs = args;

    const exited = new Promise<{ code: number | null; signal: NodeJS.Signals | null }>(
      (resolve) => {
        this.triggerExit = resolve;
      },
    );

    return {
      pid: 12345,
      kill: (signal) => {
        this.killedWith.push(signal);
        if (this.triggerExit) {
          this.triggerExit({ code: 0, signal: typeof signal === 'string' ? signal : null });
        }
        return true;
      },
      exited,
    };
  }

  simulateCrash(code: number = 1): void {
    if (this.triggerExit) {
      this.triggerExit({ code, signal: null });
    }
  }
}

describe('MacosGuestVmLauncher (GuestVmPort implementation)', () => {
  const startRequest = {
    sessionId: 'test-session-001',
    diskPath: '/tmp/test-attempt-workspace.img',
  };

  it('successfully starts a microVM using Apple Virtualization.framework engine', async () => {
    const processRunner = new FakeProcessRunner();
    const launcher = new MacosGuestVmLauncher({
      engine: createMacosVmEngine(),
      processRunner,
      systemInspector: new FakeSystemInspector(true),
    });

    const handle = await launcher.start(startRequest);

    expect(handle.vmId).toBe('vm-test-session-001');
    expect(handle.sessionId).toBe('test-session-001');
    expect(handle.engineVersion).toContain('apple-virtualization-framework');

    expect(processRunner.spawnedCommand).toBe('/usr/local/bin/tpi-vz-runner');
    expect(processRunner.spawnedArgs).toContain('--no-network');
    expect(processRunner.spawnedArgs).toContain('--no-shared-dirs');

    const health = await launcher.health(handle.vmId);
    expect(health).toBe('healthy');

    const channel = launcher.channel(handle.vmId);
    expect(channel).toBeDefined();
    expect(channel.isClosed).toBe(false);
  });

  it('fails closed when preflight check fails (does not spawn process)', async () => {
    const processRunner = new FakeProcessRunner();
    const launcher = new MacosGuestVmLauncher({
      processRunner,
      systemInspector: new FakeSystemInspector(false), // fails preflight
    });

    await expect(launcher.start(startRequest)).rejects.toThrow(MacosPreflightError);
    expect(processRunner.spawnedCommand).toBeNull();
  });

  it('fails closed when given an empty sessionId', async () => {
    const launcher = new MacosGuestVmLauncher({
      systemInspector: new FakeSystemInspector(true),
    });

    await expect(launcher.start({ sessionId: '   ' })).rejects.toThrow(
      /sessionId must not be empty/,
    );
  });

  it('returns stopped for non-existent or stopped vmId in health and ignores stop for non-existent vm', async () => {
    const launcher = new MacosGuestVmLauncher({
      systemInspector: new FakeSystemInspector(true),
    });

    expect(await launcher.health('does-not-exist')).toBe('stopped');
    await expect(launcher.stop('does-not-exist')).resolves.toBeUndefined();
  });

  it('stops a running microVM, sends shutdown frame and kills process', async () => {
    const processRunner = new FakeProcessRunner();
    const launcher = new MacosGuestVmLauncher({
      processRunner,
      systemInspector: new FakeSystemInspector(true),
    });

    const handle = await launcher.start(startRequest);
    const channel = launcher.channel(handle.vmId);

    const sent: unknown[] = [];
    vi.spyOn(channel, 'send').mockImplementation((frame) => {
      sent.push(frame);
    });

    await launcher.stop(handle.vmId);

    expect(sent).toEqual([
      expect.objectContaining({
        v: 1,
        s: 'sys',
        t: 'shutdown',
      }),
    ]);
    expect(processRunner.killedWith).toContain('SIGTERM');

    const health = await launcher.health(handle.vmId);
    expect(health).toBe('stopped');

    expect(() => {
      launcher.channel(handle.vmId);
    }).toThrow(/not found or is stopped/);
  });

  it('updates health to unhealthy if runner process exits with non-zero code', async () => {
    const processRunner = new FakeProcessRunner();
    const launcher = new MacosGuestVmLauncher({
      processRunner,
      systemInspector: new FakeSystemInspector(true),
    });

    const handle = await launcher.start(startRequest);
    expect(await launcher.health(handle.vmId)).toBe('healthy');

    processRunner.simulateCrash(137);

    // Give process exited handler tick to run
    await new Promise((r) => {
      setTimeout(r, 10);
    });

    expect(await launcher.health(handle.vmId)).toBe('unhealthy');
  });
});
