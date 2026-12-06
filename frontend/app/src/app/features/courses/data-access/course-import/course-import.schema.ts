import {
  CLASSROOM_MAX_LENGTH,
  DISPLAY_NAME_MAX_LENGTH,
  LONG_DESCRIPTION_MAX_LENGTH,
  MAX_STUDENTS_LIMIT,
  SHORT_DESCRIPTION_MAX_LENGTH,
} from '../cohort-settings.models';

import type { ChallengeType as PracticalModality } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import type { CourseImportKeyLanguage } from './course-import.aliases';

/** Value of the `format` key every course import document must carry. */
export const COURSE_IMPORT_FORMAT = 'tpi.course-create/v1';

export type CohortModalityCanonical = 'PRESENTIAL' | 'VIRTUAL' | 'HYBRID';
export type CohortVisibilityCanonical = 'PUBLIC' | 'PRIVATE';
/** Biome identifiers of the backend (`Biome` enum of tpi-roadmap). */
export const COURSE_IMPORT_BIOMES = [
  'MEADOW',
  'DESERT',
  'SNOW',
  'LAVA',
  'SPACE',
  'JAPAN',
  'ZOMBIE',
  'CYBERPUNK',
  'CEMETERY',
  'PIRATE_ISLAND',
] as const;
export type CohortBiomeCanonical = (typeof COURSE_IMPORT_BIOMES)[number];
export type ImportMaterialType = 'LINK' | 'VIDEO_EXTERNAL' | 'GITHUB_REPO';
export type ImportChallengeType = 'THEORETICAL' | 'PRACTICAL';
export type ImportLivesPolicy = 'STANDARD' | 'RECOVERY' | 'LLM';
export type ImportDifficulty = 'BASIC' | 'MEDIUM' | 'ADVANCED';
export type ImportQuestionType =
  'MULTIPLE_CHOICE' | 'TRUE_FALSE' | 'SHORT_ANSWER' | 'NUMERIC' | 'OPEN_ANSWER';

export interface ImportOption {
  readonly text: string;
  readonly correct: boolean;
}

export interface ImportSubject {
  readonly name: string;
  readonly shortName?: string;
  readonly shortDescription?: string;
  readonly longDescription?: string;
}

export interface ImportCohort {
  readonly displayName: string;
  readonly shortDescription?: string;
  readonly longDescription?: string;
  readonly startDate: string;
  readonly endDate: string;
  readonly modality: CohortModalityCanonical;
  readonly startTime?: string;
  readonly endTime?: string;
  readonly classroom?: string;
  readonly maxStudents?: number;
  readonly enrollmentStartDate?: string;
  readonly enrollmentDeadline?: string;
  readonly color?: string;
  readonly tags: readonly string[];
  readonly visibility: CohortVisibilityCanonical;
  readonly gitOrganization?: string;
  readonly aiEnabled: boolean;
  /** Biomes available to the course (`cohort.biomes`). Absent means all of them. */
  readonly biomes?: readonly CohortBiomeCanonical[];
  readonly professors: readonly string[];
}

export interface ImportMaterial {
  readonly ref: string;
  readonly type: ImportMaterialType;
  readonly title: string;
  readonly url: string;
  readonly description?: string;
}

export interface ImportPendingFile {
  readonly name: string;
  readonly description?: string;
}

export interface ImportQuizQuestion {
  readonly ref: string;
  readonly text: string;
  readonly options: readonly ImportOption[];
}

export interface ImportQuiz {
  readonly ref: string;
  readonly title: string;
  readonly description?: string;
  readonly questions: readonly ImportQuizQuestion[];
}

export interface ImportSection {
  readonly ref: string;
  readonly name: string;
  readonly description?: string;
  readonly isVisible: boolean;
  readonly materials: readonly ImportMaterial[];
  readonly quizzes: readonly ImportQuiz[];
  readonly pendingFiles: readonly ImportPendingFile[];
}

export interface ImportTheoryQuestion {
  readonly ref: string;
  readonly type: ImportQuestionType;
  readonly statement: string;
  readonly options?: readonly ImportOption[];
  readonly answer?: string | number | boolean;
  readonly tolerance?: number;
  readonly rubric?: string;
}

interface ImportChallengeBase {
  readonly ref: string;
  readonly title: string;
  readonly description?: string;
  readonly difficulty: ImportDifficulty;
  readonly retries: number;
  readonly approvalThreshold: number;
  /** Lives policy of the roadmap node (`LivesPolicy` of tpi-roadmap). Absent: the backend default. */
  readonly livesPolicy?: ImportLivesPolicy;
}

export interface ImportTheoreticalChallenge extends ImportChallengeBase {
  readonly type: 'THEORETICAL';
  readonly questions: readonly ImportTheoryQuestion[];
}

export interface ImportPracticalChallenge extends ImportChallengeBase {
  readonly type: 'PRACTICAL';
  readonly statement: string;
  /** Upper case after parsing: JAVA, JAVASCRIPT, TYPESCRIPT, SQL or CSHARP. */
  readonly language: string;
  /** Lower case technology ids: java, javascript, typescript, sql-query, csharp, angular, h2. */
  readonly technologies: readonly string[];
  /** Stack id: spring-boot, spring-boot-jpa-h2, aspnet-core or aspnet-core-efcore-sqlite. Optional. */
  readonly stack?: string;
  /** Upper case after parsing: NONE, ANGULAR, TYPESCRIPT or JAVASCRIPT. Null means none. */
  readonly frontend?: string | null;
  /** Upper case after parsing: NONE or H2. Null means none. */
  readonly persistence?: string | null;
  /** Practical modality. Optional: absent means ALGORITHMS_WITH_AUTOMATIC_TESTS. */
  readonly practicalType?: PracticalModality;
  /** Code and tests the challenge starts with. Optional: absent means the base template only. */
  readonly template?: ImportPracticalTemplate;
}

/** One file of a practical template: its path in the repository and its full content. */
export interface ImportTemplateFile {
  readonly path: string;
  readonly content: string;
}

/** Files a practical challenge starts with: the base code and its visible and hidden tests. */
export interface ImportPracticalTemplate {
  readonly starterFiles: readonly ImportTemplateFile[];
  readonly visibleTests: readonly ImportTemplateFile[];
  readonly hiddenTests: readonly ImportTemplateFile[];
}

export type ImportChallenge = ImportTheoreticalChallenge | ImportPracticalChallenge;

export interface ImportUnit {
  readonly ref: string;
  readonly name: string;
  readonly description?: string;
  readonly isVisible: boolean;
  /** Materials of the whole unit, not of one of its subsections. */
  readonly materials: readonly ImportMaterial[];
  /** Pending files of the whole unit, not of one of its subsections. */
  readonly pendingFiles: readonly ImportPendingFile[];
  readonly sections: readonly ImportSection[];
  readonly challenges: readonly ImportChallenge[];
}

export interface CourseImportDocument {
  readonly format: typeof COURSE_IMPORT_FORMAT;
  readonly subject: ImportSubject;
  readonly cohort: ImportCohort;
  readonly units: readonly ImportUnit[];
}

export const COURSE_IMPORT_LIMITS = {
  maxBytes: 1024 * 1024,
  maxDepth: 8,
  /** Options of one question (the backend OPTIONS_MAX). */
  maxOptions: 10,
  /** Tags of one cohort (the backend's tag list limit). */
  maxTags: 20,
  refPattern: /^[A-Za-z0-9_-]{1,32}$/,
} as const;

/**
 * Text limits. The cohort fields reuse the values the cohort form enforces; the rest are the
 * import's own limits. Lengths count UTF-16 code units, as `String.length` does.
 */
export const COURSE_IMPORT_TEXT_LIMITS = {
  name: 200,
  title: 200,
  description: 2000,
  longDescription: 10000,
  /** Practical challenge statement (the backend STATEMENT_MAX). */
  statement: 20000,
  /** Quiz question text and theory question statement (the backend QUESTION_TEXT_MAX). */
  questionText: 1000,
  /** Option text (the backend OPTION_TEXT_MAX). */
  option: 500,
  /** Short answer text: the backend does not check it, the front keeps its own bound. */
  shortAnswer: 1000,
  code: 100,
  tag: 50,
  cohortDisplayName: DISPLAY_NAME_MAX_LENGTH,
  cohortShortDescription: SHORT_DESCRIPTION_MAX_LENGTH,
  cohortLongDescription: LONG_DESCRIPTION_MAX_LENGTH,
  classroom: CLASSROOM_MAX_LENGTH,
  maxStudents: MAX_STUDENTS_LIMIT,
} as const;

/**
 * Shortest unit or section name. Matches `GraphValidation.NAME_MIN_LENGTH` in tpi-roadmap, which
 * `CourseSectionsReconciliationService` applies when it creates sections from a course.
 */
export const MIN_SECTION_NAME_LENGTH = 3;

export type CourseImportIssueCode =
  | 'INVALID_JSON'
  | 'INVALID_JSON_AT'
  | 'DOCUMENT_TOO_LARGE'
  | 'TOO_DEEP'
  | 'UNSUPPORTED_FORMAT'
  | 'DUPLICATE_KEY'
  | 'LANGUAGE_CONFLICT'
  | 'UNKNOWN_KEY'
  | 'FORBIDDEN_FIELD'
  | 'REQUIRED'
  | 'BLANK'
  | 'TOO_FEW_OPTIONS'
  | 'MULTIPLE_DOCUMENTS'
  | 'INVALID_CHARACTERS'
  | 'NAME_TAKEN'
  | 'DUPLICATE_OPTION'
  | 'DUPLICATE_VALUE'
  | 'URL_WITH_CREDENTIALS'
  | 'INVALID_TYPE'
  | 'NOT_INTEGER'
  | 'INVALID_COLOR'
  | 'INVALID_EMAIL'
  | 'INVALID_ENUM'
  | 'INVALID_DATE'
  | 'INVALID_TIME'
  | 'DATE_ORDER'
  | 'DATE_IN_PAST'
  | 'TOO_LONG'
  | 'TOO_SHORT'
  | 'INVALID_REF'
  | 'DUPLICATE_REF'
  | 'INVALID_URL'
  | 'LIMIT_EXCEEDED'
  | 'HTML_NOT_ALLOWED'
  | 'OUT_OF_RANGE'
  | 'MISSING_QUESTIONS'
  | 'MISSING_CORRECT_OPTION'
  | 'INCOMPATIBLE_PRACTICAL_SETUP'
  | 'RECOVERY_SYSTEM_MANAGED'
  | 'PRACTICAL_TEMPLATE_UNSUPPORTED_SETUP'
  | 'PRACTICAL_TEMPLATE_INVALID_PATH'
  | 'PRACTICAL_TEMPLATE_DUPLICATE_PATH'
  | 'PRACTICAL_TEMPLATE_FILE_TOO_LARGE'
  | 'PRACTICAL_TEMPLATE_TOO_LARGE'
  | 'PRACTICAL_TEMPLATE_TOO_MANY_FILES'
  | 'PRACTICAL_TEMPLATE_HIDDEN_TESTS_REQUIRED'
  | 'PRACTICAL_TEMPLATE_INVALID_CONTENT';

/**
 * One problem found in the document. `path` is what the teacher wrote: the original keys and
 * array indices, e.g. `unidades[0].desafios[1].dificultad`.
 */
export interface CourseImportIssue {
  readonly path: string;
  readonly code: CourseImportIssueCode;
  readonly params?: Readonly<Record<string, string | number>>;
}

export interface CourseImportParseResult {
  readonly ok: boolean;
  readonly document: CourseImportDocument | null;
  readonly errors: readonly CourseImportIssue[];
  readonly warnings: readonly CourseImportIssue[];
  /** Language of the keys of each object, by canonical path (only when the document has aliases). */
  readonly keyLanguages?: Readonly<Record<string, CourseImportKeyLanguage>>;
}

/**
 * i18n key of an issue. OUT_OF_RANGE has three texts, chosen by the bounds the issue carries:
 * both (`between`), only `min`, or only `max`.
 */
export const courseImportIssueKey = (
  code: string,
  params?: Readonly<Record<string, string | number>>,
): string => {
  if (code === 'OUT_OF_RANGE' && params) {
    const hasMin = params['min'] !== undefined;
    const hasMax = params['max'] !== undefined;
    if (hasMin && !hasMax) return 'courses.import.errors.OUT_OF_RANGE_MIN';
    if (hasMax && !hasMin) return 'courses.import.errors.OUT_OF_RANGE_MAX';
  }
  return `courses.import.errors.${code}`;
};
