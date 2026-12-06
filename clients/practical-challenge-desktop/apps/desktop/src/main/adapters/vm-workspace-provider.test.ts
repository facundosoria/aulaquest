import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  createFakeGuestVm,
  createFakeGuestVmChannel,
  IdeStartupError,
  PortError,
  type GuestVmFrame,
} from '@tpi/core';
import { FakeGuest } from '../../../../../tools/fake-guest/src/fake-guest';
import {
  createVmWorkspaceProvider,
  DEFAULT_VM_IMAGE,
  keyTag,
  sessionAttemptKey,
  vmWorkspaceResourceNames,
} from './vm-workspace-provider';

// Windows cannot reliably create the sparse VM disk.
const test = it.skipIf(process.platform === 'win32');

describe('vm-workspace-provider: helpers and formatting', () => {
  it('formats keyTag to truncate long attempt keys', () => {
    expect(keyTag('a-short')).toBe('…');
    expect(keyTag('a-very-long-attempt-key-12345')).toBe('…2345');
  });

  it('generates session attempt key and resource names', () => {
    expect(sessionAttemptKey('sess-1')).toBe('s-sess-1');
    const names = vmWorkspaceResourceNames('sess-1', 'a-custom');
    expect(names.vmId).toBe('vm-sess-1');
    expect(names.workspace).toBe('vm-ws-a-custom');
  });
});

describe('vm-workspace-provider: prepare', () => {
  test('prepares workspace without NIC and with attempt volume (DSK-036..DSK-039)', async () => {
    const fakeVm = createFakeGuestVm();
    const steps: string[] = [];
    const tempDir = await mkdtemp(join(tmpdir(), 'tpi-vm-workspace-'));
    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      diskPathResolver: (key) => join(tempDir, `${key}.raw`),
    });

    try {
      const prepared = await provider.prepare({
        sessionId: 'sess-001',
        attemptKey: 'a-attempt-1',
        onProgress: (step) => steps.push(step),
      });

      expect(prepared.sessionId).toBe('sess-001');
      expect(prepared.attemptKey).toBe('a-attempt-1');
      expect(prepared.volume).toBe('vm-ws-a-attempt-1');
      expect(prepared.ideImage).toBe(DEFAULT_VM_IMAGE);
      expect(fakeVm.starts[0]).toMatchObject({
        sessionId: 'sess-001',
        attemptKey: 'a-attempt-1',
        timeoutMs: 30_000,
      });
      expect(fakeVm.starts[0]?.diskPath).toBe(join(tempDir, 'a-attempt-1.raw'));
      // Security invariant: guest has NO NIC, so ideEgress must not be defined
      expect(prepared.ideEgress).toBeUndefined();
      expect(steps).toEqual(['image', 'workspace']);
    } finally {
      await rm(tempDir, { recursive: true, force: true });
    }
  });

  it('resolves image from custom image source during prepare', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      imageSource: {
        resolve: () => Promise.resolve('tpi-guest@sha256:abc123456789'),
      },
    });

    const prepared = await provider.prepare({
      sessionId: 'sess-002',
    });

    expect(prepared.ideImage).toBe('tpi-guest@sha256:abc123456789');
    expect(prepared.attemptKey).toBe('s-sess-002');
    expect(prepared.volume).toBe('vm-ws-s-sess-002');
  });

  it('rejects invalid session ids fail-closed', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await expect(
      provider.prepare({
        sessionId: 'invalid/session..id',
      }),
    ).rejects.toThrow(PortError);

    await expect(
      provider.prepare({
        sessionId: '',
      }),
    ).rejects.toThrow(PortError);
  });

  it('rejects invalid attempt keys without embedding full key in error message', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    let capturedErr: unknown;
    try {
      await provider.prepare({
        sessionId: 'sess-valid',
        attemptKey: 'invalid-attempt-key-without-prefix-and-very-long',
      });
    } catch (e: unknown) {
      capturedErr = e;
    }

    expect(capturedErr).toBeInstanceOf(PortError);
    if (capturedErr instanceof PortError) {
      expect(capturedErr.code).toBe('denied');
      expect(capturedErr.message).not.toContain('invalid-attempt-key-without-prefix');
      expect(capturedErr.message).toContain('…');
    }
  });

  it('releases previous session holding the same attempt workspace', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await provider.start({ sessionId: 'sess-prev', attemptKey: 'a-shared' });
    expect(await provider.health('sess-prev')).toBe('healthy');

    // Starting new session on same attemptKey evicts previous session
    await provider.start({ sessionId: 'sess-new', attemptKey: 'a-shared' });
    expect(await provider.health('sess-new')).toBe('healthy');
    expect(await provider.health('sess-prev')).toBe('stopped');
  });

  it('reports conflict when previous session holding the attempt cannot be stopped', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await provider.start({ sessionId: 'sess-prev', attemptKey: 'a-shared-conflict' });

    // Make stop fail
    fakeVm.stop = () => Promise.reject(new Error('disk locked'));

    await expect(
      provider.prepare({ sessionId: 'sess-next', attemptKey: 'a-shared-conflict' }),
    ).rejects.toThrow(PortError);
  });
});

describe('vm-workspace-provider: launch and start', () => {
  it('refuses launch when prepare did not run for the session', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await expect(provider.launch('sess-not-prepared')).rejects.toThrow(PortError);
  });

  it('launches VM, sends sys hello on channel, and returns VmIdeHandle', async () => {
    const fakeVm = createFakeGuestVm();
    const steps: string[] = [];
    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      generateSecret: () => 'test-secret-12345678',
    });

    await provider.prepare({
      sessionId: 'sess-launch',
      attemptKey: 'a-attempt-x',
    });

    const handle = await provider.launch('sess-launch', (step) => steps.push(step));

    expect(handle.runtime).toBe('vm');
    expect(handle.sessionId).toBe('sess-launch');
    expect(handle.vmId).toBe('vm-sess-launch');
    expect(handle.secret).toBe('test-secret-12345678');
    expect(handle.containerId).toBe('');
    expect(handle.url).toBe('');
    expect(handle.port).toBe(0);
    expect(steps).toEqual(['container', 'waiting']);

    // Check frame was sent to channel
    const vmId = handle.vmId ?? '';
    const channel = fakeVm.getChannel(vmId);
    expect(channel.sentFrames.length).toBeGreaterThanOrEqual(1);
    const helloFrame = channel.sentFrames[0] as GuestVmFrame;
    expect(helloFrame.v).toBe(1);
    expect(helloFrame.s).toBe('sys');
    expect(helloFrame.t).toBe('hello');
    expect(helloFrame.secret).toBe('test-secret-12345678');
    expect(helloFrame.payload).toMatchObject({ secret: 'test-secret-12345678' });
    expect((helloFrame.payload as { hostTimeMs?: unknown }).hostTimeMs).toEqual(expect.any(Number));
  });

  it('fails launch when VM exits or becomes unhealthy while starting', async () => {
    const fakeVm = createFakeGuestVm('starting');
    const origStart = fakeVm.start.bind(fakeVm);
    fakeVm.start = async (r) => {
      const res = await origStart(r);
      fakeVm.setHealth('starting');
      return res;
    };
    const clock = 1000;
    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      now: () => clock,
      sleep: () => {
        // Guest stops unexpectedly
        fakeVm.setHealth('stopped');
        return Promise.resolve();
      },
    });

    await provider.prepare({ sessionId: 'sess-crash' });
    await expect(provider.launch('sess-crash')).rejects.toThrow(IdeStartupError);
    expect(fakeVm.stops).toContain('vm-sess-crash');
  });

  it('times out when guest VM does not become healthy in time', async () => {
    const fakeVm = createFakeGuestVm('starting');
    const origStart = fakeVm.start.bind(fakeVm);
    fakeVm.start = async (r) => {
      const res = await origStart(r);
      fakeVm.setHealth('starting');
      return res;
    };
    let clock = 1000;
    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      readyTimeoutMs: 5000,
      now: () => clock,
      sleep: (ms) => {
        clock += ms + 5000;
        return Promise.resolve();
      },
    });

    await provider.prepare({ sessionId: 'sess-timeout' });
    await expect(provider.launch('sess-timeout')).rejects.toThrow(PortError);
  });
});

describe('vm-workspace-provider: health and supervision', () => {
  it('reports stopped for unknown session', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    expect(await provider.health('unknown')).toBe('stopped');
    const report = await provider.healthReport('unknown');
    expect(report).toEqual({ health: 'stopped' });
  });

  it('reports healthy, starting, unhealthy and stopped according to guestVm', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await provider.start({ sessionId: 'sess-h' });
    expect(await provider.health('sess-h')).toBe('healthy');

    fakeVm.setHealth('starting');
    expect(await provider.health('sess-h')).toBe('starting');

    fakeVm.setHealth('unhealthy');
    const unhealthyReport = await provider.healthReport('sess-h');
    expect(unhealthyReport.health).toBe('unhealthy');
    expect(unhealthyReport.failing).toBe('editor');

    fakeVm.setHealth('stopped');
    expect(await provider.health('sess-h')).toBe('stopped');
  });
});

describe('vm-workspace-provider: stop, resume and shutdown', () => {
  it('stops guest VM and marks health as stopped', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await provider.start({ sessionId: 'sess-stop' });
    expect(await provider.health('sess-stop')).toBe('healthy');

    await provider.stop('sess-stop');
    expect(fakeVm.stops).toContain('vm-sess-stop');
    expect(await provider.health('sess-stop')).toBe('stopped');
  });

  it('resumes guest VM keeping workspace and session secret', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      generateSecret: () => 'preserved-secret-999',
    });

    const initialHandle = await provider.start({
      sessionId: 'sess-resume',
      attemptKey: 'a-attempt-res',
    });
    await provider.stop('sess-resume');

    const resumedHandle = await provider.resume('sess-resume');
    expect(resumedHandle.sessionId).toBe('sess-resume');
    expect(resumedHandle.secret).toBe(initialHandle.secret);
    expect(await provider.health('sess-resume')).toBe('healthy');

    // Verified start request passed same attempt key
    expect(fakeVm.starts[fakeVm.starts.length - 1]?.attemptKey).toBe('a-attempt-res');
  });

  it('refuses stop or resume on unknown sessions', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await expect(provider.stop('sess-unknown')).rejects.toThrow(PortError);
    await expect(provider.resume('sess-unknown')).rejects.toThrow(PortError);
  });

  it('shuts down session, stops VM, cancels image source, and preserves workspace volume', async () => {
    const fakeVm = createFakeGuestVm();
    let imageCancelled = false;
    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      imageSource: {
        resolve: () => Promise.resolve('guest-image'),
        cancel: () => {
          imageCancelled = true;
        },
      },
    });

    await provider.start({ sessionId: 'sess-shut', attemptKey: 'a-keep-volume' });
    const report = await provider.shutdown('sess-shut');

    expect(report.sessionId).toBe('sess-shut');
    // Workspace volume is preserved (DSK-006, DSK-012, DSK-015)
    expect(report.preservedVolumes).toContain('vm-ws-a-keep-volume');
    expect(fakeVm.stops).toContain('vm-sess-shut');
    expect(imageCancelled).toBe(true);
    expect(await provider.health('sess-shut')).toBe('stopped');
  });
});

describe('vm-workspace-provider: integration with FakeGuest', () => {
  it('connects to FakeGuest, exchanges sys hello-ack, and runs lifecycle', async () => {
    const fakeGuest = new FakeGuest({ secret: 'initial-fake-guest-secret' });

    // Create a GuestVmPort that routes channel frames into FakeGuest
    const fakeVm = createFakeGuestVm('healthy');
    const realChannel = fakeVm.channel('vm-sess-fake');

    const originalSend = realChannel.send.bind(realChannel);
    realChannel.send = (frame: GuestVmFrame | string) => {
      void originalSend(frame);
      const line = typeof frame === 'string' ? frame : JSON.stringify(frame);
      const replies = fakeGuest.processLine(line);
      if (replies) {
        for (const reply of replies) {
          const parsed = JSON.parse(reply) as GuestVmFrame;
          fakeVm.getChannel('vm-sess-fake').receiveFrame(parsed);
        }
      }
    };

    const provider = createVmWorkspaceProvider({
      guestVm: fakeVm,
      generateSecret: () => 'guest-negotiated-secret-abcdef1234',
    });

    const receivedFrames: GuestVmFrame[] = [];
    realChannel.onMessage((f) => receivedFrames.push(f));

    const handle = await provider.start({
      sessionId: 'sess-fake',
      attemptKey: 'a-fake-guest',
    });

    expect(handle.runtime).toBe('vm');
    expect(handle.secret).toBe('guest-negotiated-secret-abcdef1234');

    // Verify hello-ack was received back from FakeGuest
    expect(receivedFrames.length).toBeGreaterThanOrEqual(1);
    const ack = receivedFrames.find((f) => f.t === 'hello-ack');
    expect(ack).toBeDefined();
    expect(ack?.['ok']).toBe(true);
    expect(ack?.['guestEngine']).toBe('linux-fake-guest');
  });

  it('provides runs and setSubmitPushTrigger stubs for runner session compatibility', () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });
    expect(provider.runs?.()).toEqual([]);
    expect(() => provider.setSubmitPushTrigger?.('sess', 'req-1', 'SUBMIT')).not.toThrow();
  });

  it('delegates cleanup to cleaner during prepare and shutdown when provided', async () => {
    const fakeVm = createFakeGuestVm();
    const cleanups: string[] = [];
    const cleaner = {
      cleanup: (sessionId: string) => {
        cleanups.push(sessionId);
        return Promise.resolve({
          sessionId,
          removed: { containers: [], networks: [], volumes: [] },
          preservedVolumes: [],
          failures: [],
        });
      },
      scanLeftovers: () => Promise.resolve([]),
    };

    const provider = createVmWorkspaceProvider({ guestVm: fakeVm, cleaner });
    await provider.start({ sessionId: 'sess-cleaner' });
    expect(cleanups).toContain('sess-cleaner');

    await provider.shutdown('sess-cleaner');
    expect(cleanups.filter((s) => s === 'sess-cleaner')).toHaveLength(2);
  });

  it('handles resume failure when guestVm start fails', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await provider.start({ sessionId: 'sess-resume-fail' });
    await provider.stop('sess-resume-fail');

    fakeVm.start = () => Promise.reject(new Error('hypervisor error'));
    await expect(provider.resume('sess-resume-fail')).rejects.toThrow('hypervisor error');
  });

  it('handles health report when guestVm health rejects with an error', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await provider.start({ sessionId: 'sess-health-err' });
    fakeVm.health = () => Promise.reject(new Error('vm disappeared'));
    expect(await provider.health('sess-health-err')).toBe('stopped');
  });

  it('fails launch if VM channel send throws during handshake', async () => {
    const fakeVm = createFakeGuestVm();
    const chan = fakeVm.getChannel('vm-sess-chan-err');
    chan.send = () => {
      throw new Error('channel pipe broken');
    };

    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });
    await provider.prepare({ sessionId: 'sess-chan-err' });
    await expect(provider.launch('sess-chan-err')).rejects.toThrow(IdeStartupError);
  });

  it('sends hello on resume when channel is open', async () => {
    const fakeVm = createFakeGuestVm();
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });

    await provider.start({ sessionId: 'sess-res-chan' });
    await provider.stop('sess-res-chan');

    const freshChannel = createFakeGuestVmChannel();
    fakeVm.channel = () => freshChannel;

    const handle = await provider.resume('sess-res-chan');
    expect(handle.sessionId).toBe('sess-res-chan');
    expect(await provider.health('sess-res-chan')).toBe('healthy');
    expect(freshChannel.sentFrames.length).toBeGreaterThanOrEqual(1);
  });

  it('works with default timing and sleep parameters', async () => {
    const fakeVm = createFakeGuestVm();
    // No now, no sleep, no generateSecret passed
    const provider = createVmWorkspaceProvider({ guestVm: fakeVm });
    const handle = await provider.start({ sessionId: 'sess-defaults' });
    expect(handle.runtime).toBe('vm');
    expect(handle.secret).toBeDefined();
  });
});
