import { RegionalFormatService } from '../../../../core/format';

export type EvidenceDateFormatter = Pick<
  RegionalFormatService,
  'dateTime' | 'time' | 'timeWithSeconds'
>;

/**
 * Formats one backend instant with the active regional settings.
 * @param value ISO-8601 instant, or null/blank when the wire carried none
 * @param formatter regional formatter backed by SYS-02..04
 * @returns the formatted instant, or `?` when there is nothing to format
 */
export function formatEvidenceTimestamp(
  value: string | null | undefined,
  formatter: EvidenceDateFormatter,
): string {
  return value ? formatter.dateTime(value) : '?';
}

/**
 * Formats one backend instant as its time with seconds, for the rows of the trail,
 * where the date is already given by the attempt.
 * @param value ISO-8601 instant, or null/blank when the wire carried none
 * @param formatter regional formatter backed by SYS-02..04
 * @returns the formatted time, or `?` when there is nothing to format
 */
export function formatEvidenceTime(
  value: string | null | undefined,
  formatter: EvidenceDateFormatter,
): string {
  return value ? formatter.timeWithSeconds(value) : '?';
}

/**
 * Formats one backend instant as a time for the chart ticks.
 * @param value ISO-8601 instant
 * @param formatter regional formatter backed by SYS-02..04
 * @returns the formatted time
 */
export function formatEvidenceTick(value: string, formatter: EvidenceDateFormatter): string {
  return formatter.time(value);
}
