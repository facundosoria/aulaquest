import { AUTHORING_LIMITS, missingTemplateParts, type TemplateContent } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import { buildTemplateFiles, slugify, summarizeTemplate } from './template-builder';

const content = (overrides: Partial<TemplateContent> = {}): TemplateContent => ({
  statement: 'Read two integers and print their sum.',
  starterFiles: [{ path: 'Main.java', content: 'public class Main {}\n' }],
  publicCases: [{ name: 'small numbers', input: '1 2', expectedOutput: '3' }],
  privateCases: [{ name: 'negatives', input: '-5 2', expectedOutput: '-3' }],
  ...overrides,
});

const build = (value: TemplateContent) => buildTemplateFiles(value);
const issuesOf = (value: TemplateContent) => {
  const result = build(value);
  return result.ok ? [] : result.error;
};

describe('buildTemplateFiles: the form -> WorkspaceFile[] mapping', () => {
  it('maps statement, starter and the two groups of cases to their folders', () => {
    const result = build(content());
    expect(result.ok).toBe(true);
    expect(result.ok && result.value).toEqual([
      { path: 'consigna.md', content: 'Read two integers and print their sum.\n' },
      { path: 'starter/Main.java', content: 'public class Main {}\n' },
      {
        path: 'tests/public/small-numbers.json',
        content: '{\n  "name": "small numbers",\n  "input": "1 2",\n  "expectedOutput": "3"\n}\n',
      },
      {
        path: 'tests/private/negatives.json',
        content: '{\n  "name": "negatives",\n  "input": "-5 2",\n  "expectedOutput": "-3"\n}\n',
      },
    ]);
  });

  it('keeps the tree of a multi-file project under starter/', () => {
    const result = build(
      content({
        starterFiles: [
          { path: 'pom.xml', content: '<project/>' },
          { path: 'src/main/java/app/Main.java', content: 'class Main {}' },
          { path: './src/test/java/AppTest.java', content: 'class AppTest {}' },
        ],
      }),
    );
    expect(result.ok && result.value.map((file) => file.path)).toEqual([
      'consigna.md',
      'starter/pom.xml',
      'starter/src/main/java/app/Main.java',
      'starter/src/test/java/AppTest.java',
      'tests/public/small-numbers.json',
      'tests/private/negatives.json',
    ]);
  });

  it('does not put the visibility inside the test file: the folder decides it', () => {
    const result = build(content());
    const bodies = result.ok ? result.value.filter((f) => f.path.startsWith('tests/')) : [];
    for (const file of bodies) {
      expect(Object.keys(JSON.parse(file.content) as object)).toEqual([
        'name',
        'input',
        'expectedOutput',
      ]);
    }
  });

  it('produces a template the backend considers complete', () => {
    const result = build(content({ privateCases: [] }));
    expect(result.ok && missingTemplateParts(result.value.map((f) => f.path))).toEqual([]);
  });

  it('gives repeated case names distinct files and keeps the original name inside', () => {
    const result = build(
      content({
        publicCases: [
          { name: 'Edge case', input: '', expectedOutput: '1' },
          { name: 'edge  CASE!', input: '', expectedOutput: '2' },
          { name: 'EDGE-case', input: '', expectedOutput: '3' },
        ],
        privateCases: [{ name: 'Edge case', input: '', expectedOutput: '4' }],
      }),
    );
    expect(
      result.ok && result.value.map((f) => f.path).filter((p) => p.startsWith('tests/')),
    ).toEqual([
      'tests/public/edge-case.json',
      'tests/public/edge-case-2.json',
      'tests/public/edge-case-3.json',
      'tests/private/edge-case.json',
    ]);
  });

  it('trims the statement and the name, and keeps the input byte for byte', () => {
    const result = build(
      content({
        statement: '  Hello  \n\n',
        publicCases: [{ name: ' a ', input: '  1\n2\n', expectedOutput: '3\n' }],
      }),
    );
    expect(result.ok && result.value[0]?.content).toBe('Hello\n');
    const test = result.ok ? result.value.find((f) => f.path === 'tests/public/a.json') : undefined;
    expect(JSON.parse(test?.content ?? '{}')).toEqual({
      name: 'a',
      input: '  1\n2\n',
      expectedOutput: '3\n',
    });
  });
});

describe('buildTemplateFiles: validation (all the problems at once)', () => {
  it('needs at least one public case, like the backend', () => {
    expect(issuesOf(content({ publicCases: [] }))).toEqual(['public-case-missing']);
    expect(issuesOf(content({ publicCases: [], privateCases: [] }))).toEqual([
      'public-case-missing',
    ]);
  });

  it('needs a statement and a starter with some code', () => {
    expect(issuesOf(content({ statement: '  ' }))).toEqual(['statement-missing']);
    expect(issuesOf(content({ starterFiles: [] }))).toEqual(['starter-missing']);
    expect(issuesOf(content({ starterFiles: [{ path: 'Main.java', content: ' \n' }] }))).toEqual([
      'starter-missing',
    ]);
    expect(issuesOf(content({ statement: '', starterFiles: [], publicCases: [] }))).toEqual([
      'statement-missing',
      'starter-missing',
      'public-case-missing',
    ]);
  });

  it('accepts an extra empty file as long as there is code somewhere', () => {
    const result = build(
      content({
        starterFiles: [
          { path: 'Main.java', content: 'class Main {}' },
          { path: 'notes.txt', content: '' },
        ],
      }),
    );
    expect(result.ok).toBe(true);
  });

  it('refuses unsafe and repeated starter paths', () => {
    for (const path of ['../Main.java', '/abs/Main.java', 'C:\\x\\Main.java', '']) {
      expect(issuesOf(content({ starterFiles: [{ path, content: 'x' }] }))).toContain(
        'starter-path-unsafe',
      );
    }
    expect(
      issuesOf(
        content({
          starterFiles: [
            { path: 'a/Main.java', content: 'x' },
            { path: 'a\\Main.java', content: 'y' },
          ],
        }),
      ),
    ).toEqual(['starter-path-duplicate']);
  });

  it('refuses a case without a name or without an expected output, in either group', () => {
    expect(
      issuesOf(content({ publicCases: [{ name: ' ', input: '', expectedOutput: '1' }] })),
    ).toEqual(['case-incomplete']);
    expect(
      issuesOf(content({ privateCases: [{ name: 'x', input: '', expectedOutput: '' }] })),
    ).toEqual(['case-incomplete']);
  });

  it('refuses a template with too many files or too many bytes', () => {
    const many = Array.from({ length: AUTHORING_LIMITS.maxTemplateFiles }, (_, i) => ({
      path: `f${i}.java`,
      content: 'x',
    }));
    expect(issuesOf(content({ starterFiles: many }))).toContain('template-too-many-files');

    const big = Array.from({ length: 5 }, (_, i) => ({
      path: `big${i}.java`,
      content: 'é'.repeat(AUTHORING_LIMITS.maxFileBytes / 2),
    }));
    expect(issuesOf(content({ starterFiles: big }))).toEqual(['template-too-large']);
  });
});

describe('slugify', () => {
  it.each([
    ['Small numbers', 'small-numbers'],
    ['  Dos números   negativos!! ', 'dos-numeros-negativos'],
    ['Ñandú', 'nandu'],
    ['---', 'case'],
    ['', 'case'],
    ['日本語', 'case'],
    ['a'.repeat(100), 'a'.repeat(60)],
    [`${'a'.repeat(59)} b`, 'a'.repeat(59)],
  ])('%j -> %j', (name, slug) => {
    expect(slugify(name)).toBe(slug);
  });
});

describe('summarizeTemplate', () => {
  it('counts the files of each folder', () => {
    const result = build(
      content({
        starterFiles: [
          { path: 'Main.java', content: 'x' },
          { path: 'Util.java', content: 'y' },
        ],
        publicCases: [
          { name: 'a', input: '', expectedOutput: '1' },
          { name: 'b', input: '', expectedOutput: '2' },
        ],
      }),
    );
    expect(result.ok && summarizeTemplate(result.value)).toEqual({
      files: 6,
      starterFiles: 2,
      publicCases: 2,
      privateCases: 1,
    });
  });
});
