/**
 * Merges a component's default texts with the consumer's overrides. Keys set to `undefined`
 * (or a missing `overrides`) keep their default, so a partial `labels` input never blanks a text.
 */
export function mergeLabels<T extends object>(
  defaults: T,
  overrides: Partial<T> | null | undefined,
): T {
  const defined = Object.fromEntries(
    Object.entries(overrides ?? {}).filter(([, value]) => value !== undefined),
  );
  return { ...defaults, ...defined } as T;
}
