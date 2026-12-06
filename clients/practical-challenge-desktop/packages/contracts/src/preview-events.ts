/**
 * Preview window events: what the app reports about the window that shows the student's running
 * web application (stacks with a FRONTEND execution function) and the browser developer tools
 * opened on it. They are emitted by the Electron main process, so `source` is `APP`. Only the typed
 * payloads live here: the envelope (ids, sequence, signature chain: CON-001) is added by the
 * telemetry agent.
 *
 * Nothing here carries page content or request or response bodies. Inside the developer tools only the
 * console is reported (`DEVTOOLS_CONSOLE_COMMAND`, consent 7); the other panels are not. The consent that discloses these events is version `PREVIEW_CONSENT_VERSION`; the
 * backend catalogs the same types (`AssessmentClientEventCatalog`).
 */

export const PREVIEW_WINDOW_OPENED = 'PREVIEW_WINDOW_OPENED';
export const PREVIEW_WINDOW_CLOSED = 'PREVIEW_WINDOW_CLOSED';
export const DEVTOOLS_OPENED = 'DEVTOOLS_OPENED';
export const DEVTOOLS_CLOSED = 'DEVTOOLS_CLOSED';
export const BROWSER_CONSOLE_SUMMARY = 'BROWSER_CONSOLE_SUMMARY';
export const BROWSER_CONSOLE_LOG = 'BROWSER_CONSOLE_LOG';
export const DEVTOOLS_CONSOLE_COMMAND = 'DEVTOOLS_CONSOLE_COMMAND';

/** `EGRESS_BLOCKED.origin` of a request or navigation the preview window refused (CON-110). */
export const PREVIEW_EGRESS_ORIGIN = 'PREVIEW';

/** The first consent version that discloses the preview window events. */
export const PREVIEW_CONSENT_VERSION = 3;

/** The first consent version that discloses the console messages of the preview (`BROWSER_CONSOLE_LOG`). */
export const PREVIEW_CONSOLE_LOG_CONSENT_VERSION = 5;

/**
 * The first consent version that discloses what the student types in the console of the preview developer
 * tools (`DEVTOOLS_CONSOLE_COMMAND`): the expressions and their results.
 */
export const DEVTOOLS_CONSOLE_CONSENT_VERSION = 7;

/** Characters kept of an expression typed in the developer tools console, after redaction. */
export const DEVTOOLS_CONSOLE_MAX_EXPRESSION_CHARS = 2000;
/** Characters kept of the first line of the result of an expression. */
export const DEVTOOLS_CONSOLE_MAX_RESULT_CHARS = 300;
/** Expressions reported per preview window and minute; the rest are counted in `droppedBefore`. */
export const DEVTOOLS_CONSOLE_MAX_PER_MINUTE = 60;
/** How long the result of an expression is awaited; without it the event goes out without a result. */
export const DEVTOOLS_CONSOLE_RESULT_WAIT_MS = 10_000;
/** `resultType` values the backend accepts. */
export const DEVTOOLS_CONSOLE_RESULT_TYPES = [
  'string',
  'number',
  'boolean',
  'undefined',
  'object',
  'function',
  'symbol',
  'bigint',
] as const;
export type DevtoolsConsoleResultType = (typeof DEVTOOLS_CONSOLE_RESULT_TYPES)[number];

/** Most entries one console log batch carries; the messages that do not fit are only counted in `dropped`. */
export const PREVIEW_CONSOLE_LOG_MAX_ENTRIES = 20;
/** Characters kept of the first line of a console log message. */
export const PREVIEW_CONSOLE_LOG_MAX_MESSAGE_CHARS = 300;
/** Levels the backend accepts for a console log entry. */
export const PREVIEW_CONSOLE_LOG_LEVELS = ['log', 'info', 'warn', 'error', 'debug'] as const;
export type PreviewConsoleLogLevel = (typeof PREVIEW_CONSOLE_LOG_LEVELS)[number];

/** Most distinct console errors one summary describes; the rest are only counted. */
export const PREVIEW_CONSOLE_MAX_ERRORS = 5;
/** Characters kept of the first line of a console message. */
export const PREVIEW_CONSOLE_MAX_MESSAGE_CHARS = 200;

/** Fields common to the window and developer tools events. */
export interface PreviewWindowRef {
  /** Opaque id the app generates for each preview window. */
  readonly windowId: string;
}

export interface PreviewWindowOpenedPayload extends PreviewWindowRef {
  /** The container port of the dev server the window shows. */
  readonly port: number;
  /** ISO-8601 UTC, millisecond precision. */
  readonly observedAt: string;
}

export interface PreviewWindowClosedPayload extends PreviewWindowRef {
  readonly observedAt: string;
  readonly openedAt: string;
  readonly durationMs: number;
}

export interface DevtoolsOpenedPayload extends PreviewWindowRef {
  readonly observedAt: string;
}

export interface DevtoolsClosedPayload extends PreviewWindowRef {
  readonly observedAt: string;
  readonly openedAt: string;
  readonly durationMs: number;
}

/** One distinct console error, shortened. The agent redacts secrets in every payload string. */
export interface ConsoleErrorSample {
  /** First line only, at most `PREVIEW_CONSOLE_MAX_MESSAGE_CHARS` characters. */
  readonly message: string;
  /** The script path without origin, query or hash. */
  readonly sourcePath: string;
  /** Occurrences inside the flush window. */
  readonly count: number;
}

export interface BrowserConsoleSummaryPayload extends PreviewWindowRef {
  readonly errorCount: number;
  readonly warningCount: number;
  /** At most `PREVIEW_CONSOLE_MAX_ERRORS`, most frequent first. Absent when there is no error. */
  readonly errors?: readonly ConsoleErrorSample[];
}

/** One distinct console message of the page, shortened. The agent redacts secrets in every payload string. */
export interface ConsoleLogEntry {
  readonly level: PreviewConsoleLogLevel;
  /** First line only, at most `PREVIEW_CONSOLE_LOG_MAX_MESSAGE_CHARS` characters, never blank. */
  readonly message: string;
  /** Occurrences of the same level and message inside the flush window, at least 1. */
  readonly count: number;
  /** The script path without origin, query or hash. */
  readonly sourcePath?: string;
  readonly line?: number;
}

/** A bounded batch of the messages the page wrote to its console, reported under consent version 5. */
export interface BrowserConsoleLogPayload extends PreviewWindowRef {
  readonly observedAt: string;
  /** Between 1 and `PREVIEW_CONSOLE_LOG_MAX_ENTRIES` entries. */
  readonly entries: readonly ConsoleLogEntry[];
  /** Messages that did not fit the entries; absent when none. */
  readonly dropped?: number;
}

/**
 * One expression the student ran in the console of the preview developer tools, with its result when it
 * arrived in time. Reported under consent version 7; the agent redacts secrets again in every string.
 */
export interface DevtoolsConsoleCommandPayload extends PreviewWindowRef {
  readonly observedAt: string;
  /** The expression, secrets redacted, at most `DEVTOOLS_CONSOLE_MAX_EXPRESSION_CHARS` characters. */
  readonly expression: string;
  /** Present (true) only when the expression was cut. */
  readonly truncated?: true;
  readonly resultType?: DevtoolsConsoleResultType;
  /** First line, secrets redacted, at most `DEVTOOLS_CONSOLE_MAX_RESULT_CHARS` characters. */
  readonly resultPreview?: string;
  /** Present only when the response arrived. */
  readonly exception?: boolean;
  /** Expressions over the per-minute cap that were discarded since the last event; at least 1. */
  readonly droppedBefore?: number;
}

/** `EGRESS_BLOCKED` as the preview window reports it: aggregated per destination, no URL, no body. */
export interface PreviewEgressBlockedPayload {
  readonly origin: typeof PREVIEW_EGRESS_ORIGIN;
  readonly destinationHost: string;
  readonly destinationPort: number;
  readonly protocol: 'tcp' | 'http';
  readonly count: number;
}

/**
 * True when the consent the student accepted discloses the console messages of the preview (version 5
 * on). Same reading of the version as `consentCoversPreview`.
 */
export function consentCoversConsoleLog(consentVersion: string | undefined): boolean {
  if (consentVersion === undefined || !/^\d{1,9}$/.test(consentVersion)) return false;
  return Number(consentVersion) >= PREVIEW_CONSOLE_LOG_CONSENT_VERSION;
}

/** True when the consent the student accepted discloses the developer tools console (version 7 on). */
export function consentCoversDevtoolsConsole(consentVersion: string | undefined): boolean {
  if (consentVersion === undefined || !/^\d{1,9}$/.test(consentVersion)) return false;
  return Number(consentVersion) >= DEVTOOLS_CONSOLE_CONSENT_VERSION;
}

/**
 * True when the consent the student accepted discloses the preview window events. Versions are plain
 * integers (`"2"`, `"3"`); a legacy label such as `2026-1`, an absent value or anything else is not.
 */
export function consentCoversPreview(consentVersion: string | undefined): boolean {
  if (consentVersion === undefined || !/^\d{1,9}$/.test(consentVersion)) return false;
  return Number(consentVersion) >= PREVIEW_CONSENT_VERSION;
}
