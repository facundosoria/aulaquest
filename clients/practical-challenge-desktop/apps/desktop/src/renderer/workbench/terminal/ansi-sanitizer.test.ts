import { describe, expect, it } from 'vitest';
import fc from 'fast-check';
import { createAnsiSanitizer } from './ansi-sanitizer.js';

describe('createAnsiSanitizer', () => {
  it('allows plain printable text, newline, carriage return, and tab', () => {
    const sanitizer = createAnsiSanitizer();
    const input = 'Hello, World!\n\r\t123 $%^';
    expect(sanitizer.push(input)).toBe(input);
    expect(sanitizer.flush()).toBe('');
  });

  it('allows standard SGR color and styling sequences', () => {
    const sanitizer = createAnsiSanitizer();
    const input = '\x1b[31mRed\x1b[0m \x1b[1;32;40mBold Green on Black\x1b[m';
    expect(sanitizer.push(input)).toBe(input);
    expect(sanitizer.flush()).toBe('');
  });

  it('allows 256-color and 24-bit truecolor SGR sequences with semicolons or colons', () => {
    const sanitizer = createAnsiSanitizer();
    const input256 = '\x1b[38;5;196mHello\x1b[0m';
    expect(sanitizer.push(input256)).toBe(input256);

    const inputRgb = '\x1b[38;2;255;100;0mRGB\x1b[0m';
    expect(sanitizer.push(inputRgb)).toBe(inputRgb);

    const inputColon = '\x1b[38:2::255:100:0mColon RGB\x1b[0m';
    expect(sanitizer.push(inputColon)).toBe(inputColon);
  });

  it('discards OSC 52 clipboard sequences (both BEL and ST terminated)', () => {
    const sanitizer = createAnsiSanitizer();
    // OSC 52 with BEL
    const osc52Bel = '\x1b]52;c;SGVsbG8=\x07';
    expect(sanitizer.push(`before${osc52Bel}after`)).toBe('beforeafter');

    // OSC 52 with ST (\x1b\\)
    const osc52St = '\x1b]52;c;SGVsbG8=\x1b\\';
    expect(sanitizer.push(`before${osc52St}after`)).toBe('beforeafter');
  });

  it('discards OSC 8 hyperlinks (both BEL and ST terminated)', () => {
    const sanitizer = createAnsiSanitizer();
    const osc8Bel = '\x1b]8;;https://example.com\x07Link\x1b]8;;\x07';
    expect(sanitizer.push(osc8Bel)).toBe('Link');

    const osc8St = '\x1b]8;;https://example.com\x1b\\Link\x1b]8;;\x1b\\';
    expect(sanitizer.push(osc8St)).toBe('Link');
  });

  it('discards window title changes (OSC 0 and OSC 2)', () => {
    const sanitizer = createAnsiSanitizer();
    const titleBel = '\x1b]0;Pwned Title\x07Visible';
    expect(sanitizer.push(titleBel)).toBe('Visible');

    const titleSt = '\x1b]2;Another Title\x1b\\Also Visible';
    expect(sanitizer.push(titleSt)).toBe('Also Visible');
  });

  it('discards DCS (Device Control String) sequences', () => {
    const sanitizer = createAnsiSanitizer();
    const dcsBel = '\x1bP1$txxx\x07Text';
    expect(sanitizer.push(dcsBel)).toBe('Text');

    const dcsSt = '\x1bPq"1;1;100;100#0;2;0;0;0#1;2;100;100;100\x1b\\Graphic';
    expect(sanitizer.push(dcsSt)).toBe('Graphic');
  });

  it('discards cursor movement, clear screen, and mode CSI sequences', () => {
    const sanitizer = createAnsiSanitizer();
    // Cursor movement: CSI A, B, C, D, H, etc.
    expect(sanitizer.push('\x1b[2A\x1b[10;20HHello')).toBe('Hello');
    // Clear screen / line: 2J, 2K
    expect(sanitizer.push('\x1b[2J\x1b[KWorld')).toBe('World');
    // Mode set/reset: ?25h, ?25l (cursor show/hide), ?1049h (alt screen)
    expect(sanitizer.push('\x1b[?25lHidden Cursor\x1b[?25h')).toBe('Hidden Cursor');
    expect(sanitizer.push('\x1b[?1049hAltBuffer\x1b[?1049l')).toBe('AltBuffer');
    // Bracketed paste mode sequences: CSI ? 2004 h and CSI ? 2004 l
    expect(sanitizer.push('\x1b[?2004hpasted\x1b[?2004l')).toBe('pasted');
  });

  it('discards bell (\\x07), backspace, and arbitrary 2-char ESC sequences', () => {
    const sanitizer = createAnsiSanitizer();
    expect(sanitizer.push('Ding\x07Dong')).toBe('DingDong');
    expect(sanitizer.push('Back\x08Space')).toBe('BackSpace');
    // ESC M (reverse index), ESC 7 (save cursor), ESC 8 (restore cursor), ESC c (reset)
    expect(sanitizer.push('A\x1bMB\x1b7C\x1b8D\x1bcE')).toBe('ABCDE');
  });

  it('discards APC, PM, and SOS strings', () => {
    const sanitizer = createAnsiSanitizer();
    // APC: ESC _ ... ST
    expect(sanitizer.push('Pre\x1b_secret\x1b\\Post')).toBe('PrePost');
    // PM: ESC ^ ... ST
    expect(sanitizer.push('Pre\x1b^privacy\x1b\\Post')).toBe('PrePost');
    // SOS: ESC X ... ST
    expect(sanitizer.push('Pre\x1bXstart_of_string\x1b\\Post')).toBe('PrePost');
  });

  it('handles CAN and SUB interrupting escape sequences', () => {
    const sanitizer = createAnsiSanitizer();
    expect(sanitizer.push('Start\x1b[31\x18End')).toBe('StartEnd');
    expect(sanitizer.push('Start\x1b]52;\x1aEnd')).toBe('StartEnd');
  });

  it('handles invalid CSI character by aborting to ground', () => {
    const sanitizer = createAnsiSanitizer();
    // Non-ascii or control char inside CSI parameter: \x01
    expect(sanitizer.push('Start\x1b[1;\x01End')).toBe('StartEnd');
  });

  it('handles SGR split across multiple chunks', () => {
    const sanitizer = createAnsiSanitizer();
    // '\x1b[31;1m' split into parts: '\x1b', '[3', '1;', '1m'
    expect(sanitizer.push('Text ')).toBe('Text ');
    expect(sanitizer.push('\x1b')).toBe('');
    expect(sanitizer.push('[3')).toBe('');
    expect(sanitizer.push('1;')).toBe('');
    expect(sanitizer.push('1mRedBold')).toBe('\x1b[31;1mRedBold');
    expect(sanitizer.push('\x1b[0')).toBe('');
    expect(sanitizer.push('m')).toBe('\x1b[0m');
    expect(sanitizer.flush()).toBe('');
  });

  it('handles discarded sequences split across multiple chunks', () => {
    const sanitizer = createAnsiSanitizer();
    // OSC 52 split across chunks
    expect(sanitizer.push('Start\x1b]52;')).toBe('Start');
    expect(sanitizer.push('c;SGVs')).toBe('');
    expect(sanitizer.push('bG8=\x07End')).toBe('End');

    // CSI cursor split across chunks
    expect(sanitizer.push('\x1b[')).toBe('');
    expect(sanitizer.push('10;')).toBe('');
    expect(sanitizer.push('20H')).toBe('');
    expect(sanitizer.push('Clean')).toBe('Clean');
  });

  it('drops dangling/incomplete sequences on flush()', () => {
    const sanitizer = createAnsiSanitizer();
    expect(sanitizer.push('Hello\x1b[31')).toBe('Hello');
    expect(sanitizer.flush()).toBe('');
    // Sanitizer state reset back to ground
    expect(sanitizer.push('Next')).toBe('Next');
  });

  it('fuzz testing with random bytes verifies no exceptions and no ESC outside SGR', () => {
    // Fixed seed property-based test with fast-check
    const SGR_PARAM_REGEX = /^\[[0-9;:]*m$/;

    fc.assert(
      fc.property(fc.array(fc.string(), { minLength: 1, maxLength: 20 }), (chunks) => {
        const sanitizer = createAnsiSanitizer();
        let fullOutput = '';
        for (const chunk of chunks) {
          fullOutput += sanitizer.push(chunk);
        }
        fullOutput += sanitizer.flush();

        // Check that any ESC (\x1b) present in fullOutput is strictly part of an SGR sequence
        let idx = fullOutput.indexOf('\x1b');
        while (idx !== -1) {
          const mIdx = fullOutput.indexOf('m', idx);
          expect(mIdx).toBeGreaterThan(idx);
          const candidate = fullOutput.substring(idx, mIdx + 1);
          expect(candidate.startsWith('\x1b')).toBe(true);
          expect(candidate.slice(1)).toMatch(SGR_PARAM_REGEX);
          idx = fullOutput.indexOf('\x1b', mIdx + 1);
        }
      }),
      { seed: 123456789, numRuns: 500 },
    );
  });
});
