import { z } from 'zod';
import { API_BASE_PATH } from './pairing';

const sqlValue = z.union([z.string(), z.number(), z.boolean(), z.null()]);
const sqlRow = z.array(sqlValue);
const sqlColumn = z.object({
  name: z.string(),
  type: z.string(),
  primary_key: z.boolean(),
  nullable: z.boolean(),
  references: z.object({ table: z.string(), column: z.string() }).nullable(),
});
const visibleTable = z.object({
  name: z.string(),
  columns: z.array(sqlColumn),
  rows: z.array(sqlRow),
  row_count: z.number().int().nonnegative(),
  truncated: z.boolean(),
});

/** Public student view. Zod strips any unexpected private material from the wire response. */
export const sqlAttemptViewSchema = z.object({
  attempt_id: z.string().min(1),
  challenge_id: z.string().min(1),
  title: z.string(),
  statement: z.string(),
  kind: z.enum(['QUERY', 'DML', 'DDL']),
  schema: z.string(),
  visible_dataset: z.object({ id: z.string(), seed: z.string() }),
  visible_tables: z.array(visibleTable),
  starter: z.string(),
  sql: z.string().nullable(),
  revision: z.number().int().nonnegative(),
  saved_at: z.string().nullable(),
  status: z.enum(['IN_PROGRESS', 'SUBMITTED']),
  deadline: z.string().nullable(),
  submitted_at: z.string().nullable(),
  limits: z.object({
    max_script_chars: z.number().int().positive(),
    max_run_rows: z.number().int().positive(),
    run_timeout_ms: z.number().int().positive(),
    runs_per_minute: z.number().int().positive(),
  }),
});
export type SqlAttemptView = z.output<typeof sqlAttemptViewSchema>;

export const sqlRunSchema = z.discriminatedUnion('status', [
  z.object({
    status: z.literal('OK'),
    columns: z.array(z.string()),
    rows: z.array(sqlRow),
    row_count: z.number().int().nonnegative(),
    truncated: z.boolean(),
    duration_ms: z.number().nonnegative(),
  }),
  z.object({
    status: z.literal('ERROR'),
    duration_ms: z.number().nonnegative(),
    error: z.object({
      kind: z.enum(['REJECTED', 'SCRIPT_ERROR', 'TIMEOUT', 'MEMORY']),
      code: z.string(),
      message: z.string(),
      params: z.record(z.string(), z.unknown()),
      position: z
        .object({ line: z.number().int().positive(), column: z.number().int().positive() })
        .optional(),
    }),
  }),
]);
export type SqlRun = z.output<typeof sqlRunSchema>;

export const sqlSaveSchema = z.object({
  revision: z.number().int().nonnegative(),
  saved_at: z.string(),
});

export const sqlResultSchema = z.object({
  attempt_id: z.string(),
  status: z.string(),
  quality: z.number().nullable().optional(),
  submitted_at: z.string().nullable().optional(),
  items: z.array(
    z.object({
      item_id: z.string(),
      correct: z.boolean(),
      feedback: z
        .object({
          verdict: z.enum(['MATCH', 'DIFFERS', 'ERROR']),
          reason: z.string(),
          message: z.string().optional(),
          params: z.record(z.string(), z.unknown()).optional(),
        })
        .optional(),
    }),
  ),
});
export type SqlResult = z.output<typeof sqlResultSchema>;

export function sqlAttemptPath(attemptId: string): string {
  return `${API_BASE_PATH}/attempts/${encodeURIComponent(attemptId)}`;
}

/**
 * Public view of an SQL attempt whose answer is a file of the student repository (`answer_source` GIT).
 * It has no script and no revision: the answer is the file. Zod strips anything else, so a private
 * member a server sent by mistake (reference, verification query, hidden datasets) never gets through.
 */
export const sqlGitAttemptViewSchema = sqlAttemptViewSchema
  .omit({ sql: true, revision: true, saved_at: true })
  .extend({
    answer_path: z.string().min(1),
    answer_source: z.literal('GIT'),
  });
export type SqlGitAttemptView = z.output<typeof sqlGitAttemptViewSchema>;

/** SQL routes of the assessment namespace: the token of the attempt is the only credential they take. */
export function sqlAssessmentPath(attemptId: string): string {
  return `${API_BASE_PATH}/assessment/attempts/${encodeURIComponent(attemptId)}/sql`;
}
