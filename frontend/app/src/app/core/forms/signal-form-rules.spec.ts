import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FieldTree, form } from '@angular/forms/signals';
import { describe, expect, it } from 'vitest';

import { requiredText } from './signal-form-rules';

describe('signal-form-rules', () => {
  function nameForm(name: string): FieldTree<{ name: string }> {
    return TestBed.runInInjectionContext(() =>
      form(signal({ name }), path => {
        requiredText(path.name);
      }),
    );
  }

  it.each([
    ['an empty text', ''],
    ['only spaces', '   '],
    ['only a tab and a line break', '\t\n'],
  ])('requiredText_%s_isInvalid', (_case, text) => {
    // GIVEN
    const nameField = nameForm(text).name;

    // WHEN
    const invalid = nameField().invalid();

    // THEN
    expect(invalid).toBe(true);
  });

  it('requiredText_textWithSurroundingSpaces_isValid', () => {
    // GIVEN
    const nameField = nameForm('  OpenAI  ').name;

    // WHEN
    const invalid = nameField().invalid();

    // THEN
    expect(invalid).toBe(false);
  });

  it('requiredText_onlySpaces_reportsBlankNotRequired', () => {
    // GIVEN
    const nameField = nameForm('   ').name;

    // WHEN
    const kinds = nameField()
      .errors()
      .map(error => error.kind);

    // THEN
    expect(kinds).toEqual(['blank']);
  });
});
