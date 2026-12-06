// Fixtures del arnés de desarrollo de la pantalla SQL. Nada de esto va a producción: el arnés monta la pantalla real con una
// API falsa para poder VERLA en todos sus estados (y sacar capturas reproducibles).
import type { SqlGitAttemptView, SqlRun } from '@tpi/contracts';
import type { SqlTrialResult } from '../../src/shared/ipc';

const col = (
  name: string,
  type: string,
  extra: Partial<SqlGitAttemptView['visible_tables'][number]['columns'][number]> = {},
): SqlGitAttemptView['visible_tables'][number]['columns'][number] => ({
  name,
  type,
  primary_key: false,
  nullable: true,
  references: null,
  ...extra,
});

const longRows = Array.from({ length: 200 }, (_, index) => [
  index + 1,
  `Employee ${String(index + 1).padStart(3, '0')} with a rather long display name`,
  index % 7 === 0 ? null : 900 + ((index * 37) % 2400),
  (index % 3) + 1,
]);

export const baseView: SqlGitAttemptView = {
  attempt_id: 'attempt-1',
  challenge_id: 'challenge-1',
  title: 'Empleados por encima del umbral',
  statement:
    'La empresa guarda a su personal en tres tablas: `department`, `employee` y `project`.\n\nEscribí una consulta que devuelva dos columnas, `employee` y `department`: el nombre de cada empleado que gana más de 1200 y el nombre de su departamento. Ordená por sueldo descendente y, ante empate, por nombre.',
  kind: 'QUERY',
  schema:
    'CREATE TABLE department (\n  id INT IDENTITY(1,1) PRIMARY KEY,\n  name NVARCHAR(50) NOT NULL\n);\nCREATE TABLE employee (\n  id INT IDENTITY(1,1) PRIMARY KEY,\n  name NVARCHAR(60) NOT NULL,\n  salary DECIMAL(10,2),\n  department_id INT,\n  FOREIGN KEY (department_id) REFERENCES department(id)\n);\nCREATE TABLE project (\n  id INT PRIMARY KEY,\n  title NVARCHAR(80) NOT NULL,\n  lead_id INT,\n  FOREIGN KEY (lead_id) REFERENCES employee(id)\n);',
  visible_dataset: {
    id: 'visible',
    seed: "INSERT INTO department (name) VALUES ('IT'), ('HR'), ('Sales');\nINSERT INTO employee (name, salary, department_id) VALUES\n  ('Ana', 1500.00, 1),\n  ('Bruno', 1100.00, 1),\n  ('Carla', 2300.50, 2),\n  ('Diego', 1200.00, 3),\n  ('Elena', NULL, 3);",
  },
  visible_tables: [
    {
      name: 'department',
      columns: [
        col('id', 'INT', { primary_key: true, nullable: false }),
        col('name', 'NVARCHAR(50)', { nullable: false }),
      ],
      rows: [
        [1, 'IT'],
        [2, 'HR'],
        [3, 'Sales'],
      ],
      row_count: 3,
      truncated: false,
    },
    {
      name: 'employee',
      columns: [
        col('id', 'INT', { primary_key: true, nullable: false }),
        col('name', 'NVARCHAR(60)', { nullable: false }),
        col('salary', 'DECIMAL(10,2)'),
        col('department_id', 'INT', { references: { table: 'department', column: 'id' } }),
      ],
      rows: longRows.slice(0, 50),
      row_count: 1240,
      truncated: true,
    },
    {
      name: 'project',
      columns: [
        col('id', 'INT', { primary_key: true, nullable: false }),
        col('title', 'NVARCHAR(80)', { nullable: false }),
        col('lead_id', 'INT', { references: { table: 'employee', column: 'id' } }),
      ],
      rows: [
        [1, 'Migración a la nube', 3],
        [2, 'Portal del alumno', null],
      ],
      row_count: 2,
      truncated: false,
    },
  ],
  starter: '-- Escribí tu consulta acá\nSELECT\n',
  answer_path: 'solution.sql',
  answer_source: 'GIT',
  status: 'IN_PROGRESS',
  deadline: new Date(Date.now() + 3 * 60 * 60 * 1000).toISOString(),
  submitted_at: null,
  limits: { max_script_chars: 10000, max_run_rows: 200, run_timeout_ms: 3000, runs_per_minute: 30 },
};

export const dmlView: SqlGitAttemptView = {
  ...baseView,
  kind: 'DML',
  title: 'Subir un 10% a Ventas',
};
export const ddlView: SqlGitAttemptView = {
  ...baseView,
  kind: 'DDL',
  title: 'Crear la tabla de auditoría',
};
export const closedView: SqlGitAttemptView = {
  ...baseView,
  status: 'SUBMITTED',
  submitted_at: new Date().toISOString(),
};

const ok = (rows: (string | number | null)[][], truncated = false): SqlRun => ({
  status: 'OK',
  columns: ['employee', 'department', 'salary'],
  rows,
  row_count: truncated ? 200 : rows.length,
  truncated,
  duration_ms: 42,
});

export const results = {
  ok: ok([
    ['Carla', 'HR', 2300.5],
    ['Ana', 'IT', 1500],
    ['Elena', 'Sales', null],
  ]),
  empty: ok([]),
  truncated: ok(
    longRows.map((r) => [String(r[1]), 'IT', r[2] as number | null]),
    true,
  ),
};

const failure = (
  kind: 'REJECTED' | 'SCRIPT_ERROR' | 'TIMEOUT' | 'MEMORY',
  code: string,
  message: string,
  position?: { line: number; column: number },
): SqlRun => ({
  status: 'ERROR',
  duration_ms: 3000,
  error: { kind, code, message, params: {}, ...(position === undefined ? {} : { position }) },
});

export const errors = {
  syntax: failure('SCRIPT_ERROR', 'SYNTAX_ERROR', 'Sintaxis incorrecta cerca de «FORM».', {
    line: 3,
    column: 8,
  }),
  timeout: failure('TIMEOUT', 'TIMEOUT', 'La consulta tardó más que el plazo de la prueba.'),
  memory: failure('MEMORY', 'MEMORY', 'La consulta agotó la memoria de la prueba.'),
  rejected: failure(
    'REJECTED',
    'STATEMENT_NOT_ALLOWED',
    'Esta sentencia no está permitida en los ejercicios.',
  ),
};

export const local = (run: SqlRun): SqlTrialResult => ({ source: 'local', run });
export const server = (run: SqlRun): SqlTrialResult => ({ source: 'server', run });

export const SAMPLE_QUERY =
  'SELECT e.name AS employee, d.name AS department\nFROM employee e\nJOIN department d ON d.id = e.department_id\nWHERE e.salary > 1200\nORDER BY e.salary DESC, e.name;\n';
