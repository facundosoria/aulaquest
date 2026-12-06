import { ArcadeTone } from '../types';

/** A tag next to a student's name, e.g. a "P90" promotion marker. */
export interface GenericRankingTag {
  /** Visible text of the tag. */
  label: string;
  /** Badge tone; defaults to `primary`. */
  tone?: ArcadeTone;
}

/** One row of `generic-ranking-leaderboard`. Presentation data only. */
export interface GenericRankingRow {
  /** Unique id; matched against `currentUserId`. */
  id: string;
  /** Position in the ranking (1 is first). Drives the podium and the default order. */
  rank: number;
  /** Display name. */
  name: string;
  /** Avatar image; initials are drawn without one. */
  avatarUrl?: string;
  /** Experience points. */
  xp: number;
  /** Progress through the required activities, 0 to 100. The column is hidden if no row has it. */
  mandatoryProgress?: number;
  /** Lives lost; shown only with `canManage`. */
  livesLost?: number;
  /** Tags drawn next to the name. */
  tags?: GenericRankingTag[];
}

/** Columns the leaderboard can sort by. */
export type GenericRankingSortKey = 'rank' | 'name' | 'xp' | 'mandatoryProgress' | 'livesLost';

/** Emitted when a sortable header is activated. */
export interface GenericRankingSort {
  key: GenericRankingSortKey;
  direction: 'asc' | 'desc';
}

/** Visible and announced texts of the leaderboard. Override any subset with `labels`. */
export interface GenericRankingLabels {
  rank: string;
  student: string;
  xp: string;
  mandatory: string;
  livesLost: string;
  /** Marker next to the current user's name. */
  you: string;
  /** Start of the sort announcement, e.g. "Ordenado por". */
  sortedBy: string;
  ascending: string;
  descending: string;
}

/** Spanish defaults, like the rest of the kit. */
export const DEFAULT_RANKING_LABELS: GenericRankingLabels = {
  rank: 'Puesto',
  student: 'Estudiante',
  xp: 'XP',
  mandatory: 'Obligatorias',
  livesLost: 'Vidas perdidas',
  you: 'Vos',
  sortedBy: 'Ordenado por',
  ascending: 'ascendente',
  descending: 'descendente',
};
