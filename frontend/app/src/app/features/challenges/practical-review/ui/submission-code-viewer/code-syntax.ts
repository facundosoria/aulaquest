import {
  languageDefinition,
  monacoLanguageForPath,
} from '../../../practical-challenges/data-access/language-registry';
import type { PatchRow } from '../../data-access/unified-patch';

/** Token family of a span. Each one maps to a CSS class; anything else is `plain`. */
export type SyntaxKind = 'plain' | 'keyword' | 'string' | 'comment' | 'number' | 'type' | 'meta';

/** A piece of a line with the family its characters belong to. Text is never HTML. */
export interface SyntaxSpan {
  readonly text: string;
  readonly kind: SyntaxKind;
}

/** Subset of Monaco's token that the viewer reads. */
export interface MonacoToken {
  readonly offset: number;
  readonly type: string;
}

/** A file to highlight: its rows, in the order they are shown, and the Monaco language. */
export interface HighlightSource {
  readonly path: string;
  readonly languageId: string;
  readonly rows: readonly PatchRow[];
}

/**
 * Monaco language of a file. Same rule as the registry-based read of the submitted code: the
 * language of the course when the extension matches it, otherwise the one the path implies.
 * @param path path of the file inside the submission
 * @param languageCode code of the language of the challenge (e.g. `JAVA`)
 * @returns the Monaco language id, `plaintext` when there is none
 */
export function codeLanguageId(path: string, languageCode: string | null | undefined): string {
  const definition = languageCode ? languageDefinition(languageCode) : undefined;
  if (definition?.monacoId === 'plaintext') return 'plaintext';
  const extension = path.split('.').pop()?.toLowerCase() ?? '';
  return definition?.extensions.includes(extension)
    ? definition.monacoId
    : monacoLanguageForPath(path);
}

/**
 * Maps a Monaco token type (`keyword.java`, `type.identifier.java`...) to a span family. Markup
 * (XML, HTML) names its tokens apart: tags read as keywords, attribute names as types and their
 * values as strings, and `metatag` (`<?xml ...?>`, doctype) falls under `meta`.
 */
export function syntaxKindOf(tokenType: string): SyntaxKind {
  if (tokenType.startsWith('comment')) return 'comment';
  if (tokenType.startsWith('keyword') || tokenType.startsWith('tag')) return 'keyword';
  if (tokenType.startsWith('string') || tokenType.startsWith('attribute.value')) return 'string';
  if (tokenType.startsWith('number')) return 'number';
  if (tokenType.startsWith('type') || tokenType.startsWith('attribute.name')) return 'type';
  if (tokenType.startsWith('annotation') || tokenType.startsWith('meta')) return 'meta';
  return 'plain';
}

/**
 * Cuts one line into spans from Monaco's token offsets. Text before the first token, and any
 * line Monaco did not tokenize, stays `plain`.
 */
export function spansOf(text: string, tokens: readonly MonacoToken[]): SyntaxSpan[] {
  if (text === '') return [];
  const spans: SyntaxSpan[] = [];
  const first = tokens[0]?.offset ?? text.length;
  if (first > 0) spans.push({ text: text.slice(0, first), kind: 'plain' });
  tokens.forEach((token, index) => {
    const end = tokens[index + 1]?.offset ?? text.length;
    const piece = text.slice(token.offset, end);
    if (piece !== '') spans.push({ text: piece, kind: syntaxKindOf(token.type) });
  });
  return spans;
}

/** Plain spans of a whole text, used while the highlighter loads or when it is unavailable. */
export function plainSpans(text: string): SyntaxSpan[] {
  return text === '' ? [] : [{ text, kind: 'plain' }];
}

/** Tokenizes a text by lines, as Monaco does. Injected so tests never load the editor. */
export type CodeTokenizer = (
  text: string,
  languageId: string,
) => readonly (readonly MonacoToken[])[];

/** Loads Monaco's tokenizer on first use, so the review page does not pay for it earlier. */
export async function loadMonacoTokenizer(): Promise<CodeTokenizer> {
  const { default: monaco } = await import('../../../practical-challenges/ui/monaco/monaco-setup');
  return (text, languageId) => monaco.editor.tokenize(text, languageId);
}

/**
 * Grammar used to colour a language that has none of its own in the tokenizer. Monaco's JSON is a
 * language service that only starts with an editor model, never for a bare `tokenize`; JSON is a
 * subset of JavaScript, whose grammar colours its strings, numbers and literals the same way.
 */
const TOKENIZE_AS: Readonly<Record<string, string>> = { json: 'javascript' };

/** How long a grammar may take to load before the text is tokenized anyway. */
const GRAMMAR_ATTEMPTS = 40;
const GRAMMAR_RETRY_MS = 25;

/**
 * Monaco loads a language grammar in the background the first time it sees the language, and
 * until it is loaded `tokenize` answers with one untyped token per line. Waits for a typed
 * answer, bounded, so the first file of a view is not left uncoloured.
 * @param tokenize the tokenizer
 * @param languageId language to wait for
 */
async function untilGrammarLoaded(tokenize: CodeTokenizer, languageId: string): Promise<void> {
  for (let attempt = 0; attempt < GRAMMAR_ATTEMPTS; attempt += 1) {
    const [first] = tokenize('x', languageId)[0] ?? [];
    if (first && first.type !== '') return;
    await new Promise(resolve => setTimeout(resolve, GRAMMAR_RETRY_MS));
  }
}

/**
 * Highlights the code rows of one file. Hunk bands are not code and stay plain. A failure to
 * load or run the tokenizer falls back to plain text instead of blocking the view.
 * @param source the rows of one file and its language
 * @param loadTokenizer resolves the tokenizer; Monaco's by default
 * @returns one list of spans per row, aligned with `source.rows`
 */
export async function highlightRows(
  source: HighlightSource,
  loadTokenizer: () => Promise<CodeTokenizer> = loadMonacoTokenizer,
): Promise<SyntaxSpan[][]> {
  const plain = source.rows.map(row => plainSpans(row.text));
  if (source.languageId === 'plaintext') return plain;

  const codeRows = source.rows.filter(row => row.kind !== 'hunk');
  const languageId = TOKENIZE_AS[source.languageId] ?? source.languageId;
  try {
    const tokenize = await loadTokenizer();
    await untilGrammarLoaded(tokenize, languageId);
    const lines = tokenize(codeRows.map(row => row.text).join('\n'), languageId);
    let next = 0;
    return source.rows.map((row, index) => {
      if (row.kind === 'hunk') return plain[index] ?? [];
      const tokens = lines[next] ?? [];
      next += 1;
      return spansOf(row.text, tokens);
    });
  } catch {
    return plain;
  }
}
