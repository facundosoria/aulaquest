/** Words kept as they are, like the comparison does; every other word is an identifier. */
const KEYWORDS: ReadonlySet<string> = new Set(
  (
    'abstract and as assert async await boolean break byte case catch char class const continue def default del do ' +
    'double elif else enum except export extends false final finally float for from fn func function global if ' +
    'implements import in instanceof int interface is lambda let long match new none not null or package pass ' +
    'private protected public raise return select short static struct super switch this throw throws true try ' +
    'type typeof undefined var void volatile where while with yield insert update delete join group order having ' +
    'union create table values into limit distinct'
  ).split(' '),
);

const isLetter = (char: string): boolean => /[\p{L}_$]/u.test(char);
const isDigit = (char: string): boolean => /\d/.test(char);
const isWordChar = (char: string): boolean => /[\p{L}\d_$]/u.test(char);

/** Markup and style sheets: the comparison keeps their names and values, so only the exact text matches. */
const LITERAL_EXTENSIONS: ReadonlySet<string> = new Set(['html', 'css', 'scss']);

/**
 * What the comparison actually sees of a piece of code: names, texts and numbers collapse into `id`, `str` and
 * `num`, comments and spacing vanish, and keywords and symbols stay. Markup and style sheets keep their names,
 * texts and numbers instead, as the comparison does. Two snippets that differ in text but read the same here are
 * the ones it calls similar. It mirrors the backend tokenizer closely enough to explain a match; the backend
 * result is the one that counts.
 * @param text the snippet
 * @param file the file it comes from, whose extension picks the comment style and whether names are kept
 * @returns the tokens
 */
export function similarityTokens(text: string, file: string): readonly string[] {
  const extension = file.includes('.') ? file.slice(file.lastIndexOf('.') + 1).toLowerCase() : '';
  const hash = ['py', 'rb', 'sh'].includes(extension);
  const dash = extension === 'sql';
  const literal = LITERAL_EXTENSIONS.has(extension);
  const tokens: string[] = [];
  let index = 0;
  while (index < text.length) {
    const char = text[index];
    if (/\s/.test(char)) {
      index += 1;
    } else if (extension === 'html' && text.startsWith('<!--', index)) {
      const end = text.indexOf('-->', index + 4);
      index = end < 0 ? text.length : end + 3;
    } else if (
      (hash && char === '#') ||
      (dash && text.startsWith('--', index)) ||
      (!hash && !dash && text.startsWith('//', index))
    ) {
      const end = text.indexOf('\n', index);
      index = end < 0 ? text.length : end;
    } else if (!hash && text.startsWith('/*', index)) {
      const end = text.indexOf('*/', index + 2);
      index = end < 0 ? text.length : end + 2;
    } else if (char === '"' || char === "'" || char === '`') {
      let end = index + 1;
      while (end < text.length && text[end] !== char) end += text[end] === '\\' ? 2 : 1;
      tokens.push(literal ? text.slice(index, end + 1) : 'str');
      index = end + 1;
    } else if (isDigit(char)) {
      const start = index;
      while (index < text.length && isWordChar(text[index])) index += 1;
      tokens.push(literal ? text.slice(start, index) : 'num');
    } else if (isLetter(char)) {
      const start = index;
      while (index < text.length && isWordChar(text[index])) index += 1;
      const word = text.slice(start, index).toLowerCase();
      tokens.push(literal || KEYWORDS.has(word) ? word : 'id');
    } else {
      tokens.push(char);
      index += 1;
    }
  }
  return tokens;
}

/** Most tokens of a shared run that are printed before it is cut. */
const MAX_SHOWN = 24;

/**
 * The longest run of tokens the two snippets have in common, which is what the comparison matched: a run
 * of a few symbols and keywords, not the whole snippet. Names, texts and numbers count as the same class.
 * @param left the normalized tokens of one side
 * @param right the normalized tokens of the other
 * @returns the shared run, printed with spaces and cut when it is long; empty when nothing is shared
 */
export function sharedRun(left: readonly string[], right: readonly string[]): string {
  let best = 0;
  let end = 0;
  let previous = new Array<number>(right.length + 1).fill(0);
  for (let row = 1; row <= left.length; row++) {
    const current = new Array<number>(right.length + 1).fill(0);
    for (let column = 1; column <= right.length; column++) {
      if (left[row - 1] === right[column - 1]) {
        current[column] = previous[column - 1] + 1;
        if (current[column] > best) {
          best = current[column];
          end = row;
        }
      }
    }
    previous = current;
  }
  const run = left.slice(end - best, end);
  return run.length > MAX_SHOWN ? run.slice(0, MAX_SHOWN).join(' ') + ' …' : run.join(' ');
}
