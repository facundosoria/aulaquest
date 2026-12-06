import {
  isValidVitestSelector,
  isValidVitestTestName,
  parseVitestTestList,
  vitestTestNames,
} from './vitest-names';

const SUITE = `import { describe, expect, it, test } from 'vitest';

import { sum } from '../src/sum';

describe('sum', () => {
  it('sums two numbers', () => {
    expect(sum(1, 2)).toBe(3);
  });

  test("keeps the sign", () => {
    expect(sum(-1, 1)).toBe(0);
  });

  it('adds, but slowly', () => {
    expect(sum(0, 0)).toBe(0);
  });

  it.each([1, 2])('adds %i', value => {
    expect(value).toBeGreaterThan(0);
  });

  it.only('runs alone', () => {});
  it.skip('is skipped', () => {});
});

describe("with a comma, in the title", () => {
  it('works', () => {});
});

// it('commented out', () => {});
/* test('also commented out', () => {}); */
`;

describe('vitestTestNames', () => {
  it('reads the describe and it titles of a component test file', () => {
    expect(vitestTestNames(SUITE)).toEqual([
      'sum > sums two numbers',
      'sum > keeps the sign',
      'sum > adds, but slowly',
      'sum > adds %i',
      'sum > runs alone',
      'sum > is skipped',
      'with a comma, in the title > works',
    ]);
  });

  it('joins nested describe blocks of any depth with " > "', () => {
    const content = `
      describe('math', () => {
        describe.skip('nested', () => {
          it('divides', () => {});
        });
        it('after the nested block', () => {});
      });
      it('top level', () => {});
    `;

    expect(vitestTestNames(content)).toEqual([
      'math > nested > divides',
      'math > after the nested block',
      'top level',
    ]);
  });

  it('keeps the bare title of a test outside any describe', () => {
    expect(vitestTestNames(`test('alone', () => {}); it("also alone", () => {});`)).toEqual([
      'alone',
      'also alone',
    ]);
  });

  it('ignores comments, strings and interpolated titles', () => {
    const content = `
      // it('line comment', () => {});
      /* it('block comment', () => {}); */
      const text = "it('inside a string', () => {})";
      it(\`interpolated \${name}\`, () => {});
      it('real one', () => {});
    `;

    expect(vitestTestNames(content)).toEqual(['real one']);
  });

  it('reports no titles for a file without tests', () => {
    expect(vitestTestNames('export const sum = (a: number) => a;')).toEqual([]);
  });

  it('keeps braces inside a regular expression literal out of the describe blocks', () => {
    const content = `
      describe('math', () => {
        const brace = /\\{/;
        it('inside', () => {});
      });
      it('top level', () => {});
    `;

    expect(vitestTestNames(content)).toEqual(['math > inside', 'top level']);
  });

  it('does not give the title of a describe without an inline body to the next block', () => {
    const content = `
      describe('shared', sharedSuite);
      if (enabled) {
        it('inside a plain block', () => {});
      }
    `;

    expect(vitestTestNames(content)).toEqual(['inside a plain block']);
  });

  it('still reads division and a describe with a function body', () => {
    const content = `
      describe('ratio', function () {
        const half = total / 2 / 1;
        it('halves', () => {});
      });
    `;

    expect(vitestTestNames(content)).toEqual(['ratio > halves']);
  });
});

describe('isValidVitestSelector', () => {
  it('accepts a test file path relative to the component folder', () => {
    expect(isValidVitestSelector('src/sum.spec.ts')).toBe(true);
    expect(isValidVitestSelector('sum.test.ts')).toBe(true);
    expect(isValidVitestSelector('src/sum.test.mts')).toBe(true);
    expect(isValidVitestSelector('src/sum.spec.js')).toBe(true);
  });

  it('refuses a selector that is not a test file under the component', () => {
    expect(isValidVitestSelector('src/sum.ts')).toBe(false);
    expect(isValidVitestSelector('src/helper.spec.ts')).toBe(true);
    expect(isValidVitestSelector('/src/sum.spec.ts')).toBe(false);
    expect(isValidVitestSelector('../sum.spec.ts')).toBe(false);
    expect(isValidVitestSelector('')).toBe(false);
  });
});

describe('isValidVitestTestName', () => {
  it('accepts a bare test title, with spaces and commas', () => {
    expect(isValidVitestTestName('sums two numbers')).toBe(true);
    expect(isValidVitestTestName('adds, but slowly')).toBe(true);
  });

  it('accepts a full name with its describe path', () => {
    expect(isValidVitestTestName('math > nested > divides')).toBe(true);
  });

  it('refuses a blank title or one that holds the list separator', () => {
    expect(isValidVitestTestName('')).toBe(false);
    expect(isValidVitestTestName('   ')).toBe(false);
    expect(isValidVitestTestName('adds\nbut slowly')).toBe(false);
  });
});

describe('parseVitestTestList', () => {
  it('splits a typed list on line breaks and reports each invalid title', () => {
    const parsed = parseVitestTestList('sums two numbers\n\nsums two numbers\n');

    expect(parsed.methods).toEqual(['sums two numbers', 'sums two numbers']);
    expect(parsed.errors).toEqual([{ code: 'duplicate', name: 'sums two numbers' }]);
  });

  it('keeps a title with a comma whole when the list is edited', () => {
    const parsed = parseVitestTestList('adds, but slowly\nkeeps the sign');

    expect(parsed.methods).toEqual(['adds, but slowly', 'keeps the sign']);
    expect(parsed.errors).toEqual([]);
  });

  it('reports more than 100 titles', () => {
    const input = Array.from({ length: 101 }, (_, index) => `test ${index}`).join('\n');

    expect(parseVitestTestList(input).errors).toEqual([{ code: 'tooMany' }]);
  });
});
