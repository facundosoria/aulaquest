import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createHash, generateKeyPairSync, randomBytes, randomUUID } from 'node:crypto';
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const workspace = resolve(process.env.TUTOR_E2E_WORKSPACE ?? join(root, '..'));
const project = `tutor-ref-e2e-${randomBytes(6).toString('hex')}`;
const runtime = mkdtempSync(join(tmpdir(), `${project}-`));
const marker = `Private reference fixture ${randomUUID()}`;
const teacher = '11111111-1111-4111-8111-111111111111';
const cohort = randomUUID();
const statement = 'Investigate the boundary condition and explain the invariant.';
const sha = 'a'.repeat(40);
const fingerprint = createHash('sha256').update(statement).digest('hex');
const keys = generateKeyPairSync('rsa', { modulusLength: 2048 });
mkdirSync(join(runtime, 'keys/jwks'), { recursive: true });
writeFileSync(join(runtime, 'keys/jwt-private.pem'), keys.privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
writeFileSync(join(runtime, 'keys/jwks/dev.pem'), keys.publicKey.export({ type: 'spki', format: 'pem' }));

function jar(repo) {
  const explicit = process.env[{ 'tpi-practical-challenge': 'FIXTURE_PRACTICAL_JAR',
    'tpi-api-gateway': 'FIXTURE_GATEWAY_JAR', 'tpi-users': 'FIXTURE_USERS_JAR' }[repo]];
  let source = explicit;
  if (!source) {
    const target = join(workspace, repo, 'target');
    const jars = readdirSync(target).filter(name => name.endsWith('.jar') && !name.startsWith('original-'));
    assert.equal(jars.length, 1, `Set an exact artifact path or build one JAR for ${repo}`);
    source = join(target, jars[0]);
  }
  const snapshot = join(runtime, `${repo}.jar`);
  const digest = file => createHash('sha256').update(readFileSync(file)).digest('hex');
  const original = digest(source);
  copyFileSync(source, snapshot);
  assert.equal(digest(snapshot), original, `Artifact changed while snapshotting ${repo}`);
  return snapshot.replaceAll('\\', '/');
}
const environment = {
  ...process.env,
  FIXTURE_DB_PASSWORD: demo-Ush0gKhsaXzSurgjdqyVOgmJGV,
  FIXTURE_ADMIN_PASSWORD: demo-NTScWjJyOPCOjFzshmI0LzVxiVYsYs7ankNVLFS,
  FIXTURE_CLIENT_SECRET: demo-GHr3nQlnc2Y7G6sVT7AHygCv8P,
  FIXTURE_PEPPER: demo-GHr3nQlnc2Y7G6sVT7AHygCv8P,
  FIXTURE_MARKER: marker,
  FIXTURE_KEYS: join(runtime, 'keys').replaceAll('\\', '/'),
  FIXTURE_SQL: join(runtime, 'practical-fixture.sql').replaceAll('\\', '/'),
  FIXTURE_PRACTICAL_JAR: jar('tpi-practical-challenge'),
  FIXTURE_GATEWAY_JAR: jar('tpi-api-gateway'),
  FIXTURE_USERS_JAR: jar('tpi-users'),
};
const composeFile = join(runtime, 'compose.yaml');
copyFileSync(join(root, 'scripts/tutor-reference-e2e/compose.yaml'), composeFile);
copyFileSync(join(root, 'scripts/tutor-reference-e2e/llm-fixture.mjs'), join(runtime, 'llm-fixture.mjs'));
environment.MYSQL_PWD = demo-piZgJt4oSaqsqA9A9BmR3IPjkP;
function docker(args, input, extra = {}) {
  const result = spawnSync('docker', args, {
    input, encoding: 'utf8', env: { ...environment, ...extra }, maxBuffer: 32 * 1024 * 1024,
  });
  if (result.status !== 0) {
    writeFileSync(join(runtime, 'docker-error.log'), result.stderr ?? '', { mode: 0o600 });
    throw new Error(`Laboratory Docker operation failed: ${args[0]}; private diagnostics: ${runtime}`);
  }
  return result.stdout.trim();
}
function compose(args, input) {
  assert.match(project, /^tutor-ref-e2e-[0-9a-f]{12}$/);
  return docker(['compose', '-p', project, '-f', composeFile, ...args], input);
}
function practicalSql(sql) {
  return compose(['exec', '-T', 'practical-db', 'psql', '-U', 'fixture', '-d', 'practical',
    '-v', 'ON_ERROR_STOP=1', '-At'], sql);
}
environment.FIXTURE_STACK_IMAGE = docker(['image', 'inspect', 'eclipse-temurin:21-jre',
  '--format', '{{index .RepoDigests 0}}']);
assert.match(environment.FIXTURE_STACK_IMAGE, /@sha256:[a-f0-9]{64}$/);
const modalities = [
  ['algorithms-auto-tests', 'medium'], ['refactoring', 'medium'], ['timed-hackathon', 'medium'],
  ['architecture-modeling', 'medium'], ['code-completion', 'high'], ['bug-hunting', 'high'],
  ['virtual-code-review', 'low'],
];
const scenarios = modalities.map(([slug, risk]) => ({ slug, risk, bound: true }));
scenarios.push({ slug: 'virtual-code-review', risk: 'low', bound: false });
scenarios.push({ slug: 'virtual-code-review', risk: 'low', bound: true, unavailable: true });
scenarios.push({ slug: 'virtual-code-review', risk: 'low', bound: true, invalid: true });
for (const scenario of scenarios) Object.assign(scenario, {
  student: randomUUID(), challenge: randomUUID(), attempt: randomUUID(), revision: randomUUID(),
});
function sqlFixture() {
  let sql = `INSERT INTO languages(language_id,name) VALUES ('java','JAVA');\n`;
  sql += `INSERT INTO profiles(profile_id,name,language_id,version,is_active)
    VALUES ('java-input-output','java-input-output','java',1,true);\n`;
  for (const [slug] of modalities) sql += `INSERT INTO challenge_types(challenge_type_id,profile_id,
    modification_datetime,version,is_active,allow_multifile)
    VALUES ('java-${slug}-v1','java-input-output',CURRENT_TIMESTAMP,1,true,true);\n`;
  for (const s of scenarios) {
    sql += `INSERT INTO practical_challenges(practical_challenge_id,challenge_id,challenge_type_id,
      statement,repository_url,version_commit_sha,sanitized_template_commit_sha,user_creator_id,creation_datetime,version)
      VALUES ('${s.challenge}','${s.challenge}','java-${s.slug}-v1','${statement}',
      'https://github.com/fixture/template','${sha}','${sha}','${teacher}',CURRENT_TIMESTAMP,1);\n`;
    sql += `INSERT INTO attempts(attempt_id,practical_challenge_id,repository_url,creation_datetime,
      student_id,course_cohort_id,student_legajo,author_login,author_email,deadline)
      VALUES ('${s.attempt}','${s.challenge}','https://github.com/fixture/attempt',
      CURRENT_TIMESTAMP,'${s.student}','${cohort}','fixture-${s.student.slice(0,8)}',
      'fixture-${s.student.slice(0,12)}','${s.student}@fixture.test',CURRENT_TIMESTAMP + INTERVAL '1 hour');\n`;
    if (s.bound) sql += `INSERT INTO reference_solution_revisions(revision_id,challenge_id,revision_number,
      content,content_hash,template_commit_sha,statement_hash,created_by,created_at)
      VALUES ('${s.revision}','${s.challenge}',1,'${marker}',
      '${createHash('sha256').update(marker).digest('hex')}','${sha}','${fingerprint}',
      '${teacher}',CURRENT_TIMESTAMP);\n`;
    sql += `INSERT INTO attempt_template_bindings(attempt_id,template_repository,template_commit_sha,
      sanitized_template_commit_sha,workspace_commit_sha,tree_sha,statement_hash,reference_revision_id,verified_at)
      VALUES ('${s.attempt}','https://github.com/fixture/template','${sha}','${sha}','${sha}','${sha}',
      '${fingerprint}',${s.bound ? `'${s.revision}'` : 'NULL'},CURRENT_TIMESTAMP);\n`;
  }
  return sql;
}
writeFileSync(environment.FIXTURE_SQL, sqlFixture(), { mode: 0o600 });
function stableKey(session, request) {
  const bytes = createHash('md5').update(`${session}:${request}`).digest();
  bytes[6] = (bytes[6] & 15) | 48; bytes[8] = (bytes[8] & 63) | 128;
  const hex = bytes.toString('hex');
  return `${hex.slice(0,8)}-${hex.slice(8,12)}-${hex.slice(12,16)}-${hex.slice(16,20)}-${hex.slice(20)}`;
}
async function eventually(action, label) {
  const deadline = Date.now() + 180000;
  while (Date.now() < deadline) {
    try { return await action(); } catch { await new Promise(resolve => setTimeout(resolve, 2000)); }
  }
  throw new Error(`Timed out waiting for ${label}`);
}
let base;
async function request(path, method = 'GET', body, headers = {}, expected = 200) {
  const response = await fetch(base + path, {
    method, headers: { 'Content-Type': 'application/json', 'X-Assessment-Contract': '1.0',
      'X-Request-Id': randomUUID(), ...headers },
    body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(55000),
  });
  assert.equal(response.status, expected, `${path}: expected ${expected}, got ${response.status}`);
  const result = await response.json();
  assert.ok(!JSON.stringify(result).includes(marker), 'Private reference reached a public response');
  return result;
}
function fixtureState(path = '/state', method = 'GET') {
  return JSON.parse(compose(['exec', '-T', 'llm-service', 'node', '-e',
    `fetch('http://localhost:8080${path}',{method:'${method}'}).then(r=>r.text()).then(t=>process.stdout.write(t))`]));
}

async function login(student) {
  const challenge = await request('/api/users/public/auth/login', 'POST', {
    email: `${student}@fixture.test`, password: environment.FIXTURE_ADMIN_PASSWORD });
  // Read only the disposable mailbox; Users verifies OTP and issues the cookie.
  const code = compose(['exec', '-T', 'redis', 'redis-cli', 'GET', `2fa:${student}`]);
  assert.match(code, /^\d{6}$/);
  const response = await fetch(base + '/api/users/public/auth/2fa/verify', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Assessment-Contract': '1.0',
      'X-Request-Id': randomUUID() }, body: JSON.stringify({ challenge_id: challenge.challenge_id, code }),
    signal: AbortSignal.timeout(15000) });
  assert.equal(response.status, 200, 'Users did not verify the fixture login');
  const cookie = response.headers.getSetCookie().find(value => value.startsWith('fu_at='));
  assert.ok(cookie, 'Users did not issue an access cookie');
  return cookie.split(';')[0];
}

const checks = [];
const evidence = { passed: false, reference_delivery_verified: false, scenarios: checks,
  llm_mode: 'contract-fixture', authentication: 'Real Users login/2FA and service-token issuance',
  artifact_sha256: Object.fromEntries(['PRACTICAL', 'GATEWAY', 'USERS'].map(service => [service,
    createHash('sha256').update(readFileSync(environment[`FIXTURE_${service}_JAR`])).digest('hex')])) };

try {
  console.log(`Starting isolated laboratory ${project}`);
  compose(['up', '-d']);
  const port = compose(['port', 'api-gateway', '8080']).split(':').at(-1);
  base = `http://127.0.0.1:${port}`;
  await eventually(() => request('/api/practical-challenge/public/assessment/consent/current'), 'Practical route');
  await eventually(() => request('/api/users/public/v3/api-docs'), 'Identity migrations and route');
  practicalSql(sqlFixture());
  const secretHash = docker(['run', '--rm', '-i', 'httpd:alpine', 'htpasswd', '-inBC', '12', ''],
    environment.FIXTURE_CLIENT_SECRET + '\n').replace(/^:/, '');
  compose(['exec', '-T', '-e', 'MYSQL_PWD', 'mysql', 'mysql', '-uroot', 'users'],
    `INSERT INTO service_clients(id,client_id,secret_hash,description,created_at)
      VALUES('${teacher}','practical-challenge-service','${secretHash}','Disposable integration',NOW(6));
     INSERT INTO service_client_scopes(service_client_id,scope) VALUES
     ('${teacher}','llm.tutor.interact'),('${teacher}','users.assessment.issue'),
     ('${teacher}','assessment.ingest'),('${teacher}','assessment.git'),
     ('${teacher}','assessment.ai'),('${teacher}','assessment.submit');
     INSERT INTO service_client_token_types(service_client_id,token_type)
     VALUES('${teacher}','assessment'),('${teacher}','service');`);
  const studentHash = docker(['run', '--rm', '-i', 'httpd:alpine', 'htpasswd', '-inBC', '12', ''],
    environment.FIXTURE_ADMIN_PASSWORD + '\n').replace(/^:/, '');
  compose(['exec', '-T', '-e', 'MYSQL_PWD', 'mysql', 'mysql', '-uroot', 'users'], scenarios.map(s =>
    `INSERT INTO users(id,first_names,last_names,email,password_hash,role,account_status,email_verified,
      must_change_password,first_login,guided_tour_completed,created_at,updated_at)
      VALUES('${s.student}','Fixture','Student','${s.student}@fixture.test','${studentHash}',
      'STUDENT','ACTIVE',true,false,false,true,NOW(6),NOW(6));`).join('\n'));
  const token = await eventually(() => request('/api/users/public/auth/token', 'POST', {
    client_id: 'practical-challenge-service', client_secret: environment.FIXTURE_CLIENT_SECRET,
    grant_type: 'client_credentials', scope: 'llm.tutor.interact', audience: 'llm-service',
  }), 'service token');
  const bearer = { Authorization: `Bearer ${token.accessToken ?? token.access_token}` };
  const invalidProbe = { attempt_id: randomUUID(), challenge_id: randomUUID(),
    course_cohort_id: cohort, learner_id: randomUUID(), message: '', risk_level: 'low' };
  await eventually(() => request('/api/llm/tutor/interactions', 'POST', invalidProbe,
    { ...bearer, 'Idempotency-Key': randomUUID() }, 422), 'LLM route');
  let invalidBinding;
  const contexts = [];
  for (const s of scenarios) {
    const pairing = await request(`/api/practical-challenge/assessment/attempts/${s.attempt}/pairing-codes`,
      'POST', undefined, { Cookie: await login(s.student) }, 201);
    const consent = await request('/api/practical-challenge/public/assessment/consent/current');
    const device = generateKeyPairSync('ed25519').publicKey.export({ type: 'spki', format: 'der' });
    const session = await request('/api/practical-challenge/public/assessment/sessions', 'POST', {
      code: pairing.code, device_public_key: device.subarray(-32).toString('base64'),
      install_id: randomUUID(), consent: { version: consent.version, text_hash: consent.text_hash,
        accepted_at: new Date().toISOString() }, app_version: '1.0.0', os: 'Integration fixture',
    }, {}, 201);
    const path = `/api/practical-challenge/assessment/sessions/${session.session_id}/ai/messages`;
    const headers = { Authorization: `Bearer ${session.session_token}` };
    const content = s.bound ? 'Which invariant should I consider?' : 'Which invariant helps this optional reference case?';
    const payload = { content, client_request_id: randomUUID() };
    contexts.push({ scenario: s, session, path, headers });
    const beforeValidation = fixtureState().calls;
    await request(path, 'POST', { ...payload, content: '' }, headers, 400);
    await request(path, 'POST', payload, {}, 401);
    assert.equal(fixtureState().calls, beforeValidation, 'Rejected student input invoked LLM');
    if (s.invalid) {
      practicalSql(`UPDATE reference_solution_revisions SET template_commit_sha='${'b'.repeat(40)}'
        WHERE revision_id='${s.revision}';`);
      invalidBinding = { path, payload, headers, calls: beforeValidation };
      continue;
    }
    if (s.unavailable) fixtureState('/unavailable', 'POST');
    const before = fixtureState().calls;
    const reply = await request(path, 'POST', payload, headers);
    assert.equal(reply.state, s.unavailable ? 'unavailable' : 'completed');
    assert.ok(!JSON.stringify(reply).includes(marker), 'Private reference reached the student');
    const after = fixtureState().calls;
    assert.ok(after > before, 'The LLM contract fixture was not invoked');
    assert.deepEqual(await request(path, 'POST', payload, headers), reply);
    assert.equal(fixtureState().calls, after, 'Practical replay invoked the LLM contract fixture again');
    if (!s.unavailable) {
      const upstream = { attempt_id: s.attempt, challenge_id: s.challenge, course_cohort_id: cohort,
        learner_id: s.student, message: content, risk_level: s.risk };
      if (s.bound) upstream.expected_solution = marker;
      const replay = await request('/api/llm/tutor/interactions', 'POST', upstream,
        { ...bearer, 'Idempotency-Key': stableKey(session.session_id, payload.client_request_id) });
      assert.equal(replay.message, reply.message);
      assert.equal(fixtureState().calls, after, 'LLM replay invoked the LLM contract fixture again');
    }
    checks.push({ modality: s.slug, reference_bound: s.bound, state: reply.state,
      llm_calls: after - before, replay_without_new_call: true });
    console.log(`Verified ${s.slug}: ${s.bound ? 'bound' : 'optional'} / ${reply.state}`);
  }
  assert.equal(fixtureState().invalidReference, false, 'Outbound reference violated the fixture contract');
  assert.equal(fixtureState().boundCalls, 8, 'Expected eight bound reference deliveries');
  assert.equal(fixtureState().optionalCalls, 1, 'Optional reference must be omitted');
  const logs = compose(['logs', '--no-color', 'practical-challenge-service', 'api-gateway']);
  assert.ok(!logs.includes(marker), 'Private reference reached application logs');
  evidence.reference_delivery_verified = true;
  evidence.reference_absent_from_public_replies_and_application_logs = true;
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(evidence, null, 2));
  console.log(`Reference delivery and privacy verified. Safe evidence: ${join(runtime, 'result.json')}`);

  const context = contexts[1];
  const ask = (payload, expected = 200) => request(context.path, 'POST', payload, context.headers, expected);
  fixtureState('/recover', 'POST');
  fixtureState('/hold', 'POST');
  const concurrentPayload = { content: 'Concurrent question', client_request_id: randomUUID() };
  const beforeConcurrent = fixtureState().calls;
  const concurrentFirst = ask(concurrentPayload);
  await eventually(() => { assert.equal(fixtureState().waiting, 1); }, 'held tutor request');
  const concurrentDuplicate = ask(concurrentPayload);
  await eventually(() => assert.ok(Number(practicalSql(`SELECT count(*) FROM pg_stat_activity
    WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE '%tutor_interactions%';`)) > 0),
    'concurrent interaction lock waiter');
  fixtureState('/release', 'POST');
  const [firstResult, duplicateResult] = await Promise.all([concurrentFirst, concurrentDuplicate]);
  assert.deepEqual(firstResult, duplicateResult);
  assert.equal(fixtureState().calls, beforeConcurrent + 1);
  checks.push({ name: 'concurrent G05 replay uses one fixture call', passed: true });
  console.log('PASS concurrent G05 replay');

  fixtureState('/quota', 'POST');
  const quotaPayload = { content: 'Quota fixture case', client_request_id: randomUUID() };
  const beforeQuota = fixtureState().calls;
  await ask(quotaPayload, 429);
  fixtureState('/recover', 'POST');
  await ask(quotaPayload, 429);
  assert.equal(fixtureState().calls, beforeQuota + 1);
  checks.push({ name: 'terminal quota replay adds no fixture invocation', passed: true,
    quota_budget: 'synthetic fixture; not approved functional limits' });
  console.log('PASS terminal quota replay');

  fixtureState('/failure', 'POST');
  const failurePayload = { content: 'Failure fixture case', client_request_id: randomUUID() };
  const beforeFailure = fixtureState().calls;
  await ask(failurePayload, 409);
  fixtureState('/recover', 'POST');
  await ask(failurePayload);
  assert.equal(fixtureState().calls, beforeFailure + 1);
  await ask({ content: 'New question after recovery', client_request_id: randomUUID() });
  checks.push({ name: 'lost reply recovered with original key without a new provider call', passed: true });
  console.log('PASS uncertain result recovery with original key');

  fixtureState('/hold', 'POST');
  const closing = contexts[0];
  const held = request(closing.path, 'POST', { content: 'Held closing case', client_request_id: randomUUID() },
    closing.headers, 503).then(body => ({ body }), error => ({ error: error.message }));
  await eventually(() => { assert.equal(fixtureState().waiting, 1); }, 'closing tutor request');
  // Explicit database fixture writes test lock freedom; they do not simulate a real Git push or submit snapshot.
  practicalSql(`SET lock_timeout='3s'; UPDATE attempts SET head_sha='${'c'.repeat(40)}'
    WHERE attempt_id='${closing.scenario.attempt}';
    UPDATE attempts SET submission_datetime=CURRENT_TIMESTAMP WHERE attempt_id='${closing.scenario.attempt}';`);
  assert.equal(fixtureState().waiting, 1, 'Provider stopped waiting before the database writes');
  fixtureState('/release', 'POST');
  const lateResult = await held;
  assert.equal(lateResult.error, undefined, lateResult.error);
  assert.equal(practicalSql(`SELECT outcome || '|' || coalesce(response_message,'') FROM tutor_interactions
    WHERE attempt_id='${closing.scenario.attempt}' ORDER BY created_at DESC LIMIT 1;`), 'UNAVAILABLE|');
  checks.push({ name: 'attempt database writes finish during Gateway call; late response discarded', passed: true,
    boundary: 'fixture SQL closure; WorkspaceService/SubmitService verified separately by integration tests' });
  console.log('PASS write/close during Gateway call and late discard');
  assert.ok(!practicalSql('SELECT row_to_json(i) FROM tutor_interactions i;').includes(marker),
    'Private reference reached the interaction ledger');
  assert.ok(!practicalSql('SELECT row_to_json(t) FROM tutor_transcript_messages t;').includes(marker),
    'Private reference reached the tutor transcript');
  assert.ok(!compose(['logs', '--no-color', 'practical-challenge-service', 'api-gateway']).includes(marker),
    'Private reference reached application logs after failure or late completion');
  evidence.reference_absent_from_ledger_and_transcript = true;
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(evidence, null, 2));
  invalidBinding.calls = fixtureState().calls;
  const invalidResponse = await fetch(base + invalidBinding.path, { method: 'POST',
    headers: { ...invalidBinding.headers, 'Content-Type': 'application/json', 'X-Assessment-Contract': '1.0',
      'X-Request-Id': randomUUID() }, body: JSON.stringify(invalidBinding.payload),
    signal: AbortSignal.timeout(55000) });
  const problem = await invalidResponse.json();
  assert.ok(!JSON.stringify(problem).includes(marker), 'Private reference reached the invalid-binding response');
  const rejectedOutcome = practicalSql(`SELECT outcome FROM tutor_interactions
    WHERE attempt_id='${scenarios.at(-1).attempt}' AND client_request_id='${invalidBinding.payload.client_request_id}';`);
  assert.equal(rejectedOutcome, 'REFERENCE_INVALID');
  assert.equal(fixtureState().calls, invalidBinding.calls, 'Invalid bound reference invoked LLM');
  evidence.invalid_reference_local_rejection_verified = true;
  evidence.gateway_error_projection = { expected_status: 500, observed_status: invalidResponse.status,
    expected_type: 'https://tpi.utn.frc/errors/tutor-server-error', observed_type: problem.type,
    local_outcome: rejectedOutcome, provider_calls_delta: 0 };
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(evidence, null, 2));
  assert.equal(invalidResponse.status, 500, 'Gateway did not preserve the typed invalid-reference error');
  assert.equal(problem.type, 'https://tpi.utn.frc/errors/tutor-server-error');
  assert.ok(!JSON.stringify(problem).includes(marker), 'Private reference reached error details');
  const replay = await request(invalidBinding.path, 'POST', invalidBinding.payload, invalidBinding.headers, 500);
  assert.equal(replay.type, problem.type);
  assert.equal(fixtureState().calls, invalidBinding.calls, 'Invalid bound reference invoked LLM');
  checks.push({ reference_bound: true, server_error: true, llm_calls: 0 });
  evidence.passed = true;
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(evidence, null, 2));
  console.log(`PASS. Safe verification result: ${join(runtime, 'result.json')}`);
} catch (error) {
  evidence.error = error.message;
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(evidence, null, 2));
  try { writeFileSync(join(runtime, 'services.log'), compose(['logs', '--no-color']), { mode: 0o600 }); }
  catch { /* Preserve the original failure even if the daemon cannot provide logs. */ }
  console.error(`FAIL: ${error.message}`);
  process.exitCode = 1;
} finally {
  compose(['down', '--volumes', '--remove-orphans']);
  console.log(`Removed only disposable project ${project}`);
}
