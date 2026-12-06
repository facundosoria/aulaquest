/** A piece of feedback text: plain text, or a link to an inline code comment. */
export type CodeCommentSegment =
  | { readonly kind: 'text'; readonly text: string }
  | {
      readonly kind: 'code';
      readonly label: string;
      readonly path: string;
      readonly startLine: number;
      readonly endLine: number;
    };

const LINK = /\[([^\]\n]+)\]\(code:\/\/([^)#\s]+)#L(\d+)(?:-L(\d+))?\)/g;

/** The token that links a code comment, readable as plain text: `[label](code://path#L12-L14)`. */
export function formatCodeCommentLink(
  label: string,
  path: string,
  startLine: number,
  endLine: number,
): string {
  const safeLabel = label.replace(/[\]\n]/g, ' ').trim();
  const range = endLine > startLine ? `L${startLine}-L${endLine}` : `L${startLine}`;
  return `[${safeLabel}](code://${path}#${range})`;
}

/** Splits a feedback text into its plain text and its code-comment links, in order. */
export function splitCodeCommentLinks(text: string): CodeCommentSegment[] {
  const segments: CodeCommentSegment[] = [];
  let last = 0;
  for (const match of text.matchAll(LINK)) {
    const [whole, label, path, start, end] = match;
    if (match.index > last) segments.push({ kind: 'text', text: text.slice(last, match.index) });
    const startLine = Number(start);
    segments.push({
      kind: 'code',
      label,
      path,
      startLine,
      endLine: end === undefined ? startLine : Number(end),
    });
    last = match.index + whole.length;
  }
  if (last < text.length) segments.push({ kind: 'text', text: text.slice(last) });
  return segments;
}
