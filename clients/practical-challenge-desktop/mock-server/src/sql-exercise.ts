/**
 * The SQL exercise the mock hands out for `MOCK_STACK=sql`: what Practical answers for an attempt whose answer
 * lives in the student repository (`exercise_kind: "SQL"`). Development only. Running a script on the student
 * machine is NOT simulated here: the app does that locally with the `sandbox-sql-h2` image.
 */

/** The attempt the SQL mode pairs (distinct from the default one, so its workspace volume is new). */
export const SQL_ATTEMPT_ID = 'sql-1001';

/** The file the student edits; Practical's default when the key names none. */
export const SQL_ANSWER_PATH = 'starter.sql';

/**
 * Test digest for the mock only: it is not a published image and never resolves in a registry. It exists
 * so the exchange shape can be exercised without inventing a real digest; a clean machine can override
 * it with `MOCK_SQL_RUNNER_IMAGE` set to the real `repository@sha256:...`.
 */
const MOCK_SQL_RUNNER_IMAGE =
  process.env['MOCK_SQL_RUNNER_IMAGE'] ||
  `registro.example.invalid/aulaquest/sandbox-sql-h2@sha256:${'0123456789abcdef'.repeat(4)}`;

/**
 * A stack with nothing to run on the student machine (`SqlGitExchangeSupport.NO_EXECUTION_STACK`) and the
 * runner image the Desktop pulls for the local SQL trial.
 */
export const SQL_NO_EXECUTION_STACK = {
  schema_version: 1,
  toolchains: [],
  // MOCK: the Desktop pulls this before opening the SQL screen. The default is a clearly fake digest.
  runner_images: [{ name: 'sql', image: MOCK_SQL_RUNNER_IMAGE }],
  services: [],
  ports: [],
  network: { egress: 'NONE', hosts: [] },
} as const;

const STUDENTS: readonly (readonly [number, string, number])[] = [
  [1, 'Ana', 9],
  [2, 'Bruno', 6],
  [3, 'Carla', 8],
  [4, 'Diego', 4],
  [5, 'Elena', 10],
];

const SCHEMA =
  'CREATE TABLE students (id INT PRIMARY KEY, name VARCHAR(50) NOT NULL, grade INT NOT NULL);';

const SEED = STUDENTS.map(
  ([id, name, grade]) =>
    `INSERT INTO students VALUES (${String(id)}, '${name}', ${String(grade)});`,
).join('\n');

export interface SqlViewState {
  readonly attemptId: string;
  readonly submitted: boolean;
  readonly deadline: string;
  readonly submittedAt: string | null;
}

/** `GET /assessment/attempts/{id}/sql`: the same fields as Practical's `SqlGitAttemptViewResponse`. */
export function sqlAttemptView(state: SqlViewState): Record<string, unknown> {
  return {
    attempt_id: state.attemptId,
    challenge_id: 'sql-challenge-1',
    title: 'Approved students',
    statement:
      'List the name and the grade of every student whose grade is 7 or higher, best grade first.',
    kind: 'QUERY',
    schema: SCHEMA,
    visible_dataset: { id: 'students-visible', seed: SEED },
    visible_tables: [
      {
        name: 'students',
        columns: [
          { name: 'id', type: 'INTEGER', primary_key: true, nullable: false, references: null },
          {
            name: 'name',
            type: 'VARCHAR(50)',
            primary_key: false,
            nullable: false,
            references: null,
          },
          { name: 'grade', type: 'INTEGER', primary_key: false, nullable: false, references: null },
        ],
        rows: STUDENTS.map(([id, name, grade]) => [id, name, grade]),
        row_count: STUDENTS.length,
        truncated: false,
      },
    ],
    starter: '--Write here\n',
    answer_path: SQL_ANSWER_PATH,
    answer_source: 'GIT',
    status: state.submitted ? 'SUBMITTED' : 'IN_PROGRESS',
    deadline: state.deadline,
    submitted_at: state.submittedAt,
    limits: {
      max_script_chars: 20_000,
      max_run_rows: 200,
      run_timeout_ms: 3_000,
      runs_per_minute: 30,
    },
  };
}

/**
 * `POST /assessment/attempts/{id}/sql/run` (the server trial behind "Verify"): a plausible answer, not an engine.
 * An empty script is rejected; anything else answers the approved students.
 */
export function sqlRunResult(sql: unknown): Record<string, unknown> {
  if (typeof sql !== 'string' || sql.replace(/--.*$/gm, '').trim() === '') {
    return {
      status: 'ERROR',
      duration_ms: 1,
      error: {
        kind: 'REJECTED',
        code: 'EMPTY_SCRIPT',
        message: 'The script has no statement to run.',
        params: {},
      },
    };
  }
  const approved = STUDENTS.filter(([, , grade]) => grade >= 7).sort((a, b) => b[2] - a[2]);
  return {
    status: 'OK',
    columns: ['NAME', 'GRADE'],
    rows: approved.map(([, name, grade]) => [name, grade]),
    row_count: approved.length,
    truncated: false,
    duration_ms: 12,
  };
}
