/**
 * Where the XP of a roadmap adds up (T-17.3): to the course total (`COURSE`) or to a total of its
 * own (`ROADMAP`). A change applies from then on; XP already earned stays where it was.
 */
export type ProgressScope = 'COURSE' | 'ROADMAP';

export const PROGRESS_SCOPES: readonly ProgressScope[] = ['COURSE', 'ROADMAP'];

/**
 * One live roadmap of a course, as `GET /courses/{courseId}/roadmaps` lists it (HU-57). The
 * case-converter interceptor turns the backend snake_case keys into these.
 */
export interface CourseRoadmap {
  readonly roadmapId: string;
  readonly courseId: string;
  readonly name: string;
  /** The roadmap the course routes (`/courses/{id}`) answer; exactly one per course. */
  readonly isPrimary: boolean;
  readonly progressScope: ProgressScope;
  /** Whether units follow Courses sections or belong only to this roadmap. */
  readonly sectionSource?: 'COURSE' | 'OWN';
  /** The course was archived in Courses: every roadmap of it is read-only. */
  readonly archived: boolean;
  readonly createdAt: string;
  /**
   * Every student of the course sees it (HU-61); when false, only those of `groupIds`. Missing
   * from a backend without HU-61 (T-61.1), which means everyone, as before.
   */
  readonly visibleToAll?: boolean;
  /** Courses groups that see it when it is not for everyone. Empty or missing when it is. */
  readonly groupIds?: readonly string[];
  /** Hidden from students (the teacher still sees it). Missing from an older backend: visible. */
  readonly isHidden?: boolean;
}

/** Whether only some groups see the roadmap; a backend without HU-61 means everyone. */
export function isForSomeGroups(roadmap: CourseRoadmap): boolean {
  return roadmap.visibleToAll === false;
}

/** Roadmaps visible to a selected course group; an empty group keeps the course-wide view. */
export function roadmapsVisibleToGroup(
  roadmaps: readonly CourseRoadmap[],
  groupId: string | null | undefined,
): CourseRoadmap[] {
  if (!groupId) return [...roadmaps];
  return roadmaps.filter(
    roadmap => roadmap.visibleToAll !== false || roadmap.groupIds?.includes(groupId),
  );
}

/** Course settings of the roadmap service (T-57.1). */
export interface CourseRoadmapSettings {
  readonly courseId: string;
  /** Whether the course may have more than one roadmap. Off by default. */
  readonly multipleRoadmapsAllowed: boolean;
}

/** Partial edit of a roadmap (`PATCH /roadmaps/{id}`): what is left out does not change. */
export interface CourseRoadmapPatch {
  readonly name?: string;
  /** Only `true`: the primary roadmap changes by picking another one. */
  readonly isPrimary?: true;
  readonly progressScope?: ProgressScope;
  /** Hides it from students (`true`) or shows it again (`false`); the primary cannot be hidden. */
  readonly isHidden?: boolean;
}

/**
 * A unit or node of a clone that lost its anchor to Courses: when a roadmap is cloned into another
 * course, those sections and materials do not exist there, so the teacher has to link them again.
 */
export interface UnlinkedItem {
  readonly type: 'SECTION' | 'NODE';
  readonly id: string;
  readonly name: string;
}

/** Answer of `POST /roadmaps/{id}/clone` (T-71.2): the new roadmap plus what lost its anchor. */
export interface ClonedRoadmap extends CourseRoadmap {
  readonly unlinked: readonly UnlinkedItem[];
}

/** Most characters a roadmap name may have (`RoadmapEntity.NAME_MAX_LENGTH`). */
export const ROADMAP_NAME_MAX_LENGTH = 120;

/**
 * Backend error codes of the roadmap management (problem+json `type` suffix) that the screen
 * explains with its own message. Any other code falls back to a generic one.
 */
const KNOWN_ERRORS: Readonly<Record<string, string>> = {
  'roadmap.multiple-not-allowed': 'multipleNotAllowed',
  ROADMAP_MULTIPLE_NOT_ALLOWED: 'multipleNotAllowed',
  'roadmap.name-taken': 'nameTaken',
  ROADMAP_NAME_TAKEN: 'nameTaken',
  'roadmap.name-required': 'nameRequired',
  ROADMAP_NAME_REQUIRED: 'nameRequired',
  'roadmap.primary-own': 'primaryOwn',
  ROADMAP_PRIMARY_OWN: 'primaryOwn',
  'roadmap.primary-archive': 'primaryArchive',
  ROADMAP_PRIMARY_ARCHIVE: 'primaryArchive',
  'roadmap.primary-hidden': 'primaryHidden',
  ROADMAP_PRIMARY_HIDDEN: 'primaryHidden',
  'roadmap.primary-unset': 'primaryUnset',
  ROADMAP_PRIMARY_UNSET: 'primaryUnset',
  'course.archived': 'courseArchived',
  ROADMAP_COURSE_ARCHIVED: 'courseArchived',
  'course.not-owner': 'notOwner',
  ROADMAP_COURSE_NOT_OWNER: 'notOwner',
  'roadmap.not-found-by-id': 'notFound',
  ROADMAP_NOT_FOUND_BY_ID: 'notFound',
  'roadmap.conflict': 'conflict',
  ROADMAP_CONFLICT: 'conflict',
  'roadmap.groups-required': 'groupsRequired',
  ROADMAP_GROUPS_REQUIRED: 'groupsRequired',
  'roadmap.group-unknown': 'groupUnknown',
  ROADMAP_GROUP_UNKNOWN: 'groupUnknown',
  'roadmap.group-uncovered': 'groupUncovered',
  ROADMAP_GROUP_UNCOVERED: 'groupUncovered',
};

/** i18n key (under `courseRoadmaps.errors`) of the message for a backend error code. */
export function roadmapErrorKey(code: string): string {
  return `courseRoadmaps.errors.${KNOWN_ERRORS[code] ?? 'unknown'}`;
}

/**
 * The clone dialog reads some codes differently: the problem is in the target course, not in the
 * one the teacher is looking at.
 */
const CLONE_ERRORS: Readonly<Record<string, string>> = {
  'roadmap.multiple-not-allowed': 'multipleNotAllowed',
  ROADMAP_MULTIPLE_NOT_ALLOWED: 'multipleNotAllowed',
  'course.archived': 'courseArchived',
  ROADMAP_COURSE_ARCHIVED: 'courseArchived',
  'course.not-owner': 'notOwner',
  ROADMAP_COURSE_NOT_OWNER: 'notOwner',
};

/** i18n key of the message for a backend error code of the clone dialog. */
export function cloneErrorKey(code: string): string {
  const key = CLONE_ERRORS[code];
  return key ? `courseRoadmaps.clone.errors.${key}` : roadmapErrorKey(code);
}

/** Whether the error code says the field the teacher typed is wrong, so it shows at the field. */
export function isNameError(code: string): boolean {
  return [
    'roadmap.name-taken',
    'roadmap.name-required',
    'ROADMAP_NAME_TAKEN',
    'ROADMAP_NAME_REQUIRED',
  ].includes(code);
}
