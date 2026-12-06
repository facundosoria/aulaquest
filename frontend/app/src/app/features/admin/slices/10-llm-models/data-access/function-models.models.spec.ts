import { HttpErrorResponse } from '@angular/common/http';

import { ANTHROPIC_CARD, GROQ_CARD } from '../../09-llm-providers/data-access/llm-provider.fixture';
import {
  choiceRef,
  choicesOf,
  COURSE_FUNCTIONS,
  courseChoicesOf,
  EvaluatorDeployment,
  fallbackCapOf,
  freeEvaluatorSlot,
  fitsKind,
  FUNCTIONS,
  DEFAULT_AI_HOLD_HOURS,
  DEFAULT_MODE_DELAY_DAYS,
  FALLBACK_CAP_PERIODS,
  FUNCTION_MODES,
  modesOf,
  SCHEDULED_MODES,
  holds,
  isCodeAgentUnassigned,
  ModelChoice,
  recommendedFunctions,
  sameDraft,
  tutorProblem,
} from './function-models.models';

describe('function models', () => {
  it('theCodeAgentWithoutAModelAnswers404Only', () => {
    const http = (status: number): HttpErrorResponse => new HttpErrorResponse({ status });
    expect(isCodeAgentUnassigned(http(404))).toBe(true);
    expect(isCodeAgentUnassigned(http(409))).toBe(false);
    expect(isCodeAgentUnassigned(http(500))).toBe(false);
    expect(isCodeAgentUnassigned(null)).toBe(false);
  });

  const discovered = {
    p1: [
      { modelId: 'llama-3.3-70b-versatile', kind: 'chat' as const },
      { modelId: 'llama-3.1-8b-instant', kind: 'chat' as const },
    ],
  };

  it('theGeneratorIsAChatFunctionOnlyThePlatformAssigns', () => {
    expect(FUNCTIONS.map(fn => fn.key)).toEqual([
      'TUTOR',
      'AGENT',
      'CODE_AGENT',
      'MODERATOR',
      'EVALUATOR',
      'OPEN_ANSWER_GRADER',
      'GENERATOR',
      'AUTHORING',
      'PRACTICAL_GRADER',
      'EMBEDDING',
    ]);
    expect(FUNCTIONS.find(fn => fn.key === 'GENERATOR')?.kind).toBe('chat');
    expect(FUNCTIONS.find(fn => fn.key === 'PRACTICAL_GRADER')?.kind).toBe('chat');
    expect(COURSE_FUNCTIONS.map(fn => fn.key)).toEqual([
      'TUTOR',
      'AGENT',
      'CODE_AGENT',
      'MODERATOR',
      'EVALUATOR',
      'OPEN_ANSWER_GRADER',
      'AUTHORING',
      'PRACTICAL_GRADER',
      'EMBEDDING',
    ]);
  });

  it('choicesOf_listsRegisteredModelsAndOnlyTheNewDiscoveredOnes', () => {
    const choices = choicesOf([GROQ_CARD, ANTHROPIC_CARD], discovered, 'platform');

    expect(choices.map(choice => [choice.ref, choice.deploymentId])).toEqual([
      ['p1|llama-3.3-70b-versatile', 'd1'],
      ['p1|meta-llama/llama-guard-4-12b', 'd2'],
      ['p1|llama-3.1-8b-instant', null],
      ['p2|claude-haiku-5-5', 'd3'],
    ]);
    expect(choices[0].providerName).toBe('Groq');
  });

  it('choicesOf_aModelRegisteredTwiceIsListedOnce_andEitherRowStandsForIt', () => {
    // Proposing an evaluator candidate registers the model once more, in the same provider.
    const twice = {
      ...GROQ_CARD,
      models: [
        ...GROQ_CARD.models,
        { id: 'd9', modelId: 'llama-3.3-70b-versatile', kind: 'chat' as const },
      ],
    };

    const choices = choicesOf([twice], discovered, 'platform');

    expect(choices.filter(choice => choice.modelId === 'llama-3.3-70b-versatile').length).toBe(1);
    const model = choices.find(choice => choice.modelId === 'llama-3.3-70b-versatile')!;
    expect(model.deploymentId).toBe('d1');
    expect(model.deploymentIds).toEqual(['d1', 'd9']);
    expect(holds(model, 'd1')).toBe(true);
    expect(holds(model, 'd9')).toBe(true);
    expect(holds(model, 'd2')).toBe(false);
    expect(holds(model, null)).toBe(false);
    // The refs are unique: the selector never shows an option twice.
    expect(new Set(choices.map(choice => choice.ref)).size).toBe(choices.length);
  });

  it('courseChoicesOf_aPlatformModelRegisteredTwiceIsListedOnce', () => {
    const row = (id: string): Parameters<typeof courseChoicesOf>[2][number] => ({
      id,
      provider: 'openai-compatible',
      modelId: 'llama-3.3-70b-versatile',
      state: 'ENABLED',
      kind: 'chat',
      credentialId: 'k1',
      credentialName: 'Groq B',
      credentialScope: 'GLOBAL',
      mine: false,
    });

    const choices = courseChoicesOf([], {}, [row('d7'), row('d8')]);

    expect(choices.length).toBe(1);
    expect(choices[0].deploymentIds).toEqual(['d7', 'd8']);
  });

  it('tutorProblem_needsEverySlotAndDistinctProviders', () => {
    const choices = choicesOf([GROQ_CARD, ANTHROPIC_CARD], discovered, 'platform');
    const groq = choiceRef('p1', 'llama-3.3-70b-versatile');
    const groq2 = choiceRef('p1', 'llama-3.1-8b-instant');
    const claude = choiceRef('p2', 'claude-haiku-5-5');

    expect(tutorProblem({ principal: null, backups: [] }, choices)).toBe('missing');
    expect(tutorProblem({ principal: groq, backups: [null] }, choices)).toBe('missing');
    expect(tutorProblem({ principal: groq, backups: [groq2] }, choices)).toBe('sameProvider');
    expect(tutorProblem({ principal: groq, backups: [claude] }, choices)).toBeNull();
  });

  it('fitsKind_letsUnknownKindsThrough', () => {
    const choice = { kind: null } as ModelChoice;
    expect(fitsKind(choice, 'embedding')).toBe(true);
    expect(fitsKind({ ...choice, kind: 'chat' }, 'embedding')).toBe(false);
  });

  it('sameDraft_comparesPrincipalAndBackupsInOrder', () => {
    expect(sameDraft({ principal: 'a', backups: ['b'] }, { principal: 'a', backups: ['b'] })).toBe(
      true,
    );
    expect(sameDraft({ principal: 'a', backups: ['b'] }, { principal: 'a', backups: [] })).toBe(
      false,
    );
    expect(
      sameDraft({ principal: 'a', backups: ['b', 'c'] }, { principal: 'a', backups: ['c', 'b'] }),
    ).toBe(false);
  });

  it('courseChoicesOf_carriesTheProviderKeyOfAPlatformModel', () => {
    const choices = courseChoicesOf([], {}, [
      { id: 'd7', provider: 'anthropic', modelId: 'claude-haiku-5-5', state: 'ENABLED' },
    ]);

    expect(choices[0].providerKey).toBe('anthropic');
  });

  it('courseChoicesOf_namesThePlatformModelsByTheirKeyAndKnowsTheirKind', () => {
    const choices = courseChoicesOf([], {}, [
      {
        id: 'd7',
        provider: 'openai-compatible',
        modelId: 'nomic-embed-text',
        state: 'ENABLED',
        kind: 'embedding',
        credentialName: 'Groq B',
        credentialScope: 'GLOBAL',
        mine: false,
      },
    ]);

    expect(choices[0].providerName).toBe('Groq B');
    expect(choices[0].kind).toBe('embedding');
  });

  it('courseChoicesOf_putsTheCourseKeysFirstAndThePlatformModelsAfter', () => {
    const courseCard = { ...ANTHROPIC_CARD, id: 'c1', displayName: 'Anthropic del curso' };
    const choices = courseChoicesOf([courseCard], {}, [
      { id: 'd3', provider: 'anthropic', modelId: 'claude-haiku-5-5', state: 'ENABLED' },
      {
        id: 'd1',
        provider: 'openai-compatible',
        modelId: 'llama-3.3-70b-versatile',
        state: 'ENABLED',
      },
    ]);

    expect(choices.map(choice => [choice.origin, choice.modelId, choice.deploymentId])).toEqual([
      ['course', 'claude-haiku-5-5', 'd3'],
      ['platform', 'llama-3.3-70b-versatile', 'd1'],
    ]);
    expect(choices[1].kind).toBeNull();
    expect(choices[1].credentialId).toBe('platform:openai-compatible');
  });

  it('courseChoicesOf_twoPlatformKeysOfTheSameProtocolAreTwoProvidersForTheTutor', () => {
    const choices = courseChoicesOf([], {}, [
      {
        id: 'd1',
        provider: 'openai-compatible',
        modelId: 'llama-3.3-70b-versatile',
        state: 'ENABLED',
        credentialId: 'k-groq',
        credentialName: 'Groq A',
      },
      {
        id: 'd2',
        provider: 'openai-compatible',
        modelId: 'gpt-5-mini',
        state: 'ENABLED',
        credentialId: 'k-openai',
        credentialName: 'OpenAI',
      },
    ]);

    expect(
      tutorProblem({ principal: choices[0].ref, backups: [choices[1].ref] }, choices),
    ).toBeNull();
  });

  describe('recommended models', () => {
    const recommended = {
      p1: [
        { modelId: 'llama-3.3-70b-versatile', kind: 'chat' as const, recommendedFor: ['tutor'] },
        {
          modelId: 'openai/gpt-oss-120b',
          kind: 'chat' as const,
          recommendedFor: ['tutor', 'generator'],
        },
        { modelId: 'llama-3.1-8b-instant', kind: 'chat' as const },
      ],
    };

    it('recommendedFunctions_mapsTheBackendValuesAndIgnoresUnknownOnes', () => {
      expect(recommendedFunctions(['tutor', 'evaluator', 'generator', 'moderator'])).toEqual([
        'TUTOR',
        'EVALUATOR',
        'GENERATOR',
        'MODERATOR',
      ]);
      expect(recommendedFunctions(['embedding', 'TUTOR', 'judge'])).toEqual([]);
      expect(recommendedFunctions(undefined)).toEqual([]);
    });

    it('choicesOf_copiesTheRecommendationToDiscoveredAndRegisteredModels', () => {
      const choices = choicesOf([GROQ_CARD], recommended, 'platform');
      const of = (modelId: string): ModelChoice | undefined =>
        choices.find(choice => choice.modelId === modelId);

      expect(of('openai/gpt-oss-120b')?.recommendedFor).toEqual(['TUTOR', 'GENERATOR']);
      // Registered models carry no field of their own: they inherit it by model id.
      expect(of('llama-3.3-70b-versatile')?.deploymentId).toBe('d1');
      expect(of('llama-3.3-70b-versatile')?.recommendedFor).toEqual(['TUTOR']);
      expect(of('llama-3.1-8b-instant')?.recommendedFor).toEqual([]);
      expect(of('meta-llama/llama-guard-4-12b')?.recommendedFor).toEqual([]);
    });

    it('choicesOf_withoutTheFieldRecommendsNothing', () => {
      const choices = choicesOf([GROQ_CARD, ANTHROPIC_CARD], discovered, 'platform');

      expect(choices.every(choice => choice.recommendedFor.length === 0)).toBe(true);
    });

    it('courseChoicesOf_crossesThePlatformModelsByModelId', () => {
      const courseCard = { ...GROQ_CARD, id: 'c1', models: [] };
      const choices = courseChoicesOf([courseCard], { c1: recommended.p1 }, [
        {
          id: 'd9',
          provider: 'openai-compatible',
          modelId: 'openai/gpt-oss-120b',
          state: 'ENABLED',
        },
        { id: 'd8', provider: 'anthropic', modelId: 'claude-haiku-5-5', state: 'ENABLED' },
      ]);
      const platform = choices.filter(choice => choice.origin === 'platform');

      expect(platform.map(choice => [choice.modelId, choice.recommendedFor])).toEqual([
        ['openai/gpt-oss-120b', ['TUTOR', 'GENERATOR']],
        ['claude-haiku-5-5', []],
      ]);
    });
  });

  describe('freeEvaluatorSlot', () => {
    const held = (id: string, candidateSlot: number | null): EvaluatorDeployment => ({
      id,
      credentialId: 'p1',
      credentialName: 'Groq',
      modelId: id,
      state: 'ENABLED',
      createdAt: '2026-10-26T12:00:00Z',
      candidateSlot,
    });

    it('isTheFirstSlotNoCandidateHolds', () => {
      expect(freeEvaluatorSlot([], null)).toBe(1);
      expect(freeEvaluatorSlot([held('a', 1), held('b', 3)], null)).toBe(2);
      expect(freeEvaluatorSlot([held('a', null)], null)).toBe(1);
    });

    it('neverIsTheSlotOfTheEvaluatorInUse_evenWhenTheListMissesIt', () => {
      expect(freeEvaluatorSlot([], held('active', 1))).toBe(2);
      expect(freeEvaluatorSlot([held('a', 2)], held('active', 1))).toBe(3);
    });

    it('isNullWhenTheThreeSlotsAreTaken', () => {
      expect(freeEvaluatorSlot([held('a', 1), held('b', 2)], held('active', 3))).toBeNull();
    });
  });

  describe('function policy modes', () => {
    it('offersTheThreeModesOrganizationFirst', () => {
      expect(FUNCTION_MODES).toEqual(['ORGANIZATION', 'TEACHER_KEY_ONLY', 'OFF']);
    });

    it('everyFunctionOffersTheThreeModes_theCodeAgentTakesTheTeacherKeyToo', () => {
      expect(modesOf('CODE_AGENT')).toEqual(FUNCTION_MODES);
      expect(modesOf('TUTOR')).toEqual(FUNCTION_MODES);
      expect(modesOf('MODERATOR')).toEqual(FUNCTION_MODES);
    });

    it('schedulesEveryModeButOrganization_whichIsImmediate', () => {
      expect(SCHEDULED_MODES).toEqual(['TEACHER_KEY_ONLY', 'OFF']);
      expect(SCHEDULED_MODES).not.toContain('ORGANIZATION');
    });

    it('keepsTheDefaultsOfTheAddendum', () => {
      expect(DEFAULT_MODE_DELAY_DAYS).toBe(7);
      expect(DEFAULT_AI_HOLD_HOURS).toBe(72);
      expect(FALLBACK_CAP_PERIODS).toEqual(['MONTH', 'WEEK', 'COURSE']);
    });
  });

  describe('fallbackCapOf', () => {
    it('returnsAmountAndPeriodWhenCapIsPositiveFiniteAndPeriodIsSet', () => {
      expect(fallbackCapOf(25, 'WEEK')).toEqual({ amount: 25, period: 'WEEK' });
      expect(fallbackCapOf(0.01, 'MONTH')).toEqual({ amount: 0.01, period: 'MONTH' });
      expect(fallbackCapOf(100, 'COURSE')).toEqual({ amount: 100, period: 'COURSE' });
    });

    it('returnsNullWhenCapIsMissingNonPositiveOrNonFinite', () => {
      expect(fallbackCapOf(null, 'MONTH')).toBeNull();
      expect(fallbackCapOf(undefined, 'MONTH')).toBeNull();
      expect(fallbackCapOf(0, 'MONTH')).toBeNull();
      expect(fallbackCapOf(-5, 'MONTH')).toBeNull();
      expect(fallbackCapOf(Number.NaN, 'MONTH')).toBeNull();
      expect(fallbackCapOf(Number.POSITIVE_INFINITY, 'MONTH')).toBeNull();
      expect(fallbackCapOf(Number.NEGATIVE_INFINITY, 'MONTH')).toBeNull();
    });

    it('returnsNullWhenPeriodIsMissing', () => {
      expect(fallbackCapOf(25, null)).toBeNull();
      expect(fallbackCapOf(25, undefined)).toBeNull();
    });
  });
});
