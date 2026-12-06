import { InjectionToken } from '@angular/core';

import { environment } from '../../../../environments/environment';

/**
 * Whether the professor's chest form offers coins prizes (DEC-035 H6). It reads
 * `environment.chestCoinPrizesEnabled`, which is turned on together with tpi-market
 * `market.chests.coin-prizes.enabled`; a spec provides its own value. Saved coins prizes are
 * shown either way.
 */
export const CHEST_COIN_PRIZES_ENABLED = new InjectionToken<boolean>('CHEST_COIN_PRIZES_ENABLED', {
  providedIn: 'root',
  factory: (): boolean => environment.chestCoinPrizesEnabled,
});
