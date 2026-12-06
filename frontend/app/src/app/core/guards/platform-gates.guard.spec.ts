import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { UrlSegment, UrlTree, provideRouter } from '@angular/router';

import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { platformGatesGuard } from './platform-gates.guard';

function run(gates: { terms: boolean; password?: boolean }, path = 'dashboard'): unknown {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: TokenStoreService,
        useValue: {
          termsReacceptanceRequired: (): boolean => gates.terms,
          mustChangePassword: (): boolean => gates.password ?? false,
        },
      },
      { provide: ToastService, useValue: { toasts: (): unknown[] => [], info: vi.fn() } },
    ],
  });
  return TestBed.runInInjectionContext(() =>
    platformGatesGuard({}, [new UrlSegment(path, {})], {} as never),
  );
}

describe('platformGatesGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lets an account with no gate pending into the console', () => {
    expect(run({ terms: false })).toBe(true);
  });

  it('sends a platform account that owes the terms to the platform terms screen', () => {
    const result = run({ terms: true });

    expect(result).toBeInstanceOf(UrlTree);
    expect(String(result)).toBe('/platform/accept-terms');
  });

  it('asks for the password change when only that gate is pending', () => {
    expect(String(run({ terms: false, password: true }))).toBe('/platform/change-password');
  });

  it('asks for the password change first when the account owes both', () => {
    expect(String(run({ terms: true, password: true }))).toBe('/platform/change-password');
  });

  it.each(['accept-terms', 'change-password', 'account-pending', 'login', 'verify-code', 'reset'])(
    'leaves /platform/%s to its own route instead of redirecting',
    path => {
      expect(run({ terms: true, password: true }, path)).toBe(true);
    },
  );
});
