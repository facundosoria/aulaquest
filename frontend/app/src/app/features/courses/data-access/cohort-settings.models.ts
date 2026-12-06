import { CohortModality } from './course-cohort.models';

/** Maximum length accepted by the backend for the cohort display name. */
export const DISPLAY_NAME_MAX_LENGTH = 50;

/** Maximum length of the short description, shared by Course Bases and cohorts. */
export const SHORT_DESCRIPTION_MAX_LENGTH = 150;

/** Maximum length of the long description, shared by Course Bases and cohorts. */
export const LONG_DESCRIPTION_MAX_LENGTH = 1500;

/** Maximum length accepted by the backend for the classroom. */
export const CLASSROOM_MAX_LENGTH = 200;

/** Maximum length accepted for the tags string of a cohort. */
export const COHORT_TAGS_MAX_LENGTH = 100;

/** Maximum length allowed for a single individual tag in a cohort. */
export const SINGLE_TAG_MAX_LENGTH = 50;

/**
 * Validates a comma-separated list of cohort tags.
 * Returns an error message if invalid, or an empty string if valid.
 */
export function validateCohortTags(
  rawTags: string,
  t: (key: string, params?: Record<string, string | number>) => string,
): string {
  const raw = rawTags.trim();
  if (raw.length > COHORT_TAGS_MAX_LENGTH) {
    return t('courses.settingsForm.errors.maxLength', { max: COHORT_TAGS_MAX_LENGTH });
  }
  const items = raw
    .split(',')
    .map(tag => tag.trim())
    .filter(Boolean);
  return items.some(tag => tag.length > SINGLE_TAG_MAX_LENGTH)
    ? t('courses.settingsForm.errors.maxLength', { max: SINGLE_TAG_MAX_LENGTH })
    : '';
}

/**
 * Highest student limit tpi-course accepts for a cohort (`CohortSettingsValidator`). The settings
 * form, the cohort modal and the course import all read it from here.
 */
export const MAX_STUDENTS_LIMIT = 350;

/**
 * Hours an invitation link stays valid when the cohort configures none.
 * 72 h is the default of the Courses backend (CohortInvitationRules), which
 * resolves missing settings to this same value.
 */
export const DEFAULT_INVITATION_LINK_TTL_HOURS = 72;

/** Lowest link lifetime a cohort may configure, per the Courses rules. */
export const MIN_INVITATION_LINK_TTL_HOURS = 1;

/** Highest link lifetime a cohort may configure: 30 days. */
export const MAX_INVITATION_LINK_TTL_HOURS = 720;

/** Days before the professor is alerted when the cohort configures none. */
export const DEFAULT_REGISTRATION_ALERT_DAYS = 7;

/** Lowest alert delay a cohort may configure. */
export const MIN_REGISTRATION_ALERT_DAYS = 1;

/** Highest alert delay a cohort may configure. */
export const MAX_REGISTRATION_ALERT_DAYS = 60;

/** Days of the week a cohort can hold classes, in week order, as tpi-course stores them. */
export const CLASS_DAYS = [
  'MONDAY',
  'TUESDAY',
  'WEDNESDAY',
  'THURSDAY',
  'FRIDAY',
  'SATURDAY',
  'SUNDAY',
] as const;

/** One day of the week of `settings.classDays` (ISO name, upper case). */
export type ClassDay = (typeof CLASS_DAYS)[number];

/** General external link configured for a course (e.g. Discord, Drive, WhatsApp). */
export interface CourseGeneralLink {
  id: string;
  name: string;
  description: string;
  url: string;
}

/**
 * Configurable data of a Course Cohort stored by the backend in its `settings`.
 * Missing texts are represented as empty strings and a missing limit as null.
 */
export interface CohortSettings {
  displayName: string;
  description: string;
  shortDescription: string;
  longDescription: string;
  color: string;
  modality: CohortModality | '';
  startTime: string;
  endTime: string;
  /** Days of the week with class, in week order. Empty when the cohort has none loaded. */
  classDays: ClassDay[];
  classroom: string;
  enrollmentStartDate: string;
  enrollmentDeadline: string;
  maxStudents: number | null;
  tags: string[];
  visibility: 'PUBLIC' | 'PRIVATE';
  /** Hours an invitation link stays valid (1–720, default 72). */
  invitationLinkTtlHours: number | null;
  /** Days before the professor is alerted about an unfinished invitation (1–60, default 7). */
  registrationAlertDays: number | null;
  gitOrganization: string;
  generalLinks: CourseGeneralLink[];
}

/**
 * Settings keys to change. A key sent as null or empty text is removed; any
 * other key is stored by the backend as received.
 */
export type CohortSettingsChanges = {
  [K in keyof CohortSettings]?: CohortSettings[K] | null;
} & Record<string, unknown>;

/**
 * Payload of PATCH /course-cohorts/{id}: the subject, the dates and the AI flag, which are
 * cohort columns, and the settings keys that changed. Omitted fields keep their value.
 */
export interface UpdateCohortConfigurationRequest {
  /** Active subject (Course Base) the cohort moves to. Omit it to keep the current one. */
  courseBaseId?: string;
  startDate?: string;
  endDate?: string;
  aiEnabled?: boolean;
  /**
   * Persisted practical-authoring preference. Omit it to keep the stored value; the backend
   * authorizes authoring only when this and `aiEnabled` are both explicitly true.
   */
  authoringEnabled?: boolean;
  settings?: CohortSettingsChanges;
}

/** Named color the user can pick to identify a cohort. */
export interface CohortColorOption {
  value: string;
  label: string;
}

/** The ui-kit categories (`--category-1..8`), offered in the configuration form; the empty value means no color. Labels are i18n keys. */
export const COHORT_COLOR_OPTIONS: CohortColorOption[] = [
  { value: '', label: 'courses.options.color.none' },
  { value: '#38bdf8', label: 'courses.options.color.blue' },
  { value: '#f472b6', label: 'courses.options.color.pink' },
  { value: '#a3e635', label: 'courses.options.color.green' },
  { value: '#f97316', label: 'courses.options.color.orange' },
  { value: '#a78bfa', label: 'courses.options.color.violet' },
  { value: '#fbbf24', label: 'courses.options.color.yellow' },
  { value: '#2dd4bf', label: 'courses.options.color.teal' },
  { value: '#c084fc', label: 'courses.options.color.purple' },
];

/** Modalities offered in the configuration form; the empty value means not defined. Labels are i18n keys. */
export const COHORT_MODALITY_OPTIONS: { value: CohortModality | ''; label: string }[] = [
  { value: '', label: 'courses.options.modality.none' },
  { value: 'PRESENTIAL', label: 'courses.modality.PRESENTIAL' },
  { value: 'VIRTUAL', label: 'courses.modality.VIRTUAL' },
  { value: 'HYBRID', label: 'courses.modality.HYBRID' },
];

/** Visibility policies offered for a cohort. PRIVATE (professors only) is the default. Labels are i18n keys. */
export const COHORT_VISIBILITY_OPTIONS: { value: 'PUBLIC' | 'PRIVATE'; label: string }[] = [
  { value: 'PRIVATE', label: 'courses.options.visibility.PRIVATE' },
  { value: 'PUBLIC', label: 'courses.options.visibility.PUBLIC' },
];

const MODALITIES: readonly string[] = ['PRESENTIAL', 'VIRTUAL', 'HYBRID'];

/**
 * Reads the configurable data from a cohort `settings` object, ignoring unknown or malformed values.
 * The case converter delivers every key in camelCase, so only the camelCase contract is read.
 */
export function readCohortSettings(
  settings: Record<string, unknown> | null | undefined,
): CohortSettings {
  const text = (key: string): string => {
    const value = settings?.[key];
    return typeof value === 'string' ? value : '';
  };
  const modality = text('modality');
  const rawMaxStudents = settings?.['maxStudents'];
  const rawTags = settings?.['tags'];
  let tags: string[] = [];
  if (Array.isArray(rawTags)) {
    tags = rawTags.map(t => String(t).trim()).filter(Boolean);
  } else if (typeof rawTags === 'string' && rawTags.trim()) {
    tags = rawTags
      .split(',')
      .map(t => t.trim())
      .filter(Boolean);
  }
  const rawClassDays = settings?.['classDays'];
  const storedClassDays = Array.isArray(rawClassDays)
    ? rawClassDays.map(day => String(day).trim().toUpperCase())
    : [];
  // Week order, whatever order was stored; anything that is not a day of the week is ignored.
  const classDays = CLASS_DAYS.filter(day => storedClassDays.includes(day));
  const rawVisibility = text('visibility');
  const visibility = rawVisibility === 'PUBLIC' ? 'PUBLIC' : 'PRIVATE';
  const integerOrNull = (
    key: 'invitationLinkTtlHours' | 'registrationAlertDays',
  ): number | null => {
    const value = settings?.[key];
    return typeof value === 'number' && Number.isInteger(value) ? value : null;
  };
  const gitOrganization =
    text('gitOrganization') || text('organization') || text('githubOrganization');
  const rawLinks = settings?.['generalLinks'];
  let generalLinks: CourseGeneralLink[] = [];
  if (Array.isArray(rawLinks)) {
    generalLinks = rawLinks
      .filter((item): item is Record<string, unknown> => typeof item === 'object' && item !== null)
      .map(item => ({
        id: typeof item['id'] === 'string' ? item['id'] : '',
        name: typeof item['name'] === 'string' ? item['name'] : '',
        description: typeof item['description'] === 'string' ? item['description'] : '',
        url:
          typeof item['url'] === 'string'
            ? item['url']
            : typeof item['link'] === 'string'
              ? item['link']
              : '',
      }))
      .filter(l => l.name.trim().length > 0 || l.url.trim().length > 0);
  }
  const storedShortDescription = text('shortDescription');
  const longDescription = text('longDescription');
  const legacyDescription = text('description');
  const description = storedShortDescription || legacyDescription || longDescription;
  // Cohorts saved before the short/long split only have `description`: read it as the short one.
  // The long description never falls back to the short one, so it can be left empty.
  const shortDescription = storedShortDescription || (longDescription ? '' : legacyDescription);
  const displayName = text('displayName') || text('name') || text('cohortName');
  return {
    displayName,
    description,
    shortDescription,
    longDescription,
    color: text('color'),
    modality: MODALITIES.includes(modality) ? (modality as CohortModality) : '',
    startTime: text('startTime'),
    endTime: text('endTime'),
    classDays,
    classroom: text('classroom'),
    enrollmentStartDate: text('enrollmentStartDate'),
    enrollmentDeadline: text('enrollmentDeadline'),
    maxStudents:
      typeof rawMaxStudents === 'number' && Number.isInteger(rawMaxStudents) && rawMaxStudents > 0
        ? rawMaxStudents
        : null,
    tags,
    visibility,
    invitationLinkTtlHours: integerOrNull('invitationLinkTtlHours'),
    registrationAlertDays: integerOrNull('registrationAlertDays'),
    gitOrganization,
    generalLinks,
  };
}

/** Name to show for a cohort: its configured display name, or the course base name. */
export function cohortDisplayName(cohort: {
  courseBaseName: string;
  settings?: Record<string, unknown> | null;
}): string {
  return readCohortSettings(cohort.settings).displayName || cohort.courseBaseName;
}
