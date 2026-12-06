import { describe, expect, it } from 'vitest';

import { emptySqlAnswerKey, fromSqlAnswerKeyFile, toSqlAnswerKeyFile } from './sql-answer-key';
import { sqlServerProblems, sqlSetupProblems } from './sql-setup';

const complete = {
  ...emptySqlAnswerKey(),
  schema: 'CREATE TABLE source (id INT);',
  reference: 'SELECT id FROM source',
  datasets: [{ id: 'visible', seed: 'INSERT INTO source VALUES (1);' }],
};

describe('SQL authoring contract', () => {
  it.each(['QUERY', 'DML', 'DDL'] as const)(
    'keeps the exact %s contract and all data through a round trip',
    kind => {
      const key = {
        ...complete,
        kind,
        verifyQuery: kind === 'QUERY' ? '' : 'SELECT id FROM source',
      };
      expect(sqlSetupProblems(key, 'Statement', 'Title')).toEqual([]);
      const wire = JSON.parse(toSqlAnswerKeyFile(key)) as Record<string, unknown>;
      expect(wire['type']).toBe('SQL_QUERY');
      expect(wire['kind']).toBe(kind);
      expect(wire['schema']).toBe(key.schema);
      expect(wire['datasets']).toEqual(key.datasets);
      expect(wire['reference']).toBe(key.reference);
      expect(wire['verify_query']).toBe(kind === 'QUERY' ? undefined : key.verifyQuery);
      expect(fromSqlAnswerKeyFile(toSqlAnswerKeyFile(key))).toEqual(key);
    },
  );

  it.each(['DML', 'DDL'] as const)(
    'requires verification for %s and never allows an empty initial schema',
    kind => {
      const issues = sqlSetupProblems(
        { ...complete, kind, schema: '', verifyQuery: '' },
        'Statement',
        'Title',
      );
      expect(issues.map(issue => issue.field)).toEqual(['schema', 'verifyQuery']);
    },
  );

  it('reports an answer path Practical would refuse, before the key is written', () => {
    expect(sqlSetupProblems({ ...complete, source: 'solution.txt' }, 'Statement', 'Title')).toEqual(
      [{ field: 'source', key: 'sqlSetup.validation.sourceInvalid' }],
    );
    expect(sqlSetupProblems({ ...complete, source: 'starter.sql' }, 'Statement', 'Title')).toEqual([
      { field: 'source', key: 'sqlSetup.validation.sourceReserved' },
    ]);
    expect(
      sqlSetupProblems({ ...complete, source: 'sql/solution.sql' }, 'Statement', 'Title'),
    ).toEqual([]);
  });

  it('does not classify SELECT text as DDL or invent a verification requirement for QUERY', () => {
    expect(sqlSetupProblems(complete, 'Statement', 'Title')).toEqual([]);
    expect((JSON.parse(toSqlAnswerKeyFile(complete)) as { kind: string }).kind).toBe('QUERY');
  });

  it('preserves prior verification, datasets and comparison options across kind changes', () => {
    const prior = {
      ...complete,
      kind: 'DML' as const,
      verifyQuery: 'SELECT id FROM source',
      scoringMode: 'PROPORTIONAL' as const,
      numericTolerance: '0.01',
      ordered: true,
    };
    const query = fromSqlAnswerKeyFile(toSqlAnswerKeyFile({ ...prior, kind: 'QUERY' }))!;
    expect(fromSqlAnswerKeyFile(toSqlAnswerKeyFile({ ...query, kind: 'DML' }))).toEqual(prior);
  });

  it('reads supported case-insensitive backend kinds without silently coercing unknown kinds', () => {
    expect(
      fromSqlAnswerKeyFile(
        JSON.stringify({
          ...(JSON.parse(toSqlAnswerKeyFile(complete)) as Record<string, unknown>),
          kind: 'ddl',
        }),
      )?.kind,
    ).toBe('DDL');
    expect(fromSqlAnswerKeyFile('{"kind":"UNSUPPORTED"}')).toBeUndefined();
  });

  it('rejects duplicate ids, oversized scripts and invalid stored tolerances before serialization', () => {
    const issues = sqlSetupProblems(
      {
        ...complete,
        schema: 'a'.repeat(20_001),
        reference: 'a'.repeat(10_001),
        datasets: [
          { id: 'same', seed: '' },
          { id: 'same', seed: '' },
        ],
        numericTolerance: 'NaN',
      },
      'Statement',
      'Title',
    );
    expect(issues.map(issue => issue.field)).toEqual([
      'schema',
      'reference',
      'datasets',
      'comparison',
    ]);
  });

  it('maps backend completion failures to field messages without displaying technical detail', () => {
    const issues = sqlServerProblems(
      'it is missing: tests/answer-key.yml: schema is required, tests/answer-key.yml: verify_query is required for DDL exercises',
    );
    expect(issues.map(issue => issue.field)).toEqual(['schema', 'verifyQuery']);
    expect(issues.every(issue => issue.key.startsWith('sqlSetup.validation.'))).toBe(true);
  });
  it.each(['', 'NaN', '-1'])(
    'does not turn invalid stored tolerance %s into a valid zero on reload',
    numericTolerance => {
      const reloaded = fromSqlAnswerKeyFile(toSqlAnswerKeyFile({ ...complete, numericTolerance }))!;
      expect(reloaded.numericTolerance).toBe(numericTolerance);
      expect(sqlSetupProblems(reloaded, 'Statement', 'Title').map(issue => issue.field)).toContain(
        'comparison',
      );
    },
  );
});
