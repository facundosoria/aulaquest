import { TestClass } from './test-tree.models';

/** Comments, verbatim, raw and plain strings and char literals, blanked before scanning. */
const COMMENTS_AND_LITERALS =
  /\/\/[^\n]*|\/\*[\s\S]*?\*\/|@"(?:""|[^"])*"|"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'/g;

const NAMESPACE = /namespace\s+([\p{L}_][\p{L}\p{N}_.]*)\s*([;{])/uy;
const CLASS_HEADER = /\bclass\s+([\p{L}_][\p{L}\p{N}_]*)\s*(<)?/u;
const IDENTIFIER_BEFORE_PAREN = /([\p{L}_][\p{L}\p{N}_]*)\s*$/u;
const IDENTIFIER_CHAR = /[\p{L}\p{N}_]/u;

/**
 * Test classes of a C# file the Sandbox can select: the top-level classes marked `[TestClass]`,
 * named `<namespace>.<Class>` (or just the class when it has no namespace), with the methods marked
 * `[TestMethod]` or `[DataTestMethod]`. Nested and generic classes are skipped, as the backend
 * rejects them. Pure; never throws.
 *
 * ponytail: brace-depth scanner, not a C# parser. It reads attribute lists and `namespace` blocks;
 * `#if` branches, classes named by a preprocessor symbol and partial classes split across files
 * are not understood. Move to a real parser if those show up.
 * @param content source of the `.cs` file
 * @returns the test classes in source order
 */
export function csharpTestClasses(content: string): TestClass[] {
  const code = content.replace(COMMENTS_AND_LITERALS, ' ');
  const result: TestClass[] = [];
  const blocks: { name: string; depth: number }[] = [];
  let fileNamespace = '';
  let current: { methods: string[]; depth: number } | null = null;
  let depth = 0;
  let index = 0;

  const qualified = (name: string): string => {
    const namespace = [fileNamespace, ...blocks.map(block => block.name)]
      .filter(part => part !== '')
      .join('.');
    return namespace === '' ? name : `${namespace}.${name}`;
  };

  while (index < code.length) {
    const char = code[index];
    if (char === '{') {
      depth++;
    } else if (char === '}') {
      if (current?.depth === depth) {
        current = null;
      }
      if (blocks.at(-1)?.depth === depth) {
        blocks.pop();
      }
      depth--;
    } else if (char === '[') {
      const { names, end } = readAttributes(code, index);
      const stop = code.slice(end).search(/[({;=]/);
      const header = stop < 0 ? '' : code.slice(end, end + stop);
      const declaration = CLASS_HEADER.exec(header);
      if (names.has('TestClass') && declaration && !declaration[2] && depth === blocks.length) {
        const methods: string[] = [];
        result.push({ name: qualified(declaration[1]), methods });
        current = { methods, depth: depth + 1 };
      } else if (
        current?.depth === depth &&
        (names.has('TestMethod') || names.has('DataTestMethod')) &&
        stop >= 0 &&
        code[end + stop] === '('
      ) {
        const method = IDENTIFIER_BEFORE_PAREN.exec(header)?.[1];
        if (method && !current.methods.includes(method)) {
          current.methods.push(method);
        }
      }
      index = end;
      continue;
    } else if (
      code.startsWith('namespace', index) &&
      !IDENTIFIER_CHAR.test(code[index - 1] ?? '')
    ) {
      NAMESPACE.lastIndex = index;
      const match = NAMESPACE.exec(code);
      if (match) {
        if (match[2] === ';') {
          fileNamespace = match[1];
        } else {
          depth++;
          blocks.push({ name: match[1], depth });
        }
        index += match[0].length;
        continue;
      }
    }
    index++;
  }
  return result;
}

/**
 * Reads the run of attribute lists that starts at `at` (`[A, B(1)] [C]`).
 * @returns the attribute names without arguments or the `Attribute` suffix, and where the run ends
 */
function readAttributes(code: string, at: number): { names: Set<string>; end: number } {
  const names = new Set<string>();
  let index = at;
  while (code[index] === '[') {
    let nesting = 0;
    let arguments_ = 0;
    let list = '';
    let end = index;
    for (; end < code.length; end++) {
      const char = code[end];
      if (char === '[') {
        nesting++;
      } else if (char === ']' && --nesting === 0) {
        break;
      } else if (char === '(') {
        arguments_++;
      } else if (char === ')') {
        arguments_--;
      } else if (arguments_ === 0 && nesting > 0) {
        list += char;
      }
    }
    list
      .split(',')
      .map(entry => entry.replace(/^\s*\w+\s*:/, '').trim())
      .filter(entry => entry !== '')
      .forEach(entry =>
        names.add(entry.slice(entry.lastIndexOf('.') + 1).replace(/Attribute$/, '')),
      );
    index = end + 1;
    while (index < code.length && /\s/.test(code[index])) {
      index++;
    }
  }
  return { names, end: index };
}
