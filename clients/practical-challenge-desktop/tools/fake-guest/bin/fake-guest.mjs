#!/usr/bin/env node
import net from 'node:net';
import { FakeGuest } from '../src/fake-guest.ts';

const args = process.argv.slice(2);
let port;
let socketPath;
let stdio = false;

for (let i = 0; i < args.length; i++) {
  if (args[i] === '--port' && i + 1 < args.length) {
    port = parseInt(args[i + 1], 10);
    i++;
  } else if (args[i] === '--socket' && i + 1 < args.length) {
    socketPath = args[i + 1];
    i++;
  } else if (args[i] === '--stdio') {
    stdio = true;
  }
}

if (port !== undefined) {
  const server = net.createServer((socket) => {
    const guest = new FakeGuest();
    guest.attach(socket);
  });
  server.listen(port, '127.0.0.1', () => {
    process.stdout.write(`Fake guest listening on 127.0.0.1:${port}\n`);
  });
} else if (socketPath !== undefined) {
  const server = net.createServer((socket) => {
    const guest = new FakeGuest();
    guest.attach(socket);
  });
  server.listen(socketPath, () => {
    process.stdout.write(`Fake guest listening on ${socketPath}\n`);
  });
} else {
  // Default to stdio
  const guest = new FakeGuest();
  process.stdin.setEncoding('utf8');
  process.stdin.on('data', (chunk) => {
    const responses = guest.receiveChunk(chunk);
    for (const resp of responses) {
      process.stdout.write(resp);
    }
  });
}
