import { describe, expect, it } from 'vitest';

import { parseJsonValue, stringifyValue } from './course-parameter-json';

describe('course parameter JSON', () => {
  it('writes a value indented, and an unset one as empty text', () => {
    expect(stringifyValue({ initial_lives: 3 })).toBe('{\n  "initial_lives": 3\n}');
    expect(stringifyValue(5)).toBe('5');
    expect(stringifyValue(undefined)).toBe('');
  });

  it('reads an object with the same kind as the current value, keeping its keys', () => {
    expect(parseJsonValue('{"initial_lives": 5, "max_lives": 6}', { initial_lives: 3 })).toEqual({
      ok: true,
      value: { initial_lives: 5, max_lives: 6 },
    });
  });

  it('reads a number, a text and a list when the current value has that kind', () => {
    expect(parseJsonValue('7', 3)).toEqual({ ok: true, value: 7 });
    expect(parseJsonValue('"mensual"', 'anual')).toEqual({ ok: true, value: 'mensual' });
    expect(parseJsonValue('[1,2]', [3])).toEqual({ ok: true, value: [1, 2] });
  });

  it('reports a syntax problem with its detail', () => {
    const result = parseJsonValue('{"a": ', { a: 1 });

    expect(result).toMatchObject({ ok: false, reason: 'syntax' });
    expect(result.ok === false && result.reason === 'syntax' && result.detail).not.toBe('');
  });

  it('treats empty text as a syntax problem', () => {
    expect(parseJsonValue('', 3)).toMatchObject({ ok: false, reason: 'syntax' });
  });

  it.each([
    ['a number for an object', '5', { a: 1 }],
    ['a list for an object', '[1]', { a: 1 }],
    ['an object for a list', '{"a":1}', [1]],
    ['a text for a number', '"3"', 3],
    ['null for a number', 'null', 3],
  ])('rejects %s', (_label, text, current) => {
    expect(parseJsonValue(text, current)).toEqual({ ok: false, reason: 'type' });
  });

  it('rejects a field left as null, which would be saved without a value', () => {
    const current = { initial_lives: 3, max_lives: 3 };

    expect(parseJsonValue('{"initial_lives": null, "max_lives": 3}', current, 'PAR-12')).toEqual({
      ok: false,
      reason: 'blank',
      fields: ['initial_lives'],
    });
  });

  it.each([
    ['a missing field', '{"initial_lives": 3}'],
    ['an extra field', '{"initial_lives": 3, "max_lives": 3, "bonus": 1}'],
    ['a renamed field', '{"initial_lives": 3, "lives": 3}'],
  ])('keeps the fields of a fixed-field parameter: rejects %s', (_label, text) => {
    expect(parseJsonValue(text, { initial_lives: 3, max_lives: 3 }, 'PAR-12')).toEqual({
      ok: false,
      reason: 'fields',
      fields: ['initial_lives', 'max_lives'],
    });
  });

  it('accepts the fixed fields in any order', () => {
    expect(
      parseJsonValue(
        '{"max_lives": 5, "initial_lives": 4}',
        { initial_lives: 3, max_lives: 3 },
        'PAR-12',
      ),
    ).toEqual({ ok: true, value: { max_lives: 5, initial_lives: 4 } });
  });

  it.each(['PAR-01', 'PAR-02', 'PAR-09'])('lets %s add and drop options', key => {
    expect(parseJsonValue('{"easy": 10, "legendary": 99}', { easy: 10, hard: 30 }, key)).toEqual({
      ok: true,
      value: { easy: 10, legendary: 99 },
    });
  });
});
