import { CourseAssignment, CourseDeployment, ModelChoice } from './function-models.models';
import {
  admitsPersonalModel,
  FUNCTION_OF_USE,
  modelKindOfUse,
  noPersonalModelsKey,
  PERSONAL_KEY_USES,
  tutorFallbackOf,
} from './personal-key-uses';

const choice = (patch: Partial<ModelChoice> = {}): ModelChoice => ({
  ref: 'k1|m1',
  credentialId: 'k1',
  providerName: 'Mi Groq',
  providerKey: 'openai-compatible',
  modelId: 'm1',
  kind: 'chat',
  deploymentId: null,
  deploymentIds: [],
  origin: 'course',
  recommendedFor: [],
  ...patch,
});

describe('personal key uses', () => {
  it('listsEveryUseOnce_theEmbeddingOneIncluded', () => {
    expect(new Set<string>(PERSONAL_KEY_USES)).toEqual(new Set(Object.keys(FUNCTION_OF_USE)));
    expect(PERSONAL_KEY_USES.length).toBe(10);
    expect(PERSONAL_KEY_USES).toContain('embedding');
  });

  it('mapsTheEmbeddingUseToItsFunction_andTakesEmbeddingModels', () => {
    expect(FUNCTION_OF_USE.embedding).toBe('EMBEDDING');
    expect(modelKindOfUse('embedding')).toBe('embedding');
    expect(modelKindOfUse('tutor')).toBe('chat');
    expect(noPersonalModelsKey('embedding')).toBe('courses.aiSettings.personal.noEmbeddingModels');
  });

  it('admitsOnlyTheRecommendedModelsWhereThereIsARecommendation', () => {
    const recommended = choice({ recommendedFor: ['TUTOR'] });

    expect(admitsPersonalModel('tutor', recommended, null)).toBe(true);
    expect(admitsPersonalModel('tutor', choice(), null)).toBe(false);
    expect(admitsPersonalModel('generator', recommended, null)).toBe(false);
    expect(admitsPersonalModel('moderator', choice(), null)).toBe(false);
  });

  it('admitsAnyChatModelWhereNothingIsRecommended', () => {
    for (const use of ['authoring', 'practical_grader', 'open_answer_grader', 'agent'] as const) {
      expect(admitsPersonalModel(use, choice(), null)).toBe(true);
    }
  });

  it('admitsToTheGraderOnlyTheModelsOfTheAdmittedList_andAnyWhenItIsEmpty', () => {
    const admitted = [{ providerKey: 'openai-compatible', modelId: 'm1' }];

    expect(admitsPersonalModel('practical_grader', choice(), null, admitted)).toBe(true);
    expect(admitsPersonalModel('practical_grader', choice({ modelId: 'm2' }), null, admitted)).toBe(
      false,
    );
    expect(admitsPersonalModel('practical_grader', choice({ modelId: 'm2' }), null, [])).toBe(true);
    // The list only rules the grader.
    expect(admitsPersonalModel('agent', choice({ modelId: 'm2' }), null, admitted)).toBe(true);
  });

  it('a model id admitted under another provider is not offered', () => {
    const admitted = [{ providerKey: 'anthropic', modelId: 'm1' }];

    expect(admitsPersonalModel('practical_grader', choice(), null, admitted)).toBe(false);
    expect(
      admitsPersonalModel('practical_grader', choice({ providerKey: 'anthropic' }), null, admitted),
    ).toBe(true);
  });

  it('admitsToTheEvaluatorOnlyTheCalibratedModel', () => {
    expect(admitsPersonalModel('evaluator', choice(), 'm1')).toBe(true);
    expect(admitsPersonalModel('evaluator', choice({ modelId: 'other' }), 'm1')).toBe(false);
    expect(admitsPersonalModel('evaluator', choice(), null)).toBe(false);
  });

  it('saysWhyThereAreNoModelsPerKindOfUse', () => {
    expect(noPersonalModelsKey('tutor')).toBe('courses.aiSettings.personal.noRecommendedModels');
    expect(noPersonalModelsKey('evaluator')).toBe('courses.aiSettings.personal.noSameModel');
    expect(noPersonalModelsKey('agent')).toBe('courses.aiSettings.personal.noModels');
  });

  describe('tutorFallbackOf', () => {
    const deployment = (id: string, patch: Partial<CourseDeployment> = {}): CourseDeployment => ({
      id,
      provider: 'openai-compatible',
      modelId: `model-${id}`,
      state: 'ACTIVE',
      ...patch,
    });
    const tutor = (patch: Partial<CourseAssignment> = {}): CourseAssignment =>
      ({
        function: 'TUTOR',
        principalModelDeploymentId: 'd1',
        backups: [
          { modelDeploymentId: 'd3', priority: 2 },
          { modelDeploymentId: 'd2', priority: 1 },
        ],
        ...patch,
      }) as CourseAssignment;

    it('listsThePrincipalThenTheBackupsByPriority', () => {
      const deployments = [
        deployment('d1', { credentialName: 'Groq' }),
        deployment('d2'),
        deployment('d3'),
      ];

      expect(tutorFallbackOf([tutor()], deployments)).toEqual([
        'Groq · model-d1',
        'openai-compatible · model-d2',
        'openai-compatible · model-d3',
      ]);
    });

    it('skipsAModelThatIsNotAmongTheDeployments', () => {
      expect(tutorFallbackOf([tutor()], [deployment('d1'), deployment('d3')])).toEqual([
        'openai-compatible · model-d1',
        'openai-compatible · model-d3',
      ]);
    });

    it('isEmptyWithoutATutorPrincipal', () => {
      expect(tutorFallbackOf([], [deployment('d1')])).toEqual([]);
      expect(
        tutorFallbackOf([tutor({ principalModelDeploymentId: null })], [deployment('d1')]),
      ).toEqual([]);
    });
  });
});
