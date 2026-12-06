import { numberAttribute } from '@angular/core';

/**
 * Transform for the `chars` input: `chars="8"` and `[chars]="8"` both work, and a missing or
 * non-numeric value (`chars=""`, `chars="abc"`) is dropped instead of producing an invalid
 * `calc()` for `--tpi-chars`.
 */
export function charsAttribute(value: unknown): number | undefined {
  const chars = numberAttribute(value, NaN);
  return Number.isFinite(chars) && chars > 0 ? chars : undefined;
}
