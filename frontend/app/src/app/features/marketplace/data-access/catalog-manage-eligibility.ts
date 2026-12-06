import { CohortRole, CourseCohortItem } from '../../courses/data-access/course-cohort.models';
import type { RegionalFormatService } from '../../../core/format';

/** Reason a cohort's catalog cannot be managed by the current professor. */
export type CatalogManageBlock = 'ARCHIVED' | 'READ_ONLY';

/**
 * Whether the current professor may manage a cohort's catalog vitrina.
 * ARCHIVED takes precedence over READ_ONLY when both apply.
 */
export type CatalogManageEligibility =
  { readonly canManage: true } | { readonly canManage: false; readonly reason: CatalogManageBlock };

/** Dictionary key of the label shown next to a blocked cohort card instead of the manage action. */
export const CATALOG_MANAGE_BLOCK_KEYS: Record<CatalogManageBlock, string> = {
  ARCHIVED: 'marketplace.misc.vitrina.block.ARCHIVED',
  READ_ONLY: 'marketplace.misc.vitrina.block.READ_ONLY',
};

/** Whether Courses closed the cohort: its market is read-only. The single definition of "closed". */
export function isCohortClosed(cohort: Pick<CourseCohortItem, 'status'>): boolean {
  return cohort.status === 'ARCHIVED';
}

/**
 * Pure eligibility rule: a cohort can be managed unless it is archived or the
 * professor only holds read-only access. ARCHIVED is checked first, so an
 * archived + read-only cohort reports ARCHIVED.
 */
export function catalogManageEligibility(
  cohort: Pick<CourseCohortItem, 'status' | 'professorRole'>,
): CatalogManageEligibility {
  if (isCohortClosed(cohort)) {
    return { canManage: false, reason: 'ARCHIVED' };
  }
  if (cohort.professorRole === CohortRole.ReadOnlyProfessor) {
    return { canManage: false, reason: 'READ_ONLY' };
  }
  return { canManage: true };
}

/**
 * Formats a cohort's start/end period as `DD/MM/YYYY — DD/MM/YYYY` (the order of the
 * parts follows SYS-03). The date is read from the string and formatted in UTC, never in
 * local time, because date-only ISO strings parse as UTC and would shift by a day in UTC-3.
 */
export function formatCohortPeriod(
  startDate: string,
  endDate: string,
  format: Pick<RegionalFormatService, 'date'>,
): string {
  const start = formatCalendarDay(startDate, format);
  const end = formatCalendarDay(endDate, format);
  if (start === '—' && end === '—') {
    return '—';
  }
  return `${start} — ${end}`;
}

function formatCalendarDay(dateStr: string, format: Pick<RegionalFormatService, 'date'>): string {
  const day = /^\d{4}-\d{2}-\d{2}(?:T|$)/.test(dateStr ?? '') ? dateStr.slice(0, 10) : null;
  return day ? format.date(day, 'UTC') : '—';
}
