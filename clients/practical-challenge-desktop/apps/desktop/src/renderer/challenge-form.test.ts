import { describe, expect, it } from 'vitest';
import { AUTHORING_LIMITS, templateContentSchema } from '@tpi/contracts';
import { buildTemplateFiles } from '@tpi/core';
import { validateChallengeForm, type CaseRow, type ChallengeFormValues } from './challenge-form';

const row = (overrides: Partial<CaseRow> = {}): CaseRow => ({
  name: 'small numbers',
  input: '1 2',
  expectedOutput: '3',
  ...overrides,
});

const form = (overrides: Partial<ChallengeFormValues> = {}): ChallengeFormValues => ({
  statement: 'Print the sum.',
  starterFiles: [{ path: 'Main.java', content: 'public class Main {}' }],
  publicCases: [row()],
  privateCases: [],
  ...overrides,
});

const issuesOf = (values: ChallengeFormValues) => {
  const result = validateChallengeForm(values);
  return result.ok ? [] : result.issues;
};

describe('validateChallengeForm: only the content of the challenge', () => {
  it('builds the content that makes the template, and nothing about the metadata', () => {
    const result = validateChallengeForm(
      form({ privateCases: [row({ name: 'negatives', input: '-5 2', expectedOutput: '-3' })] }),
    );
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(Object.keys(result).sort()).toEqual(['content', 'ok']);
      expect(templateContentSchema.safeParse(result.content).success).toBe(true);
      expect(result.content.publicCases).toHaveLength(1);
      expect(result.content.privateCases).toHaveLength(1);
      const built = buildTemplateFiles(result.content);
      expect(built.ok && built.value.map((file) => file.path)).toEqual([
        'consigna.md',
        'starter/Main.java',
        'tests/public/small-numbers.json',
        'tests/private/negatives.json',
      ]);
    }
  });

  it('keeps the tree of a multi-file project', () => {
    const result = validateChallengeForm(
      form({
        starterFiles: [
          { path: 'pom.xml', content: '<project/>' },
          { path: 'src/Main.java', content: 'class Main {}' },
        ],
      }),
    );
    expect(result.ok && result.content.starterFiles.map((f) => f.path)).toEqual([
      'pom.xml',
      'src/Main.java',
    ]);
  });

  it('keeps an empty input (a program that reads nothing) and accepts no private cases', () => {
    expect(validateChallengeForm(form({ publicCases: [row({ input: '' })] })).ok).toBe(true);
  });
});

describe('validateChallengeForm: validation, one problem per field', () => {
  it('requires the statement', () => {
    expect(issuesOf(form({ statement: '  ' }))).toEqual([
      { field: 'statement', message: 'The statement is required.' },
    ]);
  });

  it('needs at least one public case; private cases alone are not enough', () => {
    expect(issuesOf(form({ publicCases: [] }))).toEqual([
      { field: 'publicCases', message: 'Add at least one public case.' },
    ]);
    expect(
      issuesOf(form({ publicCases: [], privateCases: [row({ name: 'private only' })] })),
    ).toEqual([{ field: 'publicCases', message: 'Add at least one public case.' }]);
  });

  it('points at the case that is wrong, in the right group', () => {
    const issues = issuesOf(
      form({
        publicCases: [row(), row({ name: ' ' })],
        privateCases: [row({ expectedOutput: '' })],
      }),
    );
    expect(issues).toEqual([
      { field: 'public.1.name', message: 'Public case 2: the name is required.' },
      {
        field: 'private.0.expectedOutput',
        message: 'Private case 1: the expected output is required.',
      },
    ]);
  });

  it('requires some starter code', () => {
    expect(issuesOf(form({ starterFiles: [] }))).toEqual([
      { field: 'starterCode', message: 'The starter code is required.' },
    ]);
    expect(
      issuesOf(form({ starterFiles: [{ path: 'Main.java', content: '  \n' }] }))[0]?.field,
    ).toBe('starterCode');
  });

  it('applies the size limits', () => {
    const result = validateChallengeForm(
      form({
        statement: 'x'.repeat(AUTHORING_LIMITS.maxStatementLength + 1),
        starterFiles: [{ path: 'Main.java', content: 'é'.repeat(AUTHORING_LIMITS.maxFileBytes) }],
        publicCases: [row({ input: 'x'.repeat(AUTHORING_LIMITS.maxCaseTextLength + 1) })],
      }),
    );
    expect(!result.ok && result.problems).toEqual([
      expect.stringContaining('The statement is longer'),
      'A starter file is larger than 256 KB.',
      expect.stringContaining('Public case 1: the input and the output are limited'),
    ]);
  });

  it('limits the number of cases of each group', () => {
    const many = Array.from({ length: AUTHORING_LIMITS.maxCasesPerGroup + 1 }, () => row());
    expect(issuesOf(form({ publicCases: many })).map((i) => i.field)).toEqual(['publicCases']);
    expect(issuesOf(form({ privateCases: many })).map((i) => i.field)).toEqual(['privateCases']);
  });

  it('lets the template builder object to what the field rules did not see', () => {
    expect(
      issuesOf(form({ starterFiles: [{ path: '../Main.java', content: 'class Main {}' }] })),
    ).toEqual([
      {
        field: 'starterCode',
        message: 'A starter file has a path that points outside the project.',
      },
    ]);
    expect(
      issuesOf(
        form({
          starterFiles: [
            { path: 'a/Main.java', content: 'x' },
            { path: 'a\\Main.java', content: 'y' },
          ],
        }),
      ),
    ).toEqual([{ field: 'starterCode', message: 'Two starter files have the same path.' }]);

    const big = Array.from({ length: 5 }, (_, i) => ({
      path: `big${i}.java`,
      content: 'x'.repeat(AUTHORING_LIMITS.maxFileBytes - 1),
    }));
    expect(issuesOf(form({ starterFiles: big }))).toEqual([
      { field: 'starterCode', message: 'The challenge content is larger than 1 MB.' },
    ]);
  });

  it('gives the same messages in problems and in issues', () => {
    const result = validateChallengeForm(form({ statement: '', publicCases: [] }));
    expect(!result.ok && result.problems).toEqual(
      !result.ok ? result.issues.map((i) => i.message) : [],
    );
  });
});
