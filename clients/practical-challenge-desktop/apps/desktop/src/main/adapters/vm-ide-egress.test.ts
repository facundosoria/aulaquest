import { describe, expect, it } from 'vitest';
import { PortError } from '@tpi/core';
import { createVmIdeEgress, VM_IDE_EGRESS_ROLE } from './vm-ide-egress';

describe('createVmIdeEgress', () => {
  it('exposes the VM IDE egress role constant', () => {
    expect(VM_IDE_EGRESS_ROLE).toBe('vm-ide-egress');
  });

  it('prepares networking for a valid session without proxy endpoint', async () => {
    const gateway = createVmIdeEgress();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    const networking = await gateway.prepare(sessionId, {
      mode: 'ALLOWLIST',
      destinations: [{ host: 'api.github.com', ports: [443] }],
    });

    expect(networking.network).toBe(`vm-net-${sessionId}`);
    expect(networking.proxyNetwork).toBe(`vm-proxy-net-${sessionId}`);
    expect(networking.gitNetwork).toBe(`vm-git-net-${sessionId}`);
    expect(networking.proxy).toBeUndefined();
  });

  it('works with policy mode NONE', async () => {
    const gateway = createVmIdeEgress();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    const networking = await gateway.prepare(sessionId, { mode: 'NONE' });

    expect(networking.network).toBe(`vm-net-${sessionId}`);
    expect(networking.proxyNetwork).toBe(`vm-proxy-net-${sessionId}`);
    expect(networking.gitNetwork).toBe(`vm-git-net-${sessionId}`);
  });

  it('rejects invalid session IDs during prepare', async () => {
    const gateway = createVmIdeEgress();

    await expect(gateway.prepare('bad/session', { mode: 'NONE' })).rejects.toThrow(PortError);

    try {
      await gateway.prepare('bad session', { mode: 'NONE' });
    } catch (err) {
      expect(err).toBeInstanceOf(PortError);
      expect((err as PortError).code).toBe('denied');
    }
  });

  it('shuts down cleanly for a valid session', async () => {
    const gateway = createVmIdeEgress();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    await expect(gateway.shutdown(sessionId)).resolves.toBeUndefined();
  });

  it('rejects invalid session IDs during shutdown', async () => {
    const gateway = createVmIdeEgress();

    await expect(gateway.shutdown('bad/id')).rejects.toThrow(PortError);
  });
});
