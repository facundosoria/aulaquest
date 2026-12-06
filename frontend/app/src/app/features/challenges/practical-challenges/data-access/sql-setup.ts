import { SqlAnswerKeyDraft, asksVerifyQuery, sqlSourceProblem } from './sql-answer-key';

/** Longest name of a challenge the engine accepts. */
export const SQL_TITLE_MAX_LENGTH = 100;

/** The steps of the wizard, in order. */
export const SQL_SETUP_STEPS = ['statement', 'data', 'grading'] as const;

export type SqlSetupField =
  | 'title'
  | 'statement'
  | 'schema'
  | 'source'
  | 'reference'
  | 'verifyQuery'
  | 'datasets'
  | 'comparison';

/** Localizable authoring issue, never a backend message rendered as UI text. */
export interface SqlSetupIssue {
  readonly field: SqlSetupField;
  readonly key: string;
}

/** Required fields and scalar limits of SqlKeyValidator/SqlLimits, before any write. */
export function sqlSetupProblems(
  key: SqlAnswerKeyDraft,
  statement: string,
  title: string,
): SqlSetupIssue[] {
  const issues: SqlSetupIssue[] = [];
  const add = (field: SqlSetupField, name: string): void => {
    issues.push({ field, key: 'sqlSetup.validation.' + name });
  };
  if (!title.trim()) add('title', 'titleRequired');
  else if (title.trim().length > SQL_TITLE_MAX_LENGTH) add('title', 'titleTooLong');
  if (!statement.trim()) add('statement', 'statementRequired');
  if (!key.schema.trim()) add('schema', 'schemaRequired');
  else if (key.schema.length > 20_000) add('schema', 'schemaTooLong');
  // The answer path moves the exercise to the desktop app: the backend refuses a broken one at
  // creation, so the wizard catches it before writing the key.
  const sourceProblem = sqlSourceProblem(key.source);
  if (sourceProblem === 'invalid') add('source', 'sourceInvalid');
  if (sourceProblem === 'reserved') add('source', 'sourceReserved');
  if (!key.reference.trim()) add('reference', 'referenceRequired');
  else if (key.reference.length > 10_000) add('reference', 'referenceTooLong');
  if (asksVerifyQuery(key.kind)) {
    if (!key.verifyQuery.trim()) add('verifyQuery', 'verifyRequired');
    else if (key.verifyQuery.length > 10_000) add('verifyQuery', 'verifyTooLong');
  }
  if (key.datasets.length < 1 || key.datasets.length > 5) add('datasets', 'datasetsInvalid');
  const ids = new Set<string>();
  for (const dataset of key.datasets) {
    const id = dataset.id.trim();
    if (!/^[A-Za-z0-9_-]{1,40}$/.test(id) || ids.has(id)) add('datasets', 'datasetsInvalid');
    ids.add(id);
    if (dataset.seed.length > 100_000) add('datasets', 'seedTooLong');
  }
  const tolerance = Number(key.numericTolerance);
  if (!key.numericTolerance.trim() || !Number.isFinite(tolerance) || tolerance < 0)
    add('comparison', 'toleranceInvalid');
  return issues;
}

/** Recognizes backend field names without exposing its technical detail to the teacher. */
export function sqlServerProblems(detail: string | undefined): SqlSetupIssue[] {
  if (!detail) return [];
  const fields: readonly [RegExp, SqlSetupField, string][] = [
    [/\bschema(?:\s+is|:)/i, 'schema', 'schemaRejected'],
    [/\breference(?:\s+(?:is|fails|returns)|:)/i, 'reference', 'referenceRejected'],
    [/\bverify_query(?:\s+is|:)/i, 'verifyQuery', 'verifyRejected'],
    [/\bdatasets?\b/i, 'datasets', 'datasetsRejected'],
  ];
  return fields
    .filter(([pattern]) => pattern.test(detail))
    .map(([, field, name]) => ({ field, key: 'sqlSetup.validation.' + name }));
}
