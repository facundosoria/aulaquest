/**
 * Review package of one practical-challenge attempt (teacher A+F review).
 *
 * Wire contract: `GET /api/practical-challenge/attempts/{attemptId}/review-package`, plus the
 * review-session issue and exchange routes of the same module.
 *
 * The practical-challenge API travels snake_case. The shared case-converter interceptor turns it
 * into camelCase before this layer, so the parser accepts both spellings: it keeps working when a
 * spec or a mock bypasses the interceptor.
 *
 * Every section is optional and independent:
 * - `null` means the backend did not send that section, so the section renders no tab for it;
 * - an empty array (or a section object with empty values) means it sent the section with nothing
 *   in it, and the section says so inside that tab.
 *
 * Unknown fields are dropped, never rendered: the SQL section in particular only keeps the answer
 * script, the schema and the visible tables, so a reference query or a hidden dataset the backend
 * may send never reaches the screen.
 */

import { EvaluationStatus, EvaluationVerdict } from './practical-challenges.models';

/** How the teacher reviews the submission of this challenge. */
export const ATTEMPT_REVIEW_MODES = [
  'PREVIEW_FRONT',
  'PREVIEW_BACK',
  'TESTS_ONLY',
  'SQL_REVIEW',
  'STATIC_ONLY',
] as const;

export type AttemptReviewMode = (typeof ATTEMPT_REVIEW_MODES)[number];

/** Whether a value is one of the review modes the UI can label. */
export function isAttemptReviewMode(value: unknown): value is AttemptReviewMode {
  return typeof value === 'string' && (ATTEMPT_REVIEW_MODES as readonly string[]).includes(value);
}

/**
 * Review modes that can run the frozen submission in the desktop app. The other modes are read
 * only, so the section offers no execution for them.
 */
export const PREVIEW_REVIEW_MODES: readonly AttemptReviewMode[] = ['PREVIEW_FRONT', 'PREVIEW_BACK'];

/** Most changed files the section lists; the rest is reported as truncated. */
export const MAX_REVIEW_FILES = 200;

/** Most characters of the unified diff the section renders. */
export const MAX_REVIEW_DIFF_CHARS = 60_000;

/** Status of one changed file, as Practical reports it in a submission diff. */
export type AttemptReviewFileStatus = 'ADDED' | 'MODIFIED' | 'REMOVED' | 'RENAMED' | 'UNKNOWN';

/** One changed file of the submission. */
export interface AttemptReviewFile {
  readonly path: string;
  readonly status: AttemptReviewFileStatus;
  readonly additions: number | null;
  readonly deletions: number | null;
}

/** Bounded unified diff of the submission. */
export interface AttemptReviewDiff {
  /** Unified diff text, already cut to {@link MAX_REVIEW_DIFF_CHARS}. */
  readonly unified: string;
  /** The backend cut the diff, or this layer did: the view says the diff is partial. */
  readonly truncated: boolean;
}

/** Summary of the tests the backend ran on the submission. The section never executes them. */
export interface AttemptReviewTests {
  readonly total: number | null;
  readonly passed: number | null;
  readonly failed: number | null;
  readonly skipped: number | null;
}

/** Correction associated with the submission, in the vocabulary of the grading engine. */
export interface AttemptReviewCorrection {
  readonly status: EvaluationStatus | null;
  readonly verdict: EvaluationVerdict | null;
  /** Overall grade, 0-100, or null while the correction has none. */
  readonly quality: number | null;
  /** Feedback lines, empty when the correction has none. */
  readonly feedback: readonly string[];
}

/** One table the SQL challenge shows to the student. */
export interface AttemptReviewSqlTable {
  readonly name: string;
  readonly columns: readonly string[];
}

/**
 * Dataset the student already saw in an SQL exercise. Only the visible dataset is kept; the
 * parser drops any hidden one. `seed` may be absent when the backend only identifies it.
 */
export interface AttemptReviewSqlDataset {
  readonly id: string | null;
  readonly seed: string | null;
}

/**
 * Read-only SQL answer of the submission. It never carries the reference query, the verification
 * query or the hidden datasets: those fields are dropped by the parser.
 */
export interface AttemptReviewSql {
  readonly answerScript: string | null;
  readonly schema: string | null;
  readonly visibleTables: readonly AttemptReviewSqlTable[];
  /** Visible dataset of the exercise, or null when the backend did not send one. */
  readonly visibleDataset: AttemptReviewSqlDataset | null;
}

/** Review package of one attempt, in the camelCase shape this layer consumes. */
export interface AttemptReviewPackage {
  attemptId: string;
  studentId: string;
  studentName: string | null;
  studentNumber: string | null;
  /** Null when the backend does not report it; the page falls back to the attempt row. */
  attemptNumber: number | null;
  challengeId: string;
  challengeTitle: string | null;
  /** Frozen commit of the submission, or null when the attempt closed without a delivery. */
  submittedSha: string | null;
  /** ISO-8601 instant of the submission. */
  submittedAt: string | null;
  /** Null when the backend sends a mode this version does not know. */
  reviewMode: AttemptReviewMode | null;
  /** The delivered snapshot is archived and this section can show it. */
  archiveAvailable: boolean;
  /** A correction is associated with the attempt and this section shows it. */
  correctionAvailable: boolean;
  /** Changed files, or null when the backend did not send the section. */
  files: readonly AttemptReviewFile[] | null;
  /** The backend sent the section and the submission has more files than the section lists. */
  filesTruncated: boolean;
  /** Bounded unified diff, or null when the backend did not send the section. */
  diff: AttemptReviewDiff | null;
  /** Test summary, or null when the backend did not send the section. */
  tests: AttemptReviewTests | null;
  /** Correction, or null when the backend did not send the section. */
  correction: AttemptReviewCorrection | null;
  /** SQL answer, or null when the backend did not send the section. */
  sql: AttemptReviewSql | null;
}

/**
 * The only deep link this frontend hands to the operating system: the review host of the desktop
 * assessment app, with a canonical code. A backend that sends `javascript:` or any other scheme is
 * refused here, so the explicit link can never run script in the page.
 */
const REVIEW_LAUNCH_URI =
  /^tpi-assessment:\/\/review\?code=[A-Za-z0-9]{4}-[A-Za-z0-9]{4}(?:&ticket=[A-Za-z0-9._~-]+)?$/;

/** Whether a value is the review deep link of the desktop app. */
export function isReviewLaunchUri(value: string): boolean {
  return REVIEW_LAUNCH_URI.test(value.trim());
}

/**
 * One-time code that opens a reviewed attempt in the desktop assessment app (Docker Desktop).
 * Mirrors the pairing contract: the code is valid for a few minutes and can be exchanged once.
 */
export interface AttemptReviewSession {
  /** The code shown to the teacher, `XXXX-XXXX`. */
  readonly code: string;
  /** ISO-8601 instant after which the code no longer works. */
  readonly expiresAt: string;
  /** Ready-made `tpi-assessment://review?code=...&ticket=...` link for an installed app. */
  readonly launchUri: string;
  /**
   * Signed ticket the exchange requires. The link carries it, and the one-line launcher asks for it
   * on the terminal; null when the backend does not send it.
   */
  readonly ticket: string | null;
  /**
   * Teacher-authenticated archive (ZIP) of the frozen submission, when the backend can pack it.
   * Null hides the download link instead of hardcoding a URL in the frontend.
   */
  readonly downloadUrl: string | null;
  /**
   * One-line PowerShell command that starts the desktop app in reviewer mode with this code, when
   * the backend publishes the launch script. Null hides the command instead of hardcoding a host.
   */
  readonly windowsLaunchCommand: string | null;
  /** One-line `curl | sh` equivalent for Linux and macOS, when the backend publishes it. */
  readonly unixLaunchCommand: string | null;
}

/** Raw body of the endpoint: snake_case on the wire, camelCase after the case converter. */
interface AttemptReviewPackageWire {
  attempt_id?: unknown;
  attemptId?: unknown;
  student_id?: unknown;
  studentId?: unknown;
  student_name?: unknown;
  studentName?: unknown;
  student_number?: unknown;
  studentNumber?: unknown;
  attempt_number?: unknown;
  attemptNumber?: unknown;
  challenge_id?: unknown;
  challengeId?: unknown;
  challenge_title?: unknown;
  challengeTitle?: unknown;
  submitted_sha?: unknown;
  submittedSha?: unknown;
  submitted_at?: unknown;
  submittedAt?: unknown;
  review_mode?: unknown;
  reviewMode?: unknown;
  archive_available?: unknown;
  archiveAvailable?: unknown;
  correction_available?: unknown;
  correctionAvailable?: unknown;
  files?: unknown;
  files_truncated?: unknown;
  filesTruncated?: unknown;
  diff?: unknown;
  tests?: unknown;
  correction?: unknown;
  sql?: unknown;
}

/** Lifecycle of the desktop review token, without the token itself. */
export interface AttemptReviewSessionStatus {
  readonly active: boolean;
  /** When the token expires; null when there is no live desktop review. */
  readonly expiresAt: string | null;
  /** When the last-minutes extension window opens. */
  readonly extendableAt: string | null;
  /** Whether one extension is allowed now. */
  readonly canExtend: boolean;
  /** Absolute cap of the session. */
  readonly maxExpiresAt: string | null;
}

/** Raw body of the review-session status endpoint, in both spellings. */
interface AttemptReviewSessionStatusWire {
  active?: unknown;
  expires_at?: unknown;
  expiresAt?: unknown;
  extendable_at?: unknown;
  extendableAt?: unknown;
  can_extend?: unknown;
  canExtend?: unknown;
  max_expires_at?: unknown;
  maxExpiresAt?: unknown;
}

/** Raw body of the review-session endpoint, in both spellings. */
interface AttemptReviewSessionWire {
  code?: unknown;
  expires_at?: unknown;
  expiresAt?: unknown;
  launch_uri?: unknown;
  launchUri?: unknown;
  review_ticket?: unknown;
  reviewTicket?: unknown;
  download_url?: unknown;
  downloadUrl?: unknown;
  windows_launch_command?: unknown;
  windowsLaunchCommand?: unknown;
  unix_launch_command?: unknown;
  unixLaunchCommand?: unknown;
}

function textOf(value: unknown): string | null {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  return trimmed === '' ? null : trimmed;
}

function numberOf(value: unknown): number | null {
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

function flagOf(value: unknown): boolean {
  return value === true;
}

function recordOf(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

/** Text lines of a feedback field: an array of strings, or one string with line breaks. */
function textLinesOf(value: unknown): string[] {
  const raw = Array.isArray(value) ? value : typeof value === 'string' ? value.split('\n') : [];
  return raw
    .map(line => (typeof line === 'string' ? line.trim() : ''))
    .filter((line): line is string => line !== '');
}

const FILE_STATUSES: Readonly<Record<string, AttemptReviewFileStatus>> = {
  A: 'ADDED',
  ADDED: 'ADDED',
  M: 'MODIFIED',
  MODIFIED: 'MODIFIED',
  D: 'REMOVED',
  REMOVED: 'REMOVED',
  DELETED: 'REMOVED',
  R: 'RENAMED',
  RENAMED: 'RENAMED',
};

/**
 * Status of a changed file. Accepts the word the backend sends and the single letter of a git
 * porcelain output (`A`, `M`, `D`, `R`, plus its `R100` score form).
 * @param value raw status
 * @returns the known status, or `UNKNOWN` for anything else
 */
function fileStatusOf(value: unknown): AttemptReviewFileStatus {
  const text = textOf(value)?.toUpperCase();
  if (!text) return 'UNKNOWN';
  return FILE_STATUSES[text] ?? FILE_STATUSES[text[0]] ?? 'UNKNOWN';
}

function parseFiles(value: unknown): { files: AttemptReviewFile[]; truncated: boolean } | null {
  if (!Array.isArray(value)) return null;
  const files: AttemptReviewFile[] = [];
  for (const entry of value) {
    const dto = recordOf(entry);
    const path = textOf(dto?.['path']);
    if (!dto || !path) continue;
    files.push({
      path,
      status: fileStatusOf(dto['status']),
      additions: numberOf(dto['additions']),
      deletions: numberOf(dto['deletions']),
    });
  }
  return { files: files.slice(0, MAX_REVIEW_FILES), truncated: files.length > MAX_REVIEW_FILES };
}

function parseDiff(value: unknown): AttemptReviewDiff | null {
  const dto = recordOf(value);
  const unified =
    typeof value === 'string'
      ? textOf(value)
      : textOf(dto?.['unified'] ?? dto?.['unified_diff'] ?? dto?.['unifiedDiff'] ?? dto?.['text']);
  if (!unified) return null;
  const backendCut = flagOf(dto?.['truncated']);
  const cut = unified.length > MAX_REVIEW_DIFF_CHARS;
  return {
    unified: cut ? unified.slice(0, MAX_REVIEW_DIFF_CHARS) : unified,
    truncated: backendCut || cut,
  };
}

function parseTests(value: unknown): AttemptReviewTests | null {
  const dto = recordOf(value);
  if (!dto) return null;
  const tests: AttemptReviewTests = {
    total: numberOf(dto['total']),
    passed: numberOf(dto['passed']),
    failed: numberOf(dto['failed']),
    skipped: numberOf(dto['skipped']),
  };
  const reported = [tests.total, tests.passed, tests.failed, tests.skipped].some(
    count => count !== null,
  );
  return reported ? tests : null;
}

const EVALUATION_STATUSES: ReadonlySet<string> = new Set(Object.values(EvaluationStatus));
const EVALUATION_VERDICTS: ReadonlySet<string> = new Set(Object.values(EvaluationVerdict));

function parseCorrection(value: unknown): AttemptReviewCorrection | null {
  const dto = recordOf(value);
  if (!dto) return null;
  const status = textOf(dto['status']);
  const verdict = textOf(dto['verdict']);
  return {
    status: status && EVALUATION_STATUSES.has(status) ? (status as EvaluationStatus) : null,
    verdict: verdict && EVALUATION_VERDICTS.has(verdict) ? (verdict as EvaluationVerdict) : null,
    quality: numberOf(dto['quality']),
    feedback: textLinesOf(dto['feedback']),
  };
}

function parseSqlTables(value: unknown): AttemptReviewSqlTable[] {
  if (!Array.isArray(value)) return [];
  const tables: AttemptReviewSqlTable[] = [];
  for (const entry of value) {
    if (typeof entry === 'string') {
      const name = textOf(entry);
      if (name) tables.push({ name, columns: [] });
      continue;
    }
    const dto = recordOf(entry);
    const name = textOf(dto?.['name']);
    if (!dto || !name) continue;
    const columns = Array.isArray(dto['columns'])
      ? dto['columns']
          .map(column => textOf(column))
          .filter((column): column is string => column !== null)
      : [];
    tables.push({ name, columns });
  }
  return tables;
}

function parseSqlDataset(value: unknown): AttemptReviewSqlDataset | null {
  const dto = recordOf(value);
  if (!dto) return null;
  const id = textOf(dto['id']);
  const seed = textOf(dto['seed']);
  return id || seed ? { id, seed } : null;
}

function parseSql(value: unknown): AttemptReviewSql | null {
  const dto = recordOf(value);
  if (!dto) return null;
  return {
    answerScript: textOf(dto['answerScript'] ?? dto['answer_script'] ?? dto['answer']),
    schema: textOf(dto['schema']),
    visibleTables: parseSqlTables(dto['visibleTables'] ?? dto['visible_tables']),
    visibleDataset: parseSqlDataset(dto['visibleDataset'] ?? dto['visible_dataset']),
  };
}

/**
 * Normalizes the endpoint body. Returns null for a body that is not an object, so the view shows
 * its empty state instead of an object full of blanks.
 */
export function parseAttemptReviewPackage(raw: unknown): AttemptReviewPackage | null {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const dto = raw as AttemptReviewPackageWire;
  const reviewMode = dto.reviewMode ?? dto.review_mode;
  const files = parseFiles(dto.files);

  return {
    attemptId: textOf(dto.attemptId ?? dto.attempt_id) ?? '',
    studentId: textOf(dto.studentId ?? dto.student_id) ?? '',
    studentName: textOf(dto.studentName ?? dto.student_name),
    studentNumber: textOf(dto.studentNumber ?? dto.student_number),
    attemptNumber: numberOf(dto.attemptNumber ?? dto.attempt_number),
    challengeId: textOf(dto.challengeId ?? dto.challenge_id) ?? '',
    challengeTitle: textOf(dto.challengeTitle ?? dto.challenge_title),
    submittedSha: textOf(dto.submittedSha ?? dto.submitted_sha),
    submittedAt: textOf(dto.submittedAt ?? dto.submitted_at),
    reviewMode: isAttemptReviewMode(reviewMode) ? reviewMode : null,
    archiveAvailable: flagOf(dto.archiveAvailable ?? dto.archive_available),
    correctionAvailable: flagOf(dto.correctionAvailable ?? dto.correction_available),
    files: files?.files ?? null,
    filesTruncated:
      (files?.truncated ?? false) || flagOf(dto.filesTruncated ?? dto.files_truncated),
    diff: parseDiff(dto.diff),
    tests: parseTests(dto.tests),
    correction: parseCorrection(dto.correction),
    sql: parseSql(dto.sql),
  };
}

/**
 * The teacher-authenticated archive link: a same-origin path (the API route the backend announces)
 * or an https URL. A `javascript:` or protocol-relative value is dropped instead of rendered.
 */
function downloadUrlOf(value: unknown): string | null {
  const text = textOf(value);
  if (!text) return null;
  if (text.startsWith('/') && !text.startsWith('//')) return text;
  return /^https:\/\//i.test(text) ? text : null;
}

/** No live desktop review: the bar hides and there are no dates to count. */
const INACTIVE_REVIEW_SESSION: AttemptReviewSessionStatus = {
  active: false,
  expiresAt: null,
  extendableAt: null,
  canExtend: false,
  maxExpiresAt: null,
};

/**
 * Parses the lifecycle of the desktop review token. An inactive answer has no dates; an active one
 * must name when it expires so the bar can count down.
 * @param raw response body
 * @returns the status, or null when an active body has no usable expiry
 */
export function parseAttemptReviewSessionStatus(raw: unknown): AttemptReviewSessionStatus | null {
  const dto = recordOf(raw) as AttemptReviewSessionStatusWire | null;
  if (!dto) return null;
  if (dto.active !== true) return INACTIVE_REVIEW_SESSION;
  const expiresAt = textOf(dto.expiresAt ?? dto.expires_at);
  if (expiresAt === null || Number.isNaN(Date.parse(expiresAt))) return null;
  return {
    active: true,
    expiresAt,
    extendableAt: textOf(dto.extendableAt ?? dto.extendable_at),
    canExtend: (dto.canExtend ?? dto.can_extend) === true,
    maxExpiresAt: textOf(dto.maxExpiresAt ?? dto.max_expires_at),
  };
}

/**
 * Parses the review-session answer. The code and the signed ticket are kept as sent; a launch
 * link cannot open anything, so it is refused as an invalid answer.
 * @param raw response body
 * @returns the session, or null when the body is not a usable one
 */
export function parseAttemptReviewSession(raw: unknown): AttemptReviewSession | null {
  const dto = recordOf(raw) as AttemptReviewSessionWire | null;
  if (!dto) return null;
  const code = textOf(dto.code);
  const expiresAt = textOf(dto.expiresAt ?? dto.expires_at);
  const launchUri = textOf(dto.launchUri ?? dto.launch_uri);
  if (!code || !expiresAt || !launchUri || !isReviewLaunchUri(launchUri)) return null;
  return {
    code,
    expiresAt,
    launchUri,
    ticket: textOf(dto.reviewTicket ?? dto.review_ticket),
    downloadUrl: downloadUrlOf(dto.downloadUrl ?? dto.download_url),
    windowsLaunchCommand: textOf(dto.windowsLaunchCommand ?? dto.windows_launch_command),
    unixLaunchCommand: textOf(dto.unixLaunchCommand ?? dto.unix_launch_command),
  };
}
