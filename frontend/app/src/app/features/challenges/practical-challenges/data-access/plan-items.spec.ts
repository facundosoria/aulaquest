import { LlmCriterionDraft, LlmRubricDraft, LlmRubricIssue } from './llm-grading-rubric.models';
import { adjustLlmWeights, aiPlanItems, areaOfItem, systemPlanItems } from './plan-items';
import { TEST_CATALOG, TEST_DOCUMENT_WITH_CRITERIA } from './rubric-document-testing';
import { RUBRIC_AREAS } from './rubric-document.models';
import { applicableAreas, draftFromDocument, IssueLocation } from './rubric-draft';

describe('plan items', () => {
  const draft = draftFromDocument(TEST_DOCUMENT_WITH_CRITERIA, TEST_CATALOG);
  const draftAllOn = {
    ...draft,
    areas: { correctness: 50, performance: 25, complexity: 0, style: 25, customCriteria: 50 },
  };
  const all = RUBRIC_AREAS;

  describe('systemPlanItems', () => {
    it('lists the five areas in RUBRIC_AREAS order with shares from normalizeRelativeWeights', () => {
      const items = systemPlanItems(draftAllOn, all, []);

      expect(items.map(item => item.key)).toEqual(RUBRIC_AREAS.map(area => `area:${area}`));
      expect(items.map(item => item.share)).toEqual([33, 17, 0, 17, 33]);
      expect(items.every(item => item.family === 'system')).toBe(true);
      expect(items.map(item => item.tone)).toEqual([0, 1, 2, 3, 4]);
      expect(items[0].label).toBe('rubricAuthoring.dimensions.correctness');
    });

    it('marks a non-applicable area with applicable false and share 0', () => {
      const onlyCorrectness = applicableAreas(['correctness'], TEST_CATALOG, 'JAVA');
      const items = systemPlanItems(draftAllOn, onlyCorrectness, []);
      const performance = items.find(item => item.key === 'area:performance');

      expect(performance?.applicable).toBe(false);
      expect(performance?.share).toBe(0);
      expect(items.reduce((total, item) => total + (item.share ?? 0), 0)).toBe(100);
    });

    it('flags the customCriteria item when an issue locates to a criterion or param', () => {
      const issues: IssueLocation[] = [
        { scope: 'criterion', criterionId: 'short_functions', paramId: 'maxStatements' },
      ];
      const flagged = (list: readonly IssueLocation[]): string[] =>
        systemPlanItems(draftAllOn, all, list)
          .filter(item => item.hasIssues)
          .map(item => item.key);

      expect(flagged(issues)).toEqual(['area:customCriteria']);
      expect(flagged([{ scope: 'criteria' }])).toEqual(['area:customCriteria']);
      expect(flagged([{ scope: 'policy' }])).toEqual(['area:customCriteria']);
    });

    it('flags every area that takes weight for a problem of the weights as a whole', () => {
      const items = systemPlanItems(draftAllOn, all, [{ scope: 'areas' }]);

      expect(items.filter(item => item.hasIssues).map(item => item.key)).toEqual([
        'area:correctness',
        'area:performance',
        'area:style',
        'area:customCriteria',
      ]);
    });

    it('flags the style item for style-scoped issues', () => {
      const items = systemPlanItems(draftAllOn, all, [{ scope: 'style' }]);

      expect(items.filter(item => item.hasIssues).map(item => item.key)).toEqual(['area:style']);
    });
  });

  describe('aiPlanItems', () => {
    const llm: LlmRubricDraft = {
      criteria: [
        { criterionId: 'a', label: 'Clarity', description: 'd', weight: '60' },
        { criterionId: 'b', label: 'Depth', description: 'd', weight: '30' },
      ],
      sections: [{ sectionId: 's', title: 'T', content: 'C' }],
    };

    it('aiPlanItems lists one item per criterion plus a trailing instructions item', () => {
      const issues: LlmRubricIssue[] = [{ field: 'criteria', index: 1, key: 'labelRequired' }];
      const items = aiPlanItems(llm, issues);

      expect(items.map(item => item.key)).toEqual(['llm:a', 'llm:b', 'instructions']);
      expect(items.map(item => item.label)).toEqual([
        'Clarity',
        'Depth',
        'rubricAuthoring.plan.instructions',
      ]);
      expect(items.map(item => item.share)).toEqual([60, 30, null]);
      expect(items.map(item => item.hasIssues)).toEqual([false, true, false]);
      expect(items.every(item => item.family === 'ai' && item.applicable)).toBe(true);
    });

    it('flags every criterion when the weights do not add up', () => {
      const issues: LlmRubricIssue[] = [
        { field: 'weights', index: null, key: 'weightTotal', params: { total: 90 } },
      ];

      expect(aiPlanItems(llm, issues).map(item => item.hasIssues)).toEqual([true, true, false]);
    });

    it('flags the instructions item for section issues', () => {
      const issues: LlmRubricIssue[] = [
        { field: 'sections', index: 0, key: 'sectionTitleRequired' },
      ];

      expect(aiPlanItems(llm, issues)[2].hasIssues).toBe(true);
    });
  });

  describe('areaOfItem', () => {
    it("areaOfItem('area:style') === 'style' and areaOfItem('instructions') === null", () => {
      expect(areaOfItem('area:style')).toBe('style');
      expect(areaOfItem('instructions')).toBeNull();
      expect(areaOfItem('llm:a')).toBeNull();
      expect(areaOfItem('area:nope')).toBeNull();
    });
  });

  describe('adjustLlmWeights', () => {
    it('60/30 becomes 66.67/33.33 and adds up to exactly 100', () => {
      const adjusted = adjustLlmWeights([
        { criterionId: 'a', label: 'A', description: 'd', weight: '60' },
        { criterionId: 'b', label: 'B', description: 'd', weight: '30' },
      ]);

      expect(adjusted.map(criterion => criterion.weight)).toEqual(['66.67', '33.33']);
    });

    it('never leaves a weight under the 0.01 the input accepts and still adds up to 100', () => {
      const row = (weight: string): LlmCriterionDraft => ({
        criterionId: weight,
        label: 'A',
        description: 'd',
        weight,
      });
      const adjusted = adjustLlmWeights([row('100'), row('0'), row('-5'), row('0.0001')]);

      const weights = adjusted.map(criterion => Number(criterion.weight));
      expect(weights.every(weight => weight >= 0.01)).toBe(true);
      expect(Math.round(weights.reduce((total, weight) => total + weight, 0) * 100)).toBe(10_000);
      expect(adjusted.map(criterion => criterion.weight)).toEqual([
        '99.97',
        '0.01',
        '0.01',
        '0.01',
      ]);
    });

    it('keeps the rest of the row and leaves an all-zero list untouched', () => {
      const zero = [{ criterionId: 'a', label: 'A', description: 'd', weight: '0' }];

      expect(adjustLlmWeights(zero)).toEqual(zero);
    });
  });
});
