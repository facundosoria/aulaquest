import { Injectable } from '@angular/core';
import { environment } from '../../../environments/environment';
import { asHttpFailure, describeHttpError } from './describe-http-error';

type LogLevel = 'DEBUG' | 'INFO' | 'WARN' | 'ERROR';

const MAX_SANITIZE_DEPTH = 6;
const BEARER_PATTERN = /bearer\s+[\w.~+/=-]+/gi;
/**
 * `key=value`, `key: value` and `"key":"value"`. A quoted value runs to its closing quote, or to
 * the end of the line when the quote is never closed (a truncated message).
 */
const KEY_VALUE_PATTERN =
  /(password|token|secret|authorization)(["']?\s*[=:]\s*)(?:bearer\s+)?(?:"[^"]*"|'[^']*'|["'][^\r\n]*|[^\s"',;&]+)/gi;

/** Masks tokens and credentials that end up inside free text such as error messages and stacks. */
function redactSecrets(text: string): string {
  return text
    .replace(
      KEY_VALUE_PATTERN,
      (_match, key: string, separator: string) => `${key}${separator}[REDACTED]`,
    )
    .replace(BEARER_PATTERN, 'Bearer [REDACTED]');
}

/**
 * Application logger service to standardize logging.
 */
@Injectable({ providedIn: 'root' })
export class LoggerService {
  private readonly sessionId = crypto.randomUUID?.() || Math.random().toString(36).substring(2);

  /**
   * Log a debug message.
   */
  debug(message: string, data?: unknown): void {
    this.log('DEBUG', message, data);
  }

  /**
   * Log an informational message.
   */
  info(message: string, data?: unknown): void {
    this.log('INFO', message, data);
  }

  /**
   * Log a warning message.
   */
  warn(message: string, data?: unknown): void {
    this.log('WARN', message, data);
  }

  /**
   * Log an error message.
   */
  error(message: string, error?: unknown): void {
    this.log('ERROR', message, error);
  }

  private log(level: LogLevel, message: string, data?: unknown): void {
    // Only emit errors in production
    if (environment.production && level !== 'ERROR') {
      return;
    }

    const logEntry = {
      timestamp: new Date().toISOString(),
      level,
      // The id is generated here, so it tells support nothing the backend can match.
      ...(environment.production ? {} : { sessionId: this.sessionId }),
      message,
      data: this.sanitizeData(data),
    };

    /* eslint-disable no-console */
    switch (level) {
      case 'DEBUG':
        console.debug(JSON.stringify(logEntry));
        break;
      case 'INFO':
        console.info(JSON.stringify(logEntry));
        break;
      case 'WARN':
        console.warn(JSON.stringify(logEntry));
        break;
      case 'ERROR':
        console.error(JSON.stringify(logEntry));
        break;
    }
    /* eslint-enable no-console */
  }

  private sanitizeData(data: unknown, depth = 0, seen = new WeakSet<object>()): unknown {
    if (typeof data === 'string') {
      return redactSecrets(data);
    }
    if (!data || typeof data !== 'object') {
      return data;
    }

    if (seen.has(data)) {
      return '[Circular]';
    }
    if (depth > MAX_SANITIZE_DEPTH) {
      return '[MaxDepth]';
    }

    // `seen` holds only the ancestors of the node being read, so an object that appears twice
    // without a cycle (the same user in two fields) is logged in full both times.
    seen.add(data);
    try {
      return this.sanitizeObject(data, depth, seen);
    } finally {
      seen.delete(data);
    }
  }

  private sanitizeObject(data: object, depth: number, seen: WeakSet<object>): unknown {
    // A failed request is summarized, never serialized: its body is the full problem detail.
    if (asHttpFailure(data)) {
      return describeHttpError(data);
    }

    if (data instanceof Error) {
      return {
        ...(this.sanitizeData({ ...data }, depth + 1, seen) as Record<string, unknown>),
        name: data.name,
        message: redactSecrets(data.message),
        stack: data.stack ? redactSecrets(data.stack) : undefined,
        ...(data.cause ? { cause: this.sanitizeData(data.cause, depth + 1, seen) } : {}),
      };
    }

    if (Array.isArray(data)) {
      return data.map(item => this.sanitizeData(item, depth + 1, seen));
    }

    const sensitiveKeys = ['password', 'token', 'authorization', 'secret'];
    const sanitized: Record<string, unknown> = {};

    for (const [key, value] of Object.entries(data as Record<string, unknown>)) {
      if (sensitiveKeys.some(k => key.toLowerCase().includes(k))) {
        sanitized[key] = '[REDACTED]';
      } else if (typeof value === 'object' && value !== null) {
        sanitized[key] = this.sanitizeData(value, depth + 1, seen);
      } else {
        sanitized[key] = typeof value === 'string' ? redactSecrets(value) : value;
      }
    }

    return sanitized;
  }
}
