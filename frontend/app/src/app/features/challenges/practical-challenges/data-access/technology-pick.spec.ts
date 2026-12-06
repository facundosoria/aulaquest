import { describe, expect, it } from 'vitest';

import { TechnologyOption } from './technology-selection.models';
import { type TechnologyPickRow, technologyPickRows } from './technology-pick';

function option(id: string, overrides: Partial<TechnologyOption> = {}): TechnologyOption {
  return {
    id,
    name: id,
    language: null,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: [],
    ...overrides,
  };
}

const JAVA = option('java', { language: 'JAVA' });
const CSHARP = option('csharp', { language: 'CSHARP' });
const ANGULAR = option('angular', { kind: 'frontend' });
const SQL = option('sql-query', { language: 'SQL', kind: 'neutral' });
const H2 = option('h2', { kind: 'persistence' });
const OPTIONS = [JAVA, CSHARP, ANGULAR, SQL, H2];

function rows(
  selection: readonly string[],
  input: Partial<Parameters<typeof technologyPickRows>[0]> = {},
): readonly TechnologyPickRow[] {
  return technologyPickRows({ options: OPTIONS, selection, single: false, reasons: {}, ...input });
}

function row(
  selection: readonly string[],
  id: string,
  input: Partial<Parameters<typeof technologyPickRows>[0]> = {},
): TechnologyPickRow | undefined {
  return rows(selection, input).find(entry => entry.id === id);
}

describe('technologyPickRows', () => {
  it('offers SQL alone as a query exercise and leaves H2 out of the list', () => {
    const sql = row([], 'sql-query');

    expect(sql).toMatchObject({
      group: 'database',
      kind: 'neutral',
      toggleId: 'sql-query',
      checkedId: 'sql-query',
      checked: false,
      persistence: false,
      state: 'available',
    });
    expect(rows([]).some(entry => entry.id === 'h2')).toBe(false);
  });

  it('turns the SQL row into the H2 persistence next to Java', () => {
    expect(row(['java'], 'sql-query')).toMatchObject({
      id: 'sql-query',
      toggleId: 'sql-query',
      checkedId: 'h2',
      kind: 'persistence',
      iconId: 'sql-query',
      checked: false,
      persistence: true,
      state: 'available',
    });
  });

  it('shows the H2 persistence ticked on the SQL row', () => {
    expect(row(['java', 'h2'], 'sql-query')).toMatchObject({
      checked: true,
      persistence: true,
      state: 'available',
    });
  });

  it('keeps the SQL row ticked as persistence when Java is left out with it', () => {
    expect(row(['h2'], 'sql-query')).toMatchObject({ checked: true, persistence: true });
  });

  it('keeps other technologies off while a SQL-only exercise is on', () => {
    expect(row(['sql-query'], 'java')).toMatchObject({ state: 'exclusive', checked: false });
    expect(row(['sql-query'], 'java')?.checked).toBe(false);
    expect(row(['sql-query'], 'sql-query')).toMatchObject({
      state: 'available',
      checked: true,
      persistence: false,
    });
  });

  it('asks for Java first when SQL would be the database of a project that is not Java', () => {
    expect(row(['csharp'], 'sql-query')).toMatchObject({ state: 'needs-java', persistence: false });
    expect(row(['angular'], 'sql-query')).toMatchObject({ state: 'needs-java' });
  });

  it('says the catalog does not offer H2 when Java is picked and there is no persistence entry', () => {
    expect(row(['java'], 'sql-query', { options: [JAVA, SQL] })).toMatchObject({
      state: 'not-offered',
      persistence: false,
    });
  });

  it('carries the backend reason when H2 is unavailable', () => {
    const options = [
      ...OPTIONS.filter(entry => entry.id !== 'h2'),
      { ...H2, available: false, reason: 'No template' },
    ];

    expect(row(['java'], 'sql-query', { options })).toMatchObject({
      state: 'unavailable',
      reason: 'No template',
      persistence: true,
    });
  });

  it('never blocks a row that is already ticked, so it can be removed', () => {
    const options = [
      ...OPTIONS.filter(entry => entry.id !== 'h2'),
      { ...H2, available: false, reason: 'No template' },
    ];

    expect(row(['java', 'h2'], 'sql-query', { options })).toMatchObject({
      state: 'available',
      checked: true,
    });
  });

  it('keeps a standalone H2 row when the catalog lists no SQL', () => {
    const noSql = [JAVA, H2];

    expect(row(['java'], 'h2', { options: noSql })).toMatchObject({
      group: 'application',
      state: 'available',
      checked: false,
    });
    expect(row(['csharp'], 'h2', { options: noSql })).toMatchObject({ state: 'needs-java' });
  });

  it('does not project SQL onto H2 under a type that shows one file', () => {
    expect(row(['java'], 'sql-query', { single: true })).toMatchObject({
      kind: 'neutral',
      toggleId: 'sql-query',
      checkedId: 'sql-query',
      persistence: false,
      checked: false,
    });
  });

  it('never locks the other languages behind SQL under a type that shows one file', () => {
    expect(row(['sql-query'], 'java', { single: true })).toMatchObject({ state: 'available' });
    expect(row(['sql-query'], 'csharp', { single: true })).toMatchObject({ state: 'available' });
  });

  it('reports an unavailable application technology with its reason', () => {
    const options = OPTIONS.map(entry =>
      entry.id === 'angular' ? { ...entry, available: false, reason: 'No frontend stack' } : entry,
    );

    expect(row([], 'angular', { options })).toMatchObject({
      state: 'unavailable',
      reason: 'No frontend stack',
    });
  });

  it('derives every state from the selection it is given', () => {
    const sqlOnly = rows(['sql-query']);
    const javaWithSql = rows(['java', 'h2']);

    expect(sqlOnly.find(entry => entry.id === 'java')).toMatchObject({ state: 'exclusive' });
    expect(javaWithSql.find(entry => entry.id === 'java')).toMatchObject({ state: 'available' });
  });
});
