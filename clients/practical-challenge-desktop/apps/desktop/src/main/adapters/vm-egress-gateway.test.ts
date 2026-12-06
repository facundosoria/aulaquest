import { describe, expect, it } from 'vitest';
import { PortError } from '@tpi/core';
import { createVmEgressGateway, VM_EGRESS_GATEWAY_ROLE } from './vm-egress-gateway';

describe('createVmEgressGateway', () => {
  it('exposes the VM egress role constant', () => {
    expect(VM_EGRESS_GATEWAY_ROLE).toBe('vm-egress-gateway');
  });

  it('prepares networking for a valid session without proxies', async () => {
    const gateway = createVmEgressGateway();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    const networking = await gateway.prepare(sessionId, {
      mode: 'ALLOWLIST',
      destinations: [{ host: 'repo.maven.apache.org', ports: [443] }],
    });

    expect(networking.network).toBe(`vm-net-${sessionId}`);
    expect(networking.extraNetworks).toBeUndefined();
    expect(networking.proxy).toBeUndefined();
    expect(networking.configVolume).toBeUndefined();
  });

  it('works with policy mode NONE', async () => {
    const gateway = createVmEgressGateway();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    const networking = await gateway.prepare(sessionId, {
      mode: 'NONE',
    });

    expect(networking.network).toBe(`vm-net-${sessionId}`);
  });

  it('rejects invalid session IDs during prepare', async () => {
    const gateway = createVmEgressGateway();

    await expect(gateway.prepare('bad/session', { mode: 'NONE' })).rejects.toThrow(PortError);

    try {
      await gateway.prepare('bad session', { mode: 'NONE' });
    } catch (err) {
      expect(err).toBeInstanceOf(PortError);
      expect((err as PortError).code).toBe('denied');
    }
  });

  it('shuts down cleanly for a valid session', async () => {
    const gateway = createVmEgressGateway();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    await expect(gateway.shutdown(sessionId)).resolves.toBeUndefined();
  });

  it('rejects invalid session IDs during shutdown', async () => {
    const gateway = createVmEgressGateway();

    await expect(gateway.shutdown('bad/id')).rejects.toThrow(PortError);
  });
});
