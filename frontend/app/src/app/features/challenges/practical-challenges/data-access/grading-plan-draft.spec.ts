import {
  countPlanChanges,
  evaluationOrder,
  locateServerIssues,
  planNavItems,
  publishPreview,
  validatePlan,
} from './grading-plan-draft';
import { GradingPlanDocument, GradingPlanItem } from './grading-plan.models';
import { CatalogCriterion } from './rubric-document.models';

const system = (
  itemId: string,
  weight: number,
  extra: Partial<GradingPlanItem> = {},
): GradingPlanItem => ({
  itemId,
  source: 'DETERMINISTIC',
  refType: 'DIMENSION',
  refId: itemId.toUpperCase(),
  weight,
  priority: 1,
  minimum: null,
  configuration: { label: '', description: '', params: {} },
  ...extra,
});

const ai = (
  itemId: string,
  weight: number,
  extra: Partial<GradingPlanItem> = {},
): GradingPlanItem =>
  system(itemId, weight, {
    source: 'NON_DETERMINISTIC',
    refType: 'LLM_CRITERION',
    refId: itemId,
    configuration: { label: 'Names', description: 'Clear names', params: {} },
    ...extra,
  });

const documentOf = (
  items: GradingPlanItem[],
  extra: Partial<GradingPlanDocument> = {},
): GradingPlanDocument => ({
  schemaVersion: 1,
  language: 'JAVA',
  passingThreshold: 60,
  items,
  instructionSections: [],
  ...extra,
});

const keysOf = (document: GradingPlanDocument): string[] =>
  validatePlan(document).map(issue => `${issue.target}:${issue.index}:${issue.field}:${issue.key}`);

describe('validatePlan', () => {
  it('accepts a plan whose weights add up to 100', () => {
    expect(validatePlan(documentOf([system('correctness', 60), ai('names', 40)]))).toEqual([]);
  });

  it('asks for at least one item', () => {
    expect(keysOf(documentOf([]))).toEqual(['plan:null:null:noItems']);
  });

  it('flags a total that is not 100, with the total', () => {
    const issues = validatePlan(documentOf([system('correctness', 60), ai('names', 30)]));
    expect(issues.length).toBe(1);
    expect(issues[0].key).toBe('weightTotal');
    expect(issues[0].params).toEqual({ total: 90 });
  });

  it('flags a weight that is zero, above 100 or has more than two decimals', () => {
    const document = documentOf([system('correctness', 0), ai('names', 33.333)]);
    expect(keysOf(document)).toContain('item:0:weight:weightRange');
    expect(keysOf(document)).toContain('item:1:weight:weightDecimals');
  });

  it('flags a minimum outside 0 to 100 and a threshold outside 0 to 100', () => {
    const document = documentOf([system('correctness', 100, { minimum: 101 })], {
      passingThreshold: -1,
    });
    expect(keysOf(document)).toEqual([
      'threshold:null:null:thresholdRange',
      'item:0:minimum:minimumRange',
    ]);
  });

  it('asks an AI item for a label and a description, and an instruction for title and content', () => {
    const document = documentOf(
      [ai('names', 100, { configuration: { label: ' ', description: '', params: {} } })],
      { instructionSections: [{ sectionId: 's1', title: '', content: '' }] },
    );
    expect(keysOf(document)).toEqual([
      'item:0:label:labelRequired',
      'item:0:description:descriptionRequired',
      'section:0:title:sectionTitleRequired',
      'section:0:content:sectionContentRequired',
    ]);
  });

  it('flags a priority that is not a whole number from 1', () => {
    expect(
      keysOf(documentOf([system('a', 50, { priority: 0 }), system('b', 50, { priority: 1.5 })])),
    ).toEqual(['item:0:priority:priorityInvalid', 'item:1:priority:priorityInvalid']);
  });

  it('flags repeated item ids', () => {
    expect(keysOf(documentOf([system('a', 50), system('a', 50, { refId: 'OTHER' })]))).toEqual([
      'item:1:null:duplicateItem',
    ]);
  });
});

describe('locateServerIssues', () => {
  it('places an error on the item and field its path names', () => {
    const located = locateServerIssues([
      { field: 'document.items[2].weight', code: 'VALIDATION_OUT_OF_RANGE', params: { max: 100 } },
      { field: 'document.items[0].configuration.label', code: 'VALIDATION_REQUIRED' },
      { field: 'document.passing_threshold', code: 'VALIDATION_OUT_OF_RANGE' },
      { field: 'document.instruction_sections[1].title', code: 'VALIDATION_REQUIRED' },
      { field: 'document', code: 'VALIDATION_INVALID_VALUE' },
    ]);
    expect(
      located.map(issue => `${issue.target}:${issue.index}:${issue.field}:${issue.code}`),
    ).toEqual([
      'item:2:weight:VALIDATION_OUT_OF_RANGE',
      'item:0:label:VALIDATION_REQUIRED',
      'threshold:null:null:VALIDATION_OUT_OF_RANGE',
      'section:1:title:VALIDATION_REQUIRED',
      'plan:null:null:VALIDATION_INVALID_VALUE',
    ]);
    expect(located.every(issue => issue.key === 'server')).toBe(true);
  });
});

describe('countPlanChanges', () => {
  const base = documentOf([system('correctness', 60), ai('names', 40)], {
    instructionSections: [{ sectionId: 's1', title: 'T', content: 'C' }],
  });

  it('is zero for the same document', () => {
    expect(countPlanChanges(base, structuredClone(base))).toBe(0);
  });

  it('counts each changed field, added item, removed item and section edit', () => {
    const draft = documentOf([system('correctness', 65, { minimum: 50 }), ai('tests', 35)], {
      passingThreshold: 70,
      instructionSections: [{ sectionId: 's1', title: 'T2', content: 'C' }],
    });
    // threshold, weight + minimum of correctness, tests added, names removed, section title
    expect(countPlanChanges(base, draft)).toBe(6);
  });
});

describe('planNavItems', () => {
  it('splits system and AI items', () => {
    const document = documentOf(
      [
        system('correctness', 50),
        ai('names', 30),
        system('short_functions', 20, {
          refType: 'CATALOG_CRITERION',
          refId: 'short_functions',
          configuration: { label: 'Short functions', description: '', params: {} },
        }),
      ],
      { instructionSections: [{ sectionId: 's1', title: 'T', content: 'C' }] },
    );
    const { systemItems, aiItems } = planNavItems(document, []);
    expect(systemItems.map(entry => entry.key)).toEqual([
      'item:correctness',
      'item:short_functions',
    ]);
    expect(systemItems[0].label).toBe('rubricAuthoring.dimensions.correctness');
    expect(systemItems[0].literal).toBeFalsy();
    expect(systemItems[1].label).toBe('Short functions');
    expect(systemItems[1].literal).toBe(true);
    expect(aiItems.map(entry => entry.key)).toEqual(['item:names']);
    expect(aiItems[0].share).toBe(30);
  });

  it('marks the items an issue points at and every item for a total that does not add up', () => {
    const document = documentOf([system('correctness', 50), ai('names', 30)]);
    const own = planNavItems(document, [
      { target: 'item', index: 1, field: 'weight', key: 'weightRange' },
    ]);
    expect(own.systemItems[0].hasIssues).toBe(false);
    expect(own.aiItems[0].hasIssues).toBe(true);
    const total = planNavItems(document, [
      { target: 'plan', index: null, field: null, key: 'weightTotal' },
    ]);
    expect(
      [...total.systemItems, ...total.aiItems.slice(0, 1)].every(entry => entry.hasIssues),
    ).toBe(true);
  });
});

describe('publishPreview', () => {
  it('activates right away when no item is graded by the AI', () => {
    expect(publishPreview(documentOf([system('correctness', 100)]))).toEqual({
      activatesNow: true,
      aiItemIds: [],
    });
  });

  it('waits for the prompts of the AI items otherwise', () => {
    expect(publishPreview(documentOf([system('correctness', 60), ai('names', 40)]))).toEqual({
      activatesNow: false,
      aiItemIds: ['names'],
    });
  });
});

describe('validatePlan with the catalog and the language', () => {
  const criterion: CatalogCriterion = {
    id: 'short_functions',
    name: 'Short functions',
    description: 'd',
    defaultImportance: 'HIGH',
    params: [{ id: 'max_statements', type: 'INTEGER', name: 'Max', help: '', min: 5, max: 200 }],
    support: [
      { language: 'JAVA', applicability: 'APPLICABLE' },
      { language: 'JAVASCRIPT', applicability: 'NOT_APPLICABLE', reason: 'no' },
    ],
  };
  const catalog = new Map([[criterion.id, criterion]]);
  const catalogItem = (params: Record<string, unknown>): GradingPlanItem =>
    system('short_functions', 100, {
      refType: 'CATALOG_CRITERION',
      refId: 'short_functions',
      configuration: { label: '', description: '', params },
    });
  const keys = (document: GradingPlanDocument, language = 'JAVA'): string[] =>
    validatePlan(document, { language, catalog, applicableDimensions: ['correctness'] }).map(
      issue => `${issue.index}:${issue.field}:${issue.key}`,
    );

  it('accepts a parameter inside the range the catalog announces', () => {
    expect(keys(documentOf([catalogItem({ maxStatements: 25 })]))).toEqual([]);
  });

  it('flags a parameter out of range or that is not a number, on its own field', () => {
    expect(keys(documentOf([catalogItem({ maxStatements: 999 })]))).toEqual([
      '0:param:max_statements:paramRange',
    ]);
    expect(keys(documentOf([catalogItem({ maxStatements: 'abc' })]))).toEqual([
      '0:param:max_statements:paramInvalid',
    ]);
  });

  it('flags a criterion the language cannot grade and a dimension it does not weigh', () => {
    expect(keys(documentOf([catalogItem({})]), 'JAVASCRIPT')).toEqual([
      '0:null:criterionNotApplicable',
    ]);
    expect(keys(documentOf([system('style', 100)]))).toEqual(['0:null:dimensionNotApplicable']);
  });

  it('flags the same source, type and reference twice', () => {
    const twice = documentOf([
      system('a', 50, { refId: 'CORRECTNESS' }),
      system('b', 50, { refId: 'CORRECTNESS' }),
    ]);
    expect(validatePlan(twice).map(issue => `${issue.index}:${issue.key}`)).toEqual([
      '1:duplicateRef',
    ]);
  });
});

describe('server issues on parameters and evaluation order', () => {
  it('places an error of a catalog parameter on that parameter', () => {
    const [located] = locateServerIssues([
      { field: 'document.items[1].configuration.params.max_statements', code: 'X' },
    ]);
    expect(`${located.index}:${located.field}`).toBe('1:param:max_statements');
  });

  it('orders items by priority, the higher first, sharing the place on a tie', () => {
    const order = evaluationOrder([
      system('a', 30, { priority: 3 }),
      system('b', 30, { priority: 1 }),
      system('c', 40, { priority: 3 }),
    ]);
    expect([order.get('a'), order.get('b'), order.get('c')]).toEqual([1, 3, 1]);
  });
});

describe('backend field paths', () => {
  it('reads the camelCase Java property paths the backend sends', () => {
    const located = locateServerIssues([
      { field: 'document.passingThreshold', code: 'A' },
      { field: 'document.instructionSections[2].content', code: 'B' },
      { field: 'document.items[1].configuration.label', code: 'C' },
      { field: 'document.items[0].configuration.params[max_statements]', code: 'D' },
    ]);
    expect(located.map(issue => `${issue.target}:${issue.index}:${issue.field}`)).toEqual([
      'threshold:null:null',
      'section:2:content',
      'item:1:label',
      'item:0:param:max_statements',
    ]);
  });
});

describe('limits of the backend', () => {
  const keys = (document: GradingPlanDocument): string[] =>
    validatePlan(document).map(
      issue => `${issue.target}:${issue.index}:${issue.field}:${issue.key}`,
    );

  it('allows two decimals at most in the minimum and the passing threshold', () => {
    expect(
      keys(documentOf([system('a', 100, { minimum: 50.123 })], { passingThreshold: 60.555 })),
    ).toEqual(['threshold:null:null:thresholdDecimals', 'item:0:minimum:minimumDecimals']);
  });

  it('limits the label to 160 characters, the description to 8000 and the params to 32', () => {
    const long = ai('names', 100, {
      configuration: { label: 'x'.repeat(161), description: 'y'.repeat(8001), params: {} },
    });
    expect(keys(documentOf([long]))).toEqual([
      'item:0:label:labelTooLong',
      'item:0:description:descriptionTooLong',
    ]);
    const params = Object.fromEntries(Array.from({ length: 33 }, (_, index) => [`p${index}`, 1]));
    expect(
      keys(
        documentOf([system('a', 100, { configuration: { label: '', description: '', params } })]),
      ),
    ).toEqual(['item:0:params:tooManyParams']);
  });

  it('never accepts a present but empty list of style checks', () => {
    const style = (styleChecks: string[]): GradingPlanItem =>
      system('style', 100, {
        configuration: { label: '', description: '', params: { styleChecks } },
      });
    expect(keys(documentOf([style([])]))).toEqual(['item:0:styleChecks:styleChecksEmpty']);
    expect(keys(documentOf([style(['NAMING'])]))).toEqual([]);
  });
});

describe('a new plan', () => {
  it('counts nothing until the teacher changes something', () => {
    expect(countPlanChanges(documentOf([system('a', 100)]), documentOf([system('a', 100)]))).toBe(
      0,
    );
    expect(countPlanChanges(documentOf([system('a', 100)]), documentOf([system('a', 90)]))).toBe(1);
  });
});
