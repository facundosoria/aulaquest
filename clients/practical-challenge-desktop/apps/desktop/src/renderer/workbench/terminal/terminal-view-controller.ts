import { Terminal, type ITerminalOptions, type ITheme } from '@xterm/xterm';
import type { TpiApi } from '../../../shared/ipc';
import { t } from '../../i18n';
import { createAnsiSanitizer, type AnsiSanitizer } from './ansi-sanitizer';
import {
  LineEditor,
  DEFAULT_PROMPT,
  type LineEditorStrings,
  type PathProvider,
} from './line-editor';
import { saveOpenEditors } from '../vscode/editor-saver';
import { registerTerminalRunner } from './terminal-runner';

export type TerminalState =
  | 'loading'
  | 'empty'
  | 'ready'
  | 'running'
  | 'recoverable-error'
  | 'blocking-error'
  | 'offline'
  | 'read-only';

export interface TerminalViewControllerOptions {
  api: TpiApi;
  container: HTMLElement;
  terminalFactory?: (options: ITerminalOptions) => Terminal;
  screenReaderMode?: boolean;
}

/** Room kept for the xterm scrollbar when fitting. */
const SCROLLBAR_WIDTH_PX = 14;

export const MAX_VIEW_BYTES_PER_COMMAND = 2 * 1024 * 1024; // 2 MiB per command

/**
 * The main process runs one command at a time, at most two per second, and the workbench also runs
 * its own (the Git status of the Source Control panel). A command that collides with one of those is
 * tried again for a moment instead of failing.
 */
const RETRYABLE_EXEC_ERROR = /busy|ocupado|rate limit/i;
export const EXEC_RETRY_ATTEMPTS = 5;
export const EXEC_RETRY_DELAY_MS = 600;

const GUEST_ERROR_COPY: Readonly<Record<string, string>> = {
  'sin-cambios': 'No hay cambios para guardar.',
  'rama-no-permitida': 'No está permitido realizar cambios en esta rama.',
  'ruta-invalida': 'La ruta indicada no es válida.',
  'no-existe': 'El archivo o directorio no existe.',
  'error-git': 'Ocurrió un error al trabajar con Git.',
  ocupado: 'Hay un comando en curso. Esperá a que termine o cancelalo con Ctrl+C.',
  'comando-no-permitido': 'Ese comando no está permitido.',
  'sintaxis-no-permitida': 'Esa sintaxis no está permitida.',
  'argumento-invalido': 'El comando tiene argumentos no válidos.',
};

function translateGuestOutput(data: string): string {
  return data.replace(
    /(^|\n)(sin-cambios|rama-no-permitida|ruta-invalida|no-existe|error-git|ocupado|comando-no-permitido|sintaxis-no-permitida|argumento-invalido)(?=\n|$)/g,
    (_match, prefix: string, code: string) => `${prefix}${GUEST_ERROR_COPY[code] ?? code}`,
  );
}

/** xterm cannot resolve CSS variables, so the UI Kit tokens are read from the computed style. */
const THEME_TOKENS = {
  background: '--bg',
  foreground: '--fg',
  cursor: '--accent',
  cursorAccent: '--bg',
  selectionBackground: '--border-subtle',
  black: '--bg-app',
  red: '--accent-danger',
  green: '--accent-success',
  yellow: '--accent-gold',
  blue: '--accent-secondary',
  magenta: '--accent-primary',
  cyan: '--accent-secondary',
  white: '--text-primary',
  brightBlack: '--text-muted',
  brightRed: '--text-danger',
  brightGreen: '--accent-success',
  brightYellow: '--accent-gold',
  brightBlue: '--accent-secondary',
  brightMagenta: '--accent-hover',
  brightCyan: '--focus',
  brightWhite: '--text-primary',
} as const;

export function resolveTerminalTheme(): ITheme {
  const theme: Record<string, string> = {};
  if (typeof document === 'undefined' || typeof getComputedStyle === 'undefined') return theme;
  const style = getComputedStyle(document.documentElement);
  for (const [key, token] of Object.entries(THEME_TOKENS)) {
    const value = style.getPropertyValue(token).trim();
    if (value !== '') theme[key] = value;
  }
  return theme;
}

export class TerminalViewController {
  private api: TpiApi;
  private container: HTMLElement;
  private terminalFactory: (options: ITerminalOptions) => Terminal;
  private screenReaderMode: boolean;

  private terminal: Terminal | null = null;
  private lineEditor: LineEditor | null = null;
  private sanitizer: AnsiSanitizer | null = null;
  private unsubscribeOutput: (() => void) | null = null;
  private unregisterRunner: (() => void) | null = null;

  private state: TerminalState = 'loading';
  private activeExecId: string | null = null;
  private activeCommand = '';
  /**
   * A command of this terminal is running. Only then is the output drawn: the workbench runs commands
   * of its own through the same channel (Git status), and their output and end must not reach here.
   */
  private ownsExec = false;
  private currentCommandBytes = 0;
  private isTruncated = false;
  /** The cursor is at the start of a line, so a prompt can be drawn without a line break. */
  private atLineStart = true;
  private cachedFiles: string[] = [];
  private lastFilesFetch = 0;

  constructor(options: TerminalViewControllerOptions) {
    this.api = options.api;
    this.container = options.container;
    this.terminalFactory = options.terminalFactory ?? ((opts) => new Terminal(opts));
    this.screenReaderMode = options.screenReaderMode ?? false;
  }

  public mount(): void {
    const termOptions: ITerminalOptions = {
      allowProposedApi: false,
      linkHandler: null,
      scrollback: 5000,
      // The guest prints plain "\n"; without this xterm moves down but not back to column 0.
      convertEol: true,
      screenReaderMode: this.screenReaderMode,
      theme: resolveTerminalTheme(),
    };

    const term = this.terminalFactory(termOptions);
    this.terminal = term;
    term.open(this.container);

    // Strictly disable terminal pasting (bracketed paste, clipboard injection)
    term.paste = () => {
      // Disallow paste into terminal
    };
    if (term.textarea) {
      term.textarea.addEventListener(
        'paste',
        (e: Event) => {
          e.preventDefault();
          e.stopPropagation();
        },
        true,
      );
    }

    this.sanitizer = createAnsiSanitizer();

    const strings: LineEditorStrings = {
      helpText: t('workbench.terminal.helpText'),
      helpSpecific: {
        help: t('workbench.terminal.help.help'),
        clear: t('workbench.terminal.help.clear'),
        history: t('workbench.terminal.help.history'),
        'tpi-run': t('workbench.terminal.help.tpi-run'),
        mvn: t('workbench.terminal.help.mvn'),
        npm: t('workbench.terminal.help.npm'),
        ls: t('workbench.terminal.help.ls'),
        tree: t('workbench.terminal.help.tree'),
        cat: t('workbench.terminal.help.cat'),
        git: t('workbench.terminal.help.git'),
      },
      unknownHelpTopic: (topic: string) => t('workbench.terminal.unknownHelpTopic', { topic }),
      emptyHistory: t('workbench.terminal.emptyHistory'),
      invalidPasteControlChar: t('workbench.terminal.invalidPasteControlChar'),
      lineTooLong: t('workbench.terminal.lineTooLong'),
    };

    const pathProvider: PathProvider = () => {
      const now = Date.now();
      if (now - this.lastFilesFetch > 5000) {
        this.lastFilesFetch = now;
        void this.api.workbench.listFiles().then(
          (files) => {
            this.cachedFiles = [...files];
          },
          () => {
            // ignore failure
          },
        );
      }
      return this.cachedFiles;
    };

    this.lineEditor = new LineEditor({
      io: {
        write: (data: string) => {
          this.terminal?.write(data);
        },
        onSubmit: (line: string) => {
          void this.handleLineSubmit(line);
        },
        onCancel: () => {
          this.handleCancel();
        },
        onClear: () => {
          this.terminal?.clear();
        },
      },
      strings,
      prompt: DEFAULT_PROMPT,
      pathProvider,
    });

    term.onData((data: string) => {
      if (
        this.state === 'read-only' ||
        this.state === 'offline' ||
        this.state === 'blocking-error'
      ) {
        return;
      }
      this.lineEditor?.handleInput(data);
    });

    this.unsubscribeOutput = this.api.workbench.terminal.onOutput((event: unknown) => {
      this.handleOutputEvent(event);
    });

    // Populate initial files cache
    void this.api.workbench.listFiles().then(
      (files) => {
        this.cachedFiles = [...files];
      },
      () => {},
    );

    this.unregisterRunner = registerTerminalRunner(
      (line) => this.runCommand(line),
      (text) => {
        this.terminal?.write(`\r\n${text}\r\n`);
        this.atLineStart = true;
        this.lineEditor?.redraw();
      },
    );

    this.setState('ready');
    this.lineEditor.init();
  }

  /**
   * Runs a command for the toolbar (Compilar, Probar) as if it had been typed: the line is echoed
   * after the prompt and its output is drawn here. A line being typed is dropped. Does nothing while
   * another command of this terminal runs or the terminal does not accept commands.
   */
  public async runCommand(line: string): Promise<boolean> {
    if (this.state !== 'ready' && this.state !== 'recoverable-error') {
      if (this.state === 'running') {
        this.terminal?.write(`\r\n${t('workbench.terminal.commandInProgress')}\r\n`);
        this.lineEditor?.redraw();
        return true;
      }
      return false;
    }
    this.terminal?.write(`\x1b[2K\r${DEFAULT_PROMPT}${line}\r\n`);
    this.lineEditor?.resetLine(false);
    await this.handleLineSubmit(line);
    return true;
  }

  /**
   * Resizes the terminal to the room its container has. The cell size is read from the rendered
   * screen (public DOM), so no addon and no private xterm API is needed. Does nothing before the
   * first render, when the container has no size.
   */
  public fit(): void {
    const term = this.terminal;
    const screen = this.container.querySelector<HTMLElement>('.xterm-screen');
    if (term === null || screen === null) return;
    const cellWidth = screen.offsetWidth / term.cols;
    const cellHeight = screen.offsetHeight / term.rows;
    const { clientWidth, clientHeight } = this.container;
    if (!(cellWidth > 0) || !(cellHeight > 0) || clientWidth === 0 || clientHeight === 0) return;
    // The container may have padding (the left margin of the text): only the inside is usable.
    const style =
      typeof getComputedStyle === 'undefined' ? undefined : getComputedStyle(this.container);
    const px = (value: string | undefined): number => parseFloat(value ?? '') || 0;
    const padX = px(style?.paddingLeft) + px(style?.paddingRight);
    const padY = px(style?.paddingTop) + px(style?.paddingBottom);
    const cols = Math.max(2, Math.floor((clientWidth - padX - SCROLLBAR_WIDTH_PX) / cellWidth));
    const rows = Math.max(1, Math.floor((clientHeight - padY) / cellHeight));
    if (cols !== term.cols || rows !== term.rows) term.resize(cols, rows);
  }

  public getState(): TerminalState {
    return this.state;
  }

  public setState(newState: TerminalState): void {
    this.state = newState;
    if (this.lineEditor) {
      this.lineEditor.setRunning(newState === 'running');
    }
  }

  public focus(): void {
    this.terminal?.focus();
  }

  public clear(): void {
    this.terminal?.clear();
  }

  public dispose(): void {
    this.unregisterRunner?.();
    this.unregisterRunner = null;
    if (this.unsubscribeOutput) {
      this.unsubscribeOutput();
      this.unsubscribeOutput = null;
    }
    if (this.terminal) {
      this.terminal.dispose();
      this.terminal = null;
    }
    this.lineEditor = null;
    this.sanitizer = null;
  }

  private async handleLineSubmit(line: string): Promise<void> {
    if (this.state === 'read-only' || this.state === 'offline' || this.state === 'blocking-error') {
      return;
    }

    this.setState('running');
    this.activeCommand = line;
    // The editor already moved to a new line after the typed command.
    this.atLineStart = true;
    this.activeExecId = null;
    this.currentCommandBytes = 0;
    this.isTruncated = false;

    try {
      // The command reads the files from the guest disk: write the editors' unsaved changes first.
      const saving = saveOpenEditors();
      if (saving !== undefined) await saving;
      await this.execWithRetry(line);
    } catch {
      this.ownsExec = false;
      this.setState('recoverable-error');
      const errNotice = `\r\n${t('workbench.terminal.recoverableError')}\r\n`;
      this.terminal?.write(errNotice);
      this.lineEditor?.resetLine(true);
      this.setState('ready');
    }
  }

  /**
   * Sends the command, trying again while the main process is busy with another command or over its
   * rate. This terminal owns the output from the attempt that is accepted on.
   */
  private async execWithRetry(line: string): Promise<void> {
    for (let attempt = 1; ; attempt += 1) {
      this.ownsExec = true;
      try {
        await this.api.workbench.terminal.exec(line);
        return;
      } catch (error) {
        this.ownsExec = false;
        const message = error instanceof Error ? error.message : String(error);
        if (attempt >= EXEC_RETRY_ATTEMPTS || !RETRYABLE_EXEC_ERROR.test(message)) throw error;
        await new Promise<void>((resolve) => setTimeout(resolve, EXEC_RETRY_DELAY_MS));
      }
    }
  }

  /** Writes command output and remembers whether it left the cursor at the start of a line. */
  private writeOutput(data: string): void {
    if (data === '') return;
    this.terminal?.write(data);
    this.atLineStart = data.endsWith('\n');
  }

  private handleCancel(): void {
    if (this.activeExecId) {
      void this.api.workbench.terminal.cancel(this.activeExecId);
    }
  }

  private handleOutputEvent(event: unknown): void {
    if (typeof event !== 'object' || event === null) return;
    const ev = event as {
      s?: string;
      t?: string;
      execId?: string;
      stream?: string;
      data?: string;
      exitCode?: number | null;
      terminatedBy?: string;
      truncated?: boolean;
      reason?: string;
    };

    if (ev.s !== 'runner') return;
    // Output and end of a command this terminal did not send (the workbench's own Git status).
    if (!this.ownsExec) return;

    if (ev.t === 'exec-output') {
      if (typeof ev.execId === 'string') {
        this.activeExecId = ev.execId;
      }

      if (this.isTruncated) {
        return;
      }

      const rawData = typeof ev.data === 'string' ? translateGuestOutput(ev.data) : '';
      const sanitized = this.sanitizer ? this.sanitizer.push(rawData) : rawData;

      const chunkBytes = new TextEncoder().encode(sanitized).length;
      if (this.currentCommandBytes + chunkBytes > MAX_VIEW_BYTES_PER_COMMAND) {
        const allowedBytes = Math.max(0, MAX_VIEW_BYTES_PER_COMMAND - this.currentCommandBytes);
        const encoded = new TextEncoder().encode(sanitized);
        const truncatedPiece = new TextDecoder('utf-8', { fatal: false }).decode(
          encoded.subarray(0, allowedBytes),
        );
        if (truncatedPiece) {
          this.writeOutput(truncatedPiece);
        }
        this.writeOutput(t('workbench.terminal.outputTruncated'));
        this.isTruncated = true;
        this.currentCommandBytes = MAX_VIEW_BYTES_PER_COMMAND;
        return;
      }

      this.currentCommandBytes += chunkBytes;
      this.writeOutput(sanitized);
    } else if (ev.t === 'exec-done') {
      if (this.sanitizer) {
        const remaining = this.sanitizer.flush();
        if (remaining && !this.isTruncated) {
          this.writeOutput(remaining);
        }
      }
      // The output of a command rarely ends with a line break: without it the prompt would be
      // drawn at the end of the last line of output.
      if (!this.atLineStart) {
        this.terminal?.write('\r\n');
        this.atLineStart = true;
      }
      const command = this.activeCommand;
      const succeeded = ev.terminatedBy === 'EXIT' && ev.exitCode === 0;
      let summary = '';
      if (ev.terminatedBy === 'EXIT' || ev.terminatedBy === 'SIGNAL') {
        if (command === 'tpi-run build')
          summary = succeeded
            ? t('workbench.terminal.summary.build.ok')
            : ev.terminatedBy === 'SIGNAL'
              ? t('workbench.terminal.summary.build.stopped')
              : t('workbench.terminal.summary.build.failed');
        if (command.startsWith('tpi-run test'))
          summary = succeeded
            ? t('workbench.terminal.summary.test.ok')
            : ev.terminatedBy === 'SIGNAL'
              ? t('workbench.terminal.summary.test.stopped')
              : t('workbench.terminal.summary.test.failed');
        if (command === 'tpi-run run')
          summary = succeeded
            ? t('workbench.terminal.summary.run.ok')
            : ev.exitCode === null
              ? t('workbench.terminal.summary.run.stopped')
              : t('workbench.terminal.summary.run.failed', { code: ev.exitCode ?? 1 });
      }
      if (summary) this.writeOutput(`${summary}\r\n`);
      this.activeCommand = '';

      this.activeExecId = null;
      this.ownsExec = false;
      this.currentCommandBytes = 0;
      this.isTruncated = false;
      this.setState('ready');
      this.lineEditor?.resetLine(true);
    }
  }
}
