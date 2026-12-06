import { computed, linkedSignal, type Signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { map, type Observable } from 'rxjs';

import { canRetryCourseCredits } from './course-ai-credit-context';

export interface CreditHistoryRequest {
  readonly cohortId: string;
  readonly url: string;
  readonly params: Record<string, string>;
}

interface HistoryPage<T> {
  readonly items: readonly T[];
  readonly nextCursor: string | null;
}

export interface CreditHistoryRead<T> {
  readonly window: Signal<HistoryPage<T> | undefined>;
  readonly page: Signal<number>;
  readonly navigationTotal: Signal<number>;
  readonly error: Signal<unknown>;
  readonly isLoading: Signal<boolean>;
  goToPage(page: number): boolean;
  reload(): void;
  refreshLatest(): void;
}

/** Keeps one visible page and the cursors needed to navigate back through it. */
export function createCreditHistory<T>(
  request: () => CreditHistoryRequest | undefined,
  size: Signal<number>,
  read: (
    request: CreditHistoryRequest,
    limit: number,
    cursor?: string,
  ) => Observable<HistoryPage<T>>,
): CreditHistoryRead<T> {
  const scope = computed(
    () => {
      const value = request();
      return value ? { request: value, size: size() } : undefined;
    },
    { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) },
  );

  const cursors = linkedSignal({
    source: scope,
    computation: (): readonly (string | undefined)[] => [undefined],
  });
  const history = rxResource({
    params: () => {
      const current = scope();
      return current && { scope: current, cursors: cursors() };
    },
    stream: ({ params }) =>
      read(params.scope.request, params.scope.size, params.cursors.at(-1)).pipe(
        map(page => {
          if (page.nextCursor !== null && params.cursors.includes(page.nextCursor))
            throw new Error('Repeated credit history cursor');
          return { ...params, page };
        }),
      ),
  });

  const snapshot = () => ({
    scope: scope(),
    result: history.hasValue() ? history.value() : undefined,
    allowed: canRetryCourseCredits(history.error()),
  });
  const retained = linkedSignal<ReturnType<typeof snapshot>, ReturnType<typeof history.value>>({
    source: snapshot,
    computation: (current, previous) => {
      if (!current.allowed) return undefined;
      if (current.result && current.result.scope === current.scope) return current.result;
      return current.scope === previous?.source.scope ? previous?.value : undefined;
    },
  });
  const window = computed(() => retained()?.page);
  const page = computed(() => (retained()?.cursors.length ?? 1) - 1);
  const navigationTotal = computed(() => {
    const visible = window();
    if (!visible) return 0;
    // Give the kit a bound for the reachable pages. The total for the history is unknown.
    return page() * size() + (visible.nextCursor === null ? visible.items.length : size() + 1);
  });
  const reload = (): void => {
    if (!history.isLoading()) history.reload();
  };

  return {
    window,
    page,
    navigationTotal,
    isLoading: history.isLoading,
    error: history.error,
    goToPage: (index): boolean => {
      const visible = retained();
      if (!visible || history.isLoading() || index < 0 || index === page()) return false;
      if (index < visible.cursors.length) {
        cursors.set(visible.cursors.slice(0, index + 1));
        return true;
      }
      if (index !== visible.cursors.length || visible.page.nextCursor === null) return false;
      cursors.set([...visible.cursors, visible.page.nextCursor]);
      return true;
    },
    reload,
    refreshLatest: () => {
      // A balance change starts a new snapshot at the newest movements.
      if (scope() && canRetryCourseCredits(history.error())) cursors.set([undefined]);
    },
  };
}
