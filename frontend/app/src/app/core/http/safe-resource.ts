import { computed, Resource, Signal, WritableResource } from '@angular/core';

/**
 * A read-only view of a resource whose `value()` never throws. Angular's `value()` throws a
 * `ResourceValueError` while the resource is in error, even with a `defaultValue`: a template or a
 * computed that reads it before its error branch freezes the view instead of showing that branch.
 */
export interface SafeResource<T> {
  readonly value: Signal<T | undefined>;
  readonly isLoading: Signal<boolean>;
  readonly error: Signal<unknown>;
  reload(): boolean;
}

/**
 * @param ref the underlying resource
 * @returns the same resource with a `value()` that is undefined while there is no value
 */
export function safeResource<T>(ref: WritableResource<T | undefined>): SafeResource<T> {
  return {
    value: computed(() => (ref.hasValue() ? ref.value() : undefined)),
    isLoading: ref.isLoading,
    error: ref.error,
    reload: () => ref.reload(),
  };
}

/**
 * The value of a resource, or `fallback` while it has none (idle, loading or failed). Use it in
 * computeds and effects instead of `value()`, which throws while the resource is in error.
 *
 * @param ref the resource to read
 * @param fallback what to return while the resource has no value
 * @returns the value, or the fallback
 */
export function valueOr<T, F>(ref: Resource<T>, fallback: F): T | F {
  return ref.hasValue() ? ref.value() : fallback;
}
