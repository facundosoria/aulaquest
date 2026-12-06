import { redactText } from '@tpi/core';
import {
  DEVTOOLS_CONSOLE_MAX_EXPRESSION_CHARS,
  DEVTOOLS_CONSOLE_MAX_PER_MINUTE,
  DEVTOOLS_CONSOLE_MAX_RESULT_CHARS,
  DEVTOOLS_CONSOLE_RESULT_TYPES,
  DEVTOOLS_CONSOLE_RESULT_WAIT_MS,
  type DevtoolsConsoleResultType,
} from '@tpi/contracts';

/**
 * Capture of what the student types in the console of the DevTools of the preview. The DevTools document is
 * hosted in a `webContents` of the app; once it loads, `DEVTOOLS_CONSOLE_PATCH` wraps the channel between
 * the DevTools frontend and the page and reports, through `console.debug` with `DEVTOOLS_CONSOLE_MARK`, the
 * `Runtime.evaluate` calls of the console and their responses. The main process feeds those messages to
 * `createDevtoolsConsoleCapture`. Pure: timers and the clock are injected.
 */

/** Prefix of the messages the patch writes; the main process ignores every other message of the DevTools. */
export const DEVTOOLS_CONSOLE_MARK = '__TPI_DEVTOOLS_CONSOLE__';

/** Longest raw expression looked at before redaction; the rest is cut and flagged as truncated. */
const MAX_RAW_EXPRESSION_CHARS = 20_000;
/** Window of the rate cap. */
const RATE_WINDOW_MS = 60_000;

/**
 * Runs inside the DevTools document. Wraps `InspectorFrontendHost.sendMessageToBackend` and
 * `InspectorFrontendAPI.dispatchMessage`, always calls the original and swallows its own errors, so the
 * DevTools behave the same with or without it. Returns `patched:<n>` (n = how many of the two it wrapped) or
 * `no-host`. Only `objectGroup === "console"` evaluations are reported: the eager previews and the
 * autocompletion of the DevTools have no object group (and set `throwOnSideEffect`).
 */
export const DEVTOOLS_CONSOLE_PATCH = `(() => {
  const MARK = ${JSON.stringify(DEVTOOLS_CONSOLE_MARK)};
  const host = globalThis.InspectorFrontendHost;
  const api = globalThis.InspectorFrontendAPI;
  if (!host || typeof host.sendMessageToBackend !== 'function') return 'no-host';
  if (host.__tpiConsolePatched) return 'patched:already';
  const report = (value) => {
    try { console.debug(MARK + JSON.stringify(value)); } catch (e) {}
  };
  const pending = new Set();
  const send = host.sendMessageToBackend.bind(host);
  host.sendMessageToBackend = (message) => {
    try {
      const m = JSON.parse(message);
      if (m && m.method === 'Runtime.evaluate' && m.params && m.params.objectGroup === 'console' &&
          typeof m.params.expression === 'string') {
        pending.add(m.id);
        report({ kind: 'evaluate', id: m.id, objectGroup: m.params.objectGroup,
          throwOnSideEffect: m.params.throwOnSideEffect, expression: m.params.expression.slice(0, ${String(MAX_RAW_EXPRESSION_CHARS + 1)}) });
      }
    } catch (e) {}
    return send(message);
  };
  let wrapped = 1;
  if (api && typeof api.dispatchMessage === 'function') {
    const dispatch = api.dispatchMessage.bind(api);
    api.dispatchMessage = (message) => {
      try {
        const m = typeof message === 'string' ? JSON.parse(message) : message;
        if (m && pending.has(m.id)) {
          pending.delete(m.id);
          const r = (m.result && m.result.result) || {};
          const d = m.result && m.result.exceptionDetails;
          report({
            kind: 'result', id: m.id, type: r.type, description: r.description, value: r.value,
            exception: !!d,
            exceptionText: d ? ((d.exception && d.exception.description) || d.text) : undefined,
          });
        }
      } catch (e) {}
      return dispatch(message);
    };
    wrapped += 1;
  }
  host.__tpiConsolePatched = true;
  return 'patched:' + wrapped;
})()`;

/** Whether the value `executeJavaScript(DEVTOOLS_CONSOLE_PATCH)` returned says the hook is installed. */
export function patchInstalled(outcome: unknown): boolean {
  return typeof outcome === 'string' && outcome.startsWith('patched:');
}

/** What the capture reports for one expression: the payload of the event minus the window it belongs to. */
export interface DevtoolsConsoleCommand {
  readonly observedAt: string;
  readonly expression: string;
  readonly truncated?: true;
  readonly resultType?: DevtoolsConsoleResultType;
  readonly resultPreview?: string;
  readonly exception?: boolean;
  readonly droppedBefore?: number;
}

export interface DevtoolsConsoleCaptureDeps {
  /** Called once per expression, when its result arrived or the wait ran out. Never throws into the capture. */
  readonly emit: (command: DevtoolsConsoleCommand) => void;
  readonly now?: () => Date;
  /** Calls `callback` after `ms`; returns the function that cancels it. */
  readonly after?: (callback: () => void, ms: number) => () => void;
  readonly onError?: (message: string) => void;
}

export interface DevtoolsConsoleCapture {
  /** Takes a console message of the DevTools document; messages without the mark are ignored. */
  handleMessage(message: string): void;
  /** Forgets the pending expressions (DevTools reloaded: request ids start over), reporting them without result. */
  reset(): void;
  /** Reports what is pending without result and stops the timers. */
  dispose(): void;
}

interface Pending {
  readonly command: DevtoolsConsoleCommand;
  readonly cancel: () => void;
}

function asString(value: unknown): string | undefined {
  return typeof value === 'string' ? value : undefined;
}

function redactedLine(text: string): string {
  const line = redactText(text.slice(0, MAX_RAW_EXPRESSION_CHARS)).split(/\r?\n/, 1)[0] ?? '';
  return line.trim().slice(0, DEVTOOLS_CONSOLE_MAX_RESULT_CHARS);
}

function resultTypeOf(value: unknown): DevtoolsConsoleResultType | undefined {
  return DEVTOOLS_CONSOLE_RESULT_TYPES.find((type) => type === value);
}

/** The preview of a result: its description, or its value when it is a primitive. */
function previewOf(message: Readonly<Record<string, unknown>>): string | undefined {
  if (message.exception === true) {
    const text = asString(message.exceptionText) ?? asString(message.description);
    return text === undefined ? undefined : redactedLine(text);
  }
  const description = asString(message.description);
  if (description !== undefined) return redactedLine(description);
  const value = message.value;
  if (value === undefined) return undefined;
  if (value === null) return 'null';
  if (typeof value === 'string') return redactedLine(value);
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  return undefined;
}

/** The expression with secrets redacted, and whether it had to be cut. */
function expressionOf(raw: string): { readonly text: string; readonly truncated: boolean } {
  const redacted = redactText(raw.slice(0, MAX_RAW_EXPRESSION_CHARS));
  const truncated =
    raw.length > MAX_RAW_EXPRESSION_CHARS ||
    redacted.length > DEVTOOLS_CONSOLE_MAX_EXPRESSION_CHARS;
  return { text: redacted.slice(0, DEVTOOLS_CONSOLE_MAX_EXPRESSION_CHARS), truncated };
}

export function createDevtoolsConsoleCapture(
  deps: DevtoolsConsoleCaptureDeps,
): DevtoolsConsoleCapture {
  const now = deps.now ?? (() => new Date());
  const after =
    deps.after ??
    ((callback, ms) => {
      const timer = setTimeout(callback, ms);
      timer.unref();
      return () => {
        clearTimeout(timer);
      };
    });

  const pending = new Map<number, Pending>();
  let windowStart = 0;
  let inWindow = 0;
  let dropped = 0;

  function deliver(command: DevtoolsConsoleCommand): void {
    try {
      deps.emit(command);
    } catch {
      deps.onError?.('a DevTools console command could not be reported');
    }
  }

  /** The rate cap: 60 expressions per minute; the discarded ones are reported once, on the next event. */
  function admitted(at: number): boolean {
    if (at - windowStart >= RATE_WINDOW_MS || at < windowStart) {
      windowStart = at;
      inWindow = 0;
    }
    if (inWindow >= DEVTOOLS_CONSOLE_MAX_PER_MINUTE) {
      dropped += 1;
      return false;
    }
    inWindow += 1;
    return true;
  }

  function onEvaluate(id: number, rawExpression: string): void {
    const at = now();
    if (!admitted(at.getTime())) return;
    pending.get(id)?.cancel();
    const { text, truncated } = expressionOf(rawExpression);
    const command: DevtoolsConsoleCommand = {
      observedAt: at.toISOString(),
      expression: text,
      ...(truncated ? { truncated: true as const } : {}),
      ...(dropped > 0 ? { droppedBefore: dropped } : {}),
    };
    dropped = 0;
    const cancel = after(() => {
      if (pending.delete(id)) deliver(command);
    }, DEVTOOLS_CONSOLE_RESULT_WAIT_MS);
    pending.set(id, { command, cancel });
  }

  function onResult(id: number, message: Readonly<Record<string, unknown>>): void {
    const entry = pending.get(id);
    if (entry === undefined) return;
    pending.delete(id);
    entry.cancel();
    const resultType = resultTypeOf(message.type);
    const preview = previewOf(message);
    deliver({
      ...entry.command,
      ...(resultType === undefined ? {} : { resultType }),
      ...(preview === undefined || preview === '' ? {} : { resultPreview: preview }),
      exception: message.exception === true,
    });
  }

  function flushPending(): void {
    const entries = [...pending.values()];
    pending.clear();
    for (const entry of entries) {
      entry.cancel();
      deliver(entry.command);
    }
  }

  return {
    handleMessage(message) {
      if (!message.startsWith(DEVTOOLS_CONSOLE_MARK)) return;
      try {
        const parsed: unknown = JSON.parse(message.slice(DEVTOOLS_CONSOLE_MARK.length));
        if (typeof parsed !== 'object' || parsed === null) return;
        const fields = parsed as Readonly<Record<string, unknown>>;
        const id = fields.id;
        if (typeof id !== 'number') return;
        if (fields.kind === 'evaluate') {
          const expression = asString(fields.expression);
          // Only what the student confirmed counts: the eager previews and the autocompletion have no object
          // group and set `throwOnSideEffect`. The patch already filters them; this is the second check.
          const confirmed = fields.objectGroup === 'console' && fields.throwOnSideEffect !== true;
          if (confirmed && expression !== undefined && expression.trim() !== '') {
            onEvaluate(id, expression);
          }
        } else if (fields.kind === 'result') {
          onResult(id, fields);
        }
      } catch {
        deps.onError?.('a DevTools console message could not be read');
      }
    },
    reset: flushPending,
    dispose: flushPending,
  };
}
