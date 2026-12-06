/** Style state of a run of terminal text. Colour indices are 0..7 plus a `bright` flag. */
export interface AnsiStyle {
  /** Foreground colour index 0..7, or `null` for the default. */
  fg: number | null;
  /** Background colour index 0..7, or `null` for the default. */
  bg: number | null;
  /** Bright variant of the foreground colour (codes 90-97). */
  fgBright: boolean;
  /** Bright variant of the background colour (codes 100-107). */
  bgBright: boolean;
  bold: boolean;
  italic: boolean;
  underline: boolean;
}

/** A run of text sharing one style. */
export interface AnsiSegment extends AnsiStyle {
  text: string;
}

const PLAIN: AnsiStyle = {
  fg: null,
  bg: null,
  fgBright: false,
  bgBright: false,
  bold: false,
  italic: false,
  underline: false,
};

// CSI sequences (colours and cursor moves), OSC strings (titles, hyperlinks) and two-byte escapes.
const ESCAPES =
  // eslint-disable-next-line no-control-regex
  /\u001b\[([0-9;]*)([@-~])|\u001b\][^\u0007\u001b]*(?:\u0007|\u001b\\)|\u001b[@-Z\\-_]/g;

function applySgr(style: AnsiStyle, params: string): AnsiStyle {
  const codes = params === '' ? [0] : params.split(';').map(code => Number(code) || 0);
  let next = { ...style };
  for (let i = 0; i < codes.length; i++) {
    const code = codes[i];
    if (code === 0) next = { ...PLAIN };
    else if (code === 1) next.bold = true;
    else if (code === 3) next.italic = true;
    else if (code === 4) next.underline = true;
    else if (code === 22) next.bold = false;
    else if (code === 23) next.italic = false;
    else if (code === 24) next.underline = false;
    else if (code >= 30 && code <= 37) [next.fg, next.fgBright] = [code - 30, false];
    else if (code >= 90 && code <= 97) [next.fg, next.fgBright] = [code - 90, true];
    else if (code === 39) [next.fg, next.fgBright] = [null, false];
    else if (code >= 40 && code <= 47) [next.bg, next.bgBright] = [code - 40, false];
    else if (code >= 100 && code <= 107) [next.bg, next.bgBright] = [code - 100, true];
    else if (code === 49) [next.bg, next.bgBright] = [null, false];
    else if (code === 38 || code === 48) {
      // Extended (256-colour or truecolor) colours have no token: skip their arguments.
      i += codes[i + 1] === 5 ? 2 : codes[i + 1] === 2 ? 4 : 0;
    }
  }
  return next;
}

/**
 * Parses terminal text into lines of styled segments. Supports the SGR attributes bold, italic,
 * underline and the 8 standard and 8 bright colours. Every other escape sequence is dropped,
 * `\r\n` and `\n` start a new line and a bare `\r` discards what was printed before it on that
 * line (progress bars). The style carries over across lines until it is reset.
 */
export function parseAnsi(text: string): AnsiSegment[][] {
  let style: AnsiStyle = { ...PLAIN };
  return text.split(/\r\n|\n/).map(rawLine => {
    // A carriage return rewinds to the start of the line: only the last overwrite remains.
    const parts = rawLine.split('\r');
    const line = parts[parts.length - 1];
    const segments: AnsiSegment[] = [];
    // Escapes before the last \r still change the style of what follows.
    for (const skipped of parts.slice(0, -1)) {
      for (const match of skipped.matchAll(ESCAPES)) {
        if (match[2] === 'm') style = applySgr(style, match[1]);
      }
    }
    let last = 0;
    const push = (chunk: string) => {
      if (chunk) segments.push({ ...style, text: chunk });
    };
    for (const match of line.matchAll(ESCAPES)) {
      push(line.slice(last, match.index));
      last = match.index + match[0].length;
      if (match[2] === 'm') style = applySgr(style, match[1]);
    }
    push(line.slice(last));
    return segments;
  });
}

/** Returns the text without any escape sequence, one line per `\n`. */
export function stripAnsi(text: string): string {
  return parseAnsi(text)
    .map(line => line.map(segment => segment.text).join(''))
    .join('\n');
}
