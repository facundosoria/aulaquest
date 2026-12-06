import { GenerationMaterialDocument, GenerationRequest } from './question-generator.models';
import {
  DEFAULT_GENERATION_FORM,
  DifficultyCount,
  EMPTY_TYPE_PERCENT,
  GenerationFormValue,
  TypeDifficultyPlan,
  choicesOfType,
  difficultyOfPlan,
  difficultyOfType,
  drawRandomSeed,
  difficultyTotalsOf,
  requestStageOf,
  toAdjustedForm,
  toGenerationPayload,
  toRetryPayload,
  withDrawnPlans,
} from './question-generator.rules';

const form = (change: Partial<GenerationFormValue>): GenerationFormValue => ({
  ...DEFAULT_GENERATION_FORM,
  typeCount: { ...EMPTY_TYPE_PERCENT, multipleChoice: 5, trueFalse: 2 },
  documents: [{ documentId: 'doc', pageFrom: null, pageTo: null }],
  ...change,
});

const material = [{ id: 'doc', name: 'Doc', pageCount: 3 }] as GenerationMaterialDocument[];

describe('the difficulty of each type', () => {
  it('spreads a type in equal parts by default', () => {
    expect(difficultyOfType(form({}), 'MULTIPLE_CHOICE')).toEqual({ easy: 2, medium: 2, hard: 1 });
  });

  it('puts the whole type in one level', () => {
    const value = form({
      typePlans: {
        TRUE_FALSE: { mode: 'EASY', custom: { easy: 0, medium: 0, hard: 0 }, choices: [] },
      },
    });
    expect(difficultyOfType(value, 'TRUE_FALSE')).toEqual({ easy: 2, medium: 0, hard: 0 });
  });

  it('puts the whole type in medium, as the other fixed levels do', () => {
    const value = form({
      typePlans: {
        TRUE_FALSE: { mode: 'MEDIUM', custom: { easy: 0, medium: 0, hard: 0 }, choices: [] },
      },
    });
    expect(difficultyOfType(value, 'TRUE_FALSE')).toEqual({ easy: 0, medium: 2, hard: 0 });
    expect(toGenerationPayload(value).distribution?.find(row => row.type === 'TRUE_FALSE')).toEqual(
      {
        type: 'TRUE_FALSE',
        easy: 0,
        medium: 2,
        hard: 0,
      },
    );
  });

  it('keeps the proportions of a custom split when the type changes its count', () => {
    const value = form({
      typeCount: { ...EMPTY_TYPE_PERCENT, multipleChoice: 2 },
      typePlans: {
        MULTIPLE_CHOICE: { mode: 'CUSTOM', custom: { easy: 2, medium: 0, hard: 2 }, choices: [] },
      },
    });
    expect(difficultyOfType(value, 'MULTIPLE_CHOICE')).toEqual({ easy: 1, medium: 0, hard: 1 });
  });

  it('adds the types up in the totals', () => {
    expect(difficultyTotalsOf(form({}))).toEqual({ easy: 3, medium: 3, hard: 1 });
  });

  it('gives every question of a custom type its shape, cutting or filling with the usual one', () => {
    const shape = { options: 5, correct: 2 };
    expect(choicesOfType([shape], 2)).toEqual([shape, { options: 4, correct: 1 }]);
    expect(choicesOfType([shape, shape], 1)).toEqual([shape]);
  });
});

describe('the random mode', () => {
  const random = (seed: number): TypeDifficultyPlan => ({
    mode: 'RANDOM',
    custom: { easy: 0, medium: 0, hard: 0 },
    choices: [],
    seed,
  });
  const sumOf = ({ easy, medium, hard }: DifficultyCount): number => easy + medium + hard;

  it('always hands out every question of the type', () => {
    for (const seed of [1, 7, 12345, 2147483646]) {
      for (const count of [0, 1, 5, 30]) {
        expect(sumOf(difficultyOfPlan(random(seed), count))).toBe(count);
      }
    }
  });

  it('keeps its draw, so what the screen says is what the request asks for', () => {
    expect(difficultyOfPlan(random(42), 10)).toEqual(difficultyOfPlan(random(42), 10));
  });

  it('gets different splits from different draws', () => {
    const splits = new Set(
      [1, 2, 3, 4, 5, 6, 7, 8].map(seed => JSON.stringify(difficultyOfPlan(random(seed), 10))),
    );
    expect(splits.size).toBeGreaterThan(1);
  });

  it('only adds a question when the type grows, instead of drawing them all again', () => {
    const before = difficultyOfPlan(random(42), 5);
    const after = difficultyOfPlan(random(42), 6);
    expect(
      sumOf({
        easy: after.easy - before.easy,
        medium: after.medium - before.medium,
        hard: after.hard - before.hard,
      }),
    ).toBe(1);
    expect(after.easy).toBeGreaterThanOrEqual(before.easy);
    expect(after.medium).toBeGreaterThanOrEqual(before.medium);
    expect(after.hard).toBeGreaterThanOrEqual(before.hard);
  });

  it('draws until the split changes when it can change', () => {
    const before = difficultyOfPlan(random(42), 5);
    let next = 0;
    const seed = drawRandomSeed(random(42), 5, () => (next += 0.0001));

    expect(difficultyOfPlan(random(seed), 5)).not.toEqual(before);
  });

  it('compares with the equal parts when the type never had a draw', () => {
    const even = difficultyOfPlan(undefined, 5);
    let next = 0;
    const seed = drawRandomSeed(undefined, 5, () => (next += 0.0001));

    expect(difficultyOfPlan(random(seed), 5)).not.toEqual(even);
  });
});

describe('a form that starts', () => {
  it('draws the types it asks for and leaves the others and the chosen ones alone', () => {
    const chosen = {
      mode: 'HARD' as const,
      custom: { easy: 0, medium: 0, hard: 0 },
      choices: [],
    };
    const value = withDrawnPlans(form({ typePlans: { TRUE_FALSE: chosen } }), () => 0.5);

    expect(value.typePlans.MULTIPLE_CHOICE?.mode).toBe('RANDOM');
    expect(value.typePlans.MULTIPLE_CHOICE?.seed).toBeDefined();
    expect(value.typePlans.TRUE_FALSE).toEqual(chosen);
    expect(value.typePlans.OPEN_ANSWER).toBeUndefined();
  });

  it('does not rule out any split, not even the equal parts', () => {
    const splits = new Set(
      Array.from({ length: 200 }, (_, index) =>
        JSON.stringify(
          difficultyOfType(
            withDrawnPlans(
              form({ typeCount: { ...EMPTY_TYPE_PERCENT, multipleChoice: 1 } }),
              () => (index + 0.5) / 200,
            ),
            'MULTIPLE_CHOICE',
          ),
        ),
      ),
    );

    expect(splits.size).toBe(3);
  });
});

describe('the request of a distribution', () => {
  it('sends the exact counts and the percents derived from them', () => {
    const payload = toGenerationPayload(form({}));
    expect(payload.distribution).toEqual([
      { type: 'MULTIPLE_CHOICE', easy: 2, medium: 2, hard: 1 },
      { type: 'TRUE_FALSE', easy: 1, medium: 1, hard: 0 },
    ]);
    expect(payload.difficultyPercent).toEqual({ easy: 43, medium: 43, hard: 14 });
  });

  it('sends the shapes only for a custom multiple choice', () => {
    const payload = toGenerationPayload(
      form({
        typeCount: { ...EMPTY_TYPE_PERCENT, multipleChoice: 2 },
        typePlans: {
          MULTIPLE_CHOICE: {
            mode: 'CUSTOM',
            custom: { easy: 1, medium: 0, hard: 1 },
            choices: [{ options: 5, correct: 2 }],
          },
        },
      }),
    );
    expect(payload.distribution).toEqual([
      {
        type: 'MULTIPLE_CHOICE',
        easy: 1,
        medium: 0,
        hard: 1,
        choices: [
          { options: 5, correct: 2 },
          { options: 4, correct: 1 },
        ],
      },
    ]);
  });
});

const failed = (parameters: GenerationRequest['parameters']): GenerationRequest => ({
  id: 'r',
  kind: 'THEORY',
  status: 'FAILED',
  totalQuestions: 4,
  createdAt: '2026-11-01T00:00:00Z',
  parameters,
});

describe('a request asked for again', () => {
  const distribution = [
    {
      type: 'MULTIPLE_CHOICE' as const,
      easy: 1,
      medium: 0,
      hard: 1,
      choices: [
        { options: 3, correct: 2 },
        { options: 4, correct: 1 },
      ],
    },
    { type: 'TRUE_FALSE' as const, easy: 2, medium: 0, hard: 0 },
  ];
  const parameters = {
    typePercent: { multipleChoice: 50, trueFalse: 50, shortAnswer: 0, openAnswer: 0 },
    difficultyPercent: { easy: 75, medium: 0, hard: 25 },
    documents: [{ documentId: 'doc' }],
    distribution,
  };

  it('repeats its distribution', () => {
    expect(toRetryPayload(failed(parameters))?.distribution).toEqual(distribution);
  });

  it('loads each type with its mode when adjusted', () => {
    const adjusted = toAdjustedForm(failed(parameters), material)!.value;
    expect(adjusted.typePlans.TRUE_FALSE?.mode).toBe('EASY');
    expect(adjusted.typePlans.MULTIPLE_CHOICE).toEqual({
      mode: 'CUSTOM',
      custom: { easy: 1, medium: 0, hard: 1 },
      choices: distribution[0].choices ?? [],
    });
  });

  it('loads a type that is all medium as the «Media» mode', () => {
    const adjusted = toAdjustedForm(
      failed({
        ...parameters,
        distribution: [{ type: 'TRUE_FALSE' as const, easy: 0, medium: 2, hard: 0 }],
      }),
      material,
    )!.value;
    expect(adjusted.typePlans.TRUE_FALSE?.mode).toBe('MEDIUM');
  });

  it('keeps the global difficulty of a request made by percent', () => {
    const adjusted = toAdjustedForm(
      failed({ ...parameters, distribution: undefined }),
      material,
    )!.value;
    expect(difficultyTotalsOf(adjusted)).toEqual({ easy: 3, medium: 0, hard: 1 });
  });
});

describe('the stage of a request', () => {
  const ready = (draft?: GenerationRequest['draft']): GenerationRequest => ({
    ...failed(undefined),
    status: 'READY',
    draft,
  });
  const counts = (pending: number, approved: number, discarded: number) => ({
    pending,
    approved,
    discarded,
  });

  it('follows the status until the professor reviews something', () => {
    expect(requestStageOf(failed(undefined))).toBe('FAILED');
    expect(requestStageOf(ready())).toBe('READY');
    expect(
      requestStageOf(ready({ version: 1, status: 'IN_REVIEW', counts: counts(3, 0, 0) })),
    ).toBe('READY');
  });

  it('says a draft is being reviewed or already approved', () => {
    expect(
      requestStageOf(ready({ version: 1, status: 'IN_REVIEW', counts: counts(2, 1, 0) })),
    ).toBe('IN_REVIEW');
    expect(
      requestStageOf(ready({ version: 2, status: 'IN_REVIEW', counts: counts(3, 0, 0) })),
    ).toBe('IN_REVIEW');
    expect(requestStageOf(ready({ version: 1, status: 'APPROVED', counts: counts(0, 3, 0) }))).toBe(
      'APPROVED',
    );
  });
});
