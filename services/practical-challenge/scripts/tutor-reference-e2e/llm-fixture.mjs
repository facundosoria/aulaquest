import { createServer } from 'node:http';
import { createHash, randomUUID } from 'node:crypto';

// Contract double owned by Practical. It does not implement or certify LLM internals.
export function createLlmFixture(marker) {
  const state = { calls: 0, boundCalls: 0, optionalCalls: 0, invalidReference: false, unavailable: false,
    held: false, waiting: 0, failure: false, quota: false, conversations: 0 };
  const responses = new Map();
  const conversations = new Map();
  const releases = new Set();
  return createServer(async (request, response) => {
    response.setHeader('Content-Type', 'application/json');
    if (request.url === '/state') return response.end(JSON.stringify(state));
    if (request.url === '/unavailable' && request.method === 'POST') {
      state.unavailable = true;
      return response.end('{}');
    }
    if (request.method === 'POST' && ['/hold', '/release', '/failure', '/quota', '/recover'].includes(request.url)) {
      if (request.url === '/hold') state.held = true;
      if (request.url === '/failure') state.failure = true;
      if (request.url === '/quota') state.quota = true;
      if (request.url === '/recover') {
        state.failure = false; state.quota = false; state.unavailable = false;
      }
      if (request.url === '/release') {
        state.held = false;
        for (const release of releases) release();
        releases.clear();
      }
      return response.end('{}');
    }
    const opensConversation = request.url === '/api/llm/tutor/conversations';
    if (request.url !== '/api/llm/tutor/interactions' && !opensConversation || request.method !== 'POST') {
      response.statusCode = 404;
      return response.end('{}');
    }
    if (request.headers['x-service-id'] !== 'practical-challenge-service'
        || !request.headers['x-service-scopes']?.split(/[ ,]+/).includes('llm.tutor.interact')) {
      response.statusCode = 401;
      return response.end('{}');
    }
    let raw = '';
    for await (const chunk of request) {
      raw += chunk;
      if (raw.length > 262144) {
        response.statusCode = 413;
        return response.end('{}');
      }
    }
    let body;
    try { body = JSON.parse(raw); } catch {
      response.statusCode = 400;
      return response.end('{}');
    }
    const key = request.headers['idempotency-key'];
    if (opensConversation) {
      // Welcome opening: replays by key, never touches the interaction counters.
      if (!key) { response.statusCode = 400; return response.end('{}'); }
      const needed = ['course_cohort_id', 'challenge_id', 'titulo'];
      if (needed.some(field => typeof body[field] !== 'string' || !body[field].trim())) {
        response.statusCode = 422;
        return response.end('{}');
      }
      const fingerprint = JSON.stringify(needed.concat('learner_id').map(field => body[field] ?? null));
      const scope = JSON.stringify([request.headers['x-service-id'], body.learner_id, key]);
      const known = conversations.get(scope);
      if (known && known.fingerprint !== fingerprint) { response.statusCode = 422; return response.end('{}'); }
      const opened = known ?? { fingerprint, id: randomUUID(), createdAt: new Date().toISOString() };
      if (!known) { conversations.set(scope, opened); state.conversations++; }
      response.statusCode = 201;
      return response.end(JSON.stringify({ id: opened.id, course_cohort_id: body.course_cohort_id,
        learner_id: body.learner_id ?? null, challenge_id: body.challenge_id, titulo: body.titulo, estado: 'ABIERTA',
        created_at: opened.createdAt, welcome_message: 'Hello! I will help you with this challenge.' }));
    }
    const required = ['attempt_id', 'challenge_id', 'course_cohort_id', 'learner_id', 'message', 'risk_level'];
    if (!key || required.some(field => typeof body[field] !== 'string' || !body[field].trim())) {
      response.statusCode = 422;
      return response.end('{}');
    }
    // Keep only a digest and a synthetic safe reply, never the private request body.
    const digest = createHash('sha256').update(JSON.stringify(Object.fromEntries(
      Object.entries(body).filter(([name, value]) => name !== 'expected_solution' && value !== null)
        .sort(([a], [b]) => a.localeCompare(b))))).digest('hex');
    const scopedKey = JSON.stringify([request.headers['x-service-id'], body.learner_id, key]);
    const previous = responses.get(scopedKey);
    if (previous) {
      if (previous.digest !== digest) { response.statusCode = 422; return response.end('{}'); }
      if (previous.pending) { response.statusCode = 409; return response.end('{}'); }
      const retained = await previous.result;
      response.statusCode = retained.status;
      if (retained.retryAfter) response.setHeader('Retry-After', retained.retryAfter);
      return response.end(retained.reply);
    }
    let finish;
    const reservation = { digest, pending: true, result: new Promise(resolve => { finish = resolve; }) };
    responses.set(scopedKey, reservation);
    state.calls++;
    const optional = body.message.includes('optional reference case');
    state.invalidReference ||= optional ? Object.hasOwn(body, 'expected_solution') && body.expected_solution != null
      : body.expected_solution !== marker;
    if (optional) state.optionalCalls++; else state.boundCalls++;
    if (state.held) {
      state.waiting++;
      await new Promise(resolve => releases.add(resolve));
      state.waiting--;
    }
    const status = state.quota ? 429 : 200;
    const reply = status !== 200 ? '{}' : JSON.stringify({ message: state.unavailable ? 'The tutor is temporarily unavailable.'
      : 'Which boundary condition would you check first?', state: state.unavailable ? 'unavailable' : 'completed',
      conversacion_id: body.conversacion_id ?? randomUUID() });
    const retryAfter = state.quota ? '7' : null; // Synthetic fixture budget, not a functional quota agreement.
    finish({ status, reply, retryAfter });
    reservation.pending = false;
    if (status === 429) responses.delete(scopedKey);
    // Simulate losing the delivery after the accepted result was stored.
    response.statusCode = state.failure && status === 200 ? 503 : status;
    if (retryAfter) response.setHeader('Retry-After', retryAfter);
    response.end(reply);
  });
}

if (process.env.TUTOR_REFERENCE_FIXTURE === 'true') {
  const marker = process.env.PRIVATE_REFERENCE_MARKER;
  if (!marker) throw new Error('A synthetic reference marker is required.');
  createLlmFixture(marker).listen(8080, '0.0.0.0');
  const base = process.env.EUREKA_URL;
  const registration = { instance: { instanceId: 'llm-service:contract-fixture', hostName: 'llm-service',
    app: 'LLM-SERVICE', ipAddr: '127.0.0.1', status: 'UP', port: { '$': 8080, '@enabled': 'true' },
    dataCenterInfo: { '@class': 'com.netflix.appinfo.InstanceInfo$DefaultDataCenterInfo', name: 'MyOwn' },
    vipAddress: 'llm-service', secureVipAddress: 'llm-service' } };
  const register = async () => {
    try {
      const response = await fetch(`${base}/apps/LLM-SERVICE`, { method: 'POST',
        headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(registration),
        signal: AbortSignal.timeout(5000) });
      if (!response.ok) console.error('Fixture registration pending');
    } catch { console.error('Fixture registration pending'); }
  };
  await register();
  setInterval(register, 20000);
}
