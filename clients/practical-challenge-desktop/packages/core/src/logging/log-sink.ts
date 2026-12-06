import type { LogFieldValue } from './redact';

/** Severity, lowest first. A logger drops records below its minimum level. */
export type LogLevel = 'debug' | 'info' | 'warn' | 'error';

export const LOG_LEVELS: readonly LogLevel[] = ['debug', 'info', 'warn', 'error'];

/**
 * One structured log record. It is already redacted when a sink receives it: the message and the
 * fields went through `redactText` / `redactFields`.
 */
export interface LogRecord {
  /** ISO 8601 UTC instant. */
  readonly ts: string;
  readonly level: LogLevel;
  /** Which part of the app wrote it (`session`, `setup`, `image`...). */
  readonly component: string;
  readonly message: string;
  readonly fields?: Readonly<Record<string, LogFieldValue>>;
}

/**
 * Where records go (a file, the dev console, an in-memory list in tests). `write` is synchronous,
 * must never throw and must never wait on I/O: a sink buffers if it needs to.
 */
export interface LogSink {
  write(record: LogRecord): void;
}
