import { Injectable, inject } from '@angular/core';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';

/**
 * Elements removed with everything inside them, compared in lower case (SVG names such as
 * `animateMotion` keep their case in the DOM).
 */
const BLOCKED_TAGS: ReadonlySet<string> = new Set([
  'script',
  'iframe',
  'object',
  'embed',
  'base',
  'meta',
  'link',
  'style',
  'form',
  // SVG animation can rewrite any attribute after cleaning, e.g.
  // `<animate attributeName="href" values="javascript:…">` on a link.
  'animate',
  'animatemotion',
  'animatetransform',
  'set',
  // Parsed here as markup (DOMParser runs without scripting) but as raw text by the page, so an
  // attribute value that holds "</noscript><img onerror=…>" comes back alive.
  'noscript',
]);

const DANGEROUS_PROTOCOLS = ['javascript:', 'vbscript:', 'data:'];

const EXACT_ALLOWED_STYLE_PROPERTIES = new Set([
  'color',
  'background-color',
  'font-size',
  'font-weight',
  'font-style',
  'font-family',
  'text-align',
  'text-decoration',
  'line-height',
  'letter-spacing',
  'width',
  'max-width',
]);

const FORBIDDEN_STYLE_VALUE_PATTERNS = [
  /url\s*\(/i,
  /image-set\s*\(/i,
  /\bimage\s*\(/i,
  /\bsrc\s*\(/i,
  /cross-fade\s*\(/i,
  /element\s*\(/i,
  /paint\s*\(/i,
  /attr\s*\(/i,
  /expression\s*\(/i,
  /@import/i,
  /javascript\s*:/i,
  /behavior/i,
  /-moz-binding/i,
];

function isAllowedStyleProperty(property: string): boolean {
  if (property.startsWith('border-image')) {
    return false;
  }
  if (EXACT_ALLOWED_STYLE_PROPERTIES.has(property)) {
    return true;
  }
  return (
    property === 'margin' ||
    property.startsWith('margin-') ||
    property === 'padding' ||
    property.startsWith('padding-') ||
    property === 'border' ||
    property.startsWith('border-')
  );
}

function isSafeStyleValue(value: string): boolean {
  if (!value || value.includes('\\')) {
    return false;
  }
  return !FORBIDDEN_STYLE_VALUE_PATTERNS.some(pattern => pattern.test(value));
}

/**
 * Filters inline styles to allow only whitelisted CSS properties and safe values.
 * Removes forbidden patterns (url, expression, @import, javascript, behavior, -moz-binding, backslash)
 * and unwhitelisted properties. Returns an empty string if no valid declarations remain.
 */
export function sanitizeInlineStyle(styleValue: string): string {
  if (!styleValue?.trim()) {
    return '';
  }
  const declarations = styleValue.split(';');
  const safeDeclarations: string[] = [];

  for (const decl of declarations) {
    const trimmed = decl.trim();
    if (!trimmed) continue;
    const colonIndex = trimmed.indexOf(':');
    if (colonIndex === -1) continue;

    const property = trimmed.slice(0, colonIndex).trim().toLowerCase();
    const value = trimmed.slice(colonIndex + 1).trim();

    if (!property || !value) continue;

    if (isAllowedStyleProperty(property) && isSafeStyleValue(value)) {
      safeDeclarations.push(`${property}: ${value}`);
    }
  }

  return safeDeclarations.join('; ');
}

/**
 * Removes the parts of authored HTML that can run code or break page integrity
 * (script, style, form, embed-like tags, SVG animation, noscript, `on*` event handlers,
 * `srcdoc`, and dangerous protocol URLs like `javascript:`, `vbscript:`, `data:` including
 * obfuscated variants) while keeping safe markup that the course editor can produce
 * (buttons, tables, code samples, styled blocks, media, ...).
 */
export function cleanRichHtml(html: string): string {
  if (!html || typeof DOMParser === 'undefined') return html ?? '';
  const doc = new DOMParser().parseFromString(html, 'text/html');
  doc
    .querySelectorAll('*')
    .forEach(node => BLOCKED_TAGS.has(node.localName.toLowerCase()) && node.remove());
  doc.body.querySelectorAll('*').forEach(element => {
    // Enforce rel="noopener noreferrer" on target="_blank" links to prevent tabnabbing
    if (element.tagName.toLowerCase() === 'a' && element.getAttribute('target') === '_blank') {
      element.setAttribute('rel', 'noopener noreferrer');
    }
    for (const attr of Array.from(element.attributes)) {
      const name = attr.name.toLowerCase();
      // Normalize value by stripping whitespace and control characters (e.g. &#x09; / tabs)
      // eslint-disable-next-line no-control-regex
      const normalizedValue = attr.value.replace(/[\s\u0000-\u001F]/g, '').toLowerCase();

      // Block inline event handlers (onclick, onload, onerror, etc.)
      if (name.startsWith('on')) {
        element.removeAttribute(attr.name);
        continue;
      }

      // Block srcdoc attributes which allow arbitrary HTML/script execution
      if (name === 'srcdoc') {
        element.removeAttribute(attr.name);
        continue;
      }

      // Filter inline styles to keep only whitelisted properties and safe values
      if (name === 'style') {
        const sanitized = sanitizeInlineStyle(attr.value);
        if (sanitized) {
          element.setAttribute('style', sanitized);
        } else {
          element.removeAttribute(attr.name);
        }
        continue;
      }

      // Check URL attributes for dangerous protocols (javascript:, vbscript:, data:)
      const isUrlAttr =
        name === 'href' ||
        name === 'src' ||
        name === 'action' ||
        name === 'formaction' ||
        name === 'xlink:href';

      const isSafeImageDataUrl =
        element.tagName.toLowerCase() === 'img' &&
        name === 'src' &&
        normalizedValue.startsWith('data:image/');

      if (
        isUrlAttr &&
        !isSafeImageDataUrl &&
        DANGEROUS_PROTOCOLS.some(proto => normalizedValue.startsWith(proto))
      ) {
        element.removeAttribute(attr.name);
      }
    }
  });
  return doc.body.innerHTML;
}

/**
 * The single place where authored rich HTML is trusted for `[innerHTML]`.
 * Angular's built-in sanitizer would strip the inline styles the course
 * editor produces, so the markup goes through {@link cleanRichHtml} first and
 * only its output is marked as trusted. Presentational components inject this
 * instead of calling `bypassSecurityTrustHtml` themselves.
 */
@Injectable({ providedIn: 'root' })
export class RichHtmlSanitizer {
  private readonly sanitizer = inject(DomSanitizer);

  /**
   * @param html authored HTML, untrusted
   * @returns the cleaned markup, marked as safe to bind to `[innerHTML]`
   */
  trust(html: string): SafeHtml {
    return this.sanitizer.bypassSecurityTrustHtml(cleanRichHtml(html));
  }
}
