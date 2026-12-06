import { RiskLevel } from '../../../data-access/reports.models';

/** Endpoint of the platform overview (B3): aggregates of the whole platform, ADMIN only. */
export const PLATFORM_OVERVIEW_ENDPOINT = '/backoffice/reports/platform/overview';

/**
 * State of one block of the overview: `NO_DATA` when there is nothing to compute yet and
 * `INSUFFICIENT_SAMPLE` when there are fewer students than PAR-18 (values come null, never zero).
 */
export type PlatformOverviewStatus = 'AVAILABLE' | 'NO_DATA' | 'INSUFFICIENT_SAMPLE';

/** Risk of the platform, counted per enrollment (a student in two courses counts twice). */
export interface PlatformRiskDistribution {
  status: PlatformOverviewStatus;
  /** Enrollments with a computed risk, or null when the block is not available. */
  enrollments: number | null;
  /** Enrollments per risk level, or null when the block is not available. */
  levels: Partial<Record<RiskLevel, number>> | null;
}

/** Approval rate of the platform over its resolved challenges. */
export interface PlatformApprovalRate {
  status: PlatformOverviewStatus;
  /** Percentage, or null when the block is not available. */
  pct: number | null;
  resolvedChallenges: number | null;
}

/** The part of the platform overview the Backoffice home reads (`reporting/dtos/overview`). */
export interface PlatformOverview {
  /** ISO instant the backend built the snapshot. */
  generatedAt: string;
  riskDistribution: PlatformRiskDistribution;
  approvalRate: PlatformApprovalRate;
}

/** Counts of the risk levels of the platform, or null when the block has no values to show. */
export interface PlatformRiskCounts {
  high: number;
  medium: number;
  low: number;
}

/**
 * Enrollments per risk level of the platform.
 *
 * @param overview snapshot of the platform, if it already arrived
 * @returns the counts, or null when the block is missing or is not `AVAILABLE`
 */
export function platformRiskCounts(
  overview: Pick<PlatformOverview, 'riskDistribution'> | undefined,
): PlatformRiskCounts | null {
  const distribution = overview?.riskDistribution;
  if (distribution?.status !== 'AVAILABLE' || distribution.levels === null) {
    return null;
  }
  return {
    high: distribution.levels.RED ?? 0,
    medium: distribution.levels.YELLOW ?? 0,
    low: distribution.levels.GREEN ?? 0,
  };
}
