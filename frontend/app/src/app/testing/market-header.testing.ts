import { Provider, Signal, signal } from '@angular/core';
import { vi } from 'vitest';
import {
  CourseWallet,
  MarketHeaderDataService,
} from '../features/marketplace/data-access/market-header-data.service';
import { BackendAccountState } from '../features/accounting/data-access/accounting-http/backend-accounting.dto';

interface AccountSignals {
  readonly value: Signal<BackendAccountState | undefined>;
  readonly isLoading: Signal<boolean>;
  readonly error: Signal<unknown>;
}

/**
 * Isolates page tests from the independently tested shared header HTTP boundary. `wallet` is
 * the account of whichever course the page opens: `undefined` loading, `null` failed.
 */
export function provideMarketHeaderTesting(
  wallet: Signal<CourseWallet | null | undefined> = signal(undefined),
  reloadAccount: () => void = vi.fn(),
  account: AccountSignals = {
    value: signal(undefined),
    isLoading: signal(false),
    error: signal(undefined),
  },
): Provider {
  const accountCourse = signal<string | undefined>(undefined);
  return {
    provide: MarketHeaderDataService,
    useValue: {
      assigned: { error: signal(undefined), isLoading: signal(false), reload: vi.fn() },
      courses: signal([]),
      openAccount: (courseId: string | undefined) => accountCourse.set(courseId),
      walletOf: () => wallet(),
      accountOf: (courseId: string | undefined) =>
        courseId !== undefined && courseId === accountCourse() ? account.value() : undefined,
      accountLoadingOf: (courseId: string | undefined) =>
        courseId !== undefined && courseId === accountCourse() && account.isLoading(),
      accountErrorOf: (courseId: string | undefined) =>
        courseId !== undefined && courseId === accountCourse() && !!account.error(),
      reloadAccount,
      // The header's silent refresh counts as a reload in page specs.
      refreshOpenAccount: reloadAccount,
    },
  };
}
