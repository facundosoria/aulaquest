import test from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import net from 'node:net';

import { fileURLToPath } from 'node:url';
const helper = fileURLToPath(new URL('./git-control.mjs', import.meta.url));
const MAX_FRAME = 64 * 1024;

async function startHelper(limits = {}) {
  const reservation = net.createServer();
  reservation.listen(0, '127.0.0.1');
  await new Promise((resolve, reject) => {
    reservation.once('listening', resolve);
    reservation.once('error', reject);
  });
  const { port } = reservation.address();
  await new Promise((resolve, reject) =>
    reservation.close((error) => (error ? reject(error) : resolve())),
  );
  const child = spawn(process.execPath, [helper], {
    stdio: ['pipe', 'pipe', 'pipe'],
    env: {
      ...process.env,
      NODE_ENV: 'test',
      TPI_GIT_RELAY_PORT: String(port),
      ...Object.fromEntries(
        Object.entries(limits).map(([key, value]) => [`TPI_GIT_RELAY_TEST_${key}`, String(value)]),
      ),
    },
  });
  let output = Buffer.alloc(0);
  const frames = [];
  let stderr = '';
  child.stderr.on('data', (data) => {
    stderr += data;
  });
  child.stdout.on('data', (data) => {
    output = Buffer.concat([output, data]);
    while (output.length >= 9) {
      const n = output.readUInt32BE(5);
      if (output.length < n + 9) break;
      frames.push({ kind: output[0], id: output.readUInt32BE(1), data: output.subarray(9, n + 9) });
      output = output.subarray(n + 9);
    }
  });
  const ready = await waitFor(() => frames.some((frame) => frame.kind === 4));
  assert.ok(ready, stderr);
  child.stdin.write(frame(9, 0, Buffer.from('a'.repeat(40))));
  await waitFor(() => frames.some((item) => item.kind === 10));
  const id = frames.find((item) => item.kind === 10).id;
  const socket = net.createConnection({ host: '127.0.0.1', port });
  await new Promise((resolve, reject) => {
    socket.once('connect', resolve);
    socket.once('error', reject);
  });
  await waitFor(() => frames.some((item) => item.kind === 1 && item.id !== 0));
  return { child, socket, frames, id: frames.find((item) => item.kind === 1 && item.id !== 0).id };
}

function frame(kind, id, data = Buffer.alloc(0)) {
  const head = Buffer.alloc(9);
  head[0] = kind;
  head.writeUInt32BE(id, 1);
  head.writeUInt32BE(data.length, 5);
  return Buffer.concat([head, data]);
}

async function waitFor(predicate) {
  for (let i = 0; i < 100; i++) {
    if (predicate()) return true;
    await new Promise((resolve) => setTimeout(resolve, 10));
  }
  return false;
}

test('preserves Content-Length body bytes and injects relay headers', async (t) => {
  const { child, socket, frames } = await startHelper();
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  const request = Buffer.from(
    'POST /git HTTP/1.1\r\nHost: example\r\nContent-Length: 4\r\n\r\ndata',
  );
  socket.write(request);
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 2)));
  const sent = Buffer.concat(frames.filter((item) => item.kind === 2).map((item) => item.data));
  assert.match(
    sent.toString('latin1'),
    /X-TPI-Operation: STUDENT\r\nX-TPI-Git-Relay: a{40}\r\n\r\n/,
  );
  assert.equal(sent.subarray(sent.indexOf('\r\n\r\n') + 4).toString(), 'data');
});

test('stamps only an internally armed submit push with the SUBMIT trigger', async (t) => {
  const { child, socket, frames } = await startHelper();
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  const requestId = 'b'.repeat(36);
  child.stdin.write(frame(11, 0, Buffer.from(JSON.stringify({ trigger: 'SUBMIT', requestId }))));
  socket.write(
    Buffer.from(
      `GET /assessment/git/session/repo.git/info/refs?service=git-receive-pack HTTP/1.1\r\nHost: example\r\nX-TPI-Submit-Id: ${requestId}\r\n\r\n`,
    ),
  );
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 2)));
  const advertisement = Buffer.concat(
    frames.filter((item) => item.kind === 2).map((item) => item.data),
  );
  assert.doesNotMatch(advertisement.toString('latin1'), /X-TPI-Operation/);
  assert.doesNotMatch(advertisement.toString('latin1'), /X-TPI-Submit-Id/);
  socket.write(
    Buffer.from(
      `POST /assessment/git/session/repo.git/git-receive-pack HTTP/1.1\r\nHost: example\r\nX-TPI-Submit-Id: ${requestId}\r\nContent-Length: 0\r\n\r\n`,
    ),
  );
  assert.ok(await waitFor(() => frames.filter((item) => item.kind === 2).length > 1));
  const sent = Buffer.concat(
    frames
      .filter((item) => item.kind === 2)
      .slice(1)
      .map((item) => item.data),
  );
  assert.match(sent.toString('latin1'), /X-TPI-Operation: SUBMIT\r\nX-TPI-Git-Relay: a{40}/);
  assert.doesNotMatch(sent.toString('latin1'), /X-TPI-Submit-Id/);
  assert.doesNotMatch(sent.toString('latin1'), /X-TPI-Deadline-Upload/);
});

test('stamps the armed deadline claim only on that push and only once', async (t) => {
  const { child, socket, frames } = await startHelper();
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  const requestId = 'b'.repeat(36);
  const uploadId = '0f8fad5b-d9cb-469f-a165-70867728950e';
  child.stdin.write(
    frame(
      11,
      0,
      Buffer.from(JSON.stringify({ trigger: 'DEADLINE', requestId, deadlineUploadId: uploadId })),
    ),
  );
  socket.write(
    Buffer.from(
      `GET /assessment/git/session/repo.git/info/refs?service=git-receive-pack HTTP/1.1\r\nHost: example\r\nX-TPI-Submit-Id: ${requestId}\r\n\r\n`,
    ),
  );
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 2)));
  const advertisement = Buffer.concat(
    frames.filter((item) => item.kind === 2).map((item) => item.data),
  ).toString('latin1');
  assert.match(advertisement, new RegExp(`X-TPI-Deadline-Upload: ${uploadId}\r\n`));
  assert.doesNotMatch(advertisement, /X-TPI-Operation/);
  socket.write(
    Buffer.from(
      `POST /assessment/git/session/repo.git/git-receive-pack HTTP/1.1\r\nHost: example\r\nX-TPI-Submit-Id: ${requestId}\r\nContent-Length: 0\r\n\r\n`,
    ),
  );
  assert.ok(await waitFor(() => frames.filter((item) => item.kind === 2).length > 1));
  const receivePack = Buffer.concat(
    frames
      .filter((item) => item.kind === 2)
      .slice(1)
      .map((item) => item.data),
  ).toString('latin1');
  assert.match(receivePack, /X-TPI-Operation: DEADLINE\r\n/);
  assert.match(receivePack, new RegExp(`X-TPI-Deadline-Upload: ${uploadId}\r\n`));
  // The claim is consumed by that push: an ordinary push afterwards never carries it.
  const forwarded = frames.filter((item) => item.kind === 2).length;
  socket.write(
    Buffer.from(
      'POST /assessment/git/session/repo.git/git-receive-pack HTTP/1.1\r\nHost: example\r\nContent-Length: 0\r\n\r\n',
    ),
  );
  assert.ok(await waitFor(() => frames.filter((item) => item.kind === 2).length > forwarded));
  const ordinary = Buffer.concat(
    frames
      .filter((item) => item.kind === 2)
      .slice(-1)
      .map((item) => item.data),
  ).toString('latin1');
  assert.match(ordinary, /X-TPI-Operation: STUDENT\r\n/);
  assert.doesNotMatch(ordinary, /X-TPI-Deadline-Upload/);
});

for (const header of ['X-Assessment-Deadline-Upload', 'X-TPI-Deadline-Upload']) {
  test(`refuses a client-provided ${header} and forwards nothing`, async (t) => {
    const { child, socket, frames } = await startHelper();
    t.after(() => {
      socket.destroy();
      child.kill();
    });
    socket.write(
      Buffer.from(
        `POST /assessment/git/session/repo.git/git-receive-pack HTTP/1.1\r\nHost: example\r\n${header}: 0f8fad5b-d9cb-469f-a165-70867728950e\r\nContent-Length: 0\r\n\r\n`,
      ),
    );
    assert.ok(await waitFor(() => frames.some((item) => item.kind === 3 && item.id !== 0)));
    assert.equal(frames.filter((item) => item.kind === 2).length, 0);
    assert.equal(child.exitCode, null);
  });
}

for (const trigger of ['AUTO_PERIODIC', 'STUDENT', 'SUBMIT']) {
  test(`stamps an armed ${trigger} push once and keeps the relay alive`, async (t) => {
    const { child, socket, frames } = await startHelper();
    t.after(() => {
      socket.destroy();
      child.kill();
    });
    const requestId = 'c'.repeat(36);
    const push = `POST /assessment/git/session/repo.git/git-receive-pack HTTP/1.1\r\nHost: example\r\nX-TPI-Submit-Id: ${requestId}\r\nContent-Length: 0\r\n\r\n`;
    child.stdin.write(frame(11, 0, Buffer.from(JSON.stringify({ trigger, requestId }))));
    socket.write(Buffer.from(push));
    assert.ok(await waitFor(() => frames.some((item) => item.kind === 2)));
    const sent = Buffer.concat(frames.filter((item) => item.kind === 2).map((item) => item.data));
    assert.match(
      sent.toString('latin1'),
      new RegExp(`X-TPI-Operation: ${trigger}\\r\\nX-TPI-Git-Relay: a{40}`),
    );
    assert.doesNotMatch(sent.toString('latin1'), /X-TPI-Submit-Id/);
    assert.equal(child.exitCode, null);
    // The armed id is single use: replaying it closes the connection and forwards nothing more.
    const forwarded = frames.filter((item) => item.kind === 2).length;
    socket.write(Buffer.from(push));
    assert.ok(await waitFor(() => frames.some((item) => item.kind === 3 && item.id !== 0)));
    assert.equal(frames.filter((item) => item.kind === 2).length, forwarded);
    assert.equal(child.exitCode, null);
  });
}

const BAD_TRIGGER_FRAMES = [
  ['an unknown trigger', JSON.stringify({ trigger: 'EVIL', requestId: 'd'.repeat(36) })],
  ['a lower-case trigger', JSON.stringify({ trigger: 'submit', requestId: 'd'.repeat(36) })],
  ['a missing trigger', JSON.stringify({ requestId: 'd'.repeat(36) })],
  [
    'a request id that is too short',
    JSON.stringify({ trigger: 'AUTO_PERIODIC', requestId: 'short' }),
  ],
  [
    'a request id with illegal characters',
    JSON.stringify({ trigger: 'STUDENT', requestId: `${'e'.repeat(15)}!` }),
  ],
  [
    'a deadline trigger without a claim',
    JSON.stringify({ trigger: 'DEADLINE', requestId: 'd'.repeat(36) }),
  ],
  [
    'a claim on a trigger that is not the final deadline push',
    JSON.stringify({
      trigger: 'SUBMIT',
      requestId: 'd'.repeat(36),
      deadlineUploadId: '0f8fad5b-d9cb-469f-a165-70867728950e',
    }),
  ],
  [
    'a deadline claim that is not a uuid',
    JSON.stringify({ trigger: 'DEADLINE', requestId: 'd'.repeat(36), deadlineUploadId: 'grant-1' }),
  ],
  ['a payload that is not JSON', 'not json'],
];
for (const [name, payload] of BAD_TRIGGER_FRAMES) {
  test(`exits with code 2 on ${name}`, async (t) => {
    const { child, socket } = await startHelper();
    t.after(() => {
      socket.destroy();
      child.kill();
    });
    const exited = new Promise((resolve) => {
      child.once('exit', (code) => resolve(code));
      setTimeout(() => resolve('still running'), 2000);
    });
    child.stdin.write(frame(11, 0, Buffer.from(payload)));
    assert.equal(await exited, 2);
  });
}

test('forwards chunked framing intact and rejects conflicting framing', async (t) => {
  const { child, socket, frames } = await startHelper();
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  socket.write('POST /git HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n4\r\ndata\r\n0\r\n\r\n');
  assert.ok(
    await waitFor(() =>
      Buffer.concat(frames.filter((item) => item.kind === 2).map((item) => item.data)).includes(
        Buffer.from('4\r\ndata\r\n0\r\n\r\n'),
      ),
    ),
  );
  socket.write(
    'POST /git HTTP/1.1\r\nContent-Length: 1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n',
  );
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 3)));
});

test('rejects malformed chunk delimiters', async (t) => {
  const { child, socket, frames } = await startHelper();
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  socket.write('POST /git HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n2\r\nnoXX');
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 3)));
});

test('rejects oversized Content-Length before forwarding the request', async (t) => {
  const { child, socket, frames } = await startHelper({ MAX_BODY: 8 });
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  socket.write('POST /git HTTP/1.1\r\nContent-Length: 9\r\n\r\n');
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 3)));
  assert.equal(
    frames.some((item) => item.kind === 2),
    false,
  );
});

test('bounds chunked body by declared chunks and aggregate size', async (t) => {
  const { child, socket, frames } = await startHelper({ MAX_BODY: 5 });
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  socket.write('POST /git HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n6\r\n123456\r\n');
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 3)));
  const forwarded = Buffer.concat(
    frames.filter((item) => item.kind === 2).map((item) => item.data),
  );
  assert.equal(forwarded.includes(Buffer.from('123456')), false);
});

test('bounds close-delimited request bodies', async (t) => {
  const { child, socket, frames } = await startHelper({ MAX_BODY: 5 });
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  socket.write('POST /git HTTP/1.1\r\nHost: example\r\n\r\n123456');
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 3)));
  assert.equal(
    frames.some((item) => item.kind === 2),
    false,
  );
});

test('closes incomplete headers and slow request input at the hard deadline', async (t) => {
  const { child, socket, frames } = await startHelper({ TIMEOUT_MS: 120 });
  t.after(() => {
    socket.destroy();
    child.kill();
  });
  socket.write('POST /git HTTP/1.1\r\nHost: example\r\n');
  await new Promise((resolve) => setTimeout(resolve, 70));
  socket.write('X-Slow: byte\r\n');
  assert.ok(await waitFor(() => frames.some((item) => item.kind === 3)));
  assert.equal(
    frames.some((item) => item.kind === 2),
    false,
  );
});
