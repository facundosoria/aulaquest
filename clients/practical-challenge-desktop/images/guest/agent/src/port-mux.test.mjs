import { describe, expect, it } from 'vitest';
import { createServer } from 'node:net';
import { once } from 'node:events';
import { VmPortMux } from '../../../../apps/desktop/src/main/adapters/vm-port-mux.ts';
import { createPortMux } from './port-mux.mjs';

async function fixture({ holdAcks = false } = {}) {
  const listeners = new Set();
  let guest;
  const heldAcks = [];
  const hostChannel = {
    send: (frame) => guest.receive(frame),
    onMessage: (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    close: () => {},
  };
  guest = createPortMux(async (frame) => {
    if (holdAcks && frame.t === 'ack') {
      heldAcks.push(frame);
      return;
    }
    for (const listener of listeners) listener(frame);
  });
  const host = new VmPortMux(hostChannel);
  return {
    host,
    guest,
    releaseAcks: () => {
      for (const frame of heldAcks.splice(0)) for (const listener of listeners) listener(frame);
    },
  };
}

describe('port mux over a channel pair', () => {
  it('ignores and logs frames for unknown connection ids', async () => {
    const logs = [];
    let listener;
    const host = new VmPortMux(
      {
        send() {},
        onMessage(callback) {
          listener = callback;
          return () => {};
        },
        close() {
          throw new Error('unexpected channel close');
        },
      },
      (message) => logs.push(message),
    );
    for (const frame of [{ t: 'data', b64: 'eA==' }, { t: 'ack', bytes: 1 }, { t: 'close' }])
      listener({ v: 1, s: 'port', id: 'missing', ...frame });
    await new Promise((resolve) => setImmediate(resolve));
    expect(logs).toHaveLength(3);
    host.close();
  });

  it('refuses an inbound open for a port outside the latest allow set', async () => {
    const sent = [];
    const guest = createPortMux((frame) => sent.push(frame));
    await guest.receive({ v: 1, s: 'port', t: 'allow', id: 'allow', ports: [4200] });
    await guest.receive({ v: 1, s: 'port', t: 'allow', id: 'allow', ports: [5173] });
    await guest.receive({ v: 1, s: 'port', t: 'open', id: 'bad', dir: 'to-guest', port: 4200 });
    expect(sent).toContainEqual({
      v: 1,
      s: 'port',
      t: 'open-ack',
      id: 'bad',
      ok: false,
      reason: 'not-allowed',
    });
    guest.close();
  });

  it('connects to a real loopback TCP echo server and moves bytes both ways', async () => {
    const server = createServer((socket) => socket.pipe(socket));
    server.listen(0, '127.0.0.1');
    await once(server, 'listening');
    const port = server.address().port;
    const { host, guest } = await fixture();
    try {
      await host.allow([port]);
      const stream = await host.openToGuest(port);
      stream.write(Buffer.from('hello'));
      const [data] = await once(stream, 'data');
      expect(data.toString()).toBe('hello');
      stream.end();
      await once(stream, 'end');
      await expect(host.openToGuest(port + 1)).rejects.toThrow('not-allowed');
      await expect(guest.openToHost('unknown')).rejects.toThrow('unavailable');
    } finally {
      host.close();
      guest.close();
      server.close();
    }
  });
  it('bounds unacknowledged data to one MiB and resumes after ack', async () => {
    const server = createServer((socket) => socket.resume());
    server.listen(0, '127.0.0.1');
    await once(server, 'listening');
    const port = server.address().port;
    const { host, guest, releaseAcks } = await fixture({ holdAcks: true });
    try {
      await host.allow([port]);
      const stream = await host.openToGuest(port);
      let completed = false;
      stream.write(Buffer.alloc(1024 * 1024 + 1), () => {
        completed = true;
      });
      await new Promise((resolve) => setTimeout(resolve, 50));
      expect(completed).toBe(false);
      releaseAcks();
      await new Promise((resolve) => setTimeout(resolve, 50));
      expect(completed).toBe(true);
      stream.destroy();
    } finally {
      host.close();
      guest.close();
      server.close();
    }
  });

  it('rejects more than 32 guest-initiated connections', async () => {
    const { host, guest } = await fixture();
    const streams = [];
    host.onToHost('egress', (stream) => streams.push(stream));
    try {
      for (let i = 0; i < 32; i++) await guest.openToHost('egress');
      await expect(guest.openToHost('egress')).rejects.toThrow('limit');
    } finally {
      host.close();
      guest.close();
    }
  });
});

describe('allowedPorts', () => {
  it('reports the latest allow set so the node server profile can bind only those ports', async () => {
    const guest = createPortMux(() => undefined);
    expect(guest.allowedPorts()).toEqual([]);

    await guest.receive({ v: 1, s: 'port', t: 'allow', id: 'allow', ports: [4200] });
    await guest.receive({ v: 1, s: 'port', t: 'allow', id: 'allow', ports: [5173, 3000] });

    expect(guest.allowedPorts()).toEqual([5173, 3000]);
  });
});
