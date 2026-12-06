import { fromMarkdown } from 'mdast-util-from-markdown';

/** Markdown formatting commands offered by the editor toolbar. */
export type MarkdownCommand =
  'bold' | 'italic' | 'code' | 'link' | 'bulletList' | 'heading' | 'quote' | 'codeBlock';

/** Text and selection after a command was applied. */
export interface MarkdownEdit {
  value: string;
  selectionStart: number;
  selectionEnd: number;
}

const INLINE_MARKERS: Partial<Record<MarkdownCommand, string>> = {
  bold: '**',
  italic: '*',
};

const LINE_PREFIXES: Partial<Record<MarkdownCommand, string>> = {
  bulletList: '- ',
  heading: '## ',
  quote: '> ',
};

const LINK_PLACEHOLDER = 'https://';
const LINK_LABEL = 'texto';

/**
 * Applies a Markdown command to a text selection and returns the new text and selection.
 * Inline commands and line prefixes toggle: applying one twice restores the original text. The
 * code command also toggles, but removing the fences of a block does not rejoin the line the block
 * was split from when the selection started or ended mid-line.
 * Positions are UTF-16 code units, the same unit as `HTMLTextAreaElement` selections.
 */
export function applyMarkdown(
  value: string,
  selectionStart: number,
  selectionEnd: number,
  command: MarkdownCommand,
): MarkdownEdit {
  const start = Math.max(0, Math.min(selectionStart, selectionEnd));
  const end = Math.min(value.length, Math.max(selectionStart, selectionEnd));
  if (command === 'link') return applyLink(value, start, end);
  if (command === 'codeBlock') return applyCodeBlock(value, start, end);
  if (command === 'code') return applyCode(value, start, end);
  const marker = INLINE_MARKERS[command];
  if (marker) return applyInline(value, start, end, marker);
  return applyLinePrefix(value, start, end, LINE_PREFIXES[command] ?? '');
}

/** A single `*` is italic only when it is not one of a pair of bold markers. */
function isLoneMarker(text: string, index: number, marker: string): boolean {
  return marker !== '*' || text[index] !== '*';
}

function applyInline(value: string, start: number, end: number, marker: string): MarkdownEdit {
  const size = marker.length;
  const selected = value.slice(start, end);

  if (
    selected.length >= size * 2 &&
    selected.startsWith(marker) &&
    selected.endsWith(marker) &&
    isLoneMarker(selected, size, marker) &&
    isLoneMarker(selected, selected.length - size - 1, marker)
  ) {
    const inner = selected.slice(size, selected.length - size);
    return {
      value: value.slice(0, start) + inner + value.slice(end),
      selectionStart: start,
      selectionEnd: start + inner.length,
    };
  }

  if (
    value.slice(0, start).endsWith(marker) &&
    value.slice(end).startsWith(marker) &&
    isLoneMarker(value, start - size - 1, marker) &&
    isLoneMarker(value, end + size, marker)
  ) {
    return {
      value: value.slice(0, start - size) + selected + value.slice(end + size),
      selectionStart: start - size,
      selectionEnd: end - size,
    };
  }

  return {
    value: value.slice(0, start) + marker + selected + marker + value.slice(end),
    selectionStart: start + size,
    selectionEnd: end + size,
  };
}

function applyLink(value: string, start: number, end: number): MarkdownEdit {
  const label = value.slice(start, end);
  if (label) {
    const urlStart = start + label.length + 3;
    return {
      value: `${value.slice(0, start)}[${label}](${LINK_PLACEHOLDER})${value.slice(end)}`,
      selectionStart: urlStart,
      selectionEnd: urlStart + LINK_PLACEHOLDER.length,
    };
  }
  return {
    value: `${value.slice(0, start)}[${LINK_LABEL}](${LINK_PLACEHOLDER})${value.slice(end)}`,
    selectionStart: start + 1,
    selectionEnd: start + 1 + LINK_LABEL.length,
  };
}

function applyLinePrefix(value: string, start: number, end: number, prefix: string): MarkdownEdit {
  const lineStart = value.lastIndexOf('\n', start - 1) + 1;
  // A selection that ends right after a newline does not reach into the next line.
  const reach = end > start && value[end - 1] === '\n' ? end - 1 : end;
  const newline = value.indexOf('\n', reach);
  const lineEnd = newline === -1 ? value.length : newline;
  const lines = value.slice(lineStart, lineEnd).split('\n');

  const targets = lines.length > 1 ? lines.filter(line => line !== '') : lines;
  const remove = targets.every(line => line.startsWith(prefix));
  const next = lines
    .map(line => {
      if (remove) return line.startsWith(prefix) ? line.slice(prefix.length) : line;
      if (lines.length > 1 && line === '') return line;
      return line.startsWith(prefix) ? line : prefix + line;
    })
    .join('\n');

  const edited = value.slice(0, lineStart) + next + value.slice(lineEnd);
  if (start === end) {
    const delta = next.length - (lineEnd - lineStart);
    return {
      value: edited,
      selectionStart: Math.max(lineStart, start + delta),
      selectionEnd: Math.max(lineStart, start + delta),
    };
  }
  return { value: edited, selectionStart: lineStart, selectionEnd: lineStart + next.length };
}

const BACKTICK = '`';
const MIN_FENCE_LENGTH = 3;

/** A fenced code block of the text, as mdast reads it. */
interface FencedBlock {
  /** Start of the opening fence. */
  from: number;
  /** End of the closing fence, without the line break after it. */
  to: number;
  /** The code, without fences or language. */
  code: string;
}

/**
 * The code command follows GitHub: a selection on one line, or a cursor in the middle of text,
 * becomes inline code; a selection with a line break, or a cursor on an empty line, becomes the
 * fenced block the post view shows as a box with its language and copy button. Inside a block it
 * removes the fences instead, language included.
 */
function applyCode(value: string, start: number, end: number): MarkdownEdit {
  const block = enclosingFencedBlock(value, start, end);
  if (block) return removeFences(value, block);
  if (wantsFencedBlock(value, start, end)) return wrapInFencedBlock(value, start, end);
  return applyInline(value, start, end, BACKTICK);
}

function applyCodeBlock(value: string, start: number, end: number): MarkdownEdit {
  const block = enclosingFencedBlock(value, start, end);
  if (block) return removeFences(value, block);
  return wrapInFencedBlock(value, start, end);
}

/**
 * The top-level fenced block that holds the whole selection, found with mdast so text that only
 * looks like a fence is never taken for one. Null when there is none.
 */
function enclosingFencedBlock(value: string, start: number, end: number): FencedBlock | null {
  let tree;
  try {
    tree = fromMarkdown(value);
  } catch {
    return null;
  }
  for (const node of tree.children) {
    if (node.type === 'code' && node.position) {
      const from = node.position.start.offset;
      const to = node.position.end.offset;
      if (from !== undefined && to !== undefined && start >= from && end <= to) {
        const raw = value.slice(from, to);
        if (/^ {0,3}(`{3,}|~{3,})/.test(raw)) {
          return {
            from,
            to,
            code: node.value,
          };
        }
      }
    }
  }
  return null;
}

function removeFences(value: string, block: FencedBlock): MarkdownEdit {
  return {
    value: value.slice(0, block.from) + block.code + value.slice(block.to),
    selectionStart: block.from,
    selectionEnd: block.from + block.code.length,
  };
}

function wantsFencedBlock(value: string, start: number, end: number): boolean {
  if (value.slice(start, end).includes('\n')) return true;
  if (start !== end) return false;
  const lineStart = start === 0 ? 0 : value.lastIndexOf('\n', start - 1) + 1;
  const newline = value.indexOf('\n', start);
  return lineStart === (newline === -1 ? value.length : newline);
}

function wrapInFencedBlock(value: string, start: number, end: number): MarkdownEdit {
  // A selection that ends right after a newline does not reach into the next line, so the block
  // does not get an empty last line.
  const reach = end > start && value[end - 1] === '\n' ? end - 1 : end;
  const selected = value.slice(start, reach);
  const before = value.slice(0, start);
  const after = value.slice(reach);
  // The fence must be longer than any run of backticks in the code, or the block closes early.
  const fence = BACKTICK.repeat(Math.max(MIN_FENCE_LENGTH, longestBacktickRun(selected) + 1));
  // Each fence sits on its own line: break the line only where the selection is not already at one.
  const lead = before === '' || before.endsWith('\n') ? '' : '\n';
  const tail = after === '' || after.startsWith('\n') ? '' : '\n';
  const open = `${lead}${fence}\n`;
  return {
    value: `${before}${open}${selected}\n${fence}${tail}${after}`,
    selectionStart: start + open.length,
    selectionEnd: reach + open.length,
  };
}

function longestBacktickRun(text: string): number {
  return Math.max(0, ...(text.match(/`+/g) ?? []).map(run => run.length));
}
