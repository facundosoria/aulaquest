import { err, ok, type Result } from '@tpi/contracts';

/**
 * Exact Git Smart HTTP Operations allowlisted by the platform and microVM channel.
 * Only these 4 operations are permitted; all other operations, extra routes, and
 * commands are strictly rejected.
 */
export const ALLOWED_GIT_OPERATIONS = [
  'info/refs?service=git-upload-pack',
  'info/refs?service=git-receive-pack',
  'git-upload-pack',
  'git-receive-pack',
] as const;

export type AllowedGitOperation = (typeof ALLOWED_GIT_OPERATIONS)[number];

export const GIT_OPERATION_METHODS: Readonly<Record<AllowedGitOperation, 'GET' | 'POST'>> = {
  'info/refs?service=git-upload-pack': 'GET',
  'info/refs?service=git-receive-pack': 'GET',
  'git-upload-pack': 'POST',
  'git-receive-pack': 'POST',
};

export const GIT_OPERATION_CONTENT_TYPES: Readonly<
  Record<AllowedGitOperation, string | undefined>
> = {
  'info/refs?service=git-upload-pack': undefined,
  'info/refs?service=git-receive-pack': undefined,
  'git-upload-pack': 'application/x-git-upload-pack-request',
  'git-receive-pack': 'application/x-git-receive-pack-request',
};

/** UUID v4 regex: strictly 32 hex digits grouped 8-4-4-4-12, lowercase only. */
const UUID_V4_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

/** API prefix optionally prepended by gateways or reverse proxies. */
const API_PREFIX = '/api/practical-challenge';

/** Canonical repository name. */
export const REQUIRED_REPOSITORY_NAME = 'repo.git';

export type GitRoutePolicyViolationCode =
  | 'EMPTY_ROUTE'
  | 'MALFORMED_URL'
  | 'INVALID_SCHEME'
  | 'CREDENTIALS_FORBIDDEN'
  | 'PATH_TRAVERSAL_DETECTED'
  | 'ENCODING_ATTACK_DETECTED'
  | 'HOST_INJECTION_DETECTED'
  | 'INVALID_SESSION_ID'
  | 'SESSION_ID_MISMATCH'
  | 'INVALID_REPOSITORY_NAME'
  | 'INVALID_OPERATION'
  | 'METHOD_NOT_ALLOWED'
  | 'UNEXPECTED_QUERY'
  | 'UNSUPPORTED_CONTENT_TYPE'
  | 'EXTRA_ROUTE_FORBIDDEN';

export interface GitRoutePolicyViolation {
  readonly code: GitRoutePolicyViolationCode;
  readonly message: string;
}

export interface ValidatedGitRoute {
  /** The extracted, lowercase canonical sessionId. */
  readonly sessionId: string;
  /** The exact matched Git smart HTTP operation. */
  readonly operation: AllowedGitOperation;
  /** The canonical relative path: `assessment/git/<sessionId>/repo.git/<operation>`. */
  readonly canonicalPath: string;
  /** The canonical path prefixed with gateway path: `/assessment/git/<sessionId>/repo.git/<operation>`. */
  readonly gatewayPath: string;
  /** Expected HTTP method for this operation ('GET' or 'POST'). */
  readonly method: 'GET' | 'POST';
  /** Expected request Content-Type, if applicable. */
  readonly expectedContentType?: string | undefined;
}

export interface ValidateGitRouteOptions {
  /** Expected sessionId to enforce session-binding. */
  readonly expectedSessionId?: string | undefined;
  /** HTTP method of the request ('GET', 'POST', etc.). */
  readonly method?: string | undefined;
  /** Request Content-Type header. */
  readonly contentType?: string | undefined;
}

const fail = (
  code: GitRoutePolicyViolationCode,
  message: string,
): Result<never, GitRoutePolicyViolation> => err({ code, message });

/**
 * Checks whether a raw string contains path traversal tokens or encoding tricks.
 * This runs BEFORE and in addition to URL parsing to prevent normalization bypasses.
 */
function detectPathTraversalOrEncodingAttacks(raw: string): GitRoutePolicyViolationCode | null {
  // Reject null bytes, carriage returns, newlines, tabs, and control chars
  for (let i = 0; i < raw.length; i += 1) {
    const code = raw.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      return 'ENCODING_ATTACK_DETECTED';
    }
  }

  // Reject URL fragments
  if (raw.includes('#')) {
    return 'ENCODING_ATTACK_DETECTED';
  }

  // Reject backslashes (Windows-style separators or escaping)
  if (raw.includes('\\')) {
    return 'PATH_TRAVERSAL_DETECTED';
  }

  // Reject explicit null byte representations
  if (raw.includes('\0') || /%00/i.test(raw)) {
    return 'ENCODING_ATTACK_DETECTED';
  }

  // Reject percent-encoded traversal and separator tricks (%2e = '.', %2f = '/', %5c = '\')
  if (/%2e/i.test(raw) || /%2f/i.test(raw) || /%5c/i.test(raw)) {
    return 'ENCODING_ATTACK_DETECTED';
  }

  // Reject double-encoded characters (%25...)
  if (/%25/i.test(raw)) {
    return 'ENCODING_ATTACK_DETECTED';
  }

  // Reject multiple consecutive slashes (e.g. //evil.com or //path)
  const withoutProto = raw.replace(/^[a-z][a-z0-9+.-]*:\/\//i, '');
  if (withoutProto.startsWith('//') || withoutProto.includes('//')) {
    return 'PATH_TRAVERSAL_DETECTED';
  }

  // Reject parent traversal (..) and current directory (.) path segments BEFORE URL parsing normalizes them
  const pathOnly = withoutProto.split('?')[0] ?? '';
  const rawSegments = pathOnly.split('/');
  for (const seg of rawSegments) {
    if (seg === '..' || seg === '.') {
      return 'PATH_TRAVERSAL_DETECTED';
    }
  }

  return null;
}

/**
 * Validates a Git smart HTTP route or URL against the exact allowlist:
 * `assessment/git/<sessionId>/repo.git` with the four exact operations:
 * - `info/refs?service=git-upload-pack` (GET)
 * - `info/refs?service=git-receive-pack` (GET)
 * - `git-upload-pack` (POST)
 * - `git-receive-pack` (POST)
 *
 * Rejects traversal, encoding tricks, extra routes, and invalid operations.
 */
export function validateGitSmartRoute(
  rawInput: string,
  options: ValidateGitRouteOptions = {},
): Result<ValidatedGitRoute, GitRoutePolicyViolation> {
  if (typeof rawInput !== 'string' || rawInput.trim().length === 0) {
    return fail('EMPTY_ROUTE', 'Git route cannot be empty.');
  }

  // 1. Pre-parse attack detection on raw input (before trimming)
  const preAttack = detectPathTraversalOrEncodingAttacks(rawInput);
  if (preAttack !== null) {
    return fail(
      preAttack,
      preAttack === 'PATH_TRAVERSAL_DETECTED'
        ? 'Path traversal token detected in Git route.'
        : 'Disallowed encoding or character trick detected in Git route.',
    );
  }

  const trimmed = rawInput.trim();

  // 2. Parse URL or path
  let parsedUrl: URL;
  try {
    if (/^[a-z][a-z0-9+.-]*:\/\//i.test(trimmed)) {
      parsedUrl = new URL(trimmed);
      if (!['http:', 'https:'].includes(parsedUrl.protocol)) {
        return fail(
          'INVALID_SCHEME',
          `Disallowed protocol "${parsedUrl.protocol}"; only HTTP(S) is permitted.`,
        );
      }
      if (parsedUrl.username || parsedUrl.password) {
        return fail('CREDENTIALS_FORBIDDEN', 'User credentials in Git URL are strictly forbidden.');
      }
    } else {
      // Relative path: ensure it starts with / for URL parsing
      const normalizedPath = trimmed.startsWith('/') ? trimmed : `/${trimmed}`;
      parsedUrl = new URL(normalizedPath, 'https://localhost');
    }
  } catch {
    return fail('MALFORMED_URL', 'Failed to parse Git route as a valid URL or path.');
  }

  let pathname = parsedUrl.pathname;

  // Strip known API prefix if present
  if (pathname.startsWith(`${API_PREFIX}/`)) {
    pathname = pathname.slice(API_PREFIX.length);
  }

  // Strip leading slash for segment analysis
  const cleanPath = pathname.startsWith('/') ? pathname.slice(1) : pathname;

  // Split into segments and verify no empty or traversal segments
  const segments = cleanPath.split('/');
  for (const seg of segments) {
    if (seg === '' || seg === '.' || seg === '..') {
      return fail('PATH_TRAVERSAL_DETECTED', `Invalid path segment "${seg}".`);
    }
  }

  // 3. Expected segment pattern:
  // assessment / git / <sessionId> / repo.git / <operation-path...>
  if (segments.length < 5) {
    return fail(
      'EXTRA_ROUTE_FORBIDDEN',
      'Path does not match "assessment/git/<sessionId>/repo.git/<operation>".',
    );
  }

  const [part0, part1, sessionId, repoName, ...operationParts] = segments;

  if (part0 !== 'assessment' || part1 !== 'git') {
    return fail(
      'EXTRA_ROUTE_FORBIDDEN',
      'Route must begin with "assessment/git/" (or with the API prefix).',
    );
  }

  // Validate sessionId
  if (sessionId === undefined || !UUID_V4_REGEX.test(sessionId)) {
    return fail(
      'INVALID_SESSION_ID',
      `Session ID "${sessionId ?? ''}" is not a valid lowercase UUID v4.`,
    );
  }

  if (options.expectedSessionId !== undefined && options.expectedSessionId !== sessionId) {
    return fail(
      'SESSION_ID_MISMATCH',
      `Route session ID "${sessionId}" does not match expected "${options.expectedSessionId}".`,
    );
  }

  // Validate repo name
  if (repoName !== REQUIRED_REPOSITORY_NAME) {
    return fail(
      'INVALID_REPOSITORY_NAME',
      `Repository "${repoName ?? ''}" is forbidden; only "${REQUIRED_REPOSITORY_NAME}" is permitted.`,
    );
  }

  // 4. Validate operation and query
  const operationSubPath = operationParts.join('/');
  const search = parsedUrl.search;

  let matchedOperation: AllowedGitOperation;

  if (operationSubPath === 'info/refs') {
    if (search === '?service=git-upload-pack') {
      matchedOperation = 'info/refs?service=git-upload-pack';
    } else if (search === '?service=git-receive-pack') {
      matchedOperation = 'info/refs?service=git-receive-pack';
    } else if (search === '') {
      return fail(
        'UNEXPECTED_QUERY',
        'info/refs requires an exact ?service=git-upload-pack or ?service=git-receive-pack query.',
      );
    } else {
      return fail(
        'UNEXPECTED_QUERY',
        `Query "${search}" is not an allowed Git smart service query.`,
      );
    }
  } else if (operationSubPath === 'git-upload-pack') {
    if (search !== '') {
      return fail(
        'UNEXPECTED_QUERY',
        `git-upload-pack endpoint accepts no query string; got "${search}".`,
      );
    }
    matchedOperation = 'git-upload-pack';
  } else if (operationSubPath === 'git-receive-pack') {
    if (search !== '') {
      return fail(
        'UNEXPECTED_QUERY',
        `git-receive-pack endpoint accepts no query string; got "${search}".`,
      );
    }
    matchedOperation = 'git-receive-pack';
  } else {
    return fail(
      'EXTRA_ROUTE_FORBIDDEN',
      `Operation path "${operationSubPath}" is not one of the four allowlisted Git operations.`,
    );
  }

  // 5. Method verification
  const expectedMethod = GIT_OPERATION_METHODS[matchedOperation];
  if (options.method !== undefined) {
    const normalizedMethod = options.method.toUpperCase();
    if (normalizedMethod !== expectedMethod) {
      return fail(
        'METHOD_NOT_ALLOWED',
        `Operation "${matchedOperation}" requires HTTP ${expectedMethod}; got ${options.method}.`,
      );
    }
  }

  // 6. Content-Type verification (if provided)
  const expectedContentType = GIT_OPERATION_CONTENT_TYPES[matchedOperation];
  if (options.contentType !== undefined) {
    const rawCt = options.contentType.toLowerCase().split(';')[0]?.trim();
    if (expectedContentType !== undefined) {
      if (rawCt !== expectedContentType) {
        return fail(
          'UNSUPPORTED_CONTENT_TYPE',
          `Operation "${matchedOperation}" requires Content-Type "${expectedContentType}"; got "${options.contentType}".`,
        );
      }
    } else if (rawCt !== undefined && rawCt !== '') {
      // GET info/refs should not send request body content-type
      return fail(
        'UNSUPPORTED_CONTENT_TYPE',
        `info/refs does not expect a request Content-Type; got "${options.contentType}".`,
      );
    }
  }

  const canonicalPath = `assessment/git/${sessionId}/repo.git/${matchedOperation}`;
  const gatewayPath = `/${canonicalPath}`;

  return ok({
    sessionId,
    operation: matchedOperation,
    canonicalPath,
    gatewayPath,
    method: expectedMethod,
    expectedContentType,
  });
}

/** Boolean check returning true only if the Git smart HTTP route strictly adheres to policy. */
export function isAllowedGitRoute(
  rawInput: string,
  options: ValidateGitRouteOptions = {},
): boolean {
  return validateGitSmartRoute(rawInput, options).ok;
}

/**
 * Validates a channel Git route request (where the route is already decomposed to e.g. `info/refs?service=git-upload-pack`).
 */
export function validateGitChannelRoute(
  sessionId: string,
  route: string,
  options: Omit<ValidateGitRouteOptions, 'expectedSessionId'> = {},
): Result<ValidatedGitRoute, GitRoutePolicyViolation> {
  const fullPath = `assessment/git/${sessionId}/repo.git/${route}`;
  return validateGitSmartRoute(fullPath, {
    ...options,
    expectedSessionId: sessionId,
  });
}
