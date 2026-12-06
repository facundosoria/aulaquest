import { InjectionToken } from '@angular/core';

import { environment } from '../../../../environments/environment';

/**
 * Whether the professor's chest editor offers XP prizes (DEC-033, DEC-035 H6). It reads
 * `environment.chestXpPrizesEnabled`, which is turned on together with tpi-market
 * `market.chests.xp-prizes.enabled`; a spec provides its own value. Saved XP prizes are shown
 * either way.
 */
export const CHEST_XP_PRIZES_ENABLED = new InjectionToken<boolean>('CHEST_XP_PRIZES_ENABLED', {
  providedIn: 'root',
  factory: (): boolean => environment.chestXpPrizesEnabled,
});
