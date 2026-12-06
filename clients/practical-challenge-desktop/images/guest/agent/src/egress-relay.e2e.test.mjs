import http from 'node:http';
import net from 'node:net';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createPortMux } from './port-mux.mjs';
import { createEgressRelay } from './egress-relay.mjs';
import { createVmEgressRelay } from '../../../../apps/desktop/src/main/adapters/vm-egress-relay.ts';
import { getVmPortMux } from '../../../../apps/desktop/src/main/adapters/vm-port-mux.ts';

/**
 * The whole egress path of a microVM session, end to end over an in-memory channel: a toolchain's
 * HTTP client talks to the guest relay on 127.0.0.1, the guest port mux carries the stream as a
 * `to-host` connection, the host port mux delivers it to the host egress relay, which applies the
 * session policy and reaches a real local registry. Only the channel is simulated.
 */

/** Two ends of one in-memory channel: a frame sent by one side is delivered to the other. */
function memoryChannel() {
  const hostListeners = new Set();
  const guestPort = {};
  const guestSend = (frame) => {
    // Guest to host: delivered on the host side of the channel, asynchronously.
    queueMicrotask(() => {
      for (const listener of hostListeners) listener(frame);
    });
    return Promise.resolve();
  };
  const host = {
    send(frame) {
      // Host to guest.
      queueMicrotask(() => {
        void guestPort.receive?.(frame);
      });
      return Promise.resolve();
    },
    onMessage(listener) {
      hostListeners.add(listener);
      return () => hostListeners.delete(listener);
    },
    close() {
      hostListeners.clear();
    },
    isClosed: false,
  };
  return { host, guestSend, guestPort };
}

async function listeningRegistry() {
  const server = http.createServer((request, response) => {
    response.writeHead(200, { 'content-type': 'application/json' });
    response.end(JSON.stringify({ name: 'left-pad', path: request.url }));
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const address = server.address();
  if (address === null || typeof address === 'string') throw new Error('no address');
  return {
    port: address.port,
    close: () =>
      new Promise((resolve) => {
        server.closeAllConnections();
        server.close(() => resolve());
      }),
  };
}

const closers = [];
afterEach(async () => {
  while (closers.length > 0) await closers.pop()();
  vi.restoreAllMocks();
});

/** Sends one request through the guest relay and returns everything the relay wrote back. */
function askThroughRelay(relayPort, head) {
  return new Promise((resolve, reject) => {
    const client = net.connect({ host: '127.0.0.1', port: relayPort });
    let text = '';
    client.on('data', (chunk) => {
      text += chunk.toString('latin1');
    });
    client.on('error', reject);
    client.on('close', () => resolve(text));
    client.write(head);
    setTimeout(() => client.destroy(), 1_500).unref();
  });
}

const schedule = (callback, delayMs) => {
  const timer = setTimeout(callback, delayMs);
  return () => clearTimeout(timer);
};

describe('egress end to end over the microVM channel (C6)', () => {
  it('reaches an allowed local registry through the guest relay, the channel and the host relay', async () => {
    const registry = await listeningRegistry();
    closers.push(registry.close);
    const channel = memoryChannel();
    const guestVm = { channel: () => channel.host };

    // Host side: the egress relay with a policy that names the registry through the development
    // exception (the one name that may resolve privately), registered on the channel's port mux.
    const events = [];
    const relay = createVmEgressRelay({
      policy: {
        mode: 'ALLOWLIST',
        destinations: [
          { host: 'host.docker.internal', ports: [registry.port], allowPrivate: true },
        ],
      },
      onEvent: (event) => {
        events.push(event);
      },
      schedule,
      lookup: () => Promise.resolve('127.0.0.1'),
    });
    closers.push(() => relay.stop());
    getVmPortMux(guestVm, 'vm-e2e').onToHost('egress', (stream) => {
      relay.handle(stream);
    });

    // Guest side: the port mux over the guest end of the channel, and the relay listener.
    const guestMux = createPortMux(channel.guestSend);
    channel.guestPort.receive = (frame) => guestMux.receive(frame);
    const guestRelay = createEgressRelay({ portMux: guestMux, port: 0 });
    const relayPort = await guestRelay.listen();
    closers.push(() => guestRelay.close());

    const answer = await askThroughRelay(
      relayPort,
      `CONNECT host.docker.internal:${String(registry.port)} HTTP/1.1\r\n\r\nGET /left-pad HTTP/1.1\r\nHost: host.docker.internal\r\nConnection: close\r\n\r\n`,
    );

    expect(answer).toContain('HTTP/1.1 200 Connection Established');
    expect(answer).toContain('"name":"left-pad"');
    expect(events).toEqual([]);
  });

  it('refuses a host outside the policy through the same path, and reports it as EGRESS_BLOCKED', async () => {
    const channel = memoryChannel();
    const guestVm = { channel: () => channel.host };
    const events = [];
    const relay = createVmEgressRelay({
      policy: { mode: 'ALLOWLIST', destinations: [{ host: 'registry.npmjs.org', ports: [443] }] },
      onEvent: (event) => {
        events.push(event);
      },
      schedule,
      lookup: vi.fn(() => Promise.resolve('93.184.216.34')),
    });
    getVmPortMux(guestVm, 'vm-e2e-deny').onToHost('egress', (stream) => {
      relay.handle(stream);
    });
    const guestMux = createPortMux(channel.guestSend);
    channel.guestPort.receive = (frame) => guestMux.receive(frame);
    const guestRelay = createEgressRelay({ portMux: guestMux, port: 0 });
    const relayPort = await guestRelay.listen();
    closers.push(() => guestRelay.close());

    const answer = await askThroughRelay(relayPort, 'CONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    relay.stop();

    expect(answer).toContain('403 Forbidden');
    expect(events).toHaveLength(1);
    expect(events[0]).toMatchObject({
      type: 'EGRESS_BLOCKED',
      payload: { destinationHost: 'evil.example', count: 1 },
    });
  });
});
