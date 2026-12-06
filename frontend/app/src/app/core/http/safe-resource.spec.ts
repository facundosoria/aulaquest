import { Injector, resource, ResourceStatus } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { safeResource, valueOr } from './safe-resource';

/** Resolves once the resource leaves the loading state. */
async function settle(status: () => ResourceStatus): Promise<void> {
  for (let i = 0; i < 20 && (status() === 'loading' || status() === 'idle'); i++) {
    await Promise.resolve();
    TestBed.tick();
  }
}

function failingResource() {
  return resource<string | undefined, unknown>({
    loader: () => Promise.reject(new Error('boom')),
    defaultValue: 'default',
    injector: TestBed.inject(Injector),
  });
}

function loadedResource() {
  return resource<string | undefined, unknown>({
    loader: () => Promise.resolve('loaded'),
    injector: TestBed.inject(Injector),
  });
}

describe('safeResource', () => {
  it('returns undefined instead of throwing while the resource is in error', async () => {
    const ref = failingResource();
    await settle(ref.status);

    expect(ref.status()).toBe('error');
    expect(() => ref.value()).toThrow();
    const safe = safeResource(ref);
    expect(safe.value()).toBeUndefined();
    expect(safe.error()).toBeInstanceOf(Error);
  });

  it('passes the value through once it is loaded', async () => {
    const ref = loadedResource();
    await settle(ref.status);

    expect(safeResource(ref).value()).toBe('loaded');
  });
});

describe('valueOr', () => {
  it('returns the fallback while the resource is in error', async () => {
    const ref = failingResource();
    await settle(ref.status);

    expect(valueOr(ref, 'fallback')).toBe('fallback');
  });

  it('returns the value once it is loaded', async () => {
    const ref = loadedResource();
    await settle(ref.status);

    expect(valueOr(ref, 'fallback')).toBe('loaded');
  });
});
