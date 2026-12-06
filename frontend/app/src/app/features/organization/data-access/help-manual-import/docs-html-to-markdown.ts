import type { HelpManualImportProblem } from './help-manual-import.models';

/** Options of the conversion. */
export interface DocsConversionOptions {
  /** `src` values of the images that exist in the ZIP (for example `images/image5.jpg`). */
  readonly availableImages: ReadonlySet<string>;
  /** `src` values to leave out silently (images that could not be converted to WebP). */
  readonly skippedImages?: ReadonlySet<string>;
}

/** An image the Markdown references: its package id and the source image it comes from. */
export interface DocsConversionImage {
  /** Three-digit id by order of first appearance (`001`); the package file is `img/<id>.webp`. */
  readonly id: string;
  /** `src` of the HTML image. */
  readonly source: string;
}

/** Result of converting the Google Docs HTML to the canonical Markdown (contract §2 and §3). */
export interface DocsConversion {
  readonly markdown: string;
  readonly images: readonly DocsConversionImage[];
  /** Headings `#`. */
  readonly areas: number;
  /** Headings `##`. */
  readonly features: number;
  /** Headings `##` that do not start with an `N.M` number. */
  readonly featuresWithoutNumber: number;
  readonly problems: readonly HelpManualImportProblem[];
}

/** Characters that are escaped with a backslash in the canonical Markdown (§2.2). */
const ESCAPED_CHARACTERS = /[\\*_[\]<>`]/g;
/** Whitespace that collapses to a single space, `&nbsp;` included. */
const WHITESPACE = /[ \t\r\n\xa0]+/g;
const BOLD_STYLE = /font-weight:\s*(700|bold)/i;
const MARGIN_LEFT = /margin-left:\s*([\d.]+)pt/;
const ZONE_ALT = /^(.*?)\s*\|\s*(zona\s*:.*)$/is;
const NUMBERED_TITLE = /^\d+\.\d+\.?(?:\s|$)/;
const STEP_START = /^(\d{1,9})([.)])(\s|$)/;
const LIST_MARK_START = /^([-+#])/;
const HEADING_TAGS = new Set(['H1', 'H2', 'H3']);
const LIST_TAGS = new Set(['UL', 'OL']);

type LastBlock = 'p' | 'pimg' | 'ol' | 'ul' | null;

interface InlinePart {
  text: string;
  bold: boolean;
}

function escapeMarkdown(text: string): string {
  return text.replace(ESCAPED_CHARACTERS, '\\$&');
}

function normalize(text: string): string {
  return text.replace(WHITESPACE, ' ');
}

/** A span is bold when its inline style says `font-weight:700` (Docs never emits `<b>`). */
function isBold(element: Element): boolean {
  return BOLD_STYLE.test(element.getAttribute('style') ?? '');
}

/** Stops a text from opening a list or a heading by accident (§2.2). */
function guard(text: string): string {
  return text.replace(STEP_START, '$1\\$2$3').replace(LIST_MARK_START, '\\$1');
}

function imagesOf(element: Element): HTMLImageElement[] {
  return Array.from(element.querySelectorAll('img'));
}

function hasInternalLink(element: Element): boolean {
  return Array.from(element.querySelectorAll('a')).some(anchor =>
    (anchor.getAttribute('href') ?? '').startsWith('#'),
  );
}

/**
 * Text of an element in Markdown: escaped, with `**bold**` for the spans that are bold. Adjacent
 * runs of the same weight are joined, and the spaces stay outside the marks (C4).
 * The element itself is never taken as bold, only its descendants.
 */
function inlineText(element: Element, boldAllowed = true): string {
  const parts: InlinePart[] = [];
  const walk = (node: Element, bold: boolean): void => {
    for (const child of Array.from(node.childNodes)) {
      if (child.nodeType === Node.TEXT_NODE) {
        parts.push({ text: child.textContent ?? '', bold });
      } else if (child.nodeType === Node.ELEMENT_NODE) {
        const childElement = child as Element;
        const tag = childElement.tagName;
        if (tag === 'IMG') {
          continue;
        }
        if (tag === 'BR') {
          parts.push({ text: ' ', bold });
          continue;
        }
        walk(childElement, bold || (boldAllowed && isBold(childElement)));
      }
    }
  };
  walk(element, false);

  const merged: InlinePart[] = [];
  for (const part of parts) {
    const previous = merged[merged.length - 1];
    if (previous?.bold === part.bold) {
      previous.text += part.text;
    } else {
      merged.push({ ...part });
    }
  }

  let result = '';
  for (const part of merged) {
    const text = normalize(part.text);
    if (!part.bold || text.trim() === '') {
      result += escapeMarkdown(text);
      continue;
    }
    const lead = text.startsWith(' ') ? ' ' : '';
    const trail = text.endsWith(' ') ? ' ' : '';
    result += `${lead}**${escapeMarkdown(text.trim())}**${trail}`;
  }
  return normalize(result).trim();
}

/**
 * Converts the HTML of a Google Docs web-page export into the canonical Markdown of the manual
 * package (contract `help-manual-package.md`, rules C1 to C13).
 *
 * It is pure: it reads no files and encodes no images. Image ids are assigned by order of first
 * appearance among the images that make it to the Markdown.
 */
export function convertDocsHtmlToMarkdown(
  html: string,
  options: DocsConversionOptions,
): DocsConversion {
  const document = new DOMParser().parseFromString(html, 'text/html');
  const skipped = options.skippedImages ?? new Set<string>();

  const problems: HelpManualImportProblem[] = [];
  const reportedMissing = new Set<string>();
  const ids = new Map<string, string>();
  const lines: string[] = [];
  let areas = 0;
  let features = 0;
  let featuresWithoutNumber = 0;

  // Indent levels of lists: the distinct `margin-left` of the document, smallest first (C9).
  const margins = Array.from(
    new Set(
      Array.from(document.querySelectorAll('li'))
        .map(item => MARGIN_LEFT.exec(item.getAttribute('style') ?? '')?.[1])
        .filter((value): value is string => value !== undefined)
        .map(Number),
    ),
  ).sort((a, b) => a - b);

  function depthOf(item: Element): number {
    const match = MARGIN_LEFT.exec(item.getAttribute('style') ?? '');
    return match ? Math.max(0, margins.indexOf(Number(match[1]))) : 0;
  }

  /** The images of an element that can go in the package; reports the ones missing in the ZIP. */
  function usableImages(element: Element): HTMLImageElement[] {
    return imagesOf(element).filter(image => {
      const source = image.getAttribute('src') ?? '';
      if (skipped.has(source)) {
        return false;
      }
      if (!options.availableImages.has(source)) {
        if (!reportedMissing.has(source)) {
          reportedMissing.add(source);
          problems.push({ code: 'IMAGE_NOT_IN_ZIP', detail: source });
        }
        return false;
      }
      return true;
    });
  }

  function imageMarkdown(image: HTMLImageElement): string {
    const source = image.getAttribute('src') ?? '';
    let id = ids.get(source);
    if (id === undefined) {
      id = String(ids.size + 1).padStart(3, '0');
      ids.set(source, id);
    }
    let alt = normalize(image.getAttribute('alt') ?? '').trim();
    let zone = '';
    const match = ZONE_ALT.exec(alt);
    if (match) {
      alt = match[1].trim();
      zone = normalize(match[2]).trim();
    }
    const title = zone ? ` "${zone.replaceAll('"', "'")}"` : '';
    return `![${escapeMarkdown(alt)}](img/${id}.webp${title})`;
  }

  function blank(): void {
    if (lines.length > 0 && lines[lines.length - 1] !== '') {
      lines.push('');
    }
  }

  function unblank(): void {
    while (lines.length > 0 && lines[lines.length - 1] === '') {
      lines.pop();
    }
  }

  let last: LastBlock = null;
  let step = 0;
  let inSteps = false;

  for (const node of Array.from(document.body.children)) {
    const tag = node.tagName;

    if (HEADING_TAGS.has(tag)) {
      const text = inlineText(node, false);
      if (text === '') {
        continue;
      }
      if (tag === 'H1') {
        areas++;
      } else if (tag === 'H2') {
        features++;
        if (!NUMBERED_TITLE.test(text)) {
          featuresWithoutNumber++;
          problems.push({ code: 'FEATURE_NUMBER_MISSING', detail: text });
        }
      }
      blank();
      lines.push(`${'#'.repeat(Number(tag[1]))} ${text}`);
      lines.push('');
      last = null;
      step = 0;
      inSteps = false;
    } else if (tag === 'P') {
      if (hasInternalLink(node)) {
        continue; // Table of contents (C2).
      }
      const images = usableImages(node);
      const text = inlineText(node);
      if (text === '' && images.length === 0) {
        continue;
      }
      if (text === '') {
        if (inSteps && (last === 'ol' || last === 'ul')) {
          unblank();
          for (const image of images) {
            lines.push(`   ${imageMarkdown(image)}`); // Image of the previous step (C6).
          }
        } else if (last === 'p') {
          unblank();
          for (const image of images) {
            lines.push(imageMarkdown(image)); // Same paragraph as the text above (C7).
          }
          last = 'pimg';
        } else {
          blank();
          for (const image of images) {
            lines.push(imageMarkdown(image)); // Paragraph of its own (C8).
          }
          last = 'pimg';
        }
        continue;
      }
      blank();
      lines.push(guard(text));
      for (const image of images) {
        lines.push(imageMarkdown(image));
      }
      last = images.length > 0 ? 'pimg' : 'p';
      inSteps = false;
    } else if (LIST_TAGS.has(tag)) {
      const items = Array.from(node.children).filter(child => child.tagName === 'LI');
      if (tag === 'OL') {
        if (!inSteps) {
          blank();
        }
        for (const item of items) {
          step++;
          lines.push(`${step}. ${guard(inlineText(item))}`);
          for (const image of usableImages(item)) {
            lines.push(`   ${imageMarkdown(image)}`);
          }
        }
        inSteps = true;
        last = 'ol';
      } else {
        if (last !== 'ul' && last !== 'ol') {
          blank();
        }
        const base = inSteps ? '   ' : '';
        for (const item of items) {
          const depth = inSteps ? Math.max(0, depthOf(item) - 1) : depthOf(item);
          const indent = base + '  '.repeat(depth);
          lines.push(`${indent}- ${guard(inlineText(item))}`);
          for (const image of usableImages(item)) {
            lines.push(`${indent}  ${imageMarkdown(image)}`);
          }
        }
        last = 'ul';
      }
    } else if ((node.textContent ?? '').trim() !== '' || node.querySelector('img, table')) {
      // Tables and any other element have no form in the canonical Markdown (C13).
      problems.push({ code: 'ELEMENT_DISCARDED', detail: tag.toLowerCase() });
    }
  }
  unblank();

  return {
    markdown: `${lines.join('\n')}\n`,
    images: Array.from(ids, ([source, id]) => ({ id, source })),
    areas,
    features,
    featuresWithoutNumber,
    problems,
  };
}
