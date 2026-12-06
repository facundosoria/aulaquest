import { WritableSignal, computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { ReadableResource, retainedResource } from './market-list-live-refresh';

function fakeResource<T>(): {
  resource: ReadableResource<T>;
  raw: WritableSignal<T | undefined>;
  isLoading: WritableSignal<boolean>;
  error: WritableSignal<unknown>;
} {
  const raw = signal<T | undefined>(undefined);
  const isLoading = signal(false);
  const error = signal<unknown>(undefined);
  const value = computed(() => {
    if (error()) throw new Error('Resource value read in error state');
    return raw();
  });
  const resource: ReadableResource<T> = {
    value,
    isLoading: isLoading.asReadonly(),
    error: error.asReadonly(),
    hasValue: () => !error() && raw() !== undefined,
  };
  return { resource, raw, isLoading, error };
}

describe('retainedResource', () => {
  it('reports isFirstLoading until the first good value arrives', () => {
    const { resource, raw, isLoading } = fakeResource<string>();
    const state = TestBed.runInInjectionContext(() => retainedResource(resource, () => 'c-1'));

    isLoading.set(true);
    expect(state.value()).toBeUndefined();
    expect(state.isFirstLoading()).toBe(true);
    expect(state.initialError()).toBeUndefined();

    raw.set('first');
    isLoading.set(false);
    expect(state.value()).toBe('first');
    expect(state.isFirstLoading()).toBe(false);
    expect(state.initialError()).toBeUndefined();
  });

  it('exposes initialError when the first load fails with no previous value', () => {
    const { resource, error } = fakeResource<string>();
    const state = TestBed.runInInjectionContext(() => retainedResource(resource, () => 'c-1'));
    const boom = new Error('500');

    error.set(boom);
    expect(state.value()).toBeUndefined();
    expect(state.isFirstLoading()).toBe(false);
    expect(state.initialError()).toBe(boom);
  });

  it('keeps the last good value during background reloads without flagging isFirstLoading', () => {
    const { resource, raw, isLoading } = fakeResource<string>();
    const state = TestBed.runInInjectionContext(() => retainedResource(resource, () => 'c-1'));

    raw.set('page 1');
    expect(state.value()).toBe('page 1');

    raw.set(undefined);
    isLoading.set(true);
    expect(state.value()).toBe('page 1');
    expect(state.isFirstLoading()).toBe(false);
    expect(state.initialError()).toBeUndefined();
  });

  it('keeps the last good value on a background failure and stays quiet on the next reload tick', () => {
    const { resource, raw, isLoading, error } = fakeResource<readonly string[]>();
    const state = TestBed.runInInjectionContext(() => retainedResource(resource, () => 'c-1'));

    raw.set(['offer-1']);
    expect(state.value()).toEqual(['offer-1']);

    // Background poll fails with 500: resource drops value and sets error.
    raw.set(undefined);
    error.set(new Error('500'));
    expect(state.value()).toEqual(['offer-1']);
    expect(state.initialError()).toBeUndefined();
    expect(state.isFirstLoading()).toBe(false);

    // Next poll tick starts loading from the errored state: still no skeletons.
    error.set(undefined);
    isLoading.set(true);
    expect(state.value()).toEqual(['offer-1']);
    expect(state.isFirstLoading()).toBe(false);
    expect(state.initialError()).toBeUndefined();

    // Recovery delivers fresh data.
    raw.set(['offer-1', 'offer-2']);
    isLoading.set(false);
    expect(state.value()).toEqual(['offer-1', 'offer-2']);
  });

  it('does not read value() when error() is set even if a test double leaves hasValue true', () => {
    const raw = signal<string | undefined>('ok');
    const isLoading = signal(false);
    const error = signal<unknown>(undefined);
    const resource: ReadableResource<string> = {
      value: () => {
        if (error()) throw new Error('Resource value read in error state');
        return raw();
      },
      hasValue: () => true,
      isLoading: isLoading.asReadonly(),
      error: error.asReadonly(),
    };

    const state = TestBed.runInInjectionContext(() => retainedResource(resource, () => 'c-1'));
    expect(state.value()).toBe('ok');

    error.set(new Error('500'));
    expect(() => state.value()).not.toThrow();
    expect(state.value()).toBe('ok');
    expect(state.initialError()).toBeUndefined();
  });

  it('resets the retained value when the scope changes', () => {
    const { resource, raw, isLoading, error } = fakeResource<string>();
    const scope = signal('c-1');
    const state = TestBed.runInInjectionContext(() => retainedResource(resource, scope));

    raw.set('course 1');
    expect(state.value()).toBe('course 1');

    scope.set('c-2');
    raw.set(undefined);
    isLoading.set(true);
    expect(state.value()).toBeUndefined();
    expect(state.isFirstLoading()).toBe(true);

    const boom = new Error('503');
    isLoading.set(false);
    error.set(boom);
    expect(state.value()).toBeUndefined();
    expect(state.initialError()).toBe(boom);
  });

  it('surfaces the error of a new request (page or filter) while keeping its data quiet on reloads', () => {
    const { resource, raw, isLoading, error } = fakeResource<string>();
    const request = signal('page-0');
    const state = TestBed.runInInjectionContext(() =>
      retainedResource(resource, () => 'c-1', request),
    );

    raw.set('page 0');
    expect(state.value()).toBe('page 0');

    // The user asks for another page and it fails: the error is shown, not the old page as if new.
    request.set('page-1');
    raw.set(undefined);
    isLoading.set(true);
    expect(state.isFirstLoading()).toBe(false);
    const boom = new Error('500');
    isLoading.set(false);
    error.set(boom);
    expect(state.initialError()).toBe(boom);

    // Back on the page on screen, a failed background reload stays quiet again.
    request.set('page-0');
    expect(state.initialError()).toBeUndefined();
    expect(state.value()).toBe('page 0');
  });
});
