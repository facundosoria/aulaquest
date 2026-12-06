export interface AnsiSanitizer {
  push(chunk: string): string;
  flush(): string;
}

enum State {
  GROUND,
  ESCAPE,
  CSI_ENTRY,
  CSI_PARAM,
  CSI_IGNORE,
  OSC_STRING,
  DCS_ENTRY,
  DCS_PASSTHROUGH,
  DCS_IGNORE,
  STRING_IGNORE, // APC, PM, SOS
}

/**
 * Creates a stateful ANSI sanitizer that only allows printable text,
 * \n, \r, \t, and SGR escape sequences (CSI ... m with numeric/semicolon parameters).
 *
 * All other escape sequences (OSC including 52 & 8, title changes, DCS, APC, PM, SOS,
 * non-SGR CSI like cursor movements and mode changes, bell, and other ESC sequences)
 * are discarded.
 *
 * Handles split sequences across chunks using an internal buffer.
 */
export function createAnsiSanitizer(): AnsiSanitizer {
  let state = State.GROUND;
  let buffered = '';

  function processChunk(input: string, isFlushing = false): string {
    let output = '';

    for (let i = 0; i < input.length; i++) {
      const char = input[i];
      if (char === undefined) {
        continue;
      }
      const code = char.charCodeAt(0);

      // CAN (\x18) and SUB (\x1a) interrupt escape sequences and return to ground
      if (code === 0x18 || code === 0x1a) {
        state = State.GROUND;
        buffered = '';
        continue;
      }

      // ESC char (0x1b) starts or interrupts an escape sequence
      if (code === 0x1b) {
        state = State.ESCAPE;
        buffered = char;
        continue;
      }

      switch (state) {
        case State.GROUND: {
          // Allowed: \t (0x09), \n (0x0a), \r (0x0d), or printable characters:
          // In Unicode, characters >= 0x20 except 0x7f (DEL) and C1 controls (0x80 - 0x9f)
          if (
            code === 0x09 || // \t
            code === 0x0a || // \n
            code === 0x0d || // \r
            (code >= 0x20 && code !== 0x7f && (code < 0x80 || code > 0x9f))
          ) {
            output += char;
          }
          // Any other control character (e.g. Bell 0x07, Backspace 0x08, etc.) is discarded.
          break;
        }

        case State.ESCAPE: {
          buffered += char;
          if (char === '[') {
            state = State.CSI_ENTRY;
          } else if (char === ']') {
            state = State.OSC_STRING;
          } else if (char === 'P') {
            state = State.DCS_ENTRY;
          } else if (char === '_' || char === '^' || char === 'X') {
            // APC (_), PM (^), SOS (X)
            state = State.STRING_IGNORE;
          } else {
            // Any other 2-character escape sequence (e.g. ESC M, ESC 7, ESC 8, ESC c, etc.)
            // Discard immediately and return to ground
            state = State.GROUND;
            buffered = '';
          }
          break;
        }

        case State.CSI_ENTRY:
        case State.CSI_PARAM: {
          buffered += char;
          // Valid SGR parameters according to PLAN §6:
          // "CSI ... m con parametros numericos/;"
          if ((code >= 0x30 && code <= 0x39) || char === ';' || char === ':') {
            state = State.CSI_PARAM;
          } else if (char === 'm') {
            // SGR terminator!
            output += buffered;
            state = State.GROUND;
            buffered = '';
          } else if (code >= 0x40 && code <= 0x7e) {
            // Any other CSI final character (e.g. 'H', 'J', 'K', 'A'-'D', 'h', 'l', '~', etc.)
            // Discard non-SGR CSI sequence (including bracketed paste 2004h/2004l)
            state = State.GROUND;
            buffered = '';
          } else if (code >= 0x20 && code <= 0x3f) {
            // CSI intermediate or private prefix byte (e.g. '?', '>', '!') -> not standard SGR
            state = State.CSI_IGNORE;
          } else {
            // Invalid character inside CSI -> abort sequence
            state = State.GROUND;
            buffered = '';
          }
          break;
        }

        case State.CSI_IGNORE: {
          buffered += char;
          if (code >= 0x40 && code <= 0x7e) {
            // Final character terminates CSI (e.g., ?2004h or ?2004l for bracketed paste mode)
            state = State.GROUND;
            buffered = '';
          }
          break;
        }

        case State.OSC_STRING: {
          buffered += char;
          // OSC is terminated by BEL (0x07) or ST (ESC \)
          if (code === 0x07) {
            state = State.GROUND;
            buffered = '';
          } else if (char === '\\' && buffered.endsWith('\x1b\\')) {
            state = State.GROUND;
            buffered = '';
          }
          break;
        }

        case State.DCS_ENTRY:
        case State.DCS_PASSTHROUGH:
        case State.DCS_IGNORE:
        case State.STRING_IGNORE: {
          buffered += char;
          // Terminated by BEL (0x07) or ST (ESC \)
          if (code === 0x07) {
            state = State.GROUND;
            buffered = '';
          } else if (char === '\\' && buffered.endsWith('\x1b\\')) {
            state = State.GROUND;
            buffered = '';
          }
          break;
        }
      }
    }

    if (isFlushing) {
      buffered = '';
      state = State.GROUND;
    }

    return output;
  }

  return {
    push(chunk: string): string {
      return processChunk(chunk, false);
    },
    flush(): string {
      return processChunk('', true);
    },
  };
}
