// marked and dompurify are direct dependencies in package.json (marked 18.x, dompurify 3.x).
// This renderer is deprecated: see the note on `renderMarkdown`.
import { Lexer, Marked, type Token, type Tokens } from 'marked';
import DOMPurify, { type Config } from 'dompurify';

/**
 * Level a Markdown `#` takes in the page. Never 1: the page title keeps the only `h1`, and the
 * caller picks the level that follows its own headings so none is skipped.
 */
export type MarkdownHeadingLevel = 2 | 3 | 4 | 5 | 6;

/** Rendered Markdown that is not a code block: sanitized HTML for `[innerHTML]`. */
export interface MarkdownHtmlSegment {
  readonly kind: 'html';
  readonly html: string;
}

/** A top-level code block, shown with the UI kit's code block instead of HTML. */
export interface MarkdownCodeSegment {
  readonly kind: 'code';
  /** The code as written. marked turns each leading tab into four spaces; nothing else changes. */
  readonly code: string;
  /** First word after the opening fence (`java` in a Java block); empty when there is none. */
  readonly language: string;
}

/**
 * A body shown as the text the author typed, never parsed: marked would take seconds or overflow
 * the stack on it (see `isTooCostlyToParse`).
 */
export interface MarkdownTextSegment {
  readonly kind: 'text';
  readonly text: string;
}

/** A post body in reading order: HTML parts and code blocks, or the whole body as plain text. */
export type MarkdownSegment = MarkdownHtmlSegment | MarkdownCodeSegment | MarkdownTextSegment;

export interface MarkdownRenderOptions {
  /** Level of a Markdown `#`. Deeper headings follow it and stop at `h6`. Defaults to 2. */
  readonly topHeadingLevel?: MarkdownHeadingLevel;
  /** Whether a single source newline becomes a visible `<br>`; defaults to true for community posts. */
  readonly hardLineBreaks?: boolean;
  /** Browsing context and localized warning supplied by the consuming view. */
  readonly links?: MarkdownLinkContext;
}

export interface MarkdownLinkContext {
  readonly baseUrl: string;
  readonly newTabLabel: string;
  /**
   * Address a relative link is resolved against, when the text is not about this app: the README of
   * a repository points at its own files, not at routes of the app. The link then gets the resolved
   * address as its `href` and follows the external policy. Without it a relative link stays as
   * written and belongs to the app.
   */
  readonly relativeBase?: string;
}

const DEFAULT_TOP_HEADING_LEVEL: MarkdownHeadingLevel = 2;
const DEEPEST_HEADING_LEVEL = 6;

/*
 * Guard that keeps marked off bodies it cannot handle, on the main thread of every reader. marked
 * nests a call per quote level (5,000 `>` overflow the stack) and its emphasis parsing grows with
 * the square of the unmatched `*`/`_` (30,000 characters of them take about 9 s). Each limit is far
 * above what a real post needs and keeps those cases under ~100 ms. Other dense input (30,000
 * characters of links or `~~`) still takes up to ~0.5 s: bounded by the backend's length limit.
 */
/** Quotes and list items opened on one line, as in `>>>` or `> - > -`. */
const MAX_NESTING_DEPTH = 20;
/** Columns of indentation before the text of a line: about 100 list levels. */
const MAX_INDENT_COLUMNS = 200;
/** `*` and `_` outside code blocks. */
const MAX_EMPHASIS_DELIMITERS = 1000;
/** What opens a level at the start of a line: spaces, `>` and list markers (`-`, `*`, `+`, `1.`, `1)`). */
const NESTING_PREFIX = /^(?:[ \t>]|[-*+](?=[ \t])|\d{1,9}[.)](?=[ \t]))*/;
const LIST_MARKER = /[-*+]|\d{1,9}[.)]/g;

/**
 * Own instance, so a `marked.use()` elsewhere in the app (the code editor ships marked too) never
 * changes how a post renders.
 */
const markdown = new Marked({
  async: false,
  gfm: true,
  // Callers choose whether single newlines are visible breaks or Markdown soft breaks.
  breaks: true,
  tokenizer: {
    // Raw HTML is never read as HTML: it stays text and the reader sees what the author typed.
    // Escaping it later in the renderer is not enough: after an inline <kbd>, <code>, <pre> or
    // <script> marked leaves the following text unescaped, and a tag without its closing `>` gets
    // through.
    html: (): undefined => undefined,
    tag: (): undefined => undefined,
    // A GFM table stays the text the author typed: the front shows tables only with GenericTable,
    // never as a native <table>.
    table: (): undefined => undefined,
  },
  renderer: {
    // A task remains read-only but is recognizable without inserting a native control in sanitized HTML.
    checkbox: ({ checked }): string => (checked ? '☑' : '☐'),
    // An image becomes a link to it: loading it would tell its server who reads the post and when.
    // marked already escapes the description; the URL is used only when there is none.
    image({ href, title, text }): string {
      const label = text || escapeHtml(href);
      return this.link({
        type: 'link',
        raw: label,
        href,
        title,
        text: label,
        tokens: [{ type: 'text', raw: label, text: label }],
      });
    },
  },
});

/**
 * Second layer: only the tags and attributes marked itself writes. Anything else (scripts, event
 * handlers, iframes, styles) is removed. URLs follow DOMPurify's default list (http(s), mailto,
 * tel, relative paths and a few more): a link to `javascript:` or `data:` loses its `href`. marked
 * does not filter link URLs, so this layer is the one that neutralizes `[x](javascript:...)`.
 */
const SANITIZE_CONFIG: Config = {
  ALLOWED_TAGS: [
    'p',
    'br',
    'hr',
    'h2',
    'h3',
    'h4',
    'h5',
    'h6',
    'strong',
    'em',
    'del',
    'code',
    'pre',
    'blockquote',
    'ul',
    'ol',
    'li',
    'a',
  ],
  ALLOWED_ATTR: ['href', 'title', 'start', 'target', 'rel'],
  ALLOW_DATA_ATTR: false,
  ALLOW_ARIA_ATTR: false,
};

/** UI kit class for visually hidden text; the kit ships it globally, so no local style is needed. */
const NEW_TAB_NOTICE_CLASS = 'tpi-sr-only';

/**
 * Second-pass config: the only place `span` and `class` are allowed, because author markup was
 * already sanitized with `SANITIZE_CONFIG` before the notice is added.
 *
 * INVARIANT: this config must only ever run in `applyLinkPolicy`, after the first pass. Never
 * sanitize author HTML with it, or `class` (and so any kit class) becomes author-controlled.
 */
const LINK_POLICY_SANITIZE_CONFIG: Config = {
  ...SANITIZE_CONFIG,
  ALLOWED_TAGS: [...(SANITIZE_CONFIG.ALLOWED_TAGS ?? []), 'span'],
  ALLOWED_ATTR: [...(SANITIZE_CONFIG.ALLOWED_ATTR ?? []), 'class'],
};

/** Own instance, so hooks or settings another library adds to the shared one never apply here. */
const purifier = DOMPurify();

const isCode = (token: Token): token is Tokens.Code => token.type === 'code';
const isHeading = (token: Token): token is Tokens.Heading => token.type === 'heading';
const isLink = (token: Token): token is Tokens.Link => token.type === 'link';

/**
 * Turns a Markdown post into segments ready to show: sanitized HTML, and code blocks apart so the
 * view renders them with the UI kit.
 *
 * Only top-level code blocks become code segments. A code block inside a list item or a quote
 * stays in the HTML as `<pre><code>`, since a component cannot be placed inside HTML text.
 *
 * Bind the HTML with `[innerHTML]` as it comes. Angular sanitizes it again, which is the third
 * layer; never mark it as trusted with `bypassSecurityTrustHtml`.
 *
 * @deprecated Use `generic-markup-view` from `@2026-p4-fe/ui`, the single Markdown renderer of the
 * platform (the community feature already does, through `CommunityMarkdownComponent`). It is kept
 * only for its remaining importers in the courses feature, `content-preview.component.ts` and
 * `section-markdown.component.ts`, which render course content that the kit's `html` format does
 * not cover yet (styles and images of rich HTML). Do not import it from new code.
 * @param source the Markdown the backend stores, possibly empty
 * @param options how headings and link navigation fit the page
 * @returns the segments in reading order; none when there is nothing to show
 */
export function renderMarkdown(
  source: string | null | undefined,
  options: MarkdownRenderOptions = {},
): MarkdownSegment[] {
  if (!source?.trim()) return [];

  try {
    if (isTooCostlyToParse(source)) return [{ kind: 'text', text: source }];
    return toSegments(source, options);
  } catch {
    // Last resort for an input the guard does not foresee: the post stays readable as text.
    return [{ kind: 'text', text: source }];
  }
}

function toSegments(source: string, options: MarkdownRenderOptions): MarkdownSegment[] {
  const tokens = markdown.lexer(source, {
    ...markdown.defaults,
    breaks: options.hardLineBreaks ?? true,
  });
  prepareTokens(tokens, options.topHeadingLevel ?? DEFAULT_TOP_HEADING_LEVEL);

  const segments: MarkdownSegment[] = [];
  let pending: Token[] = [];
  const flushPending = (): void => {
    const html = toSafeHtml(pending, options.links);
    if (html) segments.push({ kind: 'html', html });
    pending = [];
  };

  for (const token of tokens) {
    if (isCode(token)) {
      flushPending();
      segments.push({ kind: 'code', code: token.text, language: firstWord(token.lang) });
    } else {
      pending.push(token);
    }
  }
  flushPending();
  return segments;
}

/**
 * Tells whether marked would hang or crash on the body, in two cheap steps:
 * 1. A line scan for nesting, since marked's block pass itself recurses once per level. Deep
 *    lists across lines show up as indentation.
 * 2. marked's own block pass (linear, no inline parsing yet) to count `*` and `_` outside code.
 *    Using marked's blocks instead of guessing where code starts keeps the guard and the parser in
 *    agreement: a fence that a list closes, or a line that only looks like a fence, cannot hide
 *    emphasis from it.
 */
function isTooCostlyToParse(source: string): boolean {
  const text = source.replace(/\r\n?/g, '\n');
  for (const line of text.split('\n')) {
    const prefix = NESTING_PREFIX.exec(line)?.[0] ?? '';
    if (nestingLevels(prefix) > MAX_NESTING_DEPTH) return true;
    if (indentColumns(prefix) > MAX_INDENT_COLUMNS) return true;
  }
  const blocks = new Lexer(markdown.defaults).blockTokens(text, []);
  return emphasisDelimiters(blocks) > MAX_EMPHASIS_DELIMITERS;
}

/** `*` and `_` in the block tokens, leaving code blocks out. */
function emphasisDelimiters(tokens: Token[]): number {
  let count = 0;
  for (const token of tokens) {
    switch (token.type) {
      case 'code':
        break;
      case 'blockquote':
        count += emphasisDelimiters((token as Tokens.Blockquote).tokens);
        break;
      case 'list':
        count += emphasisDelimiters((token as Tokens.List).items);
        break;
      case 'list_item':
        count += emphasisDelimiters((token as Tokens.ListItem).tokens);
        break;
      default:
        count += countOf(token.raw, '*') + countOf(token.raw, '_');
    }
  }
  return count;
}

function countOf(text: string, char: string): number {
  let count = 0;
  for (const c of text) if (c === char) count++;
  return count;
}

/** Quotes and list items a line opens; `> - > -` nests as deep as `>>>>`. */
function nestingLevels(prefix: string): number {
  return countOf(prefix, '>') + (prefix.match(LIST_MARKER)?.length ?? 0);
}

function indentColumns(prefix: string): number {
  let columns = 0;
  for (const c of prefix) {
    if (c === ' ') columns += 1;
    else if (c === '\t') columns += 4;
  }
  return columns;
}

function prepareTokens(tokens: Token[], topLevel: MarkdownHeadingLevel): void {
  // walkTokens returns what the callback returns; this one returns nothing, so nothing is awaited.
  void markdown.walkTokens(tokens, token => {
    if (isHeading(token)) {
      token.depth = Math.min(token.depth + topLevel - 1, DEEPEST_HEADING_LEVEL);
    } else if (isLink(token)) {
      // A linked image names the outer link; it must not become another anchor inside it.
      token.tokens = imagesAsLinkText(token.tokens);
    }
  });
}

/** Keeps formatting in link labels while turning their images into inert, already escaped text. */
function imagesAsLinkText(tokens: Token[]): Token[] {
  return tokens.map(token => {
    if (token.type === 'image') {
      const image = token as Tokens.Image;
      const label = image.text || escapeHtml(image.href);
      return { type: 'text', raw: label, text: label };
    }
    if ('tokens' in token && Array.isArray(token.tokens)) {
      return { ...token, tokens: imagesAsLinkText(token.tokens) };
    }
    return token;
  });
}

function toSafeHtml(tokens: Token[], links?: MarkdownLinkContext): string {
  if (tokens.length === 0) return '';
  const html = purifier.sanitize(markdown.parser(tokens), SANITIZE_CONFIG).trim();
  return links ? applyLinkPolicy(html, links) : html;
}

/** Processes inert, sanitized markup and sanitizes again after adding navigation attributes. */
function applyLinkPolicy(html: string, context: MarkdownLinkContext): string {
  const doc = new DOMParser().parseFromString(html, 'text/html');
  const origin = new URL(context.baseUrl).origin;
  for (const link of Array.from(doc.querySelectorAll('a[href]'))) {
    const href = link.getAttribute('href');
    if (!href) continue;
    let destination: URL;
    try {
      destination = new URL(href, context.relativeBase ?? context.baseUrl);
    } catch {
      // Leave malformed destinations unchanged; never give them a new browsing context.
      continue;
    }
    if (!['http:', 'https:'].includes(destination.protocol) || destination.origin === origin) {
      continue;
    }
    if (context.relativeBase && !URL.canParse(href)) link.setAttribute('href', destination.href);
    link.setAttribute('target', '_blank');
    link.setAttribute('rel', 'noopener noreferrer');
    // Announced to assistive tech only: sighted users see just the link text.
    const notice = doc.createElement('span');
    notice.className = NEW_TAB_NOTICE_CLASS;
    notice.textContent = ` ${context.newTabLabel}`;
    link.append(notice);
  }
  return purifier.sanitize(doc.body.innerHTML, LINK_POLICY_SANITIZE_CONFIG);
}

function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function firstWord(info: string | undefined): string {
  return info?.trim().split(/\s+/)[0] ?? '';
}
