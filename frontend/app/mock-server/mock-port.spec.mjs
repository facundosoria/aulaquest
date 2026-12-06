import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import { createServer } from 'node:net';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

import { DEFAULT_MOCK_PORT, resolveMockPort } from './mock-port.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);
const PROXY_CONFIG = path.join(__dirname, '..', 'proxy.conf.practical-mock.cjs');
const PORT_NAMES = ['MOCK_SERVER_PORT', 'MOCK_AUTH_PORT'];

/**
 * Every case the server and the dev-server proxy must agree on: default, each name alone, both
 * together (MOCK_SERVER_PORT wins), an empty value and a non-numeric one (both fall back).
 * @type {ReadonlyArray<[Record<string, string>, number]>}
 */
const PORT_CASES = [
  [{}, DEFAULT_MOCK_PORT],
  [{ MOCK_SERVER_PORT: '8302' }, 8302],
  [{ MOCK_AUTH_PORT: '8303' }, 8303],
  [{ MOCK_SERVER_PORT: '8302', MOCK_AUTH_PORT: '8303' }, 8302],
  [{ MOCK_SERVER_PORT: '' }, DEFAULT_MOCK_PORT],
  [{ MOCK_AUTH_PORT: '' }, DEFAULT_MOCK_PORT],
  [{ MOCK_SERVER_PORT: 'not-a-port' }, DEFAULT_MOCK_PORT],
  [{ MOCK_AUTH_PORT: 'not-a-port' }, DEFAULT_MOCK_PORT],
];

test('resolveMockPort accepts both preview env names, preferring MOCK_SERVER_PORT', () => {
  assert.equal(DEFAULT_MOCK_PORT, 8001);
  for (const [env, expected] of PORT_CASES) {
    assert.equal(resolveMockPort(env), expected, JSON.stringify(env));
  }
});

/**
 * Port the Angular dev-server proxy profile targets for an environment. The profile reads the
 * environment when it is loaded, so each case clears the require cache and restores `process.env`.
 * @param env the two names to set; every other name is deleted first
 * @returns the port of the target URL, or the empty string when it has none
 */
function proxyTargetPort(env) {
  const saved = PORT_NAMES.map(name => [name, process.env[name]]);
  for (const name of PORT_NAMES) delete process.env[name];
  Object.assign(process.env, env);
  try {
    delete require.cache[require.resolve(PROXY_CONFIG)];
    const config = require(PROXY_CONFIG);
    return new URL(config['/api'].target).port;
  } finally {
    for (const [name, value] of saved) {
      if (value === undefined) delete process.env[name];
      else process.env[name] = value;
    }
    delete require.cache[require.resolve(PROXY_CONFIG)];
  }
}

test('the dev-server proxy resolves the mock port exactly like the resolver', () => {
  for (const [env, expected] of PORT_CASES) {
    const target = proxyTargetPort(env);
    assert.equal(target, String(expected), `proxy target port for ${JSON.stringify(env)}`);
    assert.equal(
      Number(target),
      resolveMockPort(env),
      `same port as the mock for ${JSON.stringify(env)}`,
    );
  }
});

/** A port nothing listens on right now, so the spawned mock never collides with a preview. */
function freePort() {
  return new Promise((resolve, reject) => {
    const probe = createServer();
    probe.once('error', reject);
    probe.listen(0, '127.0.0.1', () => {
      const address = probe.address();
      probe.close(() => resolve(address.port));
    });
  });
}

/**
 * Starts the real mock server with one env name and waits for its `running at` line, so the port
 * the process actually listened on is the assertion (not the expression read back).
 * @param env extra environment of the child
 * @returns the listening port and the child process
 */
function startMock(env) {
  const child = spawn(process.execPath, [path.join(__dirname, 'server.mjs')], {
    env: { ...process.env, PRACTICAL_LAUNCH_MOCK: '1', ...env },
    stdio: ['ignore', 'pipe', 'ignore'],
  });
  const port = new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('the mock did not start in 15 s')), 15_000);
    child.stdout.setEncoding('utf8');
    child.stdout.on('data', chunk => {
      // The server starts a community sidecar on port 8102 before the users mock.
      const match = /Dummy users mock server running at http:\/\/localhost:(\d+)/.exec(chunk);
      if (match) {
        clearTimeout(timer);
        resolve(Number(match[1]));
      }
    });
    child.once('exit', code => {
      clearTimeout(timer);
      reject(new Error(`the mock exited with ${code} before listening`));
    });
  });
  return { child, port };
}

test('the mock server honours both preview env names', async () => {
  for (const name of ['MOCK_SERVER_PORT', 'MOCK_AUTH_PORT']) {
    const wanted = await freePort();
    const { child, port } = startMock({ [name]: String(wanted) });
    try {
      assert.equal(await port, wanted, `${name} is honoured`);
      const terms = await fetch(`http://127.0.0.1:${wanted}/api/users/public/legal/terms`);
      assert.equal(terms.status, 200, `${name} serves the mock API on its port`);
    } finally {
      child.kill();
    }
  }
});
