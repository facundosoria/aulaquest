import { HttpResourceRef } from '@angular/common/http';
import { computed, signal } from '@angular/core';
import { Mock, vi } from 'vitest';

import { CSAT_KPI_STATUSES, CsatKpi, csatKpiStatus } from '../data-access/csat-kpi.models';
import {
  CourseKpiPage,
  CourseKpiPageQuery,
  CourseKpiSortColumn,
} from '../data-access/kpi-dashboard.service';

/** Value of a course in a sortable column of the Backoffice; null for a hidden one. */
function valueOf(kpi: CsatKpi, column: CourseKpiSortColumn): number | string | null {
  switch (column) {
    case 'satisfied_pct':
      return kpi.satisfiedPct;
    case 'detractor_pct':
      return kpi.detractorPct;
    case 'responses':
      return kpi.responses;
    case 'abstentions':
      return kpi.abstentions;
    case 'nps':
      return kpi.nps?.score ?? null;
    case 'participation':
      return kpi.participation?.ratePct ?? null;
    case 'status':
      return CSAT_KPI_STATUSES.indexOf(csatKpiStatus(kpi));
    case 'course_id':
      return kpi.courseId;
  }
}

/**
 * What `POST /reports/platform/courses/query` answers, as the Backoffice builds it: the courses
 * asked for, in the order asked, sorted by the column with the hidden values last, then paged.
 *
 * @param all KPIs of every course
 * @param query the page asked for
 * @returns the page and the total of the matching courses
 */
export function courseKpiPageOf(all: readonly CsatKpi[], query: CourseKpiPageQuery): CourseKpiPage {
  const positions =
    query.courseIds === null ? null : new Map(query.courseIds.map((id, index) => [id, index]));
  const position = (kpi: CsatKpi): number => positions?.get(kpi.courseId ?? '') ?? 0;
  const byOrder = (left: CsatKpi, right: CsatKpi): number =>
    positions === null
      ? (left.courseId ?? '').localeCompare(right.courseId ?? '')
      : position(left) - position(right);
  const matching = all.filter(kpi => positions === null || positions.has(kpi.courseId ?? ''));
  const { sort } = query;
  const sorted = [...matching].sort((left, right) => {
    if (sort !== null) {
      const a = valueOf(left, sort.column);
      const b = valueOf(right, sort.column);
      if (a !== b) {
        if (a === null || b === null) {
          return a === null ? 1 : -1;
        }
        const sign = sort.direction === 'desc' ? -1 : 1;
        return (
          sign *
          (typeof a === 'number' && typeof b === 'number'
            ? a - b
            : String(a).localeCompare(String(b)))
        );
      }
    }
    return byOrder(left, right);
  });
  const start = query.page * query.size;
  return { items: sorted.slice(start, start + query.size), total: sorted.length };
}

/**
 * A read of `CsatKpiReadService` (the consolidated or one course) that answers `value`.
 *
 * @param value what the Backoffice answers; undefined while nothing came
 * @param error failure of the read; undefined answers the value
 * @param reload stands in for the retry
 * @returns the resource
 */
export function fakeKpiRead(
  value: () => CsatKpi | undefined,
  error: () => unknown = () => undefined,
  reload: Mock = vi.fn(() => true),
): HttpResourceRef<CsatKpi | undefined> {
  return {
    value,
    hasValue: () => error() === undefined && value() !== undefined,
    isLoading: () => false,
    error,
    reload,
  } as unknown as HttpResourceRef<CsatKpi | undefined>;
}

/** The page resource of the KPI service, driven by a fake Backoffice over a list of courses. */
export interface FakeCourseKpiPageBackend {
  /** Stands in for `CsatKpiReadService.coursePageResource`. */
  readonly coursePageResource: (
    query: () => CourseKpiPageQuery | undefined,
  ) => HttpResourceRef<CourseKpiPage | undefined>;
  /** Every query the screen asked, in order. */
  readonly queries: CourseKpiPageQuery[];
  /** Failure of the next reads; undefined answers the page. */
  readonly error: ReturnType<typeof signal<unknown>>;
  /** Whether the page is on its way: no value yet. */
  readonly loading: ReturnType<typeof signal<boolean>>;
  readonly reload: Mock;
}

/**
 * @param all the KPIs of every course the fake Backoffice holds
 * @returns the fake, with the queries it was asked
 */
export function fakeCourseKpiPageBackend(all: () => readonly CsatKpi[]): FakeCourseKpiPageBackend {
  const queries: CourseKpiPageQuery[] = [];
  const error = signal<unknown>(undefined);
  const loading = signal(false);
  const reload = vi.fn(() => true);
  return {
    queries,
    error,
    loading,
    reload,
    coursePageResource: (query): HttpResourceRef<CourseKpiPage | undefined> => {
      const current = computed(() => {
        const asked = query();
        if (asked !== undefined) {
          queries.push(asked);
        }
        return asked;
      });
      const page = computed(() => {
        const asked = current();
        return asked === undefined || loading() ? undefined : courseKpiPageOf(all(), asked);
      });
      const hasValue = computed(() => error() === undefined && page() !== undefined);
      return {
        value: computed(() => {
          if (error() !== undefined) {
            throw new Error('Resource is currently in an error state');
          }
          return page();
        }),
        hasValue,
        isLoading: computed(() => current() !== undefined && loading()),
        error,
        reload,
      } as unknown as HttpResourceRef<CourseKpiPage | undefined>;
    },
  };
}
