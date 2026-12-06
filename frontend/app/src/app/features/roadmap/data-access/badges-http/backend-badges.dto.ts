import type {
  BadgeCriterion,
  BadgeIconTier,
  BadgeOrigin,
  BadgeType,
} from '../badges/badges.models';

/**
 * Backend request DTO for creating a badge (HU-20, T-20.2: POST /courses/{courseId}/badges).
 * Properties are in camelCase; caseConverterInterceptor converts them to snake_case on the wire.
 */
export interface BackendBadgeRequest {
  name: string;
  description: string;
  type: BadgeType;
  criterion: BadgeCriterion;
  criterionValue?: number | null;
  nodeId?: string | null;
  iconCode: string;
  iconTier?: BadgeIconTier | null;
}

/**
 * Backend response DTO for a badge in the catalog (HU-20, T-20.2: BadgeResponse).
 */
export interface BackendBadgeResponse {
  id: string;
  origin: BadgeOrigin;
  type: BadgeType;
  name: string;
  description: string;
  criterion?: BadgeCriterion | null;
  criterionValue?: number | null;
  nodeId?: string | null;
  iconCode: string;
  iconTier?: BadgeIconTier | null;
  /** True when the teacher turned this system badge off in the course. */
  hidden?: boolean;
}

/** Backend response DTO for the statistics of a badge (GET /courses/{courseId}/badges/stats). */
export interface BackendBadgeStat {
  badgeId: string;
  earned: number;
  totalStudents: number;
}

/**
 * Backend response DTO for a student's badge (HU-22, T-22.1: GET /courses/{courseId}/students/{studentId}/badges).
 * Properties in camelCase after caseConverterInterceptor.
 */
export interface BackendStudentBadge {
  badgeId: string;
  name: string;
  description: string;
  iconCode: string;
  iconTier?: BadgeIconTier | null;
  type: BadgeType;
  criterion?: BadgeCriterion | null;
  criterionValue?: number | null;
  nodeId?: string | null;
  awardedAt?: string | null;
  /** Node and unit it was earned with, as they were named then; kept if the node is deleted. */
  nodeName?: string | null;
  unitName?: string | null;
}

export interface BackendStudentBadges {
  earned: BackendStudentBadge[];
  pending: BackendStudentBadge[];
}
