/**
 * Terminal I/O interface for decoupling LineEditor from xterm.js or any terminal implementation.
 */
export interface TerminalIO {
  write: (data: string) => void;
  onSubmit: (line: string) => void;
  onCancel: () => void;
  onClear: () => void;
}

/**
 * Injected localized strings so line-editor doesn't directly depend on i18n files.
 */
export interface LineEditorStrings {
  helpText: string;
  helpSpecific: Record<string, string>;
  unknownHelpTopic: (topic: string) => string;
  emptyHistory: string;
  invalidPasteControlChar: string;
  lineTooLong: string;
}

/**
 * Path provider for Tab autocompletion of file/directory paths.
 */
export type PathProvider = () => string[] | Promise<string[]>;

export interface LineEditorOptions {
  io: TerminalIO;
  strings: LineEditorStrings;
  prompt?: string | undefined;
  pathProvider?: PathProvider | undefined;
}

export const DEFAULT_PROMPT = 'tpi $ ';
export const MAX_LINE_BYTES = 512;
export const MAX_HISTORY_ENTRIES = 100;

/**
 * Command whitelist definition per PLAN §3.
 * Renderer copy for UX / auto-complete / help only. The guest is the authority.
 */
export interface WhitelistedCommandSpec {
  name: string;
  subcommands?: string[] | undefined;
  flags?: string[] | undefined;
}

export const WHITELISTED_COMMANDS: WhitelistedCommandSpec[] = [
  { name: 'help' },
  { name: 'clear' },
  { name: 'history' },
  {
    name: 'tpi-run',
    subcommands: ['build', 'test', 'run', 'install'],
    flags: ['--class', '--method'],
  },
  { name: 'mvn', subcommands: ['compile', 'test', 'package', 'clean'], flags: ['-q', '-Dtest='] },
  { name: 'npm', subcommands: ['test', 'start', 'run', 'ci', 'install'] },
  { name: 'ls' },
  { name: 'tree', flags: ['--depth'] },
  { name: 'cat' },
  { name: 'git', subcommands: ['status', 'diff', 'log'], flags: ['-n'] },
];

const ANSI_CLEAR_LINE_AND_RESET = '\r\x1b[2K';
const textEncoder = new TextEncoder();

export class LineEditor {
  private io: TerminalIO;
  private strings: LineEditorStrings;
  private prompt: string;
  private pathProvider: PathProvider | undefined;

  private buffer = '';
  private cursorPos = 0;
  private history: string[] = [];
  private historyIndex = -1;
  private draftBuffer = '';
  private isRunning = false;

  constructor(options: LineEditorOptions) {
    this.io = options.io;
    this.strings = options.strings;
    this.prompt = options.prompt ?? DEFAULT_PROMPT;
    this.pathProvider = options.pathProvider;
  }

  public init(): void {
    this.io.write(this.prompt);
  }

  public setRunning(running: boolean): void {
    this.isRunning = running;
  }

  public getCurrentLine(): string {
    return this.buffer;
  }

  public getCursorPosition(): number {
    return this.cursorPos;
  }

  public getHistory(): string[] {
    return [...this.history];
  }

  public resetLine(promptAgain = true): void {
    this.buffer = '';
    this.cursorPos = 0;
    this.historyIndex = -1;
    this.draftBuffer = '';
    if (promptAgain) {
      this.io.write(this.prompt);
    }
  }

  /** Redraws the current prompt and editable line after asynchronous terminal output. */
  public redraw(): void {
    this.renderLine();
  }

  public handlePaste(text: string): boolean {
    for (let i = 0; i < text.length; i++) {
      const code = text.charCodeAt(i);
      if (code < 32 || (code >= 127 && code <= 159)) {
        this.io.write(`\r\n${this.strings.invalidPasteControlChar}\r\n`);
        this.renderLine();
        return false;
      }
    }

    const proposed =
      this.buffer.slice(0, this.cursorPos) + text + this.buffer.slice(this.cursorPos);
    if (textEncoder.encode(proposed).length > MAX_LINE_BYTES) {
      this.io.write(`\r\n${this.strings.lineTooLong}\r\n`);
      this.renderLine();
      return false;
    }

    this.buffer = proposed;
    this.cursorPos += text.length;
    this.renderLine();
    return true;
  }

  public handleInput(data: string): void {
    let i = 0;
    while (i < data.length) {
      if (data.charCodeAt(i) === 0x1b) {
        const seq = this.matchEscapeSequence(data, i);
        if (seq) {
          this.processEscapeSequence(seq);
          i += seq.length;
          continue;
        } else {
          i++;
          continue;
        }
      }

      const char = data[i];
      if (char === undefined) {
        i++;
        continue;
      }
      const code = data.charCodeAt(i);

      if (code === 0x03) {
        this.handleCtrlC();
      } else if (code === 0x0c) {
        this.handleCtrlL();
      } else if (code === 0x01) {
        this.cursorPos = 0;
        this.renderLine();
      } else if (code === 0x05) {
        this.cursorPos = this.buffer.length;
        this.renderLine();
      } else if (char === '\r' || char === '\n') {
        this.handleEnter();
      } else if (char === '\t') {
        this.handleTab();
      } else if (code === 0x7f || char === '\b') {
        this.handleBackspace();
      } else if (code >= 32) {
        this.insertCharacter(char);
      }
      i++;
    }
  }

  private matchEscapeSequence(data: string, start: number): string | null {
    if (data[start] !== '\x1b') return null;
    const rest = data.slice(start);

    if (rest.startsWith('\x1b[')) {
      if (rest.startsWith('\x1b[A')) return '\x1b[A';
      if (rest.startsWith('\x1b[B')) return '\x1b[B';
      if (rest.startsWith('\x1b[C')) return '\x1b[C';
      if (rest.startsWith('\x1b[D')) return '\x1b[D';
      if (rest.startsWith('\x1b[H')) return '\x1b[H';
      if (rest.startsWith('\x1b[F')) return '\x1b[F';
      if (rest.startsWith('\x1b[1~')) return '\x1b[1~';
      if (rest.startsWith('\x1b[4~')) return '\x1b[4~';
      if (rest.startsWith('\x1b[3~')) return '\x1b[3~';

      // Other CSI sequences (e.g. colors, modes) - match without regex control char warning
      let idx = 2;
      while (idx < rest.length) {
        const c = rest[idx];
        if (c !== undefined && ((c >= '0' && c <= '9') || c === ';')) {
          idx++;
        } else {
          break;
        }
      }
      if (idx < rest.length) {
        const terminator = rest[idx];
        if (
          terminator !== undefined &&
          ((terminator >= 'a' && terminator <= 'z') ||
            (terminator >= 'A' && terminator <= 'Z') ||
            terminator === '~')
        ) {
          return rest.slice(0, idx + 1);
        }
      }
    }

    if (rest.startsWith('\x1bO')) {
      if (rest.startsWith('\x1bOH')) return '\x1bOH';
      if (rest.startsWith('\x1bOF')) return '\x1bOF';
      if (rest.length >= 3) {
        const c = rest[2];
        if (c !== undefined && ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) {
          return rest.slice(0, 3);
        }
      }
    }

    return null;
  }

  private processEscapeSequence(seq: string): void {
    switch (seq) {
      case '\x1b[A':
        this.navigateHistory(-1);
        break;
      case '\x1b[B':
        this.navigateHistory(1);
        break;
      case '\x1b[C':
        if (this.cursorPos < this.buffer.length) {
          this.cursorPos++;
          this.renderLine();
        }
        break;
      case '\x1b[D':
        if (this.cursorPos > 0) {
          this.cursorPos--;
          this.renderLine();
        }
        break;
      case '\x1b[H':
      case '\x1b[1~':
      case '\x1bOH':
        this.cursorPos = 0;
        this.renderLine();
        break;
      case '\x1b[F':
      case '\x1b[4~':
      case '\x1bOF':
        this.cursorPos = this.buffer.length;
        this.renderLine();
        break;
      case '\x1b[3~':
        if (this.cursorPos < this.buffer.length) {
          this.buffer =
            this.buffer.slice(0, this.cursorPos) + this.buffer.slice(this.cursorPos + 1);
          this.renderLine();
        }
        break;
      default:
        break;
    }
  }

  private insertCharacter(char: string): void {
    const proposed =
      this.buffer.slice(0, this.cursorPos) + char + this.buffer.slice(this.cursorPos);
    if (textEncoder.encode(proposed).length > MAX_LINE_BYTES) {
      return;
    }
    this.buffer = proposed;
    this.cursorPos += char.length;
    this.renderLine();
  }

  private handleBackspace(): void {
    if (this.cursorPos > 0) {
      this.buffer = this.buffer.slice(0, this.cursorPos - 1) + this.buffer.slice(this.cursorPos);
      this.cursorPos--;
      this.renderLine();
    }
  }

  private handleCtrlC(): void {
    if (this.isRunning) {
      this.io.onCancel();
      return;
    }
    this.io.write('^C\r\n' + this.prompt);
    this.buffer = '';
    this.cursorPos = 0;
    this.historyIndex = -1;
    this.draftBuffer = '';
  }

  private handleCtrlL(): void {
    this.io.onClear();
    this.renderLine();
  }

  private handleEnter(): void {
    const line = this.buffer.trim();
    this.io.write('\r\n');

    if (!line) {
      this.resetLine(true);
      return;
    }

    const currentLine = this.buffer;
    this.buffer = '';
    this.cursorPos = 0;
    this.historyIndex = -1;
    this.draftBuffer = '';

    if (this.executeLocalCommand(line)) {
      if (this.history.length === 0 || this.history[this.history.length - 1] !== line) {
        this.history.push(line);
        if (this.history.length > MAX_HISTORY_ENTRIES) {
          this.history.shift();
        }
      }
      this.io.write(this.prompt);
      return;
    }

    if (this.history.length === 0 || this.history[this.history.length - 1] !== line) {
      this.history.push(line);
      if (this.history.length > MAX_HISTORY_ENTRIES) {
        this.history.shift();
      }
    }

    this.io.onSubmit(currentLine);
  }

  private executeLocalCommand(line: string): boolean {
    const tokens = line.split(/\s+/).filter(Boolean);
    const cmd = tokens[0];

    if (cmd === 'clear') {
      this.io.onClear();
      return true;
    }

    if (cmd === 'history') {
      if (this.history.length === 0) {
        this.io.write(this.strings.emptyHistory + '\r\n');
      } else {
        const out = this.history.map((h, idx) => `  ${idx + 1}  ${h}`).join('\r\n');
        this.io.write(out + '\r\n');
      }
      return true;
    }

    if (cmd === 'help') {
      if (tokens.length === 1) {
        this.io.write(this.strings.helpText + '\r\n');
      } else {
        const topic = tokens[1];
        if (topic !== undefined) {
          const spec = Object.prototype.hasOwnProperty.call(this.strings.helpSpecific, topic)
            ? this.strings.helpSpecific[topic]
            : undefined;
          if (typeof spec === 'string') {
            this.io.write(spec + '\r\n');
          } else {
            this.io.write(this.strings.unknownHelpTopic(topic) + '\r\n');
          }
        }
      }
      return true;
    }

    return false;
  }

  private navigateHistory(direction: number): void {
    if (this.history.length === 0) return;

    if (this.historyIndex === -1) {
      this.draftBuffer = this.buffer;
    }

    if (direction < 0) {
      if (this.historyIndex === -1) {
        this.historyIndex = this.history.length - 1;
      } else if (this.historyIndex > 0) {
        this.historyIndex--;
      }
      this.buffer = this.history[this.historyIndex] ?? '';
      this.cursorPos = this.buffer.length;
      this.renderLine();
    } else {
      if (this.historyIndex !== -1) {
        if (this.historyIndex < this.history.length - 1) {
          this.historyIndex++;
          this.buffer = this.history[this.historyIndex] ?? '';
        } else {
          this.historyIndex = -1;
          this.buffer = this.draftBuffer;
        }
        this.cursorPos = this.buffer.length;
        this.renderLine();
      }
    }
  }

  private handleTab(): void {
    const prefix = this.buffer.slice(0, this.cursorPos);
    const tokens = prefix.split(/\s+/);
    const lastToken = tokens[tokens.length - 1] ?? '';
    const isFirstToken = tokens.length <= 1;

    let candidates: string[] = [];

    if (isFirstToken) {
      candidates = WHITELISTED_COMMANDS.map((c) => c.name).filter((name) =>
        name.startsWith(lastToken),
      );
    } else {
      const baseCmdName = tokens[0];
      const cmdSpec = WHITELISTED_COMMANDS.find((c) => c.name === baseCmdName);

      if (lastToken.startsWith('-')) {
        if (cmdSpec?.flags) {
          candidates = cmdSpec.flags.filter((flag) => flag.startsWith(lastToken));
        }
      } else if (
        cmdSpec?.subcommands &&
        tokens.length === 2 &&
        tokens[1] !== undefined &&
        !tokens[1].startsWith('-')
      ) {
        candidates = cmdSpec.subcommands.filter((sub) => sub.startsWith(lastToken));
      } else {
        if (this.pathProvider) {
          const res = this.pathProvider();
          const paths = Array.isArray(res) ? res : [];
          candidates = paths.filter((p) => p.startsWith(lastToken));
        }
      }
    }

    if (candidates.length === 0) {
      return;
    }

    if (candidates.length === 1) {
      const match = candidates[0];
      if (match !== undefined) {
        const completion = match.slice(lastToken.length) + ' ';
        this.insertString(completion);
      }
    } else {
      const common = this.findLongestCommonPrefix(candidates);
      if (common.length > lastToken.length) {
        const extra = common.slice(lastToken.length);
        this.insertString(extra);
      } else {
        this.io.write('\r\n' + candidates.join('  ') + '\r\n');
        this.renderLine();
      }
    }
  }

  private insertString(str: string): void {
    const proposed = this.buffer.slice(0, this.cursorPos) + str + this.buffer.slice(this.cursorPos);
    if (textEncoder.encode(proposed).length > MAX_LINE_BYTES) return;
    this.buffer = proposed;
    this.cursorPos += str.length;
    this.renderLine();
  }

  private findLongestCommonPrefix(strings: string[]): string {
    if (strings.length === 0) return '';
    let prefix = strings[0] ?? '';
    for (let i = 1; i < strings.length; i++) {
      const current = strings[i];
      if (current === undefined) continue;
      while (!current.startsWith(prefix)) {
        prefix = prefix.slice(0, -1);
        if (prefix === '') return '';
      }
    }
    return prefix;
  }

  private renderLine(): void {
    let out = ANSI_CLEAR_LINE_AND_RESET + this.prompt + this.buffer;
    const charsAfterCursor = this.buffer.length - this.cursorPos;
    if (charsAfterCursor > 0) {
      out += `\x1b[${charsAfterCursor}D`;
    }
    this.io.write(out);
  }
}
