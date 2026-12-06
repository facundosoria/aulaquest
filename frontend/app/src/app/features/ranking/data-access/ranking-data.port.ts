import { Observable } from 'rxjs';
import { RankingView } from './ranking.models';

/** Server-side controls for the identified staff ranking. */
export interface RankingQuery {
  page: number;
  size: number;
  sort?: string;
  q?: string;
  zone?: 'p90' | 'p10' | 'none';
  /** Internal client option for actions that need every row (e.g. staff CSV export). */
  allPages?: boolean;
}

/**
 * Extra options for a roadmap ranking read.
 */
export interface RoadmapRankingOptions {
  /** Paging, order, search and zone, as for the course ranking. */
  query?: RankingQuery;
  /** Course whose roster enriches staff rows. */
  courseCohortId?: string;
}

/** What the detail reads of the student's Accounting account. */
export interface RankingAccount {
  maxLives: number | null;
  coins: number | null;
}

/** Why the ranking could not be read; the page has one message per cause (T-45.7). */
export type RankingFailure = 'forbidden' | 'notFound' | 'unavailable' | 'network' | 'unknown';

/**
 * Error every {@link RankingDataPort} raises when the ranking cannot be read, so the page tells
 * the cause apart without knowing the transport.
 */
export class RankingLoadError extends Error {
  constructor(
    readonly kind: RankingFailure,
    options?: ErrorOptions,
  ) {
    super(`The ranking could not be read: ${kind}`, options);
    this.name = 'RankingLoadError';
  }
}

/**
 * Single data gateway for the ranking — same pattern as {@link RoadmapDataPort}
 * (01-arquitectura-y-stack.md §4). No component builds the per-role view: it asks for it here
 * and the adapter (Phases 0-2) or the BFF (Phase 3) returns it already filtered by the token.
 *
 * Switching implementation is one line in `ranking.providers.ts`:
 *   { provide: RankingDataPort, useClass: HttpRankingAdapter }
 */
export abstract class RankingDataPort {
  /**
   * Cohort standings table. The SHAPE of the result depends on the session role
   * (06-contrato-api.md §3): `StudentRankingView` for ALUMNO (top 3, bottom 3,
   * their row and anonymous cutoffs) or `StaffRankingView` for PROFESOR (all identified).
   * Fails with a {@link RankingLoadError}.
   */
  abstract getRanking(
    courseCohortId: string,
    groupId?: string | null,
    query?: RankingQuery,
  ): Observable<RankingView>;

  /** Standings scoped to an individual roadmap, optionally filtered to one group. */
  abstract getRoadmapRanking(
    roadmapId: string,
    groupId?: string | null,
    options?: RoadmapRankingOptions,
  ): Observable<RankingView>;

  /**
   * Current lives of one identified student (the own row, or any row for staff). The ranking
   * endpoint does not bring lives, so the detail asks for them when it opens. Null when the
   * source has no value.
   */
  abstract getCurrentLives(courseCohortId: string, studentId: string): Observable<number | null>;

  /**
   * The student's account in the course: the most lives they can have (PAR-12, as Backoffice sets
   * it for that course) and their coins (RF-RNK-07). `isOwn` picks the student's own account or,
   * for staff, the student's. Null when the account cannot be read; a field the source has no value
   * for is null too, and the detail then shows the lives alone or a dash for the coins.
   */
  abstract getAccount(
    courseCohortId: string,
    studentId: string,
    isOwn: boolean,
  ): Observable<RankingAccount | null>;
}
