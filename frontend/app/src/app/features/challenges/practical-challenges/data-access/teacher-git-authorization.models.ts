/**
 * A command published by the server for one platform.
 *
 * It is `null` when the deployment does not offer that platform, and `undefined`
 * when the payload predates the field (legacy six-field contract), so consumers
 * must narrow it instead of assuming text.
 */
export type TeacherGitCommand = string | null;

/** Maximum length the backend accepts for the device label of an authorization. */
export const TEACHER_GIT_DEVICE_LABEL_MAX_LENGTH = 255;

/**
 * Contract returned when a teacher requests a one-use local Git bootstrap.
 *
 * The wire payload is snake_case (`bootstrap_code`, `clone_url`, `expires_at`,
 * `short_command`, ...). `caseConverterInterceptor` converts it to the camelCase
 * shape this code uses. The server answers with the full eight-field contract:
 * the four metadata fields plus `command`/`bashCommand` (full scripts) and
 * `shortCommand`/`shortBashCommand` (one-line equivalents). Deployments that
 * predate the short scripts answer with the legacy six-field contract, where the
 * short fields are simply absent; any command may also arrive as `null` for a
 * platform it does not support. Resolve them with `commandForPlatform` instead
 * of reading the fields directly.
 */
export interface TeacherGitAuthorization {
  readonly bootstrapCode: string;
  readonly cloneUrl: string;
  readonly exchangeUrl: string;
  /** Bootstrap expiry: always required and finite, never a credential `null`. */
  readonly expiresAt: string;
  readonly command: TeacherGitCommand;
  readonly bashCommand: TeacherGitCommand;
  readonly shortCommand?: TeacherGitCommand;
  readonly shortBashCommand?: TeacherGitCommand;
  /** Folder the server says the repository is cloned into; never derived from `cloneUrl`. */
  readonly folderSlug?: TeacherGitCommand;
  /** Display name of that folder, when the server publishes one. */
  readonly folderName?: TeacherGitCommand;
}

/** Metadata returned by the authorization listing endpoint (snake_case on the wire). */
export interface TeacherGitAuthorizationSummary {
  readonly authorizationId: string;
  readonly deviceLabel: string;
  readonly createdAt: string;
  readonly lastUsedAt: string | null;
  /** Null means the credential never expires; it is not an expired or unknown date. */
  readonly expiresAt: string | null;
  readonly revokedAt: string | null;
}

/** Access a newly issued credential grants. Read access includes the teacher-private tests. */
export type TeacherGitAccessMode = 'READ_ONLY' | 'READ_WRITE';

/**
 * Expiration chosen once at issuance, a strict union (contract v1).
 *
 * `DAYS` is an elapsed duration from the successful exchange. `DATE` is a
 * date-only local calendar date, usable through the end of that day in
 * `timeZone`; it must never be built with `new Date('YYYY-MM-DD')`. `NEVER`
 * carries no sibling fields and yields a null credential `expiresAt`.
 */
export type TeacherGitExpirationSelection =
  | { readonly mode: 'DAYS'; readonly days: 7 | 15 | 30 | 90 | 180 }
  | { readonly mode: 'DATE'; readonly expiresOn: string; readonly timeZone: string }
  | { readonly mode: 'NEVER' };

/**
 * Request body of a new authorization; the interceptor writes snake_case on the wire.
 *
 * The additive fields are optional for compatibility: omitted `groupId` means
 * ungrouped, omitted `accessMode` means READ_WRITE and omitted `expiration`
 * retains the configured server default. The drawer always sends its visible
 * selection (DAYS 180 by default). Nothing here may carry a free-text group name.
 */
export interface TeacherGitAuthorizationRequest {
  readonly deviceLabel: string;
  readonly groupId?: string | null;
  readonly accessMode?: TeacherGitAccessMode;
  readonly expiration?: TeacherGitExpirationSelection;
}

export type TeacherGitCommandPlatform = 'windows' | 'bash';

const isRawRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Reads the first key the payload actually carries, so an explicit `null` is not skipped. */
const rawField = (raw: Record<string, unknown>, keys: readonly string[]): unknown => {
  for (const key of keys) {
    if (Object.prototype.hasOwnProperty.call(raw, key)) {
      return raw[key];
    }
  }
  return undefined;
};

const stringField = (raw: Record<string, unknown>, keys: readonly string[]): string => {
  for (const key of keys) {
    const value = raw[key];
    if (typeof value === 'string') {
      return value;
    }
  }
  return '';
};

const commandField = (
  raw: Record<string, unknown>,
  keys: readonly string[],
): TeacherGitCommand | undefined => {
  const value = rawField(raw, keys);
  if (value === null) {
    return null;
  }
  return typeof value === 'string' ? value : undefined;
};

/**
 * Normalizes the authorization payload whichever key style reaches this layer.
 *
 * The wire contract is snake_case (`short_command`, `short_bash_command`, `folder_slug`,
 * `folder_name`), but a proxy, a mock or the case-converter interceptor itself can also hand the
 * camelCase shape to the service. Reading both spellings keeps the drawer stable in all of them,
 * and the folder data is only ever the server's: nothing is derived from `cloneUrl`.
 *
 * @param payload raw response body, snake_case, camelCase or mixed
 * @returns the typed authorization with camelCase keys
 */
export const normalizeTeacherGitAuthorization = (payload: unknown): TeacherGitAuthorization => {
  const raw = isRawRecord(payload) ? payload : {};
  return {
    bootstrapCode: stringField(raw, ['bootstrapCode', 'bootstrap_code']),
    cloneUrl: stringField(raw, ['cloneUrl', 'clone_url']),
    exchangeUrl: stringField(raw, ['exchangeUrl', 'exchange_url']),
    expiresAt: stringField(raw, ['expiresAt', 'expires_at']),
    command: commandField(raw, ['command']) ?? null,
    bashCommand: commandField(raw, ['bashCommand', 'bash_command']) ?? null,
    shortCommand: commandField(raw, ['shortCommand', 'short_command']),
    shortBashCommand: commandField(raw, ['shortBashCommand', 'short_bash_command']),
    folderSlug: commandField(raw, ['folderSlug', 'folder_slug']),
    folderName: commandField(raw, ['folderName', 'folder_name']),
  };
};

/** True only for a server-provided command that carries text (`null`, `undefined` and blanks do not). */
const hasText = (command: TeacherGitCommand | undefined): command is string =>
  typeof command === 'string' && command.trim().length > 0;

const platformCommand = (
  authorization: TeacherGitAuthorization,
  platform: TeacherGitCommandPlatform,
  short: boolean,
): TeacherGitCommand | undefined =>
  platform === 'windows'
    ? short
      ? authorization.shortCommand
      : authorization.command
    : short
      ? authorization.shortBashCommand
      : authorization.bashCommand;

/**
 * Whether the server published the short command for a platform. When it did not
 * (legacy six-field payload or a `null`/blank short field), the UI shows the full
 * command and a localized note explaining the fallback.
 */
export const hasShortCommandForPlatform = (
  authorization: TeacherGitAuthorization,
  platform: TeacherGitCommandPlatform,
): boolean => hasText(platformCommand(authorization, platform, true));

/**
 * Chooses a server-provided command for a platform. It never derives a URL or a script.
 *
 * The eight-field contract is preferred (short command first, full script as fallback)
 * and the six-field contract still works: a missing, `null` or blank short command falls
 * back to the full script, and when only the short command carries text it is used even
 * with `preferShort` disabled. Both candidates are platform-specific, so a Windows command
 * is never returned for `bash` or the other way around. Returns `null` when the server
 * published no usable command for the platform, so callers must handle the empty case
 * instead of rendering an empty command.
 */
export const commandForPlatform = (
  authorization: TeacherGitAuthorization,
  platform: TeacherGitCommandPlatform,
  preferShort = true,
): string | null => {
  const shortCommand = platformCommand(authorization, platform, true);
  const fullCommand = platformCommand(authorization, platform, false);

  const candidates = preferShort ? [shortCommand, fullCommand] : [fullCommand, shortCommand];

  for (const candidate of candidates) {
    if (hasText(candidate)) {
      return candidate;
    }
  }
  return null;
};
