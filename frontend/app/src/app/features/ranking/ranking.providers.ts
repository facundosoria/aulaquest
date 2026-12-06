import type { Provider } from '@angular/core';

import { RankingDataPort } from './data-access/ranking-data.port';
import { HttpRankingAdapter } from './data-access/ranking-http/http-ranking.adapter';

/**
 * Providers of the ranking: the data port reads the real backend (`HttpRankingAdapter`, T-24.4).
 */
export const RANKING_PROVIDERS: Provider[] = [
  { provide: RankingDataPort, useClass: HttpRankingAdapter },
];
