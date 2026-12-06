import {
  TEST_CATALOG,
  TEST_DOCUMENT,
  TEST_DOCUMENT_WITH_CRITERIA,
} from './rubric-document-testing';
import { RUBRIC_AREAS, RubricArea } from './rubric-document.models';
import {
  applicableAreas,
  countDraftChanges,
  criterionSupport,
  documentFromDraft,
  draftFromDocument,
  locateIssue,
  parseNumericParam,
  sameRubric,
} from './rubric-draft';

describe('rubric draft', () => {
  const dimensions = ['correctness', 'performance', 'complexity', 'style'];
  const javaAreas = applicableAreas(dimensions, TEST_CATALOG, 'JAVA');
  const stored = draftFromDocument(TEST_DOCUMENT_WITH_CRITERIA, TEST_CATALOG);

  describe('draftFromDocument', () => {
    it('starts every catalog criterion off with its defaults when the document has no criteria', () => {
      const draft = draftFromDocument(TEST_DOCUMENT, TEST_CATALOG);

      expect(draft.hadCriteriaBlock).toBe(false);
      expect(draft.criteria['short_functions']).toEqual({
        enabled: false,
        importance: 'HIGH',
        exactWeight: null,
        params: { maxStatements: 25 },
      });
    });

    it('reads the criteria the document lists with their stored parameters', () => {
      expect(stored.criteria['short_functions'].enabled).toBe(true);
      expect(stored.criteria['short_functions'].params).toEqual({ maxStatements: 30 });
      expect(stored.criteria['project_structure'].enabled).toBe(false);
      expect(stored.listed).toEqual(['short_functions']);
    });

    it('rescales the area weights for display so the biggest one reads 100', () => {
      expect(stored.areas).toEqual({
        correctness: 100,
        performance: 0,
        complexity: 0,
        style: 0,
        customCriteria: 67,
      });
    });

    it('keeps an exact weight until another level is chosen', () => {
      const draft = draftFromDocument(
        {
          ...TEST_DOCUMENT_WITH_CRITERIA,
          criteria: {
            blockWeight: 40,
            items: [{ criterionId: 'short_functions', exactWeight: 25 }],
          },
        },
        TEST_CATALOG,
      );

      expect(draft.criteria['short_functions'].importance).toBeNull();
      expect(draft.criteria['short_functions'].exactWeight).toBe(25);
    });
  });

  describe('documentFromDraft', () => {
    it('normalizes the relative weights so the dimensions and the block add up to 100', () => {
      const document = documentFromDraft(stored, 'JAVA', javaAreas);

      expect(document?.base.weights).toEqual({
        correctness: 60,
        performance: 0,
        complexity: 0,
        style: 0,
      });
      expect(document?.criteria?.blockWeight).toBe(40);
    });

    it('lists a criterion the professor turned on after the ones the document had', () => {
      const edited = {
        ...stored,
        criteria: {
          ...stored.criteria,
          project_structure: { ...stored.criteria['project_structure'], enabled: true },
        },
      };

      const items = documentFromDraft(edited, 'JAVA', javaAreas)?.criteria?.items;

      expect(items?.map(item => item.criterionId)).toEqual([
        'short_functions',
        'project_structure',
      ]);
    });

    it('omits the criteria block when there never was one and nothing is on', () => {
      const draft = draftFromDocument(TEST_DOCUMENT, TEST_CATALOG);

      expect(documentFromDraft(draft, 'JAVA', javaAreas)?.criteria).toBeUndefined();
    });

    it('sends an empty style list when Style weighs nothing', () => {
      const draft = { ...stored, areas: { ...stored.areas, style: 0 } };

      expect(documentFromDraft(draft, 'JAVA', javaAreas)?.base.styleChecks).toEqual([]);
    });

    it('sends the importance, or the exact weight when that is what the document had', () => {
      const exact = {
        ...stored,
        criteria: {
          ...stored.criteria,
          short_functions: {
            ...stored.criteria['short_functions'],
            importance: null,
            exactWeight: 25,
          },
        },
      };

      const item = documentFromDraft(exact, 'JAVA', javaAreas)?.criteria?.items[0];

      expect(item?.exactWeight).toBe(25);
      expect(item?.importance).toBeUndefined();
    });

    it('answers null while every weight is 0', () => {
      const zero = RUBRIC_AREAS.reduce(
        (areas, area) => ({ ...areas, [area]: 0 }),
        {} as Record<RubricArea, number>,
      );

      expect(documentFromDraft({ ...stored, areas: zero }, 'JAVA', javaAreas)).toBeNull();
    });
  });

  describe('applicability', () => {
    it('reads the support of the language of the challenge from the catalog', () => {
      const [, inheritance] = TEST_CATALOG.categories[0].criteria;

      expect(criterionSupport(inheritance, 'JAVA').applicability).toBe('APPLICABLE');
      expect(criterionSupport(inheritance, 'JAVASCRIPT')).toEqual({
        applicability: 'NOT_APPLICABLE',
        reason: 'Las interfaces no existen en JavaScript',
      });
    });

    it('limits the areas to what the language can weigh', () => {
      expect(applicableAreas(['correctness'], TEST_CATALOG, 'JAVASCRIPT')).toEqual([
        'correctness',
        'customCriteria',
      ]);
    });
  });

  describe('changes', () => {
    it('counts nothing for an untouched draft', () => {
      expect(countDraftChanges(stored, stored)).toBe(0);
    });

    it('counts each area that moved and each criterion that changed', () => {
      const edited = {
        ...stored,
        areas: { ...stored.areas, correctness: 80, customCriteria: 50 },
        criteria: {
          ...stored.criteria,
          short_functions: { ...stored.criteria['short_functions'], params: { maxStatements: 40 } },
        },
      };

      expect(countDraftChanges(edited, stored)).toBe(3);
    });

    it('matches a draft with the same split whatever the scale of the sliders', () => {
      const scaled = {
        ...stored,
        areas: { ...stored.areas, correctness: 50, customCriteria: 33 },
      };

      expect(sameRubric(stored, scaled, javaAreas)).toBe(true);
      expect(
        sameRubric(
          stored,
          { ...scaled, areas: { ...scaled.areas, customCriteria: 10 } },
          javaAreas,
        ),
      ).toBe(false);
    });
  });

  describe('locateIssue', () => {
    it('places a parameter problem on its criterion', () => {
      expect(
        locateIssue('criteria.items[0].params.max_statements', TEST_DOCUMENT_WITH_CRITERIA),
      ).toEqual({
        scope: 'criterion',
        criterionId: 'short_functions',
        paramId: 'max_statements',
      });
    });

    it('places the rest by the section of the path', () => {
      expect(locateIssue('base.weights.style', null).scope).toBe('areas');
      expect(locateIssue('criteria.block_weight', null).scope).toBe('areas');
      expect(locateIssue('base.style_checks', null).scope).toBe('style');
      expect(locateIssue('criteria.pending_policy', null).scope).toBe('policy');
      expect(locateIssue('criteria.items', null).scope).toBe('criteria');
      expect(locateIssue('language', null).scope).toBe('global');
    });
  });

  describe('parseNumericParam', () => {
    const integer = TEST_CATALOG.categories[0].criteria[0].params[0];

    it('reads a number and keeps text that is not one so the backend can explain it', () => {
      expect(parseNumericParam(integer, '30')).toBe(30);
      expect(parseNumericParam(integer, '3.5')).toBe('3.5');
      expect(parseNumericParam(integer, '')).toBe('');
      expect(parseNumericParam({ ...integer, type: 'DECIMAL' }, '3,5')).toBe(3.5);
    });
  });
});
