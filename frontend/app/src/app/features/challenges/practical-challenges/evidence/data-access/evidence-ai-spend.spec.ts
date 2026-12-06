import { aiSpend, turnQuestions } from './evidence-ai-spend';

describe('aiSpend', () => {
  it('adds the input and output tokens and reads the share of the turn limit', () => {
    const spend = aiSpend({
      messagesByProfile: { tutor: 2, ask: 1, agent: 1 },
      promptTokens: 3710,
      completionTokens: 1460,
      steps: 8,
      aiBudget: { turnsUsed: 4, turnsMax: 8, stepsUsed: 8 },
    });

    expect(spend).toEqual({
      tokens: 5170,
      promptTokens: 3710,
      completionTokens: 1460,
      steps: 8,
      turnsUsed: 4,
      turnsMax: 8,
      turnsPercent: 50,
    });
  });

  it('draws no bar when the turns are unlimited or there is no budget', () => {
    const unlimited = aiSpend({
      steps: 3,
      aiBudget: { turnsUsed: 2, turnsMax: null, stepsUsed: 3 },
    });
    expect(unlimited?.turnsMax).toBeNull();
    expect(unlimited?.turnsPercent).toBeUndefined();

    const none = aiSpend({ steps: 3 });
    expect(none?.turnsUsed).toBeNull();
    expect(none?.turnsPercent).toBeUndefined();
    expect(none?.steps).toBe(3);
  });

  it('caps the share at the limit', () => {
    expect(
      aiSpend({ steps: 1, aiBudget: { turnsUsed: 9, turnsMax: 8, stepsUsed: 1 } })?.turnsPercent,
    ).toBe(100);
  });

  it('is null when the attempt used no AI', () => {
    expect(aiSpend(null)).toBeNull();
    expect(aiSpend({ messagesByProfile: { tutor: 0 }, steps: 0, turns: [] })).toBeNull();
  });
});

describe('turnQuestions', () => {
  it('maps each turn to its question and skips the blank ones', () => {
    const questions = turnQuestions({
      turns: [
        { turnId: 't1', questionPreview: '  Agregá la validación ' },
        { turnId: 't2', questionPreview: '   ' },
        { turnId: 't3', questionPreview: null },
      ],
    });

    expect([...questions]).toEqual([['t1', 'Agregá la validación']]);
  });
});
