import { PortError, type EditorGatewayPort, type EditorGatewayRequest } from '@tpi/core';
import { describe, expect, it, vi } from 'vitest';
import { withLoopbackRelay, type RelayRole } from './relayed-editor-gateway';

const editorRequest: EditorGatewayRequest = {
  sessionId: 's-1',
  upstream: { host: 'tpi-ide-s-1', port: 8443 },
  internalNetwork: 'tpi-int-s-1',
  preferredPort: 8443,
};
const previewRequest: EditorGatewayRequest = {
  sessionId: 's-1',
  upstream: { host: 'tpi-preview-s-1', port: 8080 },
  internalNetwork: 'tpi-int-s-1',
  preferredPort: 8444,
};
const EDITOR_ROLE: RelayRole = 'editor-gateway';
const PREVIEW_ROLE: RelayRole = 'preview-gateway';
const API_ROLE: RelayRole = 'api-gateway';
const apiRequest: EditorGatewayRequest = {
  sessionId: 's-1',
  upstream: { host: 'tpi-api-s-1', port: 8080 },
  internalNetwork: 'tpi-int-s-1',
  preferredPort: 8445,
};

function inner(ports: number[]): EditorGatewayPort {
  return {
    start: vi.fn(() => Promise.resolve({ containerId: 'c', port: ports.shift() ?? 0 })),
  };
}

function relays() {
  const closed: number[] = [];
  const started: number[] = [];
  const relay = vi.fn((port: number) => {
    started.push(port);
    return Promise.resolve({
      address: '127.0.0.1',
      port,
      close: () => {
        closed.push(port);
        return Promise.resolve();
      },
    });
  });
  return { relay, started, closed };
}

describe('withLoopbackRelay', () => {
  it('relays the published editor port on this process loopback after the gateway starts', async () => {
    const { relay, started } = relays();
    const gateway = withLoopbackRelay(inner([8443]), { relay });
    await expect(gateway.start(editorRequest, EDITOR_ROLE)).resolves.toEqual({
      containerId: 'c',
      port: 8443,
    });
    expect(started).toEqual([8443]);
  });

  it('relays the published preview port on this process loopback after the gateway starts', async () => {
    const { relay, started } = relays();
    const gateway = withLoopbackRelay(inner([8444]), { relay });
    await expect(gateway.start(previewRequest, PREVIEW_ROLE)).resolves.toEqual({
      containerId: 'c',
      port: 8444,
    });
    expect(started).toEqual([8444]);
  });

  it('does nothing when no relay is needed (the app shares the host network)', async () => {
    const gateway = withLoopbackRelay(inner([8443]), { relay: () => Promise.resolve(undefined) });
    await expect(gateway.start(editorRequest, EDITOR_ROLE)).resolves.toMatchObject({ port: 8443 });
  });

  it('reuses the relay of the same port and replaces the one of an old port per role', async () => {
    const { relay, started, closed } = relays();
    const gateway = withLoopbackRelay(inner([8443, 8443, 50123]), { relay });
    await gateway.start(editorRequest, EDITOR_ROLE);
    await gateway.start(editorRequest, EDITOR_ROLE);
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(started).toEqual([8443, 50123]);
    expect(closed).toEqual([8443]);
    await gateway.close(EDITOR_ROLE);
    expect(closed).toEqual([8443, 50123]);
  });

  it('fails the start with a typed error when the relay cannot listen', async () => {
    const gateway = withLoopbackRelay(inner([8443]), {
      relay: () => Promise.reject(new Error('Loopback port 8443 is already in use (EADDRINUSE).')),
    });
    const failure = gateway.start(editorRequest, EDITOR_ROLE);
    await expect(failure).rejects.toBeInstanceOf(PortError);
    await expect(failure).rejects.toThrow(/editor-gateway could not be reached.*EADDRINUSE/);
  });

  it('fails the preview start with a typed error when the relay cannot listen', async () => {
    const gateway = withLoopbackRelay(inner([8444]), {
      relay: () => Promise.reject(new Error('Loopback port 8444 is already in use (EADDRINUSE).')),
    });
    const failure = gateway.start(previewRequest, PREVIEW_ROLE);
    await expect(failure).rejects.toBeInstanceOf(PortError);
    await expect(failure).rejects.toThrow(/preview-gateway could not be reached.*EADDRINUSE/);
  });

  it('passes a gateway failure through untouched and starts no relay', async () => {
    const { relay, started } = relays();
    const failing: EditorGatewayPort = {
      start: () => Promise.reject(new PortError('conflict', 'port is already allocated')),
    };
    await expect(
      withLoopbackRelay(failing, { relay }).start(editorRequest, EDITOR_ROLE),
    ).rejects.toThrow('port is already allocated');
    expect(started).toEqual([]);
  });

  it('starts editor and preview relays simultaneously with independent state', async () => {
    const { relay, started, closed } = relays();
    const gateway = withLoopbackRelay(inner([8443, 8444]), { relay });
    await gateway.start(editorRequest, EDITOR_ROLE);
    await gateway.start(previewRequest, PREVIEW_ROLE);
    expect(started).toEqual([8443, 8444]);
    expect(closed).toEqual([]);
    // Closing editor role only affects editor
    await gateway.close(EDITOR_ROLE);
    expect(closed).toEqual([8443]);
    // Preview relay still active
    await gateway.close(PREVIEW_ROLE);
    expect(closed).toEqual([8443, 8444]);
  });

  it('close() without role closes all roles (app quit)', async () => {
    const { relay, started, closed } = relays();
    const gateway = withLoopbackRelay(inner([8443, 8444]), { relay });
    await gateway.start(editorRequest, EDITOR_ROLE);
    await gateway.start(previewRequest, PREVIEW_ROLE);
    expect(started).toEqual([8443, 8444]);
    await gateway.close();
    expect(closed).toEqual([8443, 8444]);
  });

  it('replaces only the api relay and never closes editor or preview relays', async () => {
    const { relay, started, closed } = relays();
    const gateway = withLoopbackRelay(inner([8443, 8444, 8445, 8446]), { relay });
    await gateway.start(editorRequest, EDITOR_ROLE);
    await gateway.start(previewRequest, PREVIEW_ROLE);
    await gateway.start(apiRequest, API_ROLE);
    expect(started).toEqual([8443, 8444, 8445]);
    // Un segundo start del rol api reclama su relay anterior sin tocar los demás.
    await gateway.start(apiRequest, API_ROLE);
    expect(started).toEqual([8443, 8444, 8445, 8446]);
    expect(closed).toEqual([8445]);
    await gateway.close(API_ROLE);
    expect(closed).toEqual([8445, 8446]);
    // Cerrar la API deja vivas las rutas de editor y preview.
    await gateway.close(EDITOR_ROLE);
    await gateway.close(PREVIEW_ROLE);
    expect(closed).toEqual([8445, 8446, 8443, 8444]);
  });
});

describe('withLoopbackRelay joining the gateway network', () => {
  const internal = (sessionId: string, role: RelayRole) => ({
    host: `tpi-edgw-${role}-${sessionId}`,
    port: 8080,
    sessionId,
    network: `tpi-edg-${role}-${sessionId}`,
  });

  function gatewayOfRole(
    role: RelayRole,
    starts: [port: number, sessionId: string | undefined][],
  ): EditorGatewayPort {
    return {
      start: () => {
        const [port = 0, sessionId] = starts.shift() ?? [];
        return Promise.resolve({
          containerId: 'c',
          port,
          ...(sessionId === undefined ? {} : { internal: internal(sessionId, role) }),
        });
      },
    };
  }

  function harness(
    overrides: {
      join?: () => Promise<void>;
      leave?: () => Promise<void>;
      containerId?: string | undefined;
      needed?: boolean;
      relayError?: Error;
    } = {},
  ) {
    const events: string[] = [];
    const warnings: string[] = [];
    const targets: ({ host: string; port: number } | undefined)[] = [];
    const engine = {
      connectContainerToEditorNetwork: vi.fn((id: string, network: string, session: string) => {
        events.push(`join ${id} ${network} ${session}`);
        return overrides.join?.() ?? Promise.resolve();
      }),
      disconnectContainerFromEditorNetwork: vi.fn(
        (id: string, network: string, session: string) => {
          events.push(`leave ${id} ${network} ${session}`);
          return overrides.leave?.() ?? Promise.resolve();
        },
      ),
    };
    const relay = vi.fn((port: number, target?: { host: string; port: number }) => {
      if (overrides.relayError !== undefined) return Promise.reject(overrides.relayError);
      events.push(`relay ${String(port)}`);
      targets.push(target);
      return Promise.resolve({
        address: '127.0.0.1',
        port,
        close: () => {
          events.push(`close ${String(port)}`);
          return Promise.resolve();
        },
      });
    });
    const deps = {
      relay,
      join: {
        engine,
        containerId: () =>
          Promise.resolve('containerId' in overrides ? overrides.containerId : 'app1'),
        relayNeeded: () => Promise.resolve(overrides.needed ?? true),
        onWarning: (message: string) => warnings.push(message),
      },
    };
    return { deps, engine, events, warnings, targets };
  }

  it('joins the app container to the editor gateway network, then relays to the gateway by name', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(h.events).toEqual(['join app1 tpi-edg-editor-gateway-s-1 s-1', 'relay 8443']);
    expect(h.targets).toEqual([{ host: 'tpi-edgw-editor-gateway-s-1', port: 8080 }]);
    expect(h.warnings).toEqual([]);
  });

  it('joins the app container to the preview gateway network, then relays to the gateway by name', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(gatewayOfRole(PREVIEW_ROLE, [[8444, 's-1']]), h.deps);
    await gateway.start(previewRequest, PREVIEW_ROLE);
    expect(h.events).toEqual(['join app1 tpi-edg-preview-gateway-s-1 s-1', 'relay 8444']);
    expect(h.targets).toEqual([{ host: 'tpi-edgw-preview-gateway-s-1', port: 8080 }]);
    expect(h.warnings).toEqual([]);
  });

  it('closes the relay first and leaves the network after it per role', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    await gateway.start(editorRequest, EDITOR_ROLE);
    await gateway.close(EDITOR_ROLE);
    expect(h.events.slice(2)).toEqual(['close 8443', 'leave app1 tpi-edg-editor-gateway-s-1 s-1']);
    await gateway.close(EDITOR_ROLE);
    expect(h.engine.disconnectContainerFromEditorNetwork).toHaveBeenCalledTimes(1);
  });

  it('falls back to the default relay target, with one warning, when the join fails', async () => {
    const h = harness({
      join: () => Promise.reject(new PortError('unavailable', 'engine is down')),
    });
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    await expect(gateway.start(editorRequest, EDITOR_ROLE)).resolves.toMatchObject({ port: 8443 });
    expect(h.targets).toEqual([undefined]);
    expect(h.warnings).toHaveLength(1);
    expect(h.warnings[0]).toMatch(/engine is down/);
    await gateway.close(EDITOR_ROLE);
    expect(h.engine.disconnectContainerFromEditorNetwork).not.toHaveBeenCalled();
  });

  it('does not throw when leaving the network fails, and says so', async () => {
    const h = harness({
      leave: () => Promise.reject(new PortError('unavailable', 'engine is down')),
    });
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    await gateway.start(editorRequest, EDITOR_ROLE);
    await expect(gateway.close(EDITOR_ROLE)).resolves.toBeUndefined();
    expect(h.warnings).toHaveLength(1);
  });

  it('does not join when no relay is needed', async () => {
    const h = harness({ needed: false });
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(h.engine.connectContainerToEditorNetwork).not.toHaveBeenCalled();
    expect(h.targets).toEqual([undefined]);
  });

  it('does not join, and falls back with a warning, when the app container id is unknown', async () => {
    const h = harness({ containerId: undefined });
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(h.engine.connectContainerToEditorNetwork).not.toHaveBeenCalled();
    expect(h.targets).toEqual([undefined]);
    expect(h.warnings).toHaveLength(1);
  });

  it('does not join when the gateway reports no internal endpoint', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, undefined]]), h.deps);
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(h.engine.connectContainerToEditorNetwork).not.toHaveBeenCalled();
    expect(h.targets).toEqual([undefined]);
  });

  it('does not join when the engine cannot attach the app container', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), {
      ...h.deps,
      join: { ...h.deps.join, engine: {} },
    });
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(h.targets).toEqual([undefined]);
    expect(h.warnings).toHaveLength(1);
  });

  it('leaves the network again when the relay cannot listen', async () => {
    const h = harness({
      relayError: new Error('Loopback port 8443 is already in use (EADDRINUSE).'),
    });
    const gateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    await expect(gateway.start(editorRequest, EDITOR_ROLE)).rejects.toBeInstanceOf(PortError);
    expect(h.events).toEqual([
      'join app1 tpi-edg-editor-gateway-s-1 s-1',
      'leave app1 tpi-edg-editor-gateway-s-1 s-1',
    ]);
  });

  it('moves to the network of a new session even when the port is the same', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(
      gatewayOfRole(EDITOR_ROLE, [
        [8443, 's-1'],
        [8443, 's-1'],
        [8443, 's-2'],
      ]),
      h.deps,
    );
    await gateway.start(editorRequest, EDITOR_ROLE);
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(h.targets).toHaveLength(1);
    await gateway.start(editorRequest, EDITOR_ROLE);
    expect(h.events.slice(2)).toEqual([
      'close 8443',
      'leave app1 tpi-edg-editor-gateway-s-1 s-1',
      'join app1 tpi-edg-editor-gateway-s-2 s-2',
      'relay 8443',
    ]);
    expect(h.targets.at(-1)).toEqual({ host: 'tpi-edgw-editor-gateway-s-2', port: 8080 });
  });

  it('editor and preview relays join their respective networks independently', async () => {
    // In reality, editor and preview use separate inner gateways.
    // This test simulates that by using two wrappers sharing the same deps (engine, warnings).
    const h = harness();
    const editorGateway = withLoopbackRelay(gatewayOfRole(EDITOR_ROLE, [[8443, 's-1']]), h.deps);
    const previewGateway = withLoopbackRelay(gatewayOfRole(PREVIEW_ROLE, [[8444, 's-1']]), h.deps);
    // Start editor
    await editorGateway.start(editorRequest, EDITOR_ROLE);
    // Start preview
    await previewGateway.start(previewRequest, PREVIEW_ROLE);
    // Both joins should have happened
    expect(h.events.filter((e) => e.startsWith('join'))).toHaveLength(2);
    // Close preview only
    await previewGateway.close(PREVIEW_ROLE);
    expect(h.events.filter((e) => e.startsWith('leave'))).toHaveLength(1);
    // Close editor
    await editorGateway.close(EDITOR_ROLE);
    expect(h.events.filter((e) => e.startsWith('leave'))).toHaveLength(2);
  });
});

it('replaces a preview relay when only gateway identity changes and preserves editor relay', async () => {
  let id = 'first';
  const source = { start: vi.fn(() => Promise.resolve({ containerId: id, port: 8444 })) };
  const { relay, started, closed } = relays();
  const gateway = withLoopbackRelay(source, { relay });
  await gateway.start(editorRequest, EDITOR_ROLE);
  await gateway.start(previewRequest, PREVIEW_ROLE);
  id = 'replacement';
  await gateway.start(previewRequest, PREVIEW_ROLE);
  expect(started).toEqual([8444, 8444, 8444]);
  expect(closed).toEqual([8444]);
  await gateway.close(EDITOR_ROLE);
  expect(closed).toEqual([8444, 8444]);
});

it('reports relay cleanup failure without disposing a gateway still in use', async () => {
  const dispose = vi.fn(() => Promise.resolve());
  const gateway = withLoopbackRelay(
    { start: () => Promise.resolve({ containerId: 'preview', port: 8444, dispose }) },
    {
      role: PREVIEW_ROLE,
      relay: () =>
        Promise.resolve({
          address: '127.0.0.1',
          port: 8444,
          close: () => Promise.reject(new Error('close failed')),
        }),
    },
  );
  const handle = await gateway.start(previewRequest);
  await expect(handle.dispose?.()).rejects.toThrow('close failed');
  expect(dispose).not.toHaveBeenCalled();
});

describe('withLoopbackRelay with several preview gateway instances', () => {
  const instanceRequest = (instance?: string): EditorGatewayRequest => ({
    ...previewRequest,
    ...(instance === undefined ? {} : { instance }),
  });

  /** A gateway that publishes each instance on its own network, like the Docker gateway does. */
  function instancedGateway(ports: Record<string, number[]>): EditorGatewayPort {
    return {
      start: (request) => {
        const instance = request.instance ?? '';
        const port = ports[instance]?.shift() ?? 0;
        const suffix = instance === '' ? 'preview-gateway-s-1' : `pv-${instance}`;
        return Promise.resolve({
          containerId: `c-${suffix}`,
          port,
          internal: {
            host: `gw-${suffix}`,
            port: 8080,
            sessionId: 's-1',
            network: `net-${suffix}`,
          },
        });
      },
    };
  }

  function harness() {
    const events: string[] = [];
    const engine = {
      connectContainerToEditorNetwork: vi.fn((id: string, network: string) => {
        events.push(`join ${network}`);
        return Promise.resolve();
      }),
      disconnectContainerFromEditorNetwork: vi.fn((id: string, network: string) => {
        events.push(`leave ${network}`);
        return Promise.resolve();
      }),
    };
    const relay = vi.fn((port: number) => {
      events.push(`relay ${String(port)}`);
      return Promise.resolve({
        address: '127.0.0.1',
        port,
        close: () => {
          events.push(`close ${String(port)}`);
          return Promise.resolve();
        },
      });
    });
    return {
      events,
      deps: {
        relay,
        join: {
          engine,
          containerId: () => Promise.resolve('app1'),
          relayNeeded: () => Promise.resolve(true),
          onWarning: () => undefined,
        },
      },
    };
  }

  it('keeps one relay per preview instance: starting java-backend does not close api', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(
      instancedGateway({ api: [50001], 'java-backend': [50002] }),
      h.deps,
    );
    await gateway.start(instanceRequest('api'), PREVIEW_ROLE);
    await gateway.start(instanceRequest('java-backend'), PREVIEW_ROLE);
    expect(h.events).toEqual([
      'join net-pv-api',
      'relay 50001',
      'join net-pv-java-backend',
      'relay 50002',
    ]);
  });

  it('closes the relay of the same instance before its gateway is replaced', async () => {
    const h = harness();
    const inner = instancedGateway({ api: [50001, 50003], 'java-backend': [50002] });
    const order: string[] = [];
    const gateway = withLoopbackRelay(
      {
        start: (request) => {
          order.push(`gateway ${request.instance ?? ''}`);
          return inner.start(request);
        },
      },
      h.deps,
    );
    await gateway.start(instanceRequest('api'), PREVIEW_ROLE);
    await gateway.start(instanceRequest('java-backend'), PREVIEW_ROLE);
    h.events.length = 0;
    order.length = 0;
    await gateway.start(instanceRequest('api'), PREVIEW_ROLE);
    expect(h.events).toEqual(['close 50001', 'leave net-pv-api', 'join net-pv-api', 'relay 50003']);
    // The old relay and membership went away before the gateway of that instance was replaced.
    expect(order).toEqual(['gateway api']);
    expect(h.events.indexOf('close 50001')).toBeLessThan(h.events.indexOf('relay 50003'));
  });

  it('disposing one instance closes its relay and leaves only its network', async () => {
    const h = harness();
    const dispose = vi.fn(() => Promise.resolve());
    const base = instancedGateway({ api: [50001], 'java-backend': [50002] });
    const gateway = withLoopbackRelay(
      { start: async (request) => ({ ...(await base.start(request)), dispose }) },
      h.deps,
    );
    const api = await gateway.start(instanceRequest('api'), PREVIEW_ROLE);
    await gateway.start(instanceRequest('java-backend'), PREVIEW_ROLE);
    h.events.length = 0;
    await api.dispose?.();
    expect(h.events).toEqual(['close 50001', 'leave net-pv-api']);
    expect(dispose).toHaveBeenCalledTimes(1);
    await gateway.close('preview-gateway');
    expect(h.events).toEqual([
      'close 50001',
      'leave net-pv-api',
      'close 50002',
      'leave net-pv-java-backend',
    ]);
  });

  it("close('preview-gateway') closes every instance of the role, and close() closes all", async () => {
    const h = harness();
    const gateway = withLoopbackRelay(
      instancedGateway({ api: [50001], 'java-backend': [50002], '': [8444] }),
      h.deps,
    );
    await gateway.start(instanceRequest('api'), PREVIEW_ROLE);
    await gateway.start(instanceRequest('java-backend'), PREVIEW_ROLE);
    await gateway.start(editorRequest, EDITOR_ROLE);
    h.events.length = 0;
    await gateway.close(PREVIEW_ROLE);
    expect(h.events).toEqual([
      'close 50001',
      'leave net-pv-api',
      'close 50002',
      'leave net-pv-java-backend',
    ]);
    await gateway.start(instanceRequest('api'), PREVIEW_ROLE);
    h.events.length = 0;
    await gateway.close();
    expect(h.events.filter((event) => event.startsWith('close'))).toHaveLength(2);
    expect(h.events.filter((event) => event.startsWith('leave'))).toHaveLength(2);
  });

  it('an instance-less start keeps the single preview relay', async () => {
    const h = harness();
    const gateway = withLoopbackRelay(instancedGateway({ '': [8444, 8445] }), h.deps);
    await gateway.start(instanceRequest(), PREVIEW_ROLE);
    await gateway.start(instanceRequest(), PREVIEW_ROLE);
    expect(h.events).toEqual([
      'join net-preview-gateway-s-1',
      'relay 8444',
      'close 8444',
      'leave net-preview-gateway-s-1',
      'join net-preview-gateway-s-1',
      'relay 8445',
    ]);
  });
});
