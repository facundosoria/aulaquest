import {
  GradingPlanDocument,
  GradingPlanItem,
  GradingPlanState,
  addableDimensions,
  adjustPlanWeights,
  emptyPlanDocument,
  newCatalogItem,
  newDimensionItem,
  newLlmItem,
  planBase,
  planItemId,
  planWeightsTotal,
} from './grading-plan.models';

const item = (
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

const documentOf = (items: GradingPlanItem[]): GradingPlanDocument => ({
  schemaVersion: 1,
  language: 'JAVA',
  passingThreshold: 60,
  items,
  instructionSections: [],
});

const pick = (entry: GradingPlanItem): string[] => [entry.refType, entry.refId, entry.source];

describe('grading plan models', () => {
  it('starts an empty challenge with a valid single-item plan', () => {
    const empty = emptyPlanDocument('JAVA');
    expect(empty.language).toBe('JAVA');
    expect(planWeightsTotal(empty.items)).toBe(100);
    expect(pick(empty.items[0])).toEqual(['DIMENSION', 'CORRECTNESS', 'DETERMINISTIC']);
  });

  it('edits the candidate, then the active version, then a fresh plan', () => {
    const candidate = documentOf([item('a', 100)]);
    const active = documentOf([item('b', 100)]);
    const version = (document: GradingPlanDocument) => ({
      planVersionId: 'v',
      version: 1,
      createdAt: '2026-01-01T00:00:00Z',
      document,
    });
    const both: GradingPlanState = {
      candidate: version(candidate),
      active: version(active),
      pendingPromptItemIds: [],
    };
    expect(planBase(both, 'JAVA')).toBe(candidate);
    expect(planBase({ ...both, candidate: null }, 'JAVA')).toBe(active);
    expect(planBase({ ...both, candidate: null, active: null }, 'JAVA').items.length).toBe(1);
    expect(planBase(undefined, 'JAVASCRIPT').language).toBe('JAVASCRIPT');
  });

  it('derives lowercase snake_case ids of at most 64 characters, unique', () => {
    expect(planItemId('Código limpio', [])).toBe('codigo_limpio');
    expect(planItemId('Código limpio', ['codigo_limpio'])).toBe('codigo_limpio_2');
    expect(planItemId('', [])).toBe('criterion_new');
    const long = planItemId('x'.repeat(100), ['x'.repeat(60)]);
    expect(long.length).toBeLessThanOrEqual(64);
    expect(planItemId('x'.repeat(100), [long])).not.toBe(long);
  });

  it('offers only the dimensions the language weighs and the plan does not have yet', () => {
    const items = [item('correctness', 60)];
    expect(addableDimensions(['correctness', 'performance', 'style'], items)).toEqual(['STYLE']);
    expect(addableDimensions(['correctness'], items)).toEqual([]);
    expect(addableDimensions(['correctness', 'complexity', 'style'], [])).toEqual([
      'CORRECTNESS',
      'COMPLEXITY',
      'STYLE',
    ]);
  });

  it('builds new items with their kind, source and a lowercase id', () => {
    const dimension = newDimensionItem('STYLE', [], ['NAMING', 'LONG_METHOD']);
    expect(dimension.itemId).toBe('style');
    expect(pick(dimension)).toEqual(['DIMENSION', 'STYLE', 'DETERMINISTIC']);
    expect(dimension.configuration.params).toEqual({ styleChecks: ['NAMING', 'LONG_METHOD'] });
    expect(newDimensionItem('CORRECTNESS', [], []).configuration.params).toEqual({});
    // Never an empty list: the server then applies the defaults of the language.
    expect(newDimensionItem('STYLE', [], []).configuration.params).toEqual({});

    const catalog = newCatalogItem({ id: 'short_functions', name: 'Short', description: 'd' }, []);
    expect(catalog.itemId).toBe('short_functions');
    expect(pick(catalog)).toEqual(['CATALOG_CRITERION', 'short_functions', 'DETERMINISTIC']);

    const llm = newLlmItem('Buenos nombres', 'Se leen bien', ['buenos_nombres']);
    expect(llm.itemId).toBe('buenos_nombres_2');
    expect(llm.refId).toBe(llm.itemId);
    expect(llm.source).toBe('NON_DETERMINISTIC');
    expect(llm.refType).toBe('LLM_CRITERION');
    expect(llm.configuration).toEqual({
      label: 'Buenos nombres',
      description: 'Se leen bien',
      params: {},
    });
  });

  it('adds the weights with two decimals and scales them to exactly 100', () => {
    expect(planWeightsTotal([item('a', 33.33), item('b', 33.33), item('c', 33.34)])).toBe(100);
    const adjusted = adjustPlanWeights([item('a', 60), item('b', 30)]);
    expect(adjusted.map(entry => entry.weight)).toEqual([66.67, 33.33]);
    expect(planWeightsTotal(adjusted)).toBe(100);
    expect(adjustPlanWeights([item('a', 0)]).map(entry => entry.weight)).toEqual([0]);
  });
});

describe('catalog items', () => {
  it('start with the parameters the caller gives', () => {
    const entry = newCatalogItem({ id: 'short_functions', name: 'S', description: 'd' }, [], {
      maxStatements: 25,
    });
    expect(entry.configuration.params).toEqual({ maxStatements: 25 });
  });
});
