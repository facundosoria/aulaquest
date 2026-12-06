import { PaginatedResponse, PaginationMeta } from '../../../core/models';

export type SectionContentFormat = 'HTML' | 'PLAIN_TEXT' | 'MARKDOWN';
export type SectionDisplayStyle = 'CARD' | 'BANNER' | 'COMPACT' | 'PAINTED';
export type SectionOpenMode = 'INLINE' | 'SEPARATE_PAGE';
export type SectionAccessState = 'AVAILABLE' | 'LOCKED';

/** Safe prerequisite reference returned to students for locked-node explanations. */
export interface SectionBlockedBy {
  sectionId: string;
  title: string;
}

export interface SectionContentSettings {
  format: SectionContentFormat;
  html: string;
}

export interface SectionPresentationSettings {
  displayStyle: SectionDisplayStyle;
  accentColor: string;
  icon: string;
  collapsedByDefault: boolean;
  collapsible: boolean;
  showDescription: boolean;
  showActivityCount: boolean;
}

export interface SectionNavigationSettings {
  displayInCourseIndex: boolean;
  openMode: SectionOpenMode;
  permalinkEnabled: boolean;
}

export interface SectionStudentExperienceSettings {
  showProgress: boolean;
  showCompletion: boolean;
}

/** Effective, normalized section settings returned by the backend. */
export interface SectionSettings {
  schemaVersion: 1;
  content: SectionContentSettings;
  presentation: SectionPresentationSettings;
  navigation: SectionNavigationSettings;
  studentExperience: SectionStudentExperienceSettings;
}

/** Settings response. Revision is row concurrency metadata, not JSONB content. */
export interface SectionSettingsResponse extends SectionSettings {
  revision: number;
}

/** Complete settings payload accepted by PUT. */
export type SectionSettingsRequest = SectionSettings;

/** Recursive partial payload accepted by the backend PATCH endpoint. */
export interface SectionSettingsPatchRequest {
  schemaVersion?: 1;
  content?: Partial<SectionContentSettings>;
  presentation?: Partial<SectionPresentationSettings>;
  navigation?: Partial<SectionNavigationSettings>;
  studentExperience?: Partial<SectionStudentExperienceSettings>;
}

export const DEFAULT_SECTION_SETTINGS: SectionSettings = {
  schemaVersion: 1,
  content: {
    format: 'HTML',
    html: '',
  },
  presentation: {
    displayStyle: 'CARD',
    accentColor: '#00E5FF',
    icon: 'book',
    collapsedByDefault: true,
    collapsible: true,
    showDescription: true,
    showActivityCount: true,
  },
  navigation: {
    displayInCourseIndex: true,
    openMode: 'INLINE',
    permalinkEnabled: true,
  },
  studentExperience: {
    showProgress: true,
    showCompletion: true,
  },
};

export const DEFAULT_SECTION_SETTINGS_RESPONSE: SectionSettingsResponse = {
  ...DEFAULT_SECTION_SETTINGS,
  revision: 0,
};

/**
 * Section of a course cohort as returned by the tpi-course backend.
 * Field names mirror the backend contract (camelCase) for both the list
 * item and the detail endpoints, which share the same schema.
 */
export interface SectionResponse {
  id: string;
  courseCohortId: string;
  parentSectionId?: string | null;
  title: string;
  description: string;
  orderIndex: number;
  isVisible: boolean;
  isActive: boolean;
  /** Authorization state resolved by the backend for the current user. */
  accessState?: SectionAccessState;
  /** Completion state resolved by the backend for the enrolled student. */
  isCompleted?: boolean;
  /** Whether this node must be completed before another node can be accessed. */
  isCompletionPrerequisite?: boolean;
  /** Safe prerequisite references explaining why this node is locked. */
  blockedBy?: readonly SectionBlockedBy[];
  activeActivityCount: number;
  settings: SectionSettingsResponse;
  createdAt: string;
  updatedAt: string;
  /**
   * Only on a unit of a non-primary roadmap drawn as a section: the Courses section it follows.
   * Missing when the unit belongs only to its roadmap.
   */
  linkedCourseSectionId?: string;
}

/**
 * Payload to create a section within a cohort.
 * Visibility defaults to false (hidden); an omitted orderIndex appends at the end.
 */
export interface CreateSectionRequest {
  title: string;
  description?: string;
  parentSectionId?: string;
  orderIndex?: number;
  isVisible?: boolean;
  settings?: SectionSettingsRequest;
}

/**
 * Payload to update an existing section (title, description, visibility).
 */
export interface UpdateSectionRequest {
  title: string;
  description?: string;
  isVisible?: boolean;
}

/**
 * Payload to reorder the active sections of a cohort. Must contain the complete
 * set of active section IDs, without duplicates.
 */
export interface ReorderSectionsRequest {
  orderedSectionIds: string[];
}

/**
 * Raw Spring Boot paginated response contract from the cohort sections endpoint.
 */
export interface SectionPageResponse {
  content: SectionResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Maximum page size allowed by the backend for the sections listing.
 */
export const SECTIONS_PAGE_SIZE = 50;

/**
 * Adapts a Spring Page response into the repository standard PaginatedResponse contract.
 */
export function toSectionPaginatedResponse(
  raw: SectionPageResponse | undefined,
): PaginatedResponse<SectionResponse> {
  const content = raw?.content ?? [];
  const meta: PaginationMeta = {
    page: raw?.page ?? 0,
    pageSize: raw?.size ?? SECTIONS_PAGE_SIZE,
    totalItems: raw?.totalElements ?? content.length,
    totalPages: raw?.totalPages ?? (content.length > 0 ? 1 : 0),
  };

  return {
    data: content,
    pagination: meta,
    success: true,
    timestamp: new Date().toISOString(),
  };
}

/**
 * Visual descriptor for a section's visibility, ensuring the state is never
 * conveyed by color alone (icon + text label + screen-reader label).
 */
export interface VisibilityConfig {
  /** i18n key of the visible label. */
  label: string;
  tone: 'success' | 'neutral';
  icon: 'check' | 'lock';
  /** i18n key of the screen-reader label. */
  ariaLabel: string;
}

/**
 * Resolves the accessible visibility descriptor for a section.
 */
export function visibilityConfig(isVisible: boolean): VisibilityConfig {
  return isVisible
    ? {
        label: 'courses.visibility.visible',
        tone: 'success',
        icon: 'check',
        ariaLabel: 'courses.visibility.visibleAria',
      }
    : {
        label: 'courses.visibility.hidden',
        tone: 'neutral',
        icon: 'lock',
        ariaLabel: 'courses.visibility.hiddenAria',
      };
}
