import { afterEach, describe, expect, it, vi } from 'vitest';
afterEach(() => vi.restoreAllMocks());

vi.mock('electron', () => ({
  app: {
    isPackaged: false,
    getAppPath: () => process.cwd(),
    getPath: () => '/tmp',
  },
}));
vi.mock('./adapters/vm-guest-image', () => ({
  resolveVmGuestImage: vi.fn().mockResolvedValue({
    digest: `sha256:${'b'.repeat(64)}`,
  }),
}));
import { selectRuntimeAdapters } from './runtime-registry';
import {
  createVmRuntimePlaceholders,
  guestImageReference,
  assertDarwinVmPlatform,
} from './composition/vm';
import { createFakeGuestVm } from '@tpi/core';
import type { IdeRuntimeOptions } from './runtime';

const stubImageSource = {
  resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`),
};

const stubOptions: IdeRuntimeOptions = {
  image: stubImageSource,
  apiGatewayUrl: 'https://gateway.example.org',
};

describe('runtime-registry: adapter selection', () => {
  it('fails closed when a VM composition is absent', () => {
    expect(() => selectRuntimeAdapters('vm', stubOptions)).toThrow('VM composition is unavailable');
  });

  it('rejects VM launch on non-macOS platforms', () => {
    expect(() => {
      assertDarwinVmPlatform('linux');
    }).toThrow('supported only on macOS');
    expect(() => {
      assertDarwinVmPlatform('win32');
    }).toThrow('supported only on macOS');
    expect(() => {
      assertDarwinVmPlatform('darwin');
    }).not.toThrow();
  });

  it('fails before wiring a guest VM on non-macOS hosts', () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('linux');
    expect(() => createVmRuntimePlaceholders(stubOptions)).toThrow('supported only on macOS');
  });

  it('turns the verified guest digest into the pinned image reference used by setup', () => {
    expect(guestImageReference(`sha256:${'a'.repeat(64)}`)).toBe(
      `tpi-guest@sha256:${'a'.repeat(64)}`,
    );
  });

  it('selects Docker runtime by default and in docker runtime mode (frozen mode)', () => {
    const runtime = selectRuntimeAdapters('docker', stubOptions);
    expect(runtime.engine).toBeDefined();
    expect(runtime.cleaner).toBeDefined();
    expect(runtime.ideEgressPolicy).toBeDefined();
  });

  it('selects VM adapter placeholders when runtime is vm', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    const runtime = selectRuntimeAdapters(
      'vm',
      {
        ...stubOptions,
        guestVm: createFakeGuestVm('healthy'),
      } as typeof stubOptions,
      createVmRuntimePlaceholders,
    );
    expect(runtime).toBeDefined();

    // Engine is null in VM mode (no docker.sock access)
    expect(await runtime.engine.ping()).toBe(false);
    expect(await runtime.engine.listContainers({ labels: { 'tpi.session': 'test' } })).toEqual([]);

    // Provider produces VM handles
    const handle = await runtime.provider.start({ sessionId: 'test-session-1' });
    expect(handle.runtime).toBe('vm');
    expect(handle.sessionId).toBe('test-session-1');
    expect(handle.vmId).toBe('vm-test-session-1');

    // Health report works over guest VM
    const health = await runtime.provider.healthReport('test-session-1');
    expect(health.health).toBe('healthy');

    // Lifecycle
    await runtime.provider.stop('test-session-1');
    expect((await runtime.provider.healthReport('test-session-1')).health).toBe('stopped');

    // Telemetry and push attempt stubs
    expect(await runtime.flushTelemetry('test-session-1')).toBe(false);
    expect(await runtime.pushAttempt('test-session-1', 'main')).toBe('unconfirmed');

    // Cleaner and egress are null no-ops
    const cleanupReport = await runtime.cleaner.cleanup('test-session-1');
    expect(cleanupReport.sessionId).toBe('test-session-1');
    expect(cleanupReport.failures).toEqual([]);
    expect(await runtime.egress.prepare('s', { mode: 'ALLOWLIST', destinations: [] })).toEqual({
      network: 'vm-net-s',
    });
  });

  it('createVmRuntimePlaceholders provides guestVm port', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    const vmRuntime = createVmRuntimePlaceholders({
      ...stubOptions,
      guestVm: createFakeGuestVm('healthy'),
    } as typeof stubOptions);
    expect(vmRuntime.guestVm).toBeDefined();
    const guestHandle = await vmRuntime.guestVm.start({ sessionId: 'sess-xyz' });
    expect(guestHandle.vmId).toBe('vm-sess-xyz');
    expect(await vmRuntime.guestVm.health(guestHandle.vmId)).toBe('healthy');
  });

  it('never reports a flush or a push it did not perform (fails closed)', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    const runtime = createVmRuntimePlaceholders({ guestVm: createFakeGuestVm('healthy') } as never);
    expect(await runtime.flushTelemetry('session')).toBe(false);
    expect(await runtime.pushAttempt('session', 'main', 'AUTO_PERIODIC')).toBe('unconfirmed');
  });
});
