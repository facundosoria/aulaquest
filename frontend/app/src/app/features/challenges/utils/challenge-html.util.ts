// DOMPurify is a direct dependency: the sanitizer must not depend on what Monaco happens to ship.
import DOMPurify, { type Config } from 'dompurify';
import { Marked } from 'marked';

/** Same limit as the engine's ChallengeTextLimits.DESCRIPTION_MAX_LENGTH (tpi-engine-challenge#377).
 * An engine deployed before that change refuses more than 500 and the page shows that refusal. */
export const DESCRIPTION_HTML_MAX_LENGTH = 20000;

const purifier = DOMPurify();

/** Properties an author may style inline. Nothing that positions, loads a resource or overlays the UI. */
const ALLOWED_CSS_PROPERTIES = new Set([
  'color',
  'background',
  'background-color',
  'background-image',
  'font',
  'font-family',
  'font-size',
  'font-weight',
  'font-style',
  'line-height',
  'letter-spacing',
  'text-align',
  'text-decoration',
  'text-transform',
  'text-shadow',
  'text-indent',
  'white-space',
  'word-break',
  'overflow-wrap',
  'vertical-align',
  'margin',
  'margin-top',
  'margin-right',
  'margin-bottom',
  'margin-left',
  'padding',
  'padding-top',
  'padding-right',
  'padding-bottom',
  'padding-left',
  'border',
  'border-top',
  'border-right',
  'border-bottom',
  'border-left',
  'border-color',
  'border-width',
  'border-style',
  'border-radius',
  'border-collapse',
  'border-spacing',
  'box-shadow',
  'display',
  'flex',
  'flex-direction',
  'flex-wrap',
  'flex-grow',
  'flex-shrink',
  'flex-basis',
  'justify-content',
  'align-items',
  'align-content',
  'align-self',
  'gap',
  'row-gap',
  'column-gap',
  'grid-template-columns',
  'grid-template-rows',
  'grid-column',
  'grid-row',
  'width',
  'min-width',
  'max-width',
  'height',
  'min-height',
  'max-height',
  'opacity',
  'list-style',
  'list-style-type',
  'table-layout',
]);
const ALLOWED_DISPLAY =
  /^(?:block|inline|inline-block|flex|inline-flex|grid|table|table-row|table-cell|list-item)$/i;
const FORBIDDEN_CSS_VALUE = /expression|javascript:|@import|behavio(?:u)?r|binding|\/\*|[\\<>]/i;
const ALLOWED_CSS_FUNCTIONS = new Set([
  'rgb',
  'rgba',
  'hsl',
  'hsla',
  'hwb',
  'lab',
  'lch',
  'oklab',
  'oklch',
  'color',
  'color-mix',
  'linear-gradient',
  'radial-gradient',
  'conic-gradient',
  'repeating-linear-gradient',
  'repeating-radial-gradient',
  'repeating-conic-gradient',
  'calc',
  'min',
  'max',
  'clamp',
]);

function hasUnsafeCssFunction(value: string): boolean {
  return Array.from(value.matchAll(/([a-z_][\w-]*)\s*\(/gi)).some(
    match => !ALLOWED_CSS_FUNCTIONS.has(match[1].toLowerCase()),
  );
}

/** Keeps only the safe declarations of an inline style attribute. */
export function sanitizeStyle(style: string): string {
  const kept: string[] = [];
  for (const declaration of style.split(';')) {
    const colon = declaration.indexOf(':');
    if (colon < 1) continue;
    const property = declaration.slice(0, colon).trim().toLowerCase();
    const value = declaration
      .slice(colon + 1)
      .trim()
      .replace(/\s*!important\s*$/i, '');
    if (!ALLOWED_CSS_PROPERTIES.has(property) || !value || value.length > 200) continue;
    if (FORBIDDEN_CSS_VALUE.test(value) || hasUnsafeCssFunction(value)) continue;
    if (property === 'display' && !ALLOWED_DISPLAY.test(value)) continue;
    kept.push(`${property}:${value}`);
  }
  return kept.join(';');
}

purifier.addHook('afterSanitizeAttributes', node => {
  if (!node.hasAttribute?.('style')) return;
  const style = sanitizeStyle(node.getAttribute('style') ?? '');
  if (style) node.setAttribute('style', style);
  else node.removeAttribute('style');
});

const config: Config = {
  ALLOWED_TAGS: [
    'p',
    'br',
    'hr',
    'strong',
    'b',
    'em',
    'i',
    'u',
    's',
    'small',
    'sub',
    'sup',
    'mark',
    'abbr',
    'kbd',
    'cite',
    'q',
    'code',
    'pre',
    'a',
    'ul',
    'ol',
    'li',
    'dl',
    'dt',
    'dd',
    'blockquote',
    'h1',
    'h2',
    'h3',
    'h4',
    'h5',
    'h6',
    'div',
    'span',
    'section',
    'article',
    'header',
    'footer',
    'main',
    'aside',
    'nav',
    'figure',
    'figcaption',
    'details',
    'summary',
    'table',
    'caption',
    'thead',
    'tbody',
    'tfoot',
    'tr',
    'th',
    'td',
  ],
  ALLOWED_ATTR: ['href', 'style', 'colspan', 'rowspan', 'title', 'lang'],
  ALLOW_DATA_ATTR: false,
  ALLOW_ARIA_ATTR: false,
  FORBID_TAGS: [
    'script',
    'style',
    'iframe',
    'img',
    'svg',
    'math',
    'object',
    'embed',
    'form',
    'input',
    'textarea',
    'button',
    'link',
    'meta',
    'base',
  ],
};

/**
 * A whole page pasted as source (<!DOCTYPE>, <html>, <body style="...">) becomes its body content;
 * the body's own style moves to a wrapper <div> so the page keeps its background and fonts.
 */
function unwrapDocument(html: string): string {
  if (!/<(?:!doctype|html|head|body)\b/i.test(html)) return html;
  const body = new DOMParser().parseFromString(html, 'text/html').body;
  const style = body.getAttribute('style');
  if (!style) return body.innerHTML;
  const wrapper = body.ownerDocument.createElement('div');
  wrapper.setAttribute('style', style);
  wrapper.innerHTML = body.innerHTML;
  return wrapper.outerHTML;
}

/** True when the whole text is HTML source (for example a page copied from a code editor). */
export function looksLikeHtmlSource(text: string): boolean {
  const source = text.trim();
  return /^<(?:!doctype|[a-z][\w-]*)[\s\S]*>$/i.test(source) && /<\/[a-z][\w-]*\s*>/i.test(source);
}

export function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function safeChallengeUrl(value: string): string {
  const url = value.trim();
  if (!/^https:\/\/|^mailto:/i.test(url)) return '';
  try {
    const parsed = new URL(url);
    return parsed.protocol === 'https:' || parsed.protocol === 'mailto:' ? url : '';
  } catch {
    return '';
  }
}

function sanitizeOnce(html: string): string {
  const safe = purifier.sanitize(unwrapDocument(html), config);
  const body = new DOMParser().parseFromString(safe, 'text/html').body;
  for (const link of Array.from(body.querySelectorAll('a'))) {
    const href = safeChallengeUrl(link.getAttribute('href') ?? '');
    if (href) {
      link.setAttribute('href', href);
      link.setAttribute('rel', 'noopener noreferrer');
      link.setAttribute('target', '_blank');
    } else {
      link.removeAttribute('href');
    }
  }
  return body.innerHTML.trim();
}

/**
 * Sanitize untrusted description markup and enforce the link policy after parsing.
 *
 * The result is bound as trusted HTML (see ChallengeDescriptionComponent), so it is checked
 * against mutation XSS: a sanitized string that changes when it is sanitized again is one the
 * browser reads differently the second time (the mXSS pattern: namespace confusion, `noscript`,
 * `style` and the like), so it is not trusted and only its text is shown.
 */
export function sanitizeDescriptionHtml(html: string): string {
  return sanitizeDescriptionHtmlChecked(html).html;
}

/** A sanitized description, and whether the mXSS guard replaced it with its plain text. */
export interface CheckedDescription {
  html: string;
  /** True when the markup did not survive a second sanitization and only its text is shown. */
  rejected: boolean;
}

/** Same as {@link sanitizeDescriptionHtml}, but says when the guard refused the markup. */
export function sanitizeDescriptionHtmlChecked(html: string): CheckedDescription {
  if (!html.trim()) return { html: '', rejected: false };
  const once = sanitizeOnce(html);
  if (sanitizeOnce(once) === once) return { html: once, rejected: false };
  const text = new DOMParser().parseFromString(once, 'text/html').body.textContent ?? '';
  return { html: legacyPlainToHtml(text), rejected: true };
}

function squash(text: string): string {
  return text.replace(/\s+/g, ' ').trim();
}

/**
 * Typography of the preview page. System colors, not the app tokens: the page lives in a sandboxed
 * iframe, where the app stylesheet does not apply, and still follows the dark color scheme.
 */
const PREVIEW_STYLE = `:root{color-scheme:dark}*{box-sizing:border-box}
body{margin:0;padding:16px;font:14px/1.55 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;color:CanvasText;background:Canvas;overflow-wrap:anywhere}
h1.challenge-title{margin:0 0 12px;font-size:20px}
h1,h2,h3,h4,h5,h6{line-height:1.25}
p,ul,ol,dl,blockquote,pre,table{margin:0 0 10px}
ul,ol{padding-left:22px}
a{color:LinkText}
code,pre{font-family:ui-monospace,Menlo,Consolas,monospace;background:color-mix(in srgb,CanvasText 10%,transparent);border-radius:4px}
code{padding:1px 4px}
pre{padding:10px;overflow:auto}
blockquote{margin-left:0;padding-left:12px;border-left:3px solid GrayText;color:GrayText}
table{border-collapse:collapse}
th,td{border:1px solid GrayText;padding:6px 8px}
hr{border:0;border-top:1px solid GrayText}
:is(div,section,article,aside,header,footer,figure)[style*="border-radius"]:not([style*="inline"]){overflow:hidden}`;

/**
 * The challenge as the challenges screens show it: a full page with the title and the sanitized
 * description, meant for a sandboxed iframe (no scripts, no forms, no same-origin access).
 */
export function buildPreviewDocument(title: string, descriptionHtml: string): string {
  const heading = squash(title)
    ? `<h1 class="challenge-title">${escapeHtml(squash(title))}</h1>`
    : '';
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><style>${PREVIEW_STYLE}</style></head><body>${heading}${sanitizeDescriptionHtml(descriptionHtml)}</body></html>`;
}

const HTML_DESCRIPTION_TAGS =
  'p|br|hr|strong|b|em|i|u|s|small|sub|sup|mark|code|pre|a|ul|ol|li|dl|dt|dd|blockquote|h[1-6]|div|span|section|article|header|footer|main|aside|nav|figure|details|table|tr|td|th';
const STARTS_WITH_TAG = new RegExp(`^\\s*<(?:${HTML_DESCRIPTION_TAGS})\\b`, 'i');
const HAS_TAG_PAIR = new RegExp(`<(${HTML_DESCRIPTION_TAGS})\\b[^>]*>[\\s\\S]*?</\\1\\s*>`, 'i');

/**
 * True for a description saved as HTML before descriptions became Markdown. The old editor saved
 * the sanitized text as typed, so it may begin with plain text (`hola <strong>mundo</strong>`).
 * It counts as HTML when it starts with an allowed tag, or holds a tag that opens and closes
 * outside Markdown code. A tag that is never closed (`Usá <div> para **agrupar**`) is Markdown that
 * mentions a tag, and shows as text.
 */
export function isHtmlDescription(text: string): boolean {
  if (STARTS_WITH_TAG.test(text)) return true;
  const outsideCode = text.replace(/(`{3,}|~{3,})[\s\S]*?(?:\1|$)/g, '').replace(/`[^`\n]*`/g, '');
  return HAS_TAG_PAIR.test(outsideCode);
}

/** Beyond this many `*` and `_`, marked's emphasis parsing gets slow: the text is shown as typed. */
const MAX_EMPHASIS_DELIMITERS = 1000;

/**
 * Own marked instance, so a `marked.use()` elsewhere never changes how a description renders.
 * Raw HTML typed in Markdown is never read as HTML: it stays text, as the author wrote it.
 */
const markdown = new Marked({
  async: false,
  gfm: true,
  breaks: true,
  tokenizer: {
    html: (): undefined => undefined,
    tag: (): undefined => undefined,
  },
  renderer: {
    // Images are not allowed in a description: the alt text (or the address) shows as a link.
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

/** Renders a Markdown description into sanitized HTML (same allow-list as an HTML description). */
export function markdownToHtml(source: string): string {
  return markdownToChecked(source).html;
}

function markdownToChecked(source: string): CheckedDescription {
  if (!source.trim()) return { html: '', rejected: false };
  const delimiters = (source.match(/[*_]/g) ?? []).length;
  if (delimiters > MAX_EMPHASIS_DELIMITERS) {
    return { html: legacyPlainToHtml(source), rejected: false };
  }
  try {
    return sanitizeDescriptionHtmlChecked(markdown.parse(source, { async: false }));
  } catch {
    return { html: legacyPlainToHtml(source), rejected: false };
  }
}

export function legacyPlainToHtml(text: string): string {
  if (!text.trim()) return '';
  return text
    .replace(/\r\n?/g, '\n')
    .split(/\n\s*\n/)
    .map(paragraph => `<p>${paragraph.split('\n').map(escapeHtml).join('<br>')}</p>`)
    .join('');
}

const PLAIN_BLOCKS = new Set([
  'P',
  'LI',
  'UL',
  'OL',
  'DL',
  'DT',
  'DD',
  'BLOCKQUOTE',
  'H1',
  'H2',
  'H3',
  'H4',
  'H5',
  'H6',
  'PRE',
  'DIV',
  'SECTION',
  'ARTICLE',
  'HEADER',
  'FOOTER',
  'MAIN',
  'ASIDE',
  'NAV',
  'FIGURE',
  'FIGCAPTION',
  'DETAILS',
  'TABLE',
  'TR',
  'HR',
]);

/** Marker a list item keeps when it is read as plain text: `1.` in an ordered list, `-` otherwise. */
function listMarker(item: Element): string {
  const parent = item.parentElement;
  if (parent?.tagName !== 'OL') return '- ';
  const start = Number(parent.getAttribute('start')) || 1;
  const position = Array.from(parent.children).filter(child => child.tagName === 'LI');
  return `${start + position.indexOf(item)}. `;
}

/** Text of sanitized HTML, one line per block. `markers` keeps the bullet or number of list items. */
function sanitizedHtmlToPlain(sanitizedHtml: string, markers: boolean): string {
  const body = new DOMParser().parseFromString(sanitizedHtml, 'text/html').body;
  const lines: string[] = [];
  const read = (node: Node): string => {
    if (node.nodeType === Node.TEXT_NODE) {
      const text = node.textContent ?? '';
      // The line breaks a renderer leaves between blocks are not content.
      return /^\s*$/.test(text) && text.includes('\n') ? '' : text;
    }
    if (!(node instanceof Element)) return '';
    if (node.tagName === 'BR') return '\n';
    const value = Array.from(node.childNodes).map(read).join('');
    if (markers && node.tagName === 'LI') return `${listMarker(node)}${value}\n`;
    if (PLAIN_BLOCKS.has(node.tagName)) return `${value}\n`;
    return value;
  };
  body.childNodes.forEach(node => lines.push(read(node)));
  return lines
    .join('')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

/**
 * Whether the professor's HTML is a styled page of its own: its first element sets a background.
 * Such a statement fills the card or the panel that shows it edge to edge, instead of sitting as a
 * box inside another box. A plain statement keeps the padding of its container.
 */
export function hasOwnBackground(description: string | null | undefined): boolean {
  return /^\s*<[a-z][a-z0-9]*\b[^>]*\sstyle\s*=\s*["'][^"']*background/i.test(description ?? '');
}

// Only opaque hexadecimal colors can be evaluated independently of the document and theme.
const SOLID_COLOR = /^#(?:[0-9a-f]{3}|[0-9a-f]{6})$/i;

/** The channels (0 to 255) of a `#rgb`, `#rrggbb` or `rgb()`/`rgba()` color, or null for any other. */
function colorChannels(color: string): [number, number, number] | null {
  const value = color.trim().toLowerCase();
  const hex = /^#(?:([0-9a-f]{3})|([0-9a-f]{6}))$/.exec(value);
  if (hex) {
    const digits = hex[1] ? [...hex[1]].map(char => char + char).join('') : hex[2];
    return [0, 2, 4].map(index => parseInt(digits.slice(index, index + 2), 16)) as [
      number,
      number,
      number,
    ];
  }
  const rgb = /^rgba?\(\s*(\d{1,3})[\s,]+(\d{1,3})[\s,]+(\d{1,3})/.exec(value);
  return rgb
    ? ([Number(rgb[1]), Number(rgb[2]), Number(rgb[3])] as [number, number, number])
    : null;
}

function luminanceOf(channels: readonly number[]): number {
  const [red, green, blue] = channels.map(channel => {
    const value = channel / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
}

/**
 * Whether the shell text stays readable (4.5:1) on this background. The text color is the one the
 * shell really shows, so it follows whatever theme, appearance or accessibility mode is active.
 * Light and dark text at once is impossible (it would need a luminance of at least 0.29 and at
 * most 0.17), so the caller re-evaluates when the text color changes.
 */
function hasShellTextContrast(color: string, textColor: string): boolean {
  const background = colorChannels(color);
  const text = colorChannels(textColor);
  if (!background || !text) return false;
  const [lighter, darker] = [luminanceOf(background), luminanceOf(text)].sort((x, y) => y - x);
  return (lighter + 0.05) / (darker + 0.05) >= 4.5;
}

/**
 * The solid background color the professor's page sets on its first element, or null when there is
 * none or it is a gradient or an image. A screen that lets the statement span the whole page paints
 * this color behind it, so the page and the statement have no seam. The value goes through the
 * same style sanitizer as the statement itself. Only a color the shell's text can be read
 * on is returned, so the breadcrumb and the header stay legible over it.
 */
export function ownBackgroundColor(
  description: string | null | undefined,
  shellTextColor: string,
): string | null {
  const style = /^\s*<[a-z][a-z0-9]*\b[^>]*\sstyle\s*=\s*(["'])(.*?)\1/is.exec(
    description ?? '',
  )?.[2];
  if (!style) return null;
  const safe = sanitizeStyle(style);
  for (const declaration of safe.split(';')) {
    const colon = declaration.indexOf(':');
    const property = declaration.slice(0, colon).trim();
    const value = declaration.slice(colon + 1).trim();
    if (
      (property === 'background' || property === 'background-color') &&
      SOLID_COLOR.test(value) &&
      hasShellTextContrast(value, shellTextColor)
    ) {
      return value;
    }
  }
  return null;
}

/** Plain text of an HTML fragment. It never interprets Markdown: use it for titles and other plain fields. */
export function htmlToPlain(html: string): string {
  if (!html) return '';
  return sanitizedHtmlToPlain(sanitizeDescriptionHtml(html), false);
}

/**
 * Plain text of a stored description (Markdown, or HTML saved before Markdown). Only for
 * descriptions: a title such as `1. Introducción` must go through `htmlToPlain`.
 */
export function descriptionToPlain(description: string): string {
  if (!description) return '';
  return sanitizedHtmlToPlain(normalizeDescription(description), true);
}

/**
 * A stored description as sanitized HTML, ready to show. Descriptions are written in Markdown;
 * the ones saved as HTML before that keep rendering as HTML.
 */
export function normalizeDescription(text: string): string {
  return normalizeDescriptionChecked(text).html;
}

/** Same as {@link normalizeDescription}, but says when the mXSS guard refused the markup. */
export function normalizeDescriptionChecked(text: string): CheckedDescription {
  return isHtmlDescription(text) ? sanitizeDescriptionHtmlChecked(text) : markdownToChecked(text);
}
