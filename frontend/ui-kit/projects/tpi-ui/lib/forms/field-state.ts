/**
 * Whether a `focusout` moved focus out of the whole control (the element the listener sits on),
 * as opposed to between two of its parts. Controls use it to emit `touch` for Signal Forms.
 */
export function focusLeft(event: FocusEvent): boolean {
  const host = event.currentTarget as Node | null;
  const next = event.relatedTarget as Node | null;
  return !host || !next || !host.contains(next);
}

/** One validation error of a Signal Forms field, as a control receives it in its `errors` input. */
export interface GenericFieldError {
  /** Text to show, when the rule that produced the error has one. */
  readonly message?: string;
}

/** The message a control shows: its `error` input, else the first field error message once touched. */
export function fieldErrorMessage(
  error: string,
  errors: readonly GenericFieldError[],
  touched: boolean,
): string {
  if (error) return error;
  return touched ? (errors.find(item => item.message)?.message ?? '') : '';
}

/** Whether a control is invalid: its `error` input is set, or its field is touched and invalid. */
export function fieldInvalid(
  error: string,
  errors: readonly GenericFieldError[],
  invalid: boolean,
  touched: boolean,
): boolean {
  return !!error || (touched && (invalid || errors.length > 0));
}
