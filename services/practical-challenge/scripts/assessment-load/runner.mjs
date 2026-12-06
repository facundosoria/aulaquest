import { setTimeout as delay } from 'node:timers/promises';
import { GENESIS, buildBatch, canonical, verifyReceipt } from './protocol.mjs';
import { postBatch } from './safety.mjs';

export function random(seed) {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) | 0;
    let value = Math.imul(state ^ (state >>> 15), 1 | state);
    value ^= value + Math.imul(value ^ (value >>> 7), 61 | value);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}

export function rampOffset(index, step) {
  return (index < 25 ? 0 : index < 50 ? 1 : index < 100 ? 2 : 3) * step;
}

export function* schedule(config, index, count) {
  const rng = random(config.seed + index);
  const offset = rampOffset(index, config.ramp_step_ms);
  const warmup = rampOffset(count - 1, config.ramp_step_ms);
  const total = Math.floor((config.duration_ms + warmup - offset) * config.rate / 60_000);
  const bursts = config.bursts ? [1, 50, 500].map((size, position) =>
    ({ size, at: warmup + position * config.duration_ms / 3, burst: true })) : [];
  let emitted = 0;
  while (emitted < total || bursts.length) {
    const size = Math.min(rng() < 0.24 ? 4 : 3, total - emitted);
    const at = size ? offset + (emitted + size) * 60_000 / config.rate : Infinity;
    if (bursts.length && bursts[0].at <= at) yield bursts.shift();
    else {
      emitted += size;
      yield { size, at, burst: false };
    }
  }
}

export function percentiles(values) {
  const sorted = [...values].sort((a, b) => a - b);
  const at = q => sorted.length ? sorted[Math.ceil(q * sorted.length) - 1] : null;
  return { count: sorted.length, p95_ms: at(0.95), p99_ms: at(0.99), max_ms: at(1) };
}

function counts(value) {
  const keys = ['client_events', 'batches', 'duplicate_event_ids', 'duplicate_sequences'];
  if (!value || keys.some(key => !Number.isSafeInteger(value[key]) || value[key] < 0)) {
    throw new Error('Invalid accounting result');
  }
  return Object.fromEntries(keys.map(key => [key, value[key]]));
}

function readerResult(value, config) {
  const flags = ['browser_iframe', 'ds_query', 'identity_isolation', 'revocation', 'pause_reduces_queries',
    'no_cross_user_frames', 'full_and_zoom', 'ten_exam_history', 'changing_tutor_outcomes'];
  if (!value || flags.some(key => typeof value[key] !== 'boolean')
      || value.readers !== config.readers || value.tabs !== config.tabs
      || value.refresh_ms !== 15_000 || !Array.isArray(value.refresh_ms_samples)
      || !value.refresh_ms_samples.length || value.refresh_ms_samples.length > 1_000_000
      || value.refresh_ms_samples.some(n => !Number.isFinite(n) || n < 0)
      || !Array.isArray(value.telemetry_ms_samples) || !value.telemetry_ms_samples.length
      || value.telemetry_ms_samples.length > 1_000_000
      || value.telemetry_ms_samples.some(n => !Number.isFinite(n) || n < 0)
      || !Number.isFinite(value.overlap_ms) || value.overlap_ms < config.duration_ms
      || !Number.isSafeInteger(value.peak_query_concurrency) || value.peak_query_concurrency < 1
      || !Number.isSafeInteger(value.audit_reads) || value.audit_reads < 1
      || !Number.isSafeInteger(value.query_count) || value.query_count < 1
      || !Number.isSafeInteger(value.errors) || value.errors < 0) throw new Error('Invalid reader result');
  return { ...Object.fromEntries(flags.map(key => [key, value[key]])),
    readers: value.readers, tabs: value.tabs, refresh_ms: value.refresh_ms,
    refresh: percentiles(value.refresh_ms_samples), telemetry: percentiles(value.telemetry_ms_samples),
    overlap_ms: value.overlap_ms, peak_query_concurrency: value.peak_query_concurrency,
    audit_reads: value.audit_reads, query_count: value.query_count, errors: value.errors };
}

async function bounded(operation, signal) {
  signal.throwIfAborted();
  let onAbort;
  try {
    return await Promise.race([operation(), new Promise((_, reject) => {
      onAbort = () => reject(new Error('Operation aborted'));
      signal.addEventListener('abort', onAbort, { once: true });
      if (signal.aborted) onAbort();
    })]);
  } finally {
    signal.removeEventListener('abort', onAbort);
  }
}

export async function run(prepared, dependencies = {}) {
  const { config, sessions } = prepared;
  const { post = postBatch, now = Date.now,
    sleep = (ms, signal) => delay(ms, undefined, { signal }), accounting, readers, signal } = dependencies;
  const controller = new AbortController();
  const stop = () => controller.abort();
  let deadline;
  signal?.addEventListener('abort', stop, { once: true });
  if (signal?.aborted) stop();
  const reportStarted = now();
  let started = reportStarted;
  const latencies = [];
  const steadyLatencies = [];
  const warmup = rampOffset(sessions.length - 1, config.ramp_step_ms);
  const publicSessions = sessions.map(({ session_id }) => ({ session_id }));
  const report = { version: 1, node: process.version, seed: config.seed,
    parameters: { sessions: sessions.length, duration_minutes: config.duration_ms / 60_000,
      rate: config.rate, ramp_step_seconds: config.ramp_step_ms / 1000, bursts: config.bursts,
      content_bytes: config.content_bytes, readers: config.readers, tabs: config.tabs },
    generated_events: 0, acknowledged_events: 0, acknowledged_batches: 0,
    requests: 0, retry_requests: 0, exact_replays: 0, internal_errors: 0,
    network_errors: 0, rate_limited: 0, statuses: {}, batch_sizes: {},
    body_bytes: { total: 0, min: null, max: 0 }, max_schedule_lag_ms: 0,
    stopped: false, accounting: null, reader: null };
  let baseline;
  let failed = false;
  async function transmit(session, body, rng) {
    for (let attempt = 0; attempt < 5; attempt++) {
      controller.signal.throwIfAborted();
      const start = now();
      report.requests++;
      if (attempt) report.retry_requests++;
      let response;
      let receipt;
      try {
        const requestSignal = AbortSignal.any([controller.signal, AbortSignal.timeout(5000)]);
        response = await bounded(() => post(config, session, body, requestSignal), requestSignal);
        if (response.status >= 200 && response.status < 300) {
          receipt = await bounded(() => response.json(), requestSignal);
        }
      } catch {
        report.network_errors++;
        response = undefined;
      }
      const status = response?.status ?? 599;
      report.statuses[status] = (report.statuses[status] ?? 0) + 1;
      if (status >= 200 && status < 300) {
        latencies.push(now() - start);
        if (start - started >= warmup) steadyLatencies.push(now() - start);
        return receipt;
      }
      latencies.push(now() - start);
      if (start - started >= warmup) steadyLatencies.push(now() - start);
      if (status >= 500 && status !== 599) report.internal_errors++;
      if (status === 429) report.rate_limited++;
      // Consume/cancel failed HTTP responses without copying private error bodies into a report.
      await response?.body?.cancel();
      if (![429, 500, 502, 503, 504, 599].includes(status)
          || (report.internal_errors >= 10 && report.internal_errors / report.requests > 0.01)) {
        throw new Error('Stop condition: HTTP failure');
      }
      const retryAfter = response?.headers?.get('retry-after');
      const advised = retryAfter === null || retryAfter === undefined ? 0
        : /^\d+$/.test(retryAfter) ? Number(retryAfter) * 1000 : Date.parse(retryAfter) - now();
      if (!Number.isFinite(advised) || advised > 30_000) throw new Error('Retry budget exceeded');
      if (attempt === 4) throw new Error('Retry exhausted');
      await sleep(Math.max(advised, Math.min(8000, 500 * 2 ** attempt) * (0.5 + rng())), controller.signal);
    }
  }
  async function writer(session, index) {
    let head = { seq: 0, event_hash: GENESIS, receipt_hash: GENESIS };
    const rng = random(config.seed ^ (index + 0x10000));
    let batchIndex = 0;
    for (const item of schedule(config, index, sessions.length)) {
      await sleep(Math.max(0, started + item.at - now()), controller.signal);
      controller.signal.throwIfAborted();
      const lag = Math.max(0, now() - started - item.at);
      report.max_schedule_lag_ms = Math.max(report.max_schedule_lag_ms, lag);
      if (lag > 30_000) throw new Error('Stop condition: queue lag');
      const { batch, body } = buildBatch({ session, head, size: item.size,
        contentBytes: config.content_bytes, timestamp: new Date(now()).toISOString(),
        runId: config.run_id, seed: config.seed, privateKey: session.privateKey,
        nearLimit: item.burst && item.size === 500 });
      report.generated_events += item.size;
      report.batch_sizes[item.size] = (report.batch_sizes[item.size] ?? 0) + 1;
      const bytes = Buffer.byteLength(body);
      report.body_bytes.total += bytes;
      report.body_bytes.min = Math.min(report.body_bytes.min ?? bytes, bytes);
      report.body_bytes.max = Math.max(report.body_bytes.max, bytes);
      const receipt = await transmit(session, body, rng);
      head = verifyReceipt(receipt, batch);
      report.acknowledged_events += item.size;
      report.acknowledged_batches++;
      // An exact replay every tenth batch tests durable idempotence without advancing either chain.
      if (++batchIndex % 10 === 0) {
        const repeated = await transmit(session, body, rng);
        verifyReceipt(repeated, batch);
        if (canonical(repeated) !== canonical(receipt)) throw new Error('Receipt changed on exact replay');
        report.exact_replays++;
      }
    }
  }
  const tasks = [];
  try {
    if (config.readers && !readers) throw new Error('Reader adapter required');
    if (accounting) {
      const accountingSignal = AbortSignal.any([controller.signal, AbortSignal.timeout(30_000)]);
      baseline = counts(await bounded(() => accounting({ phase: 'before', sessions: publicSessions,
        signal: accountingSignal }), accountingSignal));
      if (Object.values(baseline).some(value => value !== 0)) throw new Error('Fixture is not fresh');
    }
    started = now();
    deadline = AbortSignal.timeout(config.duration_ms + warmup + 30_000);
    deadline.addEventListener('abort', stop, { once: true });
    if (config.readers) {
      tasks.push(bounded(() => readers({ config, sessions: publicSessions, signal: controller.signal }), controller.signal)
        .then(value => { report.reader = readerResult(value, config); }));
    }
    tasks.push(...sessions.map(writer));
    await Promise.all(tasks.map(task => task.catch(error => { stop(); throw error; })));
  } catch {
    failed = true;
    stop();
  } finally {
    await Promise.allSettled(tasks);
    signal?.removeEventListener('abort', stop);
    deadline?.removeEventListener('abort', stop);
  }
  // Fresh signal permits bounded accounting after stop, once all in-flight writers have settled.
  if (accounting) {
    try {
      const accountingSignal = AbortSignal.timeout(30_000);
      report.accounting = counts(await bounded(() => accounting({ phase: 'after', sessions: publicSessions,
        signal: accountingSignal }), accountingSignal));
    } catch {
      failed = true;
    }
  }
  report.stopped = failed;
  report.elapsed_ms = now() - reportStarted;
  report.http = percentiles(latencies);
  report.steady_http = percentiles(steadyLatencies);
  const exact = report.accounting && baseline
    && report.accounting.client_events === report.acknowledged_events
    && report.accounting.batches === report.acknowledged_batches
    && report.accounting.duplicate_event_ids === 0 && report.accounting.duplicate_sequences === 0;
  report.gates = {
    receipt_integrity: failed ? 'FAIL' : 'PASS',
    storage_accounting: !report.accounting ? 'UNVERIFIED' : exact && !failed ? 'PASS' : 'FAIL',
    ingestion_latency: !steadyLatencies.length ? 'UNVERIFIED'
      : report.steady_http.p95_ms < 500 && report.steady_http.p99_ms < 2000 ? 'PASS' : 'FAIL',
    internal_error_rate: report.requests && report.internal_errors / report.requests < 0.001 ? 'PASS' : 'FAIL',
    grafana_browser: !report.reader ? 'UNVERIFIED' : Object.values(report.reader).includes(false)
      || report.reader.errors || report.reader.refresh.p95_ms >= 3000
      || report.reader.telemetry.p95_ms >= 1000 ? 'FAIL' : 'PASS',
    real_auth_session_provisioning: 'UNVERIFIED',
    resource_margin_and_restarts: 'UNVERIFIED', deadline_freeze_dispatch_sandbox: 'UNVERIFIED',
    scrape_alerts_cardinality: 'UNVERIFIED', storage_wal_growth: 'UNVERIFIED',
  };
  report.acceptance = 'NOT_ESTABLISHED';
  return report;
}
