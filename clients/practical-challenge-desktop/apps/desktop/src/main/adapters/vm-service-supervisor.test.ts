import { describe, expect, it, vi } from 'vitest';
import type { PortMapping, StackService } from '@tpi/contracts';
import {
  PortError,
  createCancellationToken,
  createFakeGuestVm,
  type GuestVmFrame,
} from '@tpi/core';
import { createVmServiceSupervisor } from './vm-service-supervisor';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const POSTGRES = `postgres@${DIGEST}`;

const service = (overrides: Partial<StackService> = {}): StackService => ({
  alias: 'db',
  image: POSTGRES,
  env: { POSTGRES_DB: 'app' },
  ports: [5432],
  limits: { cpus: 1, memoryMb: 512 },
  ...overrides,
});

const portMapping: PortMapping = {
  name: 'db',
  containerPort: 5432,
  hostPort: 15432,
  protocol: 'tcp',
};

describe('createVmServiceSupervisor (RUN-018, RUN-019)', () => {
  it('sends services-ensure frame to guest channel when services are valid', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 'sess-1' });
    const supervisor = createVmServiceSupervisor({ guestVm });

    const svc = service();
    await supervisor.ensureStarted('sess-1', [svc], []);

    const fakeChannel = guestVm.getChannel('vm-sess-1');
    expect(fakeChannel.sentFrames).toHaveLength(1);
    const sent = fakeChannel.sentFrames[0] as GuestVmFrame;
    expect(sent.v).toBe(1);
    expect(sent.s).toBe('sys');
    expect(sent.t).toBe('services-ensure');
    expect(sent['sessionId']).toBe('sess-1');
    expect(sent['services']).toEqual([
      {
        alias: 'db',
        image: POSTGRES,
        env: { POSTGRES_DB: 'app' },
        ports: [5432],
        limits: { cpus: 1, memoryMb: 512 },
        health: undefined,
      },
    ]);
  });

  it('never publishes host ports and triggers port warning (RUN-019)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 'sess-2' });
    const onPortNotice = vi.fn();
    const supervisor = createVmServiceSupervisor({ guestVm, onPortNotice });

    await supervisor.ensureStarted('sess-2', [service()], [portMapping]);

    expect(onPortNotice).toHaveBeenCalledTimes(1);
    expect(onPortNotice).toHaveBeenCalledWith(
      expect.stringContaining('Port preview is not available in the VM runtime (RUN-019)'),
    );
  });

  it('refuses unpinned or invalid image digest (RUN-016, RUN-018)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const supervisor = createVmServiceSupervisor({ guestVm });

    const invalidSvc = service({ image: 'postgres:latest' });
    await expect(supervisor.ensureStarted('sess-3', [invalidSvc], [])).rejects.toThrow(PortError);
  });

  it('refuses duplicate aliases or empty alias', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const supervisor = createVmServiceSupervisor({ guestVm });

    const emptyAlias = service({ alias: '' });
    await expect(supervisor.ensureStarted('sess-4', [emptyAlias], [])).rejects.toThrow(PortError);

    const dup1 = service({ alias: 'db' });
    const dup2 = service({ alias: 'db' });
    await expect(supervisor.ensureStarted('sess-4', [dup1, dup2], [])).rejects.toThrow(PortError);
  });

  it('refuses when guest VM is unhealthy or stopped', async () => {
    const guestVm = createFakeGuestVm('unhealthy');
    const supervisor = createVmServiceSupervisor({ guestVm });

    await expect(supervisor.ensureStarted('sess-5', [service()], [])).rejects.toThrow(PortError);
  });

  it('refuses to start when cancellation token is already aborted', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const supervisor = createVmServiceSupervisor({ guestVm });
    const token = createCancellationToken();
    token.abort();

    await expect(supervisor.ensureStarted('sess-6', [service()], [], token)).rejects.toThrow(
      PortError,
    );
  });
});
