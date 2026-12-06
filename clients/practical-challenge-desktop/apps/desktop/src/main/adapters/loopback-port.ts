import net from 'node:net';

function canListen(port: number): Promise<boolean> {
  return new Promise((resolve) => {
    const server = net.createServer();
    server.once('error', () => {
      resolve(false);
    });
    server.listen({ host: '127.0.0.1', port, exclusive: true }, () => {
      server.close(() => {
        resolve(true);
      });
    });
  });
}

/**
 * Returns `preferred` when it is free on loopback, otherwise a free loopback port chosen by the
 * OS (IDE-016: the editor must never fail because its default port is taken). Pass 0 to skip the
 * preference. The port can still be taken between this check and the bind; callers retry.
 */
export async function findFreeLoopbackPort(preferred: number): Promise<number> {
  if (preferred > 0 && (await canListen(preferred))) {
    return preferred;
  }
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.once('error', reject);
    server.listen({ host: '127.0.0.1', port: 0 }, () => {
      const address = server.address();
      server.close(() => {
        if (address === null || typeof address === 'string') {
          reject(new Error('Could not determine a free loopback port.'));
        } else {
          resolve(address.port);
        }
      });
    });
  });
}
