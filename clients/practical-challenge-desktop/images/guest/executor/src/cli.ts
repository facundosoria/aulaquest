import net from 'node:net';
import { TpiExecutor } from './tpi-exec';

export function runCli(argv: string[]): void {
  const socketIdx = argv.indexOf('--socket');
  const socketPath = socketIdx !== -1 && argv[socketIdx + 1] ? argv[socketIdx + 1] : undefined;

  const executor = new TpiExecutor({
    secret: process.env.TPI_RUNNER_SECRET ?? 'tpi-exec-session-secret-123456',
  });

  if (socketPath) {
    const client = net.connect(socketPath, () => {
      executor.attach(client);
    });
    client.on('error', (err) => {
      process.stderr.write(`tpi-exec: connection error: ${err.message}\n`);
      process.exit(1);
    });
  } else {
    // Speak over stdio
    const stdioDuplex = new net.Socket({ fd: 0 });
    executor.attach(stdioDuplex);
  }
}
