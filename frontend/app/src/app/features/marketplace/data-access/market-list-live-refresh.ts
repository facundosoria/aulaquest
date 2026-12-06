import { Signal, computed, linkedSignal } from '@angular/core';

/**
 * How often student marketplace lists (catalog, collaborative goals, chests, dashboard teasers)
 * read their data again in the background, so changes made by professors or classmates
 * show up without reloading the page.
 */
export const MARKET_LIST_POLL_MS = 15_000;

/** Resource surface read by {@link retainedResource}. */
export interface ReadableResource<T> {
  hasValue(): boolean;
  value(): T | undefined;
  isLoading(): boolean;
  error(): unknown;
}

/**
 * View of a polled resource that retains the last successful value for the current scope.
 *
 * A background reload (in flight or failed) keeps the last good data on screen so the list
 * never flickers into an error state or skeletons on a transient failure. Both `isFirstLoading`
 * and `initialError` are only active while no successful value has arrived for the current scope.
 */
export interface RetainedResource<T> {
  /** Last value that loaded cleanly in the current scope, or `undefined` before the first one. */
  readonly value: Signal<T | undefined>;
  /** True only while loading with no previous good value in the current scope. */
  readonly isFirstLoading: Signal<boolean>;
  /**
   * Current error, unless it is a reload of the request whose data is on screen (a background
   * poll): a failed new request (another page, filter or sort) still surfaces its error.
   */
  readonly initialError: Signal<unknown>;
}

/**
 * Keeps the last successful value of `source` for the active `scope`, surviving both in-flight
 * background reloads and transient reload errors. Starts over when `scope` changes. `request`
 * identifies the parameters of the current read (defaults to `scope`): only a failure of the
 * same request that produced the retained value is hidden.
 */
export function retainedResource<T>(
  source: ReadableResource<T>,
  scope: () => unknown,
  request: () => unknown = scope,
): RetainedResource<T> {
  const retained = linkedSignal<
    { scope: unknown; request: unknown; value: T | undefined },
    { value: T | undefined; request: unknown }
  >({
    // Resource.value() throws while in error state: only read it when error() is absent and hasValue() holds.
    source: () => ({
      scope: scope(),
      request: request(),
      value: !source.error() && source.hasValue() ? source.value() : undefined,
    }),
    computation: (next, previous) => {
      if (next.value !== undefined) return { value: next.value, request: next.request };
      return previous && previous.source.scope === next.scope
        ? previous.value
        : { value: undefined, request: undefined };
    },
  });

  const value = computed(() => retained().value);
  const isFirstLoading = computed(() => source.isLoading() && value() === undefined);
  const initialError = computed(() => {
    const error = source.error();
    if (!error) return undefined;
    const kept = retained();
    return kept.value !== undefined && Object.is(kept.request, request()) ? undefined : error;
  });

  return { value, isFirstLoading, initialError };
}
