import net from 'node:net';
import { Duplex } from 'node:stream';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { EgressBlockedEvent } from '@tpi/contracts';
import { deriveEgressPolicy, type EgressPolicy } from '@tpi/core';
import { createVmEgressRelay, type VmEgressRelay } from './vm-egress-relay';

const BASELINE = deriveEgressPolicy({ egress: 'ALLOWLIST', hosts: [] });

/** A guest connection as the port mux delivers it: what the relay writes back is collected. */
function guestConnection() {
  const written: Buffer[] = [];
  const stream = new Duplex({
    read() {
      /* the guest writes through `push` */
    },
    write(chunk: Buffer, _encoding, callback) {
      written.push(Buffer.from(chunk));
      callback();
    },
  });
  return {
    stream,
    text: () => Buffer.concat(written).toString('latin1'),
  };
}

/** A real local TCP target that echoes every byte back: the upstream of an allowed destination. */
async function echoServer(): Promise<{ port: number; close: () => Promise<void> }> {
  const sockets = new Set<net.Socket>();
  const server = net.createServer((socket) => {
    sockets.add(socket);
    socket.on('error', () => socket.destroy());
    socket.on('close', () => sockets.delete(socket));
    socket.pipe(socket);
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  const address = server.address();
  if (address === null || typeof address === 'string') throw new Error('no address');
  return {
    port: address.port,
    close: () =>
      new Promise<void>((resolve) => {
        // The relay leaves its tunnel open until the far end goes away: close those sockets too.
        for (const socket of sockets) socket.destroy();
        server.close(() => {
          resolve();
        });
      }),
  };
}

const servers: Array<() => Promise<void>> = [];
afterEach(async () => {
  while (servers.length > 0) await servers.pop()?.();
  vi.restoreAllMocks();
});

function relayWith(
  policy: EgressPolicy,
  options: Partial<Parameters<typeof createVmEgressRelay>[0]> = {},
) {
  const events: EgressBlockedEvent[] = [];
  const relay: VmEgressRelay = createVmEgressRelay({
    policy,
    onEvent: (event) => events.push(event),
    schedule: (callback, delayMs) => {
      const timer = setTimeout(callback, delayMs);
      return () => {
        clearTimeout(timer);
      };
    },
    lookup: vi.fn(() => Promise.resolve('93.184.216.34')),
    ...options,
  });
  return { relay, events };
}

/** Serves one guest request head (and optional body) and waits until the relay has answered it. */
async function request(relay: VmEgressRelay, head: string, body = '') {
  const connection = guestConnection();
  relay.handle(connection.stream);
  connection.stream.push(Buffer.from(head + body, 'latin1'));
  await vi.waitFor(() => {
    expect(connection.text().length).toBeGreaterThan(0);
  });
  return connection;
}

describe('VM egress relay: allowed destinations (C6)', () => {
  it('connects an allowed baseline host through CONNECT, to the resolved address and port', async () => {
    const target = await echoServer();
    servers.push(target.close);
    const lookup = vi.fn(() => Promise.resolve('93.184.216.34'));
    const connect = vi.fn(() => net.connect({ host: '127.0.0.1', port: target.port }));
    const { relay } = relayWith(BASELINE, { lookup, connect });

    const connection = await request(
      relay,
      'CONNECT repo.maven.apache.org:443 HTTP/1.1\r\nHost: repo.maven.apache.org:443\r\n\r\n',
    );

    expect(lookup).toHaveBeenCalledWith('repo.maven.apache.org');
    expect(connect).toHaveBeenCalledWith(443, '93.184.216.34');
    expect(connection.text()).toContain('HTTP/1.1 200 Connection Established');
    connection.stream.push(Buffer.from('ping'));
    await vi.waitFor(() => {
      expect(connection.text()).toContain('ping');
    });
    relay.stop();
  });

  it('forwards a plain HTTP request for an allowed host in origin form, without proxy headers', async () => {
    const target = await echoServer();
    servers.push(target.close);
    const connect = vi.fn(() => net.connect({ host: '127.0.0.1', port: target.port }));
    const { relay } = relayWith(BASELINE, { connect });

    const connection = await request(
      relay,
      'GET http://repo.maven.apache.org/maven2/x.pom HTTP/1.1\r\nHost: repo.maven.apache.org\r\nProxy-Connection: keep-alive\r\nAccept: */*\r\n\r\n',
    );

    expect(connect).toHaveBeenCalledWith(80, '93.184.216.34');
    await vi.waitFor(() => {
      expect(connection.text()).toContain('GET /maven2/x.pom HTTP/1.1');
    });
    expect(connection.text()).toContain('Host: repo.maven.apache.org');
    expect(connection.text()).not.toContain('Proxy-Connection');
    relay.stop();
  });

  it('normalizes case and a trailing dot before matching the allowlist', async () => {
    const lookup = vi.fn(() => Promise.resolve('93.184.216.34'));
    const connect = vi.fn(() => net.connect({ host: '127.0.0.1', port: 9 }));
    const { relay } = relayWith(BASELINE, { lookup, connect });

    await request(relay, 'CONNECT REGISTRY.NPMJS.ORG.:443 HTTP/1.1\r\n\r\n');

    expect(lookup).toHaveBeenCalledWith('registry.npmjs.org');
    relay.stop();
  });

  it('honours the development exception for host.docker.internal on a real local CONNECT target', async () => {
    const target = await echoServer();
    servers.push(target.close);
    const policy: EgressPolicy = {
      mode: 'ALLOWLIST',
      destinations: [{ host: 'host.docker.internal', ports: [target.port], allowPrivate: true }],
    };
    const { relay, events } = relayWith(policy, {
      lookup: () => Promise.resolve('127.0.0.1'),
    });

    const connection = await request(
      relay,
      `CONNECT host.docker.internal:${String(target.port)} HTTP/1.1\r\n\r\n`,
    );
    expect(connection.text()).toContain('HTTP/1.1 200 Connection Established');
    connection.stream.push(Buffer.from('hello'));
    await vi.waitFor(() => {
      expect(connection.text()).toContain('hello');
    });
    relay.stop();
    expect(events).toEqual([]);
  });
});

describe('VM egress relay: denials (C6, EGRESS_BLOCKED)', () => {
  it('keeps IDE and RUNNER denials separate using the guest relay origin preamble', async () => {
    const { relay, events } = relayWith(BASELINE);
    await request(relay, 'TPI-EGRESS/1 IDE\r\nCONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    await request(relay, 'TPI-EGRESS/1 RUNNER\r\nCONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    relay.stop();
    expect(events.map((event) => event.payload.origin)).toEqual(['IDE', 'RUNNER']);
    expect(events.every((event) => event.payload.count === 1)).toBe(true);
  });

  it('refuses a host outside the allowlist without resolving it, and reports it', async () => {
    const lookup = vi.fn(() => Promise.resolve('93.184.216.34'));
    const connect = vi.fn();
    const { relay, events } = relayWith(BASELINE, { lookup, connect });

    const connection = await request(relay, 'CONNECT evil.example:443 HTTP/1.1\r\n\r\n');

    expect(connection.text()).toContain('HTTP/1.1 403 Forbidden');
    expect(connection.text()).toContain('X-Egress-Policy: blocked');
    expect(lookup).not.toHaveBeenCalled();
    expect(connect).not.toHaveBeenCalled();
    relay.stop();
    expect(events).toEqual([
      {
        type: 'EGRESS_BLOCKED',
        typeVersion: 1,
        payload: {
          origin: 'RUNNER',
          destinationHost: 'evil.example',
          destinationPort: 443,
          protocol: 'tcp',
          count: 1,
        },
      },
    ]);
  });

  it('aggregates repeated denials of one destination into one event with the total count', async () => {
    const { relay, events } = relayWith(BASELINE);

    for (let attempt = 0; attempt < 3; attempt += 1) {
      await request(relay, 'CONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    }
    relay.stop();

    expect(events).toHaveLength(1);
    expect(events[0]?.payload.count).toBe(3);
  });

  it('refuses a port the host is not allowed on', async () => {
    const { relay, events } = relayWith(BASELINE);

    const connection = await request(relay, 'CONNECT registry.npmjs.org:22 HTTP/1.1\r\n\r\n');

    expect(connection.text()).toContain('403 Forbidden');
    relay.stop();
    expect(events[0]?.payload).toMatchObject({
      destinationHost: 'registry.npmjs.org',
      destinationPort: 22,
    });
  });

  it('refuses an IP literal without resolving it', async () => {
    const lookup = vi.fn(() => Promise.resolve('93.184.216.34'));
    const { relay, events } = relayWith(BASELINE, { lookup });

    const connection = await request(relay, 'CONNECT 93.184.216.34:443 HTTP/1.1\r\n\r\n');

    expect(connection.text()).toContain('403 Forbidden');
    expect(lookup).not.toHaveBeenCalled();
    relay.stop();
    expect(events[0]?.payload.destinationHost).toBe('93.184.216.34');
  });

  it('refuses an allowed name that resolves into a private range, and reports it', async () => {
    const { relay, events } = relayWith(BASELINE, {
      lookup: () => Promise.resolve('10.0.0.7'),
    });

    const connection = await request(relay, 'CONNECT registry.npmjs.org:443 HTTP/1.1\r\n\r\n');

    expect(connection.text()).toContain('403 Forbidden');
    relay.stop();
    expect(events[0]?.payload).toMatchObject({
      destinationHost: 'registry.npmjs.org',
      destinationPort: 443,
    });
  });

  it('refuses to load a policy that gives the private exception to any name but host.docker.internal', () => {
    const policy: EgressPolicy = {
      mode: 'ALLOWLIST',
      destinations: [{ host: 'registry.npmjs.org', ports: [443], allowPrivate: true }],
    };

    expect(() => relayWith(policy)).toThrow('only host.docker.internal may be allowed');
  });

  it('reports a denied plain HTTP request with protocol http', async () => {
    const { relay, events } = relayWith(BASELINE);

    await request(relay, 'GET http://evil.example/x HTTP/1.1\r\nHost: evil.example\r\n\r\n');
    relay.stop();

    expect(events[0]?.payload).toMatchObject({ destinationHost: 'evil.example', protocol: 'http' });
  });

  it('answers 502 to an allowed name that does not resolve, without reporting it', async () => {
    const { relay, events } = relayWith(BASELINE, {
      lookup: () => Promise.reject(new Error('ENOTFOUND')),
    });

    const connection = await request(relay, 'CONNECT registry.npmjs.org:443 HTTP/1.1\r\n\r\n');

    expect(connection.text()).toContain('502 Bad Gateway');
    relay.stop();
    expect(events).toEqual([]);
  });

  it('refuses everything under NONE: nothing is resolved and nothing is reported', async () => {
    const lookup = vi.fn(() => Promise.resolve('93.184.216.34'));
    const { relay, events } = relayWith({ mode: 'NONE' }, { lookup });

    const connection = await request(relay, 'CONNECT registry.npmjs.org:443 HTTP/1.1\r\n\r\n');

    expect(connection.text()).toContain('403 Forbidden');
    expect(lookup).not.toHaveBeenCalled();
    relay.stop();
    expect(events).toEqual([]);
  });

  it('answers 400 to a request that is neither CONNECT nor absolute http', async () => {
    const { relay } = relayWith(BASELINE);

    const connection = await request(relay, 'GET /x HTTP/1.1\r\nHost: registry.npmjs.org\r\n\r\n');

    expect(connection.text()).toContain('400 Bad Request');
    relay.stop();
  });
});
