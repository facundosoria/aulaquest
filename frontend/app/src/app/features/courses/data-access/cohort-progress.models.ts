import { SummaryPeriod } from './cohort-dashboard.models';

/**
 * State of the data of a Roadmap block, apart from the state of the HTTP request. Courses calls
 * the good state `OK`; Roadmap calls it `AVAILABLE`, so the two are kept as the services send them.
 *
 * - `NO_DATA`: the cohort has no XP, activity or completed nodes yet.
 * - `INSUFFICIENT_SAMPLE`: fewer students than the minimum sample, so averages, percentiles and
 *   the weekly values are `null` (they would be the numbers of one person).
 */
export type RoadmapDataStatus = 'AVAILABLE' | 'NO_DATA' | 'INSUFFICIENT_SAMPLE';

/** XP of the cohort. Roadmap sends the whole object as `null` when the sample is too small. */
export interface RoadmapXpStats {
  total: number;
  average: number;
  median: number | null;
  p10: number;
  p90: number;
}

/** Progress through the nodes. `enabled` and `blocked` are `null` until Roadmap calculates them. */
export interface RoadmapNodesStats {
  /** Mean progress of the students, already a percent from 0 to 100; `null` if nobody sees nodes. */
  completedPctAverage: number | null;
  byStatus: { completed: number; enabled: number | null; blocked: number | null };
}

/**
 * Progress summary of a cohort (`GET /roadmap/courses/{cohortId}/progress/summary?from&to`), as the
 * screen reads it once the envelope is removed and the case interceptor made the keys camelCase.
 * The `courseId` of Roadmap is the id of the cohort. Streaks, lives and per-node counts also come in
 * the answer; the summary tab does not use them, so they are left out.
 *
 * With a period (tpi-roadmap #366) only `xp` and the completed nodes count what happened in it (the
 * XP is net, so corrections can make it negative); `totalEnrolled`, `activeLast7Days` and
 * `nodes.completedPctAverage` stay the current picture.
 */
export interface RoadmapCohortProgress {
  /** The cohort, not the course base nor the roadmap. */
  courseId: string;
  roadmapId: string;
  /** Moment Roadmap calculated the numbers (ISO-8601, UTC). */
  generatedAt: string;
  status: RoadmapDataStatus;
  /** Active enrollments of Roadmap: its own population, which may differ from the one of Courses. */
  totalEnrolled: number;
  /**
   * Students with a day of learning activity or an XP movement in the last seven days; `null` when
   * the sample is too small. The service fills it from either spelling the key can arrive in (see
   * {@link RoadmapCohortProgressWire}).
   */
  activeLast7Days: number | null;
  xp: RoadmapXpStats | null;
  nodes: RoadmapNodesStats | null;
  /** Period Roadmap applied, as it said in its answer; `null` when the XP is the cumulative one. */
  period: SummaryPeriod | null;
}

/**
 * The progress summary as it reaches the front, before `activeLast7Days` is settled. The wire key
 * is `active_last_7_days`, and the case interceptor only turns an underscore followed by a letter,
 * so today it arrives as `activeLast_7Days`; a converter that also handles digits would make it
 * `activeLast7Days`. The service accepts both so that change cannot silently empty the card.
 */
export type RoadmapCohortProgressWire = Omit<
  RoadmapCohortProgress,
  'activeLast7Days' | 'period'
> & {
  activeLast_7Days?: number | null;
  activeLast7Days?: number | null;
  /** Absent in a Roadmap before #366. */
  period?: unknown;
};

/** One week of the XP series. Both values are `null` when the sample is too small. */
export interface RoadmapXpPoint {
  /** ISO week, such as `2026-W43`. It is not a date: `new Date('2026-W43')` is invalid. */
  period: string;
  /** XP generated in that week (a flow, not the accumulated XP). */
  xpTotal: number | null;
  /** Students active in that week; the weeks cannot be added to get the unique ones. */
  activeStudents: number | null;
}

/**
 * Weekly XP of a cohort (`GET /roadmap/courses/{cohortId}/xp-timeline`), without the envelope.
 * With `NO_DATA` the points are empty; with `INSUFFICIENT_SAMPLE` they keep their weeks and carry
 * `null` values.
 */
export interface RoadmapXpTimeline {
  courseId: string;
  generatedAt: string;
  granularity: 'week';
  /** First day asked, inclusive (`YYYY-MM-DD`). */
  from: string;
  /** Last day asked, inclusive (`YYYY-MM-DD`). */
  to: string;
  status: RoadmapDataStatus;
  points: RoadmapXpPoint[];
}
