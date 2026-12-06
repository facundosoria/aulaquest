// Badge catalog of the Roadmap module. Not to be confused with the badges EARNED by a
// student. Real routes (HU-20, T-20.2):
//   GET  /api/roadmap/courses/{courseId}/badges         — PROFESOR, ADMIN
//   POST /api/roadmap/courses/{courseId}/badges         — PROFESOR, ADMIN
//   PUT  /api/roadmap/courses/{courseId}/badges/{id}    — PROFESOR, ADMIN

export type BadgeType = 'CROSS_CUTTING' | 'PER_NODE';

/** `SYSTEM` = the 14 fixed ones from the skill. `TEACHER` = created from the create modal. */
export type BadgeOrigin = 'SYSTEM' | 'TEACHER';

export type BadgeCriterion =
  | 'MIN_XP'
  | 'SECTION_NO_LIVES_LOST'
  | 'NODE_NO_RETRIES'
  | 'LIFE_RECOVERED'
  | 'LEVEL_REACHED'
  | 'ZONE_P90'
  | 'SPECIFIC_MANDATORY_NODE'
  | 'OPTIONAL_NODE_COMPLETED'
  | 'SECTION_IN_ONE_DAY'
  | 'FIRST_ON_NODE'
  | 'MAX_STREAK'
  | 'IDE_TUTORIAL_COMPLETED';

export const CRITERION_LABEL: Record<BadgeCriterion, string> = {
  MIN_XP: 'XP mínimo acumulado',
  SECTION_NO_LIVES_LOST: 'Sección completada sin perder vidas',
  NODE_NO_RETRIES: 'Nodo completado sin reintentos',
  LIFE_RECOVERED: 'Vida recuperada',
  LEVEL_REACHED: 'Nivel alcanzado',
  ZONE_P90: 'Entrada a zona P90',
  SPECIFIC_MANDATORY_NODE: 'Nodo obligatorio específico completado',
  OPTIONAL_NODE_COMPLETED: 'Nodo opcional completado',
  SECTION_IN_ONE_DAY: 'Sección completa en un día',
  FIRST_ON_NODE: 'Primero en completar un nodo',
  MAX_STREAK: 'Racha máxima alcanzada',
  IDE_TUTORIAL_COMPLETED: 'Tutorial del IDE completado',
};

/** Criteria that additionally require a numeric value (e.g. "Minimum XP: 500"). */
export const CRITERIA_WITH_VALUE = new Set<BadgeCriterion>([
  'MIN_XP',
  'LEVEL_REACHED',
  'MAX_STREAK',
  'ZONE_P90',
]);

/** What a badge measures, to browse the catalog by: derived from its criterion, never stored. */
export type BadgeCategory = 'PROGRESS' | 'PERFORMANCE' | 'NODES';

const PROGRESS_CRITERIA: BadgeCriterion[] = ['MIN_XP', 'LEVEL_REACHED', 'MAX_STREAK', 'ZONE_P90'];
const PERFORMANCE_CRITERIA: BadgeCriterion[] = [
  'SECTION_NO_LIVES_LOST',
  'NODE_NO_RETRIES',
  'LIFE_RECOVERED',
];

/**
 * Category of a badge: progress (what the student gathers), performance (how they play) or nodes
 * and times (which nodes they finish). A per-node badge, or one without a criterion, is nodes.
 */
export function badgeCategory(badge: Pick<BadgeCatalog, 'type' | 'criterion'>): BadgeCategory {
  const criterion = badge.criterion;
  if (badge.type === 'PER_NODE' || !criterion) return 'NODES';
  if (PROGRESS_CRITERIA.includes(criterion)) return 'PROGRESS';
  if (PERFORMANCE_CRITERIA.includes(criterion)) return 'PERFORMANCE';
  return 'NODES';
}

/** The only cross-cutting criterion that actually points to a specific node, not a number. */
export const CRITERION_SPECIFIC_NODE: BadgeCriterion = 'SPECIFIC_MANDATORY_NODE';

/** Longest description the backend accepts (`BadgeValidation.DESCRIPTION_MAX_LENGTH`). */
export const BADGE_DESCRIPTION_MAX_LENGTH = 1000;

/**
 * Whether a badge of the course can be edited from the catalog (T-30.1). The edit keeps the rule as
 * it is, so a cross-cutting badge that came without its criterion could never be saved: the rule
 * fields are not shown when editing, and the request needs the criterion.
 */
export function isBadgeEditable(badge: Pick<BadgeCatalog, 'type' | 'criterion'>): boolean {
  return badge.type !== 'CROSS_CUTTING' || !!badge.criterion;
}

/** How many students earned a badge of the course, for the teacher's statistics. */
export interface BadgeStat {
  badgeId: string;
  /** Students who earned it. */
  earned: number;
  /** Students with an active enrollment in the course. */
  totalStudents: number;
}

/** Metal the teacher paints a badge icon with; the keys the backend accepts. */
export const BADGE_ICON_TIERS = [
  'BRONZE',
  'SILVER',
  'GOLD',
  'PLATINUM',
  'EMERALD',
  'RUBY',
] as const;
export type BadgeIconTier = (typeof BADGE_ICON_TIERS)[number];

export interface BadgeCatalog {
  badgeId: string;
  /** Internal stable key — icon key in `badge-icons.ts` (SYSTEM) or `generic-icons.ts` (TEACHER). */
  code: string;
  name: string;
  description: string;
  type: BadgeType;
  origin: BadgeOrigin;
  /** Only TEACHER badges (CROSS_CUTTING type): criterion chosen at creation. */
  criterion?: BadgeCriterion;
  /** Only if `criterion` is in `CRITERIA_WITH_VALUE`. */
  valueCriterion?: number;
  /** Only TEACHER badges with type PER_NODE, or criterion `SPECIFIC_MANDATORY_NODE`. */
  nodeId?: string;
  /** Only SYSTEM badges: the teacher turned it off in this course (it is not awarded nor shown). */
  hidden?: boolean;
  /** Metal the teacher painted the icon with; without it the icon keeps its own colors. */
  iconTier?: BadgeIconTier;
}

/**
 * Badge of a student (earned or pending) from GET /courses/{courseId}/students/{studentId}/badges.
 * Self-contained: carries name, icon code and criterion, so it does not require crossing with the catalog.
 */
export interface StudentBadge {
  badgeId: string;
  /** Internal stable key / icon code (mapped from backend iconCode). */
  code: string;
  name: string;
  description: string;
  type: BadgeType;
  criterion?: BadgeCriterion;
  valueCriterion?: number;
  nodeId?: string;
  /** ISO-8601 instant when the badge was awarded; undefined when pending. */
  grantedIn?: string;
  /** Node and unit it was earned with, as they were named then; kept if the node is deleted. */
  nodeName?: string;
  unitName?: string;
  /** Metal the teacher painted the icon with; without it the icon keeps its own colors. */
  iconTier?: BadgeIconTier;
}

export interface StudentBadges {
  earned: StudentBadge[];
  pending: StudentBadge[];
}

/** Body of a create (`POST`) or an edit (`PUT`) of a badge of the course (T-30.1). */
export interface NewBadge {
  name: string;
  /** Written by the teacher when editing (HU-20, T-30.1); without it, it is built from the rule. */
  description?: string;
  /** Code from `generic-icons.ts` — never one of the 15 fixed icons of the catalog. */
  icon: string;
  /** Metal to paint the icon with; omitted to keep the icon's own colors. */
  iconTier?: BadgeIconTier;
  type: BadgeType;
  criterion?: BadgeCriterion;
  valueCriterion?: number;
  nodeId?: string;
}

/**
 * Builds the description of a badge from its rule. Used on create, and on an edit whose
 * description the teacher left blank (T-30.1).
 */
export function describeBadge(
  dto: Pick<NewBadge, 'type' | 'criterion' | 'valueCriterion'>,
): string {
  if (dto.type === 'PER_NODE') {
    return 'Insignia por nodo — se otorga al completar el nodo elegido.';
  }
  if (!dto.criterion) {
    return '';
  }
  if (dto.criterion === CRITERION_SPECIFIC_NODE) {
    return CRITERION_LABEL[dto.criterion];
  }
  if (dto.criterion === 'ZONE_P90' && dto.valueCriterion != null) {
    return `Top ${dto.valueCriterion} % del ranking`;
  }
  if (CRITERIA_WITH_VALUE.has(dto.criterion) && dto.valueCriterion != null) {
    return `${CRITERION_LABEL[dto.criterion]}: ${dto.valueCriterion}`;
  }
  return CRITERION_LABEL[dto.criterion];
}

/**
 * Whether a stored description is the one the system built from the rule (and not text the teacher
 * wrote), so it can be shown in the language of the user. A badge of the elite zone saved before
 * its description said «Top X % del ranking» has the older «Entrada a zona P90: X».
 */
export function isBuiltDescription(
  stored: string,
  badge: Pick<NewBadge, 'type' | 'criterion' | 'valueCriterion'>,
): boolean {
  if (stored === describeBadge(badge)) return true;
  return (
    badge.type !== 'PER_NODE' &&
    badge.criterion === 'ZONE_P90' &&
    badge.valueCriterion != null &&
    stored === `${CRITERION_LABEL.ZONE_P90}: ${badge.valueCriterion}`
  );
}
