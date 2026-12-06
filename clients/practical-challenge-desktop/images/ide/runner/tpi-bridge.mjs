// IDE-side half of the IDE-to-Runner bridge (RUN-001, DSK-007, IDE-014).
//
// The app starts this process INSIDE the IDE container with `docker exec -i -u 1001:1000`
// (user `tpiagent`, group `student`), so the student cannot read its memory or environment or
// signal it. It never talks to Docker. It does two things:
//
//   * listens on a unix socket (default /run/tpi/runner.sock, mode 0660 tpiagent:student) where
//     `tpi-run` connects, and
//   * relays what the clients ask for to the app over its own stdio, and the app's answers back.
//
// Wire format: newline-delimited JSON on both sides. Frames to the app are signed with the
// per-session secret the app sent in its first frame (`hello`); the secret is held in memory
// only, never in argv, environment or a file. Validation of requests is NOT done here: the app
// owns it (RUN-002). See images/ide/runner/README.md.
//
// Runs with code-server's bundled Node; no dependencies.

import { createHmac } from 'node:crypto';
import { chmodSync, unlinkSync } from 'node:fs';
import net from 'node:net';

const SOCKET = process.env.TPI_RUNNER_SOCKET ?? '/run/tpi/runner.sock';
const PROTOCOL_VERSION = 1;
const MAX_FRAME_BYTES = 512 * 1024;
// Frames from clients are wrapped in a signed envelope (n, mac and the JSON keys, ~100 bytes)
// before they go to the app. This lower limit keeps the signed line under the app's
// MAX_FRAME_BYTES: an oversized request must never desync the app's sequence check.
const MAX_CLIENT_FRAME_BYTES = MAX_FRAME_BYTES - 256;
const MAX_CLIENTS = 16;
const HELLO_TIMEOUT_MS = 10_000;
const CLIENT_IDLE_MS = 30_000;

/** @type {string | undefined} */
let secret;
let sequence = 0;
let nextConn = 1;
/** @type {Map<number, net.Socket>} */
const clients = new Map();
/** @type {net.Server | undefined} */
let server;

function log(message) {
  process.stderr.write(`tpi-bridge: ${message}\n`);
}

/** Sends a frame to the app, signed (HMAC-SHA256 over the JSON without `mac`, with a counter). */
function toApp(frame) {
  if (secret === undefined) return;
  const body = { ...frame, n: sequence };
  sequence += 1;
  const mac = createHmac('sha256', secret).update(JSON.stringify(body)).digest('hex');
  process.stdout.write(`${JSON.stringify({ ...body, mac })}\n`);
}

function toClient(conn, frame) {
  const socket = clients.get(conn);
  if (socket !== undefined && !socket.destroyed) socket.write(`${JSON.stringify(frame)}\n`);
}

/** Splits a text stream into lines; a line over the limit is dropped (`onOverflow`). */
function lineReader(onLine, onOverflow, limit = MAX_FRAME_BYTES) {
  let pending = '';
  let overflowing = false;
  return (text) => {
    let rest = text;
    for (;;) {
      const newline = rest.indexOf('\n');
      if (newline === -1) {
        if (!overflowing) {
          pending += rest;
          if (pending.length > limit) {
            pending = '';
            overflowing = true;
            onOverflow();
          }
        }
        return;
      }
      const head = rest.slice(0, newline);
      rest = rest.slice(newline + 1);
      if (overflowing) {
        overflowing = false;
      } else {
        const line = pending + head;
        pending = '';
        if (line.length > limit) onOverflow();
        else if (line.trim() !== '') onLine(line);
      }
    }
  };
}

function onClient(socket) {
  if (clients.size >= MAX_CLIENTS) {
    socket.end(
      `${JSON.stringify({ t: 'error', code: 'busy', message: 'Too many connections.' })}\n`,
    );
    return;
  }
  const conn = nextConn;
  nextConn += 1;
  clients.set(conn, socket);
  let requested = false;
  let reported = false;
  socket.setEncoding('utf8');
  socket.setTimeout(CLIENT_IDLE_MS, () => {
    // A client that never asks for anything is not kept around. Once it asked, output may be slow.
    if (!requested) socket.destroy();
  });

  const reject = (code, message) => {
    socket.end(`${JSON.stringify({ t: 'error', code, message })}\n`);
  };

  const read = lineReader(
    (line) => {
      let frame;
      try {
        frame = JSON.parse(line);
      } catch {
        reject('bad-frame', 'Unreadable frame.');
        return;
      }
      if (frame === null || typeof frame !== 'object') {
        reject('bad-frame', 'Frames must be objects.');
      } else if (frame.t === 'cancel') {
        if (requested) toApp({ t: 'cancel', conn });
      } else if (requested) {
        // One request per connection (plus cancel): anything else is ignored.
      } else if (frame.t === 'run') {
        requested = true;
        // Passed through untouched: the app validates and rejects unknown fields (RUN-002).
        toApp({ t: 'req', conn, op: 'run', request: frame.request });
      } else if (frame.t === 'attach') {
        requested = true;
        toApp({ t: 'req', conn, op: 'attach', runId: frame.runId });
      } else if (frame.t === 'tutor') {
        requested = true;
        toApp({ t: 'req', conn, op: 'tutor', request: frame.request });
      } else if (frame.t === 'ai') {
        // The AI assistant (tpi.assistant): validated and authorised by the app, never here.
        requested = true;
        toApp({ t: 'req', conn, op: 'ai', request: frame.request });
      } else if (frame.t === 'chats') {
        // The saved assistant chats: the app validates the request and picks the attempt.
        requested = true;
        toApp({ t: 'req', conn, op: 'chats', request: frame.request });
      } else if (frame.t === 'robot-skins') {
        // The robot skins: the app validates the request and talks to the platform with the session token.
        requested = true;
        toApp({ t: 'req', conn, op: 'robot-skins', request: frame.request });
      } else {
        reject('bad-frame', 'Unknown frame type.');
      }
    },
    () => {
      reject('too-large', 'The request is too large.');
    },
    MAX_CLIENT_FRAME_BYTES,
  );
  socket.on('data', read);
  const gone = () => {
    if (clients.get(conn) === socket) clients.delete(conn);
    if (requested && !reported) {
      reported = true;
      toApp({ t: 'gone', conn });
    }
  };
  socket.on('close', gone);
  socket.on('error', () => {
    socket.destroy();
  });
}

/**
 * Removes a leftover socket only when nobody is listening on it. If another bridge answers, this
 * process refuses to start: unlinking a live socket would strand its clients (stale socket race).
 */
function removeStaleSocket() {
  return new Promise((resolve) => {
    let settled = false;
    const probe = net.connect(SOCKET);
    probe.once('connect', () => {
      settled = true;
      probe.destroy();
      log('another bridge is already listening on the socket; refusing to replace it');
      shutdown(2);
    });
    probe.once('error', () => {
      if (settled) return;
      settled = true;
      probe.destroy();
      try {
        unlinkSync(SOCKET);
      } catch {
        // no stale socket
      }
      resolve();
    });
  });
}

async function startServer() {
  await removeStaleSocket();
  // Created 0600 first, opened up to the student group once it exists.
  process.umask(0o077);
  server = net.createServer(onClient);
  server.on('error', (error) => {
    log(`socket error: ${error.message}`);
    shutdown(1);
  });
  server.listen(SOCKET, () => {
    chmodSync(SOCKET, 0o660);
    toApp({ t: 'ready' });
  });
}

function shutdown(code) {
  // end() flushes what was already written (the final `done` frames) before closing.
  for (const socket of clients.values()) socket.end();
  clients.clear();
  server?.close();
  try {
    unlinkSync(SOCKET);
  } catch {
    // already gone
  }
  // A short grace period lets those last writes reach the clients.
  setTimeout(() => {
    process.exit(code);
  }, 150);
}

function onHostFrame(line) {
  let frame;
  try {
    frame = JSON.parse(line);
  } catch {
    log('discarded an unreadable frame from the app');
    return;
  }
  if (frame === null || typeof frame !== 'object') return;
  if (secret === undefined) {
    if (
      frame.t !== 'hello' ||
      frame.v !== PROTOCOL_VERSION ||
      typeof frame.secret !== 'string' ||
      frame.secret === ''
    ) {
      log('the first frame must be a valid hello');
      shutdown(2);
      return;
    }
    secret = frame.secret;
    clearTimeout(helloTimer);
    startServer().catch((error) => {
      log(`could not start the socket server: ${error.message}`);
      shutdown(1);
    });
    return;
  }
  if (frame.t === 'to' && Number.isInteger(frame.conn)) {
    toClient(frame.conn, frame.frame);
  } else if (frame.t === 'close' && Number.isInteger(frame.conn)) {
    const socket = clients.get(frame.conn);
    clients.delete(frame.conn);
    socket?.end();
  } else if (frame.t === 'shutdown') {
    shutdown(0);
  }
}

const helloTimer = setTimeout(() => {
  log('no hello from the app');
  shutdown(2);
}, HELLO_TIMEOUT_MS);

process.stdin.setEncoding('utf8');
process.stdin.on(
  'data',
  lineReader(onHostFrame, () => {
    log('discarded an oversized frame from the app');
  }),
);
// The app went away (docker exec closed): nobody can authorise anything any more.
process.stdin.on('end', () => {
  shutdown(0);
});
process.on('SIGTERM', () => {
  shutdown(0);
});
process.on('SIGHUP', () => {
  shutdown(0);
});
// EPIPE on stdout means the app is gone.
process.stdout.on('error', () => {
  shutdown(0);
});
