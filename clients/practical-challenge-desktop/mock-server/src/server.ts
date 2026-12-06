/**
 * Mock of the Session API, faithful to the backend implementation of PR #77
 * (`2026-P4-BE/tpi-practical-challenge`, branch `feature/pairing-code`) and, where that does not
 * exist yet, to `shared-contracts` (CON-200..205, CON-300..302, CON-600).
 *
 * What is REAL here: the order of the checks, the problem+json errors with their `type` slugs, one
 * live pairing code per attempt (TTL 5 min, single use), consent validation, tokens stored only as
 * SHA-256 hashes, Ed25519 verification of renewal signatures, the +-2 min signing window, strictly
 * increasing `signedAt`, signed logout, the 60 s overlap of the previous token and a sliding-window
 * rate limit per source. What is CONTRACT ONLY (not in the backend yet): `app-version-unsupported`,
 * `assessment-disabled`. What is a dev helper: everything under `/__mock/`.
 *
 * Built-ins only. Loopback only. Never logs tokens, codes or consent payloads.
 */
import { randomUUID, verify } from 'node:crypto';
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http';
import type { AddressInfo } from 'node:net';
import {
  DEV_AUTHORING_CODE,
  authoringLaunchPath,
  authoringLaunchRequestFromWire,
  authoringLaunchResponseToWire,
  buildAuthoringLaunchUri,
  createChallengePath,
  createChallengeRequestFromWire,
  createChallengeResponseToWire,
  CHALLENGE_TYPES,
  DIFFICULTIES,
  PROGRAMMING_LANGUAGES,
  isSafeRelativePath,
  missingTemplateParts,
  exchangeRequestFromWire,
  exchangeResponseToWire,
  pairingCodeResponseToWire,
  refreshRequestFromWire,
  refreshResponseToWire,
  stackToWire,
  submitRequestFromWire,
  submitRequestSchema,
  submitResponseToWire,
  submitSigningText,
  templateSyncRequestFromWire,
  templateSyncResponseToWire,
  type ExchangeResponse,
  type RefreshResponse,
  type SubmitResponse,
} from '@tpi/contracts';
import {
  EXAMPLE_NODE_STACK_INPUT,
  EXAMPLE_STACK_INPUT,
} from '../../apps/desktop/src/main/example-stack';
import { mockAiBudget } from './ai-budget';
import { isMockRobotSkin, mayWear, mockRobotSkins } from './robot-skins';
import javaNodeExchange from '../fixtures/exchange-response-java-node.json';
import {
  decodeDevicePublicKey,
  newPairingCode,
  newSessionToken,
  normalizeCode,
  publicKeyObject,
  sha256Hex,
  verifyEd25519,
} from './crypto';
import { consentDocumentToWire } from './consent';
import { createMockGitBackend, type MockGitBackend } from './git-backend';
import { MULTI_BACKEND_2FE_STACK_WIRE, MULTI_BACKEND_STACK_WIRE } from './multi-backend-stack';
import { Problem, writeProblem } from './problem';
import {
  SQL_ANSWER_PATH,
  SQL_ATTEMPT_ID,
  SQL_NO_EXECUTION_STACK,
  sqlAttemptView,
  sqlRunResult,
} from './sql-exercise';

const BASE = '/api/practical-challenge';
const CONTRACT_HEADER = 'x-assessment-contract';
const AUTHORIZATION_HEADER = 'authorization';
const REFRESH_PREFIX = 'tpi-assessment-refresh\n';
const LOGOUT_PREFIX = 'tpi-assessment-logout\n';
const AUTHORING_TOKEN_HEADER = 'x-authoring-token';
/**
 * AUTH MOCK: el token de autoría es opaco y FIJO. En Etapa 2 lo reemplaza la identidad real de
 * PROFESSOR del back; no hay identidad real todavía.
 */
/** MOCK de Motor: el curso y la metadata con los que el canje siembra cada desafío. */
const SEED_COURSE_ID = 'course-1';
const SEED_METADATA = {
  title: 'Sum of two numbers',
  difficulty: 'BASIC',
  type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
  language: 'JAVA',
  statement: 'Read two integers and print their sum.',
} as const;

export const MOCK_AUTHORING_TOKEN = 'mock-authoring-session-token-not-a-secret';
const MAX_BODY_BYTES = 1_048_576;
const INSTANT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$/;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
/** CON-202 genesis receipt hash: a session's telemetry chain starts here (the app's ASSESSMENT_GENESIS_HASH). */
const TELEMETRY_GENESIS = '0'.repeat(64);
/** CON-204 default of events per batch. */
const MAX_EVENTS_PER_BATCH = 500;

export interface MockServerOptions {
  /** 0 picks a free port. Default 8089. */
  readonly port?: number;
  /** Loopback by default: the control endpoints are not authenticated. */
  readonly host?: string;
  /** Server time source, epoch ms. Default `Date.now`. */
  readonly clock?: () => number;
  readonly tokenTtlMs?: number;
  readonly codeTtlMs?: number;
  readonly flushGraceMs?: number;
  readonly refreshOverlapMs?: number;
  readonly refreshMaxSkewMs?: number;
  readonly heartbeatIntervalSec?: number;
  readonly exchangeRateLimit?: { readonly max: number; readonly windowMs: number };
  readonly codeLimit?: { readonly max: number; readonly windowMs: number };
  /** One line per request: method, path, status. Never a token, code or body. */
  readonly log?: (line: string) => void;
  /** Serves `/__mock/*`. Default true. */
  readonly control?: boolean;
  /**
   * The `stack` of the exchange response. `example` (default) is the real example stack of the app,
   * which the Docker daemon can pull. `placeholder` is the fixed stack the backend mock M4 hands out
   * today (`maven@sha256:0123...`, a digest that does not exist): it only runs behind the app's
   * development substitution flag. `node` is the Node example stack and `composed` is the Java +
   * Node stack used by HU23-C. `sql` answers like Practical for an SQL attempt answered in Git: an empty
   * stack, `exercise_kind: SQL` and `answer_path`, for the attempt `SQL_ATTEMPT_ID`.
   */
  readonly stack?:
    'example' | 'node' | 'composed' | 'placeholder' | 'sql' | 'multi-backend' | 'multi-backend-2fe';
  /**
   * Also deliver `attempt_id` and `attempt_deadline` (the attempt's `deadlineMs`, as an ISO instant)
   * in the exchange response. Off by default because the real backend may not have deployed them yet
   * (design D8): without them the app binds the workspace to the session and has no attempt deadline.
   */
  readonly deliverAttemptId?: boolean;
  /**
   * The AI policy returned by the exchange response. Defaults to 'SOCRATIC_TUTOR'.
   * Set to 'NONE' to simulate an attempt without AI tutor permission.
   */
  readonly aiPolicy?: string;
  /**
   * Directory the attempt repository is seeded from. When set, the Git proxy is a real smart HTTP backend (clone
   * and push) and the device-proof challenge route answers; the proof itself is not verified. Development only.
   */
  readonly repositoryFixtureDir?: string;
}

/** The stack of backend mock M4: valid per CON-400, but its image digest is a placeholder. */
const PLACEHOLDER_STACK_WIRE = {
  schema_version: 1,
  toolchains: [
    {
      alias: 'maven',
      image: `maven@sha256:${'0123456789abcdef'.repeat(4)}`,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: { cpus: 2, memory_mb: 1536, timeout_sec: 600, pids: 512 },
    },
  ],
  network: { egress: 'ALLOWLIST', hosts: ['repo.maven.apache.org'] },
} as const;

interface Attempt {
  id: string;
  studentId: string;
  state: 'IN_PROGRESS' | 'SUBMITTED';
  eligible: boolean;
  deadlineMs: number;
  /** Whether the delivery branch has a commit; without one the submit route answers 409. */
  hasCommit: boolean;
  aiPolicy?: string;
  /** Set by the submit route (CON-208): the head frozen by the first writer. */
  freeze?: { readonly submittedSha: string; readonly frozenAtMs: number };
}

interface CodeRecord {
  attemptId: string;
  studentId: string;
  expiresAtMs: number;
  consumed: boolean;
  replaced: boolean;
}

type SessionState = 'ACTIVE' | 'REVOKED' | 'ENDED' | 'EXPIRED';

interface Session {
  id: string;
  attemptId: string;
  studentId: string;
  publicKey: Buffer;
  keyId: string;
  installId: string;
  tokenHash: string;
  previousTokenHash: string | undefined;
  previousValidUntilMs: number | undefined;
  tokenExpiresAtMs: number;
  lastRefreshSignedAtMs: number | undefined;
  state: SessionState;
  scopes: string[];
  /** Why the session was revoked, answered as `revocation_reason` (contracts 1.2-draft). */
  revocationReason?: 'LOGOUT' | 'ADMIN' | 'SUPERSEDED';
}

/** Telemetry ingestion state of one session: the next expected seq and the CON-203 receipt chain. */
interface TelemetryState {
  /** The seq of the next event the ingestion expects (the chain starts at 1). */
  nextSeq: number;
  /** The `server_hash` handed to the client: the `prev_receipt_hash` it must send in the next batch. */
  receiptHash: string;
  /** The last event hash accepted, echoed in a refused batch as `last_accepted_hash`. */
  lastEventHash: string;
}

/**
 * Failures the API GATEWAY (or nginx in front of it) answers by itself, before the request reaches
 * the backend. `gateway-429` / `gateway-503` / `gateway-404` are problem+json with the gateway's own
 * types (`too-many-attempts`, `service-unavailable`, `route-not-found`); `nginx-413` and
 * `gateway-502-html` have an HTML body, like a proxy error page; `gateway-timeout` holds the request.
 */
export const GATEWAY_MODES = [
  'gateway-429',
  'gateway-503',
  'gateway-404',
  'gateway-timeout',
  'nginx-413',
  'gateway-502-html',
] as const;

export type GatewayMode = (typeof GATEWAY_MODES)[number];

const isGatewayMode = (value: unknown): value is GatewayMode =>
  (GATEWAY_MODES as readonly unknown[]).includes(value);

/** Held longer than the 10 s default timeout of the app; the real gateway gives up at 25 s. */
const DEFAULT_GATEWAY_HOLD_MS = 30_000;
const DEFAULT_GATEWAY_RETRY_AFTER_SEC = 5;

/** The error page nginx serves for a body above `client_max_body_size` or a dead upstream. */
const NGINX_HTML = (title: string): string =>
  [
    '<html>',
    `<head><title>${title}</title></head>`,
    `<body><center><h1>${title}</h1></center><hr><center>nginx</center></body>`,
    '</html>',
  ].join('\r\n');

/** Every value `POST /__mock/mode` accepts: the list the mock prints and the tests check. */
export const MOCK_MODES = [
  'normal',
  'rate-limited',
  'session-revoked',
  'session-expired',
  'assessment-disabled',
  'app-version-unsupported',
  'drop-after-effect',
  'workspace-provisioning',
  'workspace-failed',
  'workspace-ready',
  ...GATEWAY_MODES,
] as const;

/** The wait the git proxy asks for while the attempt repository is being created (CONTRACT C3). */
const DEFAULT_WORKSPACE_RETRY_AFTER_SEC = 3;

/** One pkt-line of the Git smart HTTP protocol: four hex digits of length, then the payload. */
const pktLine = (payload: string): string =>
  `${(Buffer.byteLength(payload) + 4).toString(16).padStart(4, '0')}${payload}`;

/** What `GET info/refs?service=git-upload-pack` of an empty repository answers (a stand-in for READY). */
const GIT_UPLOAD_PACK_ADVERTISEMENT = [
  pktLine('# service=git-upload-pack\n'),
  '0000',
  pktLine(`${'0'.repeat(40)} capabilities^{}\0side-band-64k\n`),
  '0000',
].join('');

type Mode =
  | { kind: 'normal' }
  | {
      kind: GatewayMode;
      retryAfterSec: number;
      holdMs: number;
      remaining: number | undefined;
    }
  | {
      /** The request is applied, then the answer is lost: the connection is closed or held. */
      kind: 'drop-after-effect';
      how: 'close' | 'delay';
      holdMs: number;
      remaining: number | undefined;
    }
  | {
      /** Git proxy: 503 `workspace-provisioning` + Retry-After `times` times, then `workspace-ready`. */
      kind: 'workspace-provisioning';
      retryAfterSec: number;
      remaining: number | undefined;
    }
  /** Git proxy: 409 `workspace-failed` (non retryable). */
  | { kind: 'workspace-failed' }
  /** Git proxy: the repository is ready; `info/refs` answers 200. */
  | { kind: 'workspace-ready' }
  | { kind: 'rate-limited'; retryAfterSec: number; remaining: number | undefined }
  | { kind: 'assessment-disabled'; retryAfterSec: number | undefined }
  | { kind: 'app-version-unsupported' };

export interface MockEvent {
  readonly sessionId: string;
  readonly type: string;
  readonly payload: Record<string, unknown>;
}

/** Un commit que dejó el sync del template. */
export interface MockCommit {
  readonly commitSha: string;
  readonly branch: string;
  readonly committedAt: string;
  readonly files: number;
}

/** Un desafío que el mock recibió por `POST /challenges` (PROVISIONAL, imita al back). */
export interface MockChallenge {
  readonly id: string;
  readonly courseId: string;
  readonly title: string;
  /** Los archivos del template tal como quedaron después de los syncs. */
  readonly files: readonly { readonly path: string; readonly content: string }[];
  readonly commits: readonly MockCommit[];
}

export interface MockServer {
  /** Valid after `listen()`. */
  baseUrl(): string;
  listen(): Promise<void>;
  close(): Promise<void>;
  /** The web side of pairing: issues a code for an attempt (same logic as the route). */
  issuePairingCode(attemptId?: string): { code: string; expiresAt: string; launchUri: string };
  /** AUTH MOCK: issues a single use code for the professor deep link `tpi-assessment://author`. */
  issueAuthoringCode(): { code: string; expiresAt: string; launchUri: string };
  /** Challenges created through `POST /challenges` so far, with their template. */
  challenges(): readonly MockChallenge[];
  /** Requests received so far: method, path and status only. */
  requests(): readonly { method: string; path: string; status: number }[];
  /** Events appended to the (mocked) activity record. */
  events(): readonly MockEvent[];
}

export const DEFAULT_ATTEMPT_ID = '1001';

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const blank = (value: unknown): boolean => typeof value !== 'string' || value.trim() === '';

const isSafeInt = (value: unknown): value is number =>
  typeof value === 'number' && Number.isSafeInteger(value);

export function createMockServer(options: MockServerOptions = {}): MockServer {
  let clockOffsetMs = 0;
  const baseClock = options.clock ?? (() => Date.now());
  const now = (): number => baseClock() + clockOffsetMs;
  const tokenTtlMs = options.tokenTtlMs ?? 30 * 60_000;
  const codeTtlMs = options.codeTtlMs ?? 5 * 60_000;
  const flushGraceMs = options.flushGraceMs ?? 10 * 60_000;
  const overlapMs = options.refreshOverlapMs ?? 60_000;
  const maxSkewMs = options.refreshMaxSkewMs ?? 2 * 60_000;
  const heartbeat = options.heartbeatIntervalSec ?? 20;
  // The robot skins of the mock student (MOCK_ROBOT_SKINS=owned:red,gold|equipped:red), shared by every session.
  const robotSkins = mockRobotSkins(process.env['MOCK_ROBOT_SKINS']);
  const exchangeLimit = options.exchangeRateLimit ?? { max: 10, windowMs: 60_000 };
  const codeLimit = options.codeLimit ?? { max: 10, windowMs: 3_600_000 };
  const log = options.log ?? (() => undefined);

  const attempts = new Map<string, Attempt>();
  const codes = new Map<string, CodeRecord>();
  const liveCodeOfAttempt = new Map<string, string>();
  const issuedAt = new Map<string, number[]>();
  const sessions = new Map<string, Session>();
  /** Telemetry ingestion (CON-202/203) state per session, keyed by session id. */
  const telemetry = new Map<string, TelemetryState>();
  const authoringCodes = new Map<string, { expiresAtMs: number; consumed: boolean }>();
  /** Cuántos desafíos sembró el canje: `motor-1`, `motor-2`, ... */
  let motorSeq = 0;
  interface StoredChallenge {
    id: string;
    courseId: string;
    title: string;
    files: Map<string, string>;
    commits: MockCommit[];
  }
  const storedChallenges = new Map<string, StoredChallenge>();
  const hits = new Map<string, number[]>();
  const eventLog: MockEvent[] = [];
  const requestLog: { method: string; path: string; status: number }[] = [];
  let mode: Mode = { kind: 'normal' };
  let baseUrl = '';
  const gitBackend: MockGitBackend | undefined =
    options.repositoryFixtureDir === undefined
      ? undefined
      : createMockGitBackend(options.repositoryFixtureDir);

  function seed(): void {
    attempts.set(DEFAULT_ATTEMPT_ID, {
      id: DEFAULT_ATTEMPT_ID,
      studentId: 'student-1',
      state: 'IN_PROGRESS',
      eligible: true,
      deadlineMs: now() + 2 * 3_600_000,
      hasCommit: true,
      ...(options.aiPolicy !== undefined ? { aiPolicy: options.aiPolicy } : {}),
    });
    if (options.stack === 'sql') {
      attempts.set(SQL_ATTEMPT_ID, {
        id: SQL_ATTEMPT_ID,
        studentId: 'student-1',
        state: 'IN_PROGRESS',
        eligible: true,
        deadlineMs: now() + 2 * 3_600_000,
        hasCommit: true,
      });
    }
  }
  seed();

  const append = (sessionId: string, type: string, payload: Record<string, unknown>): void => {
    eventLog.push({ sessionId, type, payload });
  };

  // ---------------------------------------------------------------------------------------------
  // Pairing codes (the web side, HU-01)
  // ---------------------------------------------------------------------------------------------

  function issueCode(attemptId: string): { code: string; expiresAt: string; launchUri: string } {
    const attempt = attempts.get(attemptId);
    if (attempt === undefined) {
      throw new Problem(403, 'access-denied', 'Access denied');
    }
    if (attempt.state !== 'IN_PROGRESS' || now() >= attempt.deadlineMs) {
      throw new Problem(409, 'attempt-not-active', 'The attempt is not in progress');
    }
    if (!attempt.eligible) {
      throw new Problem(409, 'environment-not-eligible', 'The attempt cannot use the environment');
    }
    const recent = (issuedAt.get(attemptId) ?? []).filter((t) => t > now() - codeLimit.windowMs);
    const oldest = recent[0];
    if (recent.length >= codeLimit.max && oldest !== undefined) {
      const retry = Math.max(1, Math.ceil((oldest + codeLimit.windowMs - now()) / 1000));
      throw new Problem(429, 'rate-limited', 'Too many pairing codes for this attempt', retry);
    }
    // One live code per attempt: issuing a new one replaces the previous.
    const previous = liveCodeOfAttempt.get(attemptId);
    if (previous !== undefined) {
      const record = codes.get(previous);
      if (record !== undefined) {
        record.replaced = true;
      }
    }
    let code = newPairingCode();
    while (codes.has(normalizeCode(code) ?? code)) {
      code = newPairingCode();
    }
    const key = normalizeCode(code) ?? code;
    const expiresAtMs = now() + codeTtlMs;
    codes.set(key, {
      attemptId,
      studentId: attempt.studentId,
      expiresAtMs,
      consumed: false,
      replaced: false,
    });
    liveCodeOfAttempt.set(attemptId, key);
    issuedAt.set(attemptId, [...recent, now()]);
    return {
      code,
      expiresAt: new Date(expiresAtMs).toISOString(),
      launchUri: `tpi-assessment://pair?code=${code}`,
    };
  }

  // ---------------------------------------------------------------------------------------------
  // Autoría del profesor (PROVISIONAL, etapa 1)
  // ---------------------------------------------------------------------------------------------

  function issueAuthoringCode(): { code: string; expiresAt: string; launchUri: string } {
    let code = newPairingCode();
    while (authoringCodes.has(normalizeCode(code) ?? code)) {
      code = newPairingCode();
    }
    const expiresAtMs = now() + codeTtlMs;
    authoringCodes.set(normalizeCode(code) ?? code, { expiresAtMs, consumed: false });
    return {
      code,
      expiresAt: new Date(expiresAtMs).toISOString(),
      launchUri: buildAuthoringLaunchUri(code),
    };
  }

  /** AUTH MOCK: canjea el código del deep link author por el token de autoría fijo. */
  function authoringLaunch(req: IncomingMessage, body: unknown): Record<string, unknown> {
    requireContract(headerOf(req, CONTRACT_HEADER));
    const raw = isRecord(body) ? body['code'] : undefined;
    const key = typeof raw === 'string' ? normalizeCode(raw) : undefined;
    if (key === undefined) {
      throw new Problem(400, 'malformed-request-body', 'The request body is not valid');
    }
    // El código de dev es fijo y reutilizable; los demás son de un solo uso.
    if (key !== normalizeCode(DEV_AUTHORING_CODE)) {
      const record = authoringCodes.get(key);
      if (record === undefined) {
        throw new Problem(404, 'authoring-code-invalid', 'The authoring code is not valid');
      }
      if (record.consumed) {
        throw new Problem(409, 'authoring-code-used', 'The authoring code was already used');
      }
      if (now() >= record.expiresAtMs) {
        throw new Problem(410, 'authoring-code-expired', 'The authoring code expired');
      }
      record.consumed = true;
    }
    // El desafío YA está creado en el back: el canje solo le entrega al profesor su contexto de Motor.
    motorSeq += 1;
    const id = `motor-${motorSeq}`;
    storedChallenges.set(id, {
      id,
      courseId: SEED_COURSE_ID,
      title: SEED_METADATA.title,
      files: new Map(),
      commits: [],
    });
    return {
      authoringSessionToken: MOCK_AUTHORING_TOKEN,
      expiresAt: new Date(now() + tokenTtlMs).toISOString(),
      role: 'PROFESSOR',
      challengeId: id,
      courseId: SEED_COURSE_ID,
      metadata: { ...SEED_METADATA },
    };
  }

  function requireAuthoring(req: IncomingMessage): void {
    requireContract(headerOf(req, CONTRACT_HEADER));
    if (headerOf(req, AUTHORING_TOKEN_HEADER) !== MOCK_AUTHORING_TOKEN) {
      throw new Problem(
        401,
        'authoring-token-invalid',
        'The authoring token is missing or invalid',
      );
    }
  }

  const optionalText = (value: unknown): string | undefined | null =>
    value === undefined
      ? undefined
      : typeof value === 'string' && value.trim() !== ''
        ? value
        : null;

  const optionalMember = (value: unknown, allowed: readonly string[]): string | undefined | null =>
    value === undefined
      ? undefined
      : typeof value === 'string' && allowed.includes(value)
        ? value
        : null;

  /**
   * POST /challenges: la regla del back es "hand-off (challengeId + courseId) O payload completo
   * (title + statement + difficulty + type + language + courseId)". La app NO lo usa (el desafío llega
   * creado en el canje); el mock lo conserva por si el equipo decide que lo cree la app.
   */
  function createChallenge(
    req: IncomingMessage,
    body: { json: unknown; readable: boolean },
  ): Record<string, unknown> {
    requireAuthoring(req);
    if (!body.readable) {
      throw new Problem(400, 'malformed-request-body', 'The request body is not valid');
    }
    const input = isRecord(body.json) ? body.json : {};
    const challengeId = optionalText(input['challengeId']);
    const courseId = optionalText(input['courseId']);
    const title = optionalText(input['title']);
    const statement = optionalText(input['statement']);
    const difficulty = optionalMember(input['difficulty'], DIFFICULTIES);
    const type = optionalMember(input['type'], CHALLENGE_TYPES);
    const language = optionalMember(input['language'], PROGRAMMING_LANGUAGES);
    const complete = [title, statement, difficulty, type, language].every(
      (field) => typeof field === 'string',
    );
    if (
      !isRecord(body.json) ||
      challengeId === null ||
      title === null ||
      statement === null ||
      difficulty === null ||
      type === null ||
      language === null ||
      typeof courseId !== 'string'
    ) {
      throw new Problem(422, 'challenge-invalid', 'The challenge data is not valid');
    }
    if (challengeId === undefined && !complete) {
      throw new Problem(
        422,
        'challenge-invalid',
        'Send challengeId (hand-off) or the complete payload',
      );
    }
    const id = challengeId ?? `ch-${storedChallenges.size + 1}`;
    if (storedChallenges.has(id)) {
      throw new Problem(409, 'challenge-already-exists', 'A challenge with that id already exists');
    }
    // En el hand-off la metadata la trae Motor: el mock inventa una.
    const stored: StoredChallenge = {
      id,
      courseId,
      title: title ?? `Motor challenge ${id}`,
      files: new Map(),
      commits: [],
    };
    storedChallenges.set(id, stored);
    return {
      id,
      title: stored.title,
      statement: statement ?? 'Provided by Motor',
      difficulty: difficulty ?? DIFFICULTIES[0],
      type: type ?? CHALLENGE_TYPES[0],
      language: language ?? PROGRAMMING_LANGUAGES[0],
      repositoryUrl: null,
      versionCommitSha: null,
    };
  }

  /** Un test es un JSON con name, input y expectedOutput de texto (lo mínimo que el motor necesita). */
  function isValidTestFile(content: string): boolean {
    try {
      const parsed: unknown = JSON.parse(content);
      return (
        isRecord(parsed) &&
        typeof parsed['name'] === 'string' &&
        typeof parsed['input'] === 'string' &&
        typeof parsed['expectedOutput'] === 'string'
      );
    } catch {
      return false;
    }
  }

  /**
   * POST /challenges/{id}/template/sync: aplica los archivos al template del desafío y devuelve el
   * commit. Valida como el back: rutas seguras, tests bien formados y contenido COMPLETO (consigna.md,
   * al menos un starter/* y al menos un tests/public/*.json) o responde 422 `template-incomplete`.
   */
  function syncTemplate(
    req: IncomingMessage,
    challengeId: string,
    body: { json: unknown; readable: boolean },
  ): Record<string, unknown> {
    requireAuthoring(req);
    const stored = storedChallenges.get(challengeId);
    if (stored === undefined) {
      throw new Problem(404, 'challenge-not-found', 'No such challenge');
    }
    if (!body.readable) {
      throw new Problem(400, 'malformed-request-body', 'The request body is not valid');
    }
    const input = isRecord(body.json) ? body.json : {};
    const files = input['files'];
    const deleted = input['deletedPaths'] ?? [];
    const filesOk =
      Array.isArray(files) &&
      files.length > 0 &&
      files.every(
        (file: unknown) =>
          isRecord(file) &&
          typeof file['path'] === 'string' &&
          isSafeRelativePath(file['path']) &&
          typeof file['content'] === 'string',
      );
    const deletedOk =
      Array.isArray(deleted) &&
      deleted.every((path: unknown) => typeof path === 'string' && isSafeRelativePath(path));
    if (!filesOk || !deletedOk) {
      throw new Problem(422, 'template-invalid', 'The template files are not valid');
    }
    const incoming = (files as { path: string; content: string }[]).map(({ path, content }) => ({
      path,
      content,
    }));
    if (
      incoming.some(
        (file) =>
          file.path.startsWith('tests/') &&
          file.path.endsWith('.json') &&
          !isValidTestFile(file.content),
      )
    ) {
      throw new Problem(422, 'template-invalid', 'A test file is not valid');
    }

    const next = new Map(stored.files);
    for (const path of deleted as string[]) {
      next.delete(path);
    }
    for (const file of incoming) {
      next.set(file.path, file.content);
    }
    if (missingTemplateParts([...next.keys()]).length > 0) {
      throw new Problem(
        422,
        'template-incomplete',
        'The template is incomplete: it needs consigna.md, a starter file and a public test',
      );
    }

    const committedAt = new Date(now()).toISOString();
    const previous = stored.commits.at(-1)?.commitSha ?? '';
    const commitSha = sha256Hex(
      previous + JSON.stringify([...next.entries()].sort(([a], [b]) => (a < b ? -1 : 1))),
    ).slice(0, 40);
    const commit: MockCommit = {
      commitSha,
      branch: `challenge/${stored.id}`,
      committedAt,
      files: next.size,
    };
    stored.files = next;
    stored.commits.push(commit);
    return { commitSha: commit.commitSha, branch: commit.branch, committedAt: commit.committedAt };
  }

  // ---------------------------------------------------------------------------------------------
  // Exchange (HU-02)
  // ---------------------------------------------------------------------------------------------

  function requireContract(header: string | undefined): void {
    const match = header === undefined ? null : /^(\d{1,4})\.(\d{1,4})$/.exec(header.trim());
    if (match?.[1] === undefined || Number(match[1]) !== 1) {
      throw new Problem(
        400,
        'unsupported-contract-version',
        'The contract version is missing or not supported',
      );
    }
  }

  function sourceOf(req: IncomingMessage): string {
    const forwarded = req.headers['x-forwarded-for'];
    const last = (Array.isArray(forwarded) ? forwarded.join(',') : forwarded)
      ?.split(',')
      .at(-1)
      ?.trim();
    return last !== undefined && last !== '' ? last : (req.socket.remoteAddress ?? 'unknown');
  }

  /** Every request counts, right or wrong; a refused one does not (PR #77 `SourceRateLimiter`). */
  function acquire(source: string): void {
    const recent = (hits.get(source) ?? []).filter((t) => t > now() - exchangeLimit.windowMs);
    const oldest = recent[0];
    if (recent.length >= exchangeLimit.max && oldest !== undefined) {
      const retry = Math.max(1, Math.ceil((oldest + exchangeLimit.windowMs - now()) / 1000));
      hits.set(source, recent);
      throw new Problem(429, 'rate-limited', 'Too many requests from this source', retry);
    }
    hits.set(source, [...recent, now()]);
  }

  function applyForcedRateLimit(): void {
    if (mode.kind !== 'rate-limited') {
      return;
    }
    const retry = mode.retryAfterSec;
    if (mode.remaining !== undefined) {
      mode.remaining -= 1;
      if (mode.remaining <= 0) {
        mode = { kind: 'normal' };
      }
    }
    throw new Problem(429, 'rate-limited', 'Too many requests (forced by the mock)', retry);
  }

  function exchange(req: IncomingMessage, body: unknown): Record<string, unknown> {
    // Spring reads the body before the service runs: unreadable JSON wins over every other check.
    const request = readExchangeBody(body);

    requireContract(headerOf(req, CONTRACT_HEADER));
    applyForcedRateLimit();
    acquire(sourceOf(req));

    // Body fields, in the order of `SessionExchangeService.validate`.
    for (const field of ['code', 'devicePublicKey', 'installId', 'appVersion', 'os'] as const) {
      if (blank(request[field])) {
        throw new Problem(400, 'validation-error', `${field} is required`);
      }
    }
    const appVersion = request['appVersion'] as string;
    const os = request['os'] as string;
    if (appVersion.length > 100 || os.length > 100) {
      throw new Problem(400, 'validation-error', 'appVersion and os are too long');
    }
    const publicKey = decodeDevicePublicKey(request['devicePublicKey'] as string);
    if (publicKey === undefined) {
      throw new Problem(
        400,
        'validation-error',
        'devicePublicKey must be an Ed25519 SPKI-DER key in base64',
      );
    }
    const installId = (request['installId'] as string).trim();
    if (!UUID.test(installId)) {
      throw new Problem(400, 'validation-error', 'installId must be a UUID');
    }
    if (mode.kind === 'app-version-unsupported') {
      throw new Problem(426, 'app-version-unsupported', 'This app version is not supported');
    }

    // Consent: `MockConsentValidator` (M6): well formed, acceptance not in the future (+2 min).
    const consent = request['consent'];
    if (
      !isRecord(consent) ||
      blank(consent['version']) ||
      blank(consent['textHash']) ||
      typeof consent['acceptedAt'] !== 'string' ||
      Date.parse(consent['acceptedAt']) > now() + 2 * 60_000
    ) {
      throw new Problem(422, 'consent-required', 'The consent is missing or not acceptable');
    }

    // The "transaction": every refusal leaves the code unspent.
    const normalized = normalizeCode(request['code'] as string);
    const record = normalized === undefined ? undefined : codes.get(normalized);
    if (
      normalized === undefined ||
      record === undefined ||
      record.consumed ||
      record.replaced ||
      now() >= record.expiresAtMs
    ) {
      throw new Problem(401, 'pairing-code-invalid', 'The pairing code is not valid');
    }
    const attempt = attempts.get(record.attemptId);
    if (attempt === undefined || attempt.state !== 'IN_PROGRESS' || now() >= attempt.deadlineMs) {
      throw new Problem(409, 'attempt-not-active', 'The attempt is not in progress');
    }
    if (!attempt.eligible) {
      throw new Problem(409, 'environment-not-eligible', 'The attempt cannot use the environment');
    }
    if ([...sessions.values()].some((s) => s.attemptId === attempt.id && s.state === 'ACTIVE')) {
      throw new Problem(409, 'session-not-active', 'The attempt already has an active session');
    }

    record.consumed = true;
    // What goes over the wire, as JSON would carry it (no `undefined` members).
    const stackWire = JSON.parse(
      JSON.stringify(
        options.stack === 'sql'
          ? SQL_NO_EXECUTION_STACK
          : options.stack === 'placeholder'
            ? PLACEHOLDER_STACK_WIRE
            : options.stack === 'composed'
              ? javaNodeExchange.stack
              : options.stack === 'multi-backend'
                ? MULTI_BACKEND_STACK_WIRE
                : options.stack === 'multi-backend-2fe'
                  ? MULTI_BACKEND_2FE_STACK_WIRE
                  : stackToWire(
                      options.stack === 'node' ? EXAMPLE_NODE_STACK_INPUT : EXAMPLE_STACK_INPUT,
                    ),
      ),
    ) as Record<string, unknown>;
    const token = newSessionToken();
    const keyId = sha256Hex(publicKey);
    const session: Session = {
      id: randomUUID(),
      attemptId: attempt.id,
      studentId: record.studentId,
      publicKey,
      keyId,
      installId,
      tokenHash: sha256Hex(token),
      previousTokenHash: undefined,
      previousValidUntilMs: undefined,
      tokenExpiresAtMs: Math.min(now() + tokenTtlMs, attempt.deadlineMs + flushGraceMs),
      lastRefreshSignedAtMs: undefined,
      state: 'ACTIVE',
      scopes: ['INGEST', 'GIT', 'AI', 'SUBMIT'],
    };
    sessions.set(session.id, session);
    append(session.id, 'SESSION_CONSENT_RECORDED', {
      consentVersion: consent['version'],
      acceptedAt: consent['acceptedAt'],
      textHash: consent['textHash'],
    });
    append(session.id, 'SESSION_STARTED', {
      attemptId: attempt.id,
      studentId: record.studentId,
      deviceKeyId: keyId,
      installId,
      appVersion,
      os,
    });

    return {
      sessionId: session.id,
      sessionToken: token,
      expiresAt: new Date(session.tokenExpiresAtMs).toISOString(),
      keyId,
      heartbeatIntervalSec: heartbeat,
      repo: {
        url: `${baseUrl}${BASE}/assessment/git/${session.id}/repo.git`,
        branch: 'main',
        author_login: 'student',
        author_email: 'student@example.edu',
      },
      // The real example stack of the app by default (M4 of the backend is a fixed placeholder stack).
      // `stackWire` is the object as it travels (snake_case), the one the app hashes.
      stackWire,
      ...(options.deliverAttemptId === true || options.stack === 'sql'
        ? { attemptId: attempt.id, attemptDeadline: new Date(attempt.deadlineMs).toISOString() }
        : {}),
      aiPolicy: attempt.aiPolicy ?? options.aiPolicy ?? 'SOCRATIC_TUTOR',
      limits: {
        maxBatchBytes: 1_048_576,
        maxEventsPerBatch: 500,
        maxPayloadBytes: 262_144,
        flushGraceSec: Math.round(flushGraceMs / 1000),
      },
    };
  }

  /** The Jackson part: unreadable JSON or an `acceptedAt` that is not an instant is a malformed body. */
  function readExchangeBody(body: unknown): Record<string, unknown> {
    const malformed = new Problem(
      400,
      'malformed-request-body',
      'The request body is not readable',
    );
    if (!isRecord(body)) {
      throw malformed;
    }
    const consent = body['consent'];
    if (consent !== undefined && consent !== null) {
      if (!isRecord(consent)) {
        throw malformed;
      }
      const acceptedAt = consent['acceptedAt'];
      if (acceptedAt !== undefined && acceptedAt !== null) {
        if (
          typeof acceptedAt !== 'string' ||
          !INSTANT.test(acceptedAt) ||
          Number.isNaN(Date.parse(acceptedAt))
        ) {
          throw malformed;
        }
      }
    }
    return body;
  }

  // ---------------------------------------------------------------------------------------------
  // Bearer filter and the private container routes behind it
  // ---------------------------------------------------------------------------------------------

  function authenticate(
    req: IncomingMessage,
    sessionIdInPath: string | undefined,
    scope: string | undefined,
  ): Session {
    const session = sessionOfToken(req);
    if (
      sessionIdInPath !== undefined &&
      session.id.toLowerCase() !== sessionIdInPath.toLowerCase()
    ) {
      throw new Problem(403, 'access-denied', 'Access denied');
    }
    if (session.state === 'REVOKED') {
      throw new Problem(
        401,
        'session-revoked',
        'The session was revoked',
        undefined,
        session.revocationReason === undefined
          ? {}
          : { revocation_reason: session.revocationReason },
      );
    }
    if (session.state !== 'ACTIVE' || now() >= session.tokenExpiresAtMs) {
      throw new Problem(401, 'session-expired', 'The session expired');
    }
    if (scope !== undefined) {
      if (!session.scopes.includes(scope)) {
        throw new Problem(403, 'access-denied', 'Access denied');
      }
      const attempt = attempts.get(session.attemptId);
      if (attempt === undefined || attempt.state !== 'IN_PROGRESS' || now() >= attempt.deadlineMs) {
        throw new Problem(409, 'attempt-not-active', 'The attempt is not in progress');
      }
    }
    return session;
  }

  /** The session a Bearer token (or its previous token, inside its grace) was issued to. */
  function sessionOfToken(req: IncomingMessage): Session {
    const authorization = headerOf(req, AUTHORIZATION_HEADER)?.trim();
    const token = authorization?.startsWith('Bearer ') ? authorization.slice(7) : undefined;
    if (token === undefined || token === '') {
      throw new Problem(401, 'session-token-invalid', 'The session token is missing or unknown');
    }
    const hash = sha256Hex(token);
    const session = [...sessions.values()].find(
      (s) =>
        s.tokenHash === hash ||
        (s.previousTokenHash === hash &&
          s.previousValidUntilMs !== undefined &&
          now() < s.previousValidUntilMs),
    );
    if (session === undefined) {
      throw new Problem(401, 'session-token-invalid', 'The session token is missing or unknown');
    }
    return session;
  }

  /**
   * The token filter of the submit route as the backend has it: the assessment JWT names only the
   * attempt and resolves to the attempt's CURRENT session, and a new pairing does not revoke it (the
   * Users revocation is attempt-scoped). So while it lives, the token of a device a newer pairing
   * replaced (`SUPERSEDED`) still authenticates, as the current session; only the device proof
   * refuses it. Every other token is filtered like on the other private routes.
   */
  function submitPrincipal(req: IncomingMessage): Session {
    const own = sessionOfToken(req);
    if (
      own.state === 'REVOKED' &&
      own.revocationReason === 'SUPERSEDED' &&
      now() < own.tokenExpiresAtMs
    ) {
      const current = [...sessions.values()].find(
        (s) => s.attemptId === own.attemptId && s.state === 'ACTIVE',
      );
      if (current !== undefined) {
        return current;
      }
    }
    return authenticate(req, undefined, undefined);
  }

  /**
   * Submit (CON-208, `AttemptSubmitController`): the token filter first (`submitPrincipal`: the
   * current session of the attempt, which needs the `SUBMIT` scope and must own the attempt of the
   * path), then the contract header, then the device proof of S3-HU16 (`requireSubmitProof`). The sha
   * is the server's: here a stable fake head of the delivery branch. The first
   * call freezes the attempt (`ATTEMPT_FROZEN`, `MANUAL`); later ones answer the stored freeze with
   * `already_frozen` and no dispatch status. Like the backend, it does not need the attempt to be in
   * progress (the route stays honoured for the flush grace).
   */
  function submit(req: IncomingMessage, attemptIdInPath: string, body: unknown): SubmitResponse {
    const session = submitPrincipal(req);
    requireContract(headerOf(req, CONTRACT_HEADER));
    if (!session.scopes.includes('SUBMIT') || session.attemptId !== attemptIdInPath) {
      throw new Problem(403, 'access-denied', 'Access denied');
    }
    requireSubmitProof(session, body);
    const attempt = attempts.get(session.attemptId);
    if (attempt === undefined) {
      throw new Problem(403, 'access-denied', 'Access denied');
    }
    if (attempt.state !== 'IN_PROGRESS' || attempt.freeze !== undefined) {
      return {
        attemptId: attempt.id,
        ...(attempt.freeze === undefined ? {} : { submittedSha: attempt.freeze.submittedSha }),
        mode: 'MANUAL',
        ...(attempt.freeze === undefined
          ? {}
          : { frozenAt: new Date(attempt.freeze.frozenAtMs).toISOString() }),
        alreadyFrozen: true,
      };
    }
    if (!attempt.hasCommit) {
      throw new Problem(
        409,
        'submission-head-unavailable',
        'The delivery branch has no commit to submit',
      );
    }
    const submittedSha = sha256Hex(`head:${attempt.id}`).slice(0, 40);
    const frozenAtMs = now();
    attempt.state = 'SUBMITTED';
    attempt.freeze = { submittedSha, frozenAtMs };
    const frozenAt = new Date(frozenAtMs).toISOString();
    append(session.id, 'ATTEMPT_FROZEN', { mode: 'MANUAL', submittedSha, frozenAt });
    return {
      attemptId: attempt.id,
      submittedSha,
      mode: 'MANUAL',
      frozenAt,
      alreadyFrozen: false,
      dispatchStatus: 'PARTIAL_PENDING',
    };
  }

  /**
   * The device proof of a submit (S3-HU16, `SubmitSignatureVerifier`), checked in the backend's order.
   * The body names a session, which must be the current one: a session of the attempt that ended
   * answers why (`session-revoked` with its reason, or `session-expired`), any other `access-denied`.
   * Then `"tpi-assessment-submit\n" + sessionId + "\n" + signedAt` must be signed within ±2 minutes
   * with the CURRENT session's key, so naming the current session from another device fails too.
   * The fields are validated with `submitRequestSchema`, the contract the app signs against.
   */
  function requireSubmitProof(current: Session, body: unknown): void {
    const proof = submitRequestFromWire(body);
    const fields = isRecord(proof) ? proof : {};
    const shape = submitRequestSchema.shape;
    const sessionId = shape.sessionId.safeParse(fields['sessionId']);
    if (!sessionId.success) {
      throw new Problem(400, 'validation-error', 'sessionId must be a UUID');
    }
    const named = sessionId.data.toLowerCase();
    if (named !== current.id.toLowerCase()) {
      throw submitRefusalFor(named, current.attemptId);
    }
    const signedAt = shape.signedAt.safeParse(fields['signedAt']);
    if (!signedAt.success) {
      throw new Problem(400, 'validation-error', 'signedAt must be an ISO-8601 instant');
    }
    const signature = fields['signature'];
    if (blank(signature) || typeof signature !== 'string') {
      throw new Problem(400, 'validation-error', 'signature is required');
    }
    if (
      Math.abs(now() - Date.parse(signedAt.data)) > maxSkewMs ||
      !verifyEd25519(current.publicKey, submitSigningText(current.id, signedAt.data), signature)
    ) {
      throw new Problem(401, 'signature-invalid', 'The submit signature is not valid');
    }
  }

  /** Why a submit naming a session other than the current one is refused, like the backend. */
  function submitRefusalFor(named: string, attemptId: string): Problem {
    const session = [...sessions.values()].find(
      (s) => s.id.toLowerCase() === named && s.attemptId === attemptId,
    );
    if (session === undefined) {
      return new Problem(403, 'access-denied', 'Access denied');
    }
    if (session.state === 'REVOKED') {
      return new Problem(
        401,
        'session-revoked',
        'The session was revoked',
        undefined,
        session.revocationReason === undefined
          ? {}
          : { revocation_reason: session.revocationReason },
      );
    }
    return new Problem(401, 'session-expired', 'The session expired');
  }

  /**
   * Verifies a CON-202 batch signature: the device signed the raw 32 bytes of the declared
   * `batch_hash` with its Ed25519 key (the same key the exchange registered).
   */
  function verifyBatchSignature(
    publicKey: Buffer,
    batchHash: string,
    signatureBase64: string,
  ): boolean {
    try {
      const trimmed = signatureBase64.trim();
      if (!/^[A-Za-z0-9+/]+={0,2}$/.test(trimmed)) return false;
      return verify(
        null,
        Buffer.from(batchHash, 'hex'),
        publicKeyObject(publicKey),
        Buffer.from(trimmed, 'base64'),
      );
    } catch {
      return false;
    }
  }

  /**
   * Telemetry ingestion (CON-202/203): ingests one signed client batch and answers the receipt. The
   * `INGEST` scope, the session of the path and the active attempt were already checked by
   * `authenticate`; here the batch shape, the sequence window, the declared `batch_hash` and its
   * Ed25519 signature are verified. The event hash chain is NOT recomputed (the mock is built-ins
   * only: no JCS canonicalizer), so a well-signed batch whose events are internally inconsistent is
   * still accepted, unlike the real ingestion.
   */
  function ingestBatch(session: Session, body: unknown): Record<string, unknown> {
    const state = telemetry.get(session.id) ?? {
      nextSeq: 1,
      receiptHash: TELEMETRY_GENESIS,
      lastEventHash: TELEMETRY_GENESIS,
    };
    // The resume anchors travel on every refusal (CON-203), in snake_case as on the wire.
    const resume = {
      last_accepted_seq: state.nextSeq - 1,
      last_accepted_hash: state.lastEventHash,
      last_receipt_hash: state.receiptHash,
    };
    const malformed = (message: string): Problem =>
      new Problem(400, 'malformed', message, undefined, resume);

    if (!isRecord(body)) throw malformed('The batch body is not readable');
    const batchId = body['batch_id'];
    const sessionId = body['session_id'];
    const firstSeq = body['first_seq'];
    const lastSeq = body['last_seq'];
    const events = body['events'];
    const batchHash = body['batch_hash'];
    const signature = body['signature'];
    const clientSentAt = body['client_sent_at'];
    if (
      typeof batchId !== 'string' ||
      batchId.trim() === '' ||
      typeof sessionId !== 'string' ||
      sessionId.toLowerCase() !== session.id.toLowerCase() ||
      body['stream'] !== 'CLIENT' ||
      !isSafeInt(firstSeq) ||
      firstSeq < 1 ||
      !isSafeInt(lastSeq) ||
      lastSeq < firstSeq ||
      !Array.isArray(events) ||
      events.length === 0 ||
      events.length > MAX_EVENTS_PER_BATCH ||
      typeof batchHash !== 'string' ||
      !/^[0-9a-f]{64}$/.test(batchHash) ||
      typeof signature !== 'string' ||
      signature.trim() === '' ||
      typeof clientSentAt !== 'string' ||
      !INSTANT.test(clientSentAt) ||
      Number.isNaN(Date.parse(clientSentAt))
    ) {
      throw malformed('The batch is not well formed');
    }
    if (body['key_id'] !== session.keyId) {
      throw malformed('The batch key does not belong to the session');
    }
    // `Array.isArray` narrows `events` to `any[]`; the typed alias keeps the rest of the checks honest.
    const batchEvents = events as readonly unknown[];
    // The events must be the contiguous window [firstSeq..lastSeq] of this session.
    for (let index = 0; index < batchEvents.length; index += 1) {
      const event = batchEvents[index];
      if (
        !isRecord(event) ||
        !isSafeInt(event['seq']) ||
        event['seq'] !== firstSeq + index ||
        typeof event['session_id'] !== 'string' ||
        event['session_id'].toLowerCase() !== session.id.toLowerCase()
      ) {
        throw malformed('The batch events are not a contiguous window of the session');
      }
    }
    if (!verifyBatchSignature(session.publicKey, batchHash, signature)) {
      throw malformed('The batch signature is not valid');
    }
    // The window is strictly the next one expected: a replay (behind) or a gap (ahead) is refused.
    if (firstSeq !== state.nextSeq) {
      throw malformed('The batch is not the next of the session');
    }

    const serverHash = sha256Hex(`${state.receiptHash}${batchHash}`);
    const lastEvent = batchEvents[batchEvents.length - 1] as Record<string, unknown>;
    const lastEventHash =
      typeof lastEvent['hash'] === 'string' && /^[0-9a-f]{64}$/.test(lastEvent['hash'])
        ? lastEvent['hash']
        : serverHash;
    telemetry.set(session.id, {
      nextSeq: lastSeq + 1,
      receiptHash: serverHash,
      lastEventHash,
    });
    append(session.id, 'TELEMETRY_BATCH_ACCEPTED', { batchId, firstSeq, lastSeq });
    return {
      batch_id: batchId,
      accepted_first_seq: firstSeq,
      accepted_last_seq: lastSeq,
      next_expected_seq: lastSeq + 1,
      server_ts: new Date(now()).toISOString(),
      server_hash: serverHash,
      session_state: session.state,
      heartbeat_interval_sec: heartbeat,
      // DSK-006: the receipt carries the server/client clock offset the app corrects with.
      skew_ms: now() - Date.parse(clientSentAt),
      verdicts: [],
    };
  }

  function refresh(req: IncomingMessage, session: Session, body: unknown): Record<string, unknown> {
    // Spring deserializes the body before the controller checks the contract header.
    if (!isRecord(body)) {
      throw new Problem(400, 'malformed-request-body', 'The request body is not readable');
    }
    requireContract(headerOf(req, CONTRACT_HEADER));
    applyForcedRateLimit();
    if (mode.kind === 'app-version-unsupported') {
      throw new Problem(426, 'app-version-unsupported', 'This app version is not supported');
    }

    const signedAt = body['signedAt'];
    if (blank(signedAt)) {
      throw new Problem(400, 'validation-error', 'signedAt is required');
    }
    if (
      typeof signedAt !== 'string' ||
      !INSTANT.test(signedAt) ||
      Number.isNaN(Date.parse(signedAt))
    ) {
      throw new Problem(400, 'validation-error', 'signedAt must be an ISO-8601 instant');
    }
    const signature = body['signature'];
    if (blank(signature) || typeof signature !== 'string') {
      throw new Problem(400, 'validation-error', 'signature is required');
    }

    // The row is re-checked under lock: a renewal cannot overtake a revocation.
    assertRefreshable(session);
    const signedMs = Date.parse(signedAt);
    const replay =
      session.lastRefreshSignedAtMs !== undefined && signedMs <= session.lastRefreshSignedAtMs;
    if (Math.abs(now() - signedMs) > maxSkewMs || replay) {
      throw new Problem(401, 'signature-invalid', 'The renewal signature is not valid');
    }
    const signed = `${REFRESH_PREFIX}${session.id}\n${signedAt}`;
    if (!verifyEd25519(session.publicKey, signed, signature)) {
      throw new Problem(401, 'signature-invalid', 'The renewal signature is not valid');
    }

    const attempt = attempts.get(session.attemptId);
    if (attempt === undefined) {
      throw new Problem(409, 'attempt-not-active', 'The attempt is not in progress');
    }
    const token = newSessionToken();
    session.previousTokenHash = session.tokenHash;
    session.previousValidUntilMs = now() + overlapMs;
    session.tokenHash = sha256Hex(token);
    session.tokenExpiresAtMs = Math.min(now() + tokenTtlMs, attempt.deadlineMs + flushGraceMs);
    session.lastRefreshSignedAtMs = signedMs;
    return {
      sessionToken: token,
      expiresAt: new Date(session.tokenExpiresAtMs).toISOString(),
    };
  }

  function assertRefreshable(session: Session): void {
    if (session.state === 'REVOKED') {
      throw new Problem(401, 'session-token-invalid', 'The session token is invalid');
    }
    if (session.state !== 'ACTIVE') {
      throw new Problem(401, 'session-token-invalid', 'The session token is invalid');
    }
  }

  function revoke(session: Session, reason: 'LOGOUT' | 'ADMIN' | 'SUPERSEDED'): void {
    if (session.state !== 'ACTIVE') {
      return;
    }
    session.state = 'REVOKED';
    session.revocationReason = reason;
    append(session.id, 'SESSION_REVOKED', { reason });
  }

  // ---------------------------------------------------------------------------------------------
  // HTTP plumbing
  // ---------------------------------------------------------------------------------------------

  function headerOf(req: IncomingMessage, name: string): string | undefined {
    const value = req.headers[name];
    return Array.isArray(value) ? value[0] : value;
  }

  function readBody(
    req: IncomingMessage,
  ): Promise<{ raw: string; json: unknown; readable: boolean }> {
    return new Promise((resolve, reject) => {
      const chunks: Buffer[] = [];
      let size = 0;
      req.on('data', (chunk: Buffer) => {
        size += chunk.length;
        if (size > MAX_BODY_BYTES) {
          reject(new Problem(400, 'malformed-request-body', 'The request body is too large'));
          req.destroy();
          return;
        }
        chunks.push(chunk);
      });
      req.on('end', () => {
        const raw = Buffer.concat(chunks).toString('utf8');
        if (raw.trim() === '') {
          resolve({ raw, json: undefined, readable: false });
          return;
        }
        try {
          resolve({ raw, json: JSON.parse(raw) as unknown, readable: true });
        } catch {
          resolve({ raw, json: undefined, readable: false });
        }
      });
      req.on('error', reject);
    });
  }

  function sendJson(
    res: ServerResponse,
    status: number,
    body: unknown,
    extra: Record<string, string> = {},
  ): void {
    const payload = JSON.stringify(body);
    res.writeHead(status, {
      'Content-Type': 'application/json',
      'Content-Length': Buffer.byteLength(payload),
      'Cache-Control': 'no-store',
      ...extra,
    });
    res.end(payload);
  }

  function sendEmpty(res: ServerResponse, status: number): void {
    res.writeHead(status, { 'Cache-Control': 'no-store' });
    res.end();
  }

  async function route(req: IncomingMessage, res: ServerResponse, url: URL): Promise<void> {
    const method = req.method ?? 'GET';
    const path = url.pathname;

    if (options.control !== false && path.startsWith('/__mock/')) {
      await control(req, res, method, path);
      return;
    }

    // The gateway answers before the backend sees the request, so this comes first.
    if (
      isGatewayState(mode) &&
      (path.startsWith(`${BASE}/public/assessment/`) ||
        path.startsWith(`${BASE}/assessment/sessions/`) ||
        path.startsWith(`${BASE}/assessment/git/`))
    ) {
      await gatewayFailure(req, res, mode);
      return;
    }

    // CONTRACT ONLY: the whole public family answers `assessment-disabled` while that mode is on.
    if (
      mode.kind === 'assessment-disabled' &&
      (path.startsWith(`${BASE}/public/`) ||
        path.startsWith(`${BASE}/assessment/attempts/`) ||
        path.startsWith(`${BASE}/assessment/sessions/`) ||
        path.startsWith(`${BASE}/assessment/git/`))
    ) {
      throw new Problem(503, 'assessment-disabled', 'Assessments are disabled', mode.retryAfterSec);
    }

    // Connectivity check of the app (DSK-002): the backend answers its public ping.
    if (path === `${BASE}/public/ping` && method === 'GET') {
      sendJson(res, 200, { status: 'ok' });
      return;
    }

    // The consent text the app pins and shows before the student accepts (DSK-004).
    if (path === `${BASE}/public/assessment/consent/current` && method === 'GET') {
      sendJson(res, 200, consentDocumentToWire());
      return;
    }

    const codesRoute = new RegExp(`^${BASE}/assessment/attempts/([^/]+)/pairing-codes$`).exec(path);
    if (codesRoute?.[1] !== undefined && method === 'POST') {
      sendJson(res, 201, pairingCodeResponseToWire(issueCode(decodeURIComponent(codesRoute[1]))));
      return;
    }

    if (path === `${BASE}/public/assessment/sessions` && method === 'POST') {
      const { json } = await readBody(req);
      const answer = exchange(req, exchangeRequestFromWire(json));
      if (await dropAfterEffect(req, res)) {
        return;
      }
      // The SQL fields travel only for an SQL attempt, like Practical's NON_NULL `exercise_kind` / `answer_path`.
      sendJson(res, 201, {
        ...exchangeResponseToWire(answer as unknown as ExchangeResponse),
        // MOCK_AI_BUDGET=used/max (e.g. 1/5, or 3 for unlimited) tries the robot wear and the chat ring by hand.
        ...(mockAiBudget(process.env['MOCK_AI_BUDGET']) === undefined
          ? {}
          : { ai_budget: mockAiBudget(process.env['MOCK_AI_BUDGET']) }),
        ...(options.stack === 'sql' ? { exercise_kind: 'SQL', answer_path: SQL_ANSWER_PATH } : {}),
      });
      return;
    }

    const sqlRoute = new RegExp(`^${BASE}/assessment/attempts/([^/]+)/sql(/run|/cancel)?$`).exec(
      path,
    );
    if (options.stack === 'sql' && sqlRoute?.[1] !== undefined) {
      const attemptId = decodeURIComponent(sqlRoute[1]);
      const session = submitPrincipal(req);
      requireContract(headerOf(req, CONTRACT_HEADER));
      const attempt = attempts.get(attemptId);
      if (session.attemptId !== attemptId || attempt === undefined) {
        throw new Problem(403, 'access-denied', 'Access denied');
      }
      if (sqlRoute[2] === undefined && method === 'GET') {
        sendJson(
          res,
          200,
          sqlAttemptView({
            attemptId,
            submitted: attempt.state === 'SUBMITTED',
            deadline: new Date(attempt.deadlineMs).toISOString(),
            submittedAt:
              attempt.freeze === undefined
                ? null
                : new Date(attempt.freeze.frozenAtMs).toISOString(),
          }),
        );
        return;
      }
      if (sqlRoute[2] === '/run' && method === 'POST') {
        const { json } = await readBody(req);
        sendJson(res, 200, sqlRunResult(isRecord(json) ? json['sql'] : undefined));
        return;
      }
      if (sqlRoute[2] === '/cancel' && method === 'POST') {
        req.resume();
        res.writeHead(204);
        res.end();
        return;
      }
    }

    const submitRoute = new RegExp(`^${BASE}/assessment/attempts/([^/]+)/submit$`).exec(path);
    if (submitRoute?.[1] !== undefined && method === 'POST') {
      const { json } = await readBody(req);
      const answer = submit(req, decodeURIComponent(submitRoute[1]), json);
      if (await dropAfterEffect(req, res)) {
        return;
      }
      sendJson(res, 200, submitResponseToWire(answer));
      return;
    }

    const sessionRoute = new RegExp(`^${BASE}/public/assessment/sessions/([^/]+)/(.+)$`).exec(path);
    if (sessionRoute?.[1] !== undefined && sessionRoute[2] !== undefined) {
      if (sessionRoute[2] !== 'token/refresh' && sessionRoute[2] !== 'logout') {
        throw new Problem(404, 'not-found', 'No such public assessment route in the mock');
      }
      await sessionRouteHandler(req, res, method, url, sessionRoute[1], sessionRoute[2]);
      return;
    }

    const privateSessionRoute = new RegExp(`^${BASE}/assessment/sessions/([^/]+)/(.+)$`).exec(path);
    if (privateSessionRoute?.[1] !== undefined && privateSessionRoute[2] !== undefined) {
      await sessionRouteHandler(
        req,
        res,
        method,
        url,
        privateSessionRoute[1],
        privateSessionRoute[2],
      );
      return;
    }

    if (path === authoringLaunchPath() && method === 'POST') {
      const { json } = await readBody(req);
      sendJson(
        res,
        201,
        authoringLaunchResponseToWire(authoringLaunch(req, authoringLaunchRequestFromWire(json))),
      );
      return;
    }

    if (path === createChallengePath() && method === 'POST') {
      const body = await readBody(req);
      sendJson(
        res,
        201,
        createChallengeResponseToWire(
          createChallenge(req, { ...body, json: createChallengeRequestFromWire(body.json) }),
        ),
      );
      return;
    }

    const syncRoute = new RegExp(`^${createChallengePath()}/([^/]+)/template/sync$`).exec(path);
    if (syncRoute?.[1] !== undefined && method === 'POST') {
      const challengeId = decodeURIComponent(syncRoute[1]);
      const body = await readBody(req);
      sendJson(
        res,
        200,
        templateSyncResponseToWire(
          syncTemplate(req, challengeId, {
            ...body,
            json: templateSyncRequestFromWire(body.json),
          }),
        ),
      );
      return;
    }

    const gitRoute = new RegExp(
      `^${BASE}/assessment/git/([^/]+)/repo\\.git/(info/refs|git-upload-pack|git-receive-pack)$`,
    ).exec(path);
    if (gitRoute?.[1] !== undefined && gitRoute[2] !== undefined) {
      await gitProxy(req, res, method, decodeURIComponent(gitRoute[1]), gitRoute[2], url.search);
      return;
    }

    throw new Problem(404, 'not-found', 'No such route in the mock');
  }

  /**
   * The Git smart HTTP proxy of the attempt (CONTRACT C3). The Bearer filter comes first, like in the
   * backend; then the state of the attempt repository decides: `workspace-provisioning` answers 503 +
   * Retry-After, `workspace-failed` 409, `workspace-ready` serves `info/refs`. Without one of those
   * modes the route is not implemented, as before.
   */
  async function gitProxy(
    req: IncomingMessage,
    res: ServerResponse,
    method: string,
    sessionId: string,
    operation: string,
    query: string,
  ): Promise<void> {
    const session = authenticate(req, sessionId, 'GIT');
    if (
      gitBackend !== undefined &&
      mode.kind !== 'workspace-provisioning' &&
      mode.kind !== 'workspace-failed'
    ) {
      await gitBackend.serve(req, res, session.attemptId, operation, query);
      return;
    }
    req.resume();
    switch (mode.kind) {
      case 'workspace-provisioning': {
        const retryAfterSec = mode.retryAfterSec;
        if (mode.remaining !== undefined) {
          mode.remaining -= 1;
          if (mode.remaining <= 0) {
            mode = { kind: 'workspace-ready' };
          }
        }
        throw new Problem(
          503,
          'workspace-provisioning',
          'The attempt repository is still being prepared',
          retryAfterSec,
        );
      }
      case 'workspace-failed':
        throw new Problem(409, 'workspace-failed', 'The attempt repository could not be prepared');
      case 'workspace-ready':
        if (method === 'GET' && operation === 'info/refs') {
          res.writeHead(200, {
            'Content-Type': 'application/x-git-upload-pack-advertisement',
            'Content-Length': Buffer.byteLength(GIT_UPLOAD_PACK_ADVERTISEMENT),
            'Cache-Control': 'no-store',
          });
          res.end(GIT_UPLOAD_PACK_ADVERTISEMENT);
          return;
        }
        throw new Problem(501, 'not-implemented', 'Only info/refs is part of the git proxy mock');
      default:
        throw new Problem(501, 'not-implemented', 'This route is not part of the pairing mock');
    }
  }

  function isGatewayState(value: Mode): value is Extract<Mode, { kind: GatewayMode }> {
    return isGatewayMode(value.kind);
  }

  /** One request answered the way the gateway (or nginx) would; counts against `times`. */
  async function gatewayFailure(
    req: IncomingMessage,
    res: ServerResponse,
    active: Extract<Mode, { kind: GatewayMode }>,
  ): Promise<void> {
    if (active.remaining !== undefined) {
      active.remaining -= 1;
      if (active.remaining <= 0) {
        mode = { kind: 'normal' };
      }
    }
    // A proxy does not read the body of what it refuses.
    req.resume();
    const headers = { Date: new Date(now()).toUTCString() };
    const html = (status: number, title: string): void => {
      const payload = NGINX_HTML(title);
      res.writeHead(status, {
        'Content-Type': 'text/html',
        'Content-Length': Buffer.byteLength(payload),
        Connection: 'close',
        ...headers,
      });
      res.end(payload);
    };
    switch (active.kind) {
      case 'gateway-429':
        writeProblem(
          res,
          new Problem(429, 'too-many-attempts', 'Too many attempts', active.retryAfterSec),
          now(),
          headers,
        );
        return;
      case 'gateway-503':
        writeProblem(
          res,
          new Problem(503, 'service-unavailable', 'Service unavailable', active.retryAfterSec),
          now(),
          headers,
        );
        return;
      case 'gateway-404':
        writeProblem(res, new Problem(404, 'route-not-found', 'Route not found'), now(), headers);
        return;
      case 'nginx-413':
        html(413, '413 Request Entity Too Large');
        return;
      case 'gateway-502-html':
        html(502, '502 Bad Gateway');
        return;
      case 'gateway-timeout':
        // Hold the request: the client gives up first. If it does not, the real gateway timeout
        // (503 service-unavailable) is what it would get.
        await new Promise<void>((resolve) => {
          const timer = setTimeout(resolve, active.holdMs);
          timer.unref();
          res.once('close', () => {
            clearTimeout(timer);
            resolve();
          });
        });
        if (!res.destroyed && !res.writableEnded && !res.headersSent) {
          writeProblem(
            res,
            new Problem(503, 'service-unavailable', 'Service unavailable', active.retryAfterSec),
            now(),
            headers,
          );
        }
        return;
    }
  }

  /**
   * `drop-after-effect`: called AFTER an exchange or a renewal changed the server state. Takes the
   * answer away from the client, like a connection that dies on the way back: `close` destroys the
   * socket, `delay` holds the answer past the client timeout (and delivers it if the client is
   * still there after `holdMs`). Returns true when the answer was NOT delivered. A dropped request
   * is logged with status 0.
   */
  async function dropAfterEffect(req: IncomingMessage, res: ServerResponse): Promise<boolean> {
    if (mode.kind !== 'drop-after-effect') {
      return false;
    }
    const active = mode;
    if (active.remaining !== undefined) {
      active.remaining -= 1;
      if (active.remaining <= 0) {
        mode = { kind: 'normal' };
      }
    }
    const dropped = (): void => {
      requestLog.push({
        method: req.method ?? '',
        path: new URL(req.url ?? '/', 'http://localhost').pathname,
        status: 0,
      });
    };
    if (active.how === 'close') {
      dropped();
      req.socket.destroy();
      return true;
    }
    await new Promise<void>((resolve) => {
      const timer = setTimeout(resolve, active.holdMs);
      timer.unref();
      res.once('close', () => {
        clearTimeout(timer);
        resolve();
      });
    });
    if (res.destroyed) {
      dropped();
      return true;
    }
    return false;
  }

  async function sessionRouteHandler(
    req: IncomingMessage,
    res: ServerResponse,
    method: string,
    url: URL,
    sessionId: string,
    rest: string,
  ): Promise<void> {
    const scope = rest.startsWith('batches')
      ? 'INGEST'
      : rest.startsWith('ai/')
        ? 'AI'
        : rest.startsWith('git/')
          ? 'GIT'
          : rest === 'dev/ping'
            ? (url.searchParams.get('scope') ?? undefined)
            : undefined;
    const publicSessionOperation = rest === 'token/refresh' || rest === 'logout';
    const session = publicSessionOperation
      ? sessions.get(sessionId)
      : authenticate(req, sessionId, scope);
    if (session === undefined) {
      throw new Problem(401, 'session-token-invalid', 'The session does not exist');
    }

    if (rest === 'token/refresh' && method === 'POST') {
      assertRefreshable(session);
      const { json } = await readBody(req);
      const answer = refresh(req, session, refreshRequestFromWire(json));
      if (await dropAfterEffect(req, res)) {
        return;
      }
      sendJson(res, 200, refreshResponseToWire(answer as unknown as RefreshResponse));
      return;
    }
    if (rest === 'logout' && method === 'POST') {
      const { json } = await readBody(req);
      const request = refreshRequestFromWire(json);
      requireContract(headerOf(req, CONTRACT_HEADER));
      if (
        !isRecord(request) ||
        typeof request['signedAt'] !== 'string' ||
        typeof request['signature'] !== 'string'
      ) {
        throw new Problem(400, 'validation-error', 'signed_at and signature are required');
      }
      const signedAt = request['signedAt'];
      const signature = request['signature'];
      const signedMs = Date.parse(signedAt);
      if (
        !INSTANT.test(signedAt) ||
        Number.isNaN(signedMs) ||
        Math.abs(now() - signedMs) > maxSkewMs ||
        (session.lastRefreshSignedAtMs !== undefined &&
          signedMs <= session.lastRefreshSignedAtMs) ||
        !verifyEd25519(session.publicKey, `${LOGOUT_PREFIX}${session.id}\n${signedAt}`, signature)
      ) {
        throw new Problem(401, 'signature-invalid', 'The logout signature is not valid');
      }
      session.lastRefreshSignedAtMs = signedMs;
      revoke(session, 'LOGOUT');
      sendEmpty(res, 204);
      return;
    }
    if (rest === 'robot-skins' && method === 'GET') {
      sendJson(res, 200, {
        equipped: robotSkins.equipped,
        owned: robotSkins.owned,
        default: 'ROBOT_SKIN_BLUE',
      });
      return;
    }
    if (rest === 'robot-skin' && method === 'PUT') {
      const { json } = await readBody(req);
      const skin = isRecord(json) ? json['skin_id'] : undefined;
      if (!isMockRobotSkin(skin)) {
        throw new Problem(400, 'validation-error', 'skin_id is not a known robot skin', undefined, {
          code: 'robot-skin-unknown',
        });
      }
      if (!mayWear(robotSkins, skin)) {
        throw new Problem(
          403,
          'robot-skin-not-owned',
          'The student does not own this skin',
          undefined,
          {
            code: 'robot-skin-not-owned',
          },
        );
      }
      robotSkins.equipped = skin;
      sendJson(res, 200, { equipped: skin });
      return;
    }
    if (rest === 'git/challenge' && method === 'POST' && gitBackend !== undefined) {
      req.resume();
      sendJson(res, 200, {
        challenge_id: randomUUID(),
        challenge: `tpi-git-proof\n${randomUUID()}`,
        expires_at: new Date(now() + 60_000).toISOString(),
      });
      return;
    }
    if (rest === 'dev/ping' && method === 'GET') {
      sendJson(res, 200, {
        sessionId: session.id,
        attemptId: session.attemptId,
        studentId: session.studentId,
        scopes: session.scopes,
      });
      return;
    }
    if (rest === 'batches' && method === 'POST') {
      const { json } = await readBody(req);
      requireContract(headerOf(req, CONTRACT_HEADER));
      sendJson(res, 200, ingestBatch(session, json));
      return;
    }
    throw new Problem(501, 'not-implemented', 'This route is not part of the pairing mock');
  }

  // ---------------------------------------------------------------------------------------------
  // Control endpoints (dev only)
  // ---------------------------------------------------------------------------------------------

  async function control(
    req: IncomingMessage,
    res: ServerResponse,
    method: string,
    path: string,
  ): Promise<void> {
    const body = method === 'POST' ? (await readBody(req)).json : undefined;
    const input = isRecord(body) ? body : {};

    if (path === '/__mock/pairing-code' && method === 'POST') {
      const attemptId =
        typeof input['attemptId'] === 'string' ? input['attemptId'] : DEFAULT_ATTEMPT_ID;
      sendJson(res, 201, issueCode(attemptId));
      return;
    }

    if (path === '/__mock/authoring-code' && method === 'POST') {
      sendJson(res, 201, issueAuthoringCode());
      return;
    }

    if (path === '/__mock/mode' && method === 'POST') {
      mode = parseMode(input);
      applyOneShot(input);
      sendJson(res, 200, { mode: mode.kind });
      return;
    }

    if (path === '/__mock/supersede' && method === 'POST') {
      const attemptId =
        typeof input['attemptId'] === 'string' ? input['attemptId'] : DEFAULT_ATTEMPT_ID;
      let count = 0;
      for (const session of sessions.values()) {
        if (session.attemptId === attemptId && session.state === 'ACTIVE') {
          append(session.id, 'SESSION_SUPERSEDED', { previousSessionId: session.id });
          revoke(session, 'SUPERSEDED');
          count += 1;
        }
      }
      sendJson(res, 200, { superseded: count });
      return;
    }

    if (path === '/__mock/clock' && method === 'POST') {
      const offset = input['offsetMs'];
      if (typeof offset !== 'number' || !Number.isFinite(offset)) {
        throw new Problem(400, 'validation-error', 'offsetMs must be a number');
      }
      clockOffsetMs = offset;
      sendJson(res, 200, { offsetMs: clockOffsetMs });
      return;
    }

    if (path === '/__mock/attempt' && method === 'POST') {
      const id = typeof input['attemptId'] === 'string' ? input['attemptId'] : DEFAULT_ATTEMPT_ID;
      const attempt = attempts.get(id) ?? {
        id,
        studentId: 'student-1',
        state: 'IN_PROGRESS' as const,
        eligible: true,
        deadlineMs: now() + 2 * 3_600_000,
        hasCommit: true,
      };
      if (input['state'] === 'SUBMITTED' || input['state'] === 'IN_PROGRESS') {
        attempt.state = input['state'];
      }
      if (typeof input['eligible'] === 'boolean') {
        attempt.eligible = input['eligible'];
      }
      if (typeof input['hasCommit'] === 'boolean') {
        attempt.hasCommit = input['hasCommit'];
      }
      if (typeof input['deadlineInMs'] === 'number') {
        attempt.deadlineMs = now() + input['deadlineInMs'];
      }
      if (typeof input['aiPolicy'] === 'string') {
        attempt.aiPolicy = input['aiPolicy'];
      }
      attempts.set(id, attempt);
      sendJson(res, 200, attempt);
      return;
    }

    if (path === '/__mock/reset' && method === 'POST') {
      for (const map of [attempts, codes, liveCodeOfAttempt, issuedAt, sessions, hits, telemetry]) {
        map.clear();
      }
      authoringCodes.clear();
      motorSeq = 0;
      storedChallenges.clear();
      eventLog.length = 0;
      requestLog.length = 0;
      mode = { kind: 'normal' };
      clockOffsetMs = 0;
      seed();
      sendJson(res, 200, { reset: true });
      return;
    }

    if (path === '/__mock/state' && method === 'GET') {
      sendJson(res, 200, {
        mode: mode.kind,
        clockOffsetMs,
        serverTime: new Date(now()).toISOString(),
        sessions: [...sessions.values()].map((s) => ({
          sessionId: s.id,
          attemptId: s.attemptId,
          state: s.state,
          keyId: s.keyId,
          installId: s.installId,
          tokenExpiresAt: new Date(s.tokenExpiresAtMs).toISOString(),
          lastRefreshSignedAt:
            s.lastRefreshSignedAtMs === undefined
              ? null
              : new Date(s.lastRefreshSignedAtMs).toISOString(),
        })),
        events: eventLog,
        challenges: [...storedChallenges.values()].map((c) => ({
          id: c.id,
          courseId: c.courseId,
          title: c.title,
          files: c.files.size,
          commits: c.commits.map((commit) => commit.commitSha),
        })),
      });
      return;
    }

    throw new Problem(404, 'not-found', 'No such control endpoint');
  }

  /**
   * `{mode: 'rate-limited', retryAfterSec, times?}`, `{mode: 'assessment-disabled'}` and
   * `{mode: 'app-version-unsupported'}` stay on until reset with `{mode: 'normal'}`. The gateway
   * modes (`gateway-429`, `gateway-503`, `gateway-404`, `gateway-timeout`, `nginx-413`,
   * `gateway-502-html`) take `retryAfterSec?`, `holdMs?` and `times?` and apply to every public
   * assessment route; with `times` they switch back to normal by themselves, to show recovery.
   * `{mode: 'drop-after-effect', drop?: 'close' | 'delay', holdMs?, times?}` applies an exchange or a
   * renewal and then loses the answer (connection closed, or held past the client timeout), the
   * lost-response case; with `times` it goes back to normal by itself.
   * The git proxy modes `workspace-provisioning` (`retryAfterSec?`, `times?`: that many 503 answers, then
   * `workspace-ready`), `workspace-failed` (409) and `workspace-ready` apply to
   * `assessment/git/{session}/repo.git/*` only.
   * `session-revoked` and `session-expired` are one-shot: they end the live sessions right now.
   */
  function parseMode(input: Record<string, unknown>): Mode {
    const requested = input['mode'];
    switch (requested) {
      case 'normal':
      case 'session-revoked':
      case 'session-expired':
        return { kind: 'normal' };
      case 'rate-limited':
        return {
          kind: 'rate-limited',
          retryAfterSec: typeof input['retryAfterSec'] === 'number' ? input['retryAfterSec'] : 5,
          remaining: typeof input['times'] === 'number' ? input['times'] : undefined,
        };
      case 'assessment-disabled':
        return {
          kind: 'assessment-disabled',
          retryAfterSec:
            typeof input['retryAfterSec'] === 'number' ? input['retryAfterSec'] : undefined,
        };
      case 'app-version-unsupported':
        return { kind: 'app-version-unsupported' };
      case 'workspace-provisioning': {
        const times = input['times'];
        return {
          kind: 'workspace-provisioning',
          retryAfterSec:
            typeof input['retryAfterSec'] === 'number'
              ? input['retryAfterSec']
              : DEFAULT_WORKSPACE_RETRY_AFTER_SEC,
          remaining: typeof times === 'number' && times > 0 ? times : undefined,
        };
      }
      case 'workspace-failed':
        return { kind: 'workspace-failed' };
      case 'workspace-ready':
        return { kind: 'workspace-ready' };
      case 'drop-after-effect': {
        const drop = input['drop'];
        if (drop !== undefined && drop !== 'close' && drop !== 'delay') {
          throw new Problem(400, 'validation-error', 'drop must be close or delay');
        }
        const times = input['times'];
        return {
          kind: 'drop-after-effect',
          how: drop === 'delay' ? 'delay' : 'close',
          holdMs: typeof input['holdMs'] === 'number' ? input['holdMs'] : DEFAULT_GATEWAY_HOLD_MS,
          remaining: typeof times === 'number' && times > 0 ? times : undefined,
        };
      }
      default:
        if (isGatewayMode(requested)) {
          const times = input['times'];
          return {
            kind: requested,
            retryAfterSec:
              typeof input['retryAfterSec'] === 'number'
                ? input['retryAfterSec']
                : DEFAULT_GATEWAY_RETRY_AFTER_SEC,
            holdMs: typeof input['holdMs'] === 'number' ? input['holdMs'] : DEFAULT_GATEWAY_HOLD_MS,
            remaining: typeof times === 'number' && times > 0 ? times : undefined,
          };
        }
        throw new Problem(400, 'validation-error', 'Unknown mode');
    }
  }

  function applyOneShot(input: Record<string, unknown>): void {
    const requested = input['mode'];
    for (const session of sessions.values()) {
      if (session.state !== 'ACTIVE') {
        continue;
      }
      if (requested === 'session-revoked') {
        revoke(session, 'ADMIN');
      } else if (requested === 'session-expired') {
        session.state = 'EXPIRED';
      }
    }
  }

  // ---------------------------------------------------------------------------------------------

  const server: Server = createServer((req, res) => {
    const url = new URL(req.url ?? '/', 'http://localhost');
    // The `Date` header carries the SERVER clock, which the mock can skew for tests.
    res.sendDate = false;
    res.setHeader('Date', new Date(now()).toUTCString());
    res.on('finish', () => {
      requestLog.push({ method: req.method ?? '', path: url.pathname, status: res.statusCode });
      log(`${req.method ?? ''} ${url.pathname} -> ${res.statusCode}`);
    });
    route(req, res, url).catch((error: unknown) => {
      if (res.headersSent) {
        res.end();
        return;
      }
      if (error instanceof Problem) {
        writeProblem(res, error, now(), { Date: new Date(now()).toUTCString() });
        return;
      }
      log(`mock failure: ${error instanceof Error ? error.name : 'unknown'}`);
      writeProblem(res, new Problem(503, 'assessment-not-configured', 'The mock failed'), now());
    });
  });

  return {
    baseUrl: () => baseUrl,
    listen: () =>
      new Promise((resolve, reject) => {
        server.once('error', reject);
        server.listen(options.port ?? 8089, options.host ?? '127.0.0.1', () => {
          const address = server.address() as AddressInfo;
          baseUrl = `http://${options.host ?? '127.0.0.1'}:${address.port}`;
          resolve();
        });
      }),
    close: () =>
      new Promise((resolve) => {
        server.closeAllConnections();
        server.close(() => {
          resolve();
        });
      }),
    issuePairingCode: (attemptId = DEFAULT_ATTEMPT_ID) => issueCode(attemptId),
    issueAuthoringCode,
    challenges: () =>
      [...storedChallenges.values()].map((c) => ({
        id: c.id,
        courseId: c.courseId,
        title: c.title,
        files: [...c.files.entries()].map(([path, content]) => ({ path, content })),
        commits: [...c.commits],
      })),
    requests: () => requestLog,
    events: () => eventLog,
  };
}
