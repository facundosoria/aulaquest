// Entry point run by the guest init. Opens the virtio-serial port, feeds lines to the agent and
// reopens the port whenever the host side disconnects (a read on a disconnected port returns EOF).
import * as fs from 'node:fs';
import { createGuestAgent } from './guest-agent.mjs';
import { createEgressRelay } from './egress-relay.mjs';

const PORT_NAME = 'tpi-control';
const REOPEN_DELAY_MS = 200;
// The port name reaches sysfs through a virtio control message, which can land after this starts.
const PORT_WAIT_MS = 15_000;
const PORT_POLL_MS = 100;

/** The name of a virtio port, or '' for a port without one (a console port, or a name not yet arrived). */
function portName(entry) {
  try {
    return fs.readFileSync(`/sys/class/virtio-ports/${entry}/name`, 'utf8').trim();
  } catch {
    return '';
  }
}

function findPort() {
  const named = `/dev/virtio-ports/${PORT_NAME}`;
  if (fs.existsSync(named)) return named;
  // Without udev there is no by-name link: match the port name exposed in sysfs.
  let entries;
  try {
    entries = fs.readdirSync('/sys/class/virtio-ports');
  } catch {
    return null;
  }
  const match = entries.find((entry) => portName(entry) === PORT_NAME);
  return match === undefined ? null : `/dev/${match}`;
}

async function waitForPort() {
  for (const deadline = Date.now() + PORT_WAIT_MS; Date.now() < deadline;) {
    const found = findPort();
    if (found !== null) return found;
    await new Promise((resolve) => setTimeout(resolve, PORT_POLL_MS));
  }
  throw new Error('guest channel port not found');
}

const port = await waitForPort();
let fd = -1;
const writes = [];
let writing = false;

function flushWrites() {
  if (writing || fd < 0 || writes.length === 0) return;
  writing = true;
  const chunk = writes.shift();
  fs.write(fd, chunk, (error) => {
    writing = false;
    if (error !== null) writes.length = 0;
    flushWrites();
  });
}

const agent = createGuestAgent({
  write: (line) => {
    writes.push(Buffer.from(line, 'utf8'));
    flushWrites();
  },
});

// The port admits a single open, so it stays open for the life of the guest. While the host side is
// disconnected a read returns 0 bytes immediately: wait and read again instead of reopening.
function open() {
  fd = fs.openSync(port, 'r+');
  const buffer = Buffer.alloc(64 * 1024);
  let pending = '';
  const readNext = () => {
    fs.read(fd, buffer, 0, buffer.length, null, (error, bytesRead) => {
      if (error !== null || bytesRead === 0) {
        setTimeout(readNext, REOPEN_DELAY_MS);
        return;
      }
      pending += buffer.toString('utf8', 0, bytesRead);
      for (let index = pending.indexOf('\n'); index !== -1; index = pending.indexOf('\n')) {
        const line = pending.slice(0, index);
        pending = pending.slice(index + 1);
        void agent.receive(line);
      }
      readNext();
    });
  };
  readNext();
}

// The egress relay (C6): the toolchains reach the network only through the channel, via this listener.
const egress = createEgressRelay({ portMux: agent.portMux });
egress.listen().then(
  (port) => {
    console.log(`guest-agent: egress relay on 127.0.0.1:${port}`);
  },
  (error) => {
    process.stderr.write(`guest-agent: egress relay failed: ${error.message}\n`);
  },
);

process.on('uncaughtException', (error) => {
  process.stderr.write(`guest-agent: ${error.message}\n`);
});
console.log(`guest-agent: serving ${port}`);
open();
