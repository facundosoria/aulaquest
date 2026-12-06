import { formatPlatformNumber } from '../../../../core/format';

/**
 * Writes a percentage with the separators of the active language ("63,64" in Spanish), up to two
 * decimals.
 */
export function percentFormatter(locale?: string | null): (value: number) => string {
  return value => formatPlatformNumber(value, '1.0-2', locale);
}
