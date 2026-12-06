/**
 * HTML pages a professor writes for a section: stored as an `.html` FILE content and shown to the
 * students as a web page inside a sandboxed frame, never as source.
 *
 * Pages are plain HTML and CSS: no JavaScript runs anywhere. Three layers say so, because the
 * storage is served from the app's own origin (`/_s3`) and a script there would run with the
 * student's session:
 * 1. {@link sanitizeHtmlPage} removes scripts, frames, event handlers and script URLs before the
 *    page is saved, and again before it is shown.
 * 2. {@link htmlPageDocument} wraps the page with a Content-Security-Policy that blocks scripts,
 *    so even the stored file opened on its own runs none.
 * 3. The frames that show it have no `allow-scripts` in their sandbox.
 */

import { CourseContent } from './course-content.models';

export const HTML_PAGE_MIME = 'text/html';
export const HTML_PAGE_EXTENSION = 'html';
/** Largest page accepted, in bytes: enough for long styled pages, far from the file limit. */
export const HTML_PAGE_MAX_BYTES = 512 * 1024;

/** Blocks every script, also when the stored file is opened directly. */
const HTML_PAGE_CSP = [
  "default-src 'none'",
  'img-src https: http: data:',
  "style-src 'unsafe-inline' https: http:",
  'font-src https: http: data:',
  'media-src https: http:',
].join('; ');

/** Base look of a page that brings no styles of its own. */
const BASE_STYLE =
  'body { margin: 16px; font-family: system-ui, sans-serif; line-height: 1.5; } ' +
  'img, video { max-width: 100%; height: auto; }';

/** What {@link sanitizeHtmlPage} took out, to tell the professor. */
export interface HtmlPageRemovals {
  /** `<script>` and `<noscript>`. */
  scripts: number;
  /** Frames, objects, embeds, `<base>` and `<meta http-equiv>`. */
  embeds: number;
  /** `on*` attributes. */
  handlers: number;
  /** `javascript:` and other links or styles that could run code. */
  unsafeUrls: number;
}

export interface SanitizedHtmlPage {
  html: string;
  removed: HtmlPageRemovals;
}

const SCRIPT_TAGS = ['script', 'noscript'];
const EMBED_TAGS = ['iframe', 'frame', 'frameset', 'object', 'embed', 'applet', 'base', 'portal'];
const URL_ATTRIBUTES = [
  'href',
  'src',
  'action',
  'formaction',
  'xlink:href',
  'poster',
  'background',
];
const UNSAFE_SCHEME = /^\s*(javascript|vbscript|data):/i;
const SAFE_DATA_IMAGE = /^\s*data:image\/(png|jpe?g|gif|webp|avif);/i;
// `behavior` alone is the old IE script hook; `scroll-behavior` and other `*-behavior` are not.
const UNSAFE_STYLE = /expression\s*\(|javascript:|vbscript:|-moz-binding|(?<![\w-])behavior\s*:/i;

/** Whether a content of the section is one of these pages. */
export function isHtmlPage(
  content: Pick<CourseContent, 'type' | 'fileName' | 'contentType'>,
): boolean {
  if (content.type !== 'FILE') return false;
  const type = (content.contentType ?? '').split(';')[0].trim().toLowerCase();
  const name = (content.fileName ?? '').toLowerCase();
  return type === HTML_PAGE_MIME || name.endsWith('.html') || name.endsWith('.htm');
}

/** Interactive HTML is a separate resource kind; it never enters the static page sanitizer. */
export function isInteractiveHtml(content: Pick<CourseContent, 'type'>): boolean {
  return content.type === 'HTML_INTERACTIVE';
}

/** Size of the page as it is uploaded (UTF-8). */
export function htmlPageBytes(html: string): number {
  return new TextEncoder().encode(html).length;
}

/** File name of the stored page, from its title: plain ASCII, never empty. */
export function htmlPageFileName(title: string): string {
  const slug = title
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 80);
  return `${slug || 'pagina'}.${HTML_PAGE_EXTENSION}`;
}

/**
 * The part of an HTML text the editor works with: the body, with the head moved to its top so a
 * full document pasted or uploaded keeps its look and what the professor wrote. Its `<title>` and
 * plain `<meta>` stay too: inert inside the page, they are kept as written. The doctype and the
 * `<html>`, `<head>` and `<body>` tags cannot: the stored document brings its own.
 */
export function htmlPageFragment(text: string): string {
  if (!/<(html|head|body)[\s>]/i.test(text)) return text.trim();
  const doc = new DOMParser().parseFromString(text, 'text/html');
  // A stored page carries the platform's head (its title, metas and base style), added again on
  // every save: only the professor's styles come back from it, or they would pile up.
  const stored = !!doc.head.querySelector('style[data-tpi-base]');
  const selector = stored
    ? 'style:not([data-tpi-base]), link[rel~="stylesheet"]'
    : 'title, meta:not([http-equiv]), style, link[rel~="stylesheet"]';
  const head = Array.from(doc.head.querySelectorAll(selector))
    .map(node => node.outerHTML)
    .join('\n');
  const body = doc.body.innerHTML.trim();
  return head ? `${head}\n${body}` : body;
}

/**
 * Removes everything that could run code; the rest of the HTML stays as written. A full document
 * pasted in the editor is first reduced to its fragment ({@link htmlPageFragment}), so its head
 * keeps its styles, title and metas instead of losing them to the body parser.
 */
export function sanitizeHtmlPage(fragment: string): SanitizedHtmlPage {
  const removed: HtmlPageRemovals = { scripts: 0, embeds: 0, handlers: 0, unsafeUrls: 0 };
  const doc = new DOMParser().parseFromString(
    `<body>${htmlPageFragment(fragment)}</body>`,
    'text/html',
  );
  const root = doc.body;

  for (const node of Array.from(root.querySelectorAll(SCRIPT_TAGS.join(',')))) {
    node.remove();
    removed.scripts++;
  }
  for (const node of Array.from(
    root.querySelectorAll([...EMBED_TAGS, 'meta[http-equiv]'].join(',')),
  )) {
    node.remove();
    removed.embeds++;
  }
  for (const element of Array.from(root.querySelectorAll('*'))) {
    for (const attribute of Array.from(element.attributes)) {
      const name = attribute.name.toLowerCase();
      if (name.startsWith('on')) {
        element.removeAttribute(attribute.name);
        removed.handlers++;
      } else if (URL_ATTRIBUTES.includes(name) && isUnsafeUrl(name, element, attribute.value)) {
        element.removeAttribute(attribute.name);
        removed.unsafeUrls++;
      } else if (name === 'href' && (element.localName === 'a' || element.localName === 'area')) {
        keepLinkInsidePage(element, attribute.value);
      } else if (name === 'srcset' && /(javascript|vbscript):/i.test(attribute.value)) {
        element.removeAttribute(attribute.name);
        removed.unsafeUrls++;
      } else if (name === 'style' && UNSAFE_STYLE.test(attribute.value)) {
        element.removeAttribute(attribute.name);
        removed.unsafeUrls++;
      }
    }
    if (element.localName === 'style' && UNSAFE_STYLE.test(element.textContent ?? '')) {
      element.remove();
      removed.unsafeUrls++;
    }
  }
  return { html: root.innerHTML.trim(), removed };
}

/** Addresses a link may still open, in a new tab: the web, mail and phone. */
const OPENABLE_LINK = /^\s*(https?:|mailto:|tel:)/i;

/**
 * A page shown in a `srcdoc` frame resolves its relative links against the app, so a placeholder
 * `href="#"` or a relative path would open the platform itself. A jump to a part of the page stays
 * in the frame; any other link that is not to the web, mail or phone stops being a link (its text
 * and styles stay).
 */
function keepLinkInsidePage(element: Element, href: string): void {
  const value = href.trim();
  if (value.startsWith('#') && value.length > 1) {
    element.setAttribute('target', '_self');
  } else if (!OPENABLE_LINK.test(value)) {
    element.removeAttribute('href');
  }
}

/** An image may come inline as `data:image/...`; any other `data:` or script URL may not. */
function isUnsafeUrl(name: string, element: Element, value: string): boolean {
  if (!UNSAFE_SCHEME.test(value)) return false;
  return !(name === 'src' && element.localName === 'img' && SAFE_DATA_IMAGE.test(value));
}

/** Total of things removed, to decide whether to tell the professor. */
export function removalCount(removed: HtmlPageRemovals): number {
  return removed.scripts + removed.embeds + removed.handlers + removed.unsafeUrls;
}

/**
 * The document that is stored and shown: the page already sanitized, with a policy that blocks
 * scripts and links that open in a new tab.
 */
export function htmlPageDocument(fragment: string, title: string, lang = 'es'): string {
  return [
    '<!doctype html>',
    `<html lang="${escapeAttribute(lang)}">`,
    '<head>',
    '<meta charset="utf-8">',
    `<meta http-equiv="Content-Security-Policy" content="${HTML_PAGE_CSP}">`,
    '<meta name="viewport" content="width=device-width, initial-scale=1">',
    `<title>${escapeText(title)}</title>`,
    '<base target="_blank">',
    `<style data-tpi-base>${BASE_STYLE}</style>`,
    '</head>',
    '<body>',
    fragment,
    '</body>',
    '</html>',
  ].join('\n');
}

/** What a frame shows for a stored page (or the editor's text): sanitized again, then wrapped. */
export function renderHtmlPage(text: string, title: string, lang = 'es'): string {
  return htmlPageDocument(sanitizeHtmlPage(htmlPageFragment(text)).html, title, lang);
}

function escapeText(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

function escapeAttribute(value: string): string {
  return escapeText(value).replace(/"/g, '&quot;');
}
