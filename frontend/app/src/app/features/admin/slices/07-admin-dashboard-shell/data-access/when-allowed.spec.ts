import { Injectable, Injector, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { lastLoaded, serviceWhenAllowed, sessionScope } from './when-allowed';
import { TokenStoreService } from '../../../../../core/services/token-store.service';

@Injectable({ providedIn: 'root' })
class EagerService {
  static created = 0;
  constructor() {
    EagerService.created += 1;
  }
}

describe('serviceWhenAllowed', () => {
  beforeEach(() => {
    EagerService.created = 0;
  });

  it('does not create the service for an account that is never allowed', () => {
    const allowed = signal(false);
    const service = TestBed.runInInjectionContext(() =>
      serviceWhenAllowed(TestBed.inject(Injector), EagerService, allowed),
    );

    TestBed.tick();

    expect(service()).toBeUndefined();
    expect(EagerService.created).toBe(0);
  });

  it('creates it once the permission arrives, and hides it again when it is revoked', () => {
    const allowed = signal(false);
    const service = TestBed.runInInjectionContext(() =>
      serviceWhenAllowed(TestBed.inject(Injector), EagerService, allowed),
    );

    allowed.set(true);
    TestBed.tick();
    const first = service();
    expect(first).toBeInstanceOf(EagerService);

    allowed.set(false);
    TestBed.tick();
    expect(service()).toBeUndefined();

    allowed.set(true);
    TestBed.tick();
    expect(service()).toBe(first);
    expect(EagerService.created).toBe(1);
  });
});

describe('lastLoaded', () => {
  interface Fake {
    hasValue(): boolean;
    value(): string | undefined;
  }
  const request = (value: string | undefined): Fake => ({
    hasValue: () => value !== undefined,
    value: () => value,
  });

  function setup(): {
    current: ReturnType<typeof signal<Fake | undefined>>;
    scope: ReturnType<typeof signal<string | null>>;
    last: () => string | undefined;
  } {
    const current = signal<Fake | undefined>(request(undefined));
    const scope = signal<string | null>('org-a:user');
    const last = TestBed.runInInjectionContext(() => lastLoaded(current, scope));
    return { current, scope, last };
  }

  it('keeps the last value while a reload has nothing to show', () => {
    const { current, last } = setup();

    current.set(request('first'));
    expect(last()).toBe('first');

    current.set(request(undefined));
    expect(last()).toBe('first');
  });

  it('drops the value as soon as the permission is lost, and does not bring it back', () => {
    const { current, scope, last } = setup();
    current.set(request('first'));
    expect(last()).toBe('first');

    scope.set(null);
    current.set(request(undefined));
    expect(last()).toBeUndefined();

    scope.set('org-a:user');
    expect(last()).toBeUndefined();
  });

  it('shows nothing while the permission does not hold, even if the request has a value', () => {
    const { current, scope, last } = setup();
    scope.set(null);
    current.set(request('stale'));

    expect(last()).toBeUndefined();
  });

  it('does not carry the value of one organization over to another', () => {
    const { current, scope, last } = setup();
    current.set(request('org A'));
    expect(last()).toBe('org A');

    scope.set('org-b:user');
    current.set(request(undefined));
    expect(last()).toBeUndefined();
  });
});

describe('sessionScope', () => {
  it('changes with the organization and with the account', () => {
    const organizationId = signal<string | null>('org-a');
    const userId = signal<string | null>('u1');
    const scope = sessionScope({ organizationId, userId } as unknown as TokenStoreService);

    const first = scope();
    organizationId.set('org-b');
    const second = scope();
    userId.set('u2');

    expect(second).not.toBe(first);
    expect(scope()).not.toBe(second);
  });
});
