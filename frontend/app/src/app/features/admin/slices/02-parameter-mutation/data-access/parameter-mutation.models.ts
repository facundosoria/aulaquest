/**
 * Current state of a global parameter, as returned by
 * `GET /api/backoffice/parameters` (backend: ParameterResponseDto).
 * It never carries who modified it nor its history (RF-CFG-05).
 */
export interface ParameterToEdit {
  /** Parameter identifier in the registry, e.g. "PAR-01". */
  key: string;
  /** Current value. Free JSON (number, text, array or object); its shape depends on each parameter. */
  value: unknown;
  /** Current version number, incremented on every change. */
  version: number;
  /** Parameter name if known. */
  name?: string;
  /** Parameter description if known. */
  description?: string;
  /** Microservices that consume this parameter. */
  consumers?: string[];
  /** Owning microservice code. */
  ownerMicroservice?: string;
  /** True for dynamic parameters created from capabilities or free catalog. */
  isDynamic?: boolean;
  /** Expected value type (INTEGER, DECIMAL, BOOLEAN, STRING, ARRAY, OBJECT). */
  valueType?: string;
  /** Wire value type alias. */
  value_type?: string;
  /** Validation rules or constraints. */
  constraints?: Record<string, unknown> | null;
}

/**
 * Body sent to `PUT /api/backoffice/parameters/{key}` (backend: UpdateParameterRequestDto).
 */
export interface UpdateParameterPayload {
  /** New value. Free JSON; it cannot be null. */
  value: unknown;
  /** Reason for the change. Optional; empty string if omitted. */
  reason: string;
  /** Optional updated human-readable name of the parameter. */
  name?: string;
  /** Optional updated description of what the parameter controls. */
  description?: string;
}
