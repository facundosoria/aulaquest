/** The slice of a Signal Forms field `errorOf` reads. */
export interface FieldErrors {
  touched(): boolean;
  errors(): readonly { readonly kind: string }[];
}

/**
 * First error of a field, translated, once the field was touched. A field that was not touched
 * yet shows nothing, so the user never sees an error before reaching the field.
 *
 * @param field field of a Signal Forms form, e.g. `form.email()`.
 * @param key i18n prefix; the error `kind` picks the key, e.g. `profile.whitelist.errors.email`
 *   plus `required` gives `profile.whitelist.errors.email.required`.
 * @param translate usually `i18n.t` from `I18nPort`.
 */
export function errorOf(
  field: FieldErrors,
  key: string,
  translate: (key: string) => string,
): string {
  const first = field.touched() ? field.errors()[0] : undefined;
  return first ? translate(`${key}.${first.kind}`) : '';
}
