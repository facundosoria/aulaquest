import { Provider, signal } from '@angular/core';

import { MarketHeaderDataService } from './market-header-data.service';

/**
 * Stand-in for the market header data in page specs: the course list is already loaded, so the
 * header makes no request of its own and `HttpTestingController.verify()` only sees the page's.
 */
export function marketHeaderDataDouble(
  courses: readonly { readonly id: string; readonly name: string }[] = [],
): Provider {
  return {
    provide: MarketHeaderDataService,
    useValue: {
      courses: signal(courses),
      assigned: { isLoading: signal(false) },
      openAccount: () => undefined,
      walletOf: () => undefined,
      accountOf: () => undefined,
      accountLoadingOf: () => false,
      refreshOpenAccount: () => undefined,
    },
  };
}
