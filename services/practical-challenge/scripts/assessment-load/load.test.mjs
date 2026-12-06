import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createPublicKey, generateKeyPairSync, verify } from 'node:crypto';
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { spawnSync } from 'node:child_process';
import { createServer } from 'node:http';
import { once } from 'node:events';
import { join, resolve } from 'node:path';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { GENESIS, MAX_BODY, canonical, sha256, hashJson, eventHash, buildBatch, verifyReceipt } from './protocol.mjs';
import { prepare, safeOrigin, postBatch } from './safety.mjs';
import { run, schedule, percentiles, rampOffset, random } from './runner.mjs';
import { main } from './cli.mjs';

function fixture(count = 1) {
  const env = {};
  const sessions = Array.from({ length: count }, (_, index) => {
    const { privateKey, publicKey } = generateKeyPairSync('ed25519');
    env[`TOKEN_${index}`] = `synthetic-token-${index}`;
    env[`KEY_${index}`] = privateKey.export({ type: 'pkcs8', format: 'pem' });
    return { session_id: `00000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
      key_id: `fixture-${index}`, public_key_spki_base64: publicKey.export({ type: 'spki', format: 'der' }).toString('base64'),
      token_env: `TOKEN_${index}`, private_key_env: `KEY_${index}` };
  });
  return { env, manifest: { version: 1, isolation: 'local-isolated', base_url: 'http://127.0.0.1:8095',
    run_id: '00000000-0000-4000-8000-000000000999', seed: 42, sessions } };
}

function receipt(batch) {
  const server_ts = '2026-10-14T12:00:00.120Z';
  return { batch_id: batch.batch_id, session_id: batch.session_id,
    accepted_first_seq: batch.first_seq, accepted_last_seq: batch.last_seq,
    next_expected_seq: batch.last_seq + 1, server_ts,
    server_hash: sha256(batch.prev_receipt_hash + batch.batch_hash + server_ts),
    verdicts: [], session_state: 'ACTIVE', heartbeat_interval_sec: 10, skew_ms: -123 };
}

function simulation(count = 1, changes = {}) {
  const { manifest, env } = fixture(count);
  const prepared = prepare(manifest, env);
  Object.assign(prepared.config, { duration_ms: 40, rate: 60_000, ramp_step_ms: 0 }, changes);
  let time = Date.parse('2026-10-14T12:00:00.000Z');
  const stored = new Map();
  const heads = new Map();
  const inFlight = new Set();
  const seen = [];
  let overlap = false;
  const dependencies = {
    now: () => time,
    sleep: async (ms, signal) => { signal.throwIfAborted(); time += ms; },
    post: async (_, session, body) => {
      assert.equal(inFlight.has(session.session_id), false, 'per-session requests are serial');
      inFlight.add(session.session_id);
      overlap ||= inFlight.size > 1;
      await Promise.resolve();
      const batch = JSON.parse(body);
      assert.ok(verify(null, Buffer.from(batch.batch_hash, 'hex'), createPublicKey(session.privateKey),
        Buffer.from(batch.signature, 'base64')));
      assert.equal(batch.batch_hash, hashJson({ sessionId: batch.session_id, batchId: batch.batch_id,
        eventHashes: batch.events.map(event => event.hash), prevReceiptHash: batch.prev_receipt_hash }));
      let previous = batch.events[0].prev_hash;
      for (const event of batch.events) {
        assert.equal(event.prev_hash, previous);
        assert.equal(event.payload_hash, hashJson(event.payload));
        assert.equal(event.hash, eventHash(event));
        previous = event.hash;
      }
      seen.push(body);
      if (!stored.has(batch.batch_id)) {
        const head = heads.get(session.session_id) ?? { seq: 0, event_hash: GENESIS, receipt_hash: GENESIS };
        assert.equal(batch.first_seq, head.seq + 1);
        assert.equal(batch.events[0].prev_hash, head.event_hash);
        assert.equal(batch.prev_receipt_hash, head.receipt_hash);
        heads.set(session.session_id, { seq: batch.last_seq, event_hash: batch.events.at(-1).hash,
          receipt_hash: receipt(batch).server_hash });
        stored.set(batch.batch_id, batch);
      } else assert.deepEqual(batch, stored.get(batch.batch_id));
      inFlight.delete(session.session_id);
      return { status: 200, json: async () => receipt(batch) };
    },
    accounting: async () => ({ client_events: [...stored.values()].reduce((sum, batch) => sum + batch.events.length, 0),
      batches: stored.size, duplicate_event_ids: 0, duplicate_sequences: 0 }),
  };
  return { prepared, dependencies, seen, stored, overlap: () => overlap, advance: ms => { time += ms; } };
}

test('JCS matches shared Java/desktop event and Ed25519 batch vectors', async () => {
  const vector = JSON.parse(await readFile(new URL('../../src/test/resources/assessment-contract/client-event-v1.json', import.meta.url)));
  const input = vector.input;
  assert.equal(canonical(input.payload), vector.expected.canonicalPayload);
  assert.equal(hashJson(input.payload), vector.expected.payloadHash);
  assert.equal(eventHash({ session_id: input.sessionId, stream: 'CLIENT', seq: input.seq,
    client_ts: input.clientTs, type: input.type, type_version: input.typeVersion,
    payload_hash: vector.expected.payloadHash, prev_hash: GENESIS, source: input.source }), vector.expected.eventHash);
  const batch = JSON.parse(await readFile(new URL('../../src/test/resources/assessment-contract/assessment-batch-v1.json', import.meta.url)));
  assert.equal(canonical(batch.batch), batch.expected.canonicalBatchHashInput);
  assert.equal(hashJson(batch.batch), batch.expected.batchHash);
  assert.ok(verify(null, Buffer.from(batch.expected.batchHash, 'hex'), {
    key: Buffer.from(batch.expected.publicKeySpkiBase64, 'base64'), format: 'der', type: 'spki',
  }, Buffer.from(batch.expected.signatureBase64, 'base64')));
});

test('JCS preserves UTF-16 ordering, escapes and RFC8785 Appendix B binary64 examples', () => {
  assert.equal(canonical({ '2': true, '10': null, '\u{1f600}': '😀', '\ue000': '\n\r\t\b\f\u0000"\\' }),
    '{"10":null,"2":true,"😀":"😀","":"\\n\\r\\t\\b\\f\\u0000\\\"\\\\"}');
  const vectors = [ ['0000000000000000', '0'], ['8000000000000000', '0'],
    ['0000000000000001', '5e-324'], ['8000000000000001', '-5e-324'],
    ['7fefffffffffffff', '1.7976931348623157e+308'], ['ffefffffffffffff', '-1.7976931348623157e+308'],
    ['4340000000000000', '9007199254740992'], ['c340000000000000', '-9007199254740992'],
    ['4430000000000000', '295147905179352830000'], ['44b52d02c7e14af5', '9.999999999999997e+22'],
    ['44b52d02c7e14af6', '1e+23'], ['44b52d02c7e14af7', '1.0000000000000001e+23'],
    ['444b1ae4d6e2ef4e', '999999999999999700000'], ['444b1ae4d6e2ef4f', '999999999999999900000'],
    ['444b1ae4d6e2ef50', '1e+21'], ['3eb0c6f7a0b5ed8c', '9.999999999999997e-7'],
    ['3eb0c6f7a0b5ed8d', '0.000001'], ['41b3de4355555553', '333333333.3333332'],
    ['41b3de4355555554', '333333333.33333325'], ['41b3de4355555555', '333333333.3333333'],
    ['41b3de4355555556', '333333333.3333334'], ['41b3de4355555557', '333333333.33333343'],
    ['becbf647612f3696', '-0.0000033333333333333333'], ['43143ff3c1cb0959', '1424953923781206.2'] ];
  for (const [bits, expected] of vectors) assert.equal(canonical(Buffer.from(bits, 'hex').readDoubleBE()), expected);
  assert.equal(canonical([true, null, false, 1]), '[true,null,false,1]');
  for (const value of [NaN, Infinity, -Infinity, undefined, 1n, new Date(), Object.create(null),
    '\ud800', '\udc00', { '\ud800': 1 }, [undefined], new Array(1)]) assert.throws(() => canonical(value));
  const cycle = {}; cycle.self = cycle;
  assert.throws(() => canonical(cycle), /depth/);
});

test('signed batches enforce bounds and receipts including exact .000Z and .120Z timestamp bytes', () => {
  const { prepared } = simulation();
  const session = prepared.sessions[0];
  const options = { session, head: { seq: 0, event_hash: GENESIS, receipt_hash: GENESIS }, size: 500,
    contentBytes: 512, timestamp: '2026-10-14T12:00:00.000Z', runId: prepared.config.run_id,
    seed: 42, privateKey: session.privateKey, nearLimit: true };
  const { batch, body } = buildBatch(options);
  assert.ok(Buffer.byteLength(body) <= MAX_BODY && Buffer.byteLength(body) > MAX_BODY - 2048);
  assert.equal(body, buildBatch(options).body, 'same key/seed/time/heads produce identical signed bytes');
  assert.ok(verifyReceipt(receipt(batch), batch));
  const zero = receipt(batch); zero.server_ts = '2026-10-14T12:00:00.000Z';
  zero.server_hash = sha256(batch.prev_receipt_hash + batch.batch_hash + zero.server_ts);
  assert.ok(verifyReceipt(zero, batch));
  for (const [key, value] of Object.entries({ batch_id: 'wrong', session_id: 'wrong', accepted_first_seq: 0,
    accepted_last_seq: 0, next_expected_seq: 0, server_hash: GENESIS, server_ts: 'invalid', session_state: 'ENDED',
    verdicts: [{ code: 'GAP' }], heartbeat_interval_sec: 0, skew_ms: Infinity })) {
    assert.throws(() => verifyReceipt({ ...receipt(batch), [key]: value }, batch));
  }
  for (const size of [0, 501, 1.5]) assert.throws(() => buildBatch({ ...options, size }));
  assert.throws(() => buildBatch({ ...options, head: { ...options.head, seq: Number.MAX_SAFE_INTEGER } }));
  assert.throws(() => buildBatch({ ...options, nearLimit: false, contentBytes: 3000 }), /limits/);
  assert.throws(() => buildBatch({ ...options, size: 1, nearLimit: false, contentBytes: 270_000 }), /limits/);
});

test('target policy rejects nonlocal, spoofing, redirects, credentials and shared host', () => {
  assert.equal(safeOrigin('http://127.0.0.1:8095'), 'http://127.0.0.1:8095');
  assert.equal(safeOrigin('http://[::1]:8095'), 'http://[::1]:8095');
  assert.equal(safeOrigin('https://lab.example', ['https://lab.example']), 'https://lab.example');
  assert.throws(() => safeOrigin('https://example.com'));
  for (const url of ['http://lab.example', 'http://localhost',
    'https://u:p@127.0.0.1', 'http://127.0.0.1/path', 'http://127.0.0.1?q=x',
    'http://127.0.0.1#x', 'ftp://127.0.0.1', 'https://server_facu', 'https://server-facu.example',
    'https://192.0.2.20']) {
    assert.throws(() => safeOrigin(url, [new URL(url).origin]));
  }
});

test('manifest validates all fields and distinct pinned per-session keys; secrets stay in memory', () => {
  const { manifest, env } = fixture(2);
  assert.equal(prepare(manifest, env).sessions.length, 2);
  const reject = changed => assert.throws(() => prepare(changed, env));
  for (const change of [{ version: 2 }, { isolation: 'shared' }, { run_id: 'bad' }, { seed: -1 },
    { duration_minutes: 121 }, { duration_minutes: 0 }, { ramp_step_seconds: -1 }, { content_bytes: 1001 },
    { rate: 20 }, { readers: 1 }, { tabs: 2 }, { bursts: 'yes' }, { headers: { 'X-User-Id': '1' } },
    { sessions: [] }, { sessions: Array(151).fill(manifest.sessions[0]) }]) reject({ ...manifest, ...change });
  reject(null);
  reject({ ...manifest, sessions: [manifest.sessions[0], manifest.sessions[0]] });
  for (const change of [{ session_id: 'bad' }, { key_id: '' }, { token_env: 'unknown' },
    { private_key_env: 'MISSING' }, { public_key_spki_base64: 'bad' }, { token: 'forbidden' }]) {
    reject({ ...manifest, sessions: [{ ...manifest.sessions[0], ...change }] });
  }
  const repeatedKey = { ...manifest.sessions[1], private_key_env: 'KEY_0',
    public_key_spki_base64: manifest.sessions[0].public_key_spki_base64 };
  reject({ ...manifest, sessions: [manifest.sessions[0], repeatedKey] });
  assert.throws(() => prepare(manifest, { ...env, TOKEN_0: 'bad\ncredential' }));
  assert.throws(() => prepare(manifest, { ...env, KEY_0: 'not PEM' }));
  const selected = prepare({ ...manifest, duration_minutes: 1, rate: 60, ramp_step_seconds: 0,
    content_bytes: 0, bursts: true, readers: 30, tabs: 3 }, env);
  assert.equal(selected.config.duration_ms, 60_000);
  const remote = { ...manifest, base_url: 'https://isolated.example' };
  assert.equal(prepare(remote, { ...env, ASSESSMENT_LOAD_ISOLATED_ORIGINS: '["https://isolated.example"]' }).config.base_url,
    'https://isolated.example');
});

test('actual local HTTP transport sends bearer and snake_case body, never gateway identity, and rejects redirect', async t => {
  let redirect = false;
  const server = createServer(async (request, response) => {
    for await (const _ of request) { /* Drain the fixture request. */ }
    assert.equal(request.headers.authorization, 'Bearer synthetic-token');
    assert.equal(request.headers['content-type'], 'application/json');
    assert.equal(request.headers['x-user-id'], undefined);
    assert.equal(request.url, '/api/practical-challenge/assessment/sessions/test/batches');
    response.writeHead(redirect ? 302 : 200, redirect ? { location: 'https://example.com' } : {});
    response.end('{}');
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => { server.closeAllConnections(); server.close(); });
  const config = { base_url: `http://127.0.0.1:${server.address().port}` };
  assert.equal((await postBatch(config, { session_id: 'test', token: 'synthetic-token' }, '{}')).status, 200);
  redirect = true;
  await assert.rejects(postBatch(config, { session_id: 'test', token: 'synthetic-token' }, '{}'));
});

test('fixed-seed scheduler covers 2h rates, 3.24 distribution, bursts and ramp 25/50/100/150', () => {
  assert.deepEqual([0, 24, 25, 49, 50, 99, 100, 149].map(index => rampOffset(index, 1000)),
    [0, 0, 1000, 1000, 2000, 2000, 3000, 3000]);
  for (const rate of [15, 30, 60]) {
    const config = { seed: 42, duration_ms: 7_200_000, rate, ramp_step_ms: 60_000, bursts: true };
    const items = [...schedule(config, 149, 150)];
    assert.deepEqual(items, [...schedule(config, 149, 150)]);
    assert.equal(items.reduce((sum, item) => sum + item.size, 0), 120 * rate + 551);
    assert.deepEqual(items.filter(item => item.burst).map(item => item.size), [1, 50, 500]);
    assert.deepEqual(items.filter(item => item.burst), [...schedule(config, 0, 150)].filter(item => item.burst));
    const regular = items.filter(item => !item.burst);
    const average = regular.reduce((sum, item) => sum + item.size, 0) / regular.length;
    assert.ok(average > 3.18 && average < 3.30);
    assert.equal(items.at(-1).at, 7_380_000);
  }
  assert.equal([...schedule({ seed: 0, duration_ms: 1, rate: 1, ramp_step_ms: 0, bursts: false }, 0, 1)].length, 0);
  assert.deepEqual(percentiles([]), { count: 0, p95_ms: null, p99_ms: null, max_ms: null });
  assert.deepEqual(percentiles([4, 2, 3, 1]), { count: 4, p95_ms: 4, p99_ms: 4, max_ms: 4 });
  const a = random(42), b = random(42);
  assert.equal(a(), b());
});

test('serial per-session ingestion overlaps sessions, verifies real signatures and exact replay accounting', async () => {
  const sim = simulation(2);
  const result = await run(sim.prepared, sim.dependencies);
  assert.equal(result.stopped, false);
  assert.ok(sim.overlap());
  assert.equal(result.generated_events, 80);
  assert.equal(result.acknowledged_events, 80);
  assert.equal(result.gates.storage_accounting, 'PASS');
  assert.ok(result.exact_replays >= 2);
  assert.equal(result.requests, result.acknowledged_batches + result.exact_replays);
  assert.equal(result.acceptance, 'NOT_ESTABLISHED');
  const text = JSON.stringify(result);
  for (const secret of ['synthetic-token', 'PRIVATE KEY', 'session_id', 'base_url', 'synthetic/File']) {
    assert.equal(text.includes(secret), false);
  }
});

test('post-commit response loss and partial JSON loss retry the exact same signed body', async () => {
  for (const mode of ['socket', 'json']) {
    const sim = simulation();
    const normal = sim.dependencies.post;
    let firstBody;
    let first = true;
    sim.dependencies.post = async (...args) => {
      const response = await normal(...args);
      if (first) {
        first = false; firstBody = args[2];
        if (mode === 'socket') throw new Error('Synthetic response loss after commit');
        return { status: 200, json: async () => { throw new Error('Partial response'); } };
      }
      if (firstBody) { assert.equal(args[2], firstBody); firstBody = undefined; }
      return response;
    };
    const result = await run(sim.prepared, sim.dependencies);
    assert.equal(result.stopped, false);
    assert.equal(result.retry_requests, 1);
    assert.equal(result.network_errors, 1);
    assert.equal(result.gates.storage_accounting, 'PASS');
  }
});

test('baseline accounting time does not shift the workload into an initial catch-up burst', async () => {
  const sim = simulation();
  const account = sim.dependencies.accounting;
  sim.dependencies.accounting = async options => {
    if (options.phase === 'before') sim.advance(30_001);
    return account(options);
  };
  const result = await run(sim.prepared, sim.dependencies);
  assert.equal(result.stopped, false);
  assert.equal(result.max_schedule_lag_ms, 0);
  assert.ok(result.elapsed_ms >= 30_001);
});

test('429/5xx backoff honors seconds and HTTP-date Retry-After, with bounded retry and stop on 4xx', async () => {
  for (const [status, header] of [[429, '2'], [503, 'Wed, 14 Oct 2026 12:00:02 GMT'], [502, null]]) {
    const sim = simulation();
    const normal = sim.dependencies.post;
    let first = true;
    sim.dependencies.post = async (...args) => {
      if (!first) return normal(...args);
      first = false;
      return { status, headers: new Headers(header ? { 'retry-after': header } : {}), body: { cancel: async () => {} } };
    };
    const result = await run(sim.prepared, sim.dependencies);
    assert.equal(result.stopped, false);
    assert.equal(result.retry_requests, 1);
    assert.equal(result.rate_limited, status === 429 ? 1 : 0);
    assert.equal(result.gates.internal_error_rate, status === 429 ? 'PASS' : 'FAIL');
  }
  for (const [status, header] of [[401, null], [409, null], [429, '31'], [429, 'bad'], [500, null]]) {
    const sim = simulation();
    sim.dependencies.post = async () => ({ status, headers: new Headers(header ? { 'retry-after': header } : {}) });
    assert.equal((await run(sim.prepared, sim.dependencies)).stopped, true);
  }
});

test('receipt mutation, changed duplicate receipt, baseline and final accounting mismatches fail closed', async () => {
  for (const mode of ['receipt', 'replay', 'baseline', 'counts', 'duplicates', 'after-error', 'invalid-counts']) {
    const sim = simulation();
    const normalPost = sim.dependencies.post;
    const normalCounts = sim.dependencies.accounting;
    if (['receipt', 'replay'].includes(mode)) {
      const observed = new Set();
      sim.dependencies.post = async (...args) => {
        const response = await normalPost(...args);
        const result = await response.json();
        if (mode === 'receipt') result.server_hash = GENESIS;
        else if (observed.has(args[2])) result.skew_ms++;
        observed.add(args[2]);
        return { status: 200, json: async () => result };
      };
    } else {
      sim.dependencies.accounting = async options => {
        const result = await normalCounts(options);
        if (mode === 'baseline' && options.phase === 'before') result.batches++;
        if (options.phase === 'after') {
          if (mode === 'counts') result.client_events++;
          if (mode === 'duplicates') result.duplicate_sequences++;
          if (mode === 'after-error') throw new Error('Private adapter failure');
          if (mode === 'invalid-counts') result.batches = -1;
        }
        return result;
      };
    }
    const result = await run(sim.prepared, sim.dependencies);
    assert.ok(result.stopped || result.gates.storage_accounting === 'FAIL', mode);
  }
});

test('burst batches include 1/50/500 near-limit bodies; missing accounting is never acceptance', async () => {
  const sim = simulation(1, { duration_ms: 12, bursts: true });
  delete sim.dependencies.accounting;
  const result = await run(sim.prepared, sim.dependencies);
  assert.equal(result.stopped, false);
  assert.ok(result.batch_sizes[1] && result.batch_sizes[50] && result.batch_sizes[500]);
  assert.ok(result.body_bytes.max > MAX_BODY - 2048);
  assert.equal(result.gates.storage_accounting, 'UNVERIFIED');
});

test('bounded queue, external cancellation and failing HTTP percentile gates are explicit', async () => {
  const lag = simulation();
  lag.dependencies.sleep = async () => { lag.advance(31_000); };
  assert.equal((await run(lag.prepared, lag.dependencies)).stopped, true);
  const aborted = simulation();
  const controller = new AbortController(); controller.abort();
  assert.equal((await run(aborted.prepared, { ...aborted.dependencies, signal: controller.signal })).stopped, true);
  const during = simulation();
  const control = new AbortController();
  during.dependencies.post = async () => { control.abort(); return new Promise(() => {}); };
  const cancelled = await run(during.prepared, { ...during.dependencies, signal: control.signal });
  assert.equal(cancelled.stopped, true);
  const slow = simulation();
  const normal = slow.dependencies.post;
  slow.dependencies.post = async (...args) => { slow.advance(2100); return normal(...args); };
  const result = await run(slow.prepared, slow.dependencies);
  assert.equal(result.gates.ingestion_latency, 'FAIL');
});

function browserEvidence(config) {
  return { browser_iframe: true, ds_query: true, identity_isolation: true, revocation: true,
    pause_reduces_queries: true, no_cross_user_frames: true, full_and_zoom: true,
    ten_exam_history: true, changing_tutor_outcomes: true, readers: config.readers, tabs: config.tabs,
    refresh_ms: 15_000, refresh_ms_samples: [100, 200], telemetry_ms_samples: [50, 100],
    overlap_ms: config.duration_ms, peak_query_concurrency: 2, audit_reads: 10, query_count: 20, errors: 0,
    private_arbitrary_field: 'must not enter report' };
}

test('reader interface requires actual browser claims, isolates report fields and exposes absent/failed external gates', async () => {
  for (const readerCount of [10, 20, 30]) {
    const sim = simulation(1, { readers: readerCount });
    sim.dependencies.readers = async ({ config }) => browserEvidence(config);
    const result = await run(sim.prepared, sim.dependencies);
    assert.equal(result.gates.grafana_browser, 'PASS');
    assert.equal(result.reader.private_arbitrary_field, undefined);
    assert.equal(result.gates.real_auth_session_provisioning, 'UNVERIFIED');
  }
  for (const mode of ['missing', 'invalid', 'not-browser', 'slow', 'failed']) {
    const sim = simulation(1, { readers: 20 });
    if (mode !== 'missing') sim.dependencies.readers = async ({ config }) => {
      const result = browserEvidence(config);
      if (mode === 'invalid') result.refresh_ms_samples = [NaN];
      if (mode === 'not-browser') result.browser_iframe = false;
      if (mode === 'slow') result.refresh_ms_samples = [4000];
      if (mode === 'failed') throw new Error('private browser details');
      return result;
    };
    const result = await run(sim.prepared, sim.dependencies);
    assert.ok(result.stopped || result.gates.grafana_browser === 'FAIL');
  }
});

test('CLI is opt-in, sanitizes failures, imports only explicit adapters and reserves report before any traffic', async () => {
  const { manifest, env } = fixture();
  env.ASSESSMENT_LOAD_AUTHORIZED = 'isolated';
  let text = '', written = '', executed = 0, closed = 0;
  const args = ['--run', 'external.json', '--report', 'report.json'];
  const io = { read: async () => JSON.stringify(manifest), output: value => { text += value; },
    openReport: async () => ({ writeFile: async value => { written = value; }, close: async () => { closed++; } }),
    execute: async (_, adapters) => { executed++; assert.ok(adapters.signal);
      return { stopped: false, gates: { storage: 'UNVERIFIED' } }; },
    load: async () => ({ default: async () => {} }) };
  assert.equal(await main([], env, io), 2);
  assert.equal(await main(args, {}, io), 2);
  assert.equal(await main(args, env, io), 0);
  assert.equal(closed, 1);
  assert.equal(JSON.parse(written).stopped, false);
  const adapterEnv = { ...env, ASSESSMENT_LOAD_ACCOUNTING_ADAPTER: resolve('external-accounting.mjs'),
    ASSESSMENT_LOAD_READER_ADAPTER: resolve('external-reader.mjs') };
  assert.equal(await main(args, adapterEnv, io), 0);
  assert.equal(await main(args, { ...env, ASSESSMENT_LOAD_READER_ADAPTER: 'relative.mjs' }, io), 2);
  assert.equal(await main(args, adapterEnv, { ...io, load: async () => ({}) }), 2);
  assert.equal(await main(['--run', 'same', '--report', 'same'], env, io), 2);
  assert.equal(await main(args, env, { ...io, read: async () => { throw new Error('SECRET'); } }), 2);
  assert.equal(await main(args, env, { ...io, execute: async () => ({ stopped: true, gates: {} }) }), 1);
  assert.equal(await main(args, env, { ...io, execute: async () => ({ stopped: false, gates: { storage: 'FAIL' } }) }), 1);
  const before = executed;
  assert.equal(await main(args, env, { ...io, openReport: async () => { throw new Error('exists'); } }), 2);
  assert.equal(executed, before);
  assert.equal(text.includes('SECRET'), false);
  assert.equal(text.includes('synthetic-token'), false);
  const child = spawnSync(process.execPath, [fileURLToPath(new URL('cli.mjs', import.meta.url))],
    { encoding: 'utf8', env: { ...process.env, ASSESSMENT_LOAD_AUTHORIZED: '' } });
  assert.equal(child.status, 2);
  assert.match(child.stdout, /Opt-in required/);
});

test('CLI default filesystem/import/output boundaries work without running any load', async t => {
  const directory = await mkdtemp(join(process.platform === 'win32' ? 'D:\\Temp\\opencode' : tmpdir(), 'assessment-load-test-'));
  t.after(async () => { await rm(directory, { recursive: true }); });
  const { manifest, env } = fixture();
  env.ASSESSMENT_LOAD_AUTHORIZED = 'isolated';
  const manifestPath = join(directory, 'fixture.json');
  const reportPath = join(directory, 'report.json');
  await writeFile(manifestPath, JSON.stringify(manifest));
  const args = ['--run', manifestPath, '--report', reportPath];
  assert.equal(await main(args, env, { execute: async (_, { signal }) => {
    process.emit('SIGINT');
    assert.equal(signal.aborted, true);
    return { stopped: true, gates: {} };
  } }), 1);
  assert.equal(JSON.parse(await readFile(reportPath)).stopped, true);
  assert.equal(await main(args, { ...env,
    ASSESSMENT_LOAD_READER_ADAPTER: fileURLToPath(new URL('runner.mjs', import.meta.url)) }), 2);
});
