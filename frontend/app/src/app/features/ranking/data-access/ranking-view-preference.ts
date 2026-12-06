import { ViewMode } from '@2026-p4-fe/ui';

import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../core/utils/persisted-view-mode.util';
import type { RankingOrder } from './ranking.models';

export const RANKING_PICKER_VIEW_STORAGE_KEY = 'tpi.view.ranking.picker';

export const DEFAULT_RANKING_PICKER_VIEW: ViewMode = 'cards';

/** Reads the course picker view mode stored in previous sessions. */
export function readRankingPickerView(): ViewMode {
  return readPersistedViewMode(RANKING_PICKER_VIEW_STORAGE_KEY, DEFAULT_RANKING_PICKER_VIEW);
}

/** Stores the course picker view mode choice. Storage errors are caught and ignored. */
export function storeRankingPickerView(mode: ViewMode): void {
  persistViewMode(RANKING_PICKER_VIEW_STORAGE_KEY, mode);
}

/** Transient router info used by the archipelago trophy link. */
export const ARCHIPELAGO_RANKING_NAVIGATION = 'archipelago-ranking-scene';

export const RANKING_ORDER_STORAGE_KEY = 'tpi.view.ranking.order';

/**
 * Order a staff member picked to look at the ranking (XP or grade). It is only their view, kept in
 * this browser: null when they never picked one, so the course order applies.
 */
export function readRankingViewOrder(): RankingOrder | null {
  try {
    const value = localStorage.getItem(RANKING_ORDER_STORAGE_KEY);
    return value === 'XP' || value === 'SCORE' ? value : null;
  } catch {
    return null;
  }
}

/** Stores the order a staff member looks at the ranking with. Storage errors are ignored. */
export function storeRankingViewOrder(order: RankingOrder): void {
  try {
    localStorage.setItem(RANKING_ORDER_STORAGE_KEY, order);
  } catch {
    // Local storage may be disabled or restricted in private browsing.
  }
}
