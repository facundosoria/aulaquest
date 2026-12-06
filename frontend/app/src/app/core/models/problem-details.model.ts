import { HttpErrorResponse } from '@angular/common/http';

import type { I18nParams } from '../i18n/i18n.models';
import type { I18nPort } from '../i18n/i18n.port';

/** One invalid field of a validation error (`errors[]` of the common error contract). */
export interface ProblemFieldError {
  field: string;
  /** Stable code, e.g. `VALIDATION_REQUIRED` or a prefixed business rule. */
  code: string;
  params: Record<string, unknown>;
  /** Some services keep their human text next to the code while the front migrates. */
  message?: string;
}

/** application/problem+json shape returned by the API Gateway for every error. */
export interface ProblemDetails {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance: string;
  requestId: string;
  retryAfterSeconds?: number;
  /** Role the account already has. Present on `already-registered-other-role`. */
  currentRole?: string;
  /**
   * Stable `SCREAMING_SNAKE_CASE` identifier of the common error contract (for example
   * `MARKET_OFFER_OUT_OF_STOCK` or `PRACTICAL_STUDENT_GIT_NOT_CONFIGURED`). Absent while a service
   * has not migrated yet.
   */
  code?: string;
  /** Named values for the message (`needed`, `max`, `dependency`...); e.g. `allowedDomains` on `email-not-whitelisted`. */
  params?: Record<string, unknown>;
  /** One entry per invalid field. Empty outside validation errors. */
  errors?: ProblemFieldError[];
  /** ISO-8601 instant, in UTC. */
  timestamp?: string;
  /** Roadmap gate reason the Motor forwards on `student-not-eligible` (e.g. `no_lives`). */
  reason?: string;
}

/** The stable discriminator suffix of `type` (after the last `/`). */
export type ErrorTypeSlug =
  | 'unsupported-language'
  | 'workspace-not-configured'
  | 'validation'
  | 'duplicate-roster-entry'
  | 'whitelist-request-expired'
  | 'invalid-code'
  | 'invalid-link'
  | 'not-authenticated'
  | 'invalid-credentials'
  | 'session-closed'
  | 'session-superseded'
  | 'pending-account'
  | 'account-suspended'
  | 'password-change-required'
  | 'onboarding-pending'
  | 'terms-pending'
  | 'email-not-whitelisted'
  | 'access-denied'
  | 'invalid-audience'
  | 'route-not-found'
  | 'duplicate-email'
  | 'already-registered'
  | 'already-registered-other-role'
  | 'last-admin'
  | 'last-org-admin'
  | 'permission-conflict'
  | 'permission-escalation'
  | 'permission-pack-name-taken'
  | 'permission-wrong-scope'
  | 'unknown-permission'
  | 'invalid-transition'
  | 'too-many-attempts'
  | 'duplicate-legajo'
  | 'invalid-invitation'
  | 'invitation-locked'
  | 'course-unavailable'
  | 'service-unavailable'
  | 'validation-failed'
  | 'edit-conflict'
  | 'conflict'
  | 'invalid-state-transition'
  | 'incomplete-challenge'
  | 'challenge-not-found'
  | 'challenge-unavailable'
  | 'challenge-version-unavailable'
  | 'course-not-assigned'
  | 'student-not-eligible'
  | 'practical-content-not-ready'
  | 'theoretical-content-not-ready'
  | 'refactoring-baseline-not-ready'
  | 'refactoring-metrics-unavailable'
  | 'bug-fix-baseline-not-ready'
  | 'resource-not-found'
  | 'attempt-not-found'
  | 'attempt-already-closed'
  | 'attempt-result-conflict'
  | 'attempt-ownership-forbidden'
  | 'attempts-exhausted'
  | 'attempt-cooldown-active'
  | 'accounting-reservation-rejected'
  | 'attempt-type-not-allowed'
  | 'active-attempt-exists'
  | 'provider-not-supported'
  | 'invalid-link-state'
  | 'link-user-mismatch'
  | 'github-email-mismatch'
  | 'provider-already-linked'
  | 'provider-account-taken'
  | 'provider-not-linked'
  | 'provider-unavailable'
  | 'secondary-email-taken'
  | 'institutional-email'
  | 'same-as-main-email'
  | 'secondary-already-verified'
  | 'secondary-not-found'
  | 'pending-mismatch'
  | 'secondary-not-verified'
  | 'replacement-required'
  | 'google-unlink-required'
  | 'google-already-linked'
  | 'google-subject-taken'
  | 'invalid-google-credential'
  | 'google-not-linked'
  | 'google-email-unusable'
  | 'google-unavailable'
  | 'provider-invalid-identity'
  | 'invalid-avatar'
  | 'avatar-not-uploaded'
  | 'storage-unavailable'
  | 'invalid-password'
  | 'totp-already-active'
  | 'totp-not-active'
  | 'totp-setup-required'
  | 'totp-setup-conflict'
  | 'trusted-device-not-found'
  | 'community-read-only'
  | 'not-found'
  | 'bad-request';

export function problemTypeSlug(problem: ProblemDetails | null | undefined): ErrorTypeSlug | null {
  if (!problem?.type) return null;
  const slug = problem.type.split('/').pop();
  return (slug as ErrorTypeSlug) ?? null;
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/**
 * Turns an error body into `ProblemDetails`, or `null` when it is not a problem body.
 *
 * Two shapes are recognised:
 * - the legacy one: a string `type` and a numeric `status`;
 * - the common error contract: a numeric `status`, a string `code` and an object `params`.
 *   `type` may be missing or `about:blank` there, so the missing fields are filled in.
 *
 * A body that only has `status` and `code` (no `params`) is NOT recognised: some services still
 * send `{ status, code: 'CONFLICT', message }`, and their screens read that raw body.
 */
export function toProblemDetails(value: unknown): ProblemDetails | null {
  if (!isRecord(value) || typeof value['status'] !== 'number') return null;
  const hasType = typeof value['type'] === 'string';
  const followsContract = typeof value['code'] === 'string' && isRecord(value['params']);
  if (!hasType && !followsContract) return null;
  if (hasType && !followsContract) return value as unknown as ProblemDetails;
  return {
    ...(value as unknown as ProblemDetails),
    type: hasType ? (value['type'] as string) : 'about:blank',
    title: typeof value['title'] === 'string' ? value['title'] : '',
    detail: typeof value['detail'] === 'string' ? value['detail'] : '',
    instance: typeof value['instance'] === 'string' ? value['instance'] : '',
    requestId: typeof value['requestId'] === 'string' ? value['requestId'] : '',
    errors: Array.isArray(value['errors']) ? (value['errors'] as ProblemFieldError[]) : [],
  };
}

/** Codes of the common contract that map one-to-one to a legacy slug the screens already know. */
const GENERIC_CODE_TO_SLUG: Readonly<Record<string, ErrorTypeSlug>> = {
  VALIDATION_ERROR: 'validation',
  UNAUTHENTICATED: 'not-authenticated',
  FORBIDDEN: 'access-denied',
  NOT_FOUND: 'resource-not-found',
  ROUTE_NOT_FOUND: 'route-not-found',
  RATE_LIMITED: 'too-many-attempts',
  SERVICE_UNAVAILABLE: 'service-unavailable',
};

/** Users codes keep the legacy slug as their kebab-case name: `USERS_SESSION_CLOSED` is `session-closed`. */
const USERS_PREFIX = 'USERS_';

/** The legacy slug a `code` stands for, or `null` when the code has no legacy equivalent. */
export function codeToSlug(code: string | null | undefined): ErrorTypeSlug | null {
  if (!code) return null;
  const generic = GENERIC_CODE_TO_SLUG[code];
  if (generic) return generic;
  if (code.startsWith(USERS_PREFIX)) {
    return code.slice(USERS_PREFIX.length).toLowerCase().replaceAll('_', '-') as ErrorTypeSlug;
  }
  return null;
}

/**
 * The slug a screen or the interceptor branches on.
 *
 * Services that still send a real `type` URI keep winning, so nothing changes for them. A body
 * without a usable `type` (missing, empty or `about:blank`, as the common contract allows) is
 * resolved from its `code`. This makes `type` optional without touching any screen that compares
 * `ApiError.slug`.
 */
export function problemSlug(problem: ProblemDetails | null | undefined): ErrorTypeSlug | null {
  const typeSlug = problemTypeSlug(problem);
  if (typeSlug && problem?.type !== 'about:blank') return typeSlug;
  return codeToSlug(problem?.code);
}

/** i18n key holding the agreed user-facing message for `slug`. */
export function errorMessageKey(slug: ErrorTypeSlug): string {
  return `errors.byType.${slug}`;
}

/**
 * Agreed user-facing message per error type (T-4223). Replaces the backend's
 * technical title/detail. Every slug but `validation` has one, so a new slug without a text does
 * not compile. `validation` is left out on purpose: its text is built from the codes of `errors[]`
 * (see `fieldValidationMessage`), and screens with a better text of their own keep using it.
 * The dictionaries translate each one under `errors.byType.<slug>`; this Spanish copy is
 * only the fallback for an `ApiError` built without the i18n layer.
 */
export const ERROR_MESSAGES: Partial<Record<ErrorTypeSlug, string>> = {
  'unsupported-language':
    'El lenguaje de este desafío no está habilitado. Consultá al equipo docente para continuar.',
  'workspace-not-configured':
    'El espacio de trabajo Git todavía no está configurado para tu organización o para este lenguaje. Consultá con la administración del curso antes de volver a intentar.',
  'invalid-code': 'El código es incorrecto o venció.',
  'invalid-link': 'El enlace no es válido o ya venció.',
  'not-authenticated': 'Tu sesión expiró. Iniciá sesión de nuevo.',
  'invalid-credentials': 'Email o contraseña incorrectos.',
  'session-closed': 'Tu sesión se cerró. Iniciá sesión de nuevo.',
  'session-superseded': 'Iniciaste sesión en otro dispositivo, así que cerramos esta sesión.',
  'pending-account': 'Tu cuenta todavía está pendiente de aprobación.',
  'account-suspended':
    'Tu cuenta está suspendida. Contactá a la administración de la plataforma para reactivarla.',
  'password-change-required': 'Tenés que cambiar tu contraseña antes de continuar.',
  'onboarding-pending': 'Completá tu perfil antes de continuar.',
  'terms-pending': 'Tenés que aceptar los términos y condiciones vigentes antes de continuar.',
  'email-not-whitelisted': 'Tu email no está habilitado. Contactá a un administrador.',
  'access-denied': 'No tenés permisos para realizar esta acción.',
  'invalid-audience': 'No tenés acceso a esta sección.',
  'route-not-found': 'No encontramos lo que buscabas.',
  'duplicate-email': 'Ya existe una cuenta con ese email.',
  'already-registered': 'Ese correo ya está registrado.',
  'already-registered-other-role':
    'Ese correo ya está registrado con otro rol. Si querés que tenga otro rol, podés manejarlo desde el panel de administración de usuarios.',
  'last-admin': 'Tiene que quedar al menos un administrador.',
  'last-org-admin': 'Tiene que quedar al menos un administrador de la organización.',
  'permission-conflict': 'No se puede eliminar este pack mientras tenga cuentas asignadas.',
  'permission-escalation': 'No podés otorgar permisos que no tenés habilitados.',
  'permission-pack-name-taken': 'Ya existe un pack con ese nombre.',
  'permission-wrong-scope': 'El permiso no corresponde a este tipo de cuenta.',
  'unknown-permission':
    'Ese permiso ya no está disponible. Actualizá la pantalla e intentá de nuevo.',
  'invalid-transition': 'Ese cambio no está permitido en el estado actual.',
  'too-many-attempts': 'Demasiados intentos. Esperá un momento y probá de nuevo.',
  'duplicate-roster-entry': 'Ese mail ya está en el padrón del curso.',
  'duplicate-legajo': 'Ya existe una cuenta con ese legajo. Revisá el número ingresado.',
  'invalid-invitation': 'La invitación no es válida o ya venció. Pedí un enlace nuevo.',
  'invitation-locked':
    'Se agotaron los intentos. Pedí una invitación nueva para volver a intentar.',
  'course-unavailable':
    'El servicio de cursos no está disponible. Esperá un momento y volvé a intentar: no se consume ningún intento.',
  'edit-conflict': 'Otro cambio modificó el desafío. Recargá la página y volvé a intentar.',
  conflict: 'Otra persona cambió esto al mismo tiempo. Recargá y volvé a intentar.',
  'validation-failed': 'Revisá los datos ingresados.',
  'invalid-state-transition': 'Ese cambio de estado no está permitido.',
  'incomplete-challenge': 'El desafío todavía no tiene el contenido confirmado.',
  'challenge-not-found': 'No encontramos el desafío.',
  'challenge-unavailable': 'El desafío no está disponible para rendir.',
  'challenge-version-unavailable': 'El desafío no tiene una versión disponible.',
  'course-not-assigned': 'El desafío no está asignado a este curso.',
  'student-not-eligible': 'Todavía no cumplís los requisitos para rendir este desafío.',
  'practical-content-not-ready': 'El contenido del desafío todavía no está confirmado.',
  'theoretical-content-not-ready': 'El contenido del desafío todavía no está confirmado.',
  'refactoring-baseline-not-ready':
    'El docente todavía no terminó de validar este desafío. Volvé a intentarlo más tarde.',
  'refactoring-metrics-unavailable':
    'La solución no se pudo analizar, así que no se calificó como cero. Avisá al docente para que revise la entrega.',
  'bug-fix-baseline-not-ready':
    'El docente todavía no terminó de validar este desafío. Volvé a intentarlo más tarde.',
  'resource-not-found': 'No encontramos lo que buscabas.',
  'attempt-not-found': 'No encontramos el intento.',
  'attempt-already-closed': 'El intento ya está cerrado.',
  'attempt-result-conflict': 'El intento ya tiene un resultado registrado.',
  'attempt-ownership-forbidden': 'Ese intento no te pertenece.',
  'attempts-exhausted': 'No te quedan intentos disponibles para este desafío.',
  'attempt-cooldown-active': 'Todavía no podés abrir otro intento. Esperá unos minutos.',
  'accounting-reservation-rejected':
    'No pudimos reservar lo que necesita este intento. Revisá tus vidas e ítems e intentá de nuevo.',
  'attempt-type-not-allowed': 'Este desafío no admite ese tipo de intento.',
  'active-attempt-exists': 'Ya tenés un intento pendiente de corrección en este desafío.',
  'service-unavailable':
    'El servicio no está disponible en este momento. Probá de nuevo en unos minutos.',
  'provider-not-supported': 'Ese proveedor no está soportado.',
  'invalid-link-state': 'La vinculación expiró. Empezá de nuevo.',
  'link-user-mismatch': 'La cuenta vinculada no coincide con tu usuario.',
  'github-email-mismatch':
    'El mail de tu GitHub no coincide con el de tu cuenta. Cambiá tu mail de GitHub y reintentá.',
  'provider-already-linked': 'Ya tenés una cuenta de ese proveedor vinculada a esta cuenta.',
  'provider-account-taken': 'Ese proveedor ya está usado por otra cuenta.',
  'provider-not-linked': 'No tenés una cuenta vinculada con ese proveedor.',
  'provider-unavailable': 'El proveedor no responde. Probá de nuevo más tarde.',
  'whitelist-request-expired':
    'Esta solicitud venció antes de resolverse, así que ya no se puede procesar. Si todavía hace falta, hay que crear una nueva.',
  'secondary-email-taken': 'Ese email de respaldo ya pertenece a otra cuenta. Usá otro.',
  'institutional-email':
    'El email de respaldo tiene que ser personal, no institucional. Ingresá otro.',
  'same-as-main-email':
    'El email de respaldo tiene que ser distinto de tu email principal. Ingresá otro.',
  'secondary-already-verified':
    'Ese email de respaldo ya está verificado, no hace falta repetirlo.',
  'secondary-not-found': 'Tu cuenta no tiene un email de respaldo. Agregá uno desde tu perfil.',
  'pending-mismatch':
    'Ese no es el email al que enviamos el código. Ingresá el mismo que usaste al pedirlo.',
  'secondary-not-verified':
    'Tu email de respaldo todavía no está verificado. Verificalo con el código que te enviamos.',
  'replacement-required':
    'Ya tenés un email de respaldo. Confirmá que querés reemplazarlo y volvé a guardar.',
  'google-unlink-required':
    'Guardar este email desvincula tu cuenta de Google. Aceptá el aviso y volvé a guardar para continuar.',
  'google-already-linked':
    'Tu cuenta ya tiene Google vinculado. Desvinculalo antes de vincular otra cuenta.',
  'google-subject-taken':
    'Esa cuenta de Google ya está vinculada a otro usuario. Usá otra cuenta de Google.',
  'invalid-google-credential':
    'No pudimos validar tu cuenta de Google. Volvé a intentarlo; si se repite, recargá la página.',
  'google-not-linked':
    'Esa cuenta de Google no está vinculada a ninguna cuenta. Iniciá sesión con tu email y vinculala desde tu perfil.',
  'google-email-unusable':
    'El email que informa Google no se puede usar acá. Usá otra cuenta de Google o ingresá con tu email.',
  'google-unavailable':
    'El ingreso con Google no está disponible en este momento. Ingresá con tu email y contraseña.',
  'provider-invalid-identity':
    'El proveedor devolvió datos que no pudimos usar. Probá de nuevo en unos minutos.',
  'invalid-avatar':
    'No pudimos usar esa foto. Elegí una imagen en un formato admitido y de menor tamaño.',
  'avatar-not-uploaded': 'La foto no llegó a subirse. Volvé a elegirla y probá de nuevo.',
  'storage-unavailable':
    'El almacenamiento de archivos no está disponible en este momento. Probá de nuevo en unos minutos.',
  'invalid-password': 'La contraseña no es correcta. Revisala y volvé a intentar.',
  'totp-already-active':
    'La app autenticadora ya está activa en tu cuenta. Desactivala antes de configurar otra.',
  'totp-not-active':
    'La app autenticadora no está activa en tu cuenta, así que no hay nada que cambiar. Actualizá la página.',
  'totp-setup-required':
    'Primero tenés que empezar la configuración de la app autenticadora. Volvé a iniciar el proceso.',
  'totp-setup-conflict':
    'Se hizo otro cambio en tu app autenticadora al mismo tiempo. Actualizá la página y volvé a intentar.',
  'trusted-device-not-found':
    'Ese dispositivo ya no está en tu lista de confianza. Actualizá la página para ver la lista al día.',
  'community-read-only': 'Esta comunidad está archivada y se encuentra en modo solo lectura.',
  'not-found': 'No encontramos lo que buscabas.',
  'bad-request': 'No pudimos procesar la solicitud. Revisá los datos e intentá de nuevo.',
} satisfies Record<Exclude<ErrorTypeSlug, 'validation'>, string>;

/** Whether an error type has an agreed message, and so a translation under `errors.byType`. */
export function hasAgreedMessage(slug: ErrorTypeSlug | null): slug is ErrorTypeSlug {
  return slug !== null && slug in ERROR_MESSAGES;
}

/**
 * Agreed message of an error type in the language the user picked, or `undefined` when the
 * type has none or the dictionary is not loaded yet (then `ApiError` falls back to Spanish).
 */
export function translatedAgreedMessage(
  i18n: I18nPort | null,
  slug: ErrorTypeSlug | null,
): string | undefined {
  if (!i18n || !hasAgreedMessage(slug)) return undefined;
  const key = errorMessageKey(slug);
  return i18n.has(key) ? i18n.t(key) : undefined;
}

/** i18n key holding the user-facing text of a contract `code`. */
export function errorCodeMessageKey(code: string): string {
  return `errors.byCode.${code}`;
}

/** i18n key holding the text for an HTTP status that has no text of its own (`5xx` for 500+). */
export function errorStatusMessageKey(status: number): string {
  return `errors.byStatus.${status >= 500 ? '5xx' : status}`;
}

/** Keeps the `params` of the contract that a translation can interpolate (strings and numbers). */
function interpolableParams(params: ProblemDetails['params']): I18nParams {
  const result: I18nParams = {};
  for (const [name, value] of Object.entries(params ?? {})) {
    if (typeof value === 'string' || typeof value === 'number') result[name] = value;
  }
  return result;
}

/** Whether an error is a field validation failure, whose `errors[]` say what is wrong. */
function isFieldValidation(problem: ProblemDetails, slug: ErrorTypeSlug | null): boolean {
  return slug === 'validation' || (problem.code?.startsWith('VALIDATION_') ?? false);
}

/** i18n key holding the text of a field code of `errors[]` (`VALIDATION_REQUIRED`...). */
export function fieldErrorMessageKey(code: string): string {
  return `errors.validation.byCode.${code}`;
}

/**
 * Text of a field validation failure built from the codes of its `errors[]`, never from the
 * server `detail`: that one names DTO fields in English (`email: must be a well-formed email
 * address`). Each distinct code gives one sentence, and the text ends saying what to do. Field
 * names are left out: the form marks its own fields from `ApiError.errors`.
 * Returns `undefined` when no code of the error has a text (then the text of the status is used).
 */
function fieldValidationMessage(
  i18n: I18nPort,
  errors: readonly ProblemFieldError[] | undefined,
): string | undefined {
  const sentences = new Set<string>();
  for (const { code } of errors ?? []) {
    const key = fieldErrorMessageKey(code);
    if (code && i18n.has(key)) sentences.add(i18n.t(key));
  }
  if (sentences.size === 0 || !i18n.has('errors.validation.retry')) return undefined;
  return [...sentences, i18n.t('errors.validation.retry')].join(' ');
}

/**
 * The user-facing text of an error, in the language the user picked, without ever showing the
 * backend's own `detail` (it is not translated and may name internals). Order:
 * 1. `errors.byCode.<code>` — one entry per code, interpolating the contract `params`;
 * 2. field validation only: `errors.validation.byCode.<code>` of each item of `errors[]`;
 * 3. `errors.byType.<slug>` — the agreed text of a legacy type;
 * 4. `errors.byStatus.<status>` — a text for the HTTP status;
 * 5. `errors.unexpected`.
 *
 * A body without `code` (a service that has not migrated) and without an agreed type gets the
 * same text by status: its `detail` is just as untranslated and may name internals.
 *
 * Returns `undefined` when the i18n layer is missing or loading — `ApiError` then decides the text.
 */
export function resolveErrorMessage(
  i18n: I18nPort | null,
  problem: ProblemDetails,
  slug: ErrorTypeSlug | null,
): string | undefined {
  if (!i18n) return undefined;
  const code = problem.code ?? null;
  if (code) {
    const key = errorCodeMessageKey(code);
    if (i18n.has(key)) return i18n.t(key, interpolableParams(problem.params));
  }
  if (isFieldValidation(problem, slug)) {
    const fields = fieldValidationMessage(i18n, problem.errors);
    if (fields) return fields;
  }
  const agreed = translatedAgreedMessage(i18n, slug);
  if (agreed) return agreed;
  // Dictionary still loading: keep the previous behaviour rather than showing a raw key.
  if (!i18n.has('errors.unexpected')) return undefined;
  const statusKey = errorStatusMessageKey(problem.status);
  return i18n.has(statusKey) ? i18n.t(statusKey) : i18n.t('errors.unexpected');
}

/**
 * Used when nothing can tell the person more and no dictionary is loaded yet: the backend text is
 * never shown, with or without a `code`. It mirrors `errors.unexpected` of `es.json`, like
 * `ERROR_MESSAGES` mirrors `errors.byType`; the spec keeps both equal.
 */
export const GENERIC_ERROR_MESSAGE =
  'Ocurrió un error inesperado. Volvé a intentarlo en unos segundos.';

/**
 * Whether the message stands in for a backend text that was left out: an error with neither a
 * `code` nor an agreed type gets the text of its status. Screens with a better text use theirs.
 */
function hidesServerDetail(problem: ProblemDetails, slug: ErrorTypeSlug | null): boolean {
  return !problem.code && !hasAgreedMessage(slug);
}

/** Error thrown/propagated by the auth interceptor, wrapping the parsed ProblemDetails. */
export class ApiError extends Error {
  /** The contract `code`, or `null` while the service has not migrated. Use it to pick texts. */
  public readonly code: string | null;
  public readonly params: Readonly<Record<string, unknown>>;
  public readonly errors: readonly ProblemFieldError[];
  /** True when `message` stands in for a backend text that was left out: callers may use their own. */
  public readonly hidesServerDetail: boolean;

  /**
   * `message`: the text already translated (see `resolveErrorMessage`). When left out, the
   * agreed Spanish one of the type, or `GENERIC_ERROR_MESSAGE`: never the backend `detail` or
   * `title`, which are untranslated and may name fields, routes or internals.
   */
  constructor(
    public readonly problem: ProblemDetails,
    public readonly slug: ErrorTypeSlug | null,
    message?: string,
  ) {
    super(message ?? (slug ? ERROR_MESSAGES[slug] : undefined) ?? GENERIC_ERROR_MESSAGE);
    this.hidesServerDetail = hidesServerDetail(problem, slug);
    this.code = problem.code ?? null;
    this.params = problem.params ?? {};
    this.errors = problem.errors ?? [];
  }
}
/** HTTP status behind a failed request, unwrapping ApiError, HttpErrorResponse and resource causes. */
export function httpStatusOf(error: unknown): number | null {
  if (error instanceof ApiError) return error.problem.status;
  if (error instanceof HttpErrorResponse) return error.status;
  const cause = (error as { cause?: unknown } | null | undefined)?.cause;
  if (cause && cause !== error) return httpStatusOf(cause);
  return null;
}
