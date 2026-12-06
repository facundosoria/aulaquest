import { describe, expect, it } from 'vitest';

import {
  LlmRubricDraft,
  criterionIdFrom,
  draftOf,
  identifierFrom,
  requestOf,
  roundWeight,
  uniqueIdentifier,
  validateLlmRubric,
  weightValue,
  weightsTotal,
  withDerivedIdentifiers,
} from './llm-grading-rubric.models';

const draft = (overrides: Partial<LlmRubricDraft> = {}): LlmRubricDraft => ({
  criteria: [
    {
      criterionId: 'functional_correctness',
      label: 'Functional correctness',
      description: 'Satisfy the requirements.',
      weight: '70',
    },
    {
      criterionId: 'code_quality',
      label: 'Code quality',
      description: 'Clear naming and structure.',
      weight: '30',
    },
  ],
  sections: [
    { sectionId: 'course_guidance', title: 'Course guidance', content: 'Explain each score.' },
  ],
  ...overrides,
});

describe('llm grading rubric models', () => {
  it('rounds weights to the two decimals the backend compares', () => {
    expect(roundWeight(33.333)).toBe(33.33);
    expect(roundWeight(66.67 + 33.33)).toBe(100);
  });

  it('reads a weight from its field text and treats junk as zero', () => {
    expect(weightValue(' 42.5 ')).toBe(42.5);
    expect(weightValue(undefined)).toBe(0);
    expect(weightValue('not a number')).toBe(0);
  });

  it('totals the weights exactly, without floating point drift', () => {
    expect(weightsTotal([{ weight: '33.33' }, { weight: '66.67' }])).toBe(100);
    expect(weightsTotal([{ weight: 0.1 }, { weight: 0.2 }])).toBe(0.3);
  });

  it('derives a snake_case criterion id from the label', () => {
    expect(criterionIdFrom('Functional correctness')).toBe('functional_correctness');
    expect(criterionIdFrom('  Código: calidad! ')).toBe('codigo_calidad');
    expect(criterionIdFrom('2026 goals')).toBe('criterion_2026_goals');
    expect(criterionIdFrom('')).toBe('criterion_new');
  });

  it('derives a section id with its own prefix', () => {
    expect(identifierFrom('Course guidance', 'section')).toBe('course_guidance');
    expect(identifierFrom('1. Intro', 'section')).toBe('section_1_intro');
  });

  it('keeps the identifiers unique', () => {
    expect(uniqueIdentifier('code_quality', [])).toBe('code_quality');
    expect(uniqueIdentifier('code_quality', ['code_quality'])).toBe('code_quality_2');
    expect(uniqueIdentifier('code_quality', ['code_quality', 'code_quality_2'])).toBe(
      'code_quality_3',
    );
    expect(uniqueIdentifier('course_guidance', ['course_guidance'])).toBe('course_guidance_2');
  });

  describe('withDerivedIdentifiers', () => {
    const kept = draft();

    it('names an added criterion and section after their texts', () => {
      const edited = draft({
        criteria: [
          ...kept.criteria,
          { criterionId: 'criterion_new', label: 'Tests útiles', description: 'd', weight: '0' },
        ],
        sections: [
          ...kept.sections,
          { sectionId: 'section_new', title: 'Estilo de la cátedra', content: 'c' },
        ],
      });

      const resolved = withDerivedIdentifiers(edited, kept);

      expect(resolved.criteria.map(item => item.criterionId)).toEqual([
        'functional_correctness',
        'code_quality',
        'tests_utiles',
      ]);
      expect(resolved.sections.map(item => item.sectionId)).toEqual([
        'course_guidance',
        'estilo_de_la_catedra',
      ]);
    });

    it('keeps the id of a stored criterion when it is renamed', () => {
      const renamed = draft({
        criteria: [{ ...kept.criteria[0], label: 'Correctness' }, kept.criteria[1]],
      });

      expect(withDerivedIdentifiers(renamed, kept).criteria[0].criterionId).toBe(
        'functional_correctness',
      );
    });

    it('makes a derived id unique against the ones that stay', () => {
      const clashing = draft({
        criteria: [
          ...kept.criteria,
          { criterionId: 'criterion_new', label: 'Code quality', description: 'd', weight: '0' },
          { criterionId: 'criterion_new_2', label: 'Code quality', description: 'd', weight: '0' },
        ],
      });

      expect(withDerivedIdentifiers(clashing, kept).criteria.map(item => item.criterionId)).toEqual(
        ['functional_correctness', 'code_quality', 'code_quality_2', 'code_quality_3'],
      );
    });

    it('leaves the placeholder of an added row without text', () => {
      const blank = draft({
        criteria: [
          ...kept.criteria,
          { criterionId: 'criterion_new', label: '  ', description: '', weight: '0' },
        ],
      });

      expect(withDerivedIdentifiers(blank, kept).criteria[2].criterionId).toBe('criterion_new');
    });

    it('derives every id when nothing is stored yet', () => {
      const fresh = draft({
        criteria: [
          { criterionId: 'criterion_new', label: 'Diseño', description: 'd', weight: '100' },
        ],
        sections: [],
      });

      expect(withDerivedIdentifiers(fresh, null).criteria[0].criterionId).toBe('diseno');
    });
  });

  it('accepts a complete draft that adds up to 100', () => {
    expect(validateLlmRubric(draft())).toEqual([]);
  });

  it('blocks a total that is not exactly 100 and reports it', () => {
    const invalid = draft({
      criteria: [
        { criterionId: 'a', label: 'A', description: 'A.', weight: '70' },
        { criterionId: 'b', label: 'B', description: 'B.', weight: '29.99' },
      ],
    });
    const issues = validateLlmRubric(invalid);
    expect(issues).toContainEqual({
      field: 'weights',
      index: null,
      key: 'weightTotal',
      params: { total: 99.99 },
    });
  });

  it('blocks a negative or oversized weight', () => {
    const invalid = draft({
      criteria: [
        { criterionId: 'a', label: 'A', description: 'A.', weight: '120' },
        { criterionId: 'b', label: 'B', description: 'B.', weight: '-20' },
      ],
    });
    const weights = validateLlmRubric(invalid).filter(issue => issue.field === 'weights');
    expect(weights.some(issue => issue.key === 'weightRange' && issue.index === 0)).toBe(true);
    expect(weights.some(issue => issue.key === 'weightRange' && issue.index === 1)).toBe(true);
  });

  it('requires at least one criterion', () => {
    expect(validateLlmRubric(draft({ criteria: [] }))).toContainEqual({
      field: 'criteria',
      index: null,
      key: 'noCriteria',
    });
  });

  it('requires a label, a description and unique ids', () => {
    const invalid = draft({
      criteria: [
        { criterionId: 'same', label: ' ', description: '', weight: '100' },
        { criterionId: 'same', label: 'B', description: 'B.', weight: '0' },
      ],
    });
    const criteria = validateLlmRubric(invalid).filter(issue => issue.field === 'criteria');
    expect(criteria.some(issue => issue.key === 'labelRequired' && issue.index === 0)).toBe(true);
    expect(criteria.some(issue => issue.key === 'descriptionRequired' && issue.index === 0)).toBe(
      true,
    );
    expect(criteria.some(issue => issue.key === 'duplicateCriterion' && issue.index === 1)).toBe(
      true,
    );
  });

  it('rejects identifiers the backend would refuse', () => {
    const invalid = draft({
      criteria: [
        { criterionId: 'Not_Snake', label: 'A', description: 'A.', weight: '100' },
        { criterionId: 'trailing_', label: 'B', description: 'B.', weight: '0' },
      ],
      sections: [{ sectionId: 'two__underscores', title: 'T', content: 'C' }],
    });
    const issues = validateLlmRubric(invalid);

    expect(issues).toContainEqual({
      field: 'criteria',
      index: 0,
      key: 'invalidCriterionId',
      params: { criterion: 'Not_Snake' },
    });
    expect(issues).toContainEqual({
      field: 'criteria',
      index: 1,
      key: 'invalidCriterionId',
      params: { criterion: 'trailing_' },
    });
    expect(issues).toContainEqual({
      field: 'sections',
      index: 0,
      key: 'invalidSectionId',
      params: { section: 'two__underscores' },
    });
  });

  it('requires a titled section with content', () => {
    const invalid = draft({
      sections: [{ sectionId: 'empty', title: ' ', content: ' ' }],
    });
    const sections = validateLlmRubric(invalid).filter(issue => issue.field === 'sections');
    expect(sections.map(issue => issue.key)).toEqual([
      'sectionTitleRequired',
      'sectionContentRequired',
    ]);
  });

  it('round-trips a stored rubric through the draft and the request', () => {
    const stored = {
      criteria: [
        {
          criterionId: 'functional_correctness',
          label: 'Functional correctness',
          description: 'Satisfy the requirements.',
          weight: 70,
        },
        {
          criterionId: 'code_quality',
          label: 'Code quality',
          description: 'Clear naming.',
          weight: '30.00',
        },
      ],
      instructionSections: [
        { sectionId: 'course_guidance', title: 'Course guidance', content: 'Keep it short.' },
      ],
    };
    const restored = requestOf(draftOf(stored));
    expect(restored.criteria).toEqual([stored.criteria[0], { ...stored.criteria[1], weight: 30 }]);
    expect(restored.instructionSections).toEqual([
      { sectionId: 'course_guidance', title: 'Course guidance', content: 'Keep it short.' },
    ]);
  });

  it('trims the visible texts but preserves the private instruction verbatim', () => {
    const request = requestOf({
      criteria: [{ criterionId: 'a', label: ' A ', description: ' D. ', weight: '100' }],
      sections: [{ sectionId: 's', title: ' Title ', content: '  keep\nindentation  ' }],
    });
    expect(request.criteria[0]).toMatchObject({ label: 'A', description: 'D.', weight: 100 });
    expect(request.instructionSections[0]).toEqual({
      sectionId: 's',
      title: 'Title',
      content: '  keep\nindentation  ',
    });
  });
});
