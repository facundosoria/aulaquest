import { describe, expect, it } from 'vitest';

import {
  bugFixFrontendScope,
  componentRootPrefix,
  evaluationExcludesBackend,
} from './bug-fix-frontend-scope';

const graded = JSON.stringify({
  composition_version: 2,
  components: [
    { id: 'api', function: 'BACKEND', root: '.' },
    { id: 'web', function: 'FRONTEND', root: 'frontend', stack_id: 'typescript-frontend' },
  ],
});

const ungraded = JSON.stringify({
  composition_version: 2,
  components: [
    { id: 'api', function: 'BACKEND', root: '.' },
    { id: 'web', function: 'FRONTEND', root: 'frontend' },
  ],
});

const COMPOSITION = '.tpi/composition.json';
const EVALUATION = 'tests/composition-evaluation.json';

const selecting = (...ids: string[]): string => JSON.stringify({ selected_components: ids });

describe('bugFixFrontendScope', () => {
  it('has no scope without a frontend', () => {
    expect(bugFixFrontendScope(null, [])).toBeNull();
    expect(bugFixFrontendScope('none', [])).toBeNull();
    expect(bugFixFrontendScope('  ', [])).toBeNull();
  });

  it('tests the Java project alone when the draft has no composition', () => {
    expect(bugFixFrontendScope('typescript', [{ path: 'frontend/src/main.ts', content: '' }])).toBe(
      'javaOnly',
    );
  });

  it('tests both projects when the frontend has its own stack and the evaluation selects it', () => {
    expect(
      bugFixFrontendScope('typescript', [
        { path: COMPOSITION, content: graded },
        { path: EVALUATION, content: selecting('api', 'web') },
      ]),
    ).toBe('eitherProject');
  });

  it('tests the Java project alone when the evaluation leaves out a frontend that has a stack', () => {
    expect(
      bugFixFrontendScope('typescript', [
        { path: COMPOSITION, content: graded },
        { path: EVALUATION, content: selecting('api') },
      ]),
    ).toBe('javaOnly');
  });

  it('tests the Java project alone when the draft has no readable evaluation', () => {
    expect(bugFixFrontendScope('typescript', [{ path: COMPOSITION, content: graded }])).toBe(
      'javaOnly',
    );
    for (const content of ['{ broken', 'null', '{}', '{"selected_components":"web"}']) {
      expect(
        bugFixFrontendScope('typescript', [
          { path: COMPOSITION, content: graded },
          { path: EVALUATION, content },
        ]),
      ).toBe('javaOnly');
    }
  });

  it('tests the Java project alone when the frontend of the composition has no stack', () => {
    expect(
      bugFixFrontendScope('angular', [
        { path: COMPOSITION, content: ungraded },
        { path: EVALUATION, content: selecting('api', 'web') },
      ]),
    ).toBe('javaOnly');
  });

  it('reads an unreadable composition as Java only instead of failing', () => {
    for (const content of ['{ broken', 'null']) {
      expect(
        bugFixFrontendScope('javascript', [
          { path: COMPOSITION, content },
          { path: EVALUATION, content: selecting('api', 'web') },
        ]),
      ).toBe('javaOnly');
    }
  });
});

describe('evaluationExcludesBackend', () => {
  const draft = (evaluation: string | null): { path: string; content: string }[] => [
    { path: COMPOSITION, content: graded },
    ...(evaluation === null ? [] : [{ path: EVALUATION, content: evaluation }]),
  ];

  it('is true when the evaluation selects components and the backend at the root is not one of them', () => {
    expect(evaluationExcludesBackend(draft(selecting('web')))).toBe(true);
  });

  it('is false when the evaluation selects the backend', () => {
    expect(evaluationExcludesBackend(draft(selecting('api')))).toBe(false);
    expect(evaluationExcludesBackend(draft(selecting('api', 'web')))).toBe(false);
  });

  it('is false without a valid evaluation that selects a component', () => {
    for (const evaluation of [null, '{ broken', '{}', selecting(), selecting('unknown')]) {
      expect(evaluationExcludesBackend(draft(evaluation))).toBe(false);
    }
    expect(evaluationExcludesBackend([{ path: EVALUATION, content: selecting('web') }])).toBe(
      false,
    );
  });
});

describe('with the backend under components/api', () => {
  const composed = JSON.stringify({
    composition_version: 2,
    components: [
      { id: 'api', function: 'BACKEND', root: 'components/api' },
      { id: 'web', function: 'FRONTEND', root: 'frontend', stack_id: 'typescript-frontend' },
    ],
  });
  const draft = (evaluation: string): { path: string; content: string }[] => [
    { path: COMPOSITION, content: composed },
    { path: EVALUATION, content: evaluation },
  ];

  it('excludes the backend only when the evaluation does not select it', () => {
    expect(evaluationExcludesBackend(draft(selecting('web')))).toBe(true);
    expect(evaluationExcludesBackend(draft(selecting('api')))).toBe(false);
    expect(evaluationExcludesBackend(draft(selecting('api', 'web')))).toBe(false);
  });

  it('still grades the frontend the evaluation selects', () => {
    expect(bugFixFrontendScope('typescript', draft(selecting('api', 'web')))).toBe('eitherProject');
    expect(bugFixFrontendScope('typescript', draft(selecting('api')))).toBe('javaOnly');
  });
});

describe('componentRootPrefix', () => {
  it('is empty for the repository root, an empty root or a missing one', () => {
    expect(componentRootPrefix(undefined)).toBe('');
    expect(componentRootPrefix({ id: 'api' })).toBe('');
    for (const root of ['.', './', '', '  ']) {
      expect(componentRootPrefix({ id: 'api', root })).toBe('');
    }
  });

  it('is the folder with a trailing slash otherwise', () => {
    expect(componentRootPrefix({ id: 'api', root: 'components/api' })).toBe('components/api/');
    expect(componentRootPrefix({ id: 'api', root: './components/api/' })).toBe('components/api/');
  });
});
