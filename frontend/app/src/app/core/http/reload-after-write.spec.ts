import { Injector, signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, Mock, vi } from 'vitest';

import { reloadAfterWrite } from './reload-after-write';

/** Behaves like Angular's resource: `reload()` is refused while a load is running. */
function fakeResource(loading: boolean): {
  isLoading: WritableSignal<boolean>;
  reload: Mock<() => boolean>;
} {
  const isLoading = signal(loading);
  const reload = vi.fn(() => {
    if (isLoading()) return false;
    isLoading.set(true);
    return true;
  });
  return { isLoading, reload };
}

describe('reloadAfterWrite', () => {
  it('readsAgainAtOnceWhenNothingIsLoading', () => {
    const resource = fakeResource(false);

    reloadAfterWrite(resource, TestBed.inject(Injector));

    expect(resource.reload).toHaveBeenCalledTimes(1);
    expect(resource.isLoading()).toBe(true);
  });

  it('aLoadThatLeftBeforeTheWrite_isFollowedByAnotherReadOnceItEnds', () => {
    const resource = fakeResource(true);

    reloadAfterWrite(resource, TestBed.inject(Injector));
    TestBed.tick();
    expect(resource.reload).toHaveBeenCalledTimes(1);

    // The old load lands: the read after the write starts now, and only once.
    resource.isLoading.set(false);
    TestBed.tick();
    expect(resource.reload).toHaveBeenCalledTimes(2);
    expect(resource.isLoading()).toBe(true);

    resource.isLoading.set(false);
    TestBed.tick();
    expect(resource.reload).toHaveBeenCalledTimes(2);
  });

  it('anIdleResourceIsNotWaitedFor', () => {
    const resource = { isLoading: signal(false), reload: vi.fn(() => false) };

    reloadAfterWrite(resource, TestBed.inject(Injector));
    TestBed.tick();

    expect(resource.reload).toHaveBeenCalledTimes(1);
  });
});
