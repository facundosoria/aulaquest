/** A section returned by the Course service. */
export interface CourseSectionItem {
  id: string;
  courseCohortId: string;
  title: string;
  description?: string;
  parentSectionId?: string | null;
  orderIndex: number;
  isVisible: boolean;
  isActive: boolean;
  accessState?: 'AVAILABLE' | 'LOCKED';
  isCompleted?: boolean;
  isCompletionPrerequisite?: boolean;
  blockedBy?: readonly { sectionId: string; title: string }[];
  activeActivityCount: number;
  createdAt?: string;
  updatedAt?: string;
}

/** Paginated wire response for a cohort's sections. */
export interface CourseSectionPageResponse {
  content: CourseSectionItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type RestrictionOperator = 'ALL' | 'ANY';
export type RestrictionOnUnmet = 'HIDDEN' | 'LOCKED';
export type RestrictionConditionType = 'DATE' | 'GROUP' | 'SECTION_COMPLETED';

/**
 * Most conditions tpi-course accepts in one restriction set (`SectionRestrictionService`). The
 * editor stops offering more there, and its help names the same number.
 */
export const MAX_RESTRICTION_CONDITIONS = 10;

export interface RestrictionCondition {
  type: RestrictionConditionType;
  from?: string;
  until?: string;
  cohortGroupId?: string;
  requiredSectionId?: string;
}

/** Exact request/response body of the section restriction API. */
export interface SectionRestrictionConfiguration {
  operator: RestrictionOperator;
  onUnmet: RestrictionOnUnmet;
  conditions: RestrictionCondition[];
}

export const EMPTY_SECTION_RESTRICTIONS: SectionRestrictionConfiguration = {
  operator: 'ALL',
  onUnmet: 'LOCKED',
  conditions: [],
};
