import net from 'node:net';
import { Duplex } from 'node:stream';
import { describe, expect, it, vi } from 'vitest';
import { createEgressRelay } from './egress-relay.mjs';

/** An open to-host stream as the port mux hands it out: what the guest writes is collected. */
function openStream() {
  const written = [];
  const stream = new Duplex({
    read() {
      /* the host pushes through `push` */
    },
    write(chunk, _encoding, callback) {
      written.push(Buffer.from(chunk));
      callback();
    },
  });
  return { stream, written: () => Buffer.concat(written).toString('latin1') };
}

async function connectClient(port) {
  const client = net.connect({ host: '127.0.0.1', port });
  await new Promise((resolve) => client.once('connect', resolve));
  return client;
}

describe('guest egress relay (C6)', () => {
  it('listens on loopback only, on the requested port', async () => {
    const relay = createEgressRelay({
      portMux: { openToHost: vi.fn(() => new Promise(() => undefined)) },
      port: 0,
    });
    const port = await relay.listen();
    const probe = await connectClient(port);
    expect(probe.remoteAddress).toBe('127.0.0.1');
    probe.destroy();
    await relay.close();
  });

  it('opens an egress to-host connection for every accepted client and pipes both ways', async () => {
    const upstream = openStream();
    const openToHost = vi.fn(() => Promise.resolve(upstream.stream));
    const relay = createEgressRelay({ portMux: { openToHost }, port: 0 });
    const port = await relay.listen();

    const client = await connectClient(port);
    client.write('CONNECT registry.npmjs.org:443 HTTP/1.1\r\n\r\n');
    await vi.waitFor(() => expect(upstream.written()).toContain('CONNECT registry.npmjs.org:443'));
    expect(openToHost).toHaveBeenCalledWith('egress');
    expect(upstream.written()).toMatch(/^TPI-EGRESS\/1 RUNNER\r\nCONNECT /);

    upstream.stream.push(Buffer.from('HTTP/1.1 200 Connection Established\r\n\r\n'));
    const reply = new Promise((resolve) =>
      client.once('data', (chunk) => resolve(chunk.toString('latin1'))),
    );
    await expect(reply).resolves.toContain('200 Connection Established');

    client.destroy();
    await relay.close();
  });

  it('closes the client when the host refuses to open the egress connection', async () => {
    const relay = createEgressRelay({
      portMux: { openToHost: vi.fn(() => Promise.reject(new Error('unavailable'))) },
      port: 0,
    });
    const port = await relay.listen();

    const client = await connectClient(port);
    await new Promise((resolve) => client.once('close', resolve));

    expect(client.destroyed).toBe(true);
    await relay.close();
  });

  it('marks traffic from an IDE listener before forwarding client bytes', async () => {
    const upstream = openStream();
    const relay = createEgressRelay({
      portMux: { openToHost: vi.fn(() => Promise.resolve(upstream.stream)) },
      port: 0,
      origin: 'IDE',
    });
    const port = await relay.listen();
    const client = await connectClient(port);
    client.write('CONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    await vi.waitFor(() => expect(upstream.written()).toContain('CONNECT evil.example'));
    expect(upstream.written()).toMatch(/^TPI-EGRESS\/1 IDE\r\nCONNECT /);
    client.destroy();
    await relay.close();
  });

  it('closes the upstream when the client goes away', async () => {
    const upstream = openStream();
    const relay = createEgressRelay({
      portMux: { openToHost: vi.fn(() => Promise.resolve(upstream.stream)) },
      port: 0,
    });
    const port = await relay.listen();

    const client = await connectClient(port);
    client.write('GET http://repo.maven.apache.org/ HTTP/1.1\r\n\r\n');
    await vi.waitFor(() => expect(upstream.written()).toContain('GET http://'));
    const closed = new Promise((resolve) => upstream.stream.once('close', resolve));
    client.destroy();
    await closed;

    expect(upstream.stream.destroyed).toBe(true);
    await relay.close();
  });
});
