import { PLAN_EXAMPLES, planExampleFor } from './grading-plan-examples';
import { PLAN_DIMENSIONS } from './grading-plan.models';

/**
 * Ids of the closed catalog of the backend (`CriterionDescriptors` and `CriteriaConfiguration` of the
 * practical service). The catalog is served at runtime, so the front keeps its own list: adding a
 * criterion to the backend means adding it here and writing its example.
 */
const CATALOG_CRITERION_IDS: readonly string[] = [
  'short_functions',
  'single_responsibility',
  'clear_naming',
  'no_dead_code',
  'error_handling',
  'no_debug_code',
  'no_duplicated_code',
  'inheritance_polymorphism',
  'student_tests',
  'project_structure',
  'text_count',
];

const MAX_LINES = 8;
const KNOWN_IDS: readonly string[] = [...PLAN_DIMENSIONS, ...CATALOG_CRITERION_IDS];

describe('PLAN_EXAMPLES', () => {
  it('has an example for every dimension of the plan and every criterion of the catalog', () => {
    const missing = KNOWN_IDS.filter(id => planExampleFor(id) === undefined);

    expect(missing).toEqual([]);
  });

  it('has no example for an id that is neither a dimension nor a catalog criterion', () => {
    expect(Object.keys(PLAN_EXAMPLES).sort()).toEqual([...KNOWN_IDS].sort());
    expect(planExampleFor('some-ai-criterion')).toBeUndefined();
    expect(planExampleFor('toString')).toBeUndefined();
    expect(planExampleFor('')).toBeUndefined();
  });

  it('gives each example a flagged and an accepted snippet that stay short', () => {
    const problems: string[] = [];
    for (const [id, example] of Object.entries(PLAN_EXAMPLES)) {
      const snippets: readonly (readonly [string, string])[] = [
        ['bad', example.bad],
        ['good', example.good],
      ];
      for (const [kind, code] of snippets) {
        if (code.trim().length === 0) problems.push(`${id}.${kind} is empty`);
        if (code.split('\n').length > MAX_LINES) problems.push(`${id}.${kind} is too long`);
        if (code.includes('\t')) problems.push(`${id}.${kind} has a tab`);
      }
      if (example.bad === example.good) problems.push(`${id} has the same snippet twice`);
    }

    expect(problems).toEqual([]);
  });

  it('writes the snippets with English identifiers only, keeping Spanish for the comments', () => {
    const spanish = /[áéíóúñ¿¡]/i;
    const withoutComments = (code: string): string =>
      code
        .split('\n')
        .map(row => row.replace(/\/\/.*$/, ''))
        .join('\n');
    const problems = Object.entries(PLAN_EXAMPLES)
      .filter(([, example]) => spanish.test(withoutComments(example.bad + example.good)))
      .map(([id]) => id);

    expect(problems).toEqual([]);
  });

  it('writes the comments of the snippets in Spanish', () => {
    const english = /\b(the|never|too|rule|fails|passes|copied|levels|methods|written)\b/i;
    const problems = Object.entries(PLAN_EXAMPLES).flatMap(([id, example]) =>
      (example.bad + '\n' + example.good)
        .split('\n')
        .map(row => /\/\/(.*)$/.exec(row)?.[1] ?? '')
        .filter(comment => english.test(comment))
        .map(comment => `${id}:${comment}`),
    );

    expect(problems).toEqual([]);
  });
});
