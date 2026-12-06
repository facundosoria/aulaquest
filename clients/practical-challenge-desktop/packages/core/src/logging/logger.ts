import { LOG_LEVELS, type LogLevel, type LogRecord, type LogSink } from './log-sink';
import { redactFields, redactText, type LogFieldValue } from './redact';

/** Longest message a record keeps (after redaction). */
export const MAX_MESSAGE_LENGTH = 4000;

export interface Logger {
  debug(message: string, fields?: Readonly<Record<string, unknown>>): void;
  info(message: string, fields?: Readonly<Record<string, unknown>>): void;
  warn(message: string, fields?: Readonly<Record<string, unknown>>): void;
  error(message: string, fields?: Readonly<Record<string, unknown>>): void;
  /** A logger for another component that shares this one's sink and level. */
  child(component: string): Logger;
  setLevel(level: LogLevel): void;
  level(): LogLevel;
}

export interface LoggerOptions {
  readonly sink: LogSink;
  /** Epoch milliseconds; injected so tests use a fake clock. */
  readonly now: () => number;
  /** Default `info`. */
  readonly level?: LogLevel;
  /** Default `app`. */
  readonly component?: string;
}

const rank = (level: LogLevel): number => LOG_LEVELS.indexOf(level);

/** Reads a level name (any case); anything else gives `fallback`. */
export function parseLogLevel(value: string | undefined, fallback: LogLevel): LogLevel {
  const wanted = value?.trim().toLowerCase();
  return LOG_LEVELS.find((level) => level === wanted) ?? fallback;
}

/**
 * A logger over a sink. Every message and field is redacted before the sink sees it, so a sink (and
 * so a file or a diagnostics bundle) only ever holds redacted records. A failing sink never breaks
 * the caller.
 */
export function createLogger(options: LoggerOptions): Logger {
  const shared = { level: options.level ?? 'info' };

  function make(component: string): Logger {
    function emit(
      level: LogLevel,
      message: string,
      fields?: Readonly<Record<string, unknown>>,
    ): void {
      if (rank(level) < rank(shared.level)) return;
      try {
        const safe = redactText(message);
        const redactedFields = fields === undefined ? undefined : redactFields(fields);
        const record: LogRecord = {
          ts: new Date(options.now()).toISOString(),
          level,
          component,
          message:
            safe.length > MAX_MESSAGE_LENGTH
              ? `${safe.slice(0, MAX_MESSAGE_LENGTH)}...[truncated]`
              : safe,
          ...(redactedFields === undefined || Object.keys(redactedFields).length === 0
            ? {}
            : { fields: redactedFields }),
        };
        options.sink.write(record);
      } catch {
        // Logging is best effort: it must never break the code that logs.
      }
    }
    return {
      debug: (message, fields) => {
        emit('debug', message, fields);
      },
      info: (message, fields) => {
        emit('info', message, fields);
      },
      warn: (message, fields) => {
        emit('warn', message, fields);
      },
      error: (message, fields) => {
        emit('error', message, fields);
      },
      child: (name) => make(name),
      setLevel: (level) => {
        shared.level = level;
      },
      level: () => shared.level,
    };
  }

  return make(options.component ?? 'app');
}

/** Fields for an error: its name and its redacted message, never the stack. */
export function describeError(error: unknown): Record<string, LogFieldValue> {
  if (error instanceof Error) {
    return { errorName: error.name, errorMessage: redactText(error.message).slice(0, 300) };
  }
  return {
    errorName: 'NonError',
    errorMessage: typeof error === 'string' ? redactText(error).slice(0, 300) : '',
  };
}

/** One JSON object per line (`\n` terminated): the on-disk format. */
export function formatLogLine(record: LogRecord): string {
  return `${JSON.stringify(record)}\n`;
}

/** A sink that hands every record to all the given sinks; one failing does not stop the others. */
export function fanOutSink(...sinks: readonly LogSink[]): LogSink {
  return {
    write(record) {
      for (const sink of sinks) {
        try {
          sink.write(record);
        } catch {
          // Best effort.
        }
      }
    },
  };
}
