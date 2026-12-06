/**
 * Rules of the i18n literals gate (see check-i18n-literals.mjs). Pure functions: they read the
 * text of a .ts or .html file and return the lines that hold user-facing Spanish written by hand,
 * with no file system and no baseline.
 *
 * A line counts when a string literal (.ts) or the markup (.html, inline templates) has a Spanish
 * letter or sign: á é í ó ú ü ñ ¿ ¡. Comments never count. It is a heuristic, not an audit: copy
 * without any of those letters ("Guardar", "Cancelar") goes unseen.
 */

/** Letters and signs that only Spanish copy carries in this codebase. */
export const SPANISH_MARK = /[áéíóúÁÉÍÓÚüÜñÑ¿¡]/;

/** Marker that exempts its own line and the next one, with the reason after it. */
export const EXEMPT_MARKER = /i18n-exempt:\s*(?!-->|\*\/)\S/;

/** Replaces HTML comments with spaces, keeping the line breaks, so lines still match. */
export function blankHtmlComments(source) {
  return source.replace(/<!--[\s\S]*?-->/g, comment => comment.replace(/[^\n]/g, ' '));
}

/** Same as `blankHtmlComments` for the `/* *\/` comments of inline styles. */
function blankCssComments(source) {
  return source.replace(/\/\*[\s\S]*?\*\//g, comment => comment.replace(/[^\n]/g, ' '));
}

/**
 * 1-based lines of the string literals of a TypeScript source that carry Spanish. Comments are
 * skipped; a template literal (an inline template or style, say) is checked line by line, with
 * its HTML and CSS comments left out. A quote left open at the end of a line (a quote inside a regular expression)
 * only drops that line.
 */
export function tsLines(source) {
  const found = new Set();
  const length = source.length;
  let line = 1;
  let i = 0;
  while (i < length) {
    const char = source[i];
    const next = source[i + 1];
    if (char === '\n') {
      line++;
      i++;
    } else if (char === '/' && next === '/') {
      while (i < length && source[i] !== '\n') i++;
    } else if (char === '/' && next === '*') {
      const end = source.indexOf('*/', i + 2);
      const stop = end < 0 ? length : end + 2;
      line += source.slice(i, stop).split('\n').length - 1;
      i = stop;
    } else if (char === "'" || char === '"' || char === '`') {
      const start = line;
      let text = '';
      let closed = false;
      let j = i + 1;
      while (j < length) {
        const current = source[j];
        if (current === '\\') {
          text += source.slice(j, j + 2);
          if (source[j + 1] === '\n') line++;
          j += 2;
          continue;
        }
        if (current === char) {
          closed = true;
          j++;
          break;
        }
        if (current === '\n') {
          if (char !== '`') break;
          line++;
        }
        text += current;
        j++;
      }
      if (closed) {
        const clean = char === '`' ? blankCssComments(blankHtmlComments(text)) : text;
        clean.split('\n').forEach((part, offset) => {
          if (SPANISH_MARK.test(part)) found.add(start + offset);
        });
      }
      i = j;
    } else {
      i++;
    }
  }
  return [...found].sort((a, b) => a - b);
}

/** 1-based lines of an HTML template that carry Spanish outside comments. */
export function htmlLines(source) {
  return blankHtmlComments(source)
    .split('\n')
    .flatMap((text, index) => (SPANISH_MARK.test(text) ? [index + 1] : []));
}

/**
 * Lines with hand-written Spanish in `source`, minus the ones exempted with an `i18n-exempt:`
 * marker on the same or the previous line.
 * @param source text of the file
 * @param file its path, to tell .html from .ts
 * @returns the 1-based lines, ascending
 */
export function scanSource(source, file) {
  const raw = source.split('\n');
  const lines = file.endsWith('.html') ? htmlLines(source) : tsLines(source);
  return lines.filter(
    line => !EXEMPT_MARKER.test(raw[line - 1] ?? '') && !EXEMPT_MARKER.test(raw[line - 2] ?? ''),
  );
}
