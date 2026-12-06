import { randomUUID } from 'node:crypto';
import {
  BROWSER_CONSOLE_LOG,
  BROWSER_CONSOLE_SUMMARY,
  DEVTOOLS_CLOSED,
  DEVTOOLS_CONSOLE_COMMAND,
  DEVTOOLS_OPENED,
  PREVIEW_CONSOLE_LOG_MAX_ENTRIES,
  PREVIEW_CONSOLE_LOG_MAX_MESSAGE_CHARS,
  PREVIEW_CONSOLE_MAX_ERRORS,
  PREVIEW_CONSOLE_MAX_MESSAGE_CHARS,
  PREVIEW_EGRESS_ORIGIN,
  PREVIEW_WINDOW_CLOSED,
  PREVIEW_WINDOW_OPENED,
  type AssessmentJsonObject,
  type PreviewConsoleLogLevel,
} from '@tpi/contracts';
import type { DevtoolsConsoleCommand } from './devtools-console-capture';

/** How often the console summary and the blocked attempts are reported while the window is open. */
export const PREVIEW_FLUSH_INTERVAL_MS = 10_000;

/** Distinct console errors tracked per flush window; further ones are counted but not described. */
const MAX_TRACKED_ERRORS = 50;
/** Characters kept of the script path of a console error. */
const MAX_SOURCE_PATH_CHARS = 200;
/**
 * Output of the dev server and of hot reload that the page prints on its own: it would bury the messages of
 * the student, so it is not reported as console log (the error and warning counts of the summary still see it).
 */
const HOT_RELOAD_NOISE =
  /^\[(?:vite|webpack|webpack-dev-server|hmr|angular|ng|wds|next|nuxt|hot)\b/i;
/** Maps the level Electron gives a console message to the one the backend catalog accepts. */
const LOG_LEVELS: Readonly<Record<string, PreviewConsoleLogLevel>> = {
  info: 'info',
  warning: 'warn',
  error: 'error',
  debug: 'debug',
};
const DEFAULT_PORTS: Readonly<Record<string, number>> = {
  'http:': 80,
  'ws:': 80,
  'https:': 443,
  'wss:': 443,
};

/** An event for the telemetry agent: the envelope is added there. */
export interface PreviewCapture {
  readonly type: string;
  readonly typeVersion: 1;
  readonly source: 'APP';
  readonly payload: AssessmentJsonObject;
}

export interface PreviewTelemetryDeps {
  /** Hands an event to the telemetry agent. */
  readonly capture: (event: PreviewCapture) => Promise<void>;
  /**
   * Whether the session may report the preview window: the consent the student accepted discloses
   * it. Asked for every event, so a session that ends or changes is honored at once.
   */
  readonly enabled: () => Promise<boolean>;
  /**
   * Whether the session may also report the messages the page writes to its console: the consent the
   * student accepted discloses them (version 5 on). Absent means no. It is asked on top of `enabled`.
   */
  readonly consoleLogEnabled?: () => Promise<boolean>;
  /**
   * Whether the session may also report what the student types in the console of the developer tools:
   * the consent the student accepted discloses it (version 7 on). Absent means no. Asked on top of `enabled`.
   */
  readonly devtoolsConsoleEnabled?: () => Promise<boolean>;
  readonly onError?: (message: string) => void;
  readonly now?: () => Date;
  readonly newWindowId?: () => string;
  /** Calls `callback` every `intervalMs`; returns the function that stops it. */
  readonly every?: (callback: () => void, intervalMs: number) => () => void;
}

/** What the preview window reports to the telemetry. Every method is synchronous and never throws. */
export interface PreviewTelemetry {
  windowOpened(port: number): void;
  windowClosed(): void;
  devtoolsOpened(): void;
  devtoolsClosed(): void;
  /**
   * A console message of the page. Only `error` and `warning` count in the summary; when the session may
   * report the console, every message also goes to the batch, except the noise of hot reload.
   */
  consoleMessage(level: string, message: string, sourceId: string, lineNumber?: number): void;
  /**
   * An expression the student ran in the console of the developer tools, with its result when it arrived.
   * Reported only when the consent covers it, judged when the command is handed over.
   */
  devtoolsConsoleCommand(command: DevtoolsConsoleCommand): void;
  /**
   * The console hook could not be installed in the developer tools. Logged once per opening: the catalog
   * has no capture health event for the app, so it only goes to `onError`. The developer tools work as usual.
   */
  devtoolsHookUnavailable(reason: string): void;
  /** A request or navigation the window refused. Only where it was headed is kept. */
  blocked(rawUrl: string): void;
  /** Reports the console summary and the blocked attempts gathered so far. */
  flush(): void;
  /** Resolves once every event handed so far has been captured or dropped. */
  settled(): Promise<void>;
}

interface OpenWindow {
  readonly id: string;
  readonly openedAt: Date;
}

interface ErrorSample {
  readonly message: string;
  readonly sourcePath: string;
  count: number;
}

/** What one window has gathered for its console log batch. */
interface LogBuffer {
  readonly samples: Map<string, LogSample>;
  dropped: number;
}

interface LogSample {
  readonly level: PreviewConsoleLogLevel;
  readonly message: string;
  readonly sourcePath: string;
  readonly line: number | undefined;
  count: number;
}

interface BlockedDestination {
  readonly host: string;
  readonly port: number;
  readonly protocol: 'tcp' | 'http';
  count: number;
}

function firstLine(message: string, maxChars = PREVIEW_CONSOLE_MAX_MESSAGE_CHARS): string {
  const line = message.split(/\r?\n/, 1)[0] ?? '';
  return line.trim().slice(0, maxChars);
}

/** The path of a script without origin, query or hash. */
export function sourcePathOf(sourceId: string): string {
  try {
    return new URL(sourceId).pathname.slice(0, MAX_SOURCE_PATH_CHARS);
  } catch {
    return (sourceId.split(/[?#]/, 1)[0] ?? '').slice(0, MAX_SOURCE_PATH_CHARS);
  }
}

/** Where a refused request was headed: host, port and transport, never the path or the query. */
export function destinationOf(rawUrl: string): Omit<BlockedDestination, 'count'> {
  try {
    const url = new URL(rawUrl);
    if (url.hostname === '') {
      // data:, blob:, about:, devtools: ... have no host: the scheme is the destination.
      return { host: url.protocol, port: 0, protocol: 'tcp' };
    }
    const port = url.port === '' ? (DEFAULT_PORTS[url.protocol] ?? 0) : Number(url.port);
    return {
      host: url.hostname.replace(/^\[|\]$/g, ''),
      port,
      protocol: url.protocol === 'http:' || url.protocol === 'ws:' ? 'http' : 'tcp',
    };
  } catch {
    return { host: 'unparseable', port: 0, protocol: 'tcp' };
  }
}

export function createPreviewTelemetry(deps: PreviewTelemetryDeps): PreviewTelemetry {
  const now = deps.now ?? (() => new Date());
  const newWindowId = deps.newWindowId ?? randomUUID;
  const every =
    deps.every ??
    ((callback, intervalMs) => {
      const timer = setInterval(callback, intervalMs);
      timer.unref();
      return () => {
        clearInterval(timer);
      };
    });

  let open: OpenWindow | undefined;
  let devtoolsOpenedAt: Date | undefined;
  let hookWarned = false;
  let stopTimer: (() => void) | undefined;
  let errorCount = 0;
  let warningCount = 0;
  let samples = new Map<string, ErrorSample>();
  /** The console log of each window, kept only for messages the consent allowed when they arrived. */
  const logBuffers = new Map<string, LogBuffer>();
  /** Serializes the gate of the console log and the storing of its messages, in the order they arrived. */
  let collecting: Promise<void> = Promise.resolve();
  /** The gate check in flight, shared by the messages that arrive while it runs (a chatty page). */
  let gateCheck: Promise<boolean> | undefined;
  let blocked = new Map<string, BlockedDestination>();
  let tail: Promise<void> = Promise.resolve();

  /** Whether the session may report the console messages: the preview is reported and consent 5 covers them. */
  async function consoleLogAllowed(): Promise<boolean> {
    return (await deps.enabled()) && ((await deps.consoleLogEnabled?.()) ?? false);
  }

  function emit(type: string, payload: AssessmentJsonObject): void {
    tail = tail.then(async () => {
      try {
        if (!(await deps.enabled())) return;
        await deps.capture({ type, typeVersion: 1, source: 'APP', payload });
      } catch {
        deps.onError?.(`the ${type} event could not be captured`);
      }
    });
  }

  function reset(): void {
    errorCount = 0;
    warningCount = 0;
    samples = new Map();
    blocked = new Map();
  }

  /**
   * Hands over the console log of a window. It runs in the queue of the events, after every message that
   * arrived before it has been judged by the consent, and asks the consent again at delivery: a consent
   * withdrawn in between drops the batch. `final` closes the buffer of the window; otherwise it starts empty.
   */
  function flushLog(windowId: string, final: boolean): void {
    tail = tail.then(async () => {
      await collecting;
      const buffer = logBuffers.get(windowId);
      if (buffer === undefined) return;
      if (final) logBuffers.delete(windowId);
      else logBuffers.set(windowId, { samples: new Map(), dropped: 0 });
      if (buffer.samples.size === 0) return;
      try {
        if (!(await consoleLogAllowed())) return;
        await deps.capture({
          type: BROWSER_CONSOLE_LOG,
          typeVersion: 1,
          source: 'APP',
          payload: {
            windowId,
            observedAt: now().toISOString(),
            entries: [...buffer.samples.values()].map((sample) => ({
              level: sample.level,
              message: sample.message,
              count: sample.count,
              ...(sample.sourcePath === '' ? {} : { sourcePath: sample.sourcePath }),
              ...(sample.line === undefined ? {} : { line: sample.line }),
            })),
            ...(buffer.dropped > 0 ? { dropped: buffer.dropped } : {}),
          },
        });
      } catch {
        deps.onError?.(`the ${BROWSER_CONSOLE_LOG} event could not be captured`);
      }
    });
  }

  function flush(final = false): void {
    const window = open;
    if (window === undefined) return;
    if (errorCount > 0 || warningCount > 0) {
      const errors = [...samples.values()]
        .sort((a, b) => b.count - a.count)
        .slice(0, PREVIEW_CONSOLE_MAX_ERRORS)
        .map((sample) => ({
          message: sample.message,
          sourcePath: sample.sourcePath,
          count: sample.count,
        }));
      emit(BROWSER_CONSOLE_SUMMARY, {
        windowId: window.id,
        errorCount,
        warningCount,
        ...(errors.length === 0 ? {} : { errors }),
      });
    }
    flushLog(window.id, final);
    for (const destination of blocked.values()) {
      emit('EGRESS_BLOCKED', {
        origin: PREVIEW_EGRESS_ORIGIN,
        destinationHost: destination.host,
        destinationPort: destination.port,
        protocol: destination.protocol,
        count: destination.count,
      });
    }
    reset();
  }

  function devtoolsClosed(): void {
    const window = open;
    const openedAt = devtoolsOpenedAt;
    if (window === undefined || openedAt === undefined) return;
    devtoolsOpenedAt = undefined;
    const at = now();
    emit(DEVTOOLS_CLOSED, {
      windowId: window.id,
      observedAt: at.toISOString(),
      openedAt: openedAt.toISOString(),
      durationMs: Math.max(0, at.getTime() - openedAt.getTime()),
    });
  }

  function windowClosed(): void {
    const window = open;
    if (window === undefined) return;
    devtoolsClosed();
    flush(true);
    stopTimer?.();
    stopTimer = undefined;
    open = undefined;
    const at = now();
    emit(PREVIEW_WINDOW_CLOSED, {
      windowId: window.id,
      observedAt: at.toISOString(),
      openedAt: window.openedAt.toISOString(),
      durationMs: Math.max(0, at.getTime() - window.openedAt.getTime()),
    });
  }

  /**
   * Takes a message of the page for the console log batch, but only if the consent allows it: the gate is asked
   * before anything is stored, so a session without consent version 5 never keeps a message, and messages
   * that arrived before the consent was given are not sent as if they were covered by it. The batch keeps one
   * entry per level, path and text, at most the batch size of distinct ones; the occurrences that do not fit
   * are counted. Hot reload noise, blank messages and unknown levels are ignored before the gate.
   */
  function collectLog(
    windowId: string,
    level: string,
    message: string,
    sourceId: string,
    lineNumber?: number,
  ): void {
    const mapped = LOG_LEVELS[level];
    if (mapped === undefined) return;
    const text = firstLine(message, PREVIEW_CONSOLE_LOG_MAX_MESSAGE_CHARS);
    if (text === '' || HOT_RELOAD_NOISE.test(text)) return;
    const sourcePath = sourcePathOf(sourceId);
    const line =
      lineNumber !== undefined && Number.isInteger(lineNumber) && lineNumber >= 0
        ? lineNumber
        : undefined;
    collecting = collecting.then(async () => {
      gateCheck ??= consoleLogAllowed()
        .catch(() => false)
        .finally(() => {
          gateCheck = undefined;
        });
      if (!(await gateCheck)) return;
      const buffer = logBuffers.get(windowId);
      if (buffer === undefined) return;
      const key = `${mapped}\u0000${sourcePath}\u0000${text}`;
      const known = buffer.samples.get(key);
      if (known !== undefined) {
        known.count += 1;
      } else if (buffer.samples.size < PREVIEW_CONSOLE_LOG_MAX_ENTRIES) {
        buffer.samples.set(key, { level: mapped, message: text, sourcePath, line, count: 1 });
      } else {
        buffer.dropped += 1;
      }
    });
  }

  return {
    windowOpened(port) {
      if (open !== undefined) windowClosed();
      const at = now();
      open = { id: newWindowId(), openedAt: at };
      devtoolsOpenedAt = undefined;
      reset();
      logBuffers.set(open.id, { samples: new Map(), dropped: 0 });
      stopTimer?.();
      stopTimer = every(() => {
        flush();
      }, PREVIEW_FLUSH_INTERVAL_MS);
      emit(PREVIEW_WINDOW_OPENED, { windowId: open.id, port, observedAt: at.toISOString() });
    },

    devtoolsOpened() {
      const window = open;
      if (window === undefined || devtoolsOpenedAt !== undefined) return;
      devtoolsOpenedAt = now();
      hookWarned = false;
      emit(DEVTOOLS_OPENED, { windowId: window.id, observedAt: devtoolsOpenedAt.toISOString() });
    },

    windowClosed,

    devtoolsClosed,

    consoleMessage(level, message, sourceId, lineNumber) {
      if (open === undefined) return;
      collectLog(open.id, level, message, sourceId, lineNumber);
      if (level === 'warning') {
        warningCount += 1;
        return;
      }
      if (level !== 'error') return;
      errorCount += 1;
      const text = firstLine(message);
      const sourcePath = sourcePathOf(sourceId);
      const key = `${sourcePath}\u0000${text}`;
      const known = samples.get(key);
      if (known !== undefined) {
        known.count += 1;
      } else if (samples.size < MAX_TRACKED_ERRORS) {
        samples.set(key, { message: text, sourcePath, count: 1 });
      }
    },

    devtoolsConsoleCommand(command) {
      const window = open;
      if (window === undefined) return;
      const windowId = window.id;
      tail = tail.then(async () => {
        try {
          if (!(await deps.enabled()) || !((await deps.devtoolsConsoleEnabled?.()) ?? false))
            return;
          await deps.capture({
            type: DEVTOOLS_CONSOLE_COMMAND,
            typeVersion: 1,
            source: 'APP',
            payload: { windowId, ...command },
          });
        } catch {
          deps.onError?.(`the ${DEVTOOLS_CONSOLE_COMMAND} event could not be captured`);
        }
      });
    },

    devtoolsHookUnavailable(reason) {
      if (open === undefined || hookWarned) return;
      hookWarned = true;
      deps.onError?.(
        `the developer tools console capture is unavailable (${reason}); the developer tools work as usual`,
      );
    },

    blocked(rawUrl) {
      if (open === undefined) return;
      const destination = destinationOf(rawUrl);
      const key = `${destination.host}\u0000${String(destination.port)}\u0000${destination.protocol}`;
      const known = blocked.get(key);
      if (known === undefined) blocked.set(key, { ...destination, count: 1 });
      else known.count += 1;
    },

    flush: () => {
      flush();
    },

    settled: async () => {
      await collecting;
      await tail;
    },
  };
}
