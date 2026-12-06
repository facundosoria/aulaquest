import {
  EvaluationRubricResponse,
  RUBRIC_COMMON_STYLE_CHECKS,
  RUBRIC_OPTIONAL_STYLE_CHECKS,
  RUBRIC_STYLE_CHECKS,
  withStyleChecks,
} from './rubric-authoring.models';

describe('rubric style checks', () => {
  it('lists the seven criteria of the backend catalog, in catalog order', () => {
    expect(RUBRIC_STYLE_CHECKS).toEqual([
      'NAMING',
      'LONG_METHOD',
      'DUPLICATE_LITERAL',
      'UNUSED_CODE',
      'EMPTY_OR_BROAD_CATCH',
      'SYSTEM_OUT_OUTSIDE_MAIN',
      'LARGE_CLASS',
    ]);
  });

  it('keeps the three common criteria first: they are the default of a rubric', () => {
    expect(RUBRIC_COMMON_STYLE_CHECKS).toEqual(['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL']);
    expect(RUBRIC_STYLE_CHECKS.slice(0, 3)).toEqual(RUBRIC_COMMON_STYLE_CHECKS);
  });

  it('keeps the four optional criteria apart from the common ones', () => {
    expect(RUBRIC_OPTIONAL_STYLE_CHECKS).toEqual([
      'UNUSED_CODE',
      'EMPTY_OR_BROAD_CATCH',
      'SYSTEM_OUT_OUTSIDE_MAIN',
      'LARGE_CLASS',
    ]);
    expect(
      RUBRIC_COMMON_STYLE_CHECKS.filter(check => RUBRIC_OPTIONAL_STYLE_CHECKS.includes(check)),
    ).toEqual([]);
  });

  it('has no duplicates and never offers the informative naming hint', () => {
    expect(new Set(RUBRIC_STYLE_CHECKS).size).toBe(RUBRIC_STYLE_CHECKS.length);
    expect(RUBRIC_STYLE_CHECKS as readonly string[]).not.toContain('NAME_NOT_DESCRIPTIVE');
  });
});

describe('withStyleChecks', () => {
  const rubric = {
    mode: 'custom',
    evaluationProfileId: 'profile-1',
    profileName: 'introductory',
    profileVersion: 1,
    presetName: 'introductory',
    presetVersion: 1,
    language: 'java',
    correctnessThreshold: 60,
    weights: { correctness: 70, performance: 10, complexity: 10, style: 10 },
    styleChecks: ['NAMING', 'UNUSED_CODE'],
  } satisfies EvaluationRubricResponse;

  it('falls back to the three common criteria when the backend does not report them', () => {
    const { styleChecks: _omitted, ...withoutStyleChecks } = rubric;

    const result = withStyleChecks(withoutStyleChecks as unknown as EvaluationRubricResponse);

    expect(result.styleChecks).toEqual(RUBRIC_COMMON_STYLE_CHECKS);
  });

  it('keeps the criteria the backend reports, an empty list included', () => {
    expect(withStyleChecks(rubric).styleChecks).toEqual(['NAMING', 'UNUSED_CODE']);
    expect(withStyleChecks({ ...rubric, styleChecks: [] }).styleChecks).toEqual([]);
  });
});
