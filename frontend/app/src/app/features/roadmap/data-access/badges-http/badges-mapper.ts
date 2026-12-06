import type { BadgeCatalog, NewBadge, StudentBadge } from '../badges/badges.models';
import { describeBadge } from '../badges/badges.models';
import type {
  BackendBadgeRequest,
  BackendBadgeResponse,
  BackendStudentBadge,
} from './backend-badges.dto';

/**
 * Maps a backend student badge to the front-facing StudentBadge interface.
 */
export function backendStudentBadgeToStudentBadge(dto: BackendStudentBadge): StudentBadge {
  return {
    badgeId: dto.badgeId,
    code: dto.iconCode,
    name: dto.name,
    description: dto.description,
    type: dto.type,
    criterion: dto.criterion ?? undefined,
    valueCriterion: dto.criterionValue ?? undefined,
    nodeId: dto.nodeId ?? undefined,
    grantedIn: dto.awardedAt ?? undefined,
    nodeName: dto.nodeName ?? undefined,
    unitName: dto.unitName ?? undefined,
    iconTier: dto.iconTier ?? undefined,
  };
}

/**
 * Maps a backend BadgeResponse to the front-facing BadgeCatalog interface.
 */
export function backendBadgeToBadgeCatalog(dto: BackendBadgeResponse): BadgeCatalog {
  return {
    badgeId: dto.id,
    code: dto.iconCode,
    name: dto.name,
    description: dto.description,
    type: dto.type,
    origin: dto.origin,
    criterion: dto.criterion ?? undefined,
    valueCriterion: dto.criterionValue ?? undefined,
    nodeId: dto.nodeId ?? undefined,
    hidden: dto.hidden === true ? true : undefined,
    iconTier: dto.iconTier ?? undefined,
  };
}

/**
 * Maps a frontend NewBadge draft to the backend BadgeRequest DTO.
 */
export function toBackendBadgeRequest(dto: NewBadge): BackendBadgeRequest {
  // BadgeRequest enforces `@NotNull BadgeCriterion criterion`.
  // For PER_NODE badges, the UI does not prompt for a criterion because completion is defined
  // by passing the specified node. In the backend's BadgeEvaluator.java, SPECIFIC_MANDATORY_NODE
  // evaluates `checks.completedNode(studentId, badge.getNodeId())`, matching the exact completion
  // behavior of PER_NODE while satisfying the @NotNull constraint.
  if (dto.type === 'CROSS_CUTTING' && !dto.criterion) {
    throw new Error('Criterion is required for CROSS_CUTTING badges');
  }

  const criterion =
    dto.criterion ?? (dto.type === 'PER_NODE' ? 'SPECIFIC_MANDATORY_NODE' : undefined);

  if (!criterion) {
    throw new Error('Criterion could not be determined for badge');
  }

  // The description is built in fixed Spanish and stored as-is by the backend. The screens show a
  // built one in the active language (isBuiltDescription). Sending it empty instead needs the
  // backend to confirm that BadgeRequest accepts a blank description.
  // An edit brings the description the teacher wrote (T-30.1); an empty one gets the built one.
  let description = dto.description?.trim() ?? '';
  if (description === '') description = describeBadge(dto);
  return {
    name: dto.name.trim(),
    description,
    type: dto.type,
    criterion,
    criterionValue: dto.valueCriterion ?? null,
    nodeId: dto.nodeId ?? null,
    iconCode: toBackendIconCode(dto.icon),
    iconTier: dto.iconTier ?? null,
  };
}

/**
 * The backend keeps the generic icons in upper case (`GENERIC_STAR`) and the art of milestone,
 * level and streak as the platform seed wrote it, in lower case (`badge_level_up`). Sending the
 * art in upper case would be rejected as `badge.icon-invalid`.
 */
function toBackendIconCode(icon: string): string {
  return icon.toLowerCase().startsWith('badge_') ? icon.toLowerCase() : icon.toUpperCase();
}
