import { z } from 'zod';
import { err, ok, type Result } from './result';
import { API_BASE_PATH, LAUNCH_SCHEME, PAIRING_CODE_PATTERN, type LaunchUriError } from './pairing';
import { parseStack, type Stack } from './stack';
import { stackFromWire } from './wire';

/**
 * Reviewer mode (first end-to-end slice): a professor opens `tpi-assessment://review?code=XXXX-XXXX`
 * and the app exchanges the code for a read-only package of ONE submitted attempt, runs its
 * composition locally and opens its preview. It is not a student session: no token of a student, no
 * submit, no tutor, no telemetry (see `docs/review-mode.md`).
 *
 * The wire shapes below are the review contract as the backend serves it (snake_case, like the
 * pairing exchange of CON-205). Everything the desktop exposes to its renderer is built from the
 * model returned by `parseReviewExchange`, which never carries the review token.
 */

// ---------------------------------------------------------------------------------------------
// Launch link
// ---------------------------------------------------------------------------------------------

/** Host of the reviewer link. The student's link keeps `pair`; the author's keeps `author`. */
export const REVIEW_LAUNCH_HOST = 'review';

/** `tpi-assessment://review?code=XXXX-XXXX`, same scheme and code shape as the pairing link. */
export const buildReviewLaunchUri = (code: string, ticket?: string): string =>
  `${LAUNCH_SCHEME}://${REVIEW_LAUNCH_HOST}?code=${code}${ticket === undefined ? '' : `&ticket=${ticket}`}`;

const REVIEW_PREFIX = `${LAUNCH_SCHEME}://${REVIEW_LAUNCH_HOST}`.toLowerCase();

/** Whether the link points at the reviewer host. Only classifies: the parser decides validity. */
export const isReviewLaunchUri = (input: string): boolean => {
  const lower = input.toLowerCase();
  return (
    lower.startsWith(REVIEW_PREFIX) &&
    (lower.length === REVIEW_PREFIX.length || '/?'.includes(lower.charAt(REVIEW_PREFIX.length)))
  );
};

/**
 * Longest string the parser looks at. The link carries the code and, since the backend signs the
 * exchange, the ticket: scheme, host and code take about 40 characters, and the ticket (attempt,
 * teacher, code hash and expiry, then its HMAC) takes a bit over 200. The bound stays well above a
 * real ticket so a long one is parsed, and far below any unbounded input.
 */
const MAX_REVIEW_URI_LENGTH = 512;
/**
 * Strict by construction, exactly like the pairing parser: one anchored expression, no URL parser,
 * only scheme and host case-insensitive, a single optional `/` after the host, and nothing else in
 * the link. A token never travels in the URL: the code is the only thing it carries.
 */
const REVIEW_URI_PATTERN = new RegExp(
  `^${LAUNCH_SCHEME}://${REVIEW_LAUNCH_HOST}/?\\?code=([^&#\\s]+)(?:&ticket=([^&#\\s]+))?$`,
  'i',
);

/** Parses `tpi-assessment://review?code=XXXX-XXXX`. The error never echoes the input. */
export function parseReviewLaunchUri(
  input: string,
): Result<{ readonly code: string; readonly ticket?: string }, LaunchUriError> {
  if (input.length > MAX_REVIEW_URI_LENGTH) {
    return err({ reason: 'too-long' });
  }
  const match = REVIEW_URI_PATTERN.exec(input);
  const code = match?.[1];
  if (code === undefined || !PAIRING_CODE_PATTERN.test(code)) {
    return err({ reason: 'not-a-pairing-link' });
  }
  const ticket = match?.[2];
  return ok(ticket === undefined ? { code } : { code, ticket });
}

// ---------------------------------------------------------------------------------------------
// Limits
// ---------------------------------------------------------------------------------------------

/**
 * Bounds of a review package. The desktop refuses (never truncates) what does not fit, before it
 * creates anything: a submission is bounded, so a hostile or broken package cannot exhaust the
 * machine that reviews it.
 */
export const REVIEW_LIMITS = {
  /** The review itself: four hours from the exchange, the absolute cap the server allows. */
  ttlMs: 4 * 60 * 60 * 1000,
  /** The archive itself (`.zip`) as downloaded. */
  maxArchiveBytes: 64 * 1024 * 1024,
  /** Everything it expands to, summed from the central directory before extracting. */
  maxUncompressedBytes: 128 * 1024 * 1024,
  /** One entry of the archive. */
  maxFileBytes: 32 * 1024 * 1024,
  maxFiles: 20_000,
  /** Relative path inside the workspace, in characters. */
  maxPathLength: 512,
} as const;

// ---------------------------------------------------------------------------------------------
// Exchange
// ---------------------------------------------------------------------------------------------

/**
 * `POST {base}/public/review/sessions/{id}/exchange`, where `{id}` is the code of the review link:
 * a review session is public and the code is its only handle. The exchange consumes the code
 * (one-time) and answers the package of the attempt under review.
 */
export const reviewExchangePath = (code: string, basePath: string = API_BASE_PATH): string =>
  `${basePath}/public/review/sessions/${encodeURIComponent(code)}/exchange`;

/** Lowercase hex SHA-256 of the archive bytes, as the backend computed them. */
const submittedShaSchema = z.string().regex(/^[0-9a-f]{7,64}$/, 'expected a git commit sha');

/**
 * The archive URL: `http(s)` only, no credentials, no fragment and no whitespace. A loopback `http`
 * URL is how a development backend serves it (the pairing repo URL has the same exception). Parsed
 * with one anchored expression: `@tpi/contracts` runs where the URL class is not guaranteed.
 */
const ARCHIVE_URL_PATTERN =
  /^(https?):\/\/([a-z0-9.-]+|\[[0-9a-f:]+\])(?::(\d{1,5}))?(\/[^\s"'<>\\#]*)?$/i;

function checkArchiveUrl(raw: string, ctx: z.RefinementCtx): void {
  const match = ARCHIVE_URL_PATTERN.exec(raw);
  if (match === null) {
    ctx.addIssue({ code: 'custom', message: 'invalid archive url' });
    return;
  }
  const [, scheme, host = '', port, rest = ''] = match;
  const portNumber = port === undefined ? undefined : Number(port);
  if (portNumber !== undefined && (portNumber < 1 || portNumber > 65_535)) {
    ctx.addIssue({ code: 'custom', message: 'invalid archive url port' });
  }
  // A query may be a signed URL; a fragment never travels in a request and a stray `@` in the
  // authority would be userinfo, so both are refused.
  if (rest.includes('@') || raw.includes('#')) {
    ctx.addIssue({ code: 'custom', message: 'the archive url must not carry credentials' });
  }
  if (scheme?.toLowerCase() === 'http' && !isLoopbackHost(host)) {
    ctx.addIssue({ code: 'custom', message: 'plain http is loopback only' });
  }
}

function isLoopbackHost(hostname: string): boolean {
  return hostname === 'localhost' || hostname === '127.0.0.1' || hostname === '[::1]';
}

export const reviewArchiveSchema = z
  .object({
    url: z.string().min(1).max(2048).superRefine(checkArchiveUrl),
    sha256: z.string().regex(/^[0-9a-f]{64}$/, 'expected lowercase hex SHA-256'),
    bytes: z.number().int().positive(),
  })
  .strict();
export type ReviewArchiveWire = z.output<typeof reviewArchiveSchema>;

export const reviewExchangeResponseSchema = z
  .object({
    review_token: z.string().min(1).max(4096),
    expires_at: z.iso.datetime(),
    review_package: z
      .object({
        attempt_id: z.string().trim().min(1).max(100),
        submitted_sha: submittedShaSchema,
        /**
         * The stack of the reviewed attempt, exactly as the pairing exchange delivers it (the same
         * lossy model the session uses). Validated by `parseStack`, never trusted as-is.
         */
        stack: z.record(z.string(), z.unknown()),
        archive: reviewArchiveSchema,
      })
      .strict(),
  })
  .strict();
export type ReviewExchangeResponse = z.output<typeof reviewExchangeResponseSchema>;

/** The package of the attempt under review, as the desktop uses it. */
export interface ReviewPackage {
  readonly attemptId: string;
  readonly submittedSha: string;
  readonly stack: Stack;
  readonly archive: {
    readonly url: string;
    readonly sha256: string;
    readonly bytes: number;
  };
  /** Verified image of a component of the stack, used for the one-shot extraction of the workspace. */
  readonly extractionImage: string;
}

/**
 * What the exchange hands the main process. The token is in memory only: it never reaches a view,
 * an IPC payload, a log or a container.
 */
export interface ReviewExchange {
  readonly token: string;
  readonly expiresAt: string;
  readonly reviewPackage: ReviewPackage;
}

export type ReviewExchangeError =
  /** The body is not the review contract (never echo it: it may carry a token). */
  | { readonly reason: 'invalid-response' }
  /** The stack of the package cannot run on this desktop. */
  | { readonly reason: 'unsupported-stack'; readonly message: string };

/**
 * Validates the exchange answer and resolves the stack. A package whose stack cannot run is a
 * `unsupported-stack`, never a package that starts half a composition.
 */
export function parseReviewExchange(input: unknown): Result<ReviewExchange, ReviewExchangeError> {
  const parsed = reviewExchangeResponseSchema.safeParse(input);
  if (!parsed.success) {
    return err({ reason: 'invalid-response' });
  }
  const wire = parsed.data;
  const stack = parseStack(stackFromWire(wire.review_package.stack));
  if (!stack.ok) {
    const first = stack.error.issues[0];
    return err({
      reason: 'unsupported-stack',
      message:
        first === undefined
          ? 'The stack of this package is not valid.'
          : `The stack of this package is not valid (${first.path === '' ? 'stack' : first.path}): ${first.message}`,
    });
  }
  const first = stack.value.toolchains[0];
  if (first === undefined) {
    return err({ reason: 'unsupported-stack', message: 'The package stack has no component.' });
  }
  return ok({
    token: wire.review_token,
    expiresAt: wire.expires_at,
    reviewPackage: {
      attemptId: wire.review_package.attempt_id,
      submittedSha: wire.review_package.submitted_sha,
      stack: stack.value,
      archive: {
        url: wire.review_package.archive.url,
        sha256: wire.review_package.archive.sha256,
        bytes: wire.review_package.archive.bytes,
      },
      extractionImage: first.image,
    },
  });
}

/** Short form of the reviewed commit, for the screen (`abc1234`). */
export const shortCommitSha = (sha: string): string => sha.slice(0, 7);
