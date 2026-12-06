import type { RetentionClass } from '../../../core/models/llm-retention.model';
import type {
  AssistanceLevel,
  EffectiveReason,
} from '../../profile/data-access/assistant-key.models';

/** How the IDE assistant picks the key in practice attempts. */
export type StudentKeyPracticeMode = 'SYSTEM_ONLY' | 'STUDENT_THEN_SYSTEM' | 'STUDENT_ONLY';

export const STUDENT_KEY_PRACTICE_MODES: readonly StudentKeyPracticeMode[] = [
  'SYSTEM_ONLY',
  'STUDENT_THEN_SYSTEM',
  'STUDENT_ONLY',
];

/** The only function a course pins an assisted model for: Ask and Agent. */
export type StudentKeyFunction = 'code_agent';

export const STUDENT_KEY_FUNCTIONS: readonly StudentKeyFunction[] = ['code_agent'];

/** A model the course already uses for the students' keys of a provider and function. */
export interface StudentKeyPolicyModel {
  readonly provider: string;
  readonly function: StudentKeyFunction;
  readonly deploymentId: string;
  readonly modelId: string;
  /** Only in `models`: `false` when the admin no longer enables the model for BYOK. */
  readonly valid?: boolean;
}

/** A model the teacher can pick for a provider. */
export interface StudentKeyAvailableModel extends StudentKeyPolicyModel {
  readonly displayName: string;
  /** Name of the provider; the id is dynamic, so a missing label falls back to it. */
  readonly providerLabel?: string;
  readonly retentionClass?: RetentionClass;
  readonly acceptedForAssistedLevels?: boolean;
  /**
   * `false` in a `code_agent` model: with a student's key it only serves the Socratic tutor until
   * the admin accepts it for the Assisted and Agent levels. A missing value is read as allowed.
   */
  readonly assistedAllowed?: boolean;
}

/** What the server says about one assistance level: does the function answer, and why not. */
export interface StudentKeyEffectiveLevel {
  readonly assistance: AssistanceLevel;
  readonly function: StudentKeyFunction;
  readonly available: boolean;
  readonly reason: EffectiveReason | null;
  /** `false`: even with models pinned, the student's key is not used at this level. */
  readonly byokApplicable?: boolean;
}

/** `GET/PUT /llm/courses/{courseId}/student-key-policy`. */
export interface StudentKeyPolicy {
  readonly courseId: string;
  readonly configured: boolean;
  readonly practiceMode: StudentKeyPracticeMode;
  /** Assessments always use the platform key. */
  readonly assessmentMode: 'SYSTEM_ONLY';
  readonly models: readonly StudentKeyPolicyModel[];
  readonly availableModels: readonly StudentKeyAvailableModel[];
  readonly admittedProviders: readonly string[];
  readonly updatedAt: string | null;
  readonly updatedBy: string | null;
  /** Whether the organization offers student keys at all; a course cannot use them when it is off. */
  readonly organizationEnabled: boolean;
  /** `CODE_AGENT_OFF` when the organization's code agent is off, so nothing can be turned on. */
  readonly organizationLockedReason: 'CODE_AGENT_OFF' | null;
  /** State of each level with the saved policy; the section shows it whatever the mode. */
  readonly effective: readonly StudentKeyEffectiveLevel[];
}

/** Body of the PUT: the mode and the deployment picked for each provider and function. */
export interface StudentKeyPolicyRequest {
  readonly practiceMode: StudentKeyPracticeMode;
  readonly models: readonly {
    readonly provider: string;
    readonly function: StudentKeyFunction;
    readonly deploymentId: string;
  }[];
}

/** `GET /llm/courses/{courseId}/student-key-policy/provider-impact?provider=...`. */
export interface StudentKeyProviderImpact {
  readonly courseId: string;
  readonly provider: string;
  readonly primaryCount: number;
  readonly backupCount: number;
}

export type StudentKeyState = 'CONFIGURED' | 'FAILING' | 'MISSING';

/** One student in `GET .../student-keys`. */
export interface StudentKeyEntry {
  readonly studentId: string;
  readonly status: StudentKeyState;
  readonly providers: readonly string[];
}

/** `GET /llm/courses/{courseId}/student-keys`; the server lists the whole roster. */
export interface StudentKeysReport {
  readonly courseId: string;
  readonly practiceMode: StudentKeyPracticeMode;
  readonly students: readonly StudentKeyEntry[];
  readonly total: number;
  readonly withoutKey: number;
  readonly failing: number;
}

/** A row of the status table: the roster name joined with the key state. */
export interface StudentKeyRow {
  readonly studentId: string;
  /** `null` when the roster has no name for the student: the screen shows a translated text. */
  readonly name: string | null;
  readonly status: StudentKeyState;
}

export interface StudentKeyTotals {
  readonly total: number;
  readonly withoutKey: number;
  readonly failing: number;
}

/** A well-known OpenAI-compatible provider the teacher can add with one click. */
export interface StudentKeyCatalogKnown {
  readonly knownId: string;
  readonly label: string;
  readonly baseUrl: string;
}

/** A catalog provider of the organization or of the course; only the course ones are removable. */
export interface StudentKeyCatalogProvider {
  readonly id: string;
  readonly provider: string;
  readonly label: string;
  readonly baseUrl: string;
  readonly knownId: string | null;
  readonly scope: 'ORGANIZATION' | 'COURSE';
  readonly removable: boolean;
}

/** A model the teacher added to the catalog of this course. */
export interface StudentKeyCatalogModel {
  readonly deploymentId: string;
  readonly provider: string;
  readonly modelId: string;
  readonly retentionClass?: RetentionClass;
  readonly acceptedForAssistedLevels?: boolean;
}

/** `GET /llm/courses/{courseId}/student-key-catalog`. */
export interface StudentKeyCatalog {
  readonly teachersCanAdd: boolean;
  readonly known: readonly StudentKeyCatalogKnown[];
  readonly providers: readonly StudentKeyCatalogProvider[];
  readonly models: readonly StudentKeyCatalogModel[];
}

/** Body of the provider POST: a known id, or a name with its own URL. */
export type StudentKeyCatalogProviderRequest =
  { readonly knownId: string } | { readonly label: string; readonly baseUrl: string };

/** Body of the model POST. */
export interface StudentKeyCatalogModelRequest {
  readonly provider: string;
  readonly modelId: string;
  readonly acceptRetention: boolean;
}
