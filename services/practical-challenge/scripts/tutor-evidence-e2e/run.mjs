import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createHash, generateKeyPairSync, randomBytes, randomUUID } from 'node:crypto';
import { copyFileSync, cpSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const project = `tutor-evidence-${randomBytes(6).toString('hex')}`;
const runtime = mkdtempSync(join(tmpdir(), `${project}-`));
const composeFile = join(runtime, 'compose.yaml');
copyFileSync(join(dirname(fileURLToPath(import.meta.url)), 'compose.yaml'), composeFile);
const environment = { ...process.env, FIXTURE_DB_PASSWORD: demo-Ush0gKhsaXzSurgjdqyVOgmJGV,
  FIXTURE_PASSWORD: demo-NTScWjJyOPCOjFzshmI0LzVxiVYsYs7ankNVLFS,
  FIXTURE_CLIENT_SECRET: demo-GHr3nQlnc2Y7G6sVT7AHygCv8P,
  FIXTURE_PEPPER: demo-GHr3nQlnc2Y7G6sVT7AHygCv8P,
  FIXTURE_KEYS: join(runtime, 'keys').replaceAll('\\', '/') };
assert.ok(process.env.FIXTURE_COURSE_MIGRATIONS, 'Set FIXTURE_COURSE_MIGRATIONS to the built Courses migration directory');
cpSync(process.env.FIXTURE_COURSE_MIGRATIONS, join(runtime, 'course-migrations'), { recursive: true });
environment.FIXTURE_COURSE_MIGRATIONS = join(runtime, 'course-migrations').replaceAll('\\', '/');
const digests = {};
for (const service of ['PRACTICAL', 'COURSE', 'GATEWAY', 'USERS']) {
  const source = process.env[`FIXTURE_${service}_JAR`];
  assert.ok(source, `Set FIXTURE_${service}_JAR to an explicitly built artifact`);
  const snapshot = join(runtime, `${service}.jar`);
  copyFileSync(source, snapshot);
  const digest = file => createHash('sha256').update(readFileSync(file)).digest('hex');
  digests[service] = digest(source);
  assert.equal(digest(snapshot), digests[service]);
  environment[`FIXTURE_${service}_JAR`] = snapshot.replaceAll('\\', '/');
}
const keys = generateKeyPairSync('rsa', { modulusLength: 2048 });
mkdirSync(join(runtime, 'keys/jwks'), { recursive: true });
writeFileSync(join(runtime, 'keys/jwt-private.pem'), keys.privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
writeFileSync(join(runtime, 'keys/jwks/dev.pem'), keys.publicKey.export({ type: 'spki', format: 'pem' }));
environment.MYSQL_PWD = demo-piZgJt4oSaqsqA9A9BmR3IPjkP;
function docker(args, input) {
  const result = spawnSync('docker', args, { input, encoding: 'utf8', env: environment,
    maxBuffer: 32 * 1024 * 1024 });
  if (result.status !== 0) {
    writeFileSync(join(runtime, 'docker-error.log'), result.stderr ?? '', { mode: 0o600 });
    throw new Error(`Docker ${args[0]} failed; private diagnostics: ${runtime}`);
  }
  return result.stdout.trim();
}
function compose(args, input) {
  assert.match(project, /^tutor-evidence-[0-9a-f]{12}$/);
  return docker(['compose', '-p', project, '-f', composeFile, ...args], input);
}
function courseSql(sql) {
  return compose(['exec', '-T', 'course-db', 'psql', '-U', 'fixture', '-d', 'courses', '-v', 'ON_ERROR_STOP=1', '-At'], sql);
}
function practicalSql(sql) {
  return compose(['exec', '-T', 'practical-db', 'psql', '-U', 'fixture', '-d', 'practical', '-v', 'ON_ERROR_STOP=1', '-At'], sql);
}
function usersSql(sql) {
  return compose(['exec', '-T', '-e', 'MYSQL_PWD', 'mysql', 'mysql', '-uroot', '-N', 'users'], sql);
}
const checks = [];
const result = { passed: false, services: ['Gateway', 'Users', 'Courses', 'Practical'],
  artifact_sha256: digests, fixtures: 'Disposable seeded users, teaching assignments and tutor ledger; no live T07 or shared-environment claim',
  checks };
let base;
async function request(path, { method = 'GET', body, cookie, bearer, expected = 200, headers = {} } = {}) {
  const response = await fetch(base + path, { method,
    headers: { 'Content-Type': 'application/json', 'X-Request-Id': randomUUID(), 'X-Assessment-Contract': '1.0',
      ...(cookie ? { Cookie: cookie } : {}), ...(bearer ? { Authorization: `Bearer ${bearer}` } : {}), ...headers },
    body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(15000) });
  assert.equal(response.status, expected, `${method} ${path}: expected ${expected}, got ${response.status}`);
  const text = await response.text();
  return { body: text ? JSON.parse(text) : null, headers: response.headers };
}
async function eventually(action, label) {
  const deadline = Date.now() + 180000;
  while (Date.now() < deadline) {
    try { return await action(); } catch { await new Promise(resolve => setTimeout(resolve, 2000)); }
  }
  throw new Error(`Timed out waiting for ${label}`);
}
async function login(user) {
  const first = await request('/api/users/public/auth/login', { method: 'POST',
    body: { email: user.email, password: environment.FIXTURE_PASSWORD } });
  // Read only the disposable mailbox's OTP; Users itself verifies and issues cookies.
  const code = compose(['exec', '-T', 'redis', 'redis-cli', 'GET', `2fa:${user.id}`]);
  assert.match(code, /^\d{6}$/);
  const verified = await request('/api/users/public/auth/2fa/verify', { method: 'POST',
    body: { challenge_id: first.body.challenge_id, code } });
  const accessCookie = verified.headers.getSetCookie().find(value => value.startsWith('fu_at='));
  assert.ok(accessCookie, 'Users did not issue an access cookie');
  return accessCookie.split(';')[0];
}
const actors = Object.fromEntries(['professor', 'readOnly', 'foreign', 'inactive', 'student'].map(name =>
  [name, { id: randomUUID(), email: `${name.toLowerCase()}@fixture.test`, role: name === 'student' ? 'STUDENT' : 'PROFESSOR' }]));
const cohort = randomUUID(), course = randomUUID(), challenge = randomUUID(), attempt = randomUUID();
const emptyAttempt = randomUUID(), historicalAttempt = randomUUID();
const path = id => `/api/practical-challenge/assessment/attempts/${id}/evidence/tutor-interactions`;
const membershipPath = user => `/api/course/course-cohorts/${cohort}/teaching-memberships/${user}`;
const outcomes = ['PENDING', 'COMPLETED', 'BLOCKED', 'UNAVAILABLE', 'TIMED_OUT', 'QUOTA_REJECTED', 'INVALID_RESPONSE', 'ERROR'];
async function check(name, action) {
  await action(); checks.push({ name, passed: true }); console.log(`PASS ${name}`);
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(result, null, 2));
}
try {
  console.log(`Starting isolated laboratory ${project}; evidence: ${runtime}`);
  compose(['up', '-d']);
  base = `http://127.0.0.1:${compose(['port', 'api-gateway', '8080']).split(':').at(-1)}`;
  await eventually(() => request('/api/users/public/v3/api-docs'), 'Users route');
  await eventually(() => request('/api/practical-challenge/public/assessment/consent/current'), 'Practical migrations and route');
  await eventually(() => courseSql('SELECT count(*) FROM course_cohort;'), 'Courses migrations');
  const hash = docker(['run', '--rm', '-i', 'httpd:alpine', 'htpasswd', '-inBC', '12', ''],
    environment.FIXTURE_PASSWORD + '\n').replace(/^:/, '');
  const clientHash = docker(['run', '--rm', '-i', 'httpd:alpine', 'htpasswd', '-inBC', '12', ''],
    environment.FIXTURE_CLIENT_SECRET + '\n').replace(/^:/, '');
  const client = randomUUID();
  usersSql(Object.values(actors).map(user => `INSERT INTO users(id,first_names,last_names,email,password_hash,
    role,account_status,email_verified,must_change_password,first_login,guided_tour_completed,created_at,updated_at)
    VALUES('${user.id}','Fixture','Reader','${user.email}','${hash}','${user.role}','ACTIVE',true,false,false,true,NOW(6),NOW(6));`).join('\n') +
    `INSERT INTO service_clients(id,client_id,secret_hash,description,created_at)
    VALUES('${client}','practical-challenge-service','${clientHash}','Disposable evidence validation',NOW(6));
    INSERT INTO service_client_scopes(service_client_id,scope) VALUES('${client}','course.teaching-membership.read'),('${client}','course.enrollment.read');`);
  courseSql(`INSERT INTO course_base(id,institution_id,name) SELECT '${course}',id,'Fixture course' FROM institution LIMIT 1;
    INSERT INTO course_cohort(id,course_base_id,status,start_date,end_date) VALUES('${cohort}','${course}','ACTIVE','2026-01-01','2026-12-31');
    INSERT INTO course_cohort_professor(course_cohort_id,professor_id,role,is_active) VALUES
    ('${cohort}','${actors.professor.id}','PROFESSOR',true),('${cohort}','${actors.readOnly.id}','PROFESSOR_READ_ONLY',true),
    ('${cohort}','${actors.inactive.id}','PROFESSOR',false);`);
  practicalSql(`INSERT INTO languages(language_id,name) VALUES('fixture-java','JAVA');
    INSERT INTO profiles(profile_id,name,language_id,version,is_active) VALUES('fixture-input-output','fixture-input-output','fixture-java',1,true);
    INSERT INTO challenge_types(challenge_type_id,profile_id,modification_datetime,version,is_active,allow_multifile)
    VALUES('fixture-virtual-code-review-v1','fixture-input-output',CURRENT_TIMESTAMP,1,true,true);
    INSERT INTO practical_challenges(practical_challenge_id,challenge_id,challenge_type_id,statement,repository_url,
    version_commit_sha,user_creator_id,creation_datetime,version) VALUES('${challenge}','${challenge}',
    'fixture-virtual-code-review-v1','Fixture statement','https://example.test/template','${'a'.repeat(40)}','${actors.professor.id}',CURRENT_TIMESTAMP,1);
    INSERT INTO attempts(attempt_id,practical_challenge_id,repository_url,creation_datetime,student_id,course_cohort_id,submission_datetime)
    VALUES('${attempt}','${challenge}','https://example.test/attempt',CURRENT_TIMESTAMP,'${actors.student.id}','${cohort}','2026-10-01T00:00:02Z'),
    ('${emptyAttempt}','${challenge}','https://example.test/empty',CURRENT_TIMESTAMP,'${actors.student.id}','${cohort}',NULL),
    ('${historicalAttempt}','${challenge}','https://example.test/historical',CURRENT_TIMESTAMP,'${actors.student.id}',NULL,'2026-10-01T00:00:02Z');` +
    outcomes.map(outcome => `INSERT INTO tutor_interactions(interaction_id,attempt_id,challenge_id,course_cohort_id,learner_id,
    modality,risk_level,content,created_at,finished_at,outcome,response_message,retry_after)
    VALUES('${randomUUID()}','${attempt}','${challenge}','${cohort}','${actors.student.id}','VIRTUAL_PEER_CODE_REVIEW','LOW',
    'Synthetic question ${outcome}','2026-10-01T00:00:00Z',${outcome === 'PENDING' ? 'NULL' : "'2026-10-01T00:00:01Z'"},
    '${outcome}',${['COMPLETED','BLOCKED'].includes(outcome) ? "'Synthetic provider message'" : 'NULL'},${outcome === 'QUOTA_REJECTED' ? "'3'" : 'NULL'});`).join('\n'));
  const cookies = {};
  for (const [name, actor] of Object.entries(actors)) cookies[name] = await login(actor);
  const token = scope => request('/api/users/public/auth/token', { method: 'POST', body: {
    client_id: 'practical-challenge-service', client_secret: environment.FIXTURE_CLIENT_SECRET,
    grant_type: 'client_credentials', scope, audience: 'course-service' } }).then(response => response.body.access_token);
  const bearer = await token('course.teaching-membership.read');
  await eventually(() => request(membershipPath(actors.professor.id), { bearer }), 'Courses Gateway route');
  await eventually(() => request(path(attempt), { cookie: cookies.professor }), 'fresh professor session');
  practicalSql(`UPDATE tutor_interactions SET origin='guardrail_output', incident_reason='codigo_reemplazado'
    WHERE attempt_id='${attempt}' AND outcome='COMPLETED';`);
  const originalLedger = practicalSql(`SELECT row_to_json(i) FROM tutor_interactions i ORDER BY interaction_id;`);
  const originalAttempt = practicalSql(`SELECT row_to_json(a) FROM attempts a ORDER BY attempt_id;`);
  await check('real M2M membership binds both IDs and is not cached', async () => {
    const response = await request(membershipPath(actors.professor.id), { bearer });
    assert.deepEqual(response.body, { course_cohort_id: cohort, user_id: actors.professor.id, active: true, role: 'PROFESSOR' });
    assert.match(response.headers.get('cache-control') ?? '', /no-store/);
  });
  await check('assigned professor reads every retained outcome on a submitted attempt', async () => {
    const page = (await request(path(attempt), { cookie: cookies.professor })).body;
    assert.deepEqual(page.items.map(item => item.outcome).sort(), [...outcomes].sort());
    for (const item of page.items) {
      assert.equal(item.question, `Synthetic question ${item.outcome}`);
      assert.equal(item.response ?? null, ['COMPLETED', 'BLOCKED'].includes(item.outcome) ? 'Synthetic provider message' : null);
      assert.equal(item.finished_at ?? null, item.outcome === 'PENDING' ? null : '2026-10-01T00:00:01Z');
      assert.equal(item.origin ?? null, item.outcome === 'COMPLETED' ? 'guardrail_output' : null);
      assert.equal(item.incident_reason ?? null, item.outcome === 'COMPLETED' ? 'codigo_reemplazado' : null);
      for (const absent of ['model', 'tokens', 'guardAction', 'expected_solution']) assert.ok(!(absent in item));
    }
  });
  await check('read-only professor and archived cohort remain readable', async () => {
    await request(path(attempt), { cookie: cookies.readOnly });
    courseSql(`UPDATE course_cohort SET status='ARCHIVED' WHERE id='${cohort}';`);
    await request(path(attempt), { cookie: cookies.professor });
  });
  await check('foreign/inactive professors and students cannot read evidence', async () => {
    for (const name of ['foreign', 'inactive', 'student']) await request(path(attempt), { cookie: cookies[name], expected: 403 });
    await request(path(historicalAttempt), { cookie: cookies.professor, expected: 403 });
  });
  await check('person or service with another scope cannot use the M2M operation', async () => {
    await request(membershipPath(actors.professor.id), { cookie: cookies.professor, expected: 403 });
    await request(membershipPath(actors.professor.id), { bearer: await token('course.enrollment.read'), expected: 403 });
    await request('/api/users/public/auth/token', { method: 'POST', body: { client_id: 'practical-challenge-service',
      client_secret: environment.FIXTURE_CLIENT_SECRET, grant_type: 'client_credentials',
      scope: 'ungranted.fixture.scope', audience: 'course-service' }, expected: 400 });
  });
  await check('missing identity and forged identity headers grant no access', async () => {
    await request(path(attempt), { expected: 401, headers: { 'X-Principal-Type': 'user',
      'X-User-Id': actors.professor.id, 'X-User-Roles': 'PROFESSOR' } });
    await request(path(attempt), { cookie: cookies.foreign, expected: 403,
      headers: { 'X-User-Id': actors.professor.id, 'X-User-Roles': 'PROFESSOR' } });
  });
  await check('cursor pagination preserves timestamp ties and empty evidence', async () => {
    const ids = []; let cursor;
    do {
      const page = (await request(path(attempt) + `?limit=2${cursor ? `&cursor=${cursor}` : ''}`, { cookie: cookies.professor })).body;
      ids.push(...page.items.map(item => item.id)); cursor = page.next_cursor;
    } while (cursor);
    assert.equal(ids.length, outcomes.length); assert.equal(new Set(ids).size, outcomes.length);
    await request(path(emptyAttempt) + `?cursor=${ids[0]}`, { cookie: cookies.professor, expected: 400 });
    const empty = (await request(path(emptyAttempt), { cookie: cookies.professor })).body;
    assert.deepEqual(empty.items, []);
  });
  await check('revocation takes effect on the next evidence read', async () => {
    courseSql(`UPDATE course_cohort_professor SET is_active=false WHERE course_cohort_id='${cohort}' AND professor_id='${actors.readOnly.id}';`);
    await request(path(attempt), { cookie: cookies.readOnly, expected: 403 });
  });
  await check('logical cohort deletion denies historical reads', async () => {
    courseSql(`UPDATE course_cohort SET is_active=false WHERE id='${cohort}';`);
    await request(path(attempt), { cookie: cookies.professor, expected: 403 });
    courseSql(`UPDATE course_cohort SET is_active=true WHERE id='${cohort}';`);
  });
  await check('restart preserves request/response/failure evidence', async () => {
    compose(['restart', 'practical-challenge-service']);
    await eventually(() => request(path(attempt), { cookie: cookies.professor }), 'Practical restart');
    assert.equal(practicalSql('SELECT row_to_json(i) FROM tutor_interactions i ORDER BY interaction_id;'), originalLedger);
    assert.equal(practicalSql('SELECT row_to_json(a) FROM attempts a ORDER BY attempt_id;'), originalAttempt);
  });
  await check('Courses outage never grants access', async () => {
    compose(['stop', 'course-service']);
    await request(path(attempt), { cookie: cookies.professor, expected: 503 });
  });
  const audit = practicalSql("SELECT action,outcome,count(*) FROM evidence_access_audit GROUP BY action,outcome ORDER BY outcome;");
  assert.ok(audit.includes('GRANTED') && audit.includes('DENIED'), 'Missing evidence access audit');
  result.audit = audit;
  result.passed = true;
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(result, null, 2));
  console.log(`PASS. Safe evidence: ${join(runtime, 'result.json')}`);
} catch (error) {
  result.error = error.message;
  writeFileSync(join(runtime, 'result.json'), JSON.stringify(result, null, 2));
  try { writeFileSync(join(runtime, 'services.log'), compose(['logs', '--no-color']), { mode: 0o600 }); }
  catch { /* Preserve the original assertion if Docker is unavailable. */ }
  console.error(`FAIL: ${error.message}`); process.exitCode = 1;
} finally {
  compose(['down', '--volumes', '--remove-orphans']);
  console.log(`Removed only disposable project ${project}`);
}
