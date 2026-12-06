import { z } from 'zod';
import { err, ok, type Result } from './result';

/**
 * Wire shapes of pairing, consent and token renewal (CON-200, CON-201, CON-205).
 *
 * The de facto contract is the backend implementation of PR #77 (`docs/app_doc/assessment-session.md`
 * and `assessment-pairing.md`), which refines `shared-contracts`. Where the two differ, this file
 * follows the implementation and `mock-server/README.md` lists the divergences.
 */

/**
 * Contract version sent in `X-Assessment-Contract` on every public route (CON-200). 1.1 adds the
 * four-value `ai_policy` and `attempt_mode` (levelled AI assistance); the backend keeps accepting
 * every 1.x, so the bump is safe to ship before the backend is upgraded.
 */
export const ASSESSMENT_CONTRACT_VERSION = '1.1';
export const ASSESSMENT_CONTRACT_HEADER = 'X-Assessment-Contract';
/** Session credentials are standard Bearer credentials for protected routes. */
export const AUTHORIZATION_HEADER = 'Authorization';
export const REQUEST_ID_HEADER = 'X-Request-Id';

/** Base path of every route (CON-200). */
export const API_BASE_PATH = '/api/practical-challenge';

export const exchangePath = (): string => `${API_BASE_PATH}/public/assessment/sessions`;
export const refreshPath = (sessionId: string): string =>
  `${API_BASE_PATH}/public/assessment/sessions/${encodeURIComponent(sessionId)}/token/refresh`;
/** The backend implements it: `204 No Content` revokes the session (SES-010). */
export const logoutPath = (sessionId: string): string =>
  `${API_BASE_PATH}/public/assessment/sessions/${encodeURIComponent(sessionId)}/logout`;
/** The web side issues codes (private route, person identity headers). */
export const pairingCodesPath = (attemptId: string): string =>
  `${API_BASE_PATH}/assessment/attempts/${encodeURIComponent(attemptId)}/pairing-codes`;

/**
 * Session lifecycle routes (revision 1): authenticated with the assessment session token, not a
 * person session. The heartbeat keeps an app-first session connected while the repository is being
 * prepared; the status read is observational and stays readable after a technical abort or close.
 */
export const sessionHeartbeatPath = (sessionId: string): string =>
  `${API_BASE_PATH}/assessment/sessions/${encodeURIComponent(sessionId)}/heartbeat`;
export const sessionLifecycleStatusPath = (sessionId: string): string =>
  `${API_BASE_PATH}/assessment/sessions/${encodeURIComponent(sessionId)}/status`;
/**
 * The app says it finished preparing (images and workspace) and is ready to clone. Same
 * authentication as the heartbeat; `204 No Content`, idempotent (the server keeps the first moment).
 * With the readiness signal required, the backend only lets the attempt activate after it.
 */
export const sessionReadyPath = (sessionId: string): string =>
  `${API_BASE_PATH}/assessment/sessions/${encodeURIComponent(sessionId)}/ready`;

/** Session/connection state as the lifecycle status reports it. */
export const sessionStateSchema = z.enum(['ACTIVE', 'ENDED', 'REVOKED', 'EXPIRED']);
export const sessionConnectionSchema = z.enum(['ONLINE', 'OFFLINE']);
export const lifecycleWorkspaceStatusSchema = z.enum(['PROVISIONING', 'READY', 'FAILED']);
export const activationStateSchema = z.enum(['PENDING', 'ACTIVE', 'ABORTED', 'NOT_REQUIRED']);
export const cleanupStateSchema = z.enum(['NOT_REQUIRED', 'PENDING', 'CONFIRMED', 'PRESERVED']);

/**
 * A confirmed submission carried by the lifecycle status (`submission`, additive). It uses the wire
 * names and types of the submit answer (CON-208): `mode`, `submitted_sha` when the freeze has one,
 * `frozen_at`, and the hand-over status. It is present only once the server persisted a freeze, so a
 * receipt is terminal by construction: the call-specific `already_frozen` and `late` members of that
 * answer are not receipt facts and a reader must not require them. Absent while the server is still
 * waiting for the delivery, and absent on a server that does not know the member.
 */
export const sessionSubmissionSchema = z.object({
  /** `MANUAL` or `AUTO_DEADLINE`, as in the submit answer; a free string of the contract. */
  mode: z.string().min(1),
  submittedSha: z.string().min(1).optional(),
  frozenAt: z.iso.datetime().optional(),
  dispatchStatus: z.string().min(1).optional(),
});
export type SessionSubmission = z.output<typeof sessionSubmissionSchema>;

/**
 * What the desktop may read about its own session (revision 1). Additive members are optional so a
 * deployment that does not know one yet is not read as connected/active: the desktop must treat a
 * missing capability or activation state as unknown, never as true.
 */
export const sessionLifecycleStatusSchema = z.object({
  sessionId: z.guid(),
  attemptId: z.string().min(1),
  sessionState: sessionStateSchema,
  connection: sessionConnectionSchema.nullable().optional(),
  lastSignalAt: z.iso.datetime().nullable().optional(),
  heartbeatIntervalSec: z.number().int().positive().optional(),
  tokenExpiresAt: z.iso.datetime().nullable().optional(),
  workspaceStatus: lifecycleWorkspaceStatusSchema,
  workspaceReadyAt: z.iso.datetime().nullable().optional(),
  activationSupported: z.boolean().optional(),
  activationRequired: z.boolean().optional(),
  activationState: activationStateSchema.nullable().optional(),
  activatedAt: z.iso.datetime().nullable().optional(),
  activationDeadline: z.iso.datetime().nullable().optional(),
  deadline: z.iso.datetime().nullable().optional(),
  preparationDeadlineAt: z.iso.datetime().nullable().optional(),
  technicalDeadlineAt: z.iso.datetime().nullable().optional(),
  absoluteDeadlineAt: z.iso.datetime().nullable().optional(),
  technicalAbortedAt: z.iso.datetime().nullable().optional(),
  technicalAbortReason: z.string().min(1).max(100).nullable().optional(),
  cleanupState: cleanupStateSchema.nullable().optional(),
  cleanupReason: z.string().min(1).max(100).nullable().optional(),
  closedAt: z.iso.datetime().nullable().optional(),
  closeReason: z.string().min(1).max(100).nullable().optional(),
  acceptingPendingActivityUntil: z.iso.datetime().nullable().optional(),
  /**
   * The attempt stays open past its deadline for a late delivery (MARK_LATE): once the time is up the
   * countdown says "late delivery" instead of "time over". Absent on a server that does not know it.
   */
  acceptsLateDelivery: z.boolean().optional(),
  /**
   * Additive `deadline_upload_until`: the end of the window in which the app may claim and deliver
   * ONE sealed commit after the cutoff. Present only for an activated, paired, opted-in Git practice
   * attempt with an explicit `SUBMIT` and a real academic deadline; null or absent means there is no
   * such window, never that it is open. It never extends editing, tutoring or ordinary Git writes.
   */
  deadlineUploadUntil: z.iso.datetime().nullable().optional(),
  /** The confirmed freeze the server already persisted, or absent while it is still waiting. */
  submission: sessionSubmissionSchema.optional(),
});
export type SessionLifecycleStatus = z.output<typeof sessionLifecycleStatusSchema>;

// ---------------------------------------------------------------------------------------------
// Pairing code and launch link
// ---------------------------------------------------------------------------------------------

/** Unambiguous alphabet of a pairing code: no `0`, `1`, `I`, `O` (PR #77 `PairingCodeFormat`). */
export const PAIRING_CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

const CODE_GROUP = `[${PAIRING_CODE_ALPHABET}]{4}`;
/** Canonical, displayed form of a pairing code: `XXXX-XXXX`. */
export const PAIRING_CODE_PATTERN = new RegExp(`^${CODE_GROUP}-${CODE_GROUP}$`);

export const pairingCodeSchema = z.string().regex(PAIRING_CODE_PATTERN, 'invalid pairing code');

export const LAUNCH_SCHEME = 'tpi-assessment';
/**
 * Scheme of the microVM app. It is its own scheme so a machine with both the container app and the
 * microVM app installed sends each link to the right one: the OS lets only one app own a scheme.
 */
export const VM_LAUNCH_SCHEME = 'tpi-assessment-vm';
export const LAUNCH_HOST = 'pair';

/** The link scheme the app of an execution runtime registers with the OS. */
export function launchSchemeFor(runtime: 'docker' | 'vm'): string {
  return runtime === 'vm' ? VM_LAUNCH_SCHEME : LAUNCH_SCHEME;
}

/** Longest typed code the normalizer looks at: 8 symbols with generous room for spaces. */
const MAX_TYPED_CODE_LENGTH = 32;

/**
 * Normalizes a pairing code the student typed: spaces and dashes are ignored and letters are
 * upper-cased, so `7kq2 m9xp` and `7KQ2M9XP` both become `7KQ2-M9XP`. Anything that is not exactly
 * 8 symbols of the code alphabet is refused (`undefined`): the result always matches
 * `PAIRING_CODE_PATTERN`, so it can only ever become a `pair` link.
 */
export function normalizePairingCode(input: string): string | undefined {
  if (input.length > MAX_TYPED_CODE_LENGTH) {
    return undefined;
  }
  const compact = input.replace(/[\s-]/g, '').toUpperCase();
  if (compact.length !== 8) {
    return undefined;
  }
  const code = `${compact.slice(0, 4)}-${compact.slice(4)}`;
  return PAIRING_CODE_PATTERN.test(code) ? code : undefined;
}

/** `launchUri = tpi-assessment://pair?code=<code>` (CON-205); the microVM app uses its own scheme. */
export function buildLaunchUri(code: string, scheme: string = LAUNCH_SCHEME): string {
  return `${scheme}://${LAUNCH_HOST}?code=${code}`;
}

export type LaunchUriRejection = 'too-long' | 'not-a-pairing-link';

export interface LaunchUriError {
  readonly reason: LaunchUriRejection;
}

/** Longest string the parser looks at: scheme + host + query + a code is about 40 characters. */
const MAX_LAUNCH_URI_LENGTH = 64;
/**
 * Strict by construction: one regular expression, anchored, with no URL parser involved. Only the
 * scheme and host are case-insensitive (browsers and the OS may change their case). A single
 * optional `/` after the host is tolerated because some Windows shells append it. Any other path,
 * extra or repeated parameter, fragment, credential, port, whitespace or control character fails.
 */
const LAUNCH_URI_PATTERN = new RegExp(
  `^(?:${LAUNCH_SCHEME}|${VM_LAUNCH_SCHEME})://${LAUNCH_HOST}/?\\?code=(${CODE_GROUP}-${CODE_GROUP})$`,
  'i',
);

/**
 * Parses a `tpi-assessment://pair?code=XXXX-XXXX` (or `tpi-assessment-vm://`) link received from the OS. The only thing the app
 * extracts is the code; nothing in the link is ever opened, executed or navigated to. The error
 * never echoes the input.
 */
export function parseLaunchUri(input: string): Result<{ readonly code: string }, LaunchUriError> {
  if (input.length > MAX_LAUNCH_URI_LENGTH) {
    return err({ reason: 'too-long' });
  }
  const match = LAUNCH_URI_PATTERN.exec(input);
  const code = match?.[1];
  // The `i` flag applies to the code too, so the code is re-checked against the strict pattern.
  if (code === undefined || !PAIRING_CODE_PATTERN.test(code)) {
    return err({ reason: 'not-a-pairing-link' });
  }
  return ok({ code });
}

/** Response of the code request route issued to the web side (CON-205). */
export const pairingCodeResponseSchema = z.object({
  code: pairingCodeSchema,
  expiresAt: z.iso.datetime(),
  launchUri: z.string(),
});
export type PairingCodeResponse = z.output<typeof pairingCodeResponseSchema>;

// ---------------------------------------------------------------------------------------------
// AI policy and attempt mode (contract 3.5)
// ---------------------------------------------------------------------------------------------

/** The effective AI policy of an attempt, ordered from the most to the least restrictive. */
export const AI_POLICIES = ['NONE', 'SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'] as const;
export type AiPolicy = (typeof AI_POLICIES)[number];

/**
 * Reads an `ai_policy` value off the wire. Fails closed: anything that is not exactly one of the
 * four known values (unknown, empty, wrong case, not a string) is `NONE`.
 */
export function parseAiPolicy(value: unknown): AiPolicy {
  return AI_POLICIES.find((policy) => policy === value) ?? 'NONE';
}

/** Position of a policy in the order `NONE < SOCRATIC_TUTOR < ASSISTED < AGENT`. */
export function aiPolicyRank(value: unknown): number {
  return AI_POLICIES.indexOf(parseAiPolicy(value));
}

/**
 * Whether an attempt is practice or an evaluation (contract 3.5). These are the INTERNAL values: on the
 * wire `attempt_mode` is `PRACTICE` or `ASSESSMENT`; `EVALUATION` never travels, it is only how the
 * Desktop represents `ASSESSMENT` (and any other non-practice value) after `parseAttemptMode`.
 */
export const ATTEMPT_MODES = ['PRACTICE', 'EVALUATION'] as const;
export type AttemptMode = (typeof ATTEMPT_MODES)[number];

/**
 * Absent `attempt_mode` is read as `PRACTICE` (back-compat, contract 3.5). Only `PRACTICE` is practice:
 * any other value, the wire `ASSESSMENT` and `EXAM` included, is the internal `EVALUATION`. It fails closed, so an attempt
 * never shows as practice because its mode name is new or misspelled.
 */
export function parseAttemptMode(value: unknown): AttemptMode {
  if (value === undefined || value === null) return 'PRACTICE';
  return value === 'PRACTICE' ? 'PRACTICE' : 'EVALUATION';
}

// ---------------------------------------------------------------------------------------------
// Consent and exchange
// ---------------------------------------------------------------------------------------------

/** Lowercase hex SHA-256. */
export const sha256HexSchema = z.string().regex(/^[0-9a-f]{64}$/, 'expected lowercase hex SHA-256');

export const consentSchema = z.object({
  /** Version of the consent text the student saw. */
  version: z.string().min(1).max(100),
  /** Moment the student accepted it. */
  acceptedAt: z.iso.datetime(),
  /** SHA-256 of the exact bytes of the text shown. */
  textHash: sha256HexSchema,
});
export type Consent = z.output<typeof consentSchema>;

/**
 * The turn budget of an attempt (`ai_budget`): the turns used and the teacher's turn limit (`null` means
 * unlimited), plus the steps used as a plain metric (steps have no limit). The same shape travels in the pairing answer and, as
 * `X-AI-Budget-*` headers, on every assistant step.
 */
export const aiBudgetSchema = z.object({
  turnsUsed: z.number().int().nonnegative(),
  turnsMax: z.number().int().positive().nullable(),
  stepsUsed: z.number().int().nonnegative(),
});
export type AiBudget = z.infer<typeof aiBudgetSchema>;

/**
 * Ed25519 public key as X.509 SubjectPublicKeyInfo DER (RFC 8410), standard padded base64:
 * 44 bytes -> 60 characters, exactly one `=`. This is the contract form of CON-205/CON-202.
 */
export const devicePublicKeySchema = z
  .string()
  .regex(/^MCowBQYDK2VwAyEA[A-Za-z0-9+/]{43}=$/, 'expected canonical Ed25519 SPKI-DER in base64');

export const exchangeRequestSchema = z.object({
  code: pairingCodeSchema,
  devicePublicKey: devicePublicKeySchema,
  installId: z.uuid(),
  consent: consentSchema,
  appVersion: z.string().min(1).max(100),
  os: z.string().min(1).max(100),
  /**
   * Additive client capability `supports_deadline_upload`: the runtime can save, lock and seal the
   * workspace at the academic cutoff, so the server may advertise a deadline-upload window for an
   * eligible attempt. Absent means "do not advertise", never "true by default": not every runtime
   * meets the save/lock contract, so only a runtime that does opts in explicitly.
   */
  supportsDeadlineUpload: z.boolean().optional(),
});
export type ExchangeRequest = z.output<typeof exchangeRequestSchema>;

export const limitsSchema = z.object({
  maxBatchBytes: z.number().int().positive(),
  maxEventsPerBatch: z.number().int().positive(),
  maxPayloadBytes: z.number().int().positive(),
  flushGraceSec: z.number().int().nonnegative(),
});
export type Limits = z.output<typeof limitsSchema>;

export const exchangeResponseSchema = z
  .object({
    sessionId: z.guid(),
    sessionToken: z.string().min(1),
    expiresAt: z.iso.datetime(),
    /** Server-issued identifier of the registered device key (lowercase hex SHA-256 of its raw bytes). */
    keyId: sha256HexSchema,
    heartbeatIntervalSec: z.number().int().positive(),
    repo: z.object({
      url: z.string().min(1),
      branch: z.string().min(1),
      /**
       * Verified author identity the app may write into the workspace Git config.
       * Optional: an absent or partial pair must never fail preparation, and the desktop never
       * recomputes the email.
       */
      authorLogin: z.string().min(1).max(100).optional(),
      authorEmail: z.string().min(1).max(254).optional(),
    }),
    /**
     * Delivered unchanged (CON-401). It is NOT validated here: the environment preparation unit
     * validates it with `parseStack` where it is used, so a stack problem never blocks pairing.
     */
    stack: z.record(z.string(), z.unknown()),
    /**
     * The same `stack` exactly as it came over the wire: snake_case, unknown keys kept, absent keys
     * absent. `stack` above is the lossy camelCase model (`stackFromWire`), so it cannot be the input
     * of `stackHash`, which is the SHA-256 of the RFC 8785 canonical JSON of the delivered object
     * ([CON-101], [CON-002]; DSK-016, DSK-019). Never validated here either.
     */
    stackWire: z.record(z.string(), z.unknown()),
    /**
     * The attempt the session belongs to (additive `attempt_id` of CON-205, design D8). Optional
     * because a backend that does not deploy it yet omits it: the workspace then falls back to a
     * session-keyed identity (DSK-017). Present but invalid is a validation error.
     */
    attemptId: z.string().min(1).max(100).optional(),
    /**
     * The deadline of the ATTEMPT (additive `attempt_deadline` of CON-205), an ISO-8601 instant.
     * It is NOT the token expiry (`expiresAt`): the token can expire sooner and is renewed, the
     * attempt deadline is the end of the work. Optional for the same reason as `attemptId`.
     */
    attemptDeadline: z.iso.datetime().nullable().optional(),
    /**
     * Async activation snapshot (revision 1). Optional so an older backend or a session stored by an
     * older build stays valid; the desktop never coerces a missing field to false or to "required".
     * `attempt_deadline` is null while activation is PENDING: the academic timer does not exist yet.
     */
    activationSupported: z.boolean().optional(),
    activationRequired: z.boolean().optional(),
    activationState: z.enum(['PENDING', 'ACTIVE', 'NOT_REQUIRED']).optional(),
    activatedAt: z.iso.datetime().nullable().optional(),
    /**
     * One of {@link AI_POLICIES}. Kept as a string on purpose: an unknown value must not fail the
     * pairing, it is read as `NONE` where it is used (`parseAiPolicy`).
     */
    aiPolicy: z.string().min(1),
    /** Wire value of `attempt_mode` (additive, contract 3.5): `PRACTICE` or `ASSESSMENT`; absent means practice. Read it with `parseAttemptMode`, which maps `ASSESSMENT` to the internal `EVALUATION`. */
    attemptMode: z.string().min(1).optional(),
    /**
     * `assistant_requires_student_key`: the course asks the student to use a key of their own for the
     * assistant. Optional: an older backend omits it, and it is then not shown as required.
     */
    assistantRequiresStudentKey: z.boolean().optional(),
    /**
     * `ai_budget`: what the attempt has used of the teacher's turn budget (additive,
     * optional). Absent when the attempt has no budget or the backend does not send it. A malformed
     * value is dropped instead of failing the pairing: the budget only informs, the server enforces it.
     */
    aiBudget: aiBudgetSchema.optional().catch(undefined),
    limits: limitsSchema,
    /**
     * How the app opens the attempt (`exercise_kind`). Absent means a workspace attempt (the consumer reads it so), which is what
     * an older backend delivers. A value this app does not know is a validation error: a session of a
     * kind it cannot open must fail closed, never be read as a workspace.
     */
    exerciseKind: z.enum(['WORKSPACE', 'SQL']).optional(),
    /**
     * `ide_tutorial`: true only for the IDE tutorial challenge, whose IDE starts in the guided wizard
     * mode; absent means a normal attempt. A malformed value is dropped (no tutorial) instead of failing
     * the pairing: it only decides whether the guided tour is offered.
     */
    ideTutorial: z.boolean().optional().catch(undefined),
    /** Repository path of the SQL answer (`answer_path`): present exactly when the kind is `SQL`. */
    answerPath: z
      .string()
      .min(1)
      .max(120)
      .regex(
        /^(?!.*(?:^|\/)\.{1,2}(?:\/|$))[A-Za-z0-9][A-Za-z0-9._/-]*\.sql$/,
        'invalid answer path',
      )
      .optional(),
  })
  .superRefine((value, context) => {
    if (value.exerciseKind === 'SQL' && value.answerPath === undefined) {
      context.addIssue({
        code: 'custom',
        path: ['answerPath'],
        message: 'answer_path is required for SQL',
      });
    }
    if (value.exerciseKind !== 'SQL' && value.answerPath !== undefined) {
      context.addIssue({
        code: 'custom',
        path: ['answerPath'],
        message: 'answer_path is only for SQL',
      });
    }
  });
export type ExchangeResponse = z.output<typeof exchangeResponseSchema>;

/**
 * Author identity the provisioner writes into the workspace Git config. It is applied only when
 * the complete, valid pair is present: a partial or malformed pair is treated as absent, never
 * guessed, and never blocks preparation (the student can change their Git config anyway).
 */
export interface AuthorIdentity {
  readonly login: string;
  readonly email: string;
}

/** GitHub login: 1-39 characters, alphanumeric or a single interior hyphen. */
const AUTHOR_LOGIN_PATTERN = /^[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?$/;
/** Pragmatic email shape; the backend decides the email, this only rejects control characters. */
const AUTHOR_EMAIL_PATTERN = /^[^\s<>@]+@[^\s<>@]+\.[^\s<>@]+$/;

/**
 * Returns the identity to apply, or `undefined` when the pair is absent, partial or malformed.
 * No fallback is invented: absence leaves the workspace default and is reported as a warning.
 */
export function authorIdentityOf(repo: {
  readonly authorLogin?: string | undefined;
  readonly authorEmail?: string | undefined;
}): AuthorIdentity | undefined {
  const login = repo.authorLogin?.trim();
  const email = repo.authorEmail?.trim();
  if (login === undefined || email === undefined || login === '' || email === '') {
    return undefined;
  }
  if (!AUTHOR_LOGIN_PATTERN.test(login) || !AUTHOR_EMAIL_PATTERN.test(email)) {
    return undefined;
  }
  return { login, email };
}

// ---------------------------------------------------------------------------------------------
// Token renewal
// ---------------------------------------------------------------------------------------------

/** Ed25519 signature, standard base64: 86 characters plus `==`. */
export const signatureSchema = z
  .string()
  .regex(/^[A-Za-z0-9+/]{86}==$/, 'expected a 64 byte signature in base64');

export const refreshRequestSchema = z.object({
  /** ISO-8601 instant, signed exactly as sent. */
  signedAt: z.iso.datetime(),
  signature: signatureSchema,
});
export type RefreshRequest = z.output<typeof refreshRequestSchema>;

export const refreshResponseSchema = z.object({
  sessionToken: z.string().min(1),
  expiresAt: z.iso.datetime(),
});
export type RefreshResponse = z.output<typeof refreshResponseSchema>;

/** First line of what the app signs, so a renewal signature is good for nothing else. */
export const REFRESH_SIGNED_PREFIX = 'tpi-assessment-refresh\n';

/**
 * The exact UTF-8 text signed with the device key to renew a token:
 * `"tpi-assessment-refresh\n" + sessionId + "\n" + signedAt`, with `signedAt` exactly as sent.
 */
export function refreshSigningText(sessionId: string, signedAt: string): string {
  return `${REFRESH_SIGNED_PREFIX}${sessionId}\n${signedAt}`;
}

export const LOGOUT_SIGNED_PREFIX = 'tpi-assessment-logout\n';
export function logoutSigningText(sessionId: string, signedAt: string): string {
  return `${LOGOUT_SIGNED_PREFIX}${sessionId}\n${signedAt}`;
}
