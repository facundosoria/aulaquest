import { describe, expect, it } from 'vitest';
import { countDiff, diffLines, diffRecords, diffRows } from './diff';

describe('diffRecords', () => {
  it('returns no entries for identical or empty records', () => {
    expect(diffRecords({}, {})).toEqual([]);
    expect(diffRecords(null, undefined)).toEqual([]);
    expect(diffRecords({ a: 1, b: 'x' }, { b: 'x', a: 1 })).toEqual([]);
  });

  it('reports added, removed and changed keys in a stable order', () => {
    expect(diffRecords({ a: 1, b: 2, c: 3 }, { a: 1, b: 9, d: 4 })).toEqual([
      { key: 'b', type: 'changed', before: 2, after: 9 },
      { key: 'c', type: 'removed', before: 3 },
      { key: 'd', type: 'added', after: 4 },
    ]);
  });

  it('treats null and undefined records as empty', () => {
    expect(diffRecords(null, { a: 1 })).toEqual([{ key: 'a', type: 'added', after: 1 }]);
    expect(diffRecords({ a: 1 }, undefined)).toEqual([{ key: 'a', type: 'removed', before: 1 }]);
  });

  it('distinguishes a missing key from a key set to undefined or null', () => {
    expect(diffRecords({ a: 1 }, { a: undefined })).toEqual([
      { key: 'a', type: 'changed', before: 1, after: undefined },
    ]);
    expect(diffRecords({ a: undefined }, {})).toEqual([
      { key: 'a', type: 'removed', before: undefined },
    ]);
    expect(diffRecords({ a: null }, { a: undefined })).toHaveLength(1);
    expect(diffRecords({ a: undefined }, { a: undefined })).toEqual([]);
  });

  it('compares nested values structurally', () => {
    expect(diffRecords({ o: { x: 1, y: [1, 2] } }, { o: { y: [1, 2], x: 1 } })).toEqual([]);
    expect(diffRecords({ o: { x: 1 } }, { o: { x: 2 } })).toHaveLength(1);
    expect(diffRecords({ l: [1, 2] }, { l: [2, 1] })).toHaveLength(1);
    expect(diffRecords({ l: [1] }, { l: { 0: 1 } })).toHaveLength(1);
  });

  it('compares Date, Map and Set by content', () => {
    expect(
      diffRecords({ d: new Date('2024-01-01Z') }, { d: new Date('2024-01-01T00:00:00Z') }),
    ).toEqual([]);
    expect(diffRecords({ d: new Date(1) }, { d: new Date(2) })).toHaveLength(1);
    expect(diffRecords({ m: new Map([[1, 'a']]) }, { m: new Map([[1, 'a']]) })).toEqual([]);
    expect(diffRecords({ m: new Map([[1, 'a']]) }, { m: new Map([[1, 'b']]) })).toHaveLength(1);
    expect(diffRecords({ s: new Set([1, 2]) }, { s: new Set([2, 1]) })).toEqual([]);
    expect(diffRecords({ s: new Set([1]) }, { s: new Set([2]) })).toHaveLength(1);
  });

  it('handles NaN, -0 and mixed types', () => {
    expect(diffRecords({ n: NaN }, { n: NaN })).toEqual([]);
    expect(diffRecords({ n: 0 }, { n: -0 })).toHaveLength(1);
    expect(diffRecords({ n: 1 }, { n: '1' })).toHaveLength(1);
    expect(diffRecords({ n: 1n }, { n: 1n })).toEqual([]);
  });

  it('ignores the requested keys on both sides', () => {
    expect(
      diffRecords(
        { id: 1, updatedAt: 1, a: 1 },
        { id: 1, updatedAt: 2, a: 2 },
        {
          ignoreKeys: ['updatedAt'],
        },
      ),
    ).toEqual([{ key: 'a', type: 'changed', before: 1, after: 2 }]);
  });

  it('does not mutate its inputs', () => {
    const before = Object.freeze({ a: 1 });
    const after = Object.freeze({ a: 2 });
    expect(() => diffRecords(before, after)).not.toThrow();
  });
});

describe('diffRows', () => {
  interface Row {
    id: number;
    name: string;
    score?: number;
  }

  it('returns no entries for empty or identical sets', () => {
    expect(diffRows([], [])).toEqual([]);
    expect(diffRows(null, undefined)).toEqual([]);
    const rows: Row[] = [{ id: 1, name: 'a' }];
    expect(diffRows(rows, [{ id: 1, name: 'a' }], { key: 'id' })).toEqual([]);
  });

  it('reports added, removed and changed rows by key column', () => {
    const before: Row[] = [
      { id: 1, name: 'a', score: 5 },
      { id: 2, name: 'b' },
      { id: 3, name: 'c' },
    ];
    const after: Row[] = [
      { id: 3, name: 'c' },
      { id: 1, name: 'a', score: 7 },
      { id: 4, name: 'd' },
    ];
    const diff = diffRows(before, after, { key: 'id' });
    expect(diff.map(e => [e.type, e.key])).toEqual([
      ['changed', '1'],
      ['removed', '2'],
      ['added', '4'],
    ]);
    expect(diff[0].changes).toEqual([{ key: 'score', type: 'changed', before: 5, after: 7 }]);
    expect(diff[1].before).toBe(before[1]);
    expect(diff[1].after).toBeUndefined();
    expect(diff[2].after).toBe(after[2]);
    expect(diff[2].before).toBeUndefined();
  });

  it('supports a key function that receives the index', () => {
    const diff = diffRows<Row>([{ id: 1, name: 'a' }], [{ id: 1, name: 'b' }], {
      key: (row, index) => `${row.id}:${index}`,
    });
    expect(diff).toEqual([
      {
        key: '1:0',
        type: 'changed',
        before: { id: 1, name: 'a' },
        after: { id: 1, name: 'b' },
        changes: [{ key: 'name', type: 'changed', before: 'a', after: 'b' }],
      },
    ]);
  });

  it('matches by position when no key is given', () => {
    const diff = diffRows([{ v: 1 }, { v: 2 }], [{ v: 1 }, { v: 3 }, { v: 4 }]);
    expect(diff.map(e => [e.type, e.key])).toEqual([
      ['changed', '1'],
      ['added', '2'],
    ]);
  });

  it('pairs duplicate keys in order of appearance', () => {
    const diff = diffRows(
      [
        { k: 'a', v: 1 },
        { k: 'a', v: 2 },
      ],
      [
        { k: 'a', v: 1 },
        { k: 'a', v: 2 },
        { k: 'a', v: 3 },
      ],
      { key: 'k' },
    );
    expect(diff).toHaveLength(1);
    expect(diff[0]).toMatchObject({ type: 'added', key: 'a', after: { v: 3 } });
  });

  it('reports a removed row when a duplicate key disappears', () => {
    const diff = diffRows([{ k: 'a' }, { k: 'a' }], [{ k: 'a' }], { key: 'k' });
    expect(diff.map(e => e.type)).toEqual(['removed']);
  });

  it('ignores columns', () => {
    expect(
      diffRows([{ id: 1, ts: 1 }], [{ id: 1, ts: 2 }], { key: 'id', ignoreColumns: ['ts'] }),
    ).toEqual([]);
  });

  it('detects added and removed columns as cell changes', () => {
    const diff = diffRows<Record<string, unknown>>([{ id: 1, a: 1 }], [{ id: 1, b: 2 }], {
      key: 'id',
    });
    expect(diff[0].changes).toEqual([
      { key: 'a', type: 'removed', before: 1 },
      { key: 'b', type: 'added', after: 2 },
    ]);
  });

  it('handles result sets where every row changes key', () => {
    const diff = diffRows([{ id: 1 }], [{ id: 2 }], { key: 'id' });
    expect(diff.map(e => [e.type, e.key])).toEqual([
      ['removed', '1'],
      ['added', '2'],
    ]);
  });

  it('treats a missing key column as the string "undefined" without throwing', () => {
    expect(() => diffRows([{ a: 1 }], [{ a: 2 }], { key: 'missing' })).not.toThrow();
  });
});

describe('countDiff', () => {
  it('counts entries by type', () => {
    expect(countDiff([])).toEqual({ added: 0, removed: 0, changed: 0 });
    expect(
      countDiff([{ type: 'added' }, { type: 'added' }, { type: 'removed' }, { type: 'changed' }]),
    ).toEqual({ added: 2, removed: 1, changed: 1 });
    expect(countDiff(diffRecords({ a: 1 }, { a: 2, b: 1 }))).toEqual({
      added: 1,
      removed: 0,
      changed: 1,
    });
  });
});

describe('diffLines', () => {
  it('ignores one trailing line break instead of adding a phantom empty line', () => {
    expect(diffLines('a', 'a\n')).toEqual([
      { type: 'unchanged', text: 'a', beforeLine: 1, afterLine: 1 },
    ]);
    expect(diffLines('a\r\n', 'a')).toHaveLength(1);
  });

  it('treats empty and nullish texts as no lines', () => {
    expect(diffLines(null, '')).toEqual([]);
    expect(diffLines('', 'a')).toEqual([{ type: 'added', text: 'a', afterLine: 1 }]);
  });

  it('reports identical texts as unchanged with line numbers', () => {
    expect(diffLines('a\nb', 'a\r\nb')).toEqual([
      { type: 'unchanged', text: 'a', beforeLine: 1, afterLine: 1 },
      { type: 'unchanged', text: 'b', beforeLine: 2, afterLine: 2 },
    ]);
  });

  it('finds removed, added and kept lines in order', () => {
    const result = diffLines('a\nb\nc\nd', 'a\nc\nx\nd');
    expect(result.map(e => `${e.type}:${e.text}`)).toEqual([
      'unchanged:a',
      'removed:b',
      'unchanged:c',
      'added:x',
      'unchanged:d',
    ]);
    expect(result[1].beforeLine).toBe(2);
    expect(result[3].afterLine).toBe(3);
    expect(result[4]).toMatchObject({ beforeLine: 4, afterLine: 4 });
  });

  it('keeps numbering right when the head and tail are shared', () => {
    const result = diffLines('h\nold\nt', 'h\nnew1\nnew2\nt');
    expect(result.at(-1)).toMatchObject({ text: 't', beforeLine: 3, afterLine: 4 });
  });

  it('falls back to replace for huge differing regions', () => {
    const a = Array.from({ length: 2500 }, (_, i) => `a${i}`).join('\n');
    const b = Array.from({ length: 2500 }, (_, i) => `b${i}`).join('\n');
    const result = diffLines(a, b);
    expect(result.length).toBe(5000);
    expect(result.filter(e => e.type === 'removed').length).toBe(2500);
  });
});
