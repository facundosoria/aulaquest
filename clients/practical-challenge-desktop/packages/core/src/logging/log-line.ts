import { LOG_LEVELS, type LogLevel } from './log-sink';
import { redactFields, redactText } from './redact';

const MAX_PLAIN_LINE = 2000;

/**
 * A log line read back from disk, redacted again before it goes anywhere (a diagnostics bundle). The
 * file is student-editable and may come from an older version, so it is not trusted to be clean: a
 * JSON record is rebuilt from the known keys only, anything else is redacted as plain text.
 */
export function sanitizeLogLine(line: string): string {
  try {
    const parsed: unknown = JSON.parse(line);
    if (typeof parsed === 'object' && parsed !== null && !Array.isArray(parsed)) {
      const raw = parsed as Record<string, unknown>;
      const rawFields = raw['fields'];
      const level: LogLevel = LOG_LEVELS.find((l) => l === raw['level']) ?? 'error';
      const text = (value: unknown): string => (typeof value === 'string' ? redactText(value) : '');
      return JSON.stringify({
        ts: text(raw['ts']),
        level,
        component: text(raw['component']),
        message: text(raw['message']),
        ...(typeof rawFields === 'object' && rawFields !== null && !Array.isArray(rawFields)
          ? { fields: redactFields(rawFields as Record<string, unknown>) }
          : {}),
      });
    }
  } catch {
    // Not JSON: handled as plain text below.
  }
  return redactText(line.slice(0, MAX_PLAIN_LINE));
}
