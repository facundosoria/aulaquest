import DOMPurify from 'dompurify';
import { Marked, Tokens } from 'marked';

/**
 * Result of rendering a Markdown statement.
 */
export interface RenderedMarkdown {
  /** Sanitized HTML. Mermaid fences are empty `figure.md-diagram` placeholders. */
  readonly html: string;
  /** Mermaid sources, in the same order as the placeholders in `html`. */
  readonly diagrams: readonly string[];
}

const MERMAID_PLACEHOLDER = '<figure class="md-diagram"></figure>';

/**
 * Renders a Markdown statement into sanitized HTML and extracts its Mermaid
 * diagrams. Pure function: no Angular, no DOM mutation beyond DOMPurify.
 * @param source Markdown text of the statement
 * @returns the sanitized HTML and the Mermaid sources found, in document order
 */
export function renderMarkdown(source: string): RenderedMarkdown {
  const diagrams: string[] = [];
  const parser = new Marked({
    gfm: true,
    breaks: true,
    renderer: {
      code(token: Tokens.Code): string | false {
        if (token.lang?.trim().toLowerCase() !== 'mermaid') {
          return false;
        }
        diagrams.push(token.text);
        return MERMAID_PLACEHOLDER;
      },
    },
  });

  const rawHtml = parser.parse(source, { async: false });
  return { html: sanitize(rawHtml), diagrams };
}

/**
 * Sanitizes HTML with the default DOMPurify profile and hardens external
 * links. The hook is removed after use so it never leaks to other callers.
 */
function sanitize(rawHtml: string): string {
  const hardenLink = (node: Element): void => {
    if (node.tagName === 'A' && node.hasAttribute('href')) {
      node.setAttribute('target', '_blank');
      node.setAttribute('rel', 'noopener noreferrer');
    }
  };
  DOMPurify.addHook('afterSanitizeAttributes', hardenLink);
  try {
    return DOMPurify.sanitize(rawHtml);
  } finally {
    DOMPurify.removeHook('afterSanitizeAttributes', hardenLink);
  }
}
