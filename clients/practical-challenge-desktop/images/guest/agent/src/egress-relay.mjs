// Guest side of the egress relay (C6): a listener on 127.0.0.1:3128 whose every accepted connection
// opens a 'to-host' connection with target 'egress' through the port mux, and pipes the bytes both
// ways. The guest has no NIC: this channel is the only way out, and the host decides what passes.
import { createServer } from 'node:net';

export const EGRESS_RELAY_HOST = '127.0.0.1';
export const EGRESS_RELAY_PORT = 3128;

/**
 * Creates the relay over a port mux (`createPortMux`). `listen()` resolves with the bound port (0 asks
 * the OS for a free one, for tests); `close()` stops listening.
 */
export function createEgressRelay({
  portMux,
  host = EGRESS_RELAY_HOST,
  port = EGRESS_RELAY_PORT,
  origin = 'RUNNER',
}) {
  if (origin !== 'RUNNER' && origin !== 'IDE') throw new Error('invalid-egress-origin');
  const server = createServer((client) => {
    client.on('error', () => client.destroy());
    portMux.openToHost('egress').then(
      (upstream) => {
        upstream.on('error', () => client.destroy());
        upstream.on('close', () => client.destroy());
        client.on('close', () => upstream.destroy());
        // This listener belongs to a known producer. Send its origin before any untrusted HTTP bytes.
        upstream.write(`TPI-EGRESS/1 ${origin}\r\n`);
        client.pipe(upstream);
        upstream.pipe(client);
      },
      () => {
        // The host refused or cannot open it: the client gets a closed connection, nothing else.
        client.destroy();
      },
    );
  });
  return {
    listen() {
      return new Promise((resolve, reject) => {
        server.once('error', reject);
        server.listen(port, host, () => {
          server.off('error', reject);
          resolve(server.address().port);
        });
      });
    },
    close() {
      return new Promise((resolve) => {
        server.close(() => resolve());
      });
    },
  };
}
