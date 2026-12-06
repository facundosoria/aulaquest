/**
 * The course agent (llm-service): it answers with the course material and cites its sources. The
 * students ask it in their private chat; its old answers stay in the channel and the forums.
 */

/** Role of the agent as a message author. */
export const AGENT_ROLE = 'AGENT';

/** One source the agent cites. */
export interface AgentCitation {
  readonly documentId?: string | null;
  readonly documentName: string;
  readonly pageNumber?: number | null;
  readonly chunkIndex?: number | null;
  readonly excerpt: string;
  /** Where the cited source comes from; the notebook sets it, the bubble ignores it. */
  readonly origin?: 'course' | 'own';
}

/** `(ver archivo.pdf)` / `(see doc.pdf, p. 3)`: only a file name counts, never a plain `(ver Figura 3)`. */
const INLINE_CITATION =
  /[ \t]*\(\s*(?:ver|see)\s+[^()\n]*?\.(?:pdf|docx?|pptx?|xlsx?|md|txt)\b[^()\n]*\)/gi;

/** `(ver Apunte Unidad 3)` / `(fuente: clase.ipynb, pág. 2)` for the documents the answer cites. */
function citedDocumentsPattern(citations: readonly AgentCitation[]): RegExp {
  const names = [...new Set(citations.map(citation => citation.documentName.trim()))]
    .filter(name => name.length > 0)
    .sort((left, right) => right.length - left.length)
    .map(name => name.replace(/[.*+?^${}()|[\]\\]/g, String.raw`\$&`));
  // Matches nothing when the answer cites no document with a name.
  const alternatives = names.length > 0 ? names.join('|') : '(?!)';
  return new RegExp(
    String.raw`[ \t]*\(\s*(?:ver|see|fuente|source)\s*:?\s*(?:${alternatives})[^()\n]*\)`,
    'gi',
  );
}

/**
 * Removes parenthetical inline source references such as `(ver archivo.pdf)` or
 * `(ver apunte.pdf, pág. 3)` from agent answer text so the displayed text remains clean.
 */
export function stripInlineCitations(
  text: string,
  citations: readonly AgentCitation[] = [],
): string {
  return text
    .replace(citedDocumentsPattern(citations), '')
    .replace(INLINE_CITATION, '')
    .replace(/[ \t]+([.,;:!?])/g, '$1')
    .trim();
}
