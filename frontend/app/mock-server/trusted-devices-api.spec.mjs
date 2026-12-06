import assert from 'node:assert/strict';
import { test } from 'node:test';
import cookieParser from 'cookie-parser';
import express from 'express';

import { cookieNameFor, registerTrustedDevicesMock } from './trusted-devices-api.mjs';

const ANA = { id: 'u-ana' };
const BEA = { id: 'u-bea' };
const USERS = { ana: ANA, bea: BEA };

/** A tiny app: `x-user` picks the signed-in user, and two routes exercise the login hooks. */
async function start(maxDevices = 5) {
  const app = express();
  app.use(express.json());
  app.use(cookieParser());
  const requireSession = (req, res) => {
    const user = USERS[req.get('x-user')];
    if (!user) res.status(401).json({ type: 'not-authenticated' });
    return user ?? null;
  };
  const sendProblem = (res, status, slug) => res.status(status).json({ type: `x/${slug}`, status });
  const hooks = registerTrustedDevicesMock(app, { requireSession, sendProblem, maxDevices });
  app.post('/login', (req, res) => {
    const user = USERS[req.body.user];
    res.json({
      skipped: !req.body.force && hooks.tryConsume(req, res, user),
      allowed: hooks.rememberAllowed(),
    });
  });
  app.post('/verify', (req, res) => {
    const user = USERS[req.body.user];
    res.json({ trusted: hooks.register(req, res, user, { recovery: req.body.recovery === true }) });
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const jar = new Map();

  /** Calls the app with a cookie jar that honours Path, Max-Age=0 and name. */
  async function call(path, { method = 'GET', body, user } = {}) {
    const headers = { 'content-type': 'application/json' };
    if (user) headers['x-user'] = user;
    if (jar.size) headers.cookie = [...jar].map(([name, value]) => `${name}=${value}`).join('; ');
    const response = await fetch(`${base}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    const setCookies = response.headers.getSetCookie();
    for (const line of setCookies) {
      const [pair] = line.split(';');
      const [name, value] = pair.split('=');
      if (/expires=Thu, 01 Jan 1970/i.test(line) || value === '') jar.delete(name);
      else jar.set(name, value);
    }
    const text = await response.text();
    return { status: response.status, json: text ? JSON.parse(text) : null, setCookies };
  }
  return { call, jar, close: () => server.close() };
}

test('the cookie is HttpOnly, Strict and scoped to /api/users/, one per user', async () => {
  const { call, jar, close } = await start();
  try {
    const verify = await call('/verify', { method: 'POST', body: { user: 'ana' } });
    assert.equal(verify.json.trusted, true);
    const line = verify.setCookies[0];
    assert.ok(line.startsWith(`${cookieNameFor(ANA.id)}=`));
    assert.match(line, /Path=\/api\/users\//);
    assert.match(line, /HttpOnly/);
    assert.match(line, /SameSite=Strict/);

    await call('/verify', { method: 'POST', body: { user: 'bea' } });
    assert.deepEqual([...jar.keys()].sort(), [cookieNameFor(ANA.id), cookieNameFor(BEA.id)].sort());
    assert.notEqual(cookieNameFor(ANA.id), cookieNameFor(BEA.id));
  } finally {
    close();
  }
});

test('a trusted browser skips the code, rotates the token and keeps one device', async () => {
  const { call, jar, close } = await start();
  try {
    await call('/verify', { method: 'POST', body: { user: 'ana' } });
    const before = jar.get(cookieNameFor(ANA.id));

    const login = await call('/login', { method: 'POST', body: { user: 'ana' } });

    assert.equal(login.json.skipped, true);
    assert.notEqual(jar.get(cookieNameFor(ANA.id)), before);
    const list = await call('/api/users/auth/trusted-devices', { user: 'ana' });
    assert.equal(list.json.items.length, 1);
    assert.equal(list.json.items[0].current, true);
  } finally {
    close();
  }
});

test('force_challenge ignores the cookie and leaves it alone', async () => {
  const { call, jar, close } = await start();
  try {
    await call('/verify', { method: 'POST', body: { user: 'ana' } });
    const before = jar.get(cookieNameFor(ANA.id));

    const login = await call('/login', { method: 'POST', body: { user: 'ana', force: true } });

    assert.equal(login.json.skipped, false);
    assert.equal(jar.get(cookieNameFor(ANA.id)), before);
  } finally {
    close();
  }
});

test('the cookie of one user never signs in another', async () => {
  const { call, close } = await start();
  try {
    await call('/verify', { method: 'POST', body: { user: 'ana' } });

    const login = await call('/login', { method: 'POST', body: { user: 'bea' } });

    assert.equal(login.json.skipped, false);
  } finally {
    close();
  }
});

test('a malformed cookie is ignored and cleared', async () => {
  const { call, jar, close } = await start();
  try {
    jar.set(cookieNameFor(ANA.id), 'not-a-token');

    const login = await call('/login', { method: 'POST', body: { user: 'ana' } });

    assert.equal(login.json.skipped, false);
    assert.equal(jar.has(cookieNameFor(ANA.id)), false);
  } finally {
    close();
  }
});

test('lists need a session, and a missing device answers 404 trusted-device-not-found', async () => {
  const { call, close } = await start();
  try {
    assert.equal((await call('/api/users/auth/trusted-devices')).status, 401);
    const missing = await call('/api/users/auth/trusted-devices/nope', {
      method: 'DELETE',
      user: 'ana',
    });
    assert.equal(missing.status, 404);
    assert.match(missing.json.type, /trusted-device-not-found$/);
  } finally {
    close();
  }
});

test('revoking one device removes it and its cookie, and the next login asks for the code', async () => {
  const { call, jar, close } = await start();
  try {
    await call('/verify', { method: 'POST', body: { user: 'ana' } });
    const list = await call('/api/users/auth/trusted-devices', { user: 'ana' });

    const removed = await call(`/api/users/auth/trusted-devices/${list.json.items[0].id}`, {
      method: 'DELETE',
      user: 'ana',
    });

    assert.equal(removed.status, 204);
    assert.equal(jar.has(cookieNameFor(ANA.id)), false);
    assert.equal(
      (await call('/login', { method: 'POST', body: { user: 'ana' } })).json.skipped,
      false,
    );
  } finally {
    close();
  }
});

test('revoke all is idempotent and one user cannot touch the devices of another', async () => {
  const { call, close } = await start();
  try {
    await call('/verify', { method: 'POST', body: { user: 'ana' } });
    await call('/verify', { method: 'POST', body: { user: 'bea' } });

    assert.equal(
      (await call('/api/users/auth/trusted-devices', { method: 'DELETE', user: 'ana' })).status,
      204,
    );
    assert.equal(
      (await call('/api/users/auth/trusted-devices', { method: 'DELETE', user: 'ana' })).status,
      204,
    );

    const ana = await call('/api/users/auth/trusted-devices', { user: 'ana' });
    const bea = await call('/api/users/auth/trusted-devices', { user: 'bea' });
    assert.equal(ana.json.items.length, 0);
    assert.equal(bea.json.items.length, 1);
  } finally {
    close();
  }
});

test('the limit keeps the most recently used devices and reports what it trimmed', async () => {
  const { call, jar, close } = await start(5);
  try {
    const ids = [];
    for (let i = 0; i < 3; i++) {
      jar.clear(); // a different browser each time
      await call('/verify', { method: 'POST', body: { user: 'ana' } });
      await new Promise(resolve => setTimeout(resolve, 5));
      const list = await call('/api/users/auth/trusted-devices', { user: 'ana' });
      ids.push(list.json.items.find(item => item.current).id);
    }

    await call('/api/users/__mock/trusted-devices/max', { method: 'PUT', body: { value: 2 } });
    const list = await call('/api/users/auth/trusted-devices', { user: 'ana' });

    assert.equal(list.json.max_devices, 2);
    assert.equal(list.json.trimmed, 1);
    assert.deepEqual(
      list.json.items.map(item => item.id),
      [ids[2], ids[1]],
    );
    const again = await call('/api/users/auth/trusted-devices', { user: 'ana' });
    assert.equal(again.json.trimmed, 0);
  } finally {
    close();
  }
});

test('with the function off nothing is offered, remembered or honoured', async () => {
  const { call, close } = await start(0);
  try {
    assert.equal(
      (await call('/verify', { method: 'POST', body: { user: 'ana' } })).json.trusted,
      false,
    );
    const login = await call('/login', { method: 'POST', body: { user: 'ana' } });
    assert.equal(login.json.allowed, false);
    assert.equal(login.json.skipped, false);
    const list = await call('/api/users/auth/trusted-devices', { user: 'ana' });
    assert.equal(list.json.max_devices, 0);
    assert.equal(list.json.items.length, 0);
  } finally {
    close();
  }
});

test('a recovery code never remembers the device', async () => {
  const { call, close } = await start();
  try {
    const verify = await call('/verify', { method: 'POST', body: { user: 'ana', recovery: true } });
    assert.equal(verify.json.trusted, false);
  } finally {
    close();
  }
});

test('the maximum only accepts integers from 0 to 10', async () => {
  const { call, close } = await start();
  try {
    for (const value of [-1, 11, 2.5, 'x']) {
      const response = await call('/api/users/__mock/trusted-devices/max', {
        method: 'PUT',
        body: { value },
      });
      assert.equal(response.status, 400);
    }
    const ok = await call('/api/users/__mock/trusted-devices/max', {
      method: 'PUT',
      body: { value: 10 },
    });
    assert.equal(ok.json.max_devices, 10);
  } finally {
    close();
  }
});

test('renaming trims, clears on blank or null, and keeps the item shape', async () => {
  const { call, close } = await start();
  try {
    await call('/verify', { method: 'POST', body: { user: 'ana' } });
    const id = (await call('/api/users/auth/trusted-devices', { user: 'ana' })).json.items[0].id;
    const url = `/api/users/auth/trusted-devices/${id}`;

    const named = await call(url, {
      method: 'PATCH',
      user: 'ana',
      body: { name: '  Notebook de casa  ' },
    });
    assert.equal(named.status, 200);
    assert.equal(named.json.name, 'Notebook de casa');
    assert.equal(named.json.current, true);
    assert.equal(named.json.id, id);
    const list = await call('/api/users/auth/trusted-devices', { user: 'ana' });
    assert.equal(list.json.items[0].name, 'Notebook de casa');

    for (const name of ['   ', '', null]) {
      await call(url, { method: 'PATCH', user: 'ana', body: { name: 'x' } });
      const cleared = await call(url, { method: 'PATCH', user: 'ana', body: { name } });
      assert.equal(cleared.json.name, null);
    }
  } finally {
    close();
  }
});

test('renaming rejects long names and control characters, and 404s for unknown or foreign ids', async () => {
  const { call, close } = await start();
  try {
    await call('/verify', { method: 'POST', body: { user: 'ana' } });
    const id = (await call('/api/users/auth/trusted-devices', { user: 'ana' })).json.items[0].id;
    const url = `/api/users/auth/trusted-devices/${id}`;

    assert.equal(
      (await call(url, { method: 'PATCH', user: 'ana', body: { name: 'a'.repeat(41) } })).status,
      400,
    );
    assert.equal(
      (await call(url, { method: 'PATCH', user: 'ana', body: { name: 'a'.repeat(40) } })).status,
      200,
    );
    assert.equal(
      (await call(url, { method: 'PATCH', user: 'ana', body: { name: 'a\u0007b' } })).status,
      400,
    );
    assert.equal(
      (await call(url, { method: 'PATCH', user: 'bea', body: { name: 'x' } })).status,
      404,
    );
    const missing = await call('/api/users/auth/trusted-devices/nope', {
      method: 'PATCH',
      user: 'ana',
      body: { name: 'x' },
    });
    assert.equal(missing.status, 404);
    assert.equal((await call(url, { method: 'PATCH', body: { name: 'x' } })).status, 401);
  } finally {
    close();
  }
});
