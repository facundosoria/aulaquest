import { isDevMode } from '@angular/core';
import type { Element, ElementContent, Properties, Root, RootContent } from 'hast';
import { fromDom } from 'hast-util-from-dom';
import { defaultSchema, sanitize, type Schema } from 'hast-util-sanitize';
import { fromMarkdown } from 'mdast-util-from-markdown';
import { gfmFromMarkdown } from 'mdast-util-gfm';
import { toHast } from 'mdast-util-to-hast';
import { gfm } from 'micromark-extension-gfm';

import type {
  GenericMarkupCodeNode,
  GenericMarkupDocument,
  GenericMarkupElementNode,
  GenericMarkupFallback,
  GenericMarkupHeadingLevel,
  GenericMarkupNode,
  GenericMarkupOptions,
  GenericMarkupTag,
} from './markup-view.models';

/**
 * Name of the Trusted Types policy the `html` format uses to parse its source into an inert
 * document. The parsed document is read node by node and never inserted, so the policy returns
 * its input as it is. A page that enforces Trusted Types lists this name in its CSP
 * (`trusted-types generic-markup-view`); without it, `html` sources show as plain text.
 */
export const GENERIC_MARKUP_TRUSTED_TYPES_POLICY = 'generic-markup-view';

/*
 * Limits that keep the parser off sources built to hang the reader's tab. micromark nests a call
 * per quote or list level (thousands overflow the stack) and its emphasis and strikethrough
 * matching grows with the square of unmatched delimiters (15,000 `*a_` take over a minute).
 * Each limit is far above what a real post needs; past one, the source is shown as typed.
 */
const MAX_SOURCE_LENGTH = 50_000;
/** Quotes and list items opened on one line, as in `>>>` or `> - > -`. */
const MAX_LINE_NESTING = 20;
/** Columns of indentation before the text of a line: about 100 list levels. */
const MAX_INDENT_COLUMNS = 200;
/**
 * `*`, `_` and `~` that can open or close emphasis: outside fenced code, code spans and escapes,
 * after list markers, and `_` not inside a word (`snake_case` never emphasizes).
 */
const MAX_EMPHASIS_DELIMITERS = 1000;
/** `[` outside code and escapes: unclosed link openers make link matching quadratic too. */
const MAX_LINK_OPENERS = 1000;
/** Element depth, estimated from the tags before parsing HTML and measured after any parse. */
const MAX_TREE_DEPTH = 60;
/** HTML tags that never nest (void) or close themselves when a sibling opens (optional end). */
const NON_NESTING_TAGS: ReadonlySet<string> = new Set([
  'area',
  'base',
  'br',
  'col',
  'embed',
  'hr',
  'img',
  'input',
  'link',
  'meta',
  'source',
  'track',
  'wbr',
  'p',
  'li',
  'dt',
  'dd',
  'tr',
  'td',
  'th',
  'thead',
  'tbody',
  'tfoot',
  'option',
  'optgroup',
  'rt',
  'rp',
  'colgroup',
  'caption',
]);
const HTML_TAG = /<(\/?)([a-zA-Z][\w-]*)/g;
/** Comments and raw-text elements: what looks like a tag inside them is not one. */
const HTML_NOT_MARKUP =
  /<!--[\s\S]*?(?:-->|$)|<(script|style|textarea|title|xmp)\b[\s\S]*?(?:<\/\1\s*>|$)/gi;
/** What opens a level at the start of a line: spaces, `>` and list markers (`-`, `*`, `+`, `1.`). */
const NESTING_PREFIX = /^(?:[ \t>]|[-*+](?=[ \t])|\d{1,9}[.)](?=[ \t]))*/;
const LIST_MARKER = /[-*+]|\d{1,9}[.)]/g;
/** A fence line: indentation, the marker and the info string or the rest of the line. */
const FENCE = /^( {0,3})(`{3,}|~{3,})(.*)$/;
/** A backslash escape: the escaped character is never a delimiter. */
const ESCAPE = /\\[\s\S]/g;
/** A code span on one line: a backtick run closed by a run of the same length. */
const CODE_SPAN = /(?<!`)(`+)(?!`)[\s\S]*?(?<!`)\1(?!`)/g;
const WORD_CHAR = /[\p{L}\p{N}]/u;

const TAGS: readonly GenericMarkupTag[] = [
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
  'blockquote',
  'ul',
  'ol',
  'li',
  'a',
  'table',
  'caption',
  'thead',
  'tbody',
  'tfoot',
  'tr',
  'th',
  'td',
  'sup',
  'sub',
  'kbd',
  'img',
];
const TAG_SET: ReadonlySet<string> = new Set(TAGS);
/** Elements whose whitespace-only text between children is layout noise. */
const BLOCK_PARENTS: ReadonlySet<string> = new Set([
  'ul',
  'ol',
  'table',
  'thead',
  'tbody',
  'tfoot',
  'tr',
]);
/** Elements that start a block: whitespace next to one of them is never shown. */
const BLOCK_TAGS: ReadonlySet<string> = new Set([
  'p',
  'hr',
  'h1',
  'h2',
  'h3',
  'h4',
  'h5',
  'h6',
  'blockquote',
  'ul',
  'ol',
  'li',
  'pre',
  'table',
  'section',
  'div',
]);
const SAFE_PROTOCOLS: ReadonlySet<string> = new Set(['http:', 'https:', 'mailto:']);
const SCOPES: ReadonlySet<string> = new Set(['row', 'col', 'rowgroup', 'colgroup']);
/** Base for resolving links when the page has none (server rendering, tests). */
const FALLBACK_BASE = 'http://localhost/';

/**
 * First layer: an allowlist applied to the parsed tree. Elements outside it are unwrapped, and
 * the ones in `strip` go with their content. Links keep only http, https, mailto and relative
 * URLs; `id` and `name` never pass, so nothing in a post can shadow a global (DOM clobbering).
 */
const SCHEMA: Schema = {
  tagNames: [...TAGS, 'pre'],
  attributes: {
    a: ['href', 'title'],
    img: ['src', 'alt', 'title'],
    ol: ['start'],
    th: ['align', 'colSpan', 'rowSpan', 'scope'],
    td: ['align', 'colSpan', 'rowSpan'],
    code: [['className', /^language-[\w+#.-]+$/]],
  },
  protocols: { href: ['http', 'https', 'mailto'], src: ['http', 'https'] },
  ancestors: { ...defaultSchema.ancestors, caption: ['table'], tfoot: ['table'] },
  strip: [
    'script',
    'style',
    'noscript',
    'template',
    'textarea',
    'title',
    'iframe',
    'frame',
    'object',
    'embed',
    'svg',
    'math',
    'select',
    'option',
    'xmp',
    'noembed',
    'noframes',
    'plaintext',
    'head',
  ],
  clobber: [],
  clobberPrefix: '',
  required: {},
};

/**
 * Turns a source into a tree `generic-markup-view` draws with its own template. No HTML string
 * reaches the page: the source goes through the format's parser, an allowlist on the tree, and a
 * second allowlist while it becomes the view's nodes, whose links Angular sanitizes once more.
 * @param source the text as stored, possibly empty
 * @param options format, heading level, line breaks, page URL and footnotes heading
 * @returns the nodes to draw, or the plain text when the source is past a limit or unreadable
 */
export function renderMarkup(
  source: string | null | undefined,
  options: GenericMarkupOptions,
): GenericMarkupDocument {
  const text = source ?? '';
  if (!text.trim()) return { kind: 'nodes', nodes: [] };
  if (options.format === 'text') return plain(text, null);
  if (text.length > MAX_SOURCE_LENGTH) return plain(text, 'too-long');
  if (options.format === 'markdown' && isTooCostly(text)) return plain(text, 'too-costly');
  if (options.format === 'html' && isTooDeep(text)) return plain(text, 'too-costly');

  try {
    const tree =
      options.format === 'html'
        ? htmlToHast(text)
        : markdownToHast(text, options.lineBreaks, options.footnotesLabel);
    if (!tree) return plain(text, 'unparsable');
    if (depthOf(tree) > MAX_TREE_DEPTH) return plain(text, 'too-costly');
    prepare(tree, options.topHeadingLevel, imageResolver(options));
    const clean = sanitize(tree, SCHEMA) as Root;
    const nodes = toNodes(clean.children, baseOf(options.baseUrl));
    return { kind: 'nodes', nodes: options.headingAnchors ? anchorHeadings(nodes) : nodes };
  } catch (error) {
    // Last resort for an input the limits do not foresee: the source stays readable as text.
    if (isDevMode()) console.warn('generic-markup-view: shown as plain text.', error);
    return plain(text, 'unparsable');
  }
}

const HEADING_TAGS: ReadonlySet<string> = new Set(['h2', 'h3', 'h4', 'h5', 'h6']);

/** `id` of a heading: its text as a lowercase, accent-free slug under a fixed prefix. */
function slugOf(text: string): string {
  const slug = text
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
  // The prefix keeps a heading id from ever matching a name the page script reads (clobbering).
  return `md-${slug || 'section'}`;
}

function nodeText(node: GenericMarkupNode): string {
  if (node.kind === 'text') return node.text;
  if (node.kind === 'element' && node.tag === 'img') return node.alt ?? '';
  return node.kind === 'code' ? '' : node.children.map(nodeText).join('');
}

/** Adds a unique anchor to every heading, in document order, at any depth. */
function anchorHeadings(nodes: readonly GenericMarkupNode[]): GenericMarkupNode[] {
  const used = new Map<string, number>();
  const visit = (list: readonly GenericMarkupNode[]): GenericMarkupNode[] =>
    list.map(node => {
      if (node.kind !== 'element') return node;
      const children = visit(node.children);
      if (!HEADING_TAGS.has(node.tag)) return { ...node, children };
      const plainText = children.map(nodeText).join('').replace(/\s+/g, ' ').trim();
      const base = slugOf(plainText);
      const count = (used.get(base) ?? 0) + 1;
      used.set(base, count);
      return { ...node, children, plainText, anchor: count === 1 ? base : `${base}-${count}` };
    });
  return visit(nodes);
}

function plain(text: string, fallback: GenericMarkupFallback | null): GenericMarkupDocument {
  return { kind: 'plain', text, fallback };
}

/**
 * Decides which images may load: `show` mode only, http(s) only, and only from origins explicitly
 * listed in `imageSources` (including `'self'` for the page's own origin). Origins are compared as
 * parsed, never as strings, so look-alikes (`cdn.example.com.evil.test`, userinfo tricks, other ports
 * or schemes) never match. Same-origin images are not allowed by default to prevent GET injection
 * attacks against application endpoints; apps must explicitly opt-in with `'self'` or their origin.
 * Returns the resolved absolute URL of an allowed image, or `null` when it must stay a link.
 */
function imageResolver(options: GenericMarkupOptions): (src: string) => string | null {
  if (options.images !== 'show') return () => null;
  const allowed = new Set<string>();
  let base: URL | null = null;
  try {
    base = new URL(options.baseUrl);
    if (base.protocol !== 'http:' && base.protocol !== 'https:') base = null;
  } catch {
    base = null;
  }
  for (const entry of options.imageSources ?? []) {
    if (entry === 'self' || entry === "'self'") {
      if (base) allowed.add(base.origin);
      continue;
    }
    try {
      const { origin } = new URL(entry);
      if (origin !== 'null') allowed.add(origin);
    } catch {
      // An entry that is not a URL allows nothing.
    }
  }
  return src => {
    let url: URL;
    try {
      // The URL parser drops tabs and newlines the way the browser does when loading the image.
      // A relative URL needs the real page as base; it never resolves on the placeholder.
      url = base ? new URL(src.trim(), base) : new URL(src.trim());
    } catch {
      return null;
    }
    if (url.protocol !== 'http:' && url.protocol !== 'https:') return null;
    return allowed.has(url.origin) ? url.href : null;
  };
}

function baseOf(baseUrl: string): URL {
  try {
    return new URL(baseUrl);
  } catch {
    return new URL(FALLBACK_BASE);
  }
}

/** Loose shape of an mdast node, enough to rewrite raw HTML and line breaks. */
interface MarkdownNode {
  type: string;
  value?: string;
  children?: MarkdownNode[];
}

/** Containers whose children are blocks: raw HTML there becomes a paragraph of text. */
const MARKDOWN_FLOW_PARENTS: ReadonlySet<string> = new Set([
  'root',
  'blockquote',
  'listItem',
  'footnoteDefinition',
]);

function markdownToHast(source: string, lineBreaks: 'hard' | 'soft', footnotesLabel: string): Root {
  const mdast = fromMarkdown(source, {
    extensions: [gfm()],
    mdastExtensions: [gfmFromMarkdown()],
  });
  rewriteMarkdown(mdast as MarkdownNode, lineBreaks === 'hard');
  // The footnotes heading starts as h1, so `prepare` puts it at the host's top level.
  return toHast(mdast as Parameters<typeof toHast>[0], {
    footnoteLabel: footnotesLabel,
    footnoteLabelTagName: 'h1',
  }) as Root;
}

/**
 * Raw HTML in Markdown is never read as HTML: it becomes text, so the reader sees what the author
 * typed. With hard line breaks, each newline inside a paragraph becomes a `br`.
 */
function rewriteMarkdown(root: MarkdownNode, hardBreaks: boolean): void {
  const stack: MarkdownNode[] = [root];
  while (stack.length > 0) {
    const parent = stack.pop() as MarkdownNode;
    if (!parent.children) continue;
    const children: MarkdownNode[] = [];
    for (const child of parent.children) {
      if (child.type !== 'html' && child.type !== 'text') {
        children.push(child);
        stack.push(child);
        continue;
      }
      const phrasing = splitLines(child.value ?? '', hardBreaks);
      if (child.type === 'html' && MARKDOWN_FLOW_PARENTS.has(parent.type)) {
        children.push({ type: 'paragraph', children: phrasing });
      } else {
        children.push(...phrasing);
      }
    }
    parent.children = children;
  }
}

function splitLines(value: string, hardBreaks: boolean): MarkdownNode[] {
  if (!hardBreaks) return [{ type: 'text', value }];
  const nodes: MarkdownNode[] = [];
  value.split(/\r\n?|\n/).forEach((line, index) => {
    if (index > 0) nodes.push({ type: 'break' });
    if (line) nodes.push({ type: 'text', value: line });
  });
  return nodes;
}

interface TrustedHtmlPolicy {
  createHTML(input: string): unknown;
}
interface TrustedTypesFactory {
  createPolicy(name: string, rules: { createHTML(input: string): string }): TrustedHtmlPolicy;
}
/** `undefined` until first used; `null` when the page has no Trusted Types or refuses the name. */
let parsePolicy: TrustedHtmlPolicy | null | undefined;

function forParsing(html: string): string {
  if (parsePolicy === undefined) {
    const factory = (globalThis as { trustedTypes?: TrustedTypesFactory }).trustedTypes;
    try {
      parsePolicy =
        factory?.createPolicy(GENERIC_MARKUP_TRUSTED_TYPES_POLICY, {
          createHTML: input => input,
        }) ?? null;
    } catch (error) {
      // The CSP does not list the name, or another copy of the kit already created it.
      parsePolicy = null;
      if (isDevMode()) {
        console.warn(
          `generic-markup-view: could not create the Trusted Types policy ` +
            `"${GENERIC_MARKUP_TRUSTED_TYPES_POLICY}". If the page enforces Trusted Types, add it ` +
            `to the CSP trusted-types list; until then, format="html" shows plain text.`,
          error,
        );
      }
    }
  }
  return (parsePolicy?.createHTML(html) ?? html) as string;
}

function htmlToHast(source: string): Root | null {
  // Without a DOM (server rendering) HTML is shown as text; the browser renders it on hydration.
  if (typeof DOMParser === 'undefined') return null;
  // DOMParser builds an inert document: no script runs and nothing loads. The explicit <body>
  // keeps <script>, <style>, <base> or <meta> where the allowlist sees them, instead of letting
  // the parser move them to a <head> nobody reads.
  const doc = new DOMParser().parseFromString(
    forParsing(`<!doctype html><body>${source}`),
    'text/html',
  );
  const body = fromDom(doc.body) as Element;
  return { type: 'root', children: body.children as RootContent[] };
}

/**
 * Shifts headings under the host's level, drops footnote back-links (they point at ids the
 * allowlist removes), and turns images (unless allowed to load) and task boxes into inert text.
 */
function prepare(
  tree: Root,
  topLevel: GenericMarkupHeadingLevel,
  resolveImage: (src: string) => string | null,
): void {
  const stack: [Root | Element, boolean][] = [[tree, false]];
  while (stack.length > 0) {
    const [parent, insideLink] = stack.pop() as [Root | Element, boolean];
    parent.children = (parent.children as ElementContent[]).filter(
      child => child.type !== 'element' || child.properties['dataFootnoteBackref'] === undefined,
    ) as typeof parent.children;
    for (const child of parent.children) {
      if (child.type !== 'element') continue;
      prepareElement(child, topLevel, insideLink, resolveImage);
      stack.push([child, insideLink || child.tagName === 'a']);
    }
  }
}

function prepareElement(
  element: Element,
  topLevel: GenericMarkupHeadingLevel,
  insideLink: boolean,
  resolveImage: (src: string) => string | null,
): void {
  const heading = /^h([1-6])$/.exec(element.tagName);
  if (heading) {
    element.tagName = `h${Math.min(Number(heading[1]) + topLevel - 1, 6)}`;
  } else if (element.tagName === 'img') {
    // An image becomes a link to it: loading it would tell its server who reads and when. Inside
    // a link, or without a source, it becomes its description, so links never nest or go nowhere.
    const src = typeof element.properties['src'] === 'string' ? element.properties['src'] : '';
    const alt = typeof element.properties['alt'] === 'string' ? element.properties['alt'] : '';
    const shown = src.trim() === '' ? null : resolveImage(src);
    if (shown !== null) {
      // Only an allowed origin loads: the element keeps nothing but src, alt and title.
      const title = element.properties['title'];
      element.properties = { src: shown, alt, ...(typeof title === 'string' ? { title } : {}) };
      element.children = [];
      return;
    }
    const asLink = src.trim() !== '' && !insideLink;
    element.tagName = asLink ? 'a' : 'span';
    element.properties = asLink ? { href: src } : {};
    const label = asLink ? alt || src : alt;
    element.children = label ? [{ type: 'text', value: label }] : [];
  } else if (element.tagName === 'input' && element.properties['type'] === 'checkbox') {
    // A task keeps its state as a read-only marker instead of a control that cannot save.
    element.tagName = 'span';
    element.children = [{ type: 'text', value: element.properties['checked'] ? '☑' : '☐' }];
    element.properties = {};
  }
}

function depthOf(tree: Root): number {
  let deepest = 0;
  const stack: [Root | ElementContent, number][] = [[tree, 0]];
  while (stack.length > 0) {
    const [node, depth] = stack.pop() as [Root | ElementContent, number];
    deepest = Math.max(deepest, depth);
    if ('children' in node) {
      for (const child of node.children as ElementContent[]) stack.push([child, depth + 1]);
    }
  }
  return deepest;
}

/**
 * Second layer: only tags the template knows become element nodes, with only the attributes it
 * binds. A `pre` becomes a code node, so `generic-code-block` shows it wherever it sits.
 */
function toNodes(
  children: readonly (RootContent | ElementContent)[],
  base: URL,
  parentTag?: string,
): GenericMarkupNode[] {
  const nodes: GenericMarkupNode[] = [];
  children.forEach((child, index) => {
    if (child.type === 'text') {
      if (!isLayoutWhitespace(children, index, parentTag)) {
        nodes.push({ kind: 'text', text: child.value });
      }
    } else if (child.type === 'element') {
      if (child.tagName === 'pre') nodes.push(toCode(child));
      else if (TAG_SET.has(child.tagName)) nodes.push(toElement(child, base));
      else nodes.push(...toNodes(child.children, base, parentTag));
    }
  });
  return nodes;
}

/**
 * Whitespace-only text is dropped inside lists and tables, and next to a block or at the edge of
 * a block container. Between inline elements (`<b>a</b> <i>b</i>`) it is a real space and stays.
 */
function isLayoutWhitespace(
  siblings: readonly (RootContent | ElementContent)[],
  index: number,
  parentTag: string | undefined,
): boolean {
  const node = siblings[index];
  if (node.type !== 'text' || node.value.trim()) return false;
  if (parentTag && BLOCK_PARENTS.has(parentTag)) return true;
  const isBlock = (sibling: RootContent | ElementContent | undefined) =>
    sibling === undefined || (sibling.type === 'element' && BLOCK_TAGS.has(sibling.tagName));
  return isBlock(siblings[index - 1]) || isBlock(siblings[index + 1]);
}

function toElement(element: Element, base: URL): GenericMarkupElementNode {
  const tag = element.tagName as GenericMarkupTag;
  const properties: Properties = element.properties;
  const title = typeof properties['title'] === 'string' ? properties['title'] : undefined;
  const start = properties['start'];
  const align = properties['align'];
  const cell = tag === 'th' || tag === 'td';
  const colspan = cell ? spanOf(properties['colSpan']) : undefined;
  const rowspan = cell ? spanOf(properties['rowSpan']) : undefined;
  const scope = tag === 'th' && SCOPES.has(String(properties['scope'])) ? properties['scope'] : '';
  return {
    kind: 'element',
    tag,
    children: toNodes(element.children, base, tag),
    ...(title ? { title } : {}),
    ...(tag === 'a' ? linkOf(properties['href'], base) : {}),
    ...(tag === 'img' ? imageOf(properties) : {}),
    ...(tag === 'ol' && typeof start === 'number' && Number.isInteger(start) && start !== 1
      ? { start }
      : {}),
    ...(cell && (align === 'left' || align === 'center' || align === 'right') ? { align } : {}),
    ...(colspan ? { colspan } : {}),
    ...(rowspan ? { rowspan } : {}),
    ...(scope ? { scope: scope as GenericMarkupElementNode['scope'] } : {}),
  };
}

/** `src` and `alt` of an image `prepare` already vetted and resolved. */
function imageOf(properties: Properties): { src?: string; alt?: string } {
  const { src, alt } = properties;
  return typeof src === 'string' ? { src, alt: typeof alt === 'string' ? alt : '' } : {};
}

/** A merged-cell count worth binding: an integer from 2 to 1000. */
function spanOf(value: unknown): number | undefined {
  const span = Number(value);
  return Number.isInteger(span) && span > 1 && span <= 1000 ? span : undefined;
}

/**
 * Link attributes, or none. A URL that is not http, https, mailto or relative loses its href, and
 * so does a bare `#fragment`: the ids it would point at never pass the allowlist, and with the
 * app's `<base href>` it would navigate away instead of scrolling.
 */
function linkOf(href: unknown, base: URL): { href?: string; external?: boolean } {
  if (typeof href !== 'string' || href.trim().startsWith('#')) return {};
  let url: URL;
  try {
    // The URL parser drops tabs and newlines the way the browser does when following a link.
    url = new URL(href, base);
  } catch {
    return {};
  }
  if (!SAFE_PROTOCOLS.has(url.protocol)) return {};
  return { href, external: url.protocol !== 'mailto:' && url.origin !== base.origin };
}

function toCode(pre: Element): GenericMarkupCodeNode {
  const code = pre.children.find(
    (child): child is Element => child.type === 'element' && child.tagName === 'code',
  );
  const classes = code?.properties['className'];
  const languageClass = Array.isArray(classes)
    ? classes.map(String).find(name => name.startsWith('language-'))
    : undefined;
  return {
    kind: 'code',
    // Markdown fences end with a newline that is not part of the code.
    code: textOf(code ?? pre).replace(/\n$/, ''),
    language: languageClass?.slice('language-'.length) ?? '',
  };
}

function textOf(element: Element): string {
  let text = '';
  const stack: ElementContent[] = [...element.children].reverse();
  while (stack.length > 0) {
    const node = stack.pop() as ElementContent;
    if (node.type === 'text') text += node.value;
    else if (node.type === 'element') stack.push(...[...node.children].reverse());
  }
  return text;
}

/**
 * Tells whether micromark could hang or overflow on the source, with a line scan. Only a fence at
 * column 0 is skipped as code: it cannot belong to a list item or a quote, so micromark keeps it
 * open until its closing fence too. A backtick fence whose info has a backtick is not a fence.
 */
function isTooCostly(source: string): boolean {
  let delimiters = 0;
  let linkOpeners = 0;
  let fence: string | null = null;
  for (const line of source.split(/\r\n?|\n/)) {
    const match = FENCE.exec(line);
    if (fence) {
      if (match && isClosingFence(match, fence)) fence = null;
      continue;
    }
    if (match && isOpeningFence(match)) {
      fence = match[2];
      continue;
    }
    const prefix = NESTING_PREFIX.exec(line)?.[0] ?? '';
    if (nestingLevels(prefix) > MAX_LINE_NESTING) return true;
    if (indentColumns(prefix) > MAX_INDENT_COLUMNS) return true;
    const counted = countDelimiters(line.slice(prefix.length));
    delimiters += counted.emphasis;
    linkOpeners += counted.linkOpeners;
    if (delimiters > MAX_EMPHASIS_DELIMITERS || linkOpeners > MAX_LINK_OPENERS) return true;
  }
  return false;
}

function isOpeningFence(match: RegExpExecArray): boolean {
  const [, indent, marker, info] = match;
  return indent === '' && !(marker[0] === '`' && info.includes('`'));
}

function isClosingFence(match: RegExpExecArray, fence: string): boolean {
  const [, , marker, rest] = match;
  return marker[0] === fence[0] && marker.length >= fence.length && !rest.trim();
}

/**
 * Delimiters that micromark could try to match on one line. Escapes go first, so an escaped
 * backtick cannot open a code span here that micromark would not see; dropping escapes only ever
 * counts more inside a real code span, never less outside one.
 */
function countDelimiters(text: string): { emphasis: number; linkOpeners: number } {
  const visible = text.replace(ESCAPE, '').replace(CODE_SPAN, '');
  let emphasis = 0;
  let linkOpeners = 0;
  for (let i = 0; i < visible.length; i++) {
    const char = visible[i];
    if (char === '[') linkOpeners++;
    else if (char === '*' || char === '~') emphasis++;
    else if (char === '_') {
      const intraword =
        WORD_CHAR.test(visible[i - 1] ?? '') && WORD_CHAR.test(visible[i + 1] ?? '');
      if (!intraword) emphasis++;
    }
  }
  return { emphasis, linkOpeners };
}

/**
 * Estimates how deep an HTML source nests from its tags alone, so a parser is never handed
 * thousands of nested elements. Comments and raw-text elements are skipped, and tags that cannot
 * nest (void or with an optional end tag, like `li` or `p`) are not counted, so hand-written HTML
 * that omits those end tags still passes.
 */
function isTooDeep(source: string): boolean {
  let depth = 0;
  for (const [, closing, name] of source.replace(HTML_NOT_MARKUP, '').matchAll(HTML_TAG)) {
    if (NON_NESTING_TAGS.has(name.toLowerCase())) continue;
    depth = closing ? Math.max(0, depth - 1) : depth + 1;
    if (depth > MAX_TREE_DEPTH) return true;
  }
  return false;
}

function nestingLevels(prefix: string): number {
  let quotes = 0;
  for (const char of prefix) if (char === '>') quotes++;
  return quotes + (prefix.match(LIST_MARKER)?.length ?? 0);
}

function indentColumns(prefix: string): number {
  let columns = 0;
  for (const char of prefix) {
    if (char === ' ') columns += 1;
    else if (char === '\t') columns += 4;
  }
  return columns;
}
