/** Classification of a parameter: COURSE (overridable per cohort) or SYSTEM (global platform). */
export type ParameterClassification = 'COURSE' | 'SYSTEM';

/** Value data type supported by the Backoffice dynamic parameter engine. */
export type ParameterValueType = 'INTEGER' | 'DECIMAL' | 'BOOLEAN' | 'STRING' | 'OBJECT' | 'ARRAY';

/** Who owns a definition: the whole platform or a single organization. */
export type ParameterScope = 'PLATFORM' | 'ORGANIZATION';

/**
 * Wire request payload sent to POST /api/backoffice/parameters.
 *
 * Every creation pairs with a capability offered by the owning microservice's catalog.
 */
export interface ParameterDefinitionRequest {
  param_key: string;
  name: string;
  description?: string;
  owner_microservice?: string;
  parameter_type: ParameterClassification;
  value_type: ParameterValueType;
  default_value: unknown;
  validation_rules?: Record<string, unknown> | null;
}

/** Wire response payload returned by POST /api/backoffice/parameters. */
export interface ParameterDefinitionResponse {
  param_key: string;
  name: string;
  description?: string;
  owner_microservice: string;
  parameter_type: ParameterClassification;
  value_type: ParameterValueType;
  default_value: unknown;
  validation_rules?: Record<string, unknown> | null;
  created_at?: string;
}

/** Definition of a selector option with i18n label key. */
export interface LocalizedOption {
  value: string;
  labelKey: string;
}

/** Microservice module options with i18n keys. */
export const OWNER_MICROSERVICE_KEYS: readonly LocalizedOption[] = [
  { value: 'T01_USERS', labelKey: 'admin.backoffice.parameters.create.services.t01' },
  { value: 'T02_COURSES', labelKey: 'admin.backoffice.parameters.create.services.t02' },
  { value: 'T03_CHALLENGES', labelKey: 'admin.backoffice.parameters.create.services.t03' },
  { value: 'T05_PRACTICES', labelKey: 'admin.backoffice.parameters.create.services.t05' },
  { value: 'T07_LLM', labelKey: 'admin.backoffice.parameters.create.services.t07' },
  { value: 'T08_ACCOUNTING', labelKey: 'admin.backoffice.parameters.create.services.t08' },
  { value: 'T09_MARKET', labelKey: 'admin.backoffice.parameters.create.services.t09' },
  { value: 'T10_ROADMAP', labelKey: 'admin.backoffice.parameters.create.services.t10' },
  { value: 'T12_BACKOFFICE', labelKey: 'admin.backoffice.parameters.create.services.t12' },
];

/** Parameter classification options with i18n keys. */
export const PARAMETER_TYPE_KEYS: readonly LocalizedOption[] = [
  { value: 'COURSE', labelKey: 'admin.backoffice.parameters.create.paramTypes.course' },
  { value: 'SYSTEM', labelKey: 'admin.backoffice.parameters.create.paramTypes.system' },
];

/** Value type options with i18n keys. */
export const VALUE_TYPE_KEYS: readonly LocalizedOption[] = [
  { value: 'INTEGER', labelKey: 'admin.backoffice.parameters.create.valueTypes.integer' },
  { value: 'DECIMAL', labelKey: 'admin.backoffice.parameters.create.valueTypes.decimal' },
  { value: 'BOOLEAN', labelKey: 'admin.backoffice.parameters.create.valueTypes.boolean' },
  { value: 'STRING', labelKey: 'admin.backoffice.parameters.create.valueTypes.string' },
  { value: 'OBJECT', labelKey: 'admin.backoffice.parameters.create.valueTypes.object' },
  { value: 'ARRAY', labelKey: 'admin.backoffice.parameters.create.valueTypes.array' },
];

export interface ParameterCapability {
  param_key: string;
  name: string;
  description?: string;
  parameter_type: ParameterClassification;
  /** Absent reads as `ORGANIZATION`, like the Backoffice default. */
  scope?: ParameterScope;
  value_type: ParameterValueType;
  default_value: unknown;
  validation_rules?: Record<string, unknown> | null;
  readiness: 'READY' | 'PLANNED';
  status: string;
  drift: boolean;
}

export interface ParameterRejection {
  param_key: string;
  code: string;
}

export interface MicroserviceCapabilitiesResponse {
  owner_microservice: string;
  catalog_version: number | null;
  parameters: ParameterCapability[];
  rejected?: ParameterRejection[];
}

/** Whether an organization can pair with this capability (the Backoffice defaults to `ORGANIZATION`). */
export function allowsOrganizationScope(capability: Pick<ParameterCapability, 'scope'>): boolean {
  return capability.scope !== 'PLATFORM';
}
