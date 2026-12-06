import { DEFAULT_CORRECTNESS_MINIMUM, planFromPreset } from './grading-plan-presets';
import { planWeightsTotal } from './grading-plan.models';
import { CriteriaPreset } from './rubric-document.models';

const preset = (threshold: number | null = 50): CriteriaPreset => ({
  id: 'introductory',
  name: 'Introductory',
  description: '',
  rubric: {
    valid: true,
    warnings: [],
    rubric: {
      schemaVersion: 1,
      language: 'JAVA',
      base: {
        weights: { correctness: 70, performance: 0, complexity: 0, style: 10 },
        ...(threshold === null ? {} : { correctnessThreshold: threshold }),
        styleChecks: ['NAMING'],
      },
    },
    effectiveWeights: {
      dimensions: { correctness: 70, performance: 0, complexity: 0, style: 10, customCriteria: 20 },
      items: [
        {
          criterionId: 'short_functions',
          enabled: true,
          applicability: 'APPLICABLE',
          weightInBlock: 100,
          weightOfTotal: 20,
        },
        {
          criterionId: 'encapsulation',
          enabled: false,
          applicability: 'APPLICABLE',
          weightInBlock: 0,
          weightOfTotal: 0,
        },
      ],
    },
  },
});

const catalog = [
  { id: 'short_functions', name: 'Short functions', description: 'd' },
  { id: 'encapsulation', name: 'Encapsulation', description: 'd' },
];

describe('planFromPreset', () => {
  it('turns a preset into plan items that add up to exactly 100', () => {
    const plan = planFromPreset(
      preset(),
      'JAVA',
      ['correctness', 'complexity', 'style'],
      catalog,
      [],
    );
    expect(plan.items.map(entry => [entry.itemId, entry.weight])).toEqual([
      ['correctness', 70],
      ['style', 10],
      ['short_functions', 20],
    ]);
    expect(planWeightsTotal(plan.items)).toBe(100);
    expect(plan.items[0].minimum).toBe(50);
    expect(plan.items[1].configuration.params).toEqual({ styleChecks: ['NAMING'] });
    expect(plan.items[2].refType).toBe('CATALOG_CRITERION');
  });

  it('gives the correctness item the default minimum when the server preset carries no threshold', () => {
    const plan = planFromPreset(preset(null), 'JAVA', ['correctness', 'style'], catalog, []);

    expect(plan.items[0].itemId).toBe('correctness');
    expect(plan.items[0].minimum).toBe(DEFAULT_CORRECTNESS_MINIMUM);
    expect(DEFAULT_CORRECTNESS_MINIMUM).toBe(50);
    expect(plan.items[1].minimum).toBeNull();
  });

  it('keeps the threshold the preset declares instead of the default', () => {
    const plan = planFromPreset(preset(70), 'JAVA', ['correctness'], catalog, []);

    expect(plan.items[0].minimum).toBe(70);
  });

  it('drops what the language does not weigh and scales the rest to 100', () => {
    const plan = planFromPreset(preset(), 'JAVASCRIPT', ['correctness'], [catalog[1]], []);
    expect(plan.items.map(entry => [entry.itemId, entry.weight])).toEqual([['correctness', 100]]);
  });

  it('omits the style checks when the preset has none, so the server applies its defaults', () => {
    const full = preset();
    const bare: CriteriaPreset = {
      ...full,
      rubric: {
        ...full.rubric,
        rubric: { ...full.rubric.rubric, base: { ...full.rubric.rubric.base, styleChecks: [] } },
      },
    };
    const plan = planFromPreset(bare, 'JAVA', ['correctness', 'style'], catalog, []);
    expect(plan.items.find(entry => entry.refId === 'STYLE')?.configuration.params).toEqual({});
  });

  it('keeps the instruction sections it is given', () => {
    const sections = [{ sectionId: 's', title: 'T', content: 'C' }];
    expect(
      planFromPreset(preset(), 'JAVA', ['correctness'], catalog, sections).instructionSections,
    ).toEqual(sections);
  });

  it('preserves criterion parameter overrides from the preset document', () => {
    const withOverride: CriteriaPreset = {
      ...preset(),
      rubric: {
        ...preset().rubric,
        rubric: {
          ...preset().rubric.rubric,
          criteria: {
            blockWeight: 20,
            items: [
              { criterionId: 'short_functions', enabled: true, params: { maxStatements: 15 } },
            ],
          },
        },
      },
    };
    const plan = planFromPreset(withOverride, 'JAVA', ['correctness', 'style'], catalog, []);
    expect(
      plan.items.find(entry => entry.itemId === 'short_functions')?.configuration.params,
    ).toEqual({
      maxStatements: 15,
    });
  });
});
