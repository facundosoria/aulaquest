import type { ProbeMode, RetentionClass } from '../../../../../core/models/llm-retention.model';

/** Why the organization cannot change the student keys right now. */
export type StudentKeysLockedReason = 'CODE_AGENT_OFF';

/** `GET/PUT /llm/admin/student-keys/settings`. */
export interface StudentKeysSettings {
  readonly enabled: boolean;
  /** The organization's code agent is off: the switch cannot be turned on. */
  readonly locked: boolean;
  readonly lockedReason: StudentKeysLockedReason | null;
  readonly disabledReason: StudentKeysLockedReason | null;
  readonly updatedAt: string | null;
  readonly updatedBy: string | null;
  /** Teachers may add providers and models to their course's catalog. */
  readonly teachersCanAdd: boolean;
}

/** One provider of `GET /llm/admin/student-keys/providers`. */
export interface StudentKeysProviderEntry {
  readonly provider: string;
  readonly providerLabel: string;
  readonly enabled: boolean;
  readonly modelsTotal: number;
  readonly modelsEnabled: number;
}

/** `GET /llm/admin/student-keys/providers`. */
export interface StudentKeysProvidersResponse {
  readonly providers: readonly StudentKeysProviderEntry[];
}

/** A model the ADMIN may enable for the students' own keys. */
export interface StudentKeysAdminModel {
  readonly deploymentId: string;
  readonly provider: string;
  readonly modelId: string;
  readonly displayName: string;
  readonly tutorEnabled: boolean;
  readonly codeAgentEnabled: boolean;
  readonly providerLabel: string;
  readonly host: string;
  readonly retentionClass: RetentionClass;
  readonly acceptedForAssistedLevels: boolean;
  readonly acceptedBy: string | null;
  readonly acceptedAt: string | null;
  readonly probeMode: ProbeMode;
}

/** `GET /llm/admin/byok-models`. */
export interface StudentKeysAdminModelsResponse {
  readonly models: readonly StudentKeysAdminModel[];
}

/** `PUT /llm/admin/student-keys/settings`. */
export interface StudentKeysSettingsRequest {
  readonly enabled: boolean;
  /** Absent = unchanged. */
  readonly teachersCanAdd?: boolean;
}

/** `PUT /llm/admin/student-keys/providers/{provider}`. */
export interface StudentKeysProviderRequest {
  readonly enabled: boolean;
}

/** One saved mark; the tutor never uses a student's key. */
export interface StudentKeysModelMark {
  readonly deploymentId: string;
  readonly tutorEnabled: false;
  readonly codeAgentEnabled: boolean;
  readonly acceptedForAssistedLevels?: boolean;
  readonly probeMode?: ProbeMode;
}

/** `PUT /llm/admin/byok-models`: it replaces every mark. */
export interface StudentKeysModelsRequest {
  readonly models: readonly StudentKeysModelMark[];
}

/** `POST /llm/admin/byok-models/catalog`: the organization adds a Codex model by hand. */
export interface StudentKeysCatalogRequest {
  readonly provider: 'chatgpt-codex';
  readonly modelId: string;
}

/** `GET /llm/admin/byok-providers`: the fixed list to pick from. */
export interface StudentKeysKnownEntry {
  readonly knownId: string;
  readonly label: string;
  readonly baseUrl: string;
}

/** A provider of the organization's catalog (no credential behind it). */
export interface StudentKeysCatalogProviderEntry {
  readonly id: string;
  readonly provider: string;
  readonly label: string;
  readonly baseUrl: string;
  readonly knownId: string | null;
  readonly models: number;
}

/** `GET /llm/admin/byok-providers`. */
export interface StudentKeysByokProvidersResponse {
  readonly known: readonly StudentKeysKnownEntry[];
  readonly providers: readonly StudentKeysCatalogProviderEntry[];
}

/** `POST /llm/admin/byok-providers`: a known provider, or one with its own OpenAI-compatible URL. */
export type StudentKeysByokProviderRequest =
  { readonly knownId: string } | { readonly label: string; readonly baseUrl: string };

/** `POST /llm/admin/byok-models/catalog` for a provider of the catalog (not Codex). */
export interface StudentKeysProviderModelRequest {
  readonly provider: string;
  readonly modelId: string;
  readonly acceptRetention: boolean;
}
