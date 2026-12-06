import { describe, it, expect, vi, beforeEach } from 'vitest';
import {
  LineEditor,
  DEFAULT_PROMPT,
  MAX_HISTORY_ENTRIES,
  type TerminalIO,
  type LineEditorStrings,
} from './line-editor';

describe('LineEditor', () => {
  const defaultStrings: LineEditorStrings = {
    helpText: 'Available commands: help, clear, history, tpi-run, ls, tree, cat, git',
    helpSpecific: {
      help: 'help [command] - Show help for commands',
      clear: 'clear - Clear terminal screen',
      history: 'history - Show command history',
      'tpi-run': 'tpi-run build | tpi-run test [--class <FQN>] [--method <id>]',
      ls: 'ls [path] - List files in path',
      tree: 'tree [path] [--depth N] - Show directory tree',
      cat: 'cat <file> - Display file content',
      git: 'git status | git diff [path] | git log [-n N]',
    },
    unknownHelpTopic: (topic: string) => `Unknown help topic: ${topic}`,
    emptyHistory: 'No command history',
    invalidPasteControlChar: 'Paste rejected: contains control characters or newlines',
    lineTooLong: 'Line exceeds maximum allowed length of 512 bytes',
  };

  let mockIo: TerminalIO;
  let written: string[];

  beforeEach(() => {
    written = [];
    const writeSpy = vi.fn((data: string) => {
      written.push(data);
    });
    const submitSpy = vi.fn();
    const cancelSpy = vi.fn();
    const clearSpy = vi.fn();

    mockIo = {
      write: writeSpy,
      onSubmit: submitSpy,
      onCancel: cancelSpy,
      onClear: clearSpy,
    };
  });

  describe('Initialization and Prompt', () => {
    it('initializes with default prompt "tpi $ "', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      expect(mockIo.write).toHaveBeenCalledWith(DEFAULT_PROMPT);
      expect(DEFAULT_PROMPT).toBe('tpi $ ');
    });

    it('allows custom prompt if injected', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings, prompt: 'custom $ ' });
      editor.init();
      expect(mockIo.write).toHaveBeenCalledWith('custom $ ');
    });
  });

  describe('Basic Character Typing and Backspace', () => {
    it('echoes typed printable characters', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('a');
      editor.handleInput('b');
      editor.handleInput('c');
      expect(editor.getCurrentLine()).toBe('abc');
      expect(editor.getCursorPosition()).toBe(3);
    });

    it('handles Backspace when cursor is at the end', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('abc');
      editor.handleInput('\x7f'); // Backspace / DEL
      expect(editor.getCurrentLine()).toBe('ab');
      expect(editor.getCursorPosition()).toBe(2);
    });

    it('handles Backspace (\b or \x7f) at beginning of line (does nothing)', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('\x7f');
      expect(editor.getCurrentLine()).toBe('');
      expect(editor.getCursorPosition()).toBe(0);
    });

    it('handles Backspace in middle of line', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('abc');
      editor.handleInput('\x1b[D'); // Arrow Left -> cursor at 2 (between b and c)
      editor.handleInput('\x7f'); // Delete 'b'
      expect(editor.getCurrentLine()).toBe('ac');
      expect(editor.getCursorPosition()).toBe(1);
    });
  });

  describe('Cursor Navigation: Left, Right, Home, End', () => {
    it('moves cursor left and right', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('abc');
      expect(editor.getCursorPosition()).toBe(3);

      editor.handleInput('\x1b[D'); // Left
      expect(editor.getCursorPosition()).toBe(2);

      editor.handleInput('\x1b[D'); // Left
      expect(editor.getCursorPosition()).toBe(1);

      editor.handleInput('\x1b[C'); // Right
      expect(editor.getCursorPosition()).toBe(2);

      // Cannot move right past end
      editor.handleInput('\x1b[C');
      editor.handleInput('\x1b[C');
      expect(editor.getCursorPosition()).toBe(3);

      // Cannot move left past 0
      editor.handleInput('\x1b[D');
      editor.handleInput('\x1b[D');
      editor.handleInput('\x1b[D');
      editor.handleInput('\x1b[D');
      expect(editor.getCursorPosition()).toBe(0);
    });

    it('moves cursor to Home (beginning) and End', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('hello world');

      // Home: \x1b[H or \x1b[1~ or \x01 (Ctrl+A)
      editor.handleInput('\x1b[H');
      expect(editor.getCursorPosition()).toBe(0);

      // End: \x1b[F or \x1b[4~ or \x05 (Ctrl+E)
      editor.handleInput('\x1b[F');
      expect(editor.getCursorPosition()).toBe(11);
    });

    it('supports alternate Home/End sequences (\x1b[1~ and \x1b[4~)', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('foo');
      editor.handleInput('\x1b[1~'); // Home
      expect(editor.getCursorPosition()).toBe(0);
      editor.handleInput('\x1b[4~'); // End
      expect(editor.getCursorPosition()).toBe(3);
    });
  });

  describe('Typing in middle of line (insertion)', () => {
    it('inserts characters at cursor position', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('ac');
      editor.handleInput('\x1b[D'); // Left
      editor.handleInput('b');
      expect(editor.getCurrentLine()).toBe('abc');
      expect(editor.getCursorPosition()).toBe(2);
    });
  });

  describe('Escape sequence immunity', () => {
    it('does not execute typed escape sequences as commands or terminal escapes', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      // If user pastes or types an escape sequence that is not navigation, it should not break the editor
      // Specifically, any arbitrary escape sequence or non-navigation sequence should not be interpreted as raw escapes
      editor.handleInput('\x1b[31m'); // Red ANSI code - should not style terminal or corrupt state
      // It should either be ignored or not crash, cursor stays safe
      expect(editor.getCurrentLine()).toBe('');
    });
  });

  describe('Line byte limit (512 bytes)', () => {
    it('enforces 512 bytes maximum limit on input line', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      const chunk = 'a'.repeat(510);
      editor.handleInput(chunk);
      expect(editor.getCurrentLine().length).toBe(510);

      editor.handleInput('bc'); // 512 bytes
      expect(editor.getCurrentLine().length).toBe(512);

      // 513th byte should be rejected and warning printed or discarded
      editor.handleInput('d');
      expect(editor.getCurrentLine().length).toBe(512);
      expect(editor.getCurrentLine()).toBe(chunk + 'bc');
    });

    it('calculates bytes correctly with UTF-8 characters', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      // 'ñ' is 2 bytes in UTF-8
      const nTilde = 'ñ';
      const chunk = 'a'.repeat(510);
      editor.handleInput(chunk);
      // Inserting 2-byte character when 510 bytes exist should succeed (512 bytes)
      editor.handleInput(nTilde);
      expect(editor.getCurrentLine().length).toBe(511); // 510 'a' + 1 'ñ'

      // Next byte should be rejected
      editor.handleInput('x');
      expect(editor.getCurrentLine().length).toBe(511);
    });
  });

  describe('Pasting handling', () => {
    it('accepts safe pasted text', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handlePaste('tpi-run test --class MyTest');
      expect(editor.getCurrentLine()).toBe('tpi-run test --class MyTest');
    });

    it('rejects pasted text if it contains newlines (\n or \r)', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handlePaste('tpi-run build\nrm -rf /');
      expect(editor.getCurrentLine()).toBe('');
      expect(mockIo.write).toHaveBeenCalledWith(
        expect.stringContaining(defaultStrings.invalidPasteControlChar),
      );
    });

    it('rejects pasted text if it contains control characters (C0, C1, DEL)', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handlePaste('ls \x00 test');
      expect(editor.getCurrentLine()).toBe('');
      expect(mockIo.write).toHaveBeenCalledWith(
        expect.stringContaining(defaultStrings.invalidPasteControlChar),
      );
    });

    it('rejects paste if resulting line would exceed 512 bytes', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handlePaste('a'.repeat(513));
      expect(editor.getCurrentLine()).toBe('');
      expect(mockIo.write).toHaveBeenCalledWith(
        expect.stringContaining(defaultStrings.lineTooLong),
      );
    });
  });

  describe('Submitting commands (Enter / Return)', () => {
    it('submits line on \r or \n and resets buffer and prompt', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('tpi-run build');
      editor.handleInput('\r');

      expect(mockIo.onSubmit).toHaveBeenCalledWith('tpi-run build');
      expect(editor.getCurrentLine()).toBe('');
      expect(editor.getCursorPosition()).toBe(0);
    });

    it('submits empty line without calling onSubmit, just prints newline and prompt', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('\r');

      expect(mockIo.onSubmit).not.toHaveBeenCalled();
      expect(editor.getCurrentLine()).toBe('');
    });

    it('adds submitted non-empty command to history', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('ls src');
      editor.handleInput('\r');

      expect(editor.getHistory()).toEqual(['ls src']);
    });

    it('does not add duplicate consecutive commands to history', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('ls');
      editor.handleInput('\r');
      editor.handleInput('ls');
      editor.handleInput('\r');

      expect(editor.getHistory()).toEqual(['ls']);
    });
  });

  describe('Local commands: help, clear, history', () => {
    it('handles "clear" locally without calling onSubmit', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('clear');
      editor.handleInput('\r');

      expect(mockIo.onSubmit).not.toHaveBeenCalled();
      expect(mockIo.onClear).toHaveBeenCalled();
      // Should also be in history
      expect(editor.getHistory()).toEqual(['clear']);
    });

    it('handles "history" locally without calling onSubmit', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('ls');
      editor.handleInput('\r');
      editor.handleInput('history');
      editor.handleInput('\r');

      expect(mockIo.onSubmit).toHaveBeenCalledTimes(1);
      expect(mockIo.onSubmit).toHaveBeenCalledWith('ls');
      expect(mockIo.write).toHaveBeenCalledWith(expect.stringContaining('1  ls'));
    });

    it('handles "help" locally without calling onSubmit', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('help');
      editor.handleInput('\r');

      expect(mockIo.onSubmit).not.toHaveBeenCalled();
      expect(mockIo.write).toHaveBeenCalledWith(expect.stringContaining(defaultStrings.helpText));
    });

    it('handles "help <cmd>" locally for whitelisted commands', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('help tpi-run');
      editor.handleInput('\r');

      expect(mockIo.onSubmit).not.toHaveBeenCalled();
      expect(mockIo.write).toHaveBeenCalledWith(expect.stringContaining('tpi-run build'));
    });

    it('handles "help <unknown>" with unknownHelpTopic string', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('help unknownCmd');
      editor.handleInput('\r');

      expect(mockIo.onSubmit).not.toHaveBeenCalled();
      expect(mockIo.write).toHaveBeenCalledWith(
        expect.stringContaining(defaultStrings.unknownHelpTopic('unknownCmd')),
      );
    });
  });

  describe('History Navigation (Up/Down arrows, max 100)', () => {
    it('navigates through history using Up and Down arrow keys', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();

      editor.handleInput('cmd1');
      editor.handleInput('\r');
      editor.handleInput('cmd2');
      editor.handleInput('\r');

      // Arrow Up -> cmd2
      editor.handleInput('\x1b[A');
      expect(editor.getCurrentLine()).toBe('cmd2');

      // Arrow Up -> cmd1
      editor.handleInput('\x1b[A');
      expect(editor.getCurrentLine()).toBe('cmd1');

      // Arrow Up again stays at cmd1
      editor.handleInput('\x1b[A');
      expect(editor.getCurrentLine()).toBe('cmd1');

      // Arrow Down -> cmd2
      editor.handleInput('\x1b[B');
      expect(editor.getCurrentLine()).toBe('cmd2');

      // Arrow Down -> back to empty current buffer
      editor.handleInput('\x1b[B');
      expect(editor.getCurrentLine()).toBe('');
    });

    it('preserves draft buffer when navigating up into history and back down', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();

      editor.handleInput('cmd1');
      editor.handleInput('\r');

      editor.handleInput('my draft');
      // Arrow Up
      editor.handleInput('\x1b[A');
      expect(editor.getCurrentLine()).toBe('cmd1');

      // Arrow Down
      editor.handleInput('\x1b[B');
      expect(editor.getCurrentLine()).toBe('my draft');
    });

    it('caps history at 100 entries', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();

      for (let i = 1; i <= 105; i++) {
        editor.handleInput(`cmd${i}`);
        editor.handleInput('\r');
      }

      expect(editor.getHistory().length).toBe(MAX_HISTORY_ENTRIES);
      expect(MAX_HISTORY_ENTRIES).toBe(100);
      expect(editor.getHistory()[0]).toBe('cmd6');
      expect(editor.getHistory()[99]).toBe('cmd105');
    });

    it('shows empty history message when history command runs on empty history', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('history');
      editor.handleInput('\r');

      expect(mockIo.write).toHaveBeenCalledWith(
        expect.stringContaining(defaultStrings.emptyHistory),
      );
    });
  });

  describe('Additional Navigation and Key sequences', () => {
    it('supports SS3 sequences (\\x1bOH and \\x1bOF)', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('hello');
      editor.handleInput('\x1bOH'); // Home
      expect(editor.getCursorPosition()).toBe(0);
      editor.handleInput('\x1bOF'); // End
      expect(editor.getCursorPosition()).toBe(5);
    });

    it('supports forward delete (\\x1b[3~)', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('abcd');
      editor.handleInput('\x1b[D'); // Left -> between c and d (pos 3)
      editor.handleInput('\x1b[D'); // Left -> between b and c (pos 2)
      editor.handleInput('\x1b[3~'); // Forward delete 'c'
      expect(editor.getCurrentLine()).toBe('abd');
      expect(editor.getCursorPosition()).toBe(2);

      // At end of line, forward delete does nothing
      editor.handleInput('\x1b[C'); // Pos 3 (end)
      editor.handleInput('\x1b[3~');
      expect(editor.getCurrentLine()).toBe('abd');
    });

    it('supports Ctrl+A and Ctrl+E', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('test line');
      editor.handleInput('\x01'); // Ctrl+A
      expect(editor.getCursorPosition()).toBe(0);
      editor.handleInput('\x05'); // Ctrl+E
      expect(editor.getCursorPosition()).toBe(9);
    });
  });

  describe('Control Keys: Ctrl+C and Ctrl+L', () => {
    it('discards current line on Ctrl+C (\x03) when no command is running', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('partial line');
      editor.handleInput('\x03'); // Ctrl+C

      expect(mockIo.onCancel).not.toHaveBeenCalled();
      expect(editor.getCurrentLine()).toBe('');
      expect(editor.getCursorPosition()).toBe(0);
      expect(mockIo.write).toHaveBeenCalledWith('^C\r\n' + DEFAULT_PROMPT);
    });

    it('requests cancel on Ctrl+C (\x03) when command is running', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.setRunning(true);
      editor.handleInput('\x03'); // Ctrl+C

      expect(mockIo.onCancel).toHaveBeenCalled();
    });

    it('triggers clear screen on Ctrl+L (\x0c) and redraws prompt and current line', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('echo hello');
      editor.handleInput('\x0c'); // Ctrl+L

      expect(mockIo.onClear).toHaveBeenCalled();
      expect(editor.getCurrentLine()).toBe('echo hello');
    });
  });

  describe('Tab Autocompletion (commands, flags, paths)', () => {
    it('autocompletes unique command prefix', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('cle');
      editor.handleInput('\t');

      expect(editor.getCurrentLine()).toBe('clear ');
    });

    it('autocompletes common prefix when multiple commands match', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      // Suppose 'git' vs 'cat' vs 'tree' etc.
      // What about 't'? 'tree' and 'tpi-run'
      editor.handleInput('t');
      editor.handleInput('\t');
      // Common prefix is 't' - shows suggestions
      expect(mockIo.write).toHaveBeenCalledWith(expect.stringContaining('tree'));
      expect(mockIo.write).toHaveBeenCalledWith(expect.stringContaining('tpi-run'));
      expect(editor.getCurrentLine()).toBe('t');
    });

    it('autocompletes flags for known command', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('tpi-run test --c');
      editor.handleInput('\t');

      expect(editor.getCurrentLine()).toBe('tpi-run test --class ');
    });

    it('autocompletes subcommands for known command (e.g. tpi-run b -> build, git st -> status)', () => {
      const editor = new LineEditor({ io: mockIo, strings: defaultStrings });
      editor.init();
      editor.handleInput('tpi-run bu');
      editor.handleInput('\t');

      expect(editor.getCurrentLine()).toBe('tpi-run build ');

      editor.handleInput('\r');
      editor.handleInput('git st');
      editor.handleInput('\t');
      expect(editor.getCurrentLine()).toBe('git status ');
    });

    it('autocompletes common path prefix when multiple paths share a longer prefix', () => {
      const pathProvider = vi.fn().mockReturnValue(['src/models/user.ts', 'src/models/account.ts']);
      const editor = new LineEditor({
        io: mockIo,
        strings: defaultStrings,
        pathProvider,
      });
      editor.init();

      editor.handleInput('cat src/m');
      editor.handleInput('\t');

      expect(editor.getCurrentLine()).toBe('cat src/models/');
    });

    it('autocompletes paths using injected path provider', () => {
      const pathProvider = vi.fn().mockReturnValue(['src/index.ts', 'src/main.ts', 'package.json']);
      const editor = new LineEditor({
        io: mockIo,
        strings: defaultStrings,
        pathProvider,
      });
      editor.init();

      editor.handleInput('cat pac');
      editor.handleInput('\t');

      expect(pathProvider).toHaveBeenCalled();
      expect(editor.getCurrentLine()).toBe('cat package.json ');
    });

    it('autocompletes path prefix with multiple matches', () => {
      const pathProvider = vi.fn().mockReturnValue(['src/index.ts', 'src/main.ts', 'README.md']);
      const editor = new LineEditor({
        io: mockIo,
        strings: defaultStrings,
        pathProvider,
      });
      editor.init();

      editor.handleInput('cat src/');
      editor.handleInput('\t');

      expect(editor.getCurrentLine()).toBe('cat src/');
      expect(mockIo.write).toHaveBeenCalledWith(expect.stringContaining('src/index.ts'));
      expect(mockIo.write).toHaveBeenCalledWith(expect.stringContaining('src/main.ts'));
    });
  });
});
