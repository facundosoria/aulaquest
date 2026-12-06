/** Markup languages `generic-markup-view` reads. `text` shows the source as typed. */
export type GenericMarkupFormat = 'markdown' | 'html' | 'text';

/**
 * Level a top-level heading takes in the page. Never 1: the page title keeps the only `h1`, and
 * the host picks the level that follows its own headings so none is skipped.
 */
export type GenericMarkupHeadingLevel = 2 | 3 | 4 | 5 | 6;

/** How a single newline inside a Markdown paragraph is shown. */
export type GenericMarkupLineBreaks = 'hard' | 'soft';

/**
 * What an image in the source becomes. `link` shows a link to it; `show` loads it, but only from
 * the page's own origin or the origins listed in `imageSources`.
 */
export type GenericMarkupImages = 'link' | 'show';

/** Elements the view can draw. Anything else in the source is dropped or unwrapped. */
export type GenericMarkupTag =
  | 'p'
  | 'br'
  | 'hr'
  | 'h2'
  | 'h3'
  | 'h4'
  | 'h5'
  | 'h6'
  | 'strong'
  | 'em'
  | 'del'
  | 'code'
  | 'blockquote'
  | 'ul'
  | 'ol'
  | 'li'
  | 'a'
  | 'table'
  | 'caption'
  | 'thead'
  | 'tbody'
  | 'tfoot'
  | 'tr'
  | 'th'
  | 'td'
  | 'sup'
  | 'sub'
  | 'kbd'
  | 'img';

/** Text, always shown through interpolation: never parsed as HTML. */
export interface GenericMarkupTextNode {
  readonly kind: 'text';
  readonly text: string;
}

/** A code block, drawn with `generic-code-block` wherever it appears (lists and quotes too). */
export interface GenericMarkupCodeNode {
  readonly kind: 'code';
  readonly code: string;
  /** First word of the fence info (`java`) or the `language-*` class; empty when there is none. */
  readonly language: string;
}

/** An allowed element with the only attributes the view knows how to bind. */
export interface GenericMarkupElementNode {
  readonly kind: 'element';
  readonly tag: GenericMarkupTag;
  readonly children: readonly GenericMarkupNode[];
  /** `a` only: http, https, mailto or a relative path. */
  readonly href?: string;
  /** `a` only: the link leaves the site, so it opens in a new tab with `noopener`. */
  readonly external?: boolean;
  readonly title?: string;
  /** `img` only: an absolute http(s) URL from an allowed origin. */
  readonly src?: string;
  /** `img` only. */
  readonly alt?: string;
  /** `ol` only. */
  readonly start?: number;
  /** `th` / `td` only. */
  readonly align?: 'left' | 'center' | 'right';
  /** `th` / `td` only: cells merged across columns or rows, 2 to 1000. */
  readonly colspan?: number;
  readonly rowspan?: number;
  /** `th` only: which cells the header names. */
  readonly scope?: 'row' | 'col' | 'rowgroup' | 'colgroup';
  /** Headings only, when heading anchors are on: the generated `id`, unique within the document. */
  readonly anchor?: string;
  /** Headings only, when heading anchors are on: the heading text without formatting. */
  readonly plainText?: string;
}

export type GenericMarkupNode =
  GenericMarkupTextNode | GenericMarkupCodeNode | GenericMarkupElementNode;

/** Why a source is shown as plain text instead of rendered. */
export type GenericMarkupFallback = 'too-long' | 'too-costly' | 'unparsable';

/** What `renderMarkup` returns: a tree ready to draw, or the plain text and the reason. */
export type GenericMarkupDocument =
  | { readonly kind: 'nodes'; readonly nodes: readonly GenericMarkupNode[] }
  | {
      readonly kind: 'plain';
      readonly text: string;
      readonly fallback: GenericMarkupFallback | null;
    };

export interface GenericMarkupOptions {
  readonly format: GenericMarkupFormat;
  readonly topHeadingLevel: GenericMarkupHeadingLevel;
  readonly lineBreaks: GenericMarkupLineBreaks;
  /** Absolute URL of the page, to tell external links from links inside the site. */
  readonly baseUrl: string;
  /** Heading of the Markdown footnotes section. */
  readonly footnotesLabel: string;
  /** Gives every heading a generated, unique `id` (prefix `md-`). Off when omitted. */
  readonly headingAnchors?: boolean;
  /** `show` loads images from allowed origins; `link` (also when omitted) never loads them. */
  readonly images?: GenericMarkupImages;
  /** Origins besides the page's own that images may load from. Paths are ignored. */
  readonly imageSources?: readonly string[];
}
