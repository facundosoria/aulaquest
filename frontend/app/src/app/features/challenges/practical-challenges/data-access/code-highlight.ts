/**
 * A light highlighter for the read-only code of the inline workbench: keywords, types, functions,
 * strings, numbers and comments of the languages the inline challenges are written in. It only
 * decides the color of each piece of text; it never changes the text, so offsets and selections
 * stay exact.
 */

/** What a piece of code is, for its color. */
export type CodeTokenKind =
  'keyword' | 'type' | 'function' | 'string' | 'number' | 'comment' | 'text';

/** A piece of code and what it is. */
export interface CodeToken {
  readonly text: string;
  readonly kind: CodeTokenKind;
}

/** What a line leaves open for the next one: only a block comment carries over. */
export interface HighlightState {
  inBlockComment: boolean;
}

const words = (list: string): ReadonlySet<string> => new Set(list.split(/\s+/));

const JAVA = words(
  'abstract assert boolean break byte case catch char class const continue default do double ' +
    'else enum extends false final finally float for goto if implements import instanceof int ' +
    'interface long native new null package private protected public record return short static ' +
    'strictfp super switch synchronized this throw throws transient true try var void volatile ' +
    'while yield',
);

const JAVASCRIPT_WORDS =
  'async await break case catch class const continue debugger default delete do else export ' +
  'extends false finally for from function if import in instanceof let new null of return ' +
  'static super switch this throw true try typeof undefined var void while with yield';

const JAVASCRIPT = words(JAVASCRIPT_WORDS);

const TYPESCRIPT = words(
  `${JAVASCRIPT_WORDS} abstract any as boolean declare enum implements interface keyof namespace ` +
    'never number private protected public readonly string type unknown',
);

const CSHARP = words(
  'abstract as async await base bool break byte case catch char checked class const continue ' +
    'decimal default delegate do double else enum event explicit extern false finally fixed float ' +
    'for foreach get goto if implicit in int interface internal is lock long namespace new null ' +
    'object operator out override params private protected public readonly record ref return ' +
    'sbyte sealed set short sizeof static string struct switch this throw true try typeof uint ' +
    'ulong unchecked unsafe ushort using var virtual void volatile while',
);

/** SQL keywords, compared in lower case: SQL does not tell `SELECT` from `select`. */
const SQL = words(
  'select from where and or not insert into values update set delete create table drop alter ' +
    'join inner left right outer full cross on as group by order having limit offset distinct ' +
    'union all null is in like between exists case when then else end primary key foreign ' +
    'references default count sum avg min max asc desc with',
);

const KEYWORDS: Readonly<Record<string, ReadonlySet<string>>> = {
  java: JAVA,
  javascript: JAVASCRIPT,
  typescript: TYPESCRIPT,
  csharp: CSHARP,
  sql: SQL,
};

/** Built-in types, colored apart from the keywords; SQL ones are compared in lower case. */
const TYPES: Readonly<Record<string, ReadonlySet<string>>> = {
  java: words('boolean byte char double float int long short void'),
  javascript: new Set<string>(),
  typescript: words('any bigint boolean never number object string symbol unknown void'),
  csharp: words(
    'bool byte char decimal double dynamic float int long object sbyte short string uint ulong ' +
      'ushort void',
  ),
  sql: words(
    'bigint boolean char date decimal float int integer numeric serial smallint text timestamp ' +
      'varchar',
  ),
};

const NO_WORDS: ReadonlySet<string> = new Set<string>();
const IDENTIFIER = /^[A-Za-z_$][\w$]*/;
const NUMBER = /^\d+(\.\d+)?[A-Za-z]?/;
/** Opens a call or a declaration: the name before it is a function. */
const CALL = /^\s*\(/;
/** A name in PascalCase, as classes and types are written: a capital and some lower case. */
const PASCAL_CASE = /^[A-Z][\w$]*[a-z][\w$]*$/;

/**
 * What a word of code is: a built-in type, a keyword, a function being called or declared, a type
 * written in PascalCase, or plain text. SQL compares its words in lower case and has no PascalCase
 * types.
 * @param word the word
 * @param after the rest of the line after the word
 * @param types the built-in types of the language
 * @param keywords the keywords of the language
 * @param sql whether the language is SQL
 * @returns what the word is
 */
const wordKind = (
  word: string,
  after: string,
  types: ReadonlySet<string>,
  keywords: ReadonlySet<string>,
  sql: boolean,
): CodeTokenKind => {
  const key = sql ? word.toLowerCase() : word;
  if (types.has(key)) return 'type';
  if (keywords.has(key)) return 'keyword';
  if (CALL.test(after)) return 'function';
  if (!sql && PASCAL_CASE.test(word)) return 'type';
  return 'text';
};

/**
 * Splits one line of code into colored pieces. A block comment left open goes on in the next
 * line through `state`. An unknown language gives the whole line as plain text.
 * @param text the line
 * @param language Monaco id of the language (`java`, `javascript`, `typescript`, `csharp`, `sql`)
 * @param state what the previous line left open; updated for the next one
 * @returns the pieces, whose texts joined give the line back
 */
export const highlightLine = (
  text: string,
  language: string,
  state: HighlightState = { inBlockComment: false },
): CodeToken[] => {
  const keywords = KEYWORDS[language];
  if (!keywords) {
    return text ? [{ text, kind: 'text' }] : [];
  }
  const sql = language === 'sql';
  const types = TYPES[language] ?? NO_WORDS;
  const tokens: CodeToken[] = [];
  const push = (piece: string, kind: CodeTokenKind): void => {
    if (!piece) return;
    const last = tokens[tokens.length - 1];
    if (last?.kind === kind) {
      tokens[tokens.length - 1] = { text: last.text + piece, kind };
    } else {
      tokens.push({ text: piece, kind });
    }
  };
  let index = 0;
  while (index < text.length) {
    if (state.inBlockComment) {
      const end = text.indexOf('*/', index);
      if (end < 0) {
        push(text.slice(index), 'comment');
        break;
      }
      push(text.slice(index, end + 2), 'comment');
      index = end + 2;
      state.inBlockComment = false;
      continue;
    }
    const pair = text.slice(index, index + 2);
    if (pair === (sql ? '--' : '//')) {
      push(text.slice(index), 'comment');
      break;
    }
    if (pair === '/*') {
      state.inBlockComment = true;
      push(pair, 'comment');
      index += 2;
      continue;
    }
    const char = text[index];
    if (char === '"' || char === "'" || (char === '`' && !sql)) {
      let end = index + 1;
      while (end < text.length && text[end] !== char) {
        end += text[end] === '\\' ? 2 : 1;
      }
      push(text.slice(index, end + 1), 'string');
      index = end + 1;
      continue;
    }
    const previous = index > 0 ? text[index - 1] : '';
    const rest = text.slice(index);
    const number = /\d/.test(char) && !/[\w$]/.test(previous) ? NUMBER.exec(rest) : null;
    if (number) {
      push(number[0], 'number');
      index += number[0].length;
      continue;
    }
    const word = IDENTIFIER.exec(rest);
    if (word) {
      push(word[0], wordKind(word[0], text.slice(index + word[0].length), types, keywords, sql));
      index += word[0].length;
      continue;
    }
    push(char, 'text');
    index++;
  }
  return tokens;
};
