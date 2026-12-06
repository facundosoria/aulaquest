/**
 * Wire contract v1 of the personal Git credentials, in the camelCase shape the
 * `caseConverterInterceptor` produces. The wire is snake_case; query parameter
 * names are written explicitly by the service because the interceptor only
 * converts bodies and responses.
 */

/** Access a credential grants. Read access includes the teacher-private tests. */
export type GitCredentialAccessMode = 'READ_ONLY' | 'READ_WRITE';

/** Status precedence: revoked first, then expired, then active. Null `expiresAt` never expires. */
export type GitCredentialStatus = 'ACTIVE' | 'EXPIRED' | 'REVOKED';

/** Sort values accepted by the credential list (contract literals, not keys). */
export type GitCredentialSort =
  | 'created_at_desc'
  | 'created_at_asc'
  | 'last_used_at_desc'
  | 'expires_at_asc'
  | 'device_label_asc';

/** Group snapshot attached to a credential; `deleted` keeps the historical name. */
export interface GitCredentialGroupReference {
  readonly groupId: string;
  readonly name: string;
  readonly deleted: boolean;
}

/** One issued credential. Never carries a bearer, bootstrap, repository URL or command. */
export interface GitCredential {
  readonly authorizationId: string;
  readonly deviceLabel: string;
  /** First six characters of the minted secret; null for legacy rows. */
  readonly tokenPrefix: string | null;
  readonly challengeId: string;
  readonly challengeTitle: string | null;
  readonly challengeAccessible: boolean;
  readonly group: GitCredentialGroupReference | null;
  readonly accessMode: GitCredentialAccessMode;
  readonly status: GitCredentialStatus;
  readonly createdAt: string;
  readonly lastUsedAt: string | null;
  /** Null means "no expiration", never an expired or unknown credential. */
  readonly expiresAt: string | null;
  readonly revokedAt: string | null;
  /** False for legacy rows: their history cannot be reconstructed. */
  readonly historyComplete: boolean;
}

/** Own same-organization credential group, with counts across every page. */
export interface GitCredentialGroup {
  readonly groupId: string;
  readonly name: string;
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly credentialCount: number;
  readonly activeCount: number;
  readonly expiredCount: number;
  readonly revokedCount: number;
  readonly pendingBootstrapCount: number;
}

export type GitCredentialActivityAction =
  | 'CREATED'
  | 'RENAMED'
  | 'GROUP_CHANGED'
  | 'ACCESS_REDUCED'
  | 'REVOKED'
  | 'GROUP_CREATED'
  | 'GROUP_RENAMED'
  | 'GROUP_DELETED'
  | 'GIT_DISCOVERY'
  | 'GIT_READ'
  | 'GIT_WRITE'
  | 'GIT_AUTHENTICATION';

/** `FAILED` is an infrastructure/unverified result, never a teacher choice. */
export type GitCredentialActivityOutcome = 'SUCCEEDED' | 'REJECTED' | 'FAILED';

export type GitCredentialReasonCode =
  | 'READ_ONLY'
  | 'EXPIRED'
  | 'REVOKED'
  | 'CHALLENGE_ACCESS_DENIED'
  | 'REPOSITORY_MISMATCH'
  | 'WRONG_CHALLENGE'
  | 'REF_POLICY'
  | 'PRE_RECEIVE'
  | 'CAS_CONFLICT'
  | 'INVALID_PROTOCOL'
  | 'UPSTREAM'
  | 'INTERRUPTED'
  | 'UNVERIFIED_RESULT';

export type GitCredentialChangeField = 'device_label' | 'group' | 'access_mode' | 'name';

/** Display-name snapshots of one changed field; never a raw secret. */
export interface GitCredentialChange {
  readonly field: GitCredentialChangeField;
  readonly oldValue: string | null;
  readonly newValue: string | null;
}

/** One audit event. Group-level events carry null credential fields. */
export interface GitCredentialActivity {
  readonly eventId: string;
  readonly occurredAt: string;
  readonly authorizationId: string | null;
  readonly deviceLabel: string | null;
  readonly challengeId: string | null;
  readonly groupId: string | null;
  readonly groupName: string | null;
  readonly action: GitCredentialActivityAction;
  readonly outcome: GitCredentialActivityOutcome;
  readonly reasonCode: GitCredentialReasonCode | null;
  readonly changes: readonly GitCredentialChange[];
}

/** Unfiltered own same-organization totals. */
export interface GitCredentialSummary {
  readonly totalCount: number;
  readonly activeCount: number;
  readonly expiredCount: number;
  readonly revokedCount: number;
  readonly groupCount: number;
  readonly pendingBootstrapCount: number;
}

/** Filters of the credential list; every one is ANDed with the others. */
export interface GitCredentialFilters {
  readonly q?: string;
  readonly status?: GitCredentialStatus;
  readonly accessMode?: GitCredentialAccessMode;
  readonly challengeId?: string;
  readonly groupId?: string;
  readonly ungrouped?: boolean;
  readonly sort?: GitCredentialSort;
  readonly page: number;
  readonly pageSize: number;
}

/** Filters of the credential group list. */
export interface GitCredentialGroupFilters {
  readonly q?: string;
  readonly page: number;
  readonly pageSize: number;
}

/** Filters of the audit history; `from` is inclusive and `to` exclusive. */
export interface GitCredentialActivityFilters {
  readonly authorizationId?: string;
  readonly groupId?: string;
  readonly action?: GitCredentialActivityAction;
  readonly outcome?: GitCredentialActivityOutcome;
  readonly from?: string;
  readonly to?: string;
  readonly page: number;
  readonly pageSize: number;
}

/** Bulk target: explicit IDs, one live group, or every own key of the current organization. */
export type GitCredentialRevocationSelector =
  | { readonly scope: 'SELECTED'; readonly authorizationIds: readonly string[] }
  | { readonly scope: 'GROUP'; readonly groupId: string }
  | { readonly scope: 'ALL' };

/** Actual counts returned by a revocation or group deletion. */
export interface GitCredentialRevocationResult {
  readonly revokedCount: number;
  readonly cancelledBootstrapCount: number;
}

/**
 * Metadata editable after issuance. Expiration is deliberately absent: it is
 * chosen once at creation and rejected if sent here.
 */
export interface GitCredentialMetadataPatch {
  readonly deviceLabel?: string;
  readonly groupId?: string | null;
}

const ACTIVITY_ACTIONS: Readonly<Record<string, string>> = {
  CREATED: 'created',
  RENAMED: 'renamed',
  GROUP_CHANGED: 'groupChanged',
  ACCESS_REDUCED: 'accessReduced',
  REVOKED: 'revoked',
  GROUP_CREATED: 'groupCreated',
  GROUP_RENAMED: 'groupRenamed',
  GROUP_DELETED: 'groupDeleted',
  GIT_DISCOVERY: 'gitDiscovery',
  GIT_READ: 'gitRead',
  GIT_WRITE: 'gitWrite',
  GIT_AUTHENTICATION: 'gitAuthentication',
};

const ACTIVITY_OUTCOMES: Readonly<Record<string, string>> = {
  SUCCEEDED: 'succeeded',
  REJECTED: 'rejected',
  FAILED: 'failed',
};

const ACTIVITY_REASONS: Readonly<Record<string, string>> = {
  READ_ONLY: 'readOnly',
  EXPIRED: 'expired',
  REVOKED: 'revoked',
  CHALLENGE_ACCESS_DENIED: 'challengeAccessDenied',
  REPOSITORY_MISMATCH: 'repositoryMismatch',
  WRONG_CHALLENGE: 'wrongChallenge',
  REF_POLICY: 'refPolicy',
  PRE_RECEIVE: 'preReceive',
  CAS_CONFLICT: 'casConflict',
  INVALID_PROTOCOL: 'invalidProtocol',
  UPSTREAM: 'upstream',
  INTERRUPTED: 'interrupted',
  UNVERIFIED_RESULT: 'unverifiedResult',
};

const labelKey = (group: string, labels: Readonly<Record<string, string>>, value: string): string =>
  `profile.gitCredentials.activity.${group}.${labels[value] ?? 'unknown'}`;

/** Translation key of an action; an unknown value falls back to a localized label. */
export const gitCredentialActivityActionKey = (action: string): string =>
  labelKey('actions', ACTIVITY_ACTIONS, action);

/** Translation key of an outcome; an unknown value falls back to a localized label. */
export const gitCredentialActivityOutcomeKey = (outcome: string): string =>
  labelKey('outcomes', ACTIVITY_OUTCOMES, outcome);

/** Translation key of a reason code; null/unknown falls back to a localized label. */
export const gitCredentialActivityReasonKey = (reason: string | null): string =>
  labelKey('reasons', ACTIVITY_REASONS, reason ?? '');
