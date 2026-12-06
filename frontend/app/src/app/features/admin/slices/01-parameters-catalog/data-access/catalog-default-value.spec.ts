import { describe, expect, it } from 'vitest';

import { parseCatalogDefaultValue } from './catalog-default-value';

describe('parseCatalogDefaultValue', () => {
  it('rejects a numeric suffix rather than partially parsing an integer', () => {
    expect(parseCatalogDefaultValue('INTEGER', '3x', false, { min: 1 }).errorKey).toBe(
      'courses.parameters.dynamicValue.errors.integerType',
    );
  });

  it('accepts a declared integer only inside its bounds', () => {
    expect(parseCatalogDefaultValue('INTEGER', '3', false, { min: 1, max: 5 })).toEqual({
      value: 3,
      errorKey: '',
    });
    expect(parseCatalogDefaultValue('INTEGER', '6', false, { max: 5 }).errorKey).toBe(
      'courses.parameters.dynamicValue.errors.numberRange',
    );
  });

  it('uses a boolean value from its checkbox rather than parsing display text', () => {
    expect(parseCatalogDefaultValue('BOOLEAN', '', true, null)).toEqual({
      value: true,
      errorKey: '',
    });
  });

  it('allows an empty string only when the owner explicitly allows blanks', () => {
    expect(parseCatalogDefaultValue('STRING', '', false, { allow_blank: true })).toEqual({
      value: '',
      errorKey: '',
    });
    expect(parseCatalogDefaultValue('STRING', '', false, {}).errorKey).toBe(
      'courses.parameters.dynamicValue.errors.stringBlank',
    );
  });

  it('rejects malformed JSON and applies declared structure rules', () => {
    expect(parseCatalogDefaultValue('ARRAY', '[', false, {}).errorKey).toBe(
      'courses.parameters.invalidJson',
    );
    expect(parseCatalogDefaultValue('ARRAY', '[1]', false, { min_items: 2 }).errorKey).toBe(
      'courses.parameters.dynamicValue.errors.arrayRange',
    );
    expect(parseCatalogDefaultValue('OBJECT', '{"x":2}', false, { required_keys: ['x'] })).toEqual({
      value: { x: 2 },
      errorKey: '',
    });
  });
});
