import assert from 'node:assert/strict';
import { createServer as createHttpServer } from 'node:http';
import { createRequire } from 'node:module';
import { once } from 'node:events';
import { after, before, test } from 'node:test';
import { gzipSync } from 'node:zlib';
import { createServer } from 'vite';

const require = createRequire(import.meta.url);
const { createGatewayProxy, localUploadUrl, rewriteUpload } = require('./gateway-upload-proxy.cjs');
const origin = 'https://gateway.example.test';
const signedPath = '/_s3/course-materials/a%2Fb.html?X-Amz-Signature=fake%2Bsignature&x=1&x=2';

for (const value of [
  'https://other.example.test' + signedPath,
  origin + '.evil.test' + signedPath,
  'http://gateway.example.test' + signedPath,
  origin + '/other/file',
  origin + '/_s3evil/file',
  origin + signedPath + '#fragment',
  'https://user:password@gateway.example.test' + signedPath,
  '//gateway.example.test' + signedPath,
  signedPath,
  'invalid',
  null,
]) {
  test('keeps an unrelated or unsupported upload URL unchanged: ' + String(value), () => {
    assert.equal(localUploadUrl(value, origin), value);
  });
}

test('removes only the allowed origin, preserving the exact signed path and query', () => {
  assert.equal(localUploadUrl(origin + signedPath, origin), signedPath);
});

test('changes only upload.upload_url and preserves the wire response fields', () => {
  const body = {
    content: { id: 'local-fixture' },
    upload: {
      upload_url: origin + signedPath,
      content_type: 'text/html',
      expires_at: 'fixture',
    },
    other_url: origin + signedPath,
  };
  assert.deepEqual(rewriteUpload(body, origin), {
    ...body,
    upload: { ...body.upload, upload_url: signedPath },
  });
  assert.equal(body.upload.upload_url, origin + signedPath);
});

for (const body of [
  null,
  [],
  {},
  { upload: {} },
  { upload: { upload_url: 'https://other.test/file' } },
]) {
  test('does not invent fields for an unchanged response ' + JSON.stringify(body), () => {
    assert.equal(rewriteUpload(body, origin), body);
  });
}

for (const target of [
  'ftp://gateway.test',
  'https://user:password@gateway.test',
  'https://gateway.test/subpath',
  'https://gateway.test?x=1',
  'https://gateway.test#x',
]) {
  test('rejects a gateway target that is not a plain HTTP(S) origin: ' + target, () => {
    assert.throws(() => createGatewayProxy(target));
  });
}

let upstream;
let vite;
let gatewayOrigin;
let frontOrigin;
let receivedUpload;
const contentPath = '/api/course/course-cohorts/local-qa/contents';
before(async () => {
  upstream = createHttpServer(async (req, res) => {
    if (req.url.startsWith('/_s3/')) {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      receivedUpload = {
        path: req.url,
        method: req.method,
        headers: req.headers,
        body: Buffer.concat(chunks).toString(),
      };
      res.writeHead(204);
      res.end();
      return;
    }
    if (req.method === 'POST' && req.url.startsWith(contentPath)) {
      const mode = new URL(req.url, gatewayOrigin).searchParams.get('mode');
      if (mode === 'denied') {
        res.writeHead(403, { 'content-type': 'application/json' });
        res.end('{"code":"DENIED"}');
        return;
      }
      if (mode === 'malformed') {
        res.writeHead(201, { 'content-type': 'application/json' });
        res.end('not-json');
        return;
      }
      const body = JSON.stringify({
        content: { id: 'local-fixture' },
        upload: {
          upload_url: (mode === 'external' ? 'https://external.test' : gatewayOrigin) + signedPath,
          content_type: new URL(req.url, gatewayOrigin).searchParams.get('mime') || 'text/html',
          expires_at: 'fixture',
        },
      });
      res.writeHead(201, {
        'content-type': 'application/json',
        'set-cookie': ['qa=value; Domain=example.test; HttpOnly; Path=/'],
        ...(mode === 'gzip' ? { 'content-encoding': 'gzip' } : {}),
        etag: 'old-body',
      });
      res.end(mode === 'gzip' ? gzipSync(body) : body);
      return;
    }
    res.writeHead(200, { 'content-type': 'application/json' });
    res.end(JSON.stringify({ path: req.url }));
  });
  upstream.listen(0, '127.0.0.1');
  await once(upstream, 'listening');
  gatewayOrigin = 'http://127.0.0.1:' + upstream.address().port;
  vite = await createServer({
    configFile: false,
    appType: 'custom',
    logLevel: 'silent',
    optimizeDeps: { noDiscovery: true, include: [] },
    server: { host: '127.0.0.1', port: 0, proxy: createGatewayProxy(gatewayOrigin) },
  });
  await vite.listen();
  frontOrigin = 'http://127.0.0.1:' + vite.httpServer.address().port;
});
after(async () => {
  await vite?.close();
  if (upstream) {
    upstream.closeAllConnections();
    await new Promise(resolve => upstream.close(resolve));
  }
});

test('real Vite proxy supports local create -> signed PUT without session headers or path changes', async () => {
  const created = await fetch(frontOrigin + contentPath, { method: 'POST' });
  assert.equal(created.status, 201);
  assert.equal(created.headers.get('etag'), null);
  assert.doesNotMatch(created.headers.get('set-cookie'), /domain=/i);
  const body = await created.json();
  assert.equal(body.upload.upload_url, signedPath);
  const uploaded = await fetch(frontOrigin + body.upload.upload_url, {
    method: 'PUT',
    body: '<p>fixture</p>',
    headers: { 'content-type': 'text/html', cookie: 'session=fixture', authorization: 'fixture' },
  });
  assert.equal(uploaded.status, 204);
  assert.equal(receivedUpload.path, signedPath);
  assert.equal(receivedUpload.method, 'PUT');
  assert.equal(receivedUpload.body, '<p>fixture</p>');
  assert.equal(receivedUpload.headers.host, new URL(gatewayOrigin).host);
  assert.equal(receivedUpload.headers['content-type'], 'text/html');
  assert.equal(receivedUpload.headers['content-length'], '14');
  assert.equal(receivedUpload.headers.cookie, undefined);
  assert.equal(receivedUpload.headers.authorization, undefined);
});

test('rewrites compressed creation responses and removes obsolete encoding headers', async () => {
  const response = await fetch(frontOrigin + contentPath + '?mode=gzip', { method: 'POST' });
  assert.equal(response.headers.get('content-encoding'), null);
  assert.equal((await response.json()).upload.upload_url, signedPath);
});

test('passes through an external presigned URL unchanged', async () => {
  const response = await fetch(frontOrigin + contentPath + '?mode=external', { method: 'POST' });
  assert.equal((await response.json()).upload.upload_url, 'https://external.test' + signedPath);
  assert.equal(response.headers.get('etag'), 'old-body');
});

test('preserves backend failure status and body', async () => {
  const response = await fetch(frontOrigin + contentPath + '?mode=denied', { method: 'POST' });
  assert.equal(response.status, 403);
  assert.deepEqual(await response.json(), { code: 'DENIED' });
});

test('passes through malformed creation JSON without inventing a response', async () => {
  const response = await fetch(frontOrigin + contentPath + '?mode=malformed', { method: 'POST' });
  assert.equal(response.status, 201);
  assert.equal(await response.text(), 'not-json');
});

test('keeps GET content lists and unrelated API requests on their normal path', async () => {
  for (const path of [contentPath, '/api/roadmap/courses/local-qa', '/api/users/me']) {
    const response = await fetch(frontOrigin + path);
    assert.deepEqual(await response.json(), { path });
  }
});

for (const mime of ['application/pdf', 'text/markdown', 'text/html']) {
  test('uploads the signed media type and UTF-8 bytes for ' + mime, async () => {
    const created = await fetch(frontOrigin + contentPath + '?mime=' + encodeURIComponent(mime), {
      method: 'POST',
    });
    const body = await created.json();
    const bytes = Buffer.from('Fixture local: programación');
    const response = await fetch(frontOrigin + body.upload.upload_url, {
      method: 'PUT',
      body: bytes,
      headers: { 'content-type': body.upload.content_type },
    });
    assert.equal(response.status, 204);
    assert.equal(receivedUpload.headers['content-type'], mime);
    assert.equal(receivedUpload.headers['content-length'], String(bytes.length));
    assert.equal(receivedUpload.body, bytes.toString());
  });
}
