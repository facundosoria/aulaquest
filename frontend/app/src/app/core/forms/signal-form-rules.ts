import { PathKind, required, SchemaPath, SchemaPathRules, validate } from '@angular/forms/signals';

/**
 * Requires a text field that is not empty nor only spaces. Signal Forms' `required` only
 * rejects the empty text, so "   " would pass and reach the backend.
 *
 * @param path text field of a form schema.
 */
export function requiredText<TPathKind extends PathKind = PathKind.Root>(
  path: SchemaPath<string, SchemaPathRules.Supported, TPathKind>,
): void {
  required(path);
  validate(path, ({ value }) =>
    value() !== '' && value().trim() === '' ? { kind: 'blank' } : null,
  );
}
