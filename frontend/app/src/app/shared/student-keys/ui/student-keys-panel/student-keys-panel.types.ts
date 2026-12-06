import type { ProbeMode, RetentionClass } from '../../../../core/models/llm-retention.model';

export type StudentKeysRole = 'admin' | 'teacher';
export type StudentKeysFallback = 'STUDENT_THEN_SYSTEM' | 'STUDENT_ONLY';
export type StudentKeysProbeMode = ProbeMode;
export type StudentKeysRetentionClass = RetentionClass;
/** Estado del interruptor principal. */
export type StudentKeysMainState = 'on' | 'off' | 'lockedByAgent' | 'lockedByOrg';
/** Aviso bajo el encabezado; null sin aviso. */
export type StudentKeysNotice = 'agentOff' | 'orgOff' | 'off' | null;

export interface StudentKeysProviderView {
  readonly id: string; // 'openai', 'chatgpt-codex', ...
  readonly label: string;
  readonly auth: 'apiKey' | 'chatgptAccount'; // 'chatgptAccount' solo para 'chatgpt-codex'
  readonly enabled: boolean; // admin: interruptor de la organización; profesor: tiene modelos en el curso
  readonly modelsTotal: number;
  readonly modelsEnabled: number;
}

export interface StudentKeysModelView {
  readonly deploymentId: string;
  readonly modelId: string;
  readonly enabled: boolean; // admin: code_agent_enabled; profesor: está en models del curso
  readonly retentionClass: StudentKeysRetentionClass;
  readonly accepted: boolean; // accepted_for_assisted_levels
  readonly needsAcceptance: boolean; // admin y retentionClass != FORCED_NO_STORE y !accepted: el switch va bloqueado
  readonly probeMode: StudentKeysProbeMode | null; // admin y no Codex; null en el resto
  readonly position: number | null; // profesor: 1..n entre los habilitados; deshabilitados y admin: null
  readonly removable?: boolean; // profesor: el modelo es del catálogo del curso (se puede quitar)
  readonly lastEnabled: boolean; // profesor con el curso prendido: es el único modelo habilitado del curso
  readonly orgDisabled?: boolean; // profesor: el curso lo tenía y la organización lo deshabilitó
}

/** Teacher: removing a provider that students use as primary or backup key waits for a yes. */
export interface StudentKeysProviderOffConfirm {
  readonly provider: string;
  readonly label: string;
  readonly primary: number;
  readonly backup: number;
}

/** A model the course pinned and the organization no longer enables. */
export interface StudentKeysStaleModelView {
  readonly deploymentId: string;
  readonly modelId: string;
  readonly provider: string;
  readonly providerLabel: string; // label known for the provider, else the provider id
}

/** A provider the organization offers to pick from when adding to the catalog. */
export interface StudentKeysKnownProvider {
  readonly knownId: string;
  readonly label: string;
  readonly baseUrl: string;
}
export interface StudentKeysCatalogProvider {
  readonly id: string;
  readonly provider: string;
  readonly label: string;
  readonly baseUrl: string;
  readonly knownId?: string | null;
  readonly models: number;
  readonly scope: 'ORGANIZATION' | 'COURSE';
  readonly removable: boolean;
}
export interface StudentKeysCatalogView {
  readonly canAdd: boolean; // admin: true; teacher: teachers_can_add
  readonly known: readonly StudentKeysKnownProvider[];
  readonly providers: readonly StudentKeysCatalogProvider[];
}
export type StudentKeysProviderDraft =
  { readonly knownId: string } | { readonly label: string; readonly baseUrl: string };
export interface StudentKeysModelDraft {
  readonly provider: string;
  readonly modelId: string;
  readonly acceptRetention: boolean;
}

export interface StudentKeysPanelView {
  readonly role: StudentKeysRole;
  readonly main: StudentKeysMainState;
  readonly notice: StudentKeysNotice;
  readonly fallback: StudentKeysFallback | null; // profesor con el curso prendido; si no null
  readonly providers: readonly StudentKeysProviderView[];
  readonly selectedProvider: string | null;
  readonly models: readonly StudentKeysModelView[]; // del proveedor elegido, en orden
  readonly busy: boolean; // un guardado en curso: deshabilita todos los controles
  readonly error: string | null; // texto ya traducido de la última falla; null sin falla
  readonly addError: string | null; // falla del alta en el catálogo (409/422), ya traducida
  readonly providerOffConfirm?: StudentKeysProviderOffConfirm | null; // profesor: confirmación pendiente
  readonly staleModels?: readonly StudentKeysStaleModelView[]; // teacher only; absent or empty = none
  readonly catalog?: StudentKeysCatalogView; // absent = no catalog section
  readonly teachersCanAdd?: boolean; // admin: the organization switch
}

export interface StudentKeysModelToggle {
  readonly deploymentId: string;
  readonly enabled: boolean;
}
export interface StudentKeysProviderToggle {
  readonly provider: string;
  readonly enabled: boolean;
}
export interface StudentKeysModelMove {
  readonly deploymentId: string;
  readonly direction: -1 | 1;
}
export interface StudentKeysAcceptance {
  readonly deploymentId: string;
  readonly accepted: boolean;
}
export interface StudentKeysProbeChange {
  readonly deploymentId: string;
  readonly probeMode: StudentKeysProbeMode;
}
