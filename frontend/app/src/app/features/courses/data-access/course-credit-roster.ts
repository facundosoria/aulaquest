import {
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
  type Signal,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';

import { debounceTime, distinctUntilChanged, map } from 'rxjs';

import { PAGE_SIZE, persistedPageSize } from '../../../core/pagination';
import { CourseAiCreditsService } from './course-ai-credits.service';
import { canRetryCourseCredits, sameCreditQuery } from './course-ai-credit-context';
import type { CourseCreditQuery, CreditRosterSort } from './course-ai-credit.models';

const SEARCH_DEBOUNCE_MS = 250;

/** State shared by the two course tables that request the roster from LLM. */
export function createCourseCreditRoster(
  query: Signal<CourseCreditQuery | undefined>,
  initialSort: CreditRosterSort,
) {
  const service = inject(CourseAiCreditsService);
  const pageSize = persistedPageSize(PAGE_SIZE.dense);
  const search = signal('');
  const appliedSearch = toSignal(
    toObservable(search).pipe(
      map(text => text.trim().slice(0, 120)),
      debounceTime(SEARCH_DEBOUNCE_MS),
      distinctUntilChanged(),
    ),
    { initialValue: '' },
  );
  const sort = signal<CreditRosterSort>(initialSort);
  const scope = computed(query, { equal: sameCreditQuery });
  const generation = signal(0);
  const filters = computed(() => ({
    query: scope(),
    size: pageSize(),
    search: appliedSearch(),
    sort: sort(),
  }));
  const page = linkedSignal({ source: filters, computation: () => 0 });
  const students = service.rosterResource(() => {
    generation();
    const current = filters();
    return (
      current.query && {
        ...current.query,
        page: page(),
        size: current.size,
        search: current.search,
        sort: current.sort,
      }
    );
  });
  const response = computed(() => (students.hasValue() ? students.value() : undefined));
  const snapshot = () => ({
    query: scope(),
    answer: response(),
    allowed: canRetryCourseCredits(students.error()),
  });
  // Keep the table in place while paging or filtering within the same course and date range.
  const result = linkedSignal<ReturnType<typeof snapshot>, ReturnType<typeof response>>({
    source: snapshot,
    computation: ({ query: current, answer, allowed }, previous) => {
      if (!current || !allowed) return undefined;
      if (previous?.source.query === current) return answer ?? previous?.value;
      return previous?.source.answer === answer ? undefined : answer;
    },
  });
  const total = computed(() => result()?.page.totalItems ?? 0);

  effect(() => {
    if (!scope()) {
      // An idle request does not cancel a pending HTTP read in Angular.
      students.set(undefined);
      return;
    }
    const loaded = response();
    if (loaded?.page.number === page()) {
      const last = Math.max(0, loaded.page.totalPages - 1);
      if (loaded.page.number > last) {
        untracked(() => page.set(last));
      }
    }
  });

  return {
    page,
    pageSize,
    search,
    sort,
    students,
    result,
    total,
    refresh: () => generation.update(value => value + 1),
  };
}
