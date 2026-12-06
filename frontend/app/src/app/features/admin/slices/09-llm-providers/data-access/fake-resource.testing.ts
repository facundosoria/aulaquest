import { computed, signal, Signal, WritableSignal } from '@angular/core';
import { Mock, vi } from 'vitest';

/**
 * What the screens read from a resource whose `value()` never throws (`SafeResource` in
 * `core/http`), writable so specs can drive it.
 */
export interface FakeResource<T> {
  readonly value: WritableSignal<T>;
  readonly isLoading: WritableSignal<boolean>;
  readonly error: WritableSignal<unknown>;
  readonly reload: Mock;
}

/**
 * @param value what the resource holds
 * @returns a loaded resource for specs
 */
export function fakeResource<T>(value: T): FakeResource<T> {
  return {
    value: signal(value),
    isLoading: signal(false),
    error: signal<unknown>(undefined),
    reload: vi.fn(),
  };
}

/**
 * What the screens read from an `httpResource`. Like Angular's, `value()` throws while `error()`
 * is set, so a spec catches a screen that reads the value before its error branch.
 */
export interface FakeHttpResource<T> {
  readonly value: Signal<T> & Pick<WritableSignal<T>, 'set' | 'update'>;
  readonly isLoading: WritableSignal<boolean>;
  readonly error: WritableSignal<unknown>;
  readonly reload: Mock;
  hasValue(): boolean;
}

/**
 * @param value what the resource holds
 * @returns a loaded `httpResource` stand-in for specs
 */
export function fakeHttpResource<T>(value: T): FakeHttpResource<T> {
  const held = signal(value);
  const error = signal<unknown>(undefined);
  const read = computed(() => {
    const cause = error();
    if (cause !== undefined && cause !== null) {
      throw new Error('Resource is currently in an error state', { cause });
    }
    return held();
  });
  return {
    value: Object.assign(read, {
      set: (next: T): void => held.set(next),
      update: (updater: (current: T) => T): void => held.update(updater),
    }),
    isLoading: signal(false),
    error,
    reload: vi.fn(),
    hasValue: (): boolean => {
      const cause = error();
      return (cause === undefined || cause === null) && held() !== undefined;
    },
  };
}
