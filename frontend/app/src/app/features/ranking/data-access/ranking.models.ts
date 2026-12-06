// Types for the per-cohort ranking (epic E8 — "Cohort comparisons").
// Reduced mirror of the materialized view `RankingEntrada` (02-modelo-de-datos.md
// §"Niveles, insignias, ranking y cierre") and of the response of `GET /roadmaps/{cc}/ranking`.
//
// Key rule (06-contrato-api.md §3): that response CHANGES depending on the token's role.
// The server filters and the front never receives what that role cannot see — that is why there are
// two distinct views (`StudentRankingView` / `StaffRankingView`), not a single one that the
// component would trim.

import { AvatarConfig } from '../../roadmap/data-access/avatar/avatar.models';
import type { AvatarDanceId } from '../../harbor/data-access/avatar-dances';

export type Zone = 'none' | 'p90' | 'p10';

/** Order criterion of the ranking: XP (total XP) or SCORE (average score) (T-45.11). */
export type RankingOrder = 'XP' | 'SCORE';

/** Criterion that settled an XP tie between two neighbouring rows (RF-RNK-11, HU-25). */
export type TiebreakCriterion =
  'badges' | 'lostLives' | 'completedExercises' | 'reachedFirst' | 'shared';

/** Look of a podium character as the backend publishes it: catalog ids, colors and switches. */
export type CelebrationLook = Readonly<Record<string, string | boolean>>;

/**
 * Identified row. Only received by: PROFESOR (all of them, RF-RNK-10) or the ALUMNO
 * themselves regarding THEIR row (RF-RNK-03/07). `coins` and the profile (name/file number/avatar)
 * are fields that in production the BFF consolidates from other services — here they are stubs.
 */
export interface RankingRow {
  /** Public cosmetic choice; contains no student identity. Absent on older backends. */
  celebrationDance?: AvatarDanceId;
  /** Look of the student's character, only on the podium; null when they saved none. */
  celebrationAvatar?: CelebrationLook | null;
  studentId: string;
  position: number;
  /** Consecutive row number in the official order, before filtering or paging. */
  displayPosition?: number;
  /** Server-supplied separator metadata on a paged staff ranking. */
  cut?: Zone | null;
  gapBefore?: boolean;
  name: string;
  lastName: string;
  fileNumber: string;
  /** Same pixel-art sprite as the rest of the platform (HUD, map, "My character"). */
  avatar: AvatarConfig;
  /**
   * Profile photo of the student (Users, `avatarUrl`). Only identified rows carry it: anonymous
   * rows never show a face (RF-RNK-03). Null or absent shows the initials instead.
   */
  photoUrl?: string | null;
  xpTotal: number;
  /**
   * CURRENT NODE of the student within the course's progress map (not `floor(xp/n)`):
   * XP accumulates through each node's challenges; the level is the node where they stand.
   * RF-NIV-05: the level is cosmetic, the ranking sorts by real `xpTotal`.
   * null when the level is not available (the level curve could not be read).
   */
  nodeLevel: number | null;
  levelProgressPct: number | null;
  percentile: number;
  zone: Zone;
  /** First tiebreaker criterion (RF-RNK-11). */
  badges: number;
  /** Current lives (PAR-12: max 3). null when the source does not bring them. */
  lives: number | null;
  /** Coins (Bank). null when the source does not bring them. */
  coins: number | null;
  /** null = not available. It never means zero: an unknown value is not a clean record. */
  lostLives: number | null;
  completedExercises: number;
  /**
   * ISO instant of the last movement that added XP, to the second: last tiebreaker, the one who
   * got there first goes above. null or absent when the student never earned XP.
   */
  xpReachedAt?: string | null;
  /** 0..100 — input for the promotion candidate (RF-RNK-05). */
  rankingState?: 'candidate' | 'risk' | 'none';
  mandatoryPassedPct: number;
  /** Mandatory challenges passed and in the cohort; null when the source does not bring them. */
  mandatoryPassed?: number | null;
  mandatoryTotal?: number | null;
  /** Average of the best score per challenge (0..100); null if none attempted (T-45.11). */
  avgScore?: number | null;
  /** Set when the row is tied on XP with a neighbour; null or absent otherwise. */
  tiebreak?: TiebreakCriterion | null;
}

/** What a STUDENT sees of any row that is NOT theirs: stats without identity (RF-RNK-03/07). */
export type RankingAnonRow = Omit<RankingRow, 'studentId' | 'name' | 'lastName' | 'fileNumber'> & {
  /** Stable pseudonym by position, e.g. "Estudiante #07". */
  pseudonym: string;
};

/** Position and threshold of a zone, independent of the student at that position. */
export interface RankingCutoff {
  position: number;
  zone: Zone;
  xpTotal: number | null;
  avgScore?: number | null;
}

/**
 * How complete the ranking is (T-45.7): `DEGRADED` when a source was missing (lives, level or
 * profiles), `STALE` when the backend served its fallback cache.
 */
export type RankingDataStatus = 'FRESH' | 'DEGRADED' | 'STALE';

export interface RankingGroup {
  id: string;
  name: string;
}

/**
 * A group of the course with its students (Courses), for the ranking of groups (staff). A group
 * is whatever the professor set up: a commission of 50, a team of 5; a student may be in several.
 */
export interface RankingGroupMembers extends RankingGroup {
  memberIds: readonly string[];
}

/** Freshness of a view. Optional: a backend older than T-45.7 does not send it. */
export interface RankingRules {
  maxLostLives: number;
  promotionPct: number;
  riskPct: number;
}

interface RankingDataState {
  dataStatus?: RankingDataStatus;
  /** Thresholds used to compute this view, including a cached result. */
  rules?: RankingRules | null;
  /** ISO instant the view was built; on `STALE`, the original one. */
  generatedAt?: string;
  availableGroups?: RankingGroup[];
  /** Ranking order criterion (XP or SCORE, T-45.11). Defaults to 'XP'. */
  rankingOrder?: RankingOrder;
  /** Roadmap that stores the ranking order setting (T-45.11). */
  roadmapId?: string;
}

/** STUDENT view: the teacher's settings decide which peer fields are disclosed. */
export interface StudentRankingView extends RankingDataState {
  visibility?: 'COMPACT' | 'FULL';
  hiddenFields?: readonly ('NAME' | 'LEVEL' | 'XP' | 'BADGES' | 'PERCENTILE' | 'STATE')[];
  role: 'STUDENT';
  /** Own row with full identity; null if the student is not in the cohort. */
  me: RankingRow | null;
  top3: RankingAnonRow[];
  bottom3: RankingAnonRow[];
  /** Zone thresholds, null if the cohort has < 10 enrolled (RF-RNK-09). */
  cutoffs: { p90: RankingCutoff | null; p10: RankingCutoff | null } | null;
  /**
   * Ranking rows visible to the student. Compact rows hide peer identity;
   * the full view includes the names and avatars provided by Roadmap.
   */
  list: (RankingRow | RankingAnonRow)[];
  totalEnrolled: number;
}

/** PROFESOR view (RF-RNK-10): zero anonymity, to audit before archiving. */
export interface StaffRankingView extends RankingDataState {
  role: 'TEACHER';
  rows: RankingRow[];
  /** Present when Roadmap returns a server-paged staff result. */
  page?: { page: number; size: number; totalElements: number; totalPages: number };
  /** Cutoff positions (e.g. 2 and 11); null if < 10 enrolled (RF-RNK-09). */
  cutoffs: { p90: number; p10: number } | null;
  totalEnrolled: number;
  /** Groups of the course and who is in each, for the ranking of groups; absent when unknown. */
  groupMembers?: readonly RankingGroupMembers[];
  /**
   * The participants or the enrolments of Courses could not be read, so some rows lack a name or
   * a file number and the groups are missing. The ranking itself is complete.
   */
  identityIncomplete?: boolean;
}

export type RankingView = StudentRankingView | StaffRankingView;
