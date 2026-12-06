// Response of `GET /api/roadmap/courses/{courseId}/ranking` (tpi-roadmap, HU-24 / HU-25) as the
// adapter receives it: the global case-converter interceptor has already turned the snake_case
// keys of the wire into camelCase. Values (e.g. `lost_lives` as a tiebreak criterion) are not
// converted.

import type { RankingRules } from '../ranking.models';

export type BackendZone = 'none' | 'p90' | 'p10';

export type BackendTiebreak =
  'badges' | 'lost_lives' | 'completed_exercises' | 'reached_first' | 'shared';

/** Level and tiebreak data of a row. */
export interface BackendRankingStats {
  /** null when Backoffice (level curve) did not answer. */
  level: number | null;
  levelProgressPct?: number | null;
  badges: number;
  /** null = not available yet (P-28). It never means zero. */
  lostLives: number | null;
  completedExercises: number;
  rankingState?: 'candidate' | 'risk' | 'none';
  mandatoryPassedPct: number;
  /** Mandatory challenges the student passed; absent while the backend does not send it yet. */
  mandatoryPassed?: number;
  /** Mandatory challenges of the cohort (0 = none); absent while the backend does not send it yet. */
  mandatoryTotal?: number;
  /** Average of the best score of each challenge (0..100); null when none attempted (T-45.11). */
  avgScore?: number | null;
  /** Last movement that added XP, to the second; null if never, absent on older backends. */
  xpReachedAt?: string | null;
  /** Criterion that settled the XP tie of the row; null when the row is not tied on XP. */
  tiebreak: BackendTiebreak | null;
}

/** Identified rows carry `studentId`; anonymous rows carry `pseudonym`. Never both. */
export interface BackendRankingRow {
  /** Public dance id saved with this student's global avatar. */
  celebrationDance?: string | null;
  /** Look of the character of a podium row: catalog ids and colors only. */
  celebrationAvatar?: Record<string, unknown> | null;
  studentId?: string;
  pseudonym?: string;
  /** Users profile of the row, for staff, when Users answered (names, file number, photo). */
  profile?: {
    firstNames?: string | null;
    lastNames?: string | null;
    fileNumber?: string | null;
    avatarUrl?: string | null;
  } | null;
  xpTotal: number;
  position: number;
  displayPosition?: number;
  percentile: number;
  zone: BackendZone;
  /** First row past a zone cutoff; supplied on the default server-paged staff order. */
  cut?: BackendZone | null;
  /** There is a rank gap before this row on the default server-paged staff order. */
  gapBefore?: boolean;
  stats: BackendRankingStats;
}

/** A zone threshold can arrive as a legacy row or as the threshold-only payload. */
export interface BackendRankingCutoff {
  position: number;
  zone: BackendZone;
  xpTotal?: number | null;
  stats?: Pick<BackendRankingStats, 'avgScore'> | null;
}

/** `data_status` and `generated_at` of the view (T-45.7); missing on older backends. */
interface BackendDataState {
  dataStatus?: 'FRESH' | 'DEGRADED' | 'STALE';
  generatedAt?: string;
  rules?: RankingRules | null;
  availableGroups?: { id: string; name: string }[];
  /** Ranking order criterion (XP or SCORE, T-45.11). */
  rankingOrder?: 'XP' | 'SCORE';
  /** Roadmap that stores the ranking order setting (T-45.11). */
  roadmapId?: string;
}

export interface BackendStudentRankingView extends BackendDataState {
  role: 'STUDENT';
  visibility?: 'COMPACT' | 'FULL';
  /** Peer columns omitted by Roadmap before this response reaches the browser. */
  hiddenFields?: ('NAME' | 'LEVEL' | 'XP' | 'BADGES' | 'PERCENTILE' | 'STATE')[];
  /** Own row. The backend answers 403 to a student who is not enrolled; null is tolerated anyway. */
  me: BackendRankingRow | null;
  top3: BackendRankingRow[];
  bottom3: BackendRankingRow[];
  cutoffs: { p90: BackendRankingCutoff | null; p10: BackendRankingCutoff | null } | null;
  list: BackendRankingRow[];
  totalEnrolled: number;
}

export interface BackendStaffRankingView extends BackendDataState {
  role: 'STAFF';
  rows: BackendRankingRow[];
  /** PageInfo is unwrapped into the top-level response by Roadmap. */
  page?: number;
  size?: number;
  totalElements?: number;
  totalPages?: number;
  cutoffs: { p90: number; p10: number } | null;
  totalEnrolled: number;
}

export type BackendRankingView = BackendStudentRankingView | BackendStaffRankingView;
