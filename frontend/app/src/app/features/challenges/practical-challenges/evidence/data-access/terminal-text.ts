/**
 * Readable text of what a terminal captured.
 *
 * The capture keeps the control sequences of the shell: colours, the window title and the marks
 * VS Code's shell integration writes around every command (`OSC 633`). The backend stores the
 * escape and bell characters as their "control picture" symbols (U+241B, U+2407), so they reach the
 * screen as `␛]633;C` in front of the real output. None of that is output, so it is removed.
 */

/** Escape and bell, as the terminal wrote them or as the backend stored them. */
const ESCAPE = '(?:\\u001b|\\u241b)';
const BELL = '(?:\\u0007|\\u2407)';

/** A whole operating-system command (title, hyperlink, integration mark) with its terminator. */
const TERMINATED_OSC = new RegExp(
  `${ESCAPE}\\][^\\n\\u0007\\u2407\\u001b\\u241b]*(?:${BELL}|${ESCAPE}\\\\)`,
  'g',
);

/**
 * A shell-integration mark whose terminator was lost: only the mark itself goes (`D` also carries
 * the exit code), because the text right after it is the command's real output.
 */
const BARE_INTEGRATION_MARK = new RegExp(`${ESCAPE}\\](?:633|133);(?:D(?:;-?\\d+)?|[A-Z])`, 'g');

/** Colour, cursor and erase commands. */
const CSI = new RegExp(`${ESCAPE}\\[[0-9;?]*[ -/]*[@-~]`, 'g');

/** Any other escape or bell that is left, and the control characters that print nothing. */
const STRAY_CONTROL = new RegExp(
  `${ESCAPE}|${BELL}|[\\u0000-\\u0008\\u000b\\u000c\\u000e-\\u001a\\u001c-\\u001f\\u007f]`,
  'g',
);

/**
 * @param text what the terminal captured
 * @returns the text a person would have read on the terminal, one line break per line
 */
export function cleanTerminalText(text: string): string {
  return text
    .replace(TERMINATED_OSC, '')
    .replace(BARE_INTEGRATION_MARK, '')
    .replace(CSI, '')
    .replace(STRAY_CONTROL, '')
    .replace(/\r\n?/g, '\n');
}

/** One distinct message of the console of the preview, as the agent shortened it. */
export interface ConsoleLogEntry {
  readonly level?: string;
  readonly message?: string;
  readonly count?: number;
  readonly sourcePath?: string;
  readonly line?: number;
}

/**
 * The console of the preview as text, one line per distinct message: `[error] main.js:42  boom (×3)`.
 * A message that repeated shows its count only when it came more than once, and an entry the agent
 * could not locate has no origin. The level is written in words, so the line reads without colour.
 * @param entries the messages of the console, in the order they were written
 * @returns the text to show in a terminal-like block, or an empty string when there are none
 */
export function consoleText(entries: readonly ConsoleLogEntry[]): string {
  return entries
    .map(entry => {
      const origin = [entry.sourcePath, entry.line === undefined ? undefined : String(entry.line)]
        .filter(part => part !== undefined && part !== '')
        .join(':');
      const repeated = entry.count !== undefined && entry.count > 1 ? ` (×${entry.count})` : '';
      return `[${entry.level ?? 'log'}] ${origin === '' ? '' : `${origin}  `}${cleanTerminalText(
        entry.message ?? '',
      )}${repeated}`;
    })
    .join('\n');
}

/** One expression typed in the DevTools console of the preview, with what it returned. */
export interface DevtoolsCommandEntry {
  readonly expression?: string;
  readonly resultType?: string;
  readonly resultPreview?: string;
  readonly exception?: boolean;
}

/**
 * A DevTools console expression as terminal lines: `> expression`, then `< result` (the preview, or
 * the type when there is no preview), or `✖ error` when it threw. Without any result field the
 * response never arrived, so `noResult` is written instead.
 * @param entry the expression and its recorded outcome
 * @param noResult the text for an expression whose result was not recorded
 * @returns the text to show in a terminal-like block
 */
export function devtoolsCommandText(entry: DevtoolsCommandEntry, noResult: string): string {
  const input = `> ${cleanTerminalText(entry.expression ?? '')}`;
  const detail = entry.resultPreview ?? entry.resultType;
  if (entry.exception === true) {
    return `${input}\n✖ ${cleanTerminalText(detail ?? '')}`;
  }
  if (detail !== undefined) {
    return `${input}\n< ${cleanTerminalText(detail)}`;
  }
  return `${input}\n${noResult}`;
}
