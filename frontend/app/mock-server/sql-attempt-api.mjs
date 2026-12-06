/**
 * Opt-in mock of the SQL attempts (`SQL_QUERY`) of tpi-practical-challenge, for local development
 * ONLY. It serves everything the student screen needs, with the JSON of the backend contract
 * (`docs/app_doc/sql-challenges.md` of the backend, copied to `sql-attempt-fixtures/`).
 *
 * Enabled with `--sql-attempts` (`npm run mock:sql`). See DEV_MODE.md for the whole recipe.
 *
 * The mock runs no SQL: a trial run answers a canned result of the attempt, unless the script holds a
 * trigger word (any case, checked in this order):
 *   ratelimit   -> 429 sql-rate-limited (RETRY_AFTER_SECONDS)   busy        -> 503 sql-busy
 *   syntax      -> SYNTAX_ERROR with a position                 boom        -> COLUMN_NOT_FOUND with suggestion
 *   forbidden   -> STATEMENT_NOT_ALLOWED                        unsupported -> UNSUPPORTED_SYNTAX (FULL_JOIN)
 *   constraint  -> CONSTRAINT_VIOLATION                         timeout     -> TIMEOUT
 *   memory      -> MEMORY                                       reject      -> REJECTED with no code (an older back)
 *   legacy      -> SCRIPT_ERROR with no code (an older back)    big         -> more than 200 rows, truncated
 *   slow        -> the answer takes 3 s (combines with the others)
 * Two more are only for the autosave and the submit: `stale` in the script -> 409 stale-answer when
 * it is saved, `busy` -> 503 sql-busy when it is submitted (nothing changes), `correct` -> the
 * submit grades every dataset as MATCH (quality 100) instead of the example with reasons (quality 25).
 *
 * Attempts (ids are fixed):
 *   sql-query-demo    QUERY, open, with a deadline in 5 hours and a half
 *   sql-dml-demo      DML, open, no starter
 *   sql-ddl-demo      DDL, open, with a starter
 *   sql-graded-demo   QUERY, already submitted and graded
 *   sql-expired-demo  QUERY, deadline passed: read only, graded by the "deadline job"
 *
 * State (saved script, revision, status) lives in memory; `GET /api/practical-challenge/dev/sql-attempts/reset`
 * or a restart brings the attempts back to their first state. The fixture files are read on every
 * request, so editing a JSON is enough: no restart needed.
 */
import { readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const FIXTURES = path.join(path.dirname(fileURLToPath(import.meta.url)), 'sql-attempt-fixtures');
const BASE = '/api/practical-challenge';

/** Seconds a rate-limited run has to wait: short, so the countdown can be watched. */
const RETRY_AFTER_SECONDS = 10;
const SLOW_MS = 3000;
const BIG_ROWS = 350;
const HOURS_5_MS = 5.5 * 3600 * 1000;

const read = name => JSON.parse(readFileSync(path.join(FIXTURES, name), 'utf8'));

/** Attempts of the mock: which view and which canned run result each one has. */
const ATTEMPTS = {
  'sql-query-demo': { view: 'attempt-view.json', run: 'run-ok.json', deadlineInMs: HOURS_5_MS },
  'sql-dml-demo': { view: 'attempt-view-dml.json', run: 'run-ok-dml.json' },
  'sql-ddl-demo': { view: 'attempt-view-ddl.json', run: 'run-ok-ddl.json' },
  'sql-graded-demo': {
    view: 'attempt-view.json',
    run: 'run-ok.json',
    graded: true,
  },
  'sql-expired-demo': {
    view: 'attempt-view.json',
    run: 'run-ok.json',
    deadlineInMs: -3600 * 1000,
  },
};

/** Mutable state per attempt id. */
const state = new Map();

const stateOf = id => {
  if (!state.has(id)) {
    const config = ATTEMPTS[id];
    const graded = config.graded === true;
    state.set(id, {
      sql: graded ? read('autosave-request.json').sql : null,
      revision: graded ? 3 : 0,
      savedAt: graded ? '2026-10-22T14:02:00Z' : null,
      status: graded ? 'SUBMITTED' : 'IN_PROGRESS',
      submittedAt: graded ? '2026-10-22T14:03:10Z' : null,
      deadline:
        config.deadlineInMs === undefined
          ? null
          : new Date(Date.now() + config.deadlineInMs).toISOString(),
      matched: false,
    });
  }
  return state.get(id);
};

const isExpired = current => current.deadline !== null && Date.parse(current.deadline) < Date.now();

const problem = (res, status, body, headers = {}) => {
  for (const [name, value] of Object.entries(headers)) res.setHeader(name, value);
  res.status(status).type('application/problem+json').send(JSON.stringify(body));
};

const sqlView = (id, current) => ({
  ...read(ATTEMPTS[id].view),
  attempt_id: id,
  sql: current.sql,
  revision: current.revision,
  saved_at: current.savedAt,
  status: current.status,
  submitted_at: current.submittedAt,
  deadline: current.deadline,
});

const hasWord = (script, word) => script.toLowerCase().includes(word);

/** Rows of the `big` trigger: more than the 200 a run returns. */
const bigResult = () => ({
  status: 'OK',
  columns: ['n', 'label', 'even'],
  rows: Array.from({ length: 200 }, (_, index) => [
    index + 1,
    `row ${index + 1}`,
    (index + 1) % 2 === 0,
  ]),
  row_count: 200,
  truncated: true,
  duration_ms: 87,
});

/** The grade the submit stores: the contract example, or a perfect one with the word `correct`. */
const gradeOf = (id, current) => {
  const graded = read(current.matched ? 'result-matched.json' : 'result-graded.json');
  return { ...graded, attempt_id: id, submitted_at: current.submittedAt };
};

/** Why a write (autosave, run, submit) is refused for the attempt, or null when it is open. */
const closedReason = current => {
  if (current.status === 'SUBMITTED') return 'attempt-frozen';
  return isExpired(current) ? 'deadline-passed' : null;
};

const closedProblem = (res, reason) =>
  problem(res, 409, {
    type: `https://tpi.utn.frc/errors/${reason}`,
    status: 409,
    title: 'Conflict',
    detail:
      reason === 'attempt-frozen'
        ? 'The attempt was already submitted'
        : 'The deadline of the attempt passed',
  });

/**
 * Answer of a trial run for the script, with the delay it takes.
 * @param {string} id attempt id
 * @param {string} script the script of the student
 * @returns {{ delayMs: number, status: number, body: object, headers?: object }}
 */
const runOutcome = (id, script) => {
  const delayMs = hasWord(script, 'slow') ? SLOW_MS : 0;
  if (hasWord(script, 'ratelimit')) {
    return {
      delayMs,
      status: 429,
      body: { ...read('error-rate-limited.json'), retry_after_seconds: RETRY_AFTER_SECONDS },
      headers: { 'Retry-After': String(RETRY_AFTER_SECONDS) },
    };
  }
  if (hasWord(script, 'busy')) {
    return { delayMs, status: 503, body: read('error-busy.json'), headers: { 'Retry-After': '5' } };
  }
  const answer = file => ({ delayMs, status: 200, body: read(file) });
  const byWord = [
    ['syntax', 'run-error-syntax.json'],
    ['boom', 'run-error-column.json'],
    ['forbidden', 'run-error-forbidden.json'],
    ['unsupported', 'run-error-unsupported.json'],
    ['constraint', 'run-error-constraint.json'],
    ['timeout', 'run-error-timeout.json'],
    ['memory', 'run-error-memory.json'],
    ['reject', 'run-error-rejected.json'],
    ['legacy', 'run-error-script.json'],
  ];
  const hit = byWord.find(([word]) => hasWord(script, word));
  if (hit) return answer(hit[1]);
  if (hasWord(script, 'big')) return { delayMs, status: 200, body: bigResult() };
  return answer(ATTEMPTS[id].run);
};

/**
 * Registers the SQL attempt routes. Call it before the case-conversion middleware of the mock: the
 * SQL endpoints travel in snake_case untouched, like the real service, and the attempt detail is
 * already in camelCase.
 * @param {import('express').Express} app the mock app
 * @param {{ requireSession: (req: object, res: object) => object | null }} deps session check
 */
export function registerSqlAttemptMock(app, { requireSession }) {
  const attemptRoutes = `${BASE}/attempts/:id`;
  // Anything for another attempt (the launch mock, the real backend) goes on to the next handler.
  const own = (req, res, next) => (ATTEMPTS[req.params.id] ? next() : next('route'));
  const guarded = handler => [
    own,
    (req, res) => {
      if (requireSession(req, res)) handler(req, res, stateOf(req.params.id));
    },
  ];

  app.get(`${BASE}/dev/sql-attempts/reset`, (req, res) => {
    state.clear();
    res.json({ reset: Object.keys(ATTEMPTS) });
  });

  app.get(
    attemptRoutes,
    ...guarded((req, res, current) => {
      const id = req.params.id;
      const view = sqlView(id, current);
      res.json({
        id,
        practicalChallengeId: view.challenge_id,
        challengeTitle: view.title,
        statement: view.statement,
        challengeRepositoryUrl: null,
        challengeVersionCommitSha: null,
        status: current.status === 'SUBMITTED' ? 'SUBMITTED' : 'STARTED',
        resolutionMode: 'INLINE',
        creationDatetime: '2026-10-22T13:00:00Z',
      });
    }),
  );

  app.get(
    `${attemptRoutes}/sql`,
    ...guarded((req, res, current) => res.json(sqlView(req.params.id, current))),
  );

  // The generic inline view tells the page the type of the attempt; the content comes from /sql.
  app.get(
    `${attemptRoutes}/inline`,
    ...guarded((req, res, current) => {
      const view = sqlView(req.params.id, current);
      res.json({
        attempt_id: view.attempt_id,
        challenge_id: view.challenge_id,
        challenge_type: 'SQL_QUERY',
        title: view.title,
        statement: view.statement,
        source: '',
        line_count: 0,
        blanks: [],
        answer: { sql: current.sql },
        revision: current.revision,
        saved_at: current.savedAt,
        status: current.status,
        deadline: current.deadline,
        submitted_at: current.submittedAt,
      });
    }),
  );

  app.post(
    `${attemptRoutes}/sql/run`,
    ...guarded((req, res, current) => {
      const closed = closedReason(current);
      if (closed) return closedProblem(res, closed);
      const script = typeof req.body?.sql === 'string' ? req.body.sql : null;
      if (script === null) {
        return problem(res, 400, {
          type: 'https://tpi.utn.frc/errors/malformed-request-body',
          status: 400,
          title: 'Bad Request',
          detail: 'The body has no sql',
        });
      }
      const outcome = runOutcome(req.params.id, script);
      setTimeout(() => {
        if (outcome.status === 200) res.json(outcome.body);
        else problem(res, outcome.status, outcome.body, outcome.headers);
      }, outcome.delayMs);
    }),
  );

  app.put(
    `${attemptRoutes}/answer`,
    ...guarded((req, res, current) => {
      const closed = closedReason(current);
      if (closed) return closedProblem(res, closed);
      const { revision, sql } = req.body ?? {};
      if (typeof sql !== 'string' || sql.length > 10000) {
        return problem(res, 400, {
          type: 'https://tpi.utn.frc/errors/invalid-inline-answer',
          status: 400,
          title: 'Bad Request',
          detail: 'The script is missing or longer than 10000 characters',
        });
      }
      if (revision !== current.revision || hasWord(sql, 'stale')) {
        return problem(res, 409, {
          type: 'https://tpi.utn.frc/errors/stale-answer',
          status: 409,
          title: 'Conflict',
          detail: 'The answer was saved from another place',
        });
      }
      current.sql = sql;
      current.revision += 1;
      current.savedAt = new Date().toISOString();
      current.matched = hasWord(sql, 'correct');
      res.json({ revision: current.revision, saved_at: current.savedAt });
    }),
  );

  app.post(
    `${attemptRoutes}/answer/submit`,
    ...guarded((req, res, current) => {
      const closed = closedReason(current);
      if (closed) return closedProblem(res, closed);
      if (hasWord(current.sql ?? '', 'busy')) {
        return problem(res, 503, read('error-busy.json'), { 'Retry-After': '5' });
      }
      current.status = 'SUBMITTED';
      current.submittedAt = new Date().toISOString();
      res.json(gradeOf(req.params.id, current));
    }),
  );

  app.get(
    `${attemptRoutes}/inline/result`,
    ...guarded((req, res, current) => {
      // An expired attempt is graded by the deadline job: the result exists once the time passed.
      const graded = current.status === 'SUBMITTED' || isExpired(current);
      if (!graded) {
        return res.json({ attempt_id: req.params.id, status: 'IN_PROGRESS', items: [] });
      }
      res.json(gradeOf(req.params.id, current));
    }),
  );
}
