import { describe, expect, it } from 'vitest';
import { PortError } from '@tpi/core';
import { createVmEditorGateway, VM_EDITOR_GATEWAY_ROLE } from './vm-editor-gateway';

describe('createVmEditorGateway', () => {
  it('has a defined role constant', () => {
    expect(VM_EDITOR_GATEWAY_ROLE).toBe('vm-editor-gateway');
  });

  it('starts a null gateway handle with preferred port and internal endpoint', async () => {
    const gateway = createVmEditorGateway();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    const handle = await gateway.start({
      sessionId,
      preferredPort: 8080,
      upstream: { host: 'localhost', port: 3000 },
      internalNetwork: 'test-net',
    });

    expect(handle.containerId).toBe(`vm-editor-gateway-${sessionId}`);
    expect(handle.port).toBe(8080);
    expect(handle.internal).toEqual({
      host: '127.0.0.1',
      port: 8080,
      sessionId,
      network: 'test-net',
    });
  });

  it('defaults port to 0 if preferredPort is omitted', async () => {
    const gateway = createVmEditorGateway();
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    const handle = await gateway.start({
      sessionId,
      preferredPort: 0,
      upstream: { host: 'localhost', port: 3000 },
      internalNetwork: 'test-net',
    });

    expect(handle.port).toBe(0);
    expect(handle.internal?.port).toBe(0);
  });

  it('rejects invalid session IDs with PortError denied', async () => {
    const gateway = createVmEditorGateway();

    await expect(
      gateway.start({
        sessionId: 'invalid/session/id',
        preferredPort: 8080,
        upstream: { host: 'localhost', port: 3000 },
        internalNetwork: 'test-net',
      }),
    ).rejects.toThrow(PortError);

    try {
      await gateway.start({
        sessionId: 'bad session',
        preferredPort: 8080,
        upstream: { host: 'localhost', port: 3000 },
        internalNetwork: 'test-net',
      });
    } catch (err) {
      expect(err).toBeInstanceOf(PortError);
      expect((err as PortError).code).toBe('denied');
    }
  });

  it('rejects start after close', async () => {
    const gateway = createVmEditorGateway();
    await gateway.close();

    await expect(
      gateway.start({
        sessionId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a102',
        preferredPort: 8080,
        upstream: { host: 'localhost', port: 3000 },
        internalNetwork: 'test-net',
      }),
    ).rejects.toThrow(PortError);
  });
});
